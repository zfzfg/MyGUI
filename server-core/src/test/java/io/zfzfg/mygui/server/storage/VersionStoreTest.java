package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.GuiDefinition;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Failures and crashes while saving: nothing that was stored may get lost, and memory has to match the disk. */
class VersionStoreTest {
    @TempDir
    Path root;
    GuiStore guis;
    VersionStore versions;

    @BeforeEach
    void setUp() throws Exception {
        guis = new GuiStore(root.resolve("guis"), Logger.getLogger("test"));
        guis.loadAll();
        versions = new VersionStore(root.resolve("versions"), Logger.getLogger("test"));
        versions.loadAndAdopt(guis);
    }

    private static GuiDefinition gui(String title) {
        GuiDefinition g = new GuiDefinition();
        g.id = "shop";
        g.title = title;
        return g;
    }

    /** Each plugin update carries a message, so without this enough of them block every further update. */
    @Test
    void pluginUpdatesNeverFillTheLimit() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("admin"), "An admin's label", "someone", "n", false, null, guis::save).status());
        for (int i = 0; i < Limits.MAX_VERSIONS_PER_GUI * 2; i++)
            assertEquals(VersionStore.Status.SAVED, versions.save(gui("p" + i), "Update from Demo " + i, "plugin:Demo", "Demo", true, null, guis::save).status(), "update " + i);
        assertEquals(Limits.MAX_VERSIONS_PER_GUI, versions.versionCount("shop"));
        assertEquals("An admin's label", versions.meta("shop", 1).message, "a label from a person stays");
        int latest = versions.latestNumber("shop");
        assertEquals(latest, versions.releasedNumber("shop"));
        assertEquals("p" + (Limits.MAX_VERSIONS_PER_GUI * 2 - 1), versions.released("shop").orElseThrow().title);
        assertTrue(versions.meta("shop", 2) == null, "the oldest update went first");
    }

    @Test
    void anOlderReleasedPluginVersionAndTheLatestStay() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("live"), "Update from Demo", "plugin:Demo", "Demo", true, null, guis::save).status());
        for (int i = 0; i < Limits.MAX_VERSIONS_PER_GUI + 5; i++)
            assertEquals(VersionStore.Status.SAVED, versions.save(gui("d" + i), "Draft of Demo", "plugin:Demo", "Demo", false, null, guis::save).status());
        assertEquals(1, versions.releasedNumber("shop"));
        assertEquals("live", versions.released("shop").orElseThrow().title);
        assertEquals("d" + (Limits.MAX_VERSIONS_PER_GUI + 4), versions.latest("shop").orElseThrow().title);
    }

    @Test
    void labelsFromPeopleStillBlockWhenNothingElseCanGo() throws Exception {
        for (int i = 0; i < Limits.MAX_VERSIONS_PER_GUI; i++)
            assertEquals(VersionStore.Status.SAVED, versions.save(gui("a" + i), "Label", "someone", "n", false, null, guis::save).status());
        assertEquals(VersionStore.Status.TOO_MANY, versions.save(gui("more"), "Update", "plugin:Demo", "Demo", false, null, guis::save).status());
    }

    private void release(String title) throws IOException {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui(title), null, "u", "n", true, null, guis::save).status());
    }

    private void draft(String title) throws IOException {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui(title), null, "u", "n", false, null, guis::save).status());
    }

    @Test
    void aMaximalGuiSavedAsVersionStillReadsBack() throws Exception {
        GuiDefinition gui = StoreFilesTest.maximalGui("shop");
        assertEquals(VersionStore.Status.SAVED, versions.save(gui, null, "u", "n", true, null, guis::save).status());

        assertEquals(Limits.MAX_ELEMENTS, versions.released("shop").orElseThrow().elements.size());
        long size = Files.size(folder().resolve("1.json"));
        assertTrue(size > Limits.MAX_GUI_JSON_BYTES, "the pretty form exceeds the compact upload bound: " + size);
        assertTrue(size <= GuiStore.MAX_STORED_BYTES, "but stays under the stored-file bound: " + size);

        restart();
        assertEquals(Limits.MAX_ELEMENTS, versions.get("shop", 1).orElseThrow().elements.size());
        assertEquals(Limits.MAX_ELEMENTS, versions.released("shop").orElseThrow().elements.size());
    }

    @Test
    void anOversizedVersionFileReadsEmptyAndKeepsItsNumber() throws Exception {
        release("one");
        Path oversized = folder().resolve("1.json");
        // A valid GUI padded past the bound: only the size check can refuse it.
        String valid = GuiCodec.toPrettyJson(gui("one"));
        Files.writeString(oversized, valid + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - valid.length()));

        assertTrue(versions.get("shop", 1).isEmpty(), "the oversized version reads empty");
        assertTrue(versions.released("shop").isEmpty());
        assertEquals(1, versions.latestNumber("shop"), "its number stays in the index");

        restart();
        assertTrue(versions.get("shop", 1).isEmpty(), "still empty after a restart");
        draft("two");
        assertEquals(2, versions.latestNumber("shop"), "the next save does not reuse the oversized number");
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(oversized), "the oversized file is never overwritten");
    }

    /** The same unchanged broken file warns once per store, however often and from wherever it is read. */
    @Test
    void anUnreadableVersionFileWarnsOnceUntilItChanges() throws Exception {
        release("one");

        Logger log = Logger.getLogger("test-unreadable-version-warns-once");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(root.resolve("versions"), log);
            store.loadAndAdopt(freshGuis);

            Path file = folder().resolve("1.json");
            FileTime first = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
            Files.writeString(file, "{ broken");
            Files.setLastModifiedTime(file, first);

            assertTrue(store.get("shop", 1).isEmpty());
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.released("shop").isEmpty());
            assertTrue(store.knownTuples("shop").isEmpty(), "knownTuples reads the same file as latest and released");
            assertEquals(VersionStore.Status.SAVED,
                    store.save(gui("two"), null, "u", "n", false, null, freshGuis::save).status(),
                    "the save reads the latest version again as its diff baseline");
            assertEquals("{ broken", Files.readString(file), "repeated reads leave the file untouched");
            assertEquals(1, unreadableWarnings(warnings), warnings.toString());

            Files.writeString(file, "{ broken, changed");
            Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2020-01-02T00:00:00Z")));
            assertTrue(store.get("shop", 1).isEmpty());
            assertEquals(2, unreadableWarnings(warnings), warnings.toString());

            Files.writeString(file, GuiCodec.toPrettyJson(gui("one")));
            Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2020-01-03T00:00:00Z")));
            assertEquals("one", store.get("shop", 1).orElseThrow().title, "a repaired file reads normally");
            assertEquals(2, unreadableWarnings(warnings), warnings.toString());

            Files.writeString(file, "{ broken");
            Files.setLastModifiedTime(file, first);
            assertTrue(store.get("shop", 1).isEmpty());
            assertEquals(3, unreadableWarnings(warnings), warnings.toString());
        } finally {
            log.removeHandler(handler);
        }
    }

    /** An oversized file warns once per unchanged fingerprint; a new mtime alone is a changed file. */
    @Test
    void anOversizedVersionFileWarnsOnceUntilItChanges() throws Exception {
        release("one");

        Logger log = Logger.getLogger("test-oversized-version-warns-once");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(root.resolve("versions"), log);
            store.loadAndAdopt(freshGuis);

            Path file = folder().resolve("1.json");
            String valid = GuiCodec.toPrettyJson(gui("one"));
            String oversized = valid + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - valid.length());
            Files.writeString(file, oversized);
            Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2020-01-01T00:00:00Z")));

            assertTrue(store.get("shop", 1).isEmpty());
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.released("shop").isEmpty());
            assertTrue(store.knownTuples("shop").isEmpty());
            assertEquals(1, unreadableWarnings(warnings), warnings.toString());
            assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(file), "the oversized file is never overwritten");

            Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2020-01-02T00:00:00Z")));
            assertTrue(store.get("shop", 1).isEmpty());
            assertEquals(2, unreadableWarnings(warnings), warnings.toString());
        } finally {
            log.removeHandler(handler);
        }
    }

    private static long unreadableWarnings(List<String> warnings) {
        return warnings.stream().filter(w -> w != null && w.startsWith("Version shop/1 unreadable")).count();
    }

    @Test
    void aRebuildSkipsAnOversizedVersionFileButKeepsItsNumber() throws Exception {
        release("one");
        draft("two");
        Path oversized = folder().resolve("2.json");
        // A valid GUI padded past the bound: only the size check can refuse it.
        String valid = GuiCodec.toPrettyJson(gui("two"));
        Files.writeString(oversized, valid + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - valid.length()));
        Files.delete(folder().resolve("index.json"));

        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(1, versions.versionCount("shop"), "only the readable version comes back");
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertTrue(versions.get("shop", 2).isEmpty(), "the oversized version reads empty");
        assertEquals(1, versions.latestNumber("shop"));

        draft("three");
        assertEquals(3, versions.latestNumber("shop"), "the rebuild kept number 2 reserved");
        assertEquals("three", versions.get("shop", 3).orElseThrow().title);
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(oversized), "the oversized file stays for the admin");
    }

    /** A version file copied from another GUI must not release that GUI under this folder's id. */
    @Test
    void aVersionFileWithAnotherGuisIdReadsEmptyAndCannotBeReleased() throws Exception {
        GuiDefinition bankOld = gui("BankOld");
        bankOld.id = "bank";
        assertEquals(VersionStore.Status.SAVED, versions.save(bankOld, null, "u", "n", true, null, guis::save).status());
        GuiDefinition bankNew = gui("BankNew");
        bankNew.id = "bank";
        assertEquals(VersionStore.Status.SAVED, versions.save(bankNew, null, "u", "n", true, null, guis::save).status());
        release("ShopLive");
        draft("ShopDraft");

        Path shopDraft = folder().resolve("2.json");
        String bankVersion = Files.readString(root.resolve("versions").resolve("bank").resolve("1.json"));
        Files.writeString(shopDraft, bankVersion);

        Logger log = Logger.getLogger("test-version-id-mismatch");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(root.resolve("versions"), log);
            store.loadAndAdopt(freshGuis);

            assertTrue(store.get("shop", 2).isEmpty(), "a version naming another GUI reads empty");
            assertEquals(1, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());
            assertEquals(VersionStore.Status.NOT_FOUND, store.release("shop", 2, freshGuis::save).status());
            assertEquals(1, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());
            assertEquals("BankNew", freshGuis.get("bank").orElseThrow().title, "release must not roll back the other GUI");
            assertEquals("ShopLive", freshGuis.get("shop").orElseThrow().title);
            assertEquals(Integer.valueOf(1), store.releasedNumber("shop"), "nothing was marked released");
            assertEquals(bankVersion, Files.readString(shopDraft), "the mismatched file is never overwritten");
        } finally {
            log.removeHandler(handler);
        }

        Files.delete(folder().resolve("index.json"));
        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(1, versions.versionCount("shop"), "the rebuild skips the mismatched row");
        assertTrue(versions.get("shop", 2).isEmpty());
        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("BankNew", guis.get("bank").orElseThrow().title);

        draft("three");
        assertEquals(3, versions.latestNumber("shop"), "the rebuild kept number 2 reserved");
        assertEquals("three", versions.get("shop", 3).orElseThrow().title);
        assertEquals(bankVersion, Files.readString(shopDraft), "the mismatched file stays for the admin");
        assertEquals("BankNew", guis.get("bank").orElseThrow().title);
    }

    /** A valid index padded past the bound with trailing spaces: only the size check can refuse it. */
    @Test
    void anOversizedIndexIsRebuiltBySizeAloneAndPreserved() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "first label", "u", "n", true, null, guis::save).status());
        draft("two");
        GuiDefinition other = gui("other-title");
        other.id = "other";
        assertEquals(VersionStore.Status.SAVED, versions.save(other, null, "u", "n", true, null, guis::save).status());

        Path index = folder().resolve("index.json");
        String valid = Files.readString(index);
        Files.writeString(index, valid + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - valid.length()));

        List<String> problems = restart();

        assertEquals(List.of("shop/index.json"), problems);
        assertEquals(2, versions.versionCount("shop"), "the history is rebuilt from the bounded version files");
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        assertNull(versions.meta("shop", 1).message, "rebuilt from the version files, not parsed from the oversized index");
        Path preserved = folder().resolve("index.broken.0.json");
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(preserved), "the oversized index is preserved, not overwritten");
        assertTrue(Files.isRegularFile(index), "a rebuilt index is in place");
        assertTrue(Files.size(index) <= GuiStore.MAX_STORED_BYTES, "the rebuilt index stays under the bound");
        assertEquals(1, versions.versionCount("other"), "the other GUI still loads");
        assertEquals("other-title", versions.get("other", 1).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("other"));

        draft("three");
        assertEquals(3, versions.latestNumber("shop"), "the next save does not reuse a rebuilt version number");
        assertEquals("three", versions.get("shop", 3).orElseThrow().title);

        assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
        assertEquals(3, versions.versionCount("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.1.json")), "a clean load preserves nothing new");
    }

    private Path folder() {
        return root.resolve("versions").resolve("shop");
    }

    /** Fresh objects over the same folders, like a server restart. */
    private List<String> restart() throws IOException {
        guis = new GuiStore(root.resolve("guis"), Logger.getLogger("test"));
        guis.loadAll();
        versions = new VersionStore(root.resolve("versions"), Logger.getLogger("test"));
        return versions.loadAndAdopt(guis);
    }

    @Test
    void brokenIndexKeepsHistoryAndIsReported() throws Exception {
        release("one");
        draft("two");
        release("three");
        Files.writeString(folder().resolve("index.json"), "{ broken");

        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(3, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(3), versions.releasedNumber("shop"));
        assertEquals("three", versions.released("shop").orElseThrow().title);
        try (var files = Files.list(folder())) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("index.broken")), "the broken index stays for the admin");
        }
    }

    /** Problems and rebuild warnings follow folder-name order, not the order the filesystem lists folders in. */
    @Test
    void loadProblemsAndRebuildWarningsFollowFolderNameOrder() throws Exception {
        Path versionsDir = root.resolve("versions");
        // Created in reverse folder-name order on purpose: invalid ids interleaved with broken indexes.
        for (String name : List.of("zzz!", "mmm!", "aaa!"))
            Files.createDirectory(versionsDir.resolve(name));
        for (String id : List.of("zeta", "mid", "alpha")) {
            Path folder = versionsDir.resolve(id);
            Files.createDirectory(folder);
            GuiDefinition g = gui(id + " title");
            g.id = id;
            Files.writeString(folder.resolve("1.json"), GuiCodec.toPrettyJson(g));
            Files.writeString(folder.resolve("index.json"), "{ broken");
        }

        Logger log = Logger.getLogger("test-version-order");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(versionsDir, log);

            List<String> problems = store.loadAndAdopt(freshGuis);

            assertEquals(List.of("aaa!", "alpha/index.json", "mid/index.json", "mmm!", "zeta/index.json", "zzz!"), problems);
            assertEquals(List.of(
                    "Version index alpha is broken and gets rebuilt: index",
                    "Version index mid is broken and gets rebuilt: index",
                    "Version index zeta is broken and gets rebuilt: index"),
                    warnings.stream().filter(w -> w.startsWith("Version index")).toList());
            for (String id : List.of("alpha", "mid", "zeta")) {
                assertEquals(1, store.versionCount(id), id);
                assertEquals(id + " title", store.get(id, 1).orElseThrow().title, id);
                assertEquals(1, store.latestNumber(id), id);
                assertNull(store.releasedNumber(id), id);
                assertTrue(Files.exists(versionsDir.resolve(id).resolve("index.broken.0.json")), id);
            }
            for (String name : List.of("aaa!", "mmm!", "zzz!")) {
                assertTrue(Files.isDirectory(versionsDir.resolve(name)), name);
                assertFalse(Files.exists(versionsDir.resolve(name).resolve("index.json")), name);
            }

            VersionStore again = new VersionStore(versionsDir, log);
            assertEquals(List.of("aaa!", "mmm!", "zzz!"), again.loadAndAdopt(freshGuis),
                    "a reload reports the same invalid folders in the same order");
            assertEquals(1, again.versionCount("alpha"));
            assertEquals("mid title", again.get("mid", 1).orElseThrow().title);
        } finally {
            log.removeHandler(handler);
        }
    }

    /** Adopt problems follow folder-name order too, not the load phase; one folder keeps index before versions. */
    @Test
    void adoptProblemsFollowFolderNameOrder() throws Exception {
        GuiDefinition alphaGui = gui("alpha title");
        alphaGui.id = "alpha";
        assertEquals(VersionStore.Status.SAVED, versions.save(alphaGui, null, "u", "n", true, null, guis::save).status());
        Path versionsDir = root.resolve("versions");
        Path alphaFolder = versionsDir.resolve("alpha");
        // The released file is gone and its temp path is a directory, so restoring it in adopt fails.
        Files.delete(alphaFolder.resolve("1.json"));
        Files.createDirectory(alphaFolder.resolve("1.json.tmp"));

        // Broken index whose rebuild is blocked: index problem, then versions problem, kept together.
        Path midFolder = versionsDir.resolve("mid");
        Files.createDirectory(midFolder);
        GuiDefinition midGui = gui("mid title");
        midGui.id = "mid";
        Files.writeString(midFolder.resolve("1.json"), GuiCodec.toPrettyJson(midGui));
        Files.writeString(midFolder.resolve("index.json"), "{ broken");
        Files.createDirectory(midFolder.resolve("index.json.tmp"));

        // Broken index that rebuilds cleanly: index problem only.
        Path zetaFolder = versionsDir.resolve("zeta");
        Files.createDirectory(zetaFolder);
        GuiDefinition zetaGui = gui("zeta title");
        zetaGui.id = "zeta";
        Files.writeString(zetaFolder.resolve("1.json"), GuiCodec.toPrettyJson(zetaGui));
        Files.writeString(zetaFolder.resolve("index.json"), "{ broken");

        List<String> problems = restart();

        assertEquals(List.of("alpha versions", "mid/index.json", "mid versions", "zeta/index.json"), problems);
        assertTrue(Files.isDirectory(alphaFolder.resolve("1.json.tmp")), "the blocking directory stays untouched");
        assertFalse(Files.exists(alphaFolder.resolve("1.json")), "the blocked restore writes nothing");
        assertEquals("alpha title", guis.get("alpha").orElseThrow().title);
        assertEquals(1, versions.versionCount("alpha"));
        assertFalse(versions.has("mid"), "the failed rebuild leaves no index in memory");
        assertEquals(1, versions.versionCount("zeta"));
        assertEquals("zeta title", versions.get("zeta", 1).orElseThrow().title);
    }

    /** A regular file in the versions root is reported by name on every start and never touched. */
    @Test
    void regularFilesInTheVersionsRootAreReportedByNameAndKept() throws Exception {
        release("one");
        GuiDefinition blockedGui = gui("blocked title");
        blockedGui.id = "blocked";
        guis.save(blockedGui);

        Path versionsDir = root.resolve("versions");
        byte[] badId = "bad id file".getBytes(StandardCharsets.UTF_8);
        byte[] blocked = "blocked file".getBytes(StandardCharsets.UTF_8);
        byte[] orphan = "orphan file".getBytes(StandardCharsets.UTF_8);
        Files.write(versionsDir.resolve("BadId"), badId);
        Files.write(versionsDir.resolve("blocked"), blocked);
        Files.write(versionsDir.resolve("orphan"), orphan);

        List<String> problems = restart();

        assertEquals(List.of("BadId", "blocked", "orphan"), problems);
        assertArrayEquals(badId, Files.readAllBytes(versionsDir.resolve("BadId")));
        assertArrayEquals(blocked, Files.readAllBytes(versionsDir.resolve("blocked")));
        assertArrayEquals(orphan, Files.readAllBytes(versionsDir.resolve("orphan")));
        assertEquals(1, versions.versionCount("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        assertEquals("blocked title", guis.get("blocked").orElseThrow().title);
        assertFalse(versions.has("blocked"));
        assertFalse(versions.has("orphan"));

        assertEquals(List.of("BadId", "blocked", "orphan"), restart(), "reported by name on every start, once");
        assertArrayEquals(blocked, Files.readAllBytes(versionsDir.resolve("blocked")));
        assertEquals("one", versions.released("shop").orElseThrow().title);
    }

    /** A symlink at the per-GUI folder is blocked like a regular file: its target is never read or written through. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSymlinkAtTheVersionsFolderIsBlockedAndNeverWrittenThrough() throws Exception {
        Path external = root.resolve("external");
        Files.createDirectory(external);
        byte[] externalIndex = "{\"schema\":1,\"next\":1,\"released\":null,\"versions\":[]}".getBytes(StandardCharsets.UTF_8);
        byte[] keep = "keep me".getBytes(StandardCharsets.UTF_8);
        Files.write(external.resolve("index.json"), externalIndex);
        Files.write(external.resolve("keep.txt"), keep);
        guis.save(gui("shop title"));

        Path link = folder();
        Files.createSymbolicLink(link, external);

        assertEquals(List.of("shop"), restart());
        assertFalse(versions.has("shop"));
        assertArrayEquals(externalIndex, Files.readAllBytes(external.resolve("index.json")));
        assertArrayEquals(keep, Files.readAllBytes(external.resolve("keep.txt")));
        assertFalse(Files.exists(external.resolve("1.json")), "adopt must not write into the linked folder");

        assertThrows(IOException.class, () -> versions.save(gui("changed"), null, "u", "n", true, null, guis::save));
        assertFalse(versions.has("shop"));
        assertArrayEquals(externalIndex, Files.readAllBytes(external.resolve("index.json")));
        assertArrayEquals(keep, Files.readAllBytes(external.resolve("keep.txt")));
        assertFalse(Files.exists(external.resolve("1.json")), "save must not write into the linked folder");

        assertFalse(versions.deleteGui("shop"), "no history was loaded for shop");
        assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "deleteGui removes the link itself");
        assertArrayEquals(externalIndex, Files.readAllBytes(external.resolve("index.json")));
        assertArrayEquals(keep, Files.readAllBytes(external.resolve("keep.txt")));
        assertFalse(Files.exists(external.resolve("1.json")), "deleteGui leaves the linked folder untouched");

        assertEquals(VersionStore.Status.SAVED,
                versions.save(gui("new"), null, "u", "n", true, null, guis::save).status(), "the same id can be created again");
        assertEquals("new", versions.released("shop").orElseThrow().title);
        assertArrayEquals(externalIndex, Files.readAllBytes(external.resolve("index.json")));
        assertArrayEquals(keep, Files.readAllBytes(external.resolve("keep.txt")));
        assertFalse(Files.exists(external.resolve("1.json")), "the new history lives in the store, not the former target");
        try (var files = Files.list(external)) {
            assertEquals(List.of("index.json", "keep.txt"),
                    files.map(f -> f.getFileName().toString()).sorted().toList(), "no further entry appears in the linked folder");
        }
    }

    /** A folder swapped for a link after the load must not be read through: the loaded index stays, the target never comes back. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void readsThroughALinkSwappedInAfterLoadReturnEmpty() throws Exception {
        assertEquals(VersionStore.Status.SAVED,
                versions.save(withCommand("one", "warp one"), null, "u", "n", true, null, guis::save).status());
        assertEquals(VersionStore.Status.SAVED,
                versions.save(withCommand("two", "warp two"), null, "u", "n", false, null, guis::save).status());

        Logger log = Logger.getLogger("test-linked-folder-after-load");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(root.resolve("versions"), log);
            assertTrue(store.loadAndAdopt(freshGuis).isEmpty(), "the history is loaded before the swap");

            assertEquals("one", store.released("shop").orElseThrow().title);
            assertEquals("two", store.latest("shop").orElseThrow().title);
            assertEquals(2, store.knownTuples("shop").size());
            assertEquals(1, store.releasedTuples("shop").size());

            Path external = root.resolve("external");
            Files.createDirectory(external);
            Files.writeString(external.resolve("1.json"), GuiCodec.toPrettyJson(withCommand("External", "warp external")));
            Files.writeString(external.resolve("2.json"), GuiCodec.toPrettyJson(withCommand("ExternalTwo", "warp external-two")));
            Path moved = root.resolve("shop-moved");
            Files.move(folder(), moved);
            Files.createSymbolicLink(folder(), external);

            assertTrue(store.get("shop", 1).isEmpty(), "version 1 must not come from the linked folder");
            assertTrue(store.get("shop", 2).isEmpty());
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.released("shop").isEmpty());
            for (VersionStore.VersionMeta meta : store.history("shop"))
                assertTrue(store.get("shop", meta.v).isEmpty(), "no history row reads through the link");
            assertTrue(store.knownTuples("shop").isEmpty(), "no tuple of the linked versions is known");
            assertTrue(store.releasedTuples("shop").isEmpty());
            assertEquals(1, linkedFolderWarnings(warnings), warnings.toString());

            assertThrows(IOException.class,
                    () -> store.save(withCommand("three", "warp three"), null, "u", "n", true, null, freshGuis::save));
            assertEquals("External", GuiCodec.fromJson(Files.readString(external.resolve("1.json"))).title,
                    "the linked folder stays untouched");
            assertFalse(Files.exists(external.resolve("3.json")), "save must not write into the linked folder");

            Files.delete(folder());
            Files.move(moved, folder());
            assertEquals("one", store.released("shop").orElseThrow().title, "the real history reads normally again");
            assertEquals("two", store.latest("shop").orElseThrow().title);
            assertEquals(2, store.knownTuples("shop").size());
            assertEquals(1, linkedFolderWarnings(warnings), warnings.toString());

            Files.move(folder(), moved);
            Files.createSymbolicLink(folder(), external);
            assertTrue(store.get("shop", 1).isEmpty());
            assertEquals(2, linkedFolderWarnings(warnings), warnings.toString());

            Files.delete(folder());
            assertTrue(store.get("shop", 1).isEmpty(), "a missing folder reads empty");
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.released("shop").isEmpty());
            assertTrue(store.knownTuples("shop").isEmpty());
            Files.writeString(folder(), "not a directory");
            assertTrue(store.get("shop", 1).isEmpty(), "a regular file blocking the folder reads empty");
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.knownTuples("shop").isEmpty());
            assertEquals(2, linkedFolderWarnings(warnings), warnings.toString());

            Files.delete(folder());
            Files.move(moved, folder());
        } finally {
            log.removeHandler(handler);
        }
    }

    private static long linkedFolderWarnings(List<String> warnings) {
        return warnings.stream().filter(w -> w != null && w.startsWith("Version folder shop is a symbolic link")).count();
    }

    /** An admin `mkdir` accident at the index path rebuilds and preserves like every broken index. */
    @Test
    void directoryAtIndexJsonIsRebuiltAndPreservedLikeABrokenIndex() throws Exception {
        release("one");
        draft("two");
        Path indexDir = folder().resolve("index.json");
        Files.delete(indexDir);
        Files.createDirectory(indexDir);
        Files.writeString(indexDir.resolve("child.txt"), "keep");

        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        Path preserved = folder().resolve("index.broken.0.json");
        assertTrue(Files.isDirectory(preserved), "the former directory stays for the admin");
        assertEquals("keep", Files.readString(preserved.resolve("child.txt")));
        assertTrue(Files.isRegularFile(folder().resolve("index.json")), "a rewritten index is in place");

        assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.1.json")), "a clean load preserves nothing new");
    }

    private static Path fifo(Path path) throws Exception {
        assertEquals(0, new ProcessBuilder("mkfifo", path.toString()).start().waitFor());
        return path;
    }

    /** Opening a fifo for reading would block forever, so a fifo index rebuilds and is preserved like a directory. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtIndexJsonIsRebuiltAndPreservedLikeABrokenIndex() throws Exception {
        release("one");
        draft("two");
        Path indexFifo = folder().resolve("index.json");
        Files.delete(indexFifo);
        fifo(indexFifo);
        try {
            List<String> problems = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> restart());

            assertTrue(problems.contains("shop/index.json"), problems.toString());
            assertEquals(2, versions.versionCount("shop"));
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("one", versions.released("shop").orElseThrow().title);
            Path preserved = folder().resolve("index.broken.0.json");
            assertTrue(Files.exists(preserved, LinkOption.NOFOLLOW_LINKS), "the former fifo stays for the admin");
            assertFalse(Files.isRegularFile(preserved, LinkOption.NOFOLLOW_LINKS));
            assertTrue(Files.isRegularFile(folder().resolve("index.json")), "a rewritten index is in place");

            assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertFalse(Files.exists(folder().resolve("index.broken.1.json")), "a clean load preserves nothing new");
        } finally {
            Files.deleteIfExists(folder().resolve("index.broken.0.json"));
        }
    }

    /** A broken symlink at the index path is preserved as the link itself, not silently replaced by the rewritten index. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void brokenSymlinkAtIndexJsonIsRebuiltAndPreservedLikeABrokenIndex() throws Exception {
        release("one");
        draft("two");
        Path index = folder().resolve("index.json");
        Files.delete(index);
        Path target = root.resolve("no-such-index-target.json");
        Files.createSymbolicLink(index, target);
        assertFalse(Files.exists(index), "the link dangles");
        assertTrue(Files.exists(index, LinkOption.NOFOLLOW_LINKS));

        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        Path preserved = folder().resolve("index.broken.0.json");
        assertTrue(Files.isSymbolicLink(preserved), "the link itself stays for the admin");
        assertEquals(target, Files.readSymbolicLink(preserved));
        assertFalse(Files.exists(preserved), "the preserved link still dangles");
        assertTrue(Files.isRegularFile(index), "a rewritten index is in place");
        assertFalse(Files.isSymbolicLink(index));

        assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.1.json"), LinkOption.NOFOLLOW_LINKS), "a clean load preserves nothing new");
    }

    /** A broken symlink at the first preserved name is skipped when numbering, so the rebuild does not collide with it on every start. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void brokenSymlinkAtFirstPreservedIndexNameIsSkippedWhenNumbering() throws Exception {
        release("one");
        draft("two");
        Files.writeString(folder().resolve("index.json"), "{ broken");
        Path target = root.resolve("no-such-preserved-target.json");
        Path first = folder().resolve("index.broken.0.json");
        Files.createSymbolicLink(first, target);

        List<String> problems = restart();

        assertEquals(List.of("shop/index.json"), problems);
        assertTrue(versions.has("shop"));
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertTrue(Files.isSymbolicLink(first), "the dangling link keeps its name");
        assertEquals(target, Files.readSymbolicLink(first));
        assertFalse(Files.exists(first), "the dangling link still dangles");
        Path preserved = folder().resolve("index.broken.1.json");
        assertEquals("{ broken", Files.readString(preserved), "the broken index lands at the next free name");
        assertTrue(Files.isRegularFile(folder().resolve("index.json")), "a rewritten index is in place");

        assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.2.json"), LinkOption.NOFOLLOW_LINKS), "a clean load preserves nothing new");
    }

    /** A fifo at the version path is left in place and reads as no version, like a directory. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtTheLatestVersionPathIsNotOverwritten() throws Exception {
        release("one");
        draft("two");
        Path blocked = folder().resolve("2.json");
        Files.delete(blocked);
        Path fifo = fifo(blocked);
        try {
            VersionStore.Outcome outcome = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> versions.save(gui("two"), null, "u", "n", false, null, guis::save));

            assertEquals(VersionStore.Status.UNCHANGED, outcome.status());
            assertEquals(2, outcome.version());
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo is not overwritten");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
            assertTrue(assertTimeoutPreemptively(Duration.ofSeconds(5), () -> versions.get("shop", 2)).isEmpty(),
                    "a fifo cannot be read as a version");

            VersionStore.Outcome released = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> versions.save(gui("two"), null, "u", "n", true, null, guis::save));

            assertEquals(VersionStore.Status.SAVED, released.status());
            assertEquals(2, released.version());
            assertTrue(released.published());
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the release branch leaves the fifo in place too");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
            assertEquals("two", guis.get("shop").orElseThrow().title, "publishing still uses the GUI from memory");
        } finally {
            Files.deleteIfExists(fifo);
        }
    }

    /** A broken symlink at the latest version path warns once like every unreadable file and is never replaced by a fill. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void brokenSymlinkAtTheLatestVersionPathWarnsOnceAndIsNotOverwritten() throws Exception {
        release("one");
        draft("two");

        Logger log = Logger.getLogger("test-broken-symlink-version-warns-once");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            VersionStore store = new VersionStore(root.resolve("versions"), log);
            store.loadAndAdopt(freshGuis);

            Path blocked = folder().resolve("2.json");
            Files.delete(blocked);
            assertTrue(store.get("shop", 2).isEmpty());
            assertTrue(store.get("shop", 2).isEmpty());
            assertEquals(0, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());

            VersionStore.Outcome restored = store.save(gui("two"), null, "u", "n", false, null, freshGuis::save);
            assertEquals(VersionStore.Status.UNCHANGED, restored.status());
            assertEquals(2, restored.version());
            assertTrue(Files.isRegularFile(blocked), "a genuinely missing file is still filled");
            assertEquals("two", store.get("shop", 2).orElseThrow().title);
            assertEquals(0, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());

            Files.delete(blocked);
            Path target = root.resolve("no-such-version-target.json");
            Files.createSymbolicLink(blocked, target);
            assertFalse(Files.exists(blocked), "the link dangles");
            assertTrue(Files.exists(blocked, LinkOption.NOFOLLOW_LINKS));

            assertTrue(store.get("shop", 2).isEmpty(), "a broken symlink reads as no version");
            assertTrue(store.latest("shop").isEmpty());
            assertTrue(store.get("shop", 2).isEmpty());
            assertEquals(1, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());

            VersionStore.Outcome outcome = store.save(gui("two"), null, "u", "n", false, null, freshGuis::save);
            assertEquals(VersionStore.Status.UNCHANGED, outcome.status());
            assertEquals(2, outcome.version());
            assertTrue(Files.isSymbolicLink(blocked), "the unchanged save leaves the link in place");
            assertEquals(target, Files.readSymbolicLink(blocked));
            assertFalse(Files.exists(blocked), "the link was not replaced by a regular file");

            VersionStore.Outcome released = store.save(gui("two"), null, "u", "n", true, null, freshGuis::save);
            assertEquals(VersionStore.Status.SAVED, released.status());
            assertEquals(2, released.version());
            assertTrue(released.published());
            assertTrue(Files.isSymbolicLink(blocked), "the release branch leaves the link in place too");
            assertEquals(target, Files.readSymbolicLink(blocked));
            assertEquals("two", freshGuis.get("shop").orElseThrow().title, "publishing still uses the GUI from memory");
            assertTrue(store.get("shop", 2).isEmpty());
            assertEquals(1, warnings.stream().filter(w -> w != null && w.startsWith("Version shop/2 unreadable")).count(), warnings.toString());
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void aVersionsDirectoryReplacedByAFileKeepsTheHistory() throws Exception {
        release("one");
        draft("two");
        assertEquals(2, versions.versionCount("shop"));

        Path versionsDir = root.resolve("versions");
        Path moved = root.resolve("versions-moved");
        Files.move(versionsDir, moved);
        Files.writeString(versionsDir, "not a directory");
        assertThrows(IOException.class, () -> versions.loadAndAdopt(guis));
        assertEquals(2, versions.versionCount("shop"), "a failed reload keeps the history in memory");
        assertEquals(2, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals(List.of(2, 1), versions.history("shop").stream().map(m -> m.v).toList());
        assertTrue(versions.has("shop"));

        Files.delete(versionsDir);
        Files.move(moved, versionsDir);
        assertEquals(List.of(), versions.loadAndAdopt(guis));
        assertEquals(2, versions.versionCount("shop"), "after the directory is back, loading reflects the disk");
        assertEquals("one", versions.released("shop").orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
    }

    @Test
    void savingAfterABrokenIndexNeverReusesANumber() throws Exception {
        release("one");
        release("two");
        Files.writeString(folder().resolve("index.json"), "[]");
        restart();

        VersionStore.Outcome next = versions.save(gui("three"), null, "u", "n", false, null, guis::save);
        assertEquals(3, next.version());
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
    }

    @Test
    void missingIndexIsRebuiltFromTheVersionFiles() throws Exception {
        release("one");
        release("two");
        Files.delete(folder().resolve("index.json"));

        restart();

        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
    }

    /** A missing index whose rebuild cannot write is reported once, not again as a broken index. */
    @Test
    void missingIndexThatCannotBeRebuiltIsReportedOnce() throws Exception {
        release("one");
        release("two");
        byte[] one = Files.readAllBytes(folder().resolve("1.json"));
        byte[] two = Files.readAllBytes(folder().resolve("2.json"));
        Files.delete(folder().resolve("index.json"));
        Files.createDirectory(folder().resolve("index.json.tmp"));

        Logger log = Logger.getLogger("test-missing-index-rebuild");
        log.setUseParentHandlers(false);
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { warnings.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(handler);
        List<String> problems;
        try {
            GuiStore freshGuis = new GuiStore(root.resolve("guis"), log);
            freshGuis.loadAll();
            versions = new VersionStore(root.resolve("versions"), log);
            problems = versions.loadAndAdopt(freshGuis);
        } finally {
            log.removeHandler(handler);
        }

        assertEquals(List.of("shop/index.json", "shop versions"), problems);
        assertTrue(warnings.contains("Version index shop is missing and gets rebuilt"), warnings.toString());
        assertTrue(warnings.stream().noneMatch(w -> w != null && w.contains("is broken")), warnings.toString());
        assertArrayEquals(one, Files.readAllBytes(folder().resolve("1.json")));
        assertArrayEquals(two, Files.readAllBytes(folder().resolve("2.json")));
        assertFalse(Files.exists(folder().resolve("3.json")), "adopt must not add a version to an unreadable history");
        assertTrue(Files.isDirectory(folder().resolve("index.json.tmp")), "the blocking directory stays untouched");
    }

    /** An unreadable history folder fails folder, rebuild and adopt for the same GUI; each problem is reported only once. */
    @Test
    void unreadableHistoryFolderIsReportedOnce() throws Exception {
        release("one");
        draft("two");
        GuiDefinition zeta = gui("zeta title");
        zeta.id = "zeta";
        guis.save(zeta);
        Path folder = folder();
        byte[] one = Files.readAllBytes(folder.resolve("1.json"));
        byte[] two = Files.readAllBytes(folder.resolve("2.json"));
        byte[] index = Files.readAllBytes(folder.resolve("index.json"));
        PosixFileAttributeView view = Files.getFileAttributeView(folder, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the folder unreadable");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> unreadable = EnumSet.copyOf(writable);
        unreadable.remove(PosixFilePermission.OWNER_READ);
        unreadable.remove(PosixFilePermission.GROUP_READ);
        unreadable.remove(PosixFilePermission.OTHERS_READ);
        view.setPermissions(unreadable);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really cannot be listed.
            boolean isUnreadable;
            try (var listing = Files.list(folder)) {
                listing.toList();
                isUnreadable = false;
            } catch (IOException e) {
                isUnreadable = true;
            }
            Assumptions.assumeTrue(isUnreadable, "an unreadable folder does not block listing here");

            List<String> problems = restart();

            assertEquals(List.of("shop/index.json", "shop versions"), problems);
            assertFalse(versions.has("shop"), "the unreadable history does not load");
            assertEquals(0, versions.versionCount("shop"));
            assertEquals("one", guis.get("shop").orElseThrow().title, "the released GUI itself still loads");
            assertEquals(1, versions.versionCount("zeta"), "adoption still runs for other GUIs");
            assertEquals("zeta title", versions.released("zeta").orElseThrow().title);
        } finally {
            view.setPermissions(writable);
        }

        assertArrayEquals(one, Files.readAllBytes(folder.resolve("1.json")), "the unreadable history stays untouched");
        assertArrayEquals(two, Files.readAllBytes(folder.resolve("2.json")));
        assertArrayEquals(index, Files.readAllBytes(folder.resolve("index.json")));
        assertFalse(Files.exists(folder.resolve("3.json")));
        try (var files = Files.list(folder)) {
            assertEquals(List.of("1.json", "2.json", "index.json"),
                    files.map(f -> f.getFileName().toString()).sorted().toList(), "no rebuild leftovers");
        }
    }

    @Test
    void unreadableVersionFileStillBlocksItsNumberAfterARebuild() throws Exception {
        release("one");
        draft("two");
        release("three");
        Files.writeString(folder().resolve("2.json"), "{ broken");
        Files.delete(folder().resolve("index.json"));

        restart();

        assertEquals(2, versions.versionCount("shop"));
        assertEquals(4, versions.save(gui("four"), null, "u", "n", false, null, guis::save).version());
        assertEquals("{ broken", Files.readString(folder().resolve("2.json")));
    }

    /** A rebuild that cannot write its index must not let adopt() start a fresh history over the existing files. */
    @Test
    void failedRebuildDoesNotOverwriteVersionOne() throws Exception {
        release("one");
        release("two");
        Files.writeString(folder().resolve("index.json"), "{ broken");
        Files.createDirectory(folder().resolve("index.json.tmp"));

        List<String> problems = restart();

        assertEquals(List.of("shop/index.json", "shop versions"), problems);
        assertEquals("one", GuiCodec.fromJson(Files.readString(folder().resolve("1.json"))).title);
        assertEquals("two", GuiCodec.fromJson(Files.readString(folder().resolve("2.json"))).title);
        assertFalse(Files.exists(folder().resolve("3.json")), "adopt must not pile a duplicate version onto an unreadable history");

        Files.delete(folder().resolve("index.json.tmp"));
        restart();
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
    }

    /** Even after a failed rebuild, a later save starts above the files on disk instead of reusing version 1. */
    @Test
    void saveAfterFailedRebuildStartsAboveExistingVersions() throws Exception {
        release("one");
        release("two");
        Files.writeString(folder().resolve("index.json"), "{ broken");
        Files.createDirectory(folder().resolve("index.json.tmp"));
        restart();

        assertThrows(IOException.class, () -> versions.save(gui("three"), null, "u", "n", false, null, guis::save));

        assertEquals("one", GuiCodec.fromJson(Files.readString(folder().resolve("1.json"))).title);
        assertEquals("three", GuiCodec.fromJson(Files.readString(folder().resolve("3.json"))).title);
    }

    @Test
    void failedPublishLeavesMemoryAtTheOldState() throws Exception {
        release("one");
        assertThrows(IOException.class, () -> versions.save(gui("two"), null, "u", "n", true, null, g -> {
            throw new IOException("disk full");
        }));

        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals(1, versions.versionCount("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
    }

    /** A failed publish leaves its version file behind unindexed; the retry in the same process must not reuse its number. */
    @Test
    void retryAfterFailedPublishKeepsTheOrphanVersionFile() throws Exception {
        release("one");
        assertThrows(IOException.class, () -> versions.save(gui("two"), null, "u", "n", true, null, g -> {
            throw new IOException("disk full");
        }));

        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals(1, versions.versionCount("shop"));
        byte[] orphan = Files.readAllBytes(folder().resolve("2.json"));
        assertEquals("two", GuiCodec.fromJson(new String(orphan, java.nio.charset.StandardCharsets.UTF_8)).title);
        assertNull(versions.meta("shop", 2), "the orphan stays unindexed");
        assertTrue(versions.get("shop", 2).isEmpty());

        VersionStore.Outcome retry = versions.save(gui("three"), null, "u", "n", true, null, guis::save);

        assertEquals(3, retry.version(), "the retry must use the number after the orphan, like after a restart");
        assertArrayEquals(orphan, Files.readAllBytes(folder().resolve("2.json")), "the orphan file stays byte-identical");
        assertNull(versions.meta("shop", 2));
        assertEquals(3, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(3), versions.releasedNumber("shop"));
        assertEquals("three", versions.released("shop").orElseThrow().title);
        assertEquals(2, versions.versionCount("shop"));
    }

    @Test
    void failedReleaseKeepsTheOldReleasedVersion() throws Exception {
        release("one");
        draft("two");
        assertThrows(IOException.class, () -> versions.release("shop", 2, g -> {
            throw new IOException("disk full");
        }));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    @Test
    void failedIndexWriteLeavesMemoryAtTheOldState() throws Exception {
        release("one");
        Files.createDirectory(folder().resolve("index.json.tmp"));

        assertThrows(IOException.class, () -> versions.save(gui("two"), null, "u", "n", false, null, guis::save));

        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(1, versions.versionCount("shop"));
    }

    @Test
    void failedIndexWriteDeletesNoVersionFiles() throws Exception {
        for (int i = 1; i <= Limits.MAX_VERSIONS_PER_GUI; i++) draft("v" + i);
        Files.createDirectory(folder().resolve("index.json.tmp"));

        assertThrows(IOException.class, () -> versions.save(gui("over"), null, "u", "n", false, null, guis::save));
        assertTrue(Files.exists(folder().resolve("1.json")), "making room must wait until the new index is on disk");
        assertEquals("v1", versions.get("shop", 1).orElseThrow().title);

        assertThrows(IOException.class, () -> versions.deleteOne("shop", 2));
        assertTrue(Files.exists(folder().resolve("2.json")));
        assertEquals("v2", versions.get("shop", 2).orElseThrow().title);

        assertThrows(IOException.class, () -> versions.deleteOld("shop"));
        assertEquals("v3", versions.get("shop", 3).orElseThrow().title);
    }

    @Test
    void crashBeforeTheIndexWriteLosesNothing() throws Exception {
        release("one");
        // Saving wrote the version file, then the process died
        Files.writeString(folder().resolve("2.json"), "orphan");

        restart();

        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals(3, versions.save(gui("two"), null, "u", "n", false, null, guis::save).version());
        assertEquals("orphan", Files.readString(folder().resolve("2.json")));
        assertEquals("two", versions.get("shop", 3).orElseThrow().title);
    }

    /** A version file that landed before a crash, past the index's next number, keeps its bytes and its number. */
    @Test
    void orphanVersionFilesBeyondTheIndexAreNeverOverwritten() throws Exception {
        release("one");
        String orphan = GuiCodec.toPrettyJson(gui("orphan-draft"));
        Files.writeString(folder().resolve("2.json"), orphan);
        Files.writeString(folder().resolve("3.json"), "not json at all");

        restart();

        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        assertEquals(orphan, Files.readString(folder().resolve("2.json")));
        assertEquals(4, versions.save(gui("next"), null, "u", "n", false, null, guis::save).version());
        assertEquals(orphan, Files.readString(folder().resolve("2.json")), "the next save must not reuse an orphan's slot");
        assertEquals("not json at all", Files.readString(folder().resolve("3.json")));
        assertEquals("next", versions.get("shop", 4).orElseThrow().title);
        assertEquals("one", versions.released("shop").orElseThrow().title);
    }

    @Test
    void crashBetweenPublishAndIndexKeepsTheLiveGui() throws Exception {
        release("one");
        // Live file already holds the new GUI, the index still names version 1
        guis.save(gui("two"));

        restart();

        assertEquals("two", guis.get("shop").orElseThrow().title);
        assertEquals("two", versions.released("shop").orElseThrow().title);
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
    }

    @Test
    void indexPointingToAMissingFileStartsAndSavesAgain() throws Exception {
        release("one");
        draft("two");
        Files.delete(folder().resolve("2.json"));

        assertTrue(restart().isEmpty());

        assertEquals("one", guis.get("shop").orElseThrow().title);
        assertTrue(versions.get("shop", 2).isEmpty());
        assertEquals(3, versions.save(gui("three"), null, "u", "n", false, null, guis::save).version());
    }

    /** Deleting the latest version file must not lose it forever: re-saving the same GUI restores it under the same number. */
    @Test
    void unchangedSaveRestoresAMissingLatestVersionFile() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(withCommand("one", "warp one"), null, "u", "n", true, null, guis::save).status());
        assertEquals(1, versions.knownTuples("shop").size());
        Files.delete(folder().resolve("1.json"));
        assertTrue(versions.get("shop", 1).isEmpty());
        assertTrue(versions.knownTuples("shop").isEmpty(), "the missing file drops its tuples until it is restored");

        VersionStore.Outcome outcome = versions.save(withCommand("one", "warp one"), null, "u", "n", false, null, guis::save);

        assertEquals(VersionStore.Status.UNCHANGED, outcome.status());
        assertEquals(1, outcome.version(), "restoring keeps the version number");
        assertTrue(outcome.published());
        assertTrue(Files.isRegularFile(folder().resolve("1.json")), "the file is restored from the saved GUI");
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals(1, versions.knownTuples("shop").size());

        assertTrue(restart().isEmpty(), "the restored file loads clean");
        assertEquals(1, versions.versionCount("shop"), "no new version was created");
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
    }

    /** The release branch of an unchanged save must restore the file too, not only publish the GUI from memory. */
    @Test
    void releasingAnUnchangedSaveRestoresAMissingLatestVersionFile() throws Exception {
        release("one");
        draft("two");
        Files.delete(folder().resolve("2.json"));
        assertTrue(versions.get("shop", 2).isEmpty());

        VersionStore.Outcome outcome = versions.save(gui("two"), null, "u", "n", true, null, guis::save);

        assertEquals(VersionStore.Status.SAVED, outcome.status());
        assertEquals(2, outcome.version());
        assertTrue(outcome.published());
        assertTrue(Files.isRegularFile(folder().resolve("2.json")), "the file is restored from the saved GUI");
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
        assertEquals("two", guis.get("shop").orElseThrow().title);

        assertTrue(restart().isEmpty(), "the restored file loads clean");
        assertEquals(2, versions.versionCount("shop"), "no new version was created");
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals("two", versions.released("shop").orElseThrow().title);
    }

    /** A directory at the version path is left in place: restoring only ever fills a truly missing file. */
    @Test
    void aDirectoryAtTheLatestVersionPathIsNotOverwritten() throws Exception {
        release("one");
        draft("two");
        Path blocked = folder().resolve("2.json");
        Files.delete(blocked);
        Files.createDirectory(blocked);
        Files.writeString(blocked.resolve("child.txt"), "keep");

        VersionStore.Outcome outcome = versions.save(gui("two"), null, "u", "n", false, null, guis::save);

        assertEquals(VersionStore.Status.UNCHANGED, outcome.status());
        assertEquals(2, outcome.version());
        assertTrue(Files.isDirectory(blocked), "the directory is not overwritten");
        assertEquals("keep", Files.readString(blocked.resolve("child.txt")));
        assertTrue(versions.get("shop", 2).isEmpty(), "a directory cannot be read as a version");

        VersionStore.Outcome released = versions.save(gui("two"), null, "u", "n", true, null, guis::save);

        assertEquals(VersionStore.Status.SAVED, released.status());
        assertEquals(2, released.version());
        assertTrue(released.published());
        assertTrue(Files.isDirectory(blocked), "the release branch leaves the directory in place too");
        assertEquals("keep", Files.readString(blocked.resolve("child.txt")));
        assertEquals("two", guis.get("shop").orElseThrow().title, "publishing still uses the GUI from memory");
    }

    /** A latest file deleted by hand is rewritten at startup from the hash-equal released file, under the same number. */
    @Test
    void startupAdoptRestoresAMissingLatestVersionFile() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(withCommand("one", "warp one"), null, "u", "n", true, null, guis::save).status());
        assertEquals(1, versions.knownTuples("shop").size());
        Files.delete(folder().resolve("1.json"));

        List<String> problems = restart();

        assertTrue(problems.isEmpty(), problems.toString());
        assertTrue(Files.isRegularFile(folder().resolve("1.json")), "the file is restored from the released GUI");
        assertFalse(Files.exists(folder().resolve("2.json")), "no new version was created");
        assertEquals(1, versions.versionCount("shop"));
        assertEquals(1, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.latest("shop").orElseThrow().title);
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals(1, versions.knownTuples("shop").size(), "the restored file brings its tuples back");
    }

    /** At startup too, restoring only ever fills a truly missing file: a directory there stays untouched. */
    @Test
    void startupAdoptLeavesADirectoryAtTheLatestVersionPathUntouched() throws Exception {
        release("one");
        Path blocked = folder().resolve("1.json");
        Files.delete(blocked);
        Files.createDirectory(blocked);
        Files.writeString(blocked.resolve("child.txt"), "keep");

        List<String> problems = restart();

        assertTrue(problems.isEmpty(), problems.toString());
        assertTrue(Files.isDirectory(blocked), "the directory is not overwritten");
        assertEquals("keep", Files.readString(blocked.resolve("child.txt")));
        assertTrue(versions.get("shop", 1).isEmpty(), "a directory cannot be read as a version");
        assertEquals(1, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    /** At startup too, filling only ever writes a truly missing file: a broken symlink there stays untouched. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void startupAdoptLeavesABrokenSymlinkAtTheLatestVersionPathUntouched() throws Exception {
        release("one");
        Path blocked = folder().resolve("1.json");
        Files.delete(blocked);
        Path target = root.resolve("no-such-version-target.json");
        Files.createSymbolicLink(blocked, target);
        assertFalse(Files.exists(blocked), "the link dangles");
        assertTrue(Files.exists(blocked, LinkOption.NOFOLLOW_LINKS));

        List<String> problems = restart();

        assertTrue(problems.isEmpty(), problems.toString());
        assertTrue(Files.isSymbolicLink(blocked), "the link is not overwritten from the released GUI");
        assertEquals(target, Files.readSymbolicLink(blocked));
        assertFalse(Files.exists(blocked), "the link still dangles");
        assertTrue(versions.get("shop", 1).isEmpty(), "a broken symlink cannot be read as a version");
        assertEquals(1, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    /** A corrupt existing file at the latest path is reported data, not a gap to fill: startup leaves it in place. */
    @Test
    void startupAdoptLeavesACorruptLatestVersionFileUntouched() throws Exception {
        release("one");
        Files.writeString(folder().resolve("1.json"), "{ broken");

        List<String> problems = restart();

        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals("{ broken", Files.readString(folder().resolve("1.json")));
        assertTrue(versions.get("shop", 1).isEmpty());
        assertEquals(1, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    /** The released file on disk cannot stand in for a missing draft: startup never fabricates the draft. */
    @Test
    void startupAdoptDoesNotFabricateAMissingDraft() throws Exception {
        release("one");
        draft("two");
        Files.delete(folder().resolve("2.json"));

        List<String> problems = restart();

        assertTrue(problems.isEmpty(), problems.toString());
        assertFalse(Files.exists(folder().resolve("2.json")), "the draft is not fabricated from the released GUI");
        assertTrue(versions.get("shop", 2).isEmpty());
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(2, versions.latestNumber("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.released("shop").orElseThrow().title);
        assertEquals("one", guis.get("shop").orElseThrow().title);
    }

    /** A restore that cannot be written is reported for its GUI only; the other GUIs still load and adopt. */
    @Test
    void aBlockedStartupRestoreIsReportedAndDoesNotStopTheOthers() throws Exception {
        release("one");
        GuiDefinition other = gui("other");
        other.id = "other";
        guis.save(other);
        Files.delete(folder().resolve("1.json"));
        Files.createDirectory(folder().resolve("1.json.tmp"));

        List<String> problems = restart();

        assertTrue(problems.contains("shop versions"), problems.toString());
        assertFalse(Files.exists(folder().resolve("1.json")), "the blocked restore wrote nothing");
        assertTrue(Files.isDirectory(folder().resolve("1.json.tmp")), "the blocker stays in place");
        assertTrue(versions.has("other"), "the other GUI still joins the version history");
        assertEquals("other", versions.latest("other").orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertTrue(versions.get("shop", 1).isEmpty());
    }

    @Test
    void oneGuiThatCannotBeWrittenDoesNotStopTheOthers() throws Exception {
        release("one");
        GuiDefinition other = gui("other");
        other.id = "other";
        guis.save(other);
        guis.save(gui("edited by hand"));
        Files.createDirectory(folder().resolve("index.json.tmp"));

        List<String> problems = restart();

        assertTrue(problems.contains("shop versions"), problems.toString());
        assertTrue(versions.has("other"));
        assertEquals("edited by hand", guis.get("shop").orElseThrow().title);
    }

    @Test
    void strayTempFilesAreIgnored() throws Exception {
        release("one");
        Files.writeString(folder().resolve("2.json.tmp"), "half");
        Files.writeString(folder().resolve("index.json.tmp"), "half");
        Files.writeString(root.resolve("guis").resolve("shop.json.tmp"), "half");

        assertTrue(restart().isEmpty());

        assertEquals(1, versions.versionCount("shop"));
        assertEquals("one", guis.get("shop").orElseThrow().title);
        assertEquals(2, versions.save(gui("two"), null, "u", "n", true, null, guis::save).version());
    }


    @Test
    void aRebuiltIndexIsWrittenAndSurvivesTheNextStart() throws Exception {
        release("one");
        Files.writeString(folder().resolve("index.json"), "{ broken");
        restart();
        assertTrue(Files.readString(folder().resolve("index.json")).contains("\"versions\""));

        assertTrue(restart().isEmpty());
        assertEquals(1, versions.versionCount("shop"));
    }

    @Test
    void repeatedBreakageKeepsEveryBrokenIndex() throws Exception {
        release("one");
        Files.writeString(folder().resolve("index.json"), "first");
        restart();
        Files.writeString(folder().resolve("index.json"), "second");
        restart();
        assertEquals("first", Files.readString(folder().resolve("index.broken.0.json")));
        assertEquals("second", Files.readString(folder().resolve("index.broken.1.json")));
    }

    @Test
    void indexEntriesThatMakeNoSenseCountAsBroken() throws Exception {
        release("one");
        Files.writeString(folder().resolve("index.json"), "{\"schema\":1,\"next\":1,\"versions\":[null]}");
        assertTrue(restart().contains("shop/index.json"));
        assertEquals(1, versions.versionCount("shop"));
        Files.writeString(folder().resolve("index.json"), "{\"schema\":99,\"next\":1,\"versions\":[]}");
        assertTrue(restart().contains("shop/index.json"));
        assertEquals(1, versions.versionCount("shop"));
    }

    /** Deep nesting inside a versions entry must rebuild like every broken index, never overflow or stop the load. */
    @Test
    void aDeeplyNestedIndexIsRebuiltFromTheVersionFiles() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "first label", "u", "n", true, null, guis::save).status());
        draft("two");
        String deep = "[".repeat(200_000) + "]".repeat(200_000);
        String broken = "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":1,\"message\":" + deep + "},{\"v\":2}]}";
        Files.writeString(folder().resolve("index.json"), broken);

        List<String> problems = restart();

        assertTrue(problems.contains("shop/index.json"), problems.toString());
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertNull(versions.meta("shop", 1).message, "rebuilt from the version files, not trusted");
        assertEquals(broken, Files.readString(folder().resolve("index.broken.0.json")), "the broken index stays for the admin");

        assertEquals(3, versions.save(gui("three"), null, "u", "n", false, null, guis::save).version());
        assertTrue(restart().isEmpty(), "the rebuilt index loads clean");
        assertEquals(3, versions.versionCount("shop"));
        assertEquals("three", versions.get("shop", 3).orElseThrow().title);
        assertFalse(Files.exists(folder().resolve("index.broken.1.json")), "a clean load preserves nothing new");
    }

    /** Impossible or duplicate version numbers in the index are phantom rows; the history must come from the files. */
    @Test
    void indexWithImpossibleOrDuplicateVersionNumbersIsRebuilt() throws Exception {
        release("one");
        draft("two");
        String[] broken = {
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":1},{\"v\":1},{\"v\":2}]}",
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":0},{\"v\":1},{\"v\":2}]}",
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":-1},{\"v\":1},{\"v\":2}]}",
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":1},{\"v\":2},{\"v\":2147483647}]}",
                "{\"schema\":1,\"next\":2147483647,\"released\":1,\"versions\":[{\"v\":1},{\"v\":2}]}"
        };
        for (String index : broken) {
            Files.writeString(folder().resolve("index.json"), index);
            assertTrue(restart().contains("shop/index.json"), index);
            assertEquals(2, versions.versionCount("shop"), index);
            assertEquals(List.of(2, 1), versions.history("shop").stream().map(m -> m.v).toList(), index);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title, index);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title, index);
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"), index);
        }

        assertEquals(3, versions.save(gui("three"), null, "u", "n", false, null, guis::save).version());
        assertEquals("one", GuiCodec.fromJson(Files.readString(folder().resolve("1.json"))).title);
        assertEquals("two", GuiCodec.fromJson(Files.readString(folder().resolve("2.json"))).title);
    }

    /** A released pointer that names no version row is a broken index: rebuild, preserve, recompute released from the live file. */
    @Test
    void indexWithReleasedNamingNoVersionRowIsRebuiltAndPreserved() throws Exception {
        release("one");
        draft("two");
        String valid = Files.readString(folder().resolve("index.json"));
        String[] brokenIndexes = {
                valid.replaceAll("\"released\":-?\\d+", "\"released\":99"),
                valid.replaceAll("\"released\":-?\\d+", "\"released\":0"),
                valid.replaceAll("\"released\":-?\\d+", "\"released\":-1")
        };
        for (int i = 0; i < brokenIndexes.length; i++) {
            String broken = brokenIndexes[i];
            Files.writeString(folder().resolve("index.json"), broken);

            assertTrue(restart().contains("shop/index.json"), broken);
            assertEquals(2, versions.versionCount("shop"), "no extra version is created: " + broken);
            assertEquals(List.of(2, 1), versions.history("shop").stream().map(m -> m.v).toList(), broken);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title, broken);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title, broken);
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"),
                    "released is recomputed from the live file's hash: " + broken);
            assertEquals("one", versions.released("shop").orElseThrow().title, broken);
            assertEquals(broken, Files.readString(folder().resolve("index.broken." + i + ".json")),
                    "the broken index stays for the admin: " + broken);
            assertFalse(Files.exists(folder().resolve("3.json")), broken);
        }

        assertTrue(restart().isEmpty(), "the rebuilt index loads clean on the next start");
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.3.json")), "a clean load preserves nothing new");
    }

    /** next=1000000000 would allocate a 10-digit file name that no restart can read back. */
    @Test
    void indexWithNextPastTheLargestVersionNumberIsRebuilt() throws Exception {
        release("one");
        String index = Files.readString(folder().resolve("index.json")).replaceAll("\"next\":\\d+", "\"next\":1000000000");
        Files.writeString(folder().resolve("index.json"), index);

        assertTrue(restart().contains("shop/index.json"));
        assertEquals(1, versions.versionCount("shop"), "no spurious adopt version");
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("1000000000.json")));

        assertEquals(2, versions.save(gui("two"), null, "u", "n", false, null, guis::save).version());
        restart();
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        assertFalse(Files.exists(folder().resolve("1000000000.json")));
    }

    /** The largest 9-digit number still saves and loads; the save after it refuses instead of writing a 10-digit file. */
    @Test
    void saveAtTheLargestVersionNumberStillLoadsAndTheNextOneRefuses() throws Exception {
        release("one");
        String index = Files.readString(folder().resolve("index.json")).replaceAll("\"next\":\\d+", "\"next\":999999999");
        Files.writeString(folder().resolve("index.json"), index);
        assertTrue(restart().isEmpty());
        assertEquals(1, versions.versionCount("shop"));

        assertEquals(999999999, versions.save(gui("two"), null, "u", "n", false, null, guis::save).version());
        assertTrue(Files.exists(folder().resolve("999999999.json")));
        assertTrue(restart().isEmpty());
        assertEquals(List.of(999999999, 1), versions.history("shop").stream().map(m -> m.v).toList());
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals("two", versions.get("shop", 999999999).orElseThrow().title);

        assertEquals(VersionStore.Status.TOO_MANY, versions.save(gui("three"), null, "u", "n", false, null, guis::save).status());
        assertFalse(Files.exists(folder().resolve("1000000000.json")));
        assertTrue(restart().isEmpty());
        assertEquals(2, versions.versionCount("shop"));
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    /** Gson parses string numbers and coerces numbers into String fields, so wrong types must rebuild like every broken index. */
    @Test
    void indexWithStringTypedValuesIsRebuiltNotTrusted() throws Exception {
        release("one");
        draft("two");
        String[] brokenIndexes = {
                "{\"schema\":\"1\",\"next\":\"3\",\"released\":\"1\",\"versions\":[{\"v\":\"1\",\"message\":\"label\"},{\"v\":2}]}",
                "{\"schema\":1,\"next\":\"3\",\"released\":1,\"versions\":[{\"v\":1,\"message\":\"label\"},{\"v\":2}]}",
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":1,\"message\":123},{\"v\":2}]}",
                "{\"schema\":1,\"next\":3,\"released\":1,\"versions\":[{\"v\":1,\"added\":\"2\"},{\"v\":2}]}"
        };
        for (int i = 0; i < brokenIndexes.length; i++) {
            String broken = brokenIndexes[i];
            Files.writeString(folder().resolve("index.json"), broken);

            assertTrue(restart().contains("shop/index.json"), broken);
            assertEquals(2, versions.versionCount("shop"), broken);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title, broken);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title, broken);
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"), broken);
            assertNull(versions.meta("shop", 1).message, "rebuilt from the version files, not trusted: " + broken);
            assertEquals(broken, Files.readString(folder().resolve("index.broken." + i + ".json")), broken);
        }
    }

    /** A missing versions field must count as broken like an explicit null, not as an empty history. */
    @Test
    void indexWithoutVersionsFieldIsRebuiltNotTrusted() throws Exception {
        release("one");
        release("two");
        Files.writeString(folder().resolve("index.json"), "{\"schema\":1,\"next\":1,\"released\":1}");

        assertTrue(restart().contains("shop/index.json"));
        assertEquals(2, versions.versionCount("shop"));
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
        assertEquals("two", versions.get("shop", 2).orElseThrow().title);
    }

    /** An explicit schema 0 or below is not a known index format; like every sibling store it counts as broken. */
    @Test
    void indexWithSchemaZeroOrNegativeIsRebuiltAndPreserved() throws Exception {
        release("one");
        release("two");
        String valid = Files.readString(folder().resolve("index.json"));
        String[] brokenIndexes = {
                valid.replaceFirst("\"schema\":1", "\"schema\":0"),
                valid.replaceFirst("\"schema\":1", "\"schema\":-1")
        };
        for (int i = 0; i < brokenIndexes.length; i++) {
            String broken = brokenIndexes[i];
            Files.writeString(folder().resolve("index.json"), broken);

            assertTrue(restart().contains("shop/index.json"), broken);
            assertEquals(2, versions.versionCount("shop"), broken);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title, broken);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title, broken);
            assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"), broken);
            assertNull(versions.meta("shop", 1).message, "rebuilt from the version files: " + broken);
            assertEquals(broken, Files.readString(folder().resolve("index.broken." + i + ".json")), broken);
            assertTrue(Files.readString(folder().resolve("index.json")).contains("\"schema\":1"), broken);
        }
    }

    /** Legacy indexes without a schema field keep the default 1 and load as they are, like an explicit schema 1. */
    @Test
    void indexWithoutSchemaFieldOrWithSchemaOneLoadsWithoutRebuild() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "label", "u", "n", true, null, guis::save).status());
        String valid = Files.readString(folder().resolve("index.json"));

        assertTrue(restart().isEmpty());
        assertEquals("label", versions.meta("shop", 1).message);
        assertFalse(Files.exists(folder().resolve("index.broken.0.json")));

        Files.writeString(folder().resolve("index.json"), valid.replace("\"schema\":1,", ""));
        assertTrue(restart().isEmpty());
        assertEquals(1, versions.versionCount("shop"));
        assertEquals("label", versions.meta("shop", 1).message, "loaded as-is, not rebuilt");
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertFalse(Files.exists(folder().resolve("index.broken.0.json")), "no rebuild, so nothing preserved as broken");
    }

    @Test
    void aTooSmallNextNumberCannotOverwriteAVersion() throws Exception {
        release("one");
        release("two");
        String index = Files.readString(folder().resolve("index.json")).replaceAll("\"next\":\\d+", "\"next\":1");
        Files.writeString(folder().resolve("index.json"), index);
        restart();
        assertEquals(3, versions.save(gui("three"), null, "u", "n", false, null, guis::save).version());
        assertEquals("one", versions.get("shop", 1).orElseThrow().title);
    }

    @Test
    void historyIsNewestFirstAndCopied() throws Exception {
        release("one");
        draft("two");
        assertEquals(List.of(2, 1), versions.history("shop").stream().map(m -> m.v).toList());
        versions.history("shop").getFirst().message = "changed";
        assertNull(versions.meta("shop", 2).message, "callers get copies");
        assertEquals(List.of(), versions.history("nope"));
        assertEquals(0, versions.latestNumber("nope"));
        assertEquals(0, versions.versionCount("nope"));
        assertNull(versions.releasedNumber("nope"));
        assertNull(versions.meta("nope", 1));
        assertTrue(versions.latest("nope").isEmpty());
        assertTrue(versions.get("shop", 0).isEmpty());
        assertTrue(versions.get("shop", 99).isEmpty());
        assertTrue(versions.get("../shop", 1).isEmpty());
        assertEquals(java.util.Set.of("shop"), versions.ids());
        assertEquals(1, versions.size());
    }

    private static GuiDefinition withCommand(String title, String command) {
        GuiDefinition g = gui(title);
        io.zfzfg.mygui.common.model.Element button = new io.zfzfg.mygui.common.model.Element("b",
                io.zfzfg.mygui.common.model.ElementType.BUTTON, new io.zfzfg.mygui.common.model.Rect(0, 0, 5, 5));
        button.action = new io.zfzfg.mygui.common.model.Action(io.zfzfg.mygui.common.model.ActionType.RUN_PLAYER, null);
        button.action.command = command;
        g.elements.add(button);
        return g;
    }

    @Test
    void knownCommandsComeFromTheLatestAndTheReleasedVersion() throws Exception {
        versions.save(withCommand("live", "warp live"), null, "u", "n", true, null, guis::save);
        versions.save(withCommand("new", "warp draft"), null, "u", "n", false, null, guis::save);

        assertEquals(2, versions.knownTuples("shop").size());
        assertEquals(1, versions.releasedTuples("shop").size());
        assertTrue(versions.releasedTuples("shop").iterator().next().contains("warp live"));
        assertEquals(1, versions.meta("shop", 2).commandCount);
        assertEquals(0, versions.meta("shop", 2).consoleCount);
    }

    @Test
    void savingAgainChangesNothingAndReleasingTheSameIsOneStep() throws Exception {
        draft("one");
        VersionStore.Outcome same = versions.save(gui("one"), null, "u", "n", false, null, guis::save);
        assertEquals(VersionStore.Status.UNCHANGED, same.status());
        assertFalse(same.published());
        assertEquals(1, same.version());
        assertFalse(guis.has("shop"), "a draft does not reach the live file");

        VersionStore.Outcome released = versions.save(gui("one"), null, "u", "n", true, null, guis::save);
        assertEquals(VersionStore.Status.SAVED, released.status());
        assertTrue(released.published());
        assertEquals(1, versions.versionCount("shop"));
        assertTrue(guis.has("shop"));

        VersionStore.Outcome again = versions.save(gui("one"), null, "u", "n", true, null, guis::save);
        assertEquals(VersionStore.Status.UNCHANGED, again.status());
        assertTrue(again.published());
    }

    @Test
    void deletingAVersionFollowsTheRules() throws Exception {
        release("one");
        draft("two");
        draft("three");
        assertEquals(VersionStore.Status.PROTECTED, versions.deleteOne("shop", 1).status());
        assertEquals(VersionStore.Status.NOT_FOUND, versions.deleteOne("shop", 99).status());
        assertEquals(VersionStore.Status.NOT_FOUND, versions.deleteOne("nope", 1).status());
        assertEquals(VersionStore.Status.SAVED, versions.deleteOne("shop", 2).status());
        assertFalse(Files.exists(folder().resolve("2.json")));
        assertEquals(4, versions.save(gui("four"), null, "u", "n", false, null, guis::save).version(), "numbers are never reused");

        draft("five");
        assertEquals(2, versions.deleteOld("shop"), "three and four go, the released one and the newest stay");
        assertFalse(Files.exists(folder().resolve("3.json")));
        assertEquals(0, versions.deleteOld("shop"));
        assertEquals(0, versions.deleteOld("nope"));
        restart();
        assertEquals(List.of(5, 1), versions.history("shop").stream().map(m -> m.v).toList());

        assertTrue(versions.deleteGui("shop"));
        assertFalse(Files.exists(folder()));
        assertFalse(versions.deleteGui("shop"));
        assertFalse(versions.deleteGui("../x"));
    }

    /**
     * The index is written before the version file goes, so a file that cannot be deleted is
     * only unused disk space: the delete still succeeds and the number stays taken.
     */
    @Test
    void undeletableDroppedVersionFileDoesNotFailDeleteOne() throws Exception {
        draft("one");
        release("two");
        Path dropped = folder().resolve("1.json");
        Files.delete(dropped);
        Path blocked = Files.createDirectory(dropped);
        Files.writeString(blocked.resolve("child"), "x");

        assertEquals(VersionStore.Status.SAVED, versions.deleteOne("shop", 1).status());
        assertEquals(List.of(2), versions.history("shop").stream().map(m -> m.v).toList(), "the index no longer names the dropped version");
        assertTrue(versions.get("shop", 1).isEmpty());
        assertNull(versions.meta("shop", 1));
        assertTrue(Files.isDirectory(blocked), "the undeletable directory stays behind");
        assertEquals("x", Files.readString(blocked.resolve("child")));
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
        assertEquals("two", versions.released("shop").orElseThrow().title);

        assertEquals(3, versions.save(gui("three"), null, "u", "n", false, null, guis::save).version(), "the dropped number is never reused");

        assertTrue(restart().isEmpty());
        assertEquals(List.of(3, 2), versions.history("shop").stream().map(m -> m.v).toList());
        assertTrue(versions.get("shop", 1).isEmpty());
        assertNull(versions.meta("shop", 1));
        assertTrue(Files.isDirectory(blocked), "a restart leaves the directory behind too");
        assertEquals("x", Files.readString(blocked.resolve("child")));
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
        assertEquals("two", versions.released("shop").orElseThrow().title);
        assertEquals("three", versions.get("shop", 3).orElseThrow().title);
        assertEquals(4, versions.save(gui("four"), null, "u", "n", false, null, guis::save).version(), "a restart still does not reuse the dropped number");
    }

    /** A folder that cannot be emptied must not lose its in-memory history either. */
    @Test
    void failedDeleteGuiKeepsVersionHistoryInMemory() throws Exception {
        release("one");
        draft("two");
        Path folder = folder();
        PosixFileAttributeView view = Files.getFileAttributeView(folder, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the folder read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really blocks deletes.
            boolean blocked;
            try {
                Path probe = Files.createFile(folder.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            assertThrows(IOException.class, () -> versions.deleteGui("shop"));
            assertTrue(versions.has("shop"), "a failed delete must keep the history in memory, matching the files");
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
            assertTrue(Files.exists(folder.resolve("1.json")));
            assertTrue(Files.exists(folder.resolve("2.json")));
            assertTrue(Files.exists(folder.resolve("index.json")));
        } finally {
            view.setPermissions(writable);
        }

        assertTrue(versions.deleteGui("shop"));
        assertFalse(versions.has("shop"));
        assertEquals(0, versions.latestNumber("shop"));
        assertEquals(0, versions.versionCount("shop"));
        assertFalse(Files.exists(folder));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");
    }

    /**
     * A blocked nested entry must not lose the index first: without it a restart would rebuild
     * the history from the version files and drop messages, authors and the released number.
     */
    @Test
    void failedDeleteGuiKeepsIndexWhenNestedEntryIsBlocked() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "first message", "alice", "Alice", true, null, guis::save).status());
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("two"), "second message", "bob", "Bob", false, null, guis::save).status());
        Path folder = folder();
        String indexBefore = Files.readString(folder.resolve("index.json"));
        Path blocked = Files.createDirectories(folder.resolve("blocked"));
        Files.writeString(blocked.resolve("child"), "x");
        PosixFileAttributeView view = Files.getFileAttributeView(blocked, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make a folder read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really blocks deletes.
            boolean isBlocked;
            try {
                Path probe = Files.createFile(blocked.resolve("probe"));
                Files.delete(probe);
                isBlocked = false;
            } catch (IOException e) {
                isBlocked = true;
            }
            Assumptions.assumeTrue(isBlocked, "a read-only folder does not block deletes here");

            assertThrows(IOException.class, () -> versions.deleteGui("shop"));
            assertTrue(versions.has("shop"), "a failed delete must keep the history in memory, matching the files");
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("Alice", versions.meta("shop", 1).byName);
            assertEquals("second message", versions.meta("shop", 2).message);
            assertEquals("Bob", versions.meta("shop", 2).byName);
            assertTrue(Files.exists(folder.resolve("1.json")));
            assertTrue(Files.exists(folder.resolve("2.json")));
            assertEquals(indexBefore, Files.readString(folder.resolve("index.json")), "the index must survive a failed delete unchanged");

            // A fresh store over the same folder (a restart) must see the same history, including messages.
            restart();
            assertTrue(versions.has("shop"));
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("Alice", versions.meta("shop", 1).byName);
            assertEquals("second message", versions.meta("shop", 2).message);
            assertEquals("Bob", versions.meta("shop", 2).byName);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        } finally {
            view.setPermissions(writable);
        }

        assertTrue(versions.deleteGui("shop"));
        assertFalse(versions.has("shop"));
        assertFalse(Files.exists(folder));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");
    }

    /**
     * A blocked entry that sorts after the version files must fail before any version file goes:
     * deleting in path order would remove 1.json and 2.json first and then abort, leaving the
     * index (and memory) naming versions that are gone.
     */
    @Test
    void failedDeleteGuiKeepsVersionsWhenBlockedEntrySortsAfterThem() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "first message", "alice", "Alice", true, null, guis::save).status());
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("two"), "second message", "bob", "Bob", false, null, guis::save).status());
        Path folder = folder();
        String indexBefore = Files.readString(folder.resolve("index.json"));
        Path blocked = Files.createDirectories(folder.resolve("0blocked"));
        Files.writeString(blocked.resolve("child"), "x");
        PosixFileAttributeView view = Files.getFileAttributeView(blocked, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make a folder read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really blocks deletes.
            boolean isBlocked;
            try {
                Path probe = Files.createFile(blocked.resolve("probe"));
                Files.delete(probe);
                isBlocked = false;
            } catch (IOException e) {
                isBlocked = true;
            }
            Assumptions.assumeTrue(isBlocked, "a read-only folder does not block deletes here");

            assertThrows(IOException.class, () -> versions.deleteGui("shop"));
            assertTrue(versions.has("shop"), "a failed delete must keep the history in memory, matching the files");
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("Alice", versions.meta("shop", 1).byName);
            assertEquals("second message", versions.meta("shop", 2).message);
            assertEquals("Bob", versions.meta("shop", 2).byName);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
            assertTrue(Files.exists(folder.resolve("1.json")));
            assertTrue(Files.exists(folder.resolve("2.json")));
            assertEquals(indexBefore, Files.readString(folder.resolve("index.json")), "the index must survive a failed delete unchanged");

            // A fresh store over the same folder (a restart) must see the same history, including messages.
            restart();
            assertTrue(versions.has("shop"));
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("Alice", versions.meta("shop", 1).byName);
            assertEquals("second message", versions.meta("shop", 2).message);
            assertEquals("Bob", versions.meta("shop", 2).byName);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        } finally {
            view.setPermissions(writable);
        }

        assertTrue(versions.deleteGui("shop"));
        assertFalse(versions.has("shop"));
        assertFalse(Files.exists(folder));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");
    }

    /**
     * An unreadable subfolder fails the walk before anything is deleted. It must surface as the
     * declared IOException, not UncheckedIOException, or MyGuiServer's cleanup stops there.
     */
    @Test
    void failedDeleteGuiKeepsHistoryWhenNestedFolderIsUnreadable() throws Exception {
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("one"), "first message", "alice", "Alice", true, null, guis::save).status());
        assertEquals(VersionStore.Status.SAVED, versions.save(gui("two"), "second message", "bob", "Bob", false, null, guis::save).status());
        Path folder = folder();
        String indexBefore = Files.readString(folder.resolve("index.json"));
        Path blocked = Files.createDirectories(folder.resolve("locked"));
        Files.writeString(blocked.resolve("child"), "x");
        PosixFileAttributeView view = Files.getFileAttributeView(blocked, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make a folder unreadable");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> unreadable = EnumSet.copyOf(writable);
        unreadable.remove(PosixFilePermission.OWNER_READ);
        unreadable.remove(PosixFilePermission.GROUP_READ);
        unreadable.remove(PosixFilePermission.OTHERS_READ);
        view.setPermissions(unreadable);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really cannot be listed.
            boolean isUnreadable;
            try (var listing = Files.list(blocked)) {
                listing.toList();
                isUnreadable = false;
            } catch (IOException e) {
                isUnreadable = true;
            }
            Assumptions.assumeTrue(isUnreadable, "an unreadable folder does not block listing here");

            assertThrows(IOException.class, () -> versions.deleteGui("shop"),
                    "an unreadable subfolder must surface as IOException, not UncheckedIOException");
            assertTrue(versions.has("shop"), "a failed delete must keep the history in memory, matching the files");
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("Alice", versions.meta("shop", 1).byName);
            assertEquals("second message", versions.meta("shop", 2).message);
            assertEquals("Bob", versions.meta("shop", 2).byName);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
            assertTrue(Files.exists(folder.resolve("1.json")), "nothing is deleted when the walk fails");
            assertTrue(Files.exists(folder.resolve("2.json")), "nothing is deleted when the walk fails");
            assertEquals("x", Files.readString(blocked.resolve("child")), "nothing is deleted when the walk fails");
            assertEquals(indexBefore, Files.readString(folder.resolve("index.json")), "the index must survive a failed delete unchanged");

            // A fresh store over the same folder (a restart) must see the same history, including messages.
            restart();
            assertTrue(versions.has("shop"));
            assertEquals(2, versions.latestNumber("shop"));
            assertEquals(2, versions.versionCount("shop"));
            assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
            assertEquals("first message", versions.meta("shop", 1).message);
            assertEquals("one", versions.get("shop", 1).orElseThrow().title);
            assertEquals("two", versions.get("shop", 2).orElseThrow().title);
        } finally {
            view.setPermissions(writable);
        }

        assertTrue(versions.deleteGui("shop"));
        assertFalse(versions.has("shop"));
        assertFalse(Files.exists(folder));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");
    }

    /** A regular file where the versions folder should be must not survive deleteGui, or the next save fails forever. */
    @Test
    void deleteGuiRemovesARegularFileAtTheVersionsFolder() throws Exception {
        release("one");
        draft("two");
        Path folder = folder();
        List<Path> paths;
        try (var walk = Files.walk(folder)) {
            paths = walk.sorted(java.util.Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) Files.delete(path);
        Files.writeString(folder, "stray file");

        assertTrue(Files.isRegularFile(folder));

        assertTrue(versions.deleteGui("shop"));
        assertFalse(Files.exists(folder, LinkOption.NOFOLLOW_LINKS), "the stray file is gone");
        assertFalse(versions.has("shop"));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");

        assertEquals(VersionStore.Status.SAVED,
                versions.save(gui("new"), null, "u", "n", true, null, guis::save).status(), "the same id can be created again");
        assertEquals("new", versions.released("shop").orElseThrow().title);
        assertEquals(1, versions.versionCount("shop"));
    }

    /** An unwritable versions root must fail the delete before the stray file goes, keeping the history. */
    @Test
    void failedDeleteGuiKeepsHistoryWhenParentOfStrayFileIsBlocked() throws Exception {
        release("one");
        Path folder = folder();
        List<Path> paths;
        try (var walk = Files.walk(folder)) {
            paths = walk.sorted(java.util.Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) Files.delete(path);
        Files.writeString(folder, "stray file");

        Path versionsDir = root.resolve("versions");
        PosixFileAttributeView view = Files.getFileAttributeView(versionsDir, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the folder read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            // Root ignores the mode bits, so only keep the test where the folder really blocks deletes.
            boolean blocked;
            try {
                Path probe = Files.createFile(versionsDir.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            assertThrows(IOException.class, () -> versions.deleteGui("shop"));
            assertTrue(versions.has("shop"), "a failed delete must keep the history in memory, matching the files");
            assertEquals(1, versions.latestNumber("shop"));
            assertTrue(Files.exists(folder, LinkOption.NOFOLLOW_LINKS), "the stray file stays when the delete fails before it");
        } finally {
            view.setPermissions(writable);
        }

        assertTrue(versions.deleteGui("shop"));
        assertFalse(Files.exists(folder, LinkOption.NOFOLLOW_LINKS));
        assertFalse(versions.deleteGui("shop"), "a successful delete reports true only once");
    }

    @Test
    void releaseChecksItsInput() throws Exception {
        release("one");
        for (int bad : new int[]{0, -1, 99})
            assertEquals(VersionStore.Status.NOT_FOUND, versions.release("shop", bad, guis::save).status(), "version " + bad);
        assertEquals(VersionStore.Status.NOT_FOUND, versions.release("nope", 1, guis::save).status());
        assertEquals(VersionStore.Status.NOT_FOUND, versions.release("../x", 1, guis::save).status());
        draft("two");
        Files.delete(folder().resolve("2.json"));
        assertEquals(VersionStore.Status.NOT_FOUND, versions.release("shop", 2, guis::save).status());
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
        assertEquals(VersionStore.Status.NOT_FOUND, versions.save(null, null, "u", "n", false, null, guis::save).status());
    }

    /** A null id must not throw here either: TreeMap.get(null) would, unlike the null-guarded siblings. */
    @Test
    void deletingWithANullIdDeletesNothing() throws Exception {
        release("one");
        assertEquals(VersionStore.Status.NOT_FOUND, versions.release(null, 1, guis::save).status());
        assertEquals(VersionStore.Status.NOT_FOUND, versions.deleteOne(null, 1).status());
        assertEquals(0, versions.deleteOld(null));
        assertEquals(1, versions.versionCount("shop"), "the stored version stays untouched");
        assertEquals(Integer.valueOf(1), versions.releasedNumber("shop"));
    }

    @Test
    void aReleaseAfterRestartPublishesTheChosenVersion() throws Exception {
        release("one");
        draft("two");
        restart();
        versions.release("shop", 2, guis::save);
        restart();
        assertEquals(Integer.valueOf(2), versions.releasedNumber("shop"));
        assertEquals("two", guis.get("shop").orElseThrow().title);
    }

    @Test
    void foldersThatAreNoGuiIdsAreReportedAndKept() throws Exception {
        Files.createDirectories(root.resolve("versions/Bad Id"));
        assertTrue(restart().contains("Bad Id"));
        assertTrue(Files.isDirectory(root.resolve("versions/Bad Id")));
        Files.createDirectories(root.resolve("versions/empty"));
        assertFalse(restart().contains("empty"));
        assertFalse(versions.has("empty"));
    }
}
