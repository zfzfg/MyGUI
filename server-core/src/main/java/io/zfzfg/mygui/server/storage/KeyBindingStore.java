package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * One file per menu under {@code keys/}, so one bad file does not hide the others.
 * A GUI named {@code editor} lives in {@code keys/gui/}, the editor screen in {@code keys/builtin/}.
 */
public final class KeyBindingStore {
    public static final int SCHEMA = 1;

    /**
     * Largest key file refused on load. This store writes only the schema, one key token
     * (the longest allowed is 28 characters) and at most three modifiers: well under
     * 256 bytes compact. 4 KiB leaves room for hand formatting, while a planted file past
     * it is refused by size alone, before it is read or parsed.
     */
    static final long MAX_FILE_BYTES = 4 * 1024L;

    /** Why a bind was refused. {@code other} is the menu that already uses the chord. */
    public record Refusal(String problem, String other) {}

    public record Binding(String kind, String id, MenuKey.Chord chord) {
        public String ref() {
            return MenuKey.ref(kind, id);
        }
    }

    private final Path root;
    private final Logger log;
    private final Map<String, Binding> active = new LinkedHashMap<>();
    private final Map<String, String> broken = new LinkedHashMap<>();

    public KeyBindingStore(Path root, Logger log) {
        this.root = root;
        this.log = log;
    }

    /**
     * True only for a real folder, never for a symlink to one: the menu keys must stay inside
     * the store, so a linked subfolder is handled like the regular file that blocks it.
     */
    private static boolean isRealDirectory(Path folder) {
        return Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS);
    }

    /** Fails before any access when a non-folder entry (regular file, symlink, ...) blocks a key subfolder. */
    private static void requireRealKeyFolder(Path folder) throws IOException {
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS) && !isRealDirectory(folder))
            throw new IOException("Refusing to use menu key folder through non-directory entry: " + folder);
    }

    public synchronized List<String> loadAll() throws IOException {
        List<String> problems = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        // One unusable subfolder (a regular file or symlink where the directory belongs) must not
        // hide the other one. Only when neither loads is the whole load a failure: then the
        // last-known state stays in memory, as with the sibling stores.
        IOException failure = null;
        int failed = 0;
        for (String folder : List.of("gui", "builtin")) {
            Path subdir = root.resolve(folder);
            try {
                requireRealKeyFolder(subdir);
                Files.createDirectories(subdir);
                try (var stream = Files.list(subdir)) {
                    stream.filter(path -> path.getFileName().toString().endsWith(".json")).forEach(files::add);
                }
            } catch (IOException e) {
                failed++;
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
                problems.add(folder);
                log.warning("Menu key directory " + folder + " is broken and stays as it is: " + e.getMessage());
            }
        }
        if (failed == 2) throw failure;
        files.sort(Path::compareTo);
        active.clear();
        broken.clear();
        for (Path file : files) read(file, problems);
        problems.sort(String::compareTo);
        return problems;
    }

    /** Sorted by ref, so the list does not jump around after a reload. */
    public synchronized List<Binding> bindings() {
        List<Binding> out = new ArrayList<>(active.values());
        out.sort(Comparator.comparing(Binding::ref));
        return List.copyOf(out);
    }

    public synchronized Binding get(String kind, String id) {
        String ref = MenuKey.ref(kind, id);
        if (ref == null || broken.containsKey(ref)) return null;
        return active.get(ref);
    }

    public synchronized boolean isBroken(String kind, String id) {
        String ref = MenuKey.ref(kind, id);
        return ref != null && broken.containsKey(ref);
    }

    /** Null when the key was stored. A broken file is not overwritten. */
    public synchronized Refusal bind(String kind, String id, MenuKey.Chord chord) throws IOException {
        String ref = MenuKey.ref(kind, id);
        MenuKey.Chord clean = chord == null ? null : MenuKey.chord(chord.key(), chord.modifiers(), false);
        if (ref == null || clean == null || clean.off()) throw new IllegalArgumentException("menu key");
        if (broken.containsKey(ref)) return new Refusal("broken", id);
        for (Binding binding : active.values()) {
            if (binding.ref().equals(ref)) continue;
            if (binding.chord.sameBinding(clean)) return new Refusal("duplicate", binding.id);
        }
        if (!active.containsKey(ref) && active.size() >= Limits.MAX_MENU_KEYS) return new Refusal("limit", null);
        JsonObject root = MenuKey.toJson(clean);
        root.addProperty("schema", SCHEMA);
        Path target = file(kind, id);
        requireRealKeyFolder(target.getParent());
        AtomicFiles.write(target, GuiCodec.GSON.toJson(root));
        active.put(ref, new Binding(kind, id, clean));
        return null;
    }

    /** False when that menu had no key. A broken file is left in place. */
    public synchronized boolean clear(String kind, String id) throws IOException {
        String ref = MenuKey.ref(kind, id);
        if (ref == null || broken.containsKey(ref)) return false;
        boolean had = active.containsKey(ref);
        Path target = file(kind, id);
        requireRealKeyFolder(target.getParent());
        boolean file = Files.deleteIfExists(target);
        active.remove(ref);
        return had || file;
    }

    /** Deletes {@code keys/gui/<id>.json}, including a broken one, because the GUI itself is gone. */
    public synchronized void removeGui(String guiId) throws IOException {
        if (!Ids.isValid(guiId)) return;
        String ref = MenuKey.ref(MenuKey.GUI, guiId);
        Path target = root.resolve("gui").resolve(guiId + ".json");
        requireRealKeyFolder(target.getParent());
        Files.deleteIfExists(target);
        active.remove(ref);
        broken.remove(ref);
    }

    private void read(Path file, List<String> problems) {
        String folder = file.getParent().getFileName().toString();
        String filename = file.getFileName().toString();
        String id = filename.substring(0, filename.length() - ".json".length());
        String kind = "gui".equals(folder) ? MenuKey.GUI : "builtin".equals(folder) ? MenuKey.BUILTIN : null;
        String ref = MenuKey.ref(kind, id);
        String label = folder + "/" + filename;
        if (ref == null) {
            problems.add(label);
            log.warning("Menu key " + label + " is not a menu and stays as it is");
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(AtomicFiles.readString(file, MAX_FILE_BYTES)).getAsJsonObject();
            if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
            MenuKey.Chord chord = MenuKey.fromJson(root);
            if (chord == null || chord.off()) throw new IllegalStateException("key");
            MenuKey.Chord clean = MenuKey.chord(chord.key(), chord.modifiers(), false);
            if (clean == null) throw new IllegalStateException("key");
            for (Binding binding : active.values()) {
                if (binding.chord.sameBinding(clean)) {
                    broken.put(ref, label);
                    problems.add(label);
                    log.warning("Menu key " + label + " uses the same key as " + binding.ref() + " and stays as it is");
                    return;
                }
            }
            if (active.size() >= Limits.MAX_MENU_KEYS) {
                broken.put(ref, label);
                problems.add(label);
                log.warning("Menu key " + label + " is past the limit of " + Limits.MAX_MENU_KEYS + " and stays as it is");
                return;
            }
            active.put(ref, new Binding(kind, id, clean));
        } catch (RuntimeException | IOException | StackOverflowError e) {
            broken.put(ref, label);
            problems.add(label);
            log.warning("Menu key " + label + " is broken and stays as it is: " + e.getMessage());
        }
    }

    private Path file(String kind, String id) {
        return MenuKey.GUI.equals(kind) ? root.resolve("gui").resolve(id + ".json") : root.resolve("builtin").resolve(id + ".json");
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
