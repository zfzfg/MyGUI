package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Skins;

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
 * {@code look/<id>.json}: an optional alias, group and server-default design.
 * Kept out of the GUI file so a plugin update and a new version never touch it, and out of the access file
 * so a broken look cannot lock the GUI. A broken file is reported and left in place.
 */
public final class LookStore {
    public static final int SCHEMA = 1;

    /**
     * Largest look file refused on load. This store writes only the schema, an alias and a
     * group of at most 32 characters each and a skin id from {@link Skins}: well under
     * 256 bytes compact. 4 KiB leaves room for hand formatting, while a planted file past
     * it is refused by size alone, before it is read or parsed.
     */
    static final long MAX_FILE_BYTES = 4 * 1024L;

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
    private static final Pattern ALIAS_FIELD = Pattern.compile("\"alias\"\\s*:\\s*\"([^\"]*)\"");

    private final Map<String, Look> cache = new HashMap<>();
    private final Map<String, String> aliasOf = new HashMap<>();
    private final Set<String> broken = new HashSet<>();
    /** The alias a broken file still claims (id to alias), when it still reads as a valid id. */
    private final Map<String, String> brokenAliasOf = new HashMap<>();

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
            brokenAliasOf.clear();
            for (Path file : files) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".json".length());
                if (!Ids.isValid(id)) {
                    problems.add(name);
                    continue;
                }
                String json = null;
                try {
                    json = AtomicFiles.readString(file, MAX_FILE_BYTES);
                    cache.put(id, parse(json));
                } catch (RuntimeException | IOException | StackOverflowError e) {
                    broken.add(id);
                    String alias = json == null ? null : readableAlias(json);
                    if (alias != null) brokenAliasOf.put(id, alias);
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

    /**
     * The GUI whose broken look file still claims this alias, or null. Such an alias does not
     * resolve, but it is not free either: once the file is repaired it belongs to this GUI again.
     * When several broken files claim it, the first id in order wins, as in {@link #reindex()}.
     */
    public synchronized String brokenAliasOwner(String alias) {
        if (alias == null) return null;
        String owner = null;
        for (var entry : brokenAliasOf.entrySet()) {
            if (alias.equals(entry.getValue()) && (owner == null || entry.getKey().compareTo(owner) < 0)) owner = entry.getKey();
        }
        return owner;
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
        brokenAliasOf.remove(id);
        reindex();
    }

    /** Deletes the file, including a broken one, because the GUI itself is gone. Its name is the GUI id. */
    public synchronized void delete(String id) throws IOException {
        if (!Ids.isValid(id)) return;
        Files.deleteIfExists(dir.resolve(id + ".json"));
        cache.remove(id);
        broken.remove(id);
        brokenAliasOf.remove(id);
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

    /** The alias field as far as it still reads, or null. Only a claim reservation, never an active alias. */
    private static String readableAlias(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!(root.get("alias") instanceof JsonPrimitive aliasField) || !aliasField.isString()) return null;
            String alias = aliasField.getAsString();
            return Ids.isValid(alias) ? alias : null;
        } catch (RuntimeException | StackOverflowError e) {
            // A truncated file can still carry its alias value intact.
            var matcher = ALIAS_FIELD.matcher(json);
            String field = matcher.find() ? matcher.group(1) : null;
            return field != null && Ids.isValid(field) ? field : null;
        }
    }

    private static Look parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
        return new Look(optionalId(root, "alias"), optionalId(root, "group"), optionalSkin(root, "skin"));
    }

    private static String optionalId(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) return null;
        if (!(root.get(key) instanceof JsonPrimitive field) || !field.isString())
            throw new IllegalStateException(key);
        String value = field.getAsString();
        if (!Ids.isValid(value)) throw new IllegalStateException(key);
        return value;
    }

    private static String optionalSkin(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) return null;
        if (!(root.get(key) instanceof JsonPrimitive field) || !field.isString())
            throw new IllegalStateException(key);
        String value = field.getAsString();
        if (!Skins.isValid(value)) throw new IllegalStateException(key);
        return value;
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
