package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Skins;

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
import java.util.stream.Stream;

/**
 * {@code look/<id>.json}: an optional alias, group and server-default design.
 * Kept out of the GUI file so a plugin update and a new version never touch it, and out of the access file
 * so a broken look cannot lock the GUI. A broken file is reported and left in place.
 */
public final class LookStore {
    public static final int SCHEMA = 1;

    /** {@code null} fields are unset. */
    public record Look(String alias, String group, String skin) {
        public static final Look EMPTY = new Look(null, null, null);

        public boolean empty() {
            return alias == null && group == null && skin == null;
        }

        public Look withAlias(String alias) {
            return new Look(alias, group, skin);
        }

        public Look withGroup(String group) {
            return new Look(alias, group, skin);
        }

        public Look withSkin(String skin) {
            return new Look(alias, group, skin);
        }
    }

    private final Path dir;
    private final Logger log;
    private final Map<String, Look> cache = new HashMap<>();
    private final Map<String, String> aliasOf = new HashMap<>();
    private final Set<String> broken = new HashSet<>();

    public LookStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    public synchronized List<String> loadAll() throws IOException {
        Files.createDirectories(dir);
        List<String> problems = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
            cache.clear();
            aliasOf.clear();
            broken.clear();
            for (Path file : files) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".json".length());
                if (!Ids.isValid(id)) {
                    problems.add(name);
                    continue;
                }
                try {
                    cache.put(id, parse(Files.readString(file, StandardCharsets.UTF_8)));
                } catch (RuntimeException | IOException | StackOverflowError e) {
                    broken.add(id);
                    problems.add(name);
                    log.warning("Look file " + name + " is broken and stays as it is: " + e.getMessage());
                }
            }
        }
        reindex();
        return problems;
    }

    public synchronized Look get(String id) {
        if (id == null || !Ids.isValid(id) || broken.contains(id)) return Look.EMPTY;
        return cache.getOrDefault(id, Look.EMPTY);
    }

    public synchronized boolean isBroken(String id) {
        return id != null && broken.contains(id);
    }

    /** The GUI this alias points at, or null. When two files claim it, the first id in order wins. */
    public synchronized String aliasOwner(String alias) {
        return alias == null ? null : aliasOf.get(alias);
    }

    public synchronized List<String> aliases() {
        return aliasOf.keySet().stream().sorted().toList();
    }

    /** GUIs whose group field is this id, in id order. */
    public synchronized List<String> members(String group) {
        if (group == null) return List.of();
        List<String> out = new ArrayList<>();
        for (var entry : cache.entrySet()) if (group.equals(entry.getValue().group())) out.add(entry.getKey());
        out.sort(String::compareTo);
        return out;
    }

    public synchronized void save(String id, Look look) throws IOException {
        if (!Ids.isValid(id)) throw new IllegalArgumentException("id");
        if (look != null) {
            if (look.alias() != null && !Ids.isValid(look.alias())) throw new IllegalArgumentException("alias");
            if (look.group() != null && !Ids.isValid(look.group())) throw new IllegalArgumentException("group");
            if (look.skin() != null && !Skins.isValid(look.skin())) throw new IllegalArgumentException("skin");
        }
        if (broken.contains(id)) throw new IOException("Not overwriting the broken look file " + id);
        if (look == null || look.empty()) {
            Files.deleteIfExists(dir.resolve(id + ".json"));
            cache.remove(id);
        } else {
            JsonObject root = new JsonObject();
            root.addProperty("schema", SCHEMA);
            if (look.alias() != null) root.addProperty("alias", look.alias());
            if (look.group() != null) root.addProperty("group", look.group());
            if (look.skin() != null) root.addProperty("skin", look.skin());
            AtomicFiles.write(dir.resolve(id + ".json"), GuiCodec.GSON.toJson(root));
            cache.put(id, look);
        }
        reindex();
    }

    /** Deletes the file, including a broken one, because the GUI itself is gone. Its name is the GUI id. */
    public synchronized void delete(String id) throws IOException {
        if (!Ids.isValid(id)) return;
        Files.deleteIfExists(dir.resolve(id + ".json"));
        cache.remove(id);
        broken.remove(id);
        reindex();
    }

    /**
     * Drops the group from every GUI that has it. A broken file is skipped, so it is not overwritten.
     * A failed save does not stop the others; the first failure is thrown at the end.
     */
    public synchronized void clearGroup(String group) throws IOException {
        IOException failure = null;
        for (String id : members(group)) {
            if (broken.contains(id)) continue;
            try {
                save(id, get(id).withGroup(null));
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    private void reindex() {
        aliasOf.clear();
        List<String> ids = new ArrayList<>(cache.keySet());
        ids.sort(String::compareTo);
        for (String id : ids) {
            String alias = cache.get(id).alias();
            if (alias != null) aliasOf.putIfAbsent(alias, id);
        }
    }

    private static Look parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.has("schema") && !root.get("schema").isJsonNull() && root.get("schema").getAsInt() != SCHEMA)
            throw new IllegalStateException("schema");
        return new Look(optionalId(root, "alias"), optionalId(root, "group"), optionalSkin(root, "skin"));
    }

    private static String optionalId(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) return null;
        String value = root.get(key).getAsString();
        if (!Ids.isValid(value)) throw new IllegalStateException(key);
        return value;
    }

    private static String optionalSkin(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) return null;
        String value = root.get(key).getAsString();
        if (!Skins.isValid(value)) throw new IllegalStateException(key);
        return value;
    }
}
