package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Spieleranpassungen als {@code players/<uuid>.json}:
 * {@code {"<gui>": {"<element>": {"style.color": "#FF..."}}}}.
 * Serverseitig, damit Admins sie einsehen und zurücksetzen können.
 */
public final class PlayerDataStore {
    private final Path dir;
    private final Map<UUID, JsonObject> cache = new HashMap<>();

    public PlayerDataStore(Path dir) {
        this.dir = dir;
    }

    public synchronized JsonObject forGui(UUID player, String guiId) {
        JsonObject all = load(player);
        return all.has(guiId) && all.get(guiId).isJsonObject() ? all.getAsJsonObject(guiId).deepCopy() : new JsonObject();
    }

    /** @param value Farbe oder {@code null} zum Zurücksetzen */
    public synchronized void set(UUID player, String guiId, String elementId, String path, String value) throws IOException {
        JsonObject all = load(player);
        JsonObject gui = child(all, guiId);
        JsonObject element = child(gui, elementId);
        if (value == null) element.remove(path);
        else element.addProperty(path, value);
        if (element.isEmpty()) gui.remove(elementId);
        if (gui.isEmpty()) all.remove(guiId);
        write(player, all);
    }

    public synchronized void reset(UUID player, String guiId) throws IOException {
        JsonObject all = load(player);
        if (guiId == null) all = new JsonObject();
        else all.remove(guiId);
        cache.put(player, all);
        write(player, all);
    }

    public synchronized void unload(UUID player) {
        cache.remove(player);
    }

    private JsonObject load(UUID player) {
        return cache.computeIfAbsent(player, p -> {
            Path f = dir.resolve(p + ".json");
            try {
                if (Files.isRegularFile(f)) {
                    var tree = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                    if (tree.isJsonObject()) return tree.getAsJsonObject();
                }
            } catch (IOException | RuntimeException ignored) {
                // defekte Datei: mit leeren Werten weitermachen, beim nächsten Speichern überschrieben
            }
            return new JsonObject();
        });
    }

    private void write(UUID player, JsonObject all) throws IOException {
        Files.createDirectories(dir);
        Path f = dir.resolve(player + ".json");
        try {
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
