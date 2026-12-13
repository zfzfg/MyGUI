package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiBundleCheck;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.ProvidedGuiMerge;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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
    public record Entry(String owner, String sha256, String pluginVersion, GuiDefinition base, List<ProvidedGuiMerge.Note> notes) {}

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
        Files.createDirectories(dir);
        TreeSet<String> ids = new TreeSet<>();
        // Keyed by filename, so invalid names and broken pairs interleave in filename order.
        Map<String, String> problems = new TreeMap<>();
        Map<String, String> firstFileOf = new HashMap<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.sorted().toList();
            entries.clear();
            broken.clear();
            for (Path file : files) {
                String name = file.getFileName().toString();
                String suffix = name.endsWith(BASE) ? BASE : name.endsWith(META) ? META : null;
                if (suffix == null) continue;
                String id = name.substring(0, name.length() - suffix.length());
                if (Ids.isValid(id)) {
                    ids.add(id);
                    firstFileOf.putIfAbsent(id, name);
                } else problems.put(name, "providers/" + name);
            }
        }
        for (String id : ids) {
            String owner = null;
            try {
                JsonObject meta = JsonParser.parseString(readBounded(metaFile(id))).getAsJsonObject();
                owner = ownerOf(meta);
                String hash = requiredString(meta, "sha256");
                String version = optionalString(meta, "pluginVersion");
                String raw = readBounded(baseFile(id));
                if (!hash.equals(Chunks.sha256(raw))) throw new IOException("the base file doesn't match its hash");
                entries.put(id, new Entry(owner, hash, version, decodeFor(raw, id), notes(meta)));
            } catch (IOException | RuntimeException | GuiCodec.CodecException | StackOverflowError e) {
                broken.put(id, owner);
                problems.put(firstFileOf.getOrDefault(id, id + BASE), "providers/" + id);
                log.warning("Provider files of " + id + " are broken, it gets no updates until they are fixed: " + e.getMessage());
            }
        }
        return new ArrayList<>(problems.values());
    }

    public static GuiDefinition decode(String raw) throws GuiCodec.CodecException {
        if (raw == null) throw new GuiCodec.CodecException("mygui.error.json_invalid", "empty");
        return GuiBundleCheck.decode(raw);
    }

    /** The filename id is the key downstream, so the base file must name the same GUI, as in GuiStore. */
    private static GuiDefinition decodeFor(String raw, String id) throws GuiCodec.CodecException {
        GuiDefinition base = decode(raw);
        if (!id.equals(base.id)) throw new GuiCodec.CodecException("mygui.validation.gui_id", String.valueOf(base.id));
        return base;
    }

    /** The owner a meta file names. A blank or non-string owner is broken, as save() rejects it. */
    private static String ownerOf(JsonObject meta) throws IOException {
        if (!(meta.get("owner") instanceof JsonPrimitive owner) || !owner.isString())
            throw new IOException("the provider owner is not a string");
        String name = owner.getAsString();
        if (name.isBlank()) throw new IOException("the provider owner is blank");
        return name;
    }

    /** Gson coerces numbers, booleans and single-element arrays in getAsString, so only a string primitive counts. */
    private static String requiredString(JsonObject meta, String key) throws IOException {
        if (!(meta.get(key) instanceof JsonPrimitive field) || !field.isString())
            throw new IOException("the provider " + key + " is not a string");
        return field.getAsString();
    }

    /** Absent or explicit null is unset, as in the sibling stores. Any other non-string value is broken. */
    private static String optionalString(JsonObject meta, String key) throws IOException {
        JsonElement field = meta.get(key);
        if (field == null || field.isJsonNull()) return null;
        if (!(field instanceof JsonPrimitive primitive) || !primitive.isString())
            throw new IOException("the provider " + key + " is not a string");
        return primitive.getAsString();
    }

    /** Only a report for the admin. Something unreadable here leaves the provider files usable. */
    private static List<ProvidedGuiMerge.Note> notes(JsonObject meta) {
        List<ProvidedGuiMerge.Note> out = new ArrayList<>();
        if (!(meta.get("notes") instanceof JsonArray rows)) return out;
        for (JsonElement row : rows) {
            if (!(row instanceof JsonObject note) || !(note.get("key") instanceof JsonPrimitive key) || !key.isString()) continue;
            List<String> args = new ArrayList<>();
            if (note.get("args") instanceof JsonArray values)
                for (JsonElement value : values) if (value instanceof JsonPrimitive text && text.isString()) args.add(text.getAsString());
            out.add(new ProvidedGuiMerge.Note(key.getAsString(), List.copyOf(args), ""));
        }
        return List.copyOf(out);
    }

    /** A deep copy with immutable args, so neither the caller nor a get() result can change the stored entry. */
    private static List<ProvidedGuiMerge.Note> immutableNotes(List<ProvidedGuiMerge.Note> notes) {
        List<ProvidedGuiMerge.Note> out = new ArrayList<>(notes.size());
        for (ProvidedGuiMerge.Note note : notes)
            out.add(new ProvidedGuiMerge.Note(note.key(), List.copyOf(note.args()), note.text()));
        return List.copyOf(out);
    }

    public static JsonObject noteTree(ProvidedGuiMerge.Note note) {
        JsonObject tree = new JsonObject();
        tree.addProperty("key", note.key());
        JsonArray args = new JsonArray();
        note.args().forEach(args::add);
        tree.add("args", args);
        return tree;
    }

    public synchronized Optional<Entry> get(String id) {
        Entry entry = id == null ? null : entries.get(id);
        if (entry == null) return Optional.empty();
        return Optional.of(new Entry(entry.owner, entry.sha256, entry.pluginVersion, GuiCodec.copy(entry.base), immutableNotes(entry.notes)));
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
        save(id, raw, owner, pluginVersion, List.of());
    }

    /** @param notes what this update dropped, kept until the next one */
    public synchronized void save(String id, String raw, String owner, String pluginVersion, List<ProvidedGuiMerge.Note> notes) throws IOException, GuiCodec.CodecException {
        if (!Ids.isValid(id)) throw new IllegalArgumentException("invalid id");
        if (owner == null || owner.isBlank()) throw new IllegalArgumentException("invalid owner");
        if (notes == null) throw new IllegalArgumentException("invalid notes");
        for (ProvidedGuiMerge.Note note : notes) {
            if (note == null || note.key() == null || note.args() == null)
                throw new IllegalArgumentException("invalid note");
            for (String arg : note.args())
                if (arg == null) throw new IllegalArgumentException("invalid note arg");
        }
        List<ProvidedGuiMerge.Note> storedNotes = immutableNotes(notes);
        GuiDefinition base = decodeFor(raw, id);
        String hash = Chunks.sha256(raw);
        JsonObject meta = new JsonObject();
        meta.addProperty("owner", owner);
        meta.addProperty("sha256", hash);
        meta.addProperty("pluginVersion", pluginVersion);
        if (!storedNotes.isEmpty()) {
            JsonArray rows = new JsonArray();
            storedNotes.forEach(note -> rows.add(noteTree(note)));
            meta.add("notes", rows);
        }
        String metaJson = GuiCodec.GSON.toJson(meta);
        AtomicFiles.write(baseFile(id), raw);
        try {
            AtomicFiles.write(metaFile(id), metaJson);
        } catch (IOException e) {
            noteMetaFailure(id, hash, base, e);
            throw e;
        }
        entries.put(id, new Entry(owner, hash, pluginVersion, base, storedNotes));
        broken.remove(id);
    }

    /**
     * The base is already replaced, so memory has to say what {@link #loadAll} would say about the pair on disk.
     * Without this it keeps serving the old entry while the files no longer belong together.
     */
    private void noteMetaFailure(String id, String hash, GuiDefinition base, IOException failure) {
        String owner = null;
        try {
            JsonObject diskMeta = JsonParser.parseString(readBounded(metaFile(id))).getAsJsonObject();
            owner = ownerOf(diskMeta);
            String diskHash = requiredString(diskMeta, "sha256");
            String version = optionalString(diskMeta, "pluginVersion");
            if (hash.equals(diskHash)) {
                entries.put(id, new Entry(owner, diskHash, version, base, notes(diskMeta)));
                broken.remove(id);
                return;
            }
        } catch (IOException | RuntimeException | StackOverflowError e) {
            // The owner stays as far as the meta file got us, as in loadAll.
        }
        entries.remove(id);
        broken.put(id, owner);
        log.warning("Provider files of " + id + " are broken, it gets no updates until they are fixed: " + failure.getMessage());
    }

    public synchronized void delete(String id) throws IOException {
        if (!Ids.isValid(id)) return;
        try {
            Files.deleteIfExists(metaFile(id));
            Files.deleteIfExists(baseFile(id));
        } catch (IOException e) {
            noteDeleteFailure(id, e);
            throw e;
        }
        entries.remove(id);
        broken.remove(id);
    }

    /**
     * One file may already be gone when the other cannot be removed, so memory has to say what
     * {@link #loadAll} would say about the files that remain. Without this it keeps serving the
     * old entry while the pair on disk is incomplete.
     */
    private void noteDeleteFailure(String id, IOException failure) {
        if (!Files.exists(baseFile(id), LinkOption.NOFOLLOW_LINKS) && !Files.exists(metaFile(id), LinkOption.NOFOLLOW_LINKS)) {
            entries.remove(id);
            broken.remove(id);
            return;
        }
        String owner = null;
        try {
            JsonObject meta = JsonParser.parseString(readBounded(metaFile(id))).getAsJsonObject();
            owner = ownerOf(meta);
            String hash = requiredString(meta, "sha256");
            String version = optionalString(meta, "pluginVersion");
            String raw = readBounded(baseFile(id));
            if (!hash.equals(Chunks.sha256(raw))) throw new IOException("the base file doesn't match its hash");
            entries.put(id, new Entry(owner, hash, version, decodeFor(raw, id), notes(meta)));
            broken.remove(id);
            return;
        } catch (IOException | RuntimeException | GuiCodec.CodecException | StackOverflowError e) {
            // The owner stays as far as the meta file got us, as in loadAll.
        }
        entries.remove(id);
        broken.put(id, owner);
        log.warning("Provider files of " + id + " are broken, it gets no updates until they are fixed: " + failure.getMessage());
    }

    /**
     * Refuses an oversized file by size alone, before it is read, hashed or parsed, as in
     * {@link GuiStore#loadAll} and {@link VersionStore}: one planted file must not exhaust
     * memory at startup or during a resync after a failed write or delete.
     */
    private static String readBounded(Path file) throws IOException {
        if (Files.size(file) > GuiStore.MAX_STORED_BYTES)
            throw new IOException("provider file larger than " + GuiStore.MAX_STORED_BYTES + " bytes: " + file);
        return AtomicFiles.readString(file);
    }

    private Path baseFile(String id) {
        return dir.resolve(id + BASE);
    }

    private Path metaFile(String id) {
        return dir.resolve(id + META);
    }
}
