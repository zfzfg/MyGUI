package io.zfzfg.mygui.client.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.MenuKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One personal key file per server, {@code mygui-keys/<serverId>.json}.
 * A broken file is left in place and is never overwritten, so a damaged id cannot be replaced by a guess.
 */
public final class MenuKeyFile {
    public static final int SCHEMA = 1;
    /** Null means the player turned that menu off, so it has to be written, not dropped. */
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    /** {@code broken} means the file is still on disk and must not be written. A missing file is empty and not broken. */
    public record Data(String name, String hintHash, Map<String, MenuKey.Chord> overrides, boolean broken) {}

    private MenuKeyFile() {}

    /** The file name is the canonical UUID. Anything else is not a file name. */
    public static boolean validServerId(String id) {
        if (id == null || id.isBlank()) return false;
        try {
            return UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static Path file(Path dir, String serverId) {
        if (dir == null || !validServerId(serverId)) return null;
        return dir.resolve(serverId + ".json");
    }

    public static Data read(Path file) {
        if (file == null || !Files.isRegularFile(file)) return new Data("", "", Map.of(), false);
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("schema") && !root.get("schema").isJsonNull() && root.get("schema").getAsInt() != SCHEMA)
                return broken();
            String name = text(root, "name");
            String hint = text(root, "hintHash");
            if (name == null || hint == null) return broken();
            Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
            if (root.has("overrides") && !root.get("overrides").isJsonNull()) {
                if (!root.get("overrides").isJsonObject()) return broken();
                for (var entry : root.getAsJsonObject("overrides").entrySet()) {
                    if (MenuKey.kindOf(entry.getKey()) == null || !entry.getValue().isJsonObject()) return broken();
                    MenuKey.Chord chord = MenuKey.fromJson(entry.getValue().getAsJsonObject());
                    if (chord == null) return broken();
                    overrides.put(entry.getKey(), chord);
                }
            }
            return new Data(name == null ? "" : name, hint == null ? "" : hint, Map.copyOf(overrides), false);
        } catch (IOException | RuntimeException e) {
            return broken();
        }
    }

    /**
     * Writes through a temporary file. Returns false when the id is not a UUID, the current file is broken,
     * or the disk rejects the write. The previous file stays.
     */
    public static boolean write(Path dir, String serverId, String name, String hintHash, Map<String, MenuKey.Chord> overrides, Set<String> published) {
        Path target = file(dir, serverId);
        if (target == null) return false;
        if (read(target).broken) return false;
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.addProperty("name", name == null ? "" : name);
        root.addProperty("hintHash", hintHash == null ? "" : hintHash);
        JsonObject rows = new JsonObject();
        for (var entry : MenuKeyPlan.prune(overrides, published).entrySet()) rows.add(entry.getKey(), MenuKey.toJson(entry.getValue()));
        root.add("overrides", rows);
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(serverId + ".json.tmp");
            Files.writeString(tmp, JSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static Data broken() {
        return new Data("", "", Map.of(), true);
    }

    private static String text(JsonObject root, String key) {
        if (!root.has(key) || root.get(key).isJsonNull()) return "";
        JsonElement value = root.get(key);
        return value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
