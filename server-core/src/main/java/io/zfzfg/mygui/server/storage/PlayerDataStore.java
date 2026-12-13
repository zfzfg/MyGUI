package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.model.Style;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Spieleranpassungen als {@code players/<uuid>.json}:
 * {@code {"<gui>": {"<element>": {"style.color": "#FF..."}}}}.
 * Serverseitig, damit Admins sie einsehen und zurücksetzen können.
 */
public final class PlayerDataStore {
    /** Path of a field's last value. Not in {@code Style.PLAYER_EDITABLE}, so {@code gui.custom} can't write it. */
    public static final String VALUE = "value";
    /**
     * This player's design for one GUI. Not a valid element id, so colour and value entries cannot collide with it.
     * Absent means "follow the server". {@code flat} forces the plain look.
     */
    public static final String SKIN = "$skin";

    /**
     * Largest player file refused on load. This store writes compact JSON of validated
     * values only: at most {@link Limits#MAX_GUIS} GUI entries (the server refuses a new
     * GUI past that), each with a GUI id and element ids of at most 32 characters
     * ({@link Ids}), a skin id of at most 11 characters ({@link Skins}), at most
     * {@link Limits#MAX_ELEMENTS} elements, per element the four paths in
     * {@link Style#PLAYER_EDITABLE} (longest key 16 characters, colour values of at most
     * 9 characters) and one persisted value (a canonical number of at most 11 characters).
     * All of it is ASCII, so even a maximal file stays below 22 MiB compact; 32 MiB leaves
     * room for hand formatting, while a planted file past it is refused by size alone,
     * before it is read or parsed.
     */
    static final long MAX_FILE_BYTES = 32 * 1024 * 1024L;

    private final Path dir;
    private final Logger logger;
    private final Map<UUID, JsonObject> cache = new HashMap<>();
    /** Players whose file could not be read. It stays untouched until they rejoin, so an admin can repair it. */
    private final Set<UUID> broken = new HashSet<>();

    public PlayerDataStore(Path dir, Logger logger) {
        this.dir = dir;
        this.logger = logger;
    }

    public synchronized JsonObject forGui(UUID player, String guiId) {
        if (player == null) return new JsonObject();
        JsonObject all = load(player);
        return all.has(guiId) && all.get(guiId).isJsonObject() ? all.getAsJsonObject(guiId).deepCopy() : new JsonObject();
    }

    /** @param value Farbe oder {@code null} zum Zurücksetzen */
    public synchronized void set(UUID player, String guiId, String elementId, String path, String value) throws IOException {
        if (player == null) throw new IllegalArgumentException("player");
        if (!Ids.isValid(guiId)) throw new IllegalArgumentException("guiId");
        if (!Ids.isValid(elementId)) throw new IllegalArgumentException("elementId");
        if (path == null) throw new IllegalArgumentException("path");
        JsonObject all = load(player);
        JsonObject gui = child(all, guiId);
        JsonObject element = child(gui, elementId);
        if (value == null) element.remove(path);
        else element.addProperty(path, value);
        if (element.isEmpty()) gui.remove(elementId);
        if (gui.isEmpty()) all.remove(guiId);
        write(player, all);
    }

    /** The player's own design for this GUI, or null when they follow the server. An invalid value counts as unset. */
    public synchronized String skin(UUID player, String guiId) {
        if (player == null || !Ids.isValid(guiId)) return null;
        JsonObject gui = forGui(player, guiId);
        if (!gui.has(SKIN) || !gui.get(SKIN).isJsonPrimitive()) return null;
        String value = gui.get(SKIN).getAsString();
        return Skins.isValid(value) ? value : null;
    }

    /** {@code null} removes the personal design. Does not touch element colours or stored values. */
    public synchronized void setSkin(UUID player, String guiId, String skin) throws IOException {
        if (player == null) throw new IllegalArgumentException("player");
        if (!Ids.isValid(guiId) || (skin != null && !Skins.isValid(skin))) throw new IllegalArgumentException("skin");
        JsonObject all = load(player);
        JsonObject gui = child(all, guiId);
        if (skin == null) gui.remove(SKIN);
        else gui.addProperty(SKIN, skin);
        if (gui.isEmpty()) all.remove(guiId);
        write(player, all);
    }

    /** A field's last value. Skips the write when nothing changed, so closing a GUI costs no disk access. */
    public synchronized void setValue(UUID player, String guiId, String elementId, String value) throws IOException {
        if (player == null) throw new IllegalArgumentException("player");
        if (!Ids.isValid(guiId)) throw new IllegalArgumentException("guiId");
        if (!Ids.isValid(elementId)) throw new IllegalArgumentException("elementId");
        JsonObject all = load(player);
        if (all.get(guiId) instanceof JsonObject gui && gui.get(elementId) instanceof JsonObject element
                && element.get(VALUE) instanceof JsonPrimitive old && old.isString() && old.getAsString().equals(value)) return;
        set(player, guiId, elementId, VALUE, value);
    }

    public synchronized void reset(UUID player, String guiId) throws IOException {
        if (player == null) throw new IllegalArgumentException("player");
        JsonObject all = load(player);
        if (guiId == null) all = new JsonObject();
        else all.remove(guiId);
        cache.put(player, all);
        write(player, all);
    }

    public synchronized void unload(UUID player) {
        cache.remove(player);
        broken.remove(player);
    }

    private JsonObject load(UUID player) {
        return cache.computeIfAbsent(player, p -> {
            Path f = dir.resolve(p + ".json");
            try {
                var tree = JsonParser.parseString(AtomicFiles.readString(f, MAX_FILE_BYTES));
                // Copy here so a deeply nested file is broken at load, not on the first read or write that copies it.
                if (tree.isJsonObject()) return tree.getAsJsonObject().deepCopy();
                logger.warning("Player file " + f + " is no JSON object. It stays as it is and is not used.");
            } catch (NoSuchFileException e) {
                // Only a genuinely missing file is empty. Files.notExists also reports a path under a
                // regular file as missing, so the read itself decides: a missing file or parent lands
                // here, while a parent that is a file fails as a broken file below. A broken symlink
                // lands here too, so check without following links before calling it missing: present
                // without following links but absent through them is a broken file, not a missing one
                // a write may silently replace.
                if (!isBrokenSymlink(f)) return new JsonObject();
                logger.warning("Player file " + f + " is broken and stays as it is: " + e.getMessage());
            } catch (IOException | RuntimeException | StackOverflowError e) {
                logger.warning("Player file " + f + " is broken and stays as it is: " + e.getMessage());
            }
            broken.add(p);
            return new JsonObject();
        });
    }

    /** Present without following links but absent through them: a dangling link, not a missing file. */
    private static boolean isBrokenSymlink(Path f) {
        return Files.exists(f, LinkOption.NOFOLLOW_LINKS) && !Files.exists(f);
    }

    private void write(UUID player, JsonObject all) throws IOException {
        Path f = dir.resolve(player + ".json");
        if (broken.contains(player)) {
            // The caller already mutated the cached object: restore the empty placeholder instead
            // of dropping the cache, so the broken file is not re-read and re-logged on next access.
            cache.put(player, new JsonObject());
            throw new IOException("Not overwriting the broken file " + f);
        }
        if (isBrokenSymlink(f)) {
            // The link appeared after the load that cached this player as missing: report it
            // broken now, so the write neither replaces the link nor deletes it as an empty reset.
            logger.warning("Player file " + f + " is broken and stays as it is: symbolic link to a missing target");
            broken.add(player);
            cache.put(player, new JsonObject());
            throw new IOException("Not overwriting the broken file " + f);
        }
        try {
            Files.createDirectories(dir);
            if (all.isEmpty()) Files.deleteIfExists(f);
            else AtomicFiles.write(f, GuiCodec.GSON.toJson(all));
        } catch (IOException e) {
            // The cache already holds the new value: drop it so memory goes back to what the file says
            cache.remove(player);
            throw e;
        }
    }

    private static JsonObject child(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) parent.add(key, new JsonObject());
        return parent.getAsJsonObject(key);
    }
}
