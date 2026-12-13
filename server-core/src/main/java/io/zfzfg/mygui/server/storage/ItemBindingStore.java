package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * {@code items/<material>.json}: one vanilla item opens one GUI.
 * Kept out of the GUI file so a new version never touches it. A broken file is reported and left in place,
 * and it does not hide the other bindings.
 */
public final class ItemBindingStore {
    public static final int SCHEMA = 1;

    /**
     * Largest binding file refused on load. This store writes only the schema and a GUI id
     * of at most 32 characters: well under 256 bytes compact. 4 KiB leaves room for hand
     * formatting, while a planted file past it is refused by size alone, before it is read
     * or parsed.
     */
    static final long MAX_FILE_BYTES = 4 * 1024L;
    private static final Pattern MATERIAL = Pattern.compile("[a-z0-9_]{1,64}");
    private static final Pattern GUI_FIELD = Pattern.compile("\"gui\"\\s*:\\s*\"([^\"]*)\"");

    private final Path dir;
    private final Logger log;
    private final Map<String, String> guiOf = new HashMap<>();
    private final Set<String> broken = new HashSet<>();
    /** The gui field of a broken or invalid-material file, when it still reads as a valid id. */
    private final Map<String, String> brokenGuiOf = new HashMap<>();

    public ItemBindingStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    public static boolean validMaterial(String material) {
        return material != null && MATERIAL.matcher(material).matches();
    }

    public synchronized List<String> loadAll() throws IOException {
        Files.createDirectories(dir);
        List<String> problems = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
            guiOf.clear();
            broken.clear();
            brokenGuiOf.clear();
            for (Path file : files) {
                String name = file.getFileName().toString();
                String material = name.substring(0, name.length() - ".json".length());
                if (!validMaterial(material)) {
                    problems.add(name);
                    // Attribution only: a readable gui field lets removeGui drop this file
                    // with its GUI. The bounded read refuses oversized and non-regular files,
                    // and any failure simply leaves the file unattributed and in place.
                    try {
                        String gui = readableGui(AtomicFiles.readString(file, MAX_FILE_BYTES));
                        if (gui != null) brokenGuiOf.put(material, gui);
                    } catch (IOException | RuntimeException | StackOverflowError e) {
                        // No attribution; the file stays for the admin.
                    }
                    continue;
                }
                String json = null;
                try {
                    json = AtomicFiles.readString(file, MAX_FILE_BYTES);
                    guiOf.put(material, parseGui(json));
                } catch (RuntimeException | IOException | StackOverflowError e) {
                    broken.add(material);
                    String gui = json == null ? null : readableGui(json);
                    if (gui != null) brokenGuiOf.put(material, gui);
                    problems.add(name);
                    log.warning("Item binding " + name + " is broken and stays as it is: " + e.getMessage());
                }
            }
        }
        return problems;
    }

    public synchronized boolean isBroken(String material) {
        return material != null && broken.contains(material);
    }

    /** The released GUI this item opens, or null when it is unbound or its file is broken. */
    public synchronized String guiOf(String material) {
        if (!validMaterial(material) || broken.contains(material)) return null;
        return guiOf.get(material);
    }

    public synchronized List<String> materials() {
        List<String> names = new ArrayList<>(guiOf.keySet());
        names.sort(String::compareTo);
        return names;
    }

    public synchronized void bind(String material, String guiId) throws IOException {
        if (!validMaterial(material) || !Ids.isValid(guiId)) throw new IllegalArgumentException("binding");
        if (broken.contains(material)) throw new IOException("Not overwriting the broken item binding " + material);
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.addProperty("gui", guiId);
        AtomicFiles.write(dir.resolve(material + ".json"), GuiCodec.GSON.toJson(root));
        guiOf.put(material, guiId);
    }

    /** @return false when that item had no binding */
    public synchronized boolean clear(String material) throws IOException {
        if (!validMaterial(material) || broken.contains(material)) return false;
        boolean had = guiOf.containsKey(material);
        boolean file = Files.deleteIfExists(dir.resolve(material + ".json"));
        guiOf.remove(material);
        return had || file;
    }

    /**
     * Drops every binding that opens this GUI. A broken file whose gui field still names this GUI
     * goes too, so a new GUI with the id cannot inherit it; one without a readable gui field stays.
     * A failed delete does not stop the others; the first failure is thrown at the end.
     */
    public synchronized void removeGui(String guiId) throws IOException {
        if (guiId == null) return;
        List<String> drop = new ArrayList<>();
        for (var entry : guiOf.entrySet()) if (guiId.equals(entry.getValue())) drop.add(entry.getKey());
        for (var entry : brokenGuiOf.entrySet()) if (guiId.equals(entry.getValue())) drop.add(entry.getKey());
        drop.sort(String::compareTo);
        IOException failure = null;
        for (String material : drop) {
            try {
                Files.deleteIfExists(dir.resolve(material + ".json"));
                guiOf.remove(material);
                broken.remove(material);
                brokenGuiOf.remove(material);
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    /** The gui field as far as it still reads, or null. Only attribution, never a binding. */
    private static String readableGui(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!(root.get("gui") instanceof JsonPrimitive guiField) || !guiField.isString()) return null;
            String gui = guiField.getAsString();
            return Ids.isValid(gui) ? gui : null;
        } catch (RuntimeException | StackOverflowError e) {
            // A truncated file can still carry its gui value intact.
            var matcher = GUI_FIELD.matcher(json);
            String field = matcher.find() ? matcher.group(1) : null;
            return field != null && Ids.isValid(field) ? field : null;
        }
    }

    private static String parseGui(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
        if (!(root.get("gui") instanceof JsonPrimitive guiField) || !guiField.isString())
            throw new IllegalStateException("gui");
        String gui = guiField.getAsString();
        if (!Ids.isValid(gui)) throw new IllegalStateException("gui");
        return gui;
    }

    /** A missing or null schema is a legacy file. Anything else must be integral and current. */
    private static boolean schemaIsCurrent(JsonObject root) {
        if (!root.has("schema") || root.get("schema").isJsonNull()) return true;
        if (!(root.get("schema") instanceof JsonPrimitive field) || !field.isNumber()) return false;
        try {
            var value = new BigDecimal(field.getAsNumber().toString());
            return value.stripTrailingZeros().scale() <= 0 && value.intValueExact() == SCHEMA;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
