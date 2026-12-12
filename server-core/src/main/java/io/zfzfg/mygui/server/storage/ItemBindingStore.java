package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
    private static final Pattern MATERIAL = Pattern.compile("[a-z0-9_]{1,64}");

    private final Path dir;
    private final Logger log;
    private final Map<String, String> guiOf = new HashMap<>();
    private final Set<String> broken = new HashSet<>();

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
            for (Path file : files) {
                String name = file.getFileName().toString();
                String material = name.substring(0, name.length() - ".json".length());
                if (!validMaterial(material)) {
                    problems.add(name);
                    continue;
                }
                try {
                    guiOf.put(material, parseGui(Files.readString(file, StandardCharsets.UTF_8)));
                } catch (RuntimeException | IOException e) {
                    broken.add(material);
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
     * Drops every binding that opens this GUI. A broken file is skipped, so it is not overwritten.
     * A failed clear does not stop the others; the first failure is thrown at the end.
     */
    public synchronized void removeGui(String guiId) throws IOException {
        if (guiId == null) return;
        List<String> drop = new ArrayList<>();
        for (var entry : guiOf.entrySet()) if (guiId.equals(entry.getValue())) drop.add(entry.getKey());
        drop.sort(String::compareTo);
        IOException failure = null;
        for (String material : drop) {
            try {
                clear(material);
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    private static String parseGui(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.has("schema") && !root.get("schema").isJsonNull() && root.get("schema").getAsInt() != SCHEMA)
            throw new IllegalStateException("schema");
        if (!root.has("gui") || root.get("gui").isJsonNull() || !root.get("gui").isJsonPrimitive())
            throw new IllegalStateException("gui");
        String gui = root.get("gui").getAsString();
        if (!Ids.isValid(gui)) throw new IllegalStateException("gui");
        return gui;
    }
}
