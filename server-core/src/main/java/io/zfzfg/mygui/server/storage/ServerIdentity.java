package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * {@code server.json} names this server for the client's personal key file.
 * The id is a label, not a secret. A broken file is reported and left in place, and keys stay off
 * until it is valid again, so a damaged id cannot attach these menus to someone else's saved keys.
 */
public final class ServerIdentity {
    public static final int SCHEMA = 1;

    /**
     * Largest server file refused on load. This store writes only the schema and a UUID of
     * 36 characters: well under 256 bytes compact. 4 KiB leaves room for hand formatting,
     * while a planted file past it is refused by size alone, before it is read or parsed.
     */
    static final long MAX_FILE_BYTES = 4 * 1024L;

    private final Path file;
    private final Logger log;
    private String id;

    public ServerIdentity(Path file, Logger log) {
        this.file = file;
        this.log = log;
    }

    /** Null when the file is missing a valid id. Call {@link #load()} first. */
    public synchronized String id() {
        return id;
    }

    public synchronized List<String> load() {
        id = null;
        // No-follow: a broken symlink is a broken file to report and preserve,
        // not a missing one a rewrite may silently replace.
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            String created = UUID.randomUUID().toString();
            try {
                AtomicFiles.write(file, "{\"schema\":" + SCHEMA + ",\"id\":\"" + created + "\"}");
                id = created;
                return List.of();
            } catch (IOException e) {
                log.warning("Could not create server.json, menu keys stay off: " + e.getMessage());
                return List.of("server.json");
            }
        }
        try {
            String text = AtomicFiles.readString(file, MAX_FILE_BYTES);
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
            if (!root.has("id") || !root.get("id").isJsonPrimitive()) throw new IllegalStateException("id");
            String value = root.get("id").getAsString();
            if (!value.equals(UUID.fromString(value).toString())) throw new IllegalStateException("id");
            id = value;
            return List.of();
        } catch (RuntimeException | IOException | StackOverflowError e) {
            log.warning("server.json is broken and stays as it is. Menu keys stay off: " + e.getMessage());
            return List.of("server.json");
        }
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
