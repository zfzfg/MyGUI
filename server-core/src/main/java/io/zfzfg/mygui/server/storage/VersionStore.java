package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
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
import java.math.BigDecimal;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One folder per GUI under {@code versions/<id>/}. {@code guis/<id>.json} stays the released copy
 * that players receive, so a draft cannot reach them. Numbers are never reused.
 *
 * <p>A publishing save writes the version file, then the released GUI, then the index.
 * The index is last so a crash cannot mark a version released before its bytes are the live file.
 * Version files are deleted only after the index stopped naming them. When a step fails, the index in
 * memory goes back to what the disk says. A broken or missing index is rebuilt from the version files.
 */
public final class VersionStore {
    /** Stored as the version message when an admin edits {@code guis/<id>.json} by hand. */
    public static final String HAND_MESSAGE = "Von Hand geändert";

    private static final Pattern VERSION_FILE = Pattern.compile("(\\d{1,9})\\.json");

    /** Largest version number a version file name can hold, see {@link #VERSION_FILE}. */
    private static final int MAX_VERSION_NUMBER = 999_999_999;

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
        /** Hash of the plugin file this version was built on. Null on GUIs no plugin ships and on hand-edited versions. */
        public String baseHash;
    }

    static final class Index {
        int schema = 1;
        int next = 1;
        Integer released;
        // No initializer: a missing field must stay null so readIndex rejects it as broken.
        // An empty list would look like a valid empty history and let the next save reuse (overwrite) version 1.
        List<VersionMeta> versions;
    }

    private final Path dir;
    private final Logger log;
    private final Map<String, Index> indexes = new TreeMap<>();
    /** Fingerprint of each version file already reported unreadable, keyed by {@code id/version}. */
    private final Map<String, ReportedUnreadable> reportedUnreadable = new HashMap<>();
    /** Fingerprint of each history folder link already reported, keyed by GUI id: one warning per unchanged link, not per version read. */
    private final Map<String, ReportedUnreadable> reportedLinkedFolder = new HashMap<>();

    private record ReportedUnreadable(long size, FileTime modified) {}

    public VersionStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    /**
     * True only for a real folder, never for a symlink to one: a history must stay inside
     * the store, so a linked folder is handled like the regular file that blocks it.
     */
    private static boolean isRealDirectory(Path folder) {
        return Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS);
    }

    /** Fails before a write when a non-folder entry (regular file, symlink, ...) blocks the history folder. */
    private void requireRealHistoryFolder(String id) throws IOException {
        Path folder = dir.resolve(id);
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS) && !isRealDirectory(folder))
            throw new IOException("Refusing to write version history through non-directory entry: " + folder);
    }

    /**
     * Loads every index. A GUI that has no history becomes version 1, already released.
     * A released file that no longer matches its hash becomes a new released version.
     */
    public synchronized List<String> loadAndAdopt(GuiStore guis) throws IOException {
        Files.createDirectories(dir);
        // Grouped by root entry name so adopt problems join the folder phase in folder order,
        // not after it; problems of one entry keep their order (index before versions).
        Map<String, List<String>> problems = new TreeMap<>();
        // Names of non-folder entries in the root (regular files, symlinks): already reported
        // by name below, so adoption must not report the same entry again when it fails on the
        // entry blocking its folder.
        Set<String> blockedByFile = new HashSet<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> entries = stream.sorted().toList();
            indexes.clear();
            for (Path folder : entries) {
                String id = folder.getFileName().toString();
                if (!isRealDirectory(folder)) {
                    addProblem(problems, id, id);
                    blockedByFile.add(id);
                    continue;
                }
                if (!Ids.isValid(id)) {
                    addProblem(problems, id, id);
                    continue;
                }
                Path indexFile = folder.resolve("index.json");
                try {
                    // No-follow: a broken symlink at this path is a broken index to rebuild
                    // and preserve, not a missing one a rewrite may silently replace.
                    if (Files.exists(indexFile, LinkOption.NOFOLLOW_LINKS)) {
                        indexes.put(id, readIndex(indexFile));
                    } else if (!versionNumbers(folder).isEmpty()) {
                        addProblem(problems, id, id + "/index.json");
                        log.warning("Version index " + id + " is missing and gets rebuilt");
                        rebuildOrSkip(id, folder, guis, problems);
                    }
                } catch (RuntimeException | IOException e) {
                    addProblem(problems, id, id + "/index.json");
                    log.warning("Version index " + id + " is broken and gets rebuilt: " + e.getMessage());
                    rebuildOrSkip(id, folder, guis, problems);
                }
            }
        }
        for (String id : guis.ids()) {
            if (blockedByFile.contains(id)) continue;
            try {
                adopt(id, guis, problems);
            } catch (IOException e) {
                // One GUI that cannot be written does not stop the others from loading
                addProblem(problems, id, id + " versions");
                log.warning("GUI " + id + " could not join the version history: " + e.getMessage());
            }
        }
        return problems.values().stream().flatMap(List::stream).toList();
    }

    private static void addProblem(Map<String, List<String>> problems, String root, String problem) {
        // Folder phase, rebuild and adopt can hit the same failure; report each problem once.
        List<String> reported = problems.computeIfAbsent(root, k -> new ArrayList<>());
        if (!reported.contains(problem)) reported.add(problem);
    }

    private void adopt(String id, GuiStore guis, Map<String, List<String>> problems) throws IOException {
        // Blocked entries never reach here from loadAndAdopt; this keeps a folder swapped
        // for a link between the folder phase and adoption from being read or written through.
        requireRealHistoryFolder(id);
        Optional<GuiDefinition> disk = guis.get(id);
        if (disk.isEmpty()) return;
        String hash = hash(disk.get());
        Index index = indexes.get(id);
        keepingIndexOnFailure(id, () -> {
            if (index == null) {
                Path folder = dir.resolve(id);
                if (isRealDirectory(folder) && !versionNumbers(folder).isEmpty()) {
                    // The rebuild could not write its index, so the history on disk is unknown here.
                    // Storing now would have to guess a number; leave every file untouched instead
                    // and let the next start rebuild the index.
                    if (!problems.getOrDefault(id, List.of()).contains(id + " versions")) addProblem(problems, id, id + " versions");
                    log.warning("GUI " + id + " keeps its version files untouched until its index can be rebuilt");
                    return null;
                }
                writeNew(disk.get(), null, null, null, true, null, guis::save);
            } else {
                VersionMeta released = meta(index, index.released == null ? -1 : index.released);
                if (released != null && hash.equals(released.sha256)) {
                    // The live file is the released copy and matches its stored hash, so a version
                    // file deleted by hand can be rewritten from it under the same number. That
                    // includes the latest version when it is the released one. A missing draft has
                    // a different hash and is never fabricated from the live file, and an existing
                    // file, directory or link stays untouched, as on the save path. A failed write throws
                    // and is reported for this GUI only by the caller.
                    Path releasedFile = file(id, released.v);
                    if (!Files.exists(releasedFile, LinkOption.NOFOLLOW_LINKS)) AtomicFiles.write(releasedFile, GuiCodec.toPrettyJson(disk.get()));
                } else if (released != null && !hash.equals(released.sha256) && read(id, released.v).map(VersionStore::hash).filter(hash::equals).isPresent()) {
                    // Same GUI, read through a newer schema: the format moved on, nobody edited anything
                    for (VersionMeta meta : index.versions) read(id, meta.v).ifPresent(gui -> meta.sha256 = hash(gui));
                    writeIndex(id, index);
                } else if (released == null || !hash.equals(released.sha256)) {
                    Outcome out = writeNew(disk.get(), HAND_MESSAGE, null, null, true, null, guis::save);
                    if (out.status == Status.TOO_MANY) addProblem(problems, id, id + " versions");
                }
            }
            return null;
        });
    }

    private static Index readIndex(Path file) throws IOException {
        // Refuse an oversized index by size alone, before reading or parsing it whole:
        // the caller rebuilds from the bounded version files and preserves this file,
        // so one planted index cannot exhaust memory or hang startup.
        if (Files.size(file) > GuiStore.MAX_STORED_BYTES)
            throw new IOException("index larger than " + GuiStore.MAX_STORED_BYTES + " bytes");
        String json = AtomicFiles.readString(file);
        requireIndexTypes(json);
        Index index = GuiCodec.GSON.fromJson(json, Index.class);
        if (index == null || index.versions == null || index.versions.contains(null) || index.schema != 1) throw new IOException("index");
        // Version numbers start at 1 and a version file name holds at most 9 digits, so anything
        // outside that range (or repeated) can never come back from a rebuild. Counting it here
        // would invent phantom history rows and could overflow the next-number arithmetic below.
        Set<Integer> seen = new HashSet<>();
        for (VersionMeta meta : index.versions) {
            if (meta.v < 1 || meta.v > MAX_VERSION_NUMBER || !seen.add(meta.v)) throw new IOException("index");
        }
        // The released pointer must name one of those rows; null (nothing released) stays valid, and a
        // row whose file an admin deleted by hand still loads here and is restored from the live file in adopt.
        if (index.released != null && !seen.contains(index.released)) throw new IOException("index");
        if (index.next > MAX_VERSION_NUMBER + 1) throw new IOException("index");
        // One past the largest version is only the past-the-end marker of a history that already
        // holds that largest version. With any smaller highest version the next save would
        // allocate a 10-digit number whose file name no restart can read back.
        if (index.next == MAX_VERSION_NUMBER + 1 && highest(index) < MAX_VERSION_NUMBER) throw new IOException("index");
        index.next = Math.max(Math.max(index.next, 1), highest(index) + 1);
        // A crash can land a version file before its index update. That number stays taken, as in rebuild,
        // so the next save cannot overwrite the only copy the crashed write left behind.
        for (int number : versionNumbers(file.getParent()))
            index.next = Math.max(index.next, number + 1);
        return index;
    }

    /**
     * Gson parses string numbers ("3") and coerces numbers or booleans into String fields, so a
     * hand-edited index with wrong types would load as trusted instead of being rebuilt from the
     * version files. A present field must have the JSON type the writer emits; a missing or null
     * field keeps the meaning the checks in {@link #readIndex} already gave it. Unknown fields stay ignored.
     */
    private static void requireIndexTypes(String json) throws IOException {
        JsonElement tree;
        try {
            tree = JsonParser.parseString(json);
        } catch (RuntimeException | StackOverflowError e) {
            throw new IOException("index");
        }
        if (!(tree instanceof JsonObject root)) throw new IOException("index");
        requireIntegral(root, "schema");
        requireIntegral(root, "next");
        requireIntegral(root, "released");
        JsonElement versions = root.get("versions");
        if (versions == null || versions.isJsonNull()) return;
        if (!(versions instanceof JsonArray rows)) throw new IOException("index");
        for (JsonElement row : rows) {
            if (row.isJsonNull()) continue;
            if (!(row instanceof JsonObject meta)) throw new IOException("index");
            for (String field : List.of("v", "added", "removed", "changed", "commands", "commandCount", "consoleCount"))
                requireIntegral(meta, field);
            for (String field : List.of("message", "by", "byName", "at", "sha256", "title", "baseHash"))
                requireString(meta, field);
        }
    }

    private static void requireIntegral(JsonObject object, String key) throws IOException {
        JsonElement field = object.get(key);
        if (field == null || field.isJsonNull()) return;
        if (!(field instanceof JsonPrimitive primitive) || !primitive.isNumber()) throw new IOException("index");
        try {
            var value = new BigDecimal(primitive.getAsNumber().toString());
            if (value.stripTrailingZeros().scale() > 0) throw new IOException("index");
            value.intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IOException("index");
        }
    }

    private static void requireString(JsonObject object, String key) throws IOException {
        JsonElement field = object.get(key);
        if (field == null || field.isJsonNull()) return;
        if (!(field instanceof JsonPrimitive primitive) || !primitive.isString()) throw new IOException("index");
    }

    private void rebuildOrSkip(String id, Path folder, GuiStore guis, Map<String, List<String>> problems) {
        try {
            rebuild(id, folder, guis);
        } catch (IOException | RuntimeException e) {
            addProblem(problems, id, id + " versions");
            log.warning("Version index " + id + " could not be rebuilt: " + e.getMessage());
        }
    }

    /**
     * Reads the history back from the version files. Messages and authors are gone, every design stays.
     * An unreadable version keeps its file and its number. The broken index stays next to it for the admin.
     */
    private void rebuild(String id, Path folder, GuiStore guis) throws IOException {
        Index index = new Index();
        index.versions = new ArrayList<>();
        List<Integer> numbers = versionNumbers(folder);
        Optional<String> live = guis.get(id).map(VersionStore::hash);
        for (int number : numbers) {
            index.next = Math.max(index.next, number + 1);
            Optional<GuiDefinition> gui = read(id, number);
            if (gui.isEmpty()) continue;
            VersionMeta meta = new VersionMeta();
            meta.v = number;
            meta.at = Files.getLastModifiedTime(file(id, number)).toInstant().truncatedTo(ChronoUnit.SECONDS).toString();
            meta.sha256 = hash(gui.get());
            meta.title = gui.get().title == null ? "" : gui.get().title;
            meta.commandCount = count(gui.get(), false);
            meta.consoleCount = count(gui.get(), true);
            index.versions.add(meta);
            if (live.isPresent() && live.get().equals(meta.sha256)) index.released = number;
        }
        Path broken = folder.resolve("index.json");
        // No-follow: a broken symlink is present and must be preserved like any broken
        // index, and a dangling link at a preserved name is taken, so the move below
        // cannot collide with it and fail every later rebuild the same way.
        if (Files.exists(broken, LinkOption.NOFOLLOW_LINKS)) {
            int free = 0;
            while (Files.exists(folder.resolve("index.broken." + free + ".json"), LinkOption.NOFOLLOW_LINKS)) free++;
            Files.move(broken, folder.resolve("index.broken." + free + ".json"));
        }
        writeIndex(id, index);
        indexes.put(id, index);
    }

    private static List<Integer> versionNumbers(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(f -> VERSION_FILE.matcher(f.getFileName().toString()))
                    .filter(Matcher::matches).map(m -> Integer.parseInt(m.group(1)))
                    .filter(number -> number >= 1).distinct().sorted().toList();
        }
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
        return save(gui, message, by, byName, release, baseline, null, publish);
    }

    /** @param baseHash the plugin file this version belongs to, null for a GUI no plugin ships */
    public synchronized Outcome save(GuiDefinition gui, String message, String by, String byName, boolean release,
                                     GuiDefinition baseline, String baseHash, Publisher publish) throws IOException {
        if (gui == null || !Ids.isValid(gui.id)) return new Outcome(Status.NOT_FOUND, 0, false);
        return keepingIndexOnFailure(gui.id, () -> {
            Outcome outcome = writeNew(gui, message, by, byName, release, baseline, publish);
            if (baseHash == null || outcome.status == Status.TOO_MANY) return outcome;
            // Also for an unchanged design: a new plugin file can lead to the same GUI, and that version belongs to the new file then
            VersionMeta saved = meta(indexes.get(gui.id), outcome.version);
            if (saved != null && !baseHash.equals(saved.baseHash)) {
                saved.baseHash = baseHash;
                writeIndex(gui.id, indexes.get(gui.id));
            }
            return outcome;
        });
    }

    public synchronized Outcome release(String id, int version, Publisher publish) throws IOException {
        if (!Ids.isValid(id) || version <= 0) return new Outcome(Status.NOT_FOUND, version, false);
        Index index = indexes.get(id);
        if (index == null || meta(index, version) == null) return new Outcome(Status.NOT_FOUND, version, false);
        Optional<GuiDefinition> gui = read(id, version);
        if (gui.isEmpty()) return new Outcome(Status.NOT_FOUND, version, false);
        return keepingIndexOnFailure(id, () -> {
            index.released = version;
            publish.publish(gui.get());
            writeIndex(id, index);
            return new Outcome(Status.SAVED, version, true);
        });
    }

    /** Refuses the released version. Does not reuse its number. */
    public synchronized Outcome deleteOne(String id, int version) throws IOException {
        Index index = index(id);
        if (!Ids.isValid(id) || index == null || meta(index, version) == null) return new Outcome(Status.NOT_FOUND, version, false);
        if (index.released != null && index.released == version) return new Outcome(Status.PROTECTED, version, false);
        return keepingIndexOnFailure(id, () -> {
            index.versions.removeIf(m -> m.v == version);
            writeIndex(id, index);
            deleteFiles(id, List.of(version));
            return new Outcome(Status.SAVED, version, false);
        });
    }

    /** Drops every version except the released one and the newest. */
    public synchronized int deleteOld(String id) throws IOException {
        Index index = index(id);
        if (index == null) return 0;
        int latest = highest(index);
        int released = index.released == null ? -1 : index.released;
        List<Integer> drop = new ArrayList<>();
        for (VersionMeta meta : index.versions) if (meta.v != latest && meta.v != released) drop.add(meta.v);
        if (drop.isEmpty()) return 0;
        return keepingIndexOnFailure(id, () -> {
            index.versions.removeIf(meta -> drop.contains(meta.v));
            writeIndex(id, index);
            deleteFiles(id, drop);
            return drop.size();
        });
    }

    public synchronized boolean deleteGui(String id) throws IOException {
        if (!Ids.isValid(id)) return false;
        boolean had = indexes.containsKey(id);
        Path folder = dir.resolve(id);
        if (isRealDirectory(folder)) {
            List<Path> paths;
            try (Stream<Path> walk = Files.walk(folder)) {
                paths = walk.sorted(Comparator.reverseOrder()).toList();
            } catch (UncheckedIOException e) {
                // Traversal failures come wrapped; callers expect only the declared IOException.
                if (e.getCause() instanceof IOException io) throw io;
                throw e;
            }
            // Version files go only after every other entry, and the index last before the folder.
            // Reverse path order alone deletes both before an entry that sorts after them, so a
            // blocked entry there would abort with the version files gone while the index (here
            // and on disk) still names them: ghost history that a restart keeps reporting.
            // The writability check fails the whole delete before anything is removed when a
            // parent directory cannot be written, whatever the entry is called.
            Path indexFile = folder.resolve("index.json");
            List<Path> ordered = new ArrayList<>();
            List<Path> versionFiles = new ArrayList<>();
            for (Path path : paths) {
                if (path.equals(indexFile) || path.equals(folder)) continue;
                if (folder.equals(path.getParent()) && VERSION_FILE.matcher(path.getFileName().toString()).matches())
                    versionFiles.add(path);
                else ordered.add(path);
            }
            ordered.addAll(versionFiles);
            if (paths.contains(indexFile)) ordered.add(indexFile);
            if (paths.contains(folder)) ordered.add(folder);
            for (Path path : ordered) {
                Path parent = path.getParent();
                if (parent != null && !Files.isWritable(parent)) throw new AccessDeniedException(parent.toString());
            }
            for (Path path : ordered) Files.deleteIfExists(path);
        } else if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            // A regular file, symlink or other non-directory entry there blocks every later save
            // for this id, so it goes like the folder; deleting a symlink removes only the link
            // and leaves its target untouched. The parent check fails before anything is
            // removed, as above.
            Path parent = folder.getParent();
            if (parent != null && !Files.isWritable(parent)) throw new AccessDeniedException(parent.toString());
            Files.deleteIfExists(folder);
        }
        // Only after the folder is gone: a failed delete must keep the history in memory, matching the files.
        indexes.remove(id);
        reportedUnreadable.keySet().removeIf(key -> key.startsWith(id + "/"));
        reportedLinkedFolder.remove(id);
        return had;
    }

    @FunctionalInterface
    public interface Publisher {
        void publish(GuiDefinition gui) throws IOException;
    }

    private interface Step<T> {
        T run() throws IOException;
    }

    /**
     * A failed step puts the index in memory back, so it never names a state the disk does not have.
     * The next-version counter is the exception: a version file written before the failure stays on
     * disk unindexed, so its number must stay taken, as {@link #readIndex} does after a restart.
     * Otherwise the next save in this process would reuse the number and overwrite that file.
     */
    private <T> T keepingIndexOnFailure(String id, Step<T> step) throws IOException {
        Index before = indexes.get(id);
        String snapshot = before == null ? null : GuiCodec.GSON.toJson(before);
        try {
            return step.run();
        } catch (IOException | RuntimeException e) {
            if (snapshot == null) {
                indexes.remove(id);
            } else {
                Index restored = GuiCodec.GSON.fromJson(snapshot, Index.class);
                Index failed = indexes.get(id);
                if (failed != null) restored.next = Math.max(restored.next, failed.next);
                Path folder = dir.resolve(id);
                if (isRealDirectory(folder)) {
                    try {
                        for (int number : versionNumbers(folder))
                            restored.next = Math.max(restored.next, number + 1);
                    } catch (IOException | RuntimeException scanFailure) {
                        log.warning("Version files of " + id + " could not be listed after a failed save: " + scanFailure.getMessage());
                    }
                }
                indexes.put(id, restored);
            }
            throw e;
        }
    }

    private Outcome writeNew(GuiDefinition gui, String message, String by, String byName, boolean release,
                             GuiDefinition baseline, Publisher publish) throws IOException {
        String id = gui.id;
        // Before any read: a blocked folder (regular file or symlink, as after loadAndAdopt
        // reported it) must fail the save without touching what is behind or at that path.
        requireRealHistoryFolder(id);
        String hash = hash(gui);
        Index index = indexes.get(id);
        if (index == null) {
            index = new Index();
            index.versions = new ArrayList<>();
            // A fresh index knows nothing about earlier saves, e.g. after a rebuild that could
            // not write its index. Every version file on disk keeps its number, as in readIndex
            // and rebuild, so this save cannot overwrite the only copy of a stored version.
            Path folder = dir.resolve(id);
            if (isRealDirectory(folder)) {
                for (int number : versionNumbers(folder))
                    index.next = Math.max(index.next, number + 1);
            }
            indexes.put(id, index);
        }
        VersionMeta latest = meta(index, highest(index));
        if (latest != null && hash.equals(latest.sha256)) {
            // The index can name a version whose file an admin deleted by hand. The GUI handed in
            // here has the same hash, so it can fill the gap under the same number. An existing
            // entry stays untouched: a broken file, a directory or a link is reported, never overwritten.
            Path latestFile = file(id, latest.v);
            if (!Files.exists(latestFile, LinkOption.NOFOLLOW_LINKS)) AtomicFiles.write(latestFile, GuiCodec.toPrettyJson(gui));
            if (release && (index.released == null || index.released != latest.v)) {
                index.released = latest.v;
                publish.publish(read(id, latest.v).orElse(gui));
                writeIndex(id, index);
                return new Outcome(Status.SAVED, latest.v, true);
            }
            return new Outcome(Status.UNCHANGED, latest.v, index.released != null && index.released == latest.v);
        }
        // The next number must still fit the 9-digit file name; refuse instead of writing a file no restart can read back.
        if (index.next > MAX_VERSION_NUMBER) return new Outcome(Status.TOO_MANY, highest(index), false);
        List<VersionMeta> dropped = makeRoom(index);
        if (dropped == null) return new Outcome(Status.TOO_MANY, highest(index), false);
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
        index.versions.removeAll(dropped);
        index.versions.add(meta);
        if (release) {
            index.released = version;
            publish.publish(gui);
        }
        writeIndex(id, index);
        deleteFiles(id, dropped.stream().map(m -> m.v).toList());
        return new Outcome(Status.SAVED, version, release);
    }

    /**
     * The oldest unlabeled or plugin-written versions that have to go for one more. {@code null} when too many are protected.
     * Every plugin update carries a message, so those can't count as an admin's label or updates would fill the limit.
     */
    private static List<VersionMeta> makeRoom(Index index) {
        int excess = index.versions.size() - Limits.MAX_VERSIONS_PER_GUI + 1;
        if (excess <= 0) return List.of();
        int latest = highest(index);
        int released = index.released == null ? -1 : index.released;
        List<VersionMeta> dropped = index.versions.stream()
                .filter(meta -> meta.v != latest && meta.v != released && (meta.message == null || meta.message.isBlank() || (meta.by != null && meta.by.startsWith("plugin:"))))
                .sorted(Comparator.comparingInt(meta -> meta.v)).limit(excess).toList();
        return dropped.size() < excess ? null : dropped;
    }

    /** The index no longer names these. A file that stays behind is only unused disk space. */
    private void deleteFiles(String id, List<Integer> numbers) {
        for (int number : numbers) {
            try {
                Files.deleteIfExists(file(id, number));
            } catch (IOException e) {
                log.warning("Version " + id + "/" + number + " could not be deleted: " + e.getMessage());
            }
        }
    }

    private void writeIndex(String id, Index index) throws IOException {
        requireRealHistoryFolder(id);
        index.schema = 1;
        AtomicFiles.write(dir.resolve(id).resolve("index.json"), GuiCodec.GSON.toJson(index));
    }

    private Optional<GuiDefinition> read(String id, int version) {
        Path folder = dir.resolve(id);
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS) && !isRealDirectory(folder)) {
            // A folder swapped for a link (or another non-folder entry) after the load must
            // not be read through: the loaded index stays, but nothing behind the entry is
            // returned. A missing folder reads empty below as before, and a regular file
            // blocking the folder stays silent; only a link is worth one warning.
            if (Files.isSymbolicLink(folder)) warnLinkedFolder(id, folder);
            else reportedLinkedFolder.remove(id);
            return Optional.empty();
        }
        reportedLinkedFolder.remove(id);
        Path file = file(id, version);
        String key = id + "/" + version;
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            reportedUnreadable.remove(key);
            return Optional.empty();
        }
        if (!Files.exists(file)) {
            // Present without following links but absent through them: a dangling
            // link is a broken file to report once per unchanged link, not a
            // missing one a fill-the-gap write may silently replace.
            warnUnreadable(key, id, version, linkFingerprint(file), "symbolic link to a missing target");
            return Optional.empty();
        }
        // Captured before the read, so a file changed while reading is not mistaken for the reported one.
        ReportedUnreadable current = fingerprint(file);
        try {
            // Same stored-file bound as GuiStore: refuse by size before reading whole.
            // The file and its number stay; an oversized version simply reads empty.
            if (Files.size(file) > GuiStore.MAX_STORED_BYTES) {
                warnUnreadable(key, id, version, current, "larger than " + GuiStore.MAX_STORED_BYTES + " bytes");
                return Optional.empty();
            }
            Optional<GuiDefinition> gui = Optional.of(GuiCodec.fromJson(AtomicFiles.readString(file)));
            if (!id.equals(gui.get().id)) {
                // Release publishes by gui.id, so a file copied from another GUI must read
                // empty here instead of publishing that GUI under this folder's id.
                warnUnreadable(key, id, version, current,
                        "gui id " + gui.get().id + " does not match folder " + id);
                return Optional.empty();
            }
            reportedUnreadable.remove(key);
            return gui;
        } catch (IOException | GuiCodec.CodecException e) {
            warnUnreadable(key, id, version, current, e.getMessage());
            return Optional.empty();
        }
    }

    /** Warns once per unchanged unreadable file; a changed size or mtime is a new file and warns again. */
    private void warnUnreadable(String key, String id, int version, ReportedUnreadable current, String detail) {
        if (current != null && current.equals(reportedUnreadable.get(key))) return;
        log.warning("Version " + id + "/" + version + " unreadable: " + detail);
        if (current != null) reportedUnreadable.put(key, current);
    }

    /** Warns once per unchanged history folder link; a recreated or repointed link warns again. */
    private void warnLinkedFolder(String id, Path folder) {
        ReportedUnreadable current = linkFingerprint(folder);
        if (current != null && current.equals(reportedLinkedFolder.get(id))) return;
        log.warning("Version folder " + id + " is a symbolic link and is not read: " + folder);
        if (current != null) reportedLinkedFolder.put(id, current);
    }

    private static ReportedUnreadable linkFingerprint(Path folder) {
        try {
            var attributes = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return new ReportedUnreadable(attributes.size(), attributes.lastModifiedTime());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static ReportedUnreadable fingerprint(Path file) {
        try {
            return new ReportedUnreadable(Files.size(file), Files.getLastModifiedTime(file));
        } catch (IOException | RuntimeException e) {
            return null;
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
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple != null) into.add(tuple);
        }
    }

    private static int count(GuiDefinition gui, boolean consoleOnly) {
        int n = 0;
        if (gui.elements == null) return 0;
        for (Element element : gui.elements) {
            if (GuiDiff.tuple(gui, element) == null) continue;
            if (!consoleOnly || element.action.type == ActionType.RUN_CONSOLE) n++;
        }
        return n;
    }
}
