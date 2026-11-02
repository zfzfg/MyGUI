package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.GuiDiff;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * One folder per GUI under {@code versions/<id>/}. {@code guis/<id>.json} stays the released copy
 * that players receive, so a draft cannot reach them. Numbers are never reused.
 *
 * <p>A publishing save writes the version file, then the released GUI, then the index.
 * The index is last so a crash cannot mark a version released before its bytes are the live file.
 */
public final class VersionStore {
    /** Stored as the version message when an admin edits {@code guis/<id>.json} by hand. */
    public static final String HAND_MESSAGE = "Von Hand geändert";

    public enum Status { SAVED, UNCHANGED, TOO_MANY, NOT_FOUND, PROTECTED }

    public record Outcome(Status status, int version, boolean published) {}

    /** One row of {@code index.json}. Public fields so Gson can read the file back. */
    public static final class VersionMeta {
        public int v;
        public String message;
        public String by;
        public String byName;
        public String at;
        public String sha256;
        public String title;
        public int added, removed, changed, commands;
        public int commandCount, consoleCount;
    }

    static final class Index {
        int schema = 1;
        int next = 1;
        Integer released;
        List<VersionMeta> versions = new ArrayList<>();
    }

    private final Path dir;
    private final Logger log;
    private final Map<String, Index> indexes = new TreeMap<>();

    public VersionStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    /**
     * Loads every index. A GUI that has no history becomes version 1, already released.
     * A released file that no longer matches its hash becomes a new released version.
     */
    public synchronized List<String> loadAndAdopt(GuiStore guis) throws IOException {
        indexes.clear();
        Files.createDirectories(dir);
        List<String> problems = new ArrayList<>();
        try (Stream<Path> folders = Files.list(dir)) {
            for (Path folder : folders.filter(Files::isDirectory).toList()) {
                String id = folder.getFileName().toString();
                if (!Ids.isValid(id)) {
                    problems.add(id);
                    continue;
                }
                Path indexFile = folder.resolve("index.json");
                if (!Files.exists(indexFile)) continue;
                try {
                    Index index = GuiCodec.GSON.fromJson(Files.readString(indexFile, StandardCharsets.UTF_8), Index.class);
                    if (index == null || index.versions == null || index.schema > 1) throw new IOException("index");
                    if (index.next < 1) index.next = 1;
                    indexes.put(id, index);
                } catch (RuntimeException | IOException e) {
                    problems.add(id + "/index.json");
                    log.warning("Version index " + id + " skipped: " + e.getMessage());
                }
            }
        }
        for (String id : guis.ids()) {
            Optional<GuiDefinition> disk = guis.get(id);
            if (disk.isEmpty()) continue;
            String hash = hash(disk.get());
            Index index = indexes.get(id);
            if (index == null) {
                writeNew(disk.get(), null, null, null, true, null, guis::save);
            } else {
                VersionMeta released = meta(index, index.released == null ? -1 : index.released);
                if (released == null || !hash.equals(released.sha256)) {
                    Outcome out = writeNew(disk.get(), HAND_MESSAGE, null, null, true, null, guis::save);
                    if (out.status == Status.TOO_MANY) problems.add(id + " versions");
                }
            }
        }
        return problems;
    }

    public synchronized boolean has(String id) {
        return id != null && indexes.containsKey(id);
    }

    private Index index(String id) {
        return id == null ? null : indexes.get(id);
    }

    public synchronized int size() {
        return indexes.size();
    }

    public synchronized Set<String> ids() {
        return Set.copyOf(indexes.keySet());
    }

    public synchronized int latestNumber(String id) {
        Index index = index(id);
        return index == null ? 0 : highest(index);
    }

    /** Null when nothing is released, including a GUI that only has drafts. */
    public synchronized Integer releasedNumber(String id) {
        Index index = index(id);
        if (index == null || index.released == null) return null;
        return meta(index, index.released) == null ? null : index.released;
    }

    public synchronized int versionCount(String id) {
        Index index = index(id);
        return index == null ? 0 : index.versions.size();
    }

    public synchronized List<VersionMeta> history(String id) {
        Index index = index(id);
        if (index == null) return List.of();
        List<VersionMeta> copy = new ArrayList<>();
        for (VersionMeta meta : index.versions) copy.add(GuiCodec.GSON.fromJson(GuiCodec.GSON.toJson(meta), VersionMeta.class));
        copy.sort(Comparator.comparingInt((VersionMeta m) -> m.v).reversed());
        return copy;
    }

    public synchronized VersionMeta meta(String id, int version) {
        Index index = index(id);
        VersionMeta meta = index == null ? null : meta(index, version);
        return meta == null ? null : GuiCodec.GSON.fromJson(GuiCodec.GSON.toJson(meta), VersionMeta.class);
    }

    public synchronized Optional<GuiDefinition> latest(String id) {
        int n = latestNumber(id);
        return n == 0 ? Optional.empty() : read(id, n);
    }

    public synchronized Optional<GuiDefinition> released(String id) {
        Integer n = releasedNumber(id);
        return n == null ? Optional.empty() : read(id, n);
    }

    public synchronized Optional<GuiDefinition> get(String id, int version) {
        if (!Ids.isValid(id) || version <= 0 || indexes.get(id) == null || meta(indexes.get(id), version) == null)
            return Optional.empty();
        return read(id, version);
    }

    /** Tuples already stored in the latest and the released version. Unchanged ones skip the rights check. */
    public synchronized Set<String> knownTuples(String id) {
        Set<String> out = new HashSet<>();
        collect(out, latest(id).orElse(null));
        collect(out, released(id).orElse(null));
        return out;
    }

    public synchronized Set<String> releasedTuples(String id) {
        Set<String> out = new HashSet<>();
        collect(out, released(id).orElse(null));
        return out;
    }

    /**
     * Stores a new version when the normalized JSON changed.
     * {@code publish} runs only when this version becomes the one players see, before the index is written.
     */
    public synchronized Outcome save(GuiDefinition gui, String message, String by, String byName, boolean release,
                                     GuiDefinition baseline, Publisher publish) throws IOException {
        if (gui == null || !Ids.isValid(gui.id)) return new Outcome(Status.NOT_FOUND, 0, false);
        return writeNew(gui, message, by, byName, release, baseline, publish);
    }

    public synchronized Outcome release(String id, int version, Publisher publish) throws IOException {
        if (!Ids.isValid(id) || version <= 0) return new Outcome(Status.NOT_FOUND, version, false);
        Index index = indexes.get(id);
        if (index == null || meta(index, version) == null) return new Outcome(Status.NOT_FOUND, version, false);
        Optional<GuiDefinition> gui = read(id, version);
        if (gui.isEmpty()) return new Outcome(Status.NOT_FOUND, version, false);
        index.released = version;
        publish.publish(gui.get());
        writeIndex(id, index);
        return new Outcome(Status.SAVED, version, true);
    }

    /** Refuses the released version. Does not reuse its number. */
    public synchronized Outcome deleteOne(String id, int version) throws IOException {
        Index index = indexes.get(id);
        if (!Ids.isValid(id) || index == null || meta(index, version) == null) return new Outcome(Status.NOT_FOUND, version, false);
        if (index.released != null && index.released == version) return new Outcome(Status.PROTECTED, version, false);
        index.versions.removeIf(m -> m.v == version);
        Files.deleteIfExists(file(id, version));
        writeIndex(id, index);
        return new Outcome(Status.SAVED, version, false);
    }

    /** Drops every version except the released one and the newest. */
    public synchronized int deleteOld(String id) throws IOException {
        Index index = indexes.get(id);
        if (index == null) return 0;
        int latest = highest(index);
        int released = index.released == null ? -1 : index.released;
        List<VersionMeta> drop = new ArrayList<>();
        for (VersionMeta meta : index.versions) if (meta.v != latest && meta.v != released) drop.add(meta);
        for (VersionMeta meta : drop) {
            index.versions.remove(meta);
            Files.deleteIfExists(file(id, meta.v));
        }
        if (!drop.isEmpty()) writeIndex(id, index);
        return drop.size();
    }

    public synchronized boolean deleteGui(String id) throws IOException {
        if (!Ids.isValid(id)) return false;
        boolean had = indexes.remove(id) != null;
        Path folder = dir.resolve(id);
        if (Files.isDirectory(folder)) {
            try (Stream<Path> walk = Files.walk(folder)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
        }
        return had;
    }

    @FunctionalInterface
    public interface Publisher {
        void publish(GuiDefinition gui) throws IOException;
    }

    private Outcome writeNew(GuiDefinition gui, String message, String by, String byName, boolean release,
                             GuiDefinition baseline, Publisher publish) throws IOException {
        String id = gui.id;
        String hash = hash(gui);
        Index index = indexes.computeIfAbsent(id, key -> new Index());
        VersionMeta latest = meta(index, highest(index));
        if (latest != null && hash.equals(latest.sha256)) {
            if (release && (index.released == null || index.released != latest.v)) {
                index.released = latest.v;
                publish.publish(read(id, latest.v).orElse(gui));
                writeIndex(id, index);
                return new Outcome(Status.SAVED, latest.v, true);
            }
            return new Outcome(Status.UNCHANGED, latest.v, index.released != null && index.released == latest.v);
        }
        if (!makeRoom(id, index)) return new Outcome(Status.TOO_MANY, highest(index), false);
        int version = index.next++;
        VersionMeta meta = new VersionMeta();
        meta.v = version;
        meta.message = message == null || message.isBlank() ? null : message;
        meta.by = by;
        meta.byName = byName;
        meta.at = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        meta.sha256 = hash;
        meta.title = gui.title == null ? "" : gui.title;
        GuiDefinition previous = baseline != null ? baseline : (latest == null ? null : read(id, latest.v).orElse(null));
        GuiDiff.Changes diff = GuiDiff.between(previous, gui);
        meta.added = diff.added();
        meta.removed = diff.removed();
        meta.changed = diff.changed();
        meta.commands = diff.commands();
        meta.commandCount = count(gui, false);
        meta.consoleCount = count(gui, true);
        AtomicFiles.write(file(id, version), GuiCodec.toPrettyJson(gui));
        index.versions.add(meta);
        if (release) {
            index.released = version;
            publish.publish(gui);
        }
        writeIndex(id, index);
        return new Outcome(Status.SAVED, version, release);
    }

    private boolean makeRoom(String id, Index index) throws IOException {
        while (index.versions.size() >= Limits.MAX_VERSIONS_PER_GUI) {
            int latest = highest(index);
            int released = index.released == null ? -1 : index.released;
            VersionMeta victim = null;
            for (VersionMeta meta : index.versions) {
                if (meta.v == latest || meta.v == released) continue;
                if (meta.message != null && !meta.message.isBlank()) continue;
                if (victim == null || meta.v < victim.v) victim = meta;
            }
            if (victim == null) return false;
            index.versions.remove(victim);
            Files.deleteIfExists(file(id, victim.v));
        }
        return true;
    }

    private void writeIndex(String id, Index index) throws IOException {
        index.schema = 1;
        AtomicFiles.write(dir.resolve(id).resolve("index.json"), GuiCodec.GSON.toJson(index));
    }

    private Optional<GuiDefinition> read(String id, int version) {
        Path file = file(id, version);
        if (!Files.exists(file)) return Optional.empty();
        try {
            return Optional.of(GuiCodec.fromJson(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (IOException | GuiCodec.CodecException e) {
            log.warning("Version " + id + "/" + version + " unreadable: " + e.getMessage());
            return Optional.empty();
        }
    }

    private Path file(String id, int version) {
        return dir.resolve(id).resolve(version + ".json");
    }

    private static VersionMeta meta(Index index, int version) {
        if (index == null) return null;
        for (VersionMeta meta : index.versions) if (meta.v == version) return meta;
        return null;
    }

    private static int highest(Index index) {
        int max = 0;
        if (index != null) for (VersionMeta meta : index.versions) max = Math.max(max, meta.v);
        return max;
    }

    private static String hash(GuiDefinition gui) {
        return Chunks.sha256(GuiCodec.toJson(gui));
    }

    private static void collect(Set<String> into, GuiDefinition gui) {
        if (gui == null || gui.elements == null) return;
        for (Element element : gui.elements) {
            String tuple = GuiDiff.tuple(element);
            if (tuple != null) into.add(tuple);
        }
    }

    private static int count(GuiDefinition gui, boolean consoleOnly) {
        int n = 0;
        if (gui.elements == null) return 0;
        for (Element element : gui.elements) {
            if (GuiDiff.tuple(element) == null) continue;
            if (!consoleOnly || element.action.type == ActionType.RUN_CONSOLE) n++;
        }
        return n;
    }
}
