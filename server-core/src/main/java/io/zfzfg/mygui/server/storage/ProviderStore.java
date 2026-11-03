package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * What plugins shipped: {@code providers/<id>.base.json} holds the file as it came from the jar, so its hash stays
 * the same across schema upgrades, and {@code providers/<id>.meta.json} names owner, hash and plugin version.
 * A broken pair is reported and left in place. Such a GUI gets no updates until an admin fixes it.
 */
public final class ProviderStore {
    private static final String BASE = ".base.json", META = ".meta.json";

    /** @param sha256 of the base file's bytes */
    public record Entry(String owner, String sha256, String pluginVersion, GuiDefinition base) {}

    private final Path dir;
    private final Logger log;
    private final Map<String, Entry> entries = new HashMap<>();
    /** Id to owner. The owner is null when the meta file is the broken part. */
    private final Map<String, String> broken = new HashMap<>();

    public ProviderStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    public synchronized List<String> loadAll() throws IOException {
        entries.clear();
        broken.clear();
        Files.createDirectories(dir);
        TreeSet<String> ids = new TreeSet<>();
        List<String> problems = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                String suffix = name.endsWith(BASE) ? BASE : name.endsWith(META) ? META : null;
                if (suffix == null) continue;
                String id = name.substring(0, name.length() - suffix.length());
                if (Ids.isValid(id)) ids.add(id);
                else problems.add("providers/" + name);
            }
        }
        for (String id : ids) {
            String owner = null;
            try {
                JsonObject meta = JsonParser.parseString(Files.readString(metaFile(id), StandardCharsets.UTF_8)).getAsJsonObject();
                owner = meta.get("owner").getAsString();
                String hash = meta.get("sha256").getAsString();
                String version = meta.has("pluginVersion") ? meta.get("pluginVersion").getAsString() : null;
                String raw = Files.readString(baseFile(id), StandardCharsets.UTF_8);
                if (!hash.equals(Chunks.sha256(raw))) throw new IOException("the base file doesn't match its hash");
                entries.put(id, new Entry(owner, hash, version, decode(raw)));
            } catch (IOException | RuntimeException | GuiCodec.CodecException e) {
                broken.put(id, owner);
                problems.add("providers/" + id);
                log.warning("Provider files of " + id + " are broken, it gets no updates until they are fixed: " + e.getMessage());
            }
        }
        return problems;
    }

    /** A plugin's file without a policy releases nothing. Never null afterwards, so it can't read as a GUI without a plugin. */
    public static GuiDefinition decode(String raw) throws GuiCodec.CodecException {
        GuiDefinition gui = GuiCodec.fromJson(raw);
        if (gui.editPolicy == null) gui.editPolicy = new EditPolicy();
        return gui;
    }

    public synchronized Optional<Entry> get(String id) {
        Entry entry = id == null ? null : entries.get(id);
        if (entry == null) return Optional.empty();
        return Optional.of(new Entry(entry.owner, entry.sha256, entry.pluginVersion, GuiCodec.copy(entry.base)));
    }

    public synchronized boolean isBroken(String id) {
        return id != null && broken.containsKey(id);
    }

    /** Whether a plugin ever shipped this GUI, also when its files are broken. */
    public synchronized boolean known(String id) {
        return id != null && (entries.containsKey(id) || broken.containsKey(id));
    }

    /** Null when no plugin shipped it or the file naming the owner is broken. */
    public synchronized String owner(String id) {
        if (id == null) return null;
        Entry entry = entries.get(id);
        return entry != null ? entry.owner : broken.get(id);
    }

    /** The base goes first: a crash in between leaves a pair that is reported, not one that passes for the old file. */
    public synchronized void save(String id, String raw, String owner, String pluginVersion) throws IOException, GuiCodec.CodecException {
        if (!Ids.isValid(id)) throw new IllegalArgumentException("invalid id");
        GuiDefinition base = decode(raw);
        String hash = Chunks.sha256(raw);
        JsonObject meta = new JsonObject();
        meta.addProperty("owner", owner);
        meta.addProperty("sha256", hash);
        meta.addProperty("pluginVersion", pluginVersion);
        AtomicFiles.write(baseFile(id), raw);
        AtomicFiles.write(metaFile(id), GuiCodec.GSON.toJson(meta));
        entries.put(id, new Entry(owner, hash, pluginVersion, base));
        broken.remove(id);
    }

    public synchronized void delete(String id) throws IOException {
        if (!Ids.isValid(id)) return;
        Files.deleteIfExists(metaFile(id));
        Files.deleteIfExists(baseFile(id));
        entries.remove(id);
        broken.remove(id);
    }

    private Path baseFile(String id) {
        return dir.resolve(id + BASE);
    }

    private Path metaFile(String id) {
        return dir.resolve(id + META);
    }
}
