package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** {@code guis/<id>.meta.json}. Holds only who may open the GUI, never the design or the history. */
public final class GuiMetaStore {
    public static final int SCHEMA = 1;

    /**
     * Largest meta file refused on load. This store writes only the schema, a mode of at
     * most ten characters ("permission") and a permission node of at most 128 characters:
     * well under 256 bytes compact. 4 KiB leaves room for hand formatting, while a planted
     * file past it is refused by size alone, before it is read or parsed.
     */
    static final long MAX_FILE_BYTES = 4 * 1024L;

    private final Path dir;
    private final Logger log;
    private final Map<String, GuiAccess> cache = new HashMap<>();
    private final Set<String> broken = new HashSet<>();

    public GuiMetaStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    /** Reads every meta file. A broken file becomes {@link GuiAccess#ADMIN} and is reported, not overwritten. */
    public synchronized List<String> loadAll() throws IOException {
        Files.createDirectories(dir);
        List<String> problems = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.filter(p -> p.getFileName().toString().endsWith(".meta.json")).sorted().toList();
            cache.clear();
            broken.clear();
            for (Path file : files) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".meta.json".length());
                if (!Ids.isValid(id)) {
                    problems.add(name);
                    continue;
                }
                try {
                    cache.put(id, parse(AtomicFiles.readString(file, MAX_FILE_BYTES)));
                } catch (RuntimeException | IOException | StackOverflowError e) {
                    broken.add(id);
                    cache.put(id, GuiAccess.ADMIN);
                    problems.add(name);
                    log.warning("Access file " + name + " is broken; the GUI stays closed until it is fixed: " + e.getMessage());
                }
            }
        }
        return problems;
    }

    /** No file means {@link GuiAccess#ALL}, so GUIs saved before access rules keep working. */
    public synchronized GuiAccess access(String id) {
        if (id == null || !Ids.isValid(id)) return GuiAccess.ADMIN;
        return cache.getOrDefault(id, GuiAccess.ALL);
    }

    /** Whether a rule was stored, including a broken file. */
    public synchronized boolean has(String id) {
        return cache.containsKey(id);
    }

    public synchronized boolean isBroken(String id) {
        return id != null && broken.contains(id);
    }

    public synchronized void save(String id, GuiAccess access) throws IOException {
        if (!Ids.isValid(id) || access == null) throw new IllegalArgumentException("invalid access");
        Path file = dir.resolve(id + ".meta.json");
        if (broken.contains(id)) throw new IOException("Not overwriting the broken access file " + id);
        if (isBrokenSymlink(file)) {
            // The link appeared after the load that saw the file as missing: report it
            // broken now and fail closed as at load, so the write neither replaces the
            // link nor creates its target.
            broken.add(id);
            cache.put(id, GuiAccess.ADMIN);
            log.warning("Access file " + file.getFileName() + " is broken; the GUI stays closed until it is fixed: symbolic link to a missing target");
            throw new IOException("Not overwriting the broken access file " + id);
        }
        JsonObject open = new JsonObject();
        open.addProperty("mode", access.mode().wire());
        if (access.permission() != null) open.addProperty("permission", access.permission());
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.add("open", open);
        AtomicFiles.write(file, GuiCodec.GSON.toJson(root));
        cache.put(id, access);
    }

    /** Deletes the file, including a broken one, because the GUI itself is gone. */
    public synchronized void delete(String id) throws IOException {
        if (!Ids.isValid(id)) return;
        Files.deleteIfExists(dir.resolve(id + ".meta.json"));
        cache.remove(id);
        broken.remove(id);
    }

    /** Present without following links but absent through them: a dangling link, not a missing file. */
    private static boolean isBrokenSymlink(Path file) {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.exists(file);
    }

    private static GuiAccess parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
        JsonObject open = root.getAsJsonObject("open");
        if (open == null || !open.has("mode")) throw new IllegalStateException("open");
        String permission = null;
        if (open.has("permission") && !open.get("permission").isJsonNull()) {
            if (!(open.get("permission") instanceof JsonPrimitive permissionField) || !permissionField.isString())
                throw new IllegalStateException("permission");
            permission = permissionField.getAsString();
        }
        if (!(open.get("mode") instanceof JsonPrimitive modeField) || !modeField.isString())
            throw new IllegalStateException("mode");
        GuiAccess access = GuiAccess.parse(modeField.getAsString(), permission);
        if (access == null) throw new IllegalStateException("mode");
        return access;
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
