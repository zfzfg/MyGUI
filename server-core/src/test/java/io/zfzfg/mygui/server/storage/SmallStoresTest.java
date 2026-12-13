package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.ProvidedGuiMerge;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.server.RateLimiter;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SmallStoresTest {
    @TempDir
    Path dir;

    @Test
    void brokenAccessFileClosesItsGuiAndStaysOnDisk() throws Exception {
        Files.writeString(dir.resolve("bad.meta.json"), "{ nope");
        Files.writeString(dir.resolve("nomode.meta.json"), "{\"open\":{}}");
        Files.writeString(dir.resolve("badmode.meta.json"), "{\"open\":{\"mode\":\"nonsense\"}}");
        Files.writeString(dir.resolve("array.meta.json"), "[]");
        Files.writeString(dir.resolve("BAD ID.meta.json"), "{}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));

        List<String> problems = store.loadAll();

        assertEquals(List.of("BAD ID.meta.json", "array.meta.json", "bad.meta.json", "badmode.meta.json", "nomode.meta.json"), problems);
        for (String id : List.of("bad", "nomode", "badmode", "array")) assertEquals(GuiAccess.ADMIN, store.access(id), id);
        assertEquals("{ nope", Files.readString(dir.resolve("bad.meta.json")));
    }

    @Test
    void nonStringAccessModeIsBrokenAndStaysClosed() throws Exception {
        List<String> ids = List.of("modearrayall", "modearrayperm", "modenum", "modebool", "modeobject", "modenull");
        Map<String, byte[]> contents = Map.of(
                "modearrayall", "{\"open\":{\"mode\":[\"all\"]}}".getBytes(StandardCharsets.UTF_8),
                "modearrayperm", "{\"open\":{\"mode\":[\"permission\"],\"permission\":\"mygui.shop\"}}".getBytes(StandardCharsets.UTF_8),
                "modenum", "{\"open\":{\"mode\":5}}".getBytes(StandardCharsets.UTF_8),
                "modebool", "{\"open\":{\"mode\":true}}".getBytes(StandardCharsets.UTF_8),
                "modeobject", "{\"open\":{\"mode\":{}}}".getBytes(StandardCharsets.UTF_8),
                "modenull", "{\"open\":{\"mode\":null}}".getBytes(StandardCharsets.UTF_8));
        for (String id : ids) Files.write(dir.resolve(id + ".meta.json"), contents.get(id));
        Files.writeString(dir.resolve("strall.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("stradmin.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"admin\"}}");
        Files.writeString(dir.resolve("strperm.meta.json"),
                "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":\"mygui.shop\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(List.of(
                "modearrayall.meta.json",
                "modearrayperm.meta.json",
                "modebool.meta.json",
                "modenull.meta.json",
                "modenum.meta.json",
                "modeobject.meta.json"), problems);
        for (String id : ids) {
            assertTrue(problems.contains(id + ".meta.json"), id + ": " + problems);
            assertTrue(store.isBroken(id), id);
            assertTrue(store.has(id), id);
            assertEquals(GuiAccess.ADMIN, store.access(id), id);
            assertArrayEquals(contents.get(id), Files.readAllBytes(dir.resolve(id + ".meta.json")),
                    id + ": the broken file stays byte-identical");
            assertThrows(IOException.class, () -> store.save(id, GuiAccess.ALL), id);
        }
        assertFalse(store.isBroken("strall"));
        assertEquals(GuiAccess.ALL, store.access("strall"));
        assertFalse(store.isBroken("stradmin"));
        assertEquals(GuiAccess.ADMIN, store.access("stradmin"));
        assertFalse(store.isBroken("strperm"));
        assertEquals(GuiAccess.Mode.PERMISSION, store.access("strperm").mode());
        assertEquals("mygui.shop", store.access("strperm").permission());
    }

    @Test
    void accessFileWithASchemaThisVersionDoesNotWriteIsBroken() throws Exception {
        Path future = dir.resolve("future.meta.json");
        byte[] futureBytes = "{\"schema\":99,\"open\":{\"mode\":\"all\"}}".getBytes(StandardCharsets.UTF_8);
        Files.write(future, futureBytes);
        Files.writeString(dir.resolve("zero.meta.json"), "{\"schema\":0,\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("current.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":\"mygui.shop\"}}");
        Files.writeString(dir.resolve("legacy.meta.json"), "{\"open\":{\"mode\":\"all\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();
        assertEquals(List.of("future.meta.json", "zero.meta.json"), problems);
        for (String id : List.of("future", "zero")) {
            assertTrue(store.isBroken(id), id);
            assertEquals(GuiAccess.ADMIN, store.access(id), id);
            assertTrue(store.has(id), id);
            assertThrows(IOException.class, () -> store.save(id, GuiAccess.ALL), id);
        }
        assertArrayEquals(futureBytes, Files.readAllBytes(future), "the unknown-schema file stays byte-identical");

        assertFalse(store.isBroken("current"));
        assertEquals(GuiAccess.Mode.PERMISSION, store.access("current").mode());
        assertEquals("mygui.shop", store.access("current").permission());
        store.save("current", GuiAccess.ALL);
        assertEquals(GuiAccess.ALL, store.access("current"));

        assertFalse(store.isBroken("legacy"));
        assertEquals(GuiAccess.ALL, store.access("legacy"));
        store.save("legacy", GuiAccess.ADMIN);
        assertEquals(GuiAccess.ADMIN, store.access("legacy"));
    }

    @Test
    void brokenAccessFileIsNotOverwrittenUntilRepairedAndReloaded() throws Exception {
        Path file = dir.resolve("bad.meta.json");
        byte[] broken = "{ nope".getBytes(StandardCharsets.UTF_8);
        Files.write(file, broken);
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());
        assertEquals(List.of("bad.meta.json"), store.loadAll());
        assertTrue(store.isBroken("bad"));
        assertEquals(GuiAccess.ADMIN, store.access("bad"));
        assertTrue(store.has("bad"));

        assertThrows(IOException.class, () -> store.save("bad", GuiAccess.ALL));
        assertArrayEquals(broken, Files.readAllBytes(file), "the broken file stays byte-identical");
        assertEquals(GuiAccess.ADMIN, store.access("bad"));

        // A legitimate ADMIN file is not broken and can be overwritten.
        store.save("shop", GuiAccess.ADMIN);
        assertFalse(store.isBroken("shop"));
        store.save("shop", GuiAccess.ALL);
        assertEquals(GuiAccess.ALL, store.access("shop"));

        // Repaired and reloaded: saving works again.
        Files.writeString(file, "{\"schema\":1,\"open\":{\"mode\":\"admin\"}}");
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken("bad"));
        store.save("bad", GuiAccess.ALL);
        assertEquals(GuiAccess.ALL, store.access("bad"));
    }

    @Test
    void brokenAccessFileCanStillBeDeletedWithItsGui() throws Exception {
        Path file = dir.resolve("bad.meta.json");
        Files.writeString(file, "{ nope");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());
        assertEquals(List.of("bad.meta.json"), store.loadAll());
        assertTrue(store.isBroken("bad"));

        store.delete("bad");
        assertFalse(Files.exists(file));
        assertFalse(store.isBroken("bad"));
        assertEquals(GuiAccess.ALL, store.access("bad"));
        store.save("bad", GuiAccess.ALL);
        assertEquals(GuiAccess.ALL, store.access("bad"));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBrokenSymlinkAppearingAfterLoadAtAnAccessFileIsNotOverwritten() throws Exception {
        Path file = dir.resolve("shop.meta.json");
        Logger log = Logger.getLogger("test-access-broken-symlink-after-load");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            GuiMetaStore store = new GuiMetaStore(dir, log);
            assertEquals(List.of(), store.loadAll(), "a genuinely missing file loads with no problem");
            assertEquals(GuiAccess.ALL, store.access("shop"));
            assertFalse(store.isBroken("shop"));
            assertFalse(store.has("shop"));
            assertTrue(warnings.isEmpty(), "a genuinely missing file is not reported: " + warnings);

            Path target = dir.resolve("no-such-meta-target.json");
            Files.createSymbolicLink(file, target);
            assertFalse(Files.exists(file), "the link dangles");
            assertTrue(Files.exists(file, LinkOption.NOFOLLOW_LINKS));

            IOException failure = assertThrows(IOException.class, () -> store.save("shop", GuiAccess.ALL),
                    "save is refused when the broken symlink appeared after the load");
            assertTrue(failure.getMessage().contains("Not overwriting the broken access file shop"),
                    failure.getMessage());
            assertTrue(store.isBroken("shop"), "the late link marks the id broken");
            assertTrue(store.has("shop"));
            assertEquals(GuiAccess.ADMIN, store.access("shop"), "access fails closed as at load");
            assertTrue(warnings.stream().anyMatch(message -> message.contains("shop.meta.json") && message.contains("broken")),
                    warnings.toString());
            assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place for the admin");
            assertEquals(target, Files.readSymbolicLink(file));
            assertFalse(Files.exists(file), "the link was not replaced by a regular file");
            assertFalse(Files.exists(target), "the link target was not created");
            assertThrows(IOException.class, () -> store.save("shop", GuiAccess.ADMIN),
                    "a later save stays refused while the id is broken");

            store.delete("shop");
            assertFalse(Files.exists(file, LinkOption.NOFOLLOW_LINKS), "delete with its GUI removes the link");
            assertFalse(store.isBroken("shop"));
            assertFalse(store.has("shop"));
            assertEquals(GuiAccess.ALL, store.access("shop"));
            store.save("shop", GuiAccess.ALL);
            assertTrue(Files.isRegularFile(file), "saving works again after the link is gone");
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void accessWithoutAFileIsOpenAndInvalidIdsAreClosed() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertEquals(GuiAccess.ALL, store.access("shop"));
        assertEquals(GuiAccess.ADMIN, store.access(null));
        assertEquals(GuiAccess.ADMIN, store.access("../shop"));
        assertThrows(IllegalArgumentException.class, () -> store.save("../shop", GuiAccess.ALL));
    }

    @Test
    void accessSurvivesARestart() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));
        store.loadAll();
        store.save("shop", GuiAccess.ADMIN);
        GuiMetaStore again = new GuiMetaStore(dir, Logger.getLogger("test"));
        assertEquals(List.of(), again.loadAll());
        assertEquals(GuiAccess.ADMIN, again.access("shop"));
        again.delete("shop");
        assertEquals(GuiAccess.ALL, again.access("shop"));
    }

    /** Moves a store directory aside and puts a regular file where the directory was. */
    private static Path replaceDirWithFile(Path directory) throws IOException {
        Path moved = directory.resolveSibling(directory.getFileName() + "-moved");
        Files.move(directory, moved);
        Files.writeString(directory, "not a directory");
        return moved;
    }

    private static void restoreDir(Path directory, Path moved) throws IOException {
        Files.delete(directory);
        Files.move(moved, directory);
    }

    @Test
    void aMetaDirectoryReplacedByAFileKeepsTheLastKnownAccess() throws Exception {
        Path metaDir = dir.resolve("meta");
        GuiMetaStore store = new GuiMetaStore(metaDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", GuiAccess.ADMIN);
        assertEquals(GuiAccess.ADMIN, store.access("shop"));

        Path moved = replaceDirWithFile(metaDir);
        assertThrows(IOException.class, store::loadAll);
        assertEquals(GuiAccess.ADMIN, store.access("shop"), "a failed reload must not fall back to ALL");
        assertTrue(store.has("shop"));

        restoreDir(metaDir, moved);
        Files.writeString(metaDir.resolve("shop.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        assertEquals(List.of(), store.loadAll());
        assertEquals(GuiAccess.ALL, store.access("shop"), "after the directory is back, loading reflects the disk");
    }

    @Test
    void playerDataRoundTripAndReset() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        store.unload(player);
        assertEquals("#FF000000", store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString());
        assertTrue(store.forGui(player, "other").isEmpty());

        store.set(player, "shop", "buy", "style.color", null);
        assertFalse(Files.exists(dir.resolve(player + ".json")), "an empty file is not kept");

        store.set(player, "shop", "buy", "style.color", "#FF000000");
        store.reset(player, null);
        assertTrue(store.forGui(player, "shop").isEmpty());
    }

    @Test
    void nullPlayerIsRejectedAndWritesNoFile() throws Exception {
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        assertTrue(store.forGui(null, "shop").isEmpty(), "forGui(null) reads as empty, like skin(null) reads as unset");
        assertThrows(IllegalArgumentException.class,
                () -> store.set(null, "shop", "buy", "style.color", "#FF000000"));
        assertThrows(IllegalArgumentException.class, () -> store.setSkin(null, "shop", "oak"));
        assertThrows(IllegalArgumentException.class, () -> store.setValue(null, "shop", "volume", "5"));
        assertThrows(IllegalArgumentException.class, () -> store.reset(null, "shop"));
        assertThrows(IllegalArgumentException.class, () -> store.reset(null, null));
        assertFalse(Files.exists(dir.resolve("null.json")), "no shared null.json file is written");
    }

    @Test
    void nullGuiElementOrPathIsRejectedAndLeavesPlayerDataUnchanged() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        Path file = dir.resolve(player + ".json");
        byte[] before = Files.readAllBytes(file);
        String beforeView = store.forGui(player, "shop").toString();

        assertThrows(IllegalArgumentException.class,
                () -> store.set(player, null, "buy", "style.color", "#FF111111"));
        assertThrows(IllegalArgumentException.class,
                () -> store.set(player, "shop", null, "style.color", "#FF111111"));
        assertThrows(IllegalArgumentException.class,
                () -> store.set(player, "bank", null, "style.color", "#FF111111"),
                "a null elementId for a new GUI must not add that GUI to the cache");
        assertThrows(IllegalArgumentException.class,
                () -> store.set(player, "shop", "buy", null, "#FF111111"));
        assertThrows(IllegalArgumentException.class,
                () -> store.set(player, "shop", "save", null, "#FF111111"),
                "a null path for a new element must not add that element to the cache");
        assertThrows(IllegalArgumentException.class,
                () -> store.setValue(player, null, "volume", "5"));
        assertThrows(IllegalArgumentException.class,
                () -> store.setValue(player, "shop", null, "5"));
        assertThrows(IllegalArgumentException.class,
                () -> store.setValue(player, "bank", null, "5"));

        assertArrayEquals(before, Files.readAllBytes(file), "a rejected call writes no file");
        assertEquals(beforeView, store.forGui(player, "shop").toString(), "a rejected call changes no cached view");
        assertTrue(store.forGui(player, "bank").isEmpty());

        // A later write must not flush a phantom entry a rejected call left in the cache.
        store.setValue(player, "shop", "volume", "5");
        String written = Files.readString(file);
        assertFalse(written.contains("\"bank\""), written);
        assertFalse(written.contains("\"save\""), written);

        // Valid calls, including removal through a null value, behave as before.
        store.setValue(player, "shop", "volume", null);
        assertFalse(store.forGui(player, "shop").has("volume"));
        store.set(player, "shop", "buy", "style.color", null);
        assertTrue(store.forGui(player, "shop").isEmpty());
        assertFalse(Files.exists(file), "an empty file is not kept");
    }

    @Test
    void invalidGuiOrElementIdIsRejectedAndLeavesPlayerDataUnchanged() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        Path file = dir.resolve(player + ".json");
        byte[] before = Files.readAllBytes(file);
        String beforeView = store.forGui(player, "shop").toString();

        List<String> invalidIds = List.of("", "BAD ID!", "Shop", "../shop", "a".repeat(33));
        for (String bad : invalidIds) {
            assertThrows(IllegalArgumentException.class,
                    () -> store.set(player, bad, "buy", "style.color", "#FF111111"), "guiId: " + bad);
            assertThrows(IllegalArgumentException.class,
                    () -> store.set(player, "shop", bad, "style.color", "#FF111111"), "elementId: " + bad);
            assertThrows(IllegalArgumentException.class,
                    () -> store.set(player, "bank", bad, "style.color", "#FF111111"),
                    "a bad elementId for a new GUI must not add that GUI to the cache: " + bad);
            assertThrows(IllegalArgumentException.class,
                    () -> store.setValue(player, bad, "volume", "5"), "setValue guiId: " + bad);
            assertThrows(IllegalArgumentException.class,
                    () -> store.setValue(player, "shop", bad, "5"), "setValue elementId: " + bad);
            assertThrows(IllegalArgumentException.class,
                    () -> store.setValue(player, "bank", bad, "5"),
                    "setValue with a bad elementId for a new GUI must not add that GUI to the cache: " + bad);
        }

        assertArrayEquals(before, Files.readAllBytes(file), "a rejected call writes no file");
        assertEquals(beforeView, store.forGui(player, "shop").toString(), "a rejected call changes no cached view");
        assertTrue(store.forGui(player, "bank").isEmpty());

        // A later write must not flush a phantom entry a rejected call left in the cache.
        store.setValue(player, "shop", "volume", "5");
        String written = Files.readString(file);
        assertFalse(written.contains("\"bank\""), written);
        assertFalse(written.contains("BAD ID!"), written);
        assertFalse(written.contains("../shop"), written);
        assertFalse(written.contains("a".repeat(33)), written);
    }

    @Test
    void resetForOneGuiKeepsTheOtherGuiAndRemovesTheFileWhenEmpty() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        store.set(player, "bank", "save", "style.color", "#FF00FF00");

        store.reset(player, "shop");

        assertTrue(store.forGui(player, "shop").isEmpty(), "the reset GUI is empty");
        assertEquals("#FF00FF00", store.forGui(player, "bank").getAsJsonObject("save").get("style.color").getAsString(),
                "the other GUI keeps its entry");
        Path file = dir.resolve(player + ".json");
        assertTrue(Files.exists(file), "the file stays while another GUI has entries");

        store.unload(player);
        assertTrue(store.forGui(player, "shop").isEmpty(), "the reset GUI stays empty after a reload from disk");
        assertEquals("#FF00FF00", store.forGui(player, "bank").getAsJsonObject("save").get("style.color").getAsString(),
                "the other GUI survives an unload and reload from disk");

        store.reset(player, "bank");

        assertTrue(store.forGui(player, "bank").isEmpty());
        assertFalse(Files.exists(file), "resetting the last GUI removes the player file");
        store.unload(player);
        assertTrue(store.forGui(player, "bank").isEmpty(), "the last GUI stays empty after a reload from disk");
    }

    @Test
    void brokenPlayerFileIsReadAsEmptyAndLeftInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        for (String content : new String[]{"{ nope", "[]", "null"}) {
            Files.writeString(file, content);
            PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
            assertTrue(store.forGui(player, "shop").isEmpty(), content);
            assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF000000"), content);
            assertThrows(IOException.class, () -> store.reset(player, null), content);
            assertEquals(content, Files.readString(file), "the admin can still repair it");
            assertTrue(store.forGui(player, "shop").isEmpty(), content);

            // Repaired while the player is away
            store.unload(player);
            Files.writeString(file, "{}");
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty(), content);
        }
    }

    @Test
    void aDirectoryAtPlayerFileIsBrokenAndStaysInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        Logger log = Logger.getLogger("test-player-data-directory");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            PlayerDataStore missing = new PlayerDataStore(dir, log);
            assertTrue(missing.forGui(player, "shop").isEmpty(), "a genuinely missing file loads empty");
            assertTrue(warnings.isEmpty(), "a genuinely missing file is not reported: " + warnings);

            Files.createDirectory(file);
            PlayerDataStore store = new PlayerDataStore(dir, log);
            assertTrue(store.forGui(player, "shop").isEmpty());
            assertTrue(warnings.stream().anyMatch(message -> message.contains(file.toString()) && message.contains("broken")),
                    warnings.toString());
            assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF000000"));
            assertThrows(IOException.class, () -> store.reset(player, null));
            assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
            assertTrue(store.forGui(player, "shop").isEmpty());

            // Repaired while the player is away
            store.unload(player);
            Files.delete(file);
            Files.writeString(file, "{}");
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty());
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void aRegularFileAsPlayersParentIsBrokenAndStaysInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path players = dir.resolve("players");
        Path file = players.resolve(player + ".json");
        Logger log = Logger.getLogger("test-player-data-parent-file");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            PlayerDataStore missing = new PlayerDataStore(players, log);
            assertTrue(missing.forGui(player, "shop").isEmpty(), "a missing players directory loads empty");
            assertTrue(warnings.isEmpty(), "a missing players directory is not reported: " + warnings);

            Files.writeString(players, "not a directory");
            PlayerDataStore store = new PlayerDataStore(players, log);
            assertTrue(store.forGui(player, "shop").isEmpty());
            assertNull(store.skin(player, "shop"));
            assertTrue(warnings.stream().anyMatch(message -> message.contains(file.toString()) && message.contains("broken")),
                    warnings.toString());
            IOException writeFailure = assertThrows(IOException.class,
                    () -> store.set(player, "shop", "buy", "style.color", "#FF000000"));
            assertTrue(writeFailure.getMessage().contains("Not overwriting the broken file"),
                    writeFailure.getMessage());
            IOException resetFailure = assertThrows(IOException.class, () -> store.reset(player, null));
            assertTrue(resetFailure.getMessage().contains("Not overwriting the broken file"),
                    resetFailure.getMessage());
            assertTrue(Files.isRegularFile(players), "the regular file stays in place for the admin");
            assertEquals("not a directory", Files.readString(players), "the regular file stays byte-identical");
            assertTrue(store.forGui(player, "shop").isEmpty());

            // Repaired while the player is away
            store.unload(player);
            Files.delete(players);
            Files.createDirectories(players);
            Files.writeString(file, "{}");
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty());
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void aBrokenPlayerFileIsLoggedOnceUntilUnloadEvenWhenRepairedOnDisk() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        Files.writeString(file, "{ nope");
        Logger log = Logger.getLogger("test-player-data-broken-once");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            PlayerDataStore store = new PlayerDataStore(dir, log);
            assertTrue(store.forGui(player, "shop").isEmpty());
            assertEquals(1, warnings.size(), warnings.toString());

            assertTrue(store.forGui(player, "shop").isEmpty());
            assertNull(store.skin(player, "shop"));
            IOException setFailure = assertThrows(IOException.class,
                    () -> store.set(player, "shop", "buy", "style.color", "#FF000000"));
            assertTrue(setFailure.getMessage().contains("Not overwriting the broken file"),
                    setFailure.getMessage());
            IOException valueFailure = assertThrows(IOException.class,
                    () -> store.setValue(player, "shop", "volume", "5"));
            assertTrue(valueFailure.getMessage().contains("Not overwriting the broken file"),
                    valueFailure.getMessage());
            IOException skinFailure = assertThrows(IOException.class,
                    () -> store.setSkin(player, "shop", "oak"));
            assertTrue(skinFailure.getMessage().contains("Not overwriting the broken file"),
                    skinFailure.getMessage());
            assertThrows(IOException.class, () -> store.reset(player, null));
            assertTrue(store.forGui(player, "shop").isEmpty(),
                    "a refused write must not leave its change in the cache");
            assertNull(store.skin(player, "shop"));
            assertEquals(1, warnings.size(), "one load warning until unload: " + warnings);
            assertEquals("{ nope", Files.readString(file), "the broken file stays byte-identical");

            // Repaired on disk while the player is loaded: still not re-read, still not overwritten.
            String repaired = "{\"shop\":{\"buy\":{\"style.color\":\"#FF000000\"}}}";
            Files.writeString(file, repaired);
            assertTrue(store.forGui(player, "shop").isEmpty(),
                    "a repaired file is not re-read until unload");
            assertNull(store.skin(player, "shop"));
            assertThrows(IOException.class,
                    () -> store.set(player, "shop", "buy", "style.color", "#FFFFFFFF"));
            assertEquals(repaired, Files.readString(file), "the repaired file stays byte-identical");
            assertEquals(1, warnings.size(), "one load warning until unload: " + warnings);

            // Unload clears the broken state, so the repaired file works after rejoin.
            store.unload(player);
            assertEquals("#FF000000",
                    store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString());
            store.set(player, "shop", "buy", "style.color", "#FFFFFFFF");
            assertEquals("#FFFFFFFF",
                    store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString());
            assertEquals(1, warnings.size(), "no new warning for the repaired file: " + warnings);
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void aWrongShapeInsideAReadableFileIsReplaced() throws Exception {
        UUID player = UUID.randomUUID();
        Files.writeString(dir.resolve(player + ".json"), "{\"shop\":5}");
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        assertTrue(store.forGui(player, "shop").isEmpty());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        assertFalse(store.forGui(player, "shop").isEmpty());
    }

    @Test
    void aKeptValueIsWrittenOnlyWhenItChanges() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.setValue(player, "shop", "volume", "5");
        Path file = dir.resolve(player + ".json");
        Files.writeString(file, "{\"changed\":{}}");
        store.setValue(player, "shop", "volume", "5");
        assertEquals("{\"changed\":{}}", Files.readString(file), "same value, no write");
        store.setValue(player, "shop", "volume", "6");
        assertEquals("6", store.forGui(player, "shop").getAsJsonObject("volume").get(PlayerDataStore.VALUE).getAsString());
    }

    @Test
    void aNonStringKeptValueDoesNotCountAsUnchanged() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        Files.writeString(file, "{\"shop\":{\"amt\":{\"value\":70},\"flag\":{\"value\":true},\"note\":{\"value\":\"hi\"}}}");
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());

        store.setValue(player, "shop", "amt", "70");
        var amt = store.forGui(player, "shop").getAsJsonObject("amt").get(PlayerDataStore.VALUE);
        assertTrue(amt.isJsonPrimitive() && amt.getAsJsonPrimitive().isString(),
                "numeric 70 is rewritten as a string: " + amt);
        assertEquals("70", amt.getAsString());
        assertTrue(Files.readString(file).contains("\"amt\":{\"value\":\"70\"}"), Files.readString(file));

        store.setValue(player, "shop", "flag", "true");
        var flag = store.forGui(player, "shop").getAsJsonObject("flag").get(PlayerDataStore.VALUE);
        assertTrue(flag.isJsonPrimitive() && flag.getAsJsonPrimitive().isString(),
                "boolean true is rewritten as a string: " + flag);
        assertEquals("true", flag.getAsString());
        assertTrue(Files.readString(file).contains("\"flag\":{\"value\":\"true\"}"), Files.readString(file));

        // A stored string with the same text still skips the write.
        Files.writeString(file, "{\"changed\":{}}");
        store.setValue(player, "shop", "note", "hi");
        assertEquals("{\"changed\":{}}", Files.readString(file), "same string value, no write");

        // An invalid $skin still counts as unset, and a valid one still loads.
        for (String rawSkin : List.of("5", "true", "[\"vanilla\"]", "{}", "\"nonsense\"")) {
            UUID skinPlayer = UUID.randomUUID();
            Files.writeString(dir.resolve(skinPlayer + ".json"), "{\"shop\":{\"$skin\":" + rawSkin + "}}");
            assertNull(store.skin(skinPlayer, "shop"), rawSkin);
        }
        UUID skinned = UUID.randomUUID();
        Files.writeString(dir.resolve(skinned + ".json"), "{\"shop\":{\"$skin\":\"oak\"}}");
        assertEquals("oak", store.skin(skinned, "shop"));
    }

    @Test
    void aFailedGroupWriteLeavesMemoryAtTheOldState() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        assertTrue(store.loadAll().isEmpty());
        store.create("economy", "Shop");

        Files.createDirectory(dir.resolve("groups.json.tmp"));
        assertThrows(IOException.class, () -> store.create("other", "Other"));
        assertFalse(store.known("other"), "a failed create must not show up in memory");
        assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"));
        assertEquals("Shop", store.title("economy"), "a failed rename keeps the old title");
        assertThrows(IOException.class, () -> store.delete("economy"));
        assertTrue(store.known("economy"), "a failed delete keeps the group");

        Files.delete(dir.resolve("groups.json.tmp"));
        store.create("other", "Other");
        GroupStore again = new GroupStore(file, Logger.getAnonymousLogger());
        assertTrue(again.loadAll().isEmpty());
        assertEquals("Shop", again.title("economy"), "the failed rename and delete never reached the file");
        assertEquals("Other", again.title("other"));
    }

    @Test
    void aFailedAccessSaveLeavesMemoryAtTheOldRule() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", GuiAccess.ADMIN);
        Path file = dir.resolve("shop.meta.json");
        String before = Files.readString(file);
        Path tmp = dir.resolve("shop.meta.json.tmp");
        Files.createDirectory(tmp);

        assertThrows(IOException.class, () -> store.save("shop", GuiAccess.ALL));
        assertEquals(GuiAccess.ADMIN, store.access("shop"), "a failed save keeps the old rule in memory");
        assertEquals(before, Files.readString(file), "a failed save leaves the file unchanged");

        Path bankTmp = dir.resolve("bank.meta.json.tmp");
        Files.createDirectory(bankTmp);
        assertThrows(IOException.class, () -> store.save("bank", GuiAccess.ALL));
        assertFalse(store.has("bank"), "a failed first save must not appear in memory");
        assertFalse(Files.exists(dir.resolve("bank.meta.json")));

        Files.delete(tmp);
        Files.delete(bankTmp);
        store.save("shop", GuiAccess.ALL);
        GuiMetaStore again = new GuiMetaStore(dir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals(GuiAccess.ALL, again.access("shop"), "after the retry, memory and disk agree");
        assertFalse(again.has("bank"));
    }

    @Test
    void aFailedLookSaveLeavesMemoryAtTheOldLook() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        Path file = lookDir.resolve("shop.json");
        Path tmp = lookDir.resolve("shop.json.tmp");
        Files.createDirectory(tmp);

        assertThrows(IOException.class, () -> store.save("shop", new LookStore.Look("store", null, null)));
        assertTrue(store.get("shop").empty(), "a failed first save must not appear in memory");
        assertNull(store.aliasOwner("store"));
        assertFalse(Files.exists(file));

        Files.delete(tmp);
        store.save("shop", new LookStore.Look("store", null, null));
        String before = Files.readString(file);
        Files.createDirectory(tmp);
        assertThrows(IOException.class, () -> store.save("shop", new LookStore.Look("bank", "economy", "flat")));
        assertEquals(new LookStore.Look("store", null, null), store.get("shop"), "a failed save keeps the old look");
        assertEquals("shop", store.aliasOwner("store"));
        assertNull(store.aliasOwner("bank"));
        assertEquals(before, Files.readString(file));

        Files.delete(tmp);
        store.save("shop", new LookStore.Look("bank", "economy", "flat"));
        LookStore again = new LookStore(lookDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals(new LookStore.Look("bank", "economy", "flat"), again.get("shop"),
                "after the retry, memory and disk agree");
    }

    @Test
    void aFailedItemBindLeavesMemoryAtTheOldBinding() throws Exception {
        Path itemDir = dir.resolve("items");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        store.loadAll();
        Path file = itemDir.resolve("stone.json");
        Path tmp = itemDir.resolve("stone.json.tmp");
        Files.createDirectory(tmp);

        assertThrows(IOException.class, () -> store.bind("stone", "shop"));
        assertNull(store.guiOf("stone"), "a failed first bind must not appear in memory");
        assertFalse(Files.exists(file));

        Files.delete(tmp);
        store.bind("stone", "shop");
        String before = Files.readString(file);
        Files.createDirectory(tmp);
        assertThrows(IOException.class, () -> store.bind("stone", "bank"));
        assertEquals("shop", store.guiOf("stone"), "a failed bind keeps the old binding");
        assertEquals(before, Files.readString(file));

        Files.delete(tmp);
        store.bind("stone", "bank");
        ItemBindingStore again = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals("bank", again.guiOf("stone"), "after the retry, memory and disk agree");
    }

    @Test
    void aFailedKeyBindLeavesMemoryAtTheOldBinding() throws Exception {
        Path keyDir = dir.resolve("keys");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        store.loadAll();
        Path guiDir = keyDir.resolve("gui");
        Path file = guiDir.resolve("shop.json");
        Path tmp = guiDir.resolve("shop.json.tmp");
        Files.createDirectory(tmp);

        assertThrows(IOException.class,
                () -> store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        assertNull(store.get(MenuKey.GUI, "shop"), "a failed first bind must not appear in memory");
        assertFalse(Files.exists(file));

        Files.delete(tmp);
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        String before = Files.readString(file);
        Files.createDirectory(tmp);
        assertThrows(IOException.class,
                () -> store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.t", List.of(), false)));
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key(),
                "a failed bind keeps the old binding");
        assertEquals(before, Files.readString(file));

        Files.delete(tmp);
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.t", List.of(), false)));
        KeyBindingStore again = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals("key.keyboard.t", again.get(MenuKey.GUI, "shop").chord().key(),
                "after the retry, memory and disk agree");
    }

    @Test
    void keyBindingsComeInRefOrderBeforeAndAfterReload() throws Exception {
        Path keyDir = dir.resolve("keys");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        store.loadAll();
        assertNull(store.bind(MenuKey.GUI, "bbb", MenuKey.chord("key.keyboard.r", List.of(), false)));
        assertNull(store.bind(MenuKey.BUILTIN, MenuKey.LOOK, MenuKey.chord("key.keyboard.t", List.of(), false)));
        assertNull(store.bind(MenuKey.GUI, "aaa", MenuKey.chord("key.keyboard.g", List.of(), false)));
        assertNull(store.bind(MenuKey.BUILTIN, MenuKey.EDITOR, MenuKey.chord("key.keyboard.h", List.of(), false)));

        List<String> expected = List.of("builtin:editor", "builtin:look", "gui:aaa", "gui:bbb");
        assertEquals(expected, store.bindings().stream().map(KeyBindingStore.Binding::ref).toList(),
                "runtime order does not depend on bind order");
        assertEquals(List.of(), store.loadAll());
        assertEquals(expected, store.bindings().stream().map(KeyBindingStore.Binding::ref).toList(),
                "a reload keeps the same order");

        KeyBindingStore again = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals(expected, again.bindings().stream().map(KeyBindingStore.Binding::ref).toList(),
                "a fresh store loads in the same order");
    }

    /** Replaces a file with a non-empty directory, so deleting it fails. */
    private static void block(Path file) throws IOException {
        Files.deleteIfExists(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("child"), "x");
    }

    private static void unblock(Path file) throws IOException {
        Files.delete(file.resolve("child"));
        Files.delete(file);
    }

    @Test
    void aFailedAccessDeleteKeepsTheStoredRule() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", GuiAccess.ADMIN);
        Path file = dir.resolve("shop.meta.json");
        block(file);

        assertThrows(IOException.class, () -> store.delete("shop"));
        assertEquals(GuiAccess.ADMIN, store.access("shop"), "a failed delete must not open the GUI");
        assertTrue(store.has("shop"));

        unblock(file);
        store.delete("shop");
        assertEquals(GuiAccess.ALL, store.access("shop"));
        assertFalse(Files.exists(file));
    }

    @Test
    void aFailedLookClearKeepsTheLookAndItsAlias() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", new LookStore.Look("store", null, null));
        Path file = lookDir.resolve("shop.json");
        block(file);

        assertThrows(IOException.class, () -> store.save("shop", LookStore.Look.EMPTY));
        assertEquals("store", store.get("shop").alias());
        assertEquals("shop", store.aliasOwner("store"));

        unblock(file);
        store.save("shop", LookStore.Look.EMPTY);
        assertTrue(store.get("shop").empty());
        assertNull(store.aliasOwner("store"));
        assertFalse(Files.exists(file));
    }

    @Test
    void aFailedLookDeleteKeepsTheLookAndItsAlias() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", new LookStore.Look("store", null, null));
        Path file = lookDir.resolve("shop.json");
        block(file);

        assertThrows(IOException.class, () -> store.delete("shop"));
        assertEquals("store", store.get("shop").alias(), "a failed delete keeps the look in memory");
        assertEquals("shop", store.aliasOwner("store"), "a failed delete keeps the alias claimed");
        assertFalse(store.isBroken("shop"), "a failed delete does not mark the look broken");
        assertTrue(Files.isDirectory(file), "the blocked directory stays in place");
        assertEquals("x", Files.readString(file.resolve("child")), "the blocked directory is untouched");

        unblock(file);
        store.delete("shop");
        assertTrue(store.get("shop").empty());
        assertNull(store.aliasOwner("store"), "after unblocking, the alias is free");
        assertFalse(store.isBroken("shop"));
        assertFalse(Files.exists(file), "after unblocking, the file is gone");
    }

    @Test
    void aBlockedMemberDoesNotStopClearGroupFromClearingTheOthers() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("aaa", new LookStore.Look(null, "grp", null));
        store.save("bbb", new LookStore.Look(null, "grp", null));
        store.save("ccc", new LookStore.Look("see", "grp", "flat"));
        Path blocked = lookDir.resolve("bbb.json");
        block(blocked);

        assertThrows(IOException.class, () -> store.clearGroup("grp"),
                "the first failure is thrown only after every member was attempted");
        assertNull(store.get("aaa").group(), "the member before the blocked one is cleared");
        assertFalse(Files.exists(lookDir.resolve("aaa.json")));
        assertEquals("grp", store.get("bbb").group(), "the blocked member keeps its group");
        assertTrue(Files.isDirectory(blocked));
        assertEquals(new LookStore.Look("see", null, "flat"), store.get("ccc"),
                "the member after the blocked one is cleared and keeps alias and skin");
        assertEquals(List.of("bbb"), store.members("grp"), "no other member is skipped and none is cleared twice");

        unblock(blocked);
    }

    @Test
    void twoBlockedMembersDoNotStopClearGroupAndTheSecondFailureIsSuppressed() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("aaa", new LookStore.Look(null, "grp", null));
        store.save("bbb", new LookStore.Look(null, "grp", null));
        store.save("ccc", new LookStore.Look(null, "grp", null));
        store.save("ddd", new LookStore.Look(null, "grp", null));
        store.save("eee", new LookStore.Look(null, "grp", null));
        Path firstBlocked = lookDir.resolve("bbb.json");
        Path secondBlocked = lookDir.resolve("ddd.json");
        block(firstBlocked);
        block(secondBlocked);

        IOException failure = assertThrows(IOException.class, () -> store.clearGroup("grp"),
                "the failures are thrown only after every member was attempted");
        assertEquals(DirectoryNotEmptyException.class, failure.getClass(),
                "the first blocked member in id order is the thrown failure");
        assertTrue(String.valueOf(failure.getMessage()).contains(firstBlocked.toString()),
                "the thrown failure names the first blocked member: " + failure.getMessage());
        assertFalse(String.valueOf(failure.getMessage()).contains(secondBlocked.toString()),
                "the thrown failure does not name the second blocked member: " + failure.getMessage());
        assertEquals(1, failure.getSuppressed().length,
                "the second blocked member's failure is the only suppressed exception");
        Throwable suppressed = failure.getSuppressed()[0];
        assertEquals(DirectoryNotEmptyException.class, suppressed.getClass(),
                "the suppressed exception is the second blocked member's failure");
        assertTrue(String.valueOf(suppressed.getMessage()).contains(secondBlocked.toString()),
                "the suppressed exception names the second blocked member: " + suppressed.getMessage());

        assertNull(store.get("aaa").group(), "the member before both blocked ones is cleared");
        assertFalse(Files.exists(lookDir.resolve("aaa.json")));
        assertNull(store.get("ccc").group(), "the member between the blocked ones is cleared");
        assertFalse(Files.exists(lookDir.resolve("ccc.json")));
        assertNull(store.get("eee").group(), "the member after both blocked ones is cleared");
        assertFalse(Files.exists(lookDir.resolve("eee.json")));
        assertEquals("grp", store.get("bbb").group(), "the first blocked member keeps its group");
        assertEquals("grp", store.get("ddd").group(), "the second blocked member keeps its group");
        assertTrue(Files.isDirectory(firstBlocked));
        assertTrue(Files.isDirectory(secondBlocked));
        assertEquals(List.of("bbb", "ddd"), store.members("grp"), "only the blocked members keep the group");

        unblock(firstBlocked);
        unblock(secondBlocked);
        store.clearGroup("grp");
        assertEquals(List.of(), store.members("grp"), "a retry after unblocking clears the rest");
        assertTrue(store.get("bbb").empty(), "the first blocked member is cleared on the retry");
        assertTrue(store.get("ddd").empty(), "the second blocked member is cleared on the retry");
        assertFalse(Files.exists(firstBlocked));
        assertFalse(Files.exists(secondBlocked));
    }

    @Test
    void lookSaveRejectsValuesLoadAllWouldReject() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        Path file = lookDir.resolve("shop.json");

        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look("Bad Alias!", null, null)));
        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look("", null, null)));
        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look(null, "Bad Group", null)));
        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look(null, null, "unknown")));
        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look(null, null, "")));
        assertFalse(Files.exists(file), "a rejected save writes nothing");
        assertTrue(store.get("shop").empty());

        // A rejected save must not turn a healthy file into a broken one.
        store.save("shop", new LookStore.Look("store", null, null));
        String saved = Files.readString(file);
        assertThrows(IllegalArgumentException.class, () -> store.save("shop", new LookStore.Look("Bad Alias!", null, null)));
        assertEquals(saved, Files.readString(file));
        assertEquals("store", store.get("shop").alias());
        assertFalse(store.isBroken("shop"));
        store.save("shop", new LookStore.Look("store", "economy", "vanilla"));
        assertEquals("economy", store.get("shop").group());
    }

    @Test
    void lookRoundTripsThroughLoadAll() throws Exception {
        Path lookDir = dir.resolve("look");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", new LookStore.Look("store", "economy", "vanilla"));
        store.save("bank", new LookStore.Look(null, "economy", null));
        store.save("menu", new LookStore.Look(null, null, "flat"));

        LookStore again = new LookStore(lookDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals(new LookStore.Look("store", "economy", "vanilla"), again.get("shop"));
        assertEquals(new LookStore.Look(null, "economy", null), again.get("bank"));
        assertEquals(new LookStore.Look(null, null, "flat"), again.get("menu"));
        assertEquals("shop", again.aliasOwner("store"));
        assertEquals(List.of("bank", "shop"), again.members("economy"));
    }

    @Test
    void aFailedItemClearKeepsTheBinding() throws Exception {
        Path itemDir = dir.resolve("items");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.bind("stone", "shop");
        Path file = itemDir.resolve("stone.json");
        block(file);

        assertThrows(IOException.class, () -> store.clear("stone"));
        assertEquals("shop", store.guiOf("stone"), "a failed clear keeps the binding");

        unblock(file);
        assertTrue(store.clear("stone"));
        assertNull(store.guiOf("stone"));
        assertFalse(Files.exists(file));
    }

    @Test
    void aBlockedBindingDoesNotStopRemoveGuiFromDroppingTheOthers() throws Exception {
        Path itemDir = dir.resolve("items");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.bind("apple", "shop");
        store.bind("zebra", "shop");
        Path blocked = itemDir.resolve("apple.json");
        Path other = itemDir.resolve("zebra.json");
        block(blocked); // apple sorts before zebra, so removeGui meets the failure first

        assertThrows(IOException.class, () -> store.removeGui("shop"),
                "the first failure is thrown only after every binding was attempted");
        assertEquals("shop", store.guiOf("apple"), "the blocked binding stays in memory");
        assertTrue(Files.isDirectory(blocked));
        assertNull(store.guiOf("zebra"), "the binding after the blocked one is dropped from memory");
        assertFalse(Files.exists(other), "the binding after the blocked one is dropped from disk");
        assertEquals(List.of("apple"), store.materials());

        unblock(blocked);
        store.removeGui("shop");
        assertNull(store.guiOf("apple"), "a retry after unblocking drops the blocked binding too");
        assertTrue(store.materials().isEmpty());
        assertFalse(Files.exists(blocked));
    }

    @Test
    void twoBlockedBindingsDoNotStopRemoveGuiAndTheSecondFailureIsSuppressed() throws Exception {
        Path itemDir = dir.resolve("items");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.bind("apple", "shop");
        store.bind("banana", "shop");
        store.bind("cherry", "shop");
        store.bind("date", "bank");
        Path firstBlocked = itemDir.resolve("apple.json");
        Path secondBlocked = itemDir.resolve("banana.json");
        Path cherry = itemDir.resolve("cherry.json");
        Path date = itemDir.resolve("date.json");
        block(firstBlocked); // apple sorts before banana, so removeGui meets its failure first
        block(secondBlocked);

        IOException failure = assertThrows(IOException.class, () -> store.removeGui("shop"),
                "the failures are thrown only after every binding was attempted");
        assertEquals(DirectoryNotEmptyException.class, failure.getClass(),
                "the first blocked binding in sorted order is the thrown failure");
        assertTrue(String.valueOf(failure.getMessage()).contains(firstBlocked.toString()),
                "the thrown failure names the first blocked binding: " + failure.getMessage());
        assertFalse(String.valueOf(failure.getMessage()).contains(secondBlocked.toString()),
                "the thrown failure does not name the second blocked binding: " + failure.getMessage());
        assertEquals(1, failure.getSuppressed().length,
                "the second blocked binding's failure is the only suppressed exception");
        Throwable suppressed = failure.getSuppressed()[0];
        assertEquals(DirectoryNotEmptyException.class, suppressed.getClass(),
                "the suppressed exception is the second blocked binding's failure");
        assertTrue(String.valueOf(suppressed.getMessage()).contains(secondBlocked.toString()),
                "the suppressed exception names the second blocked binding: " + suppressed.getMessage());
        assertFalse(String.valueOf(suppressed.getMessage()).contains(firstBlocked.toString()),
                "the suppressed exception does not name the first blocked binding: " + suppressed.getMessage());

        assertEquals("shop", store.guiOf("apple"), "the first blocked binding stays in memory");
        assertEquals("shop", store.guiOf("banana"), "the second blocked binding stays in memory");
        assertTrue(Files.isDirectory(firstBlocked));
        assertTrue(Files.isDirectory(secondBlocked));
        assertNull(store.guiOf("cherry"), "the unblocked binding of the deleted GUI is dropped from memory");
        assertFalse(Files.exists(cherry), "the unblocked binding of the deleted GUI is dropped from disk");
        assertEquals("bank", store.guiOf("date"), "the binding of another GUI remains in memory");
        assertTrue(Files.exists(date), "the binding of another GUI remains on disk");
        assertEquals(List.of("apple", "banana", "date"), store.materials(),
                "only the blocked bindings of the deleted GUI and the other GUI's binding remain");

        unblock(firstBlocked);
        unblock(secondBlocked);
        store.removeGui("shop");
        assertNull(store.guiOf("apple"), "a retry after unblocking drops the first blocked binding too");
        assertNull(store.guiOf("banana"), "a retry after unblocking drops the second blocked binding too");
        assertFalse(Files.exists(firstBlocked));
        assertFalse(Files.exists(secondBlocked));
        assertEquals("bank", store.guiOf("date"), "a retry keeps the binding of another GUI");
        assertTrue(Files.exists(date));
        assertEquals(List.of("date"), store.materials());
    }

    @Test
    void aFailedKeyClearKeepsTheBinding() throws Exception {
        Path keyDir = dir.resolve("keys");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        store.loadAll();
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        Path file = keyDir.resolve("gui").resolve("shop.json");
        block(file);

        assertThrows(IOException.class, () -> store.clear(MenuKey.GUI, "shop"));
        assertNotNull(store.get(MenuKey.GUI, "shop"), "a failed clear keeps the binding");
        assertThrows(IOException.class, () -> store.removeGui("shop"));
        assertNotNull(store.get(MenuKey.GUI, "shop"), "a failed removeGui keeps the binding");

        unblock(file);
        assertTrue(store.clear(MenuKey.GUI, "shop"));
        assertNull(store.get(MenuKey.GUI, "shop"));
        assertFalse(Files.exists(file));
    }

    private static String providerRaw(String id, String title) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.title = title;
        return GuiCodec.toJson(gui);
    }

    @Test
    void providerLoadProblemsFollowFilenameOrderForInvalidIdsAndBrokenPairs() throws Exception {
        Path providerDir = dir.resolve("providers");
        Files.createDirectories(providerDir);
        // Late-sorting invalid names beside an early-sorting broken pair.
        Files.writeString(providerDir.resolve("zzz!.base.json"), "{}");
        Files.writeString(providerDir.resolve("mmm!.meta.json"), "{}");
        Files.writeString(providerDir.resolve("aaa.base.json"), providerRaw("aaa", "Aaa"));
        Files.writeString(providerDir.resolve("aaa.meta.json"), "{ nope");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());

        assertEquals(List.of("providers/aaa", "providers/mmm!.meta.json", "providers/zzz!.base.json"), store.loadAll());
        assertTrue(store.isBroken("aaa"));
        assertEquals(List.of("providers/aaa", "providers/mmm!.meta.json", "providers/zzz!.base.json"), store.loadAll(),
                "a reload reports the same problems in the same order");
    }

    @Test
    void aFailedMetaWriteMarksTheProviderPairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        assertTrue(store.get("shop").isPresent());
        assertFalse(store.isBroken("shop"));

        // The new base is already on disk when the meta write fails on the blocked temp file.
        Path shopMetaTmp = providerDir.resolve("shop.meta.json.tmp");
        Files.createDirectory(shopMetaTmp);
        assertThrows(IOException.class, () -> store.save("shop", providerRaw("shop", "New shop"), "Demo", "2"));
        assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
        assertTrue(store.isBroken("shop"));
        assertTrue(store.known("shop"));
        assertEquals("Demo", store.owner("shop"), "the owner still comes from the meta file on disk");

        // A fresh load says the same about the pair on disk.
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertTrue(again.get("shop").isEmpty());
        assertEquals("Demo", again.owner("shop"));

        // A first save that fails the same way has no meta file to take the owner from.
        Path bankMetaTmp = providerDir.resolve("bank.meta.json.tmp");
        Files.createDirectory(bankMetaTmp);
        assertThrows(IOException.class, () -> store.save("bank", providerRaw("bank", "Bank"), "Demo", "1"));
        assertTrue(store.isBroken("bank"));
        assertTrue(store.get("bank").isEmpty());
        assertNull(store.owner("bank"));

        // Unblocked, a later successful save clears the broken state again.
        Files.delete(shopMetaTmp);
        Files.delete(bankMetaTmp);
        store.save("shop", providerRaw("shop", "New shop"), "Demo", "2");
        assertFalse(store.isBroken("shop"));
        ProviderStore.Entry shop = store.get("shop").orElseThrow();
        assertEquals("New shop", shop.base().title);
        assertEquals("Demo", shop.owner());
        assertEquals("2", shop.pluginVersion());
        store.save("bank", providerRaw("bank", "Bank"), "Demo", "1");
        assertFalse(store.isBroken("bank"));
        assertTrue(store.get("bank").isPresent());

        ProviderStore reloaded = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), reloaded.loadAll());
        assertEquals("New shop", reloaded.get("shop").orElseThrow().base().title);
    }

    @Test
    void aFailedMetaWriteWithTheSameBaseKeepsTheEntryThatMatchesTheDisk() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        String shop = providerRaw("shop", "Shop");
        store.save("shop", shop, "Demo", "1");
        String hash = store.get("shop").orElseThrow().sha256();

        // Rewriting the same base leaves the pair on disk matching its meta file, broken temp file or not.
        Path metaTmp = providerDir.resolve("shop.meta.json.tmp");
        Files.createDirectory(metaTmp);
        assertThrows(IOException.class, () -> store.save("shop", shop, "Demo", "2"));
        assertFalse(store.isBroken("shop"));
        ProviderStore.Entry entry = store.get("shop").orElseThrow();
        assertEquals(hash, entry.sha256());
        assertEquals("1", entry.pluginVersion(), "the meta file on disk still names the old version");

        Files.delete(metaTmp);
        store.save("shop", shop, "Demo", "2");
        assertEquals("2", store.get("shop").orElseThrow().pluginVersion());
    }

    @Test
    void aFailedProviderDeleteMarksThePairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        Path base = providerDir.resolve("shop.base.json");
        Path meta = providerDir.resolve("shop.meta.json");

        // The meta file is already gone when deleting the blocked base file fails.
        block(base);
        assertThrows(IOException.class, () -> store.delete("shop"));
        assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
        assertTrue(store.isBroken("shop"));
        assertTrue(store.known("shop"));

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertTrue(again.get("shop").isEmpty());
        assertEquals(again.owner("shop"), store.owner("shop"), "the owner matches a fresh load of the remaining file");

        unblock(base);
        store.delete("shop");
        assertFalse(store.known("shop"), "a retry after unblocking deletes both files");
        assertFalse(Files.exists(base));
        assertFalse(Files.exists(meta));

        // Separately: the blocked meta file stops the delete before the base file is touched.
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        assertTrue(store.get("shop").isPresent());
        block(meta);
        assertThrows(IOException.class, () -> store.delete("shop"));
        assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
        assertTrue(store.isBroken("shop"));
        assertTrue(store.known("shop"));

        ProviderStore againAfterMeta = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), againAfterMeta.loadAll());
        assertTrue(againAfterMeta.isBroken("shop"));
        assertTrue(againAfterMeta.get("shop").isEmpty());
        assertEquals(againAfterMeta.owner("shop"), store.owner("shop"), "the owner matches a fresh load of the remaining file");

        unblock(meta);
        store.delete("shop");
        assertFalse(store.known("shop"), "a retry after unblocking deletes both files");
        assertFalse(Files.exists(base));
        assertFalse(Files.exists(meta));
    }

    @Test
    void aFailedProviderDeleteInAReadOnlyDirectoryKeepsTheValidPairServing() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String hash = store.get("shop").orElseThrow().sha256();
        Path base = providerDir.resolve("shop.base.json");
        Path meta = providerDir.resolve("shop.meta.json");

        PosixFileAttributeView view = Files.getFileAttributeView(providerDir, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the providers directory read-only");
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
                Path probe = Files.createFile(providerDir.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            // Neither file can be removed, so the pair on disk is still the valid pair in memory.
            assertThrows(IOException.class, () -> store.delete("shop"));
            assertTrue(Files.exists(base));
            assertTrue(Files.exists(meta));
            ProviderStore.Entry entry = store.get("shop").orElseThrow();
            assertEquals("Demo", entry.owner());
            assertEquals(hash, entry.sha256());
            assertEquals("1", entry.pluginVersion());
            assertEquals("Shop", entry.base().title);
            assertFalse(store.isBroken("shop"), "a failed delete of a still-valid pair must not mark it broken");
            assertTrue(store.known("shop"));

            ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
            assertEquals(List.of(), again.loadAll());
            assertFalse(again.isBroken("shop"));
            ProviderStore.Entry reloaded = again.get("shop").orElseThrow();
            assertEquals("Demo", reloaded.owner());
            assertEquals(hash, reloaded.sha256());
            assertEquals("1", reloaded.pluginVersion());
            assertEquals("Shop", reloaded.base().title);
        } finally {
            view.setPermissions(writable);
        }

        store.delete("shop");
        assertFalse(store.known("shop"), "after restoring write permission the delete succeeds");
        assertFalse(Files.exists(base));
        assertFalse(Files.exists(meta));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFailedProviderDeleteOnBrokenSymlinksInAReadOnlyDirectoryKeepsThePairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        Path base = providerDir.resolve("shop.base.json");
        Path meta = providerDir.resolve("shop.meta.json");

        // Both files are now broken symlinks, exactly what a fresh load reports as broken.
        Files.delete(base);
        Files.delete(meta);
        Files.createSymbolicLink(base, providerDir.resolve("missing-shop-base"));
        Files.createSymbolicLink(meta, providerDir.resolve("missing-shop-meta"));
        assertTrue(Files.isSymbolicLink(base));
        assertTrue(Files.isSymbolicLink(meta));
        assertFalse(Files.exists(base), "the base link target does not exist");
        assertFalse(Files.exists(meta), "the meta link target does not exist");

        PosixFileAttributeView view = Files.getFileAttributeView(providerDir, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the providers directory read-only");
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
                Path probe = Files.createFile(providerDir.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            // Neither link can be removed, so memory must say what a fresh load says: known and broken.
            assertThrows(IOException.class, () -> store.delete("shop"));
            assertTrue(Files.isSymbolicLink(base), "the base link stays in place");
            assertTrue(Files.isSymbolicLink(meta), "the meta link stays in place");
            assertTrue(store.known("shop"), "a failed delete of broken symlinks must not forget the pair");
            assertTrue(store.isBroken("shop"), "a failed delete of broken symlinks must keep the pair broken in memory");
            assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
            assertNull(store.owner("shop"), "the owner stays as far as loadAll gets from the broken meta file");

            ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
            assertEquals(List.of("providers/shop"), again.loadAll());
            assertTrue(again.known("shop"));
            assertTrue(again.isBroken("shop"));
            assertTrue(again.get("shop").isEmpty());
            assertNull(again.owner("shop"));
            assertEquals(again.known("shop"), store.known("shop"), "memory must say what loadAll says");
            assertEquals(again.isBroken("shop"), store.isBroken("shop"), "memory must say what loadAll says");
        } finally {
            view.setPermissions(writable);
        }

        store.delete("shop");
        assertFalse(store.known("shop"), "after restoring write permission the delete removes both links");
        assertFalse(Files.exists(base, LinkOption.NOFOLLOW_LINKS));
        assertFalse(Files.exists(meta, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void aProviderSaveWithoutAnOwnerWritesNoFilesAndKeepsMemory() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String baseBefore = Files.readString(providerDir.resolve("shop.base.json"));
        String metaBefore = Files.readString(providerDir.resolve("shop.meta.json"));

        for (String owner : new String[]{null, "", "   "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> store.save("shop", providerRaw("shop", "New shop"), owner, "2"), String.valueOf(owner));
            assertThrows(IllegalArgumentException.class,
                    () -> store.save("bank", providerRaw("bank", "Bank"), owner, "1"), String.valueOf(owner));
        }
        assertEquals("Demo", store.get("shop").orElseThrow().owner(), "a rejected save keeps the old entry in memory");
        assertEquals("Shop", store.get("shop").orElseThrow().base().title);
        assertFalse(store.isBroken("shop"));
        assertFalse(store.known("bank"), "a rejected first save must not appear in memory");
        assertEquals(baseBefore, Files.readString(providerDir.resolve("shop.base.json")), "a rejected save leaves the base file unchanged");
        assertEquals(metaBefore, Files.readString(providerDir.resolve("shop.meta.json")), "a rejected save leaves the meta file unchanged");
        assertFalse(Files.exists(providerDir.resolve("bank.base.json")));
        assertFalse(Files.exists(providerDir.resolve("bank.meta.json")));

        // An accepted save still round-trips through a fresh load, also without a plugin version.
        store.save("bank", providerRaw("bank", "Bank"), "Demo", null);
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        assertEquals("Demo", again.get("shop").orElseThrow().owner());
        assertEquals("1", again.get("shop").orElseThrow().pluginVersion());
        assertEquals("Demo", again.get("bank").orElseThrow().owner());
        assertNull(again.get("bank").orElseThrow().pluginVersion());
    }

    @Test
    void aProviderSaveWithNullRawOrNotesWritesNoFilesAndKeepsMemory() throws Exception {
        Path providerDir = dir.resolve("providers");
        Files.createDirectories(providerDir);
        Files.writeString(providerDir.resolve("bad.base.json"), providerRaw("bad", "Bad"));
        Files.writeString(providerDir.resolve("bad.meta.json"), "{ nope");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/bad"), store.loadAll());
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String baseBefore = Files.readString(providerDir.resolve("shop.base.json"));
        String metaBefore = Files.readString(providerDir.resolve("shop.meta.json"));

        assertThrows(GuiCodec.CodecException.class,
                () -> store.save("shop", null, "Demo", "2"), "null raw on an existing GUI");
        assertThrows(GuiCodec.CodecException.class,
                () -> store.save("bank", null, "Demo", "1"), "null raw on a new GUI");
        assertThrows(GuiCodec.CodecException.class,
                () -> store.save("bank", null, "Demo", "1", List.of()), "null raw with notes");

        var note = ProvidedGuiMerge.Note.of("mygui.update.test", "dropped", "header");
        List<String> argsWithNull = new ArrayList<>();
        argsWithNull.add("header");
        argsWithNull.add(null);
        List<ProvidedGuiMerge.Note> notesWithNullNote = new ArrayList<>();
        notesWithNullNote.add(note);
        notesWithNullNote.add(null);
        String shopRaw = providerRaw("shop", "New shop");
        String bankRaw = providerRaw("bank", "Bank");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("shop", shopRaw, "Demo", "2", null), "null notes");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("bank", bankRaw, "Demo", "1", null), "null notes on a new GUI");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("shop", shopRaw, "Demo", "2", notesWithNullNote), "a null note in the list");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("shop", shopRaw, "Demo", "2",
                        List.of(new ProvidedGuiMerge.Note("mygui.update.test", null, "dropped"))), "null note args");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("shop", shopRaw, "Demo", "2",
                        List.of(new ProvidedGuiMerge.Note("mygui.update.test", argsWithNull, "dropped"))), "a null note arg");
        assertThrows(IllegalArgumentException.class,
                () -> store.save("shop", shopRaw, "Demo", "2",
                        List.of(new ProvidedGuiMerge.Note(null, List.of("header"), "dropped"))), "a null note key");

        assertEquals("Demo", store.get("shop").orElseThrow().owner(), "a rejected save keeps the old entry in memory");
        assertEquals("Shop", store.get("shop").orElseThrow().base().title);
        assertEquals("1", store.get("shop").orElseThrow().pluginVersion());
        assertFalse(store.isBroken("shop"));
        assertTrue(store.isBroken("bad"), "a rejected save keeps the broken state");
        assertFalse(store.known("bank"), "a rejected first save must not appear in memory");
        assertEquals(baseBefore, Files.readString(providerDir.resolve("shop.base.json")), "a rejected save leaves the base file unchanged");
        assertEquals(metaBefore, Files.readString(providerDir.resolve("shop.meta.json")), "a rejected save leaves the meta file unchanged");
        assertFalse(Files.exists(providerDir.resolve("bank.base.json")));
        assertFalse(Files.exists(providerDir.resolve("bank.meta.json")));

        // Valid saves behave as before and round-trip through a fresh load.
        store.save("shop", shopRaw, "Demo", "2", List.of(note));
        assertEquals("New shop", store.get("shop").orElseThrow().base().title);
        assertEquals(List.of(note), store.get("shop").orElseThrow().notes());
        store.save("bank", bankRaw, "Demo", null);
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/bad"), again.loadAll());
        assertEquals("New shop", again.get("shop").orElseThrow().base().title);
        assertEquals("mygui.update.test", again.get("shop").orElseThrow().notes().getFirst().key());
        assertEquals(List.of("header"), again.get("shop").orElseThrow().notes().getFirst().args());
        assertTrue(again.isBroken("bad"));
    }

    @Test
    void aProviderPairWhoseBaseIdDoesNotMatchItsFilenameIsBrokenAndSaveRefusesAMismatch() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String shopBaseBefore = Files.readString(providerDir.resolve("shop.base.json"));
        String shopMetaBefore = Files.readString(providerDir.resolve("shop.meta.json"));

        // Renaming a saved pair keeps its hash consistent; only the filename id and the content id now differ.
        store.save("other", providerRaw("other", "Other"), "Demo", "1");
        Files.move(providerDir.resolve("other.base.json"), providerDir.resolve("bank.base.json"));
        Files.move(providerDir.resolve("other.meta.json"), providerDir.resolve("bank.meta.json"));
        byte[] bankBaseBefore = Files.readAllBytes(providerDir.resolve("bank.base.json"));
        byte[] bankMetaBefore = Files.readAllBytes(providerDir.resolve("bank.meta.json"));

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/bank"), again.loadAll());
        assertTrue(again.isBroken("bank"), "a base id other than the filename id is a broken pair");
        assertTrue(again.known("bank"));
        assertTrue(again.get("bank").isEmpty());
        assertEquals("Demo", again.owner("bank"), "the owner still comes from the meta file");
        assertFalse(again.known("other"), "the pair is not filed under the id inside the base file");
        assertTrue(again.get("good").isPresent(), "a sibling entry still loads");
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertArrayEquals(bankBaseBefore, Files.readAllBytes(providerDir.resolve("bank.base.json")),
                "the mismatched base file stays unchanged");
        assertArrayEquals(bankMetaBefore, Files.readAllBytes(providerDir.resolve("bank.meta.json")),
                "the mismatched meta file stays unchanged");

        assertThrows(GuiCodec.CodecException.class,
                () -> again.save("shop", providerRaw("other", "New shop"), "Demo", "2"), "mismatched content id on an existing GUI");
        assertThrows(GuiCodec.CodecException.class,
                () -> again.save("vault", providerRaw("other", "Vault"), "Demo", "1"), "mismatched content id on a new GUI");
        assertThrows(GuiCodec.CodecException.class,
                () -> again.save("bank", providerRaw("other", "Bank"), "Demo", "1"), "mismatched content id on the broken GUI");

        assertEquals("Shop", again.get("shop").orElseThrow().base().title, "a refused save keeps the old entry in memory");
        assertEquals("1", again.get("shop").orElseThrow().pluginVersion());
        assertFalse(again.isBroken("shop"));
        assertTrue(again.isBroken("bank"), "a refused save keeps the broken state");
        assertFalse(again.known("vault"), "a refused first save must not appear in memory");
        assertEquals(shopBaseBefore, Files.readString(providerDir.resolve("shop.base.json")), "a refused save leaves the base file unchanged");
        assertEquals(shopMetaBefore, Files.readString(providerDir.resolve("shop.meta.json")), "a refused save leaves the meta file unchanged");
        assertArrayEquals(bankBaseBefore, Files.readAllBytes(providerDir.resolve("bank.base.json")),
                "a refused save leaves the broken base file unchanged");
        assertFalse(Files.exists(providerDir.resolve("vault.base.json")));
        assertFalse(Files.exists(providerDir.resolve("vault.meta.json")));

        // A matching save behaves as before and round-trips through a fresh load.
        again.save("shop", providerRaw("shop", "New shop"), "Demo", "2");
        assertEquals("New shop", again.get("shop").orElseThrow().base().title);
        again.save("bank", providerRaw("bank", "Bank"), "Demo", "1");
        assertFalse(again.isBroken("bank"), "a matching save repairs the mismatched pair");
        ProviderStore reloaded = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), reloaded.loadAll());
        assertEquals("New shop", reloaded.get("shop").orElseThrow().base().title);
        assertEquals("bank", reloaded.get("bank").orElseThrow().base().id);
    }

    @Test
    void aProviderWithABlankOrNonStringOwnerInTheMetaFileLoadsAsBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");
        store.save("empty", providerRaw("empty", "Empty"), "Demo", "1");
        store.save("spaces", providerRaw("spaces", "Spaces"), "Demo", "1");
        store.save("numeric", providerRaw("numeric", "Numeric"), "Demo", "1");

        // Hand-edit the meta files so only the owner is wrong; the hash still matches the base file.
        Path emptyMeta = providerDir.resolve("empty.meta.json");
        Path spacesMeta = providerDir.resolve("spaces.meta.json");
        Path numericMeta = providerDir.resolve("numeric.meta.json");
        Files.writeString(emptyMeta, Files.readString(emptyMeta).replace("\"owner\":\"Demo\"", "\"owner\":\"\""));
        Files.writeString(spacesMeta, Files.readString(spacesMeta).replace("\"owner\":\"Demo\"", "\"owner\":\"   \""));
        Files.writeString(numericMeta, Files.readString(numericMeta).replace("\"owner\":\"Demo\"", "\"owner\":42"));
        String emptyBefore = Files.readString(emptyMeta);
        String spacesBefore = Files.readString(spacesMeta);
        String numericBefore = Files.readString(numericMeta);
        String emptyBase = Files.readString(providerDir.resolve("empty.base.json"));

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/empty", "providers/numeric", "providers/spaces"), again.loadAll());
        for (String id : List.of("empty", "numeric", "spaces")) {
            assertTrue(again.isBroken(id), id);
            assertTrue(again.known(id), id);
            assertTrue(again.get(id).isEmpty(), id);
            assertNull(again.owner(id), id + ": the meta file is the broken part, so it names no owner");
        }
        assertTrue(again.get("good").isPresent(), "a sibling entry still loads");
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertEquals(emptyBefore, Files.readString(emptyMeta), "the broken meta file stays unchanged");
        assertEquals(spacesBefore, Files.readString(spacesMeta), "the broken meta file stays unchanged");
        assertEquals(numericBefore, Files.readString(numericMeta), "the broken meta file stays unchanged");
        assertEquals(emptyBase, Files.readString(providerDir.resolve("empty.base.json")), "the broken base file stays unchanged");
        assertEquals(List.of("providers/empty", "providers/numeric", "providers/spaces"), again.loadAll(),
                "a reload completes the same way");
    }

    @Test
    void nonStringShaOrVersionInProviderMetaLoadsBrokenWithOwnerPreserved() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();

        Map<String, String> shaVariants = Map.of(
                "shaarray", "[\"%s\"]",
                "shabool", "true",
                "shanull", "null",
                "shaobject", "{}",
                "shanumber", "5");
        Map<String, String> versionVariants = Map.of(
                "verarray", "[\"2\"]",
                "verbool", "true",
                "vernumber", "5",
                "verobject", "{}");
        List<String> broken = new ArrayList<>();
        broken.addAll(shaVariants.keySet());
        broken.addAll(versionVariants.keySet());

        for (Map.Entry<String, String> variant : shaVariants.entrySet()) {
            String id = variant.getKey();
            store.save(id, providerRaw(id, id), "Demo", "1");
            String hash = store.get(id).orElseThrow().sha256();
            Path meta = providerDir.resolve(id + ".meta.json");
            String edited = Files.readString(meta)
                    .replace("\"sha256\":\"" + hash + "\"", "\"sha256\":" + variant.getValue().formatted(hash));
            assertTrue(edited.contains("\"sha256\":" + variant.getValue().formatted(hash)), id + ": " + edited);
            Files.writeString(meta, edited);
        }
        for (Map.Entry<String, String> variant : versionVariants.entrySet()) {
            String id = variant.getKey();
            store.save(id, providerRaw(id, id), "Demo", "1");
            Path meta = providerDir.resolve(id + ".meta.json");
            String edited = Files.readString(meta)
                    .replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":" + variant.getValue());
            assertTrue(edited.contains("\"pluginVersion\":" + variant.getValue()), id + ": " + edited);
            Files.writeString(meta, edited);
        }

        store.save("verabsent", providerRaw("verabsent", "verabsent"), "Demo", "1");
        Path absentMeta = providerDir.resolve("verabsent.meta.json");
        Files.writeString(absentMeta, Files.readString(absentMeta).replace(",\"pluginVersion\":\"1\"", ""));
        store.save("vernull", providerRaw("vernull", "vernull"), "Demo", "1");
        Path nullMeta = providerDir.resolve("vernull.meta.json");
        Files.writeString(nullMeta, Files.readString(nullMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":null"));
        store.save("verstring", providerRaw("verstring", "verstring"), "Demo", "1");
        Path stringMeta = providerDir.resolve("verstring.meta.json");
        Files.writeString(stringMeta, Files.readString(stringMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":\"2\""));

        Map<String, byte[]> metaBefore = new HashMap<>();
        Map<String, byte[]> baseBefore = new HashMap<>();
        for (String id : broken) {
            metaBefore.put(id, Files.readAllBytes(providerDir.resolve(id + ".meta.json")));
            baseBefore.put(id, Files.readAllBytes(providerDir.resolve(id + ".base.json")));
        }

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        List<String> expected = broken.stream().sorted().map(id -> "providers/" + id).toList();
        assertEquals(expected, again.loadAll());
        for (String id : broken) {
            assertTrue(again.isBroken(id), id);
            assertTrue(again.known(id), id);
            assertTrue(again.get(id).isEmpty(), id);
            assertEquals("Demo", again.owner(id), id + ": the owner is preserved");
            assertArrayEquals(metaBefore.get(id), Files.readAllBytes(providerDir.resolve(id + ".meta.json")),
                    id + ": the broken meta file stays unchanged");
            assertArrayEquals(baseBefore.get(id), Files.readAllBytes(providerDir.resolve(id + ".base.json")),
                    id + ": the broken base file stays unchanged");
        }
        assertEquals(expected, again.loadAll(), "a reload completes the same way");

        for (String id : List.of("verabsent", "vernull")) {
            assertFalse(again.isBroken(id), id);
            assertEquals("Demo", again.get(id).orElseThrow().owner(), id);
            assertNull(again.get(id).orElseThrow().pluginVersion(), id + ": absent or explicit null version loads as unset");
        }
        assertFalse(again.isBroken("verstring"));
        assertEquals("2", again.get("verstring").orElseThrow().pluginVersion(), "a string version still loads");
    }

    @Test
    void aFailedMetaWriteWithNonStringShaOrVersionMarksThePairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();

        // A sha256 array holding the correct hash must not pass as matching the disk meta file.
        String shopRaw = providerRaw("shop", "Shop");
        store.save("shop", shopRaw, "Demo", "1");
        String shopHash = store.get("shop").orElseThrow().sha256();
        Path shopMeta = providerDir.resolve("shop.meta.json");
        Files.writeString(shopMeta, Files.readString(shopMeta)
                .replace("\"sha256\":\"" + shopHash + "\"", "\"sha256\":[\"" + shopHash + "\"]"));
        byte[] shopMetaBefore = Files.readAllBytes(shopMeta);
        Path shopMetaTmp = providerDir.resolve("shop.meta.json.tmp");
        Files.createDirectory(shopMetaTmp);
        assertThrows(IOException.class, () -> store.save("shop", shopRaw, "Demo", "2"));
        assertTrue(store.isBroken("shop"), "a failed save re-reads the disk meta and marks the pair broken");
        assertTrue(store.get("shop").isEmpty());
        assertEquals("Demo", store.owner("shop"), "the owner still comes from the meta file on disk");
        assertArrayEquals(shopMetaBefore, Files.readAllBytes(shopMeta), "the meta file stays unchanged");
        Files.delete(shopMetaTmp);

        // A numeric pluginVersion on disk must not load as the coerced string "5".
        String bankRaw = providerRaw("bank", "Bank");
        store.save("bank", bankRaw, "Demo", "1");
        Path bankMeta = providerDir.resolve("bank.meta.json");
        Files.writeString(bankMeta, Files.readString(bankMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":5"));
        byte[] bankMetaBefore = Files.readAllBytes(bankMeta);
        Path bankMetaTmp = providerDir.resolve("bank.meta.json.tmp");
        Files.createDirectory(bankMetaTmp);
        assertThrows(IOException.class, () -> store.save("bank", bankRaw, "Demo", "2"));
        assertTrue(store.isBroken("bank"));
        assertTrue(store.get("bank").isEmpty(), "memory must not keep serving an entry the disk meta would not load");
        assertEquals("Demo", store.owner("bank"));
        assertArrayEquals(bankMetaBefore, Files.readAllBytes(bankMeta), "the meta file stays unchanged");
        Files.delete(bankMetaTmp);

        // An explicit null version is unset, so the same-base pair on disk still matches.
        String menuRaw = providerRaw("menu", "Menu");
        store.save("menu", menuRaw, "Demo", "1");
        String menuHash = store.get("menu").orElseThrow().sha256();
        Path menuMeta = providerDir.resolve("menu.meta.json");
        Files.writeString(menuMeta, Files.readString(menuMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":null"));
        Path menuMetaTmp = providerDir.resolve("menu.meta.json.tmp");
        Files.createDirectory(menuMetaTmp);
        assertThrows(IOException.class, () -> store.save("menu", menuRaw, "Demo", "2"));
        assertFalse(store.isBroken("menu"), "an explicit null version loads as absent after a failed save");
        ProviderStore.Entry menu = store.get("menu").orElseThrow();
        assertEquals("Demo", menu.owner());
        assertEquals(menuHash, menu.sha256());
        assertNull(menu.pluginVersion());
        Files.delete(menuMetaTmp);

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/bank", "providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertEquals("Demo", again.owner("shop"));
        assertTrue(again.isBroken("bank"));
        assertEquals("Demo", again.owner("bank"));
        assertFalse(again.isBroken("menu"));
        assertNull(again.get("menu").orElseThrow().pluginVersion());
    }

    @Test
    void aFailedProviderDeleteWithNonStringShaOrVersionMarksThePairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String shopHash = store.get("shop").orElseThrow().sha256();
        Path shopMeta = providerDir.resolve("shop.meta.json");
        Files.writeString(shopMeta, Files.readString(shopMeta)
                .replace("\"sha256\":\"" + shopHash + "\"", "\"sha256\":[\"" + shopHash + "\"]"));
        store.save("bank", providerRaw("bank", "Bank"), "Demo", "1");
        Path bankMeta = providerDir.resolve("bank.meta.json");
        Files.writeString(bankMeta, Files.readString(bankMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":5"));
        store.save("menu", providerRaw("menu", "Menu"), "Demo", "1");
        Path menuMeta = providerDir.resolve("menu.meta.json");
        Files.writeString(menuMeta, Files.readString(menuMeta).replace("\"pluginVersion\":\"1\"", "\"pluginVersion\":null"));

        Map<String, byte[]> metaBefore = Map.of(
                "shop", Files.readAllBytes(shopMeta),
                "bank", Files.readAllBytes(bankMeta),
                "menu", Files.readAllBytes(menuMeta));
        Map<String, byte[]> baseBefore = Map.of(
                "shop", Files.readAllBytes(providerDir.resolve("shop.base.json")),
                "bank", Files.readAllBytes(providerDir.resolve("bank.base.json")),
                "menu", Files.readAllBytes(providerDir.resolve("menu.base.json")));

        PosixFileAttributeView view = Files.getFileAttributeView(providerDir, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the providers directory read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            boolean blocked;
            try {
                Path probe = Files.createFile(providerDir.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            // Neither file can be removed, so a failed delete re-reads the pair that remains on disk.
            for (String id : List.of("shop", "bank")) {
                assertThrows(IOException.class, () -> store.delete(id), id);
                assertTrue(store.isBroken(id), id);
                assertTrue(store.get(id).isEmpty(), id + ": memory must not keep serving the old entry");
                assertEquals("Demo", store.owner(id), id + ": the owner is preserved");
                assertArrayEquals(metaBefore.get(id), Files.readAllBytes(providerDir.resolve(id + ".meta.json")),
                        id + ": the meta file stays unchanged");
                assertArrayEquals(baseBefore.get(id), Files.readAllBytes(providerDir.resolve(id + ".base.json")),
                        id + ": the base file stays unchanged");
            }

            assertThrows(IOException.class, () -> store.delete("menu"));
            assertFalse(store.isBroken("menu"), "an explicit null version loads as absent after a failed delete");
            ProviderStore.Entry menu = store.get("menu").orElseThrow();
            assertEquals("Demo", menu.owner());
            assertNull(menu.pluginVersion());

            ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
            assertEquals(List.of("providers/bank", "providers/shop"), again.loadAll());
            assertTrue(again.isBroken("shop"));
            assertEquals("Demo", again.owner("shop"));
            assertTrue(again.isBroken("bank"));
            assertEquals("Demo", again.owner("bank"));
            assertFalse(again.isBroken("menu"));
            assertNull(again.get("menu").orElseThrow().pluginVersion());
        } finally {
            view.setPermissions(writable);
        }
    }

    @Test
    void notesFromGetAfterLoadAllCannotBeMutated() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        var mutableArgs = new ArrayList<>(List.of("header"));
        var note = new ProvidedGuiMerge.Note("mygui.update.test", mutableArgs, "dropped");
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1", List.of(note));
        mutableArgs.add("INJECTED");
        assertEquals(List.of("header"), store.get("shop").orElseThrow().notes().getFirst().args(),
                "mutating the caller's args after save() leaves the stored entry unchanged");
        assertThrows(UnsupportedOperationException.class,
                () -> store.get("shop").orElseThrow().notes().add(note), "the save path already hands out an immutable list");
        assertThrows(UnsupportedOperationException.class,
                () -> store.get("shop").orElseThrow().notes().getFirst().args().add("INJECTED"),
                "args handed out after save() must not be mutable through get()");
        assertEquals(List.of("header"), store.get("shop").orElseThrow().notes().getFirst().args(),
                "a rejected args add leaves the stored args unchanged");

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll());
        var entry = again.get("shop").orElseThrow();
        assertEquals(1, entry.notes().size());
        assertEquals("mygui.update.test", entry.notes().getFirst().key());
        assertEquals(List.of("header"), entry.notes().getFirst().args());
        assertThrows(UnsupportedOperationException.class, () -> entry.notes().add(note),
                "a list loaded from disk must not be mutable through get()");
        assertEquals(1, again.get("shop").orElseThrow().notes().size(), "a rejected add leaves the stored notes unchanged");
        assertThrows(UnsupportedOperationException.class, () -> entry.notes().getFirst().args().add("INJECTED"),
                "args loaded from disk must not be mutable through get()");
        assertEquals(List.of("header"), again.get("shop").orElseThrow().notes().getFirst().args(),
                "a rejected args add leaves the stored args unchanged");
    }

    @Test
    void nonStringProviderNoteArgsAreSkippedOnLoad() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        var note = new ProvidedGuiMerge.Note("mygui.update.test", List.of("ok"), "dropped");
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1", List.of(note));

        // Hand-edit the meta file so the note args mix numbers, booleans, objects,
        // arrays and null with one string; the hash still matches the base file.
        Path meta = providerDir.resolve("shop.meta.json");
        String edited = Files.readString(meta)
                .replace("\"args\":[\"ok\"]", "\"args\":[42,true,{\"x\":1},[1],\"ok\",null]");
        assertTrue(edited.contains("\"args\":[42,true,{\"x\":1},[1],\"ok\",null]"), edited);
        Files.writeString(meta, edited);
        String metaBefore = Files.readString(meta);

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll(), "notes stay lenient and never mark the pair broken");
        assertFalse(again.isBroken("shop"));
        var entry = again.get("shop").orElseThrow();
        assertEquals(1, entry.notes().size());
        assertEquals("mygui.update.test", entry.notes().getFirst().key());
        assertEquals(List.of("ok"), entry.notes().getFirst().args(),
                "only string args load, numbers and booleans are not coerced");
        assertEquals(metaBefore, Files.readString(meta), "the hand-edited meta file stays unchanged");
    }

    @Test
    void anOversizedProviderBaseFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        String hash = store.get("shop").orElseThrow().sha256();
        Path baseFile = providerDir.resolve("shop.base.json");
        Path metaFile = providerDir.resolve("shop.meta.json");
        String validBase = Files.readString(baseFile);
        String validMeta = Files.readString(metaFile);

        // A valid base padded past the bound, with a meta hash matching the padded bytes:
        // only the size check can refuse it before it is hashed or decoded.
        String paddedBase = validBase + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - validBase.length());
        String paddedMeta = validMeta.replace(hash, Chunks.sha256(paddedBase));
        Files.writeString(baseFile, paddedBase);
        Files.writeString(metaFile, paddedMeta);

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertTrue(again.known("shop"));
        assertTrue(again.get("shop").isEmpty());
        assertEquals("Demo", again.owner("shop"), "the owner still comes from the meta file");
        assertTrue(again.get("good").isPresent(), "a sibling entry still loads");
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(baseFile), "the oversized base file stays for the admin");
        assertEquals(paddedMeta, Files.readString(metaFile), "the meta file stays unchanged");
        assertEquals(List.of("providers/shop"), again.loadAll(), "a reload completes the same way");

        // Removing the padding (and restoring the hash that matches it) loads clean again.
        Files.writeString(baseFile, validBase);
        Files.writeString(metaFile, validMeta);
        assertEquals(List.of(), again.loadAll());
        assertFalse(again.isBroken("shop"));
        assertEquals("Shop", again.get("shop").orElseThrow().base().title);
        assertEquals("Demo", again.get("shop").orElseThrow().owner());
    }

    @Test
    void anOversizedProviderMetaFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        Path baseFile = providerDir.resolve("shop.base.json");
        Path metaFile = providerDir.resolve("shop.meta.json");
        String validBase = Files.readString(baseFile);
        String validMeta = Files.readString(metaFile);

        // A valid meta file padded past the bound with trailing spaces: only the size
        // check can refuse it before parsing, so it names no owner.
        String paddedMeta = validMeta + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - validMeta.length());
        Files.writeString(metaFile, paddedMeta);

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertTrue(again.known("shop"));
        assertTrue(again.get("shop").isEmpty());
        assertNull(again.owner("shop"), "the oversized meta file is refused before parsing, so it names no owner");
        assertTrue(again.get("good").isPresent(), "a sibling entry still loads");
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(metaFile), "the oversized meta file stays for the admin");
        assertEquals(validBase, Files.readString(baseFile), "the base file stays unchanged");
        assertEquals(List.of("providers/shop"), again.loadAll(), "a reload completes the same way");

        // Removing the padding loads clean again.
        Files.writeString(metaFile, validMeta);
        assertEquals(List.of(), again.loadAll());
        assertFalse(again.isBroken("shop"));
        assertEquals("Shop", again.get("shop").orElseThrow().base().title);
        assertEquals("Demo", again.get("shop").orElseThrow().owner());
    }

    @Test
    void aFailedMetaWriteWithAnOversizedMetaFileOnDiskMarksThePairBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        Path metaFile = providerDir.resolve("shop.meta.json");
        String validMeta = Files.readString(metaFile);

        // A valid meta file padded past the bound: the same-base pair on disk would still
        // match if the resync read it whole, so only the size check can refuse it.
        Files.writeString(metaFile, validMeta + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - validMeta.length()));
        Path metaTmp = providerDir.resolve("shop.meta.json.tmp");
        Files.createDirectory(metaTmp);
        assertThrows(IOException.class, () -> store.save("shop", providerRaw("shop", "Shop"), "Demo", "2"));
        assertTrue(store.isBroken("shop"), "the resync after a failed meta write refuses the oversized meta file by size");
        assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
        assertNull(store.owner("shop"), "the oversized meta file is refused before parsing, so it names no owner");
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(metaFile), "the oversized meta file stays for the admin");

        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        assertEquals(List.of("providers/shop"), again.loadAll());
        assertTrue(again.isBroken("shop"));
        assertNull(again.owner("shop"));

        Files.delete(metaTmp);
        Files.writeString(metaFile, validMeta);
        assertEquals(List.of(), again.loadAll(), "removing the padding loads clean again");
        assertFalse(again.isBroken("shop"));
        assertEquals("1", again.get("shop").orElseThrow().pluginVersion());
    }

    @Test
    void aFailedProviderDeleteWithOversizedFilesOnDiskMarksThePairsBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        store.save("bank", providerRaw("bank", "Bank"), "Demo", "1");
        String shopHash = store.get("shop").orElseThrow().sha256();
        Path shopBase = providerDir.resolve("shop.base.json");
        Path shopMeta = providerDir.resolve("shop.meta.json");
        String validShopBase = Files.readString(shopBase);
        String validShopMeta = Files.readString(shopMeta);
        // Shop's base is padded past the bound with a matching hash; bank's meta is padded.
        // Both pairs would still load if a resync read them whole, so only size can refuse both.
        String paddedShopBase = validShopBase + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - validShopBase.length());
        Files.writeString(shopBase, paddedShopBase);
        Files.writeString(shopMeta, validShopMeta.replace(shopHash, Chunks.sha256(paddedShopBase)));
        Path bankMeta = providerDir.resolve("bank.meta.json");
        String validBankMeta = Files.readString(bankMeta);
        Files.writeString(bankMeta, validBankMeta + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - validBankMeta.length()));

        PosixFileAttributeView view = Files.getFileAttributeView(providerDir, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make the providers directory read-only");
        Set<PosixFilePermission> writable = view.readAttributes().permissions();
        Set<PosixFilePermission> readOnly = EnumSet.copyOf(writable);
        readOnly.remove(PosixFilePermission.OWNER_WRITE);
        readOnly.remove(PosixFilePermission.GROUP_WRITE);
        readOnly.remove(PosixFilePermission.OTHERS_WRITE);
        view.setPermissions(readOnly);
        try {
            boolean blocked;
            try {
                Path probe = Files.createFile(providerDir.resolve("probe"));
                Files.delete(probe);
                blocked = false;
            } catch (IOException e) {
                blocked = true;
            }
            Assumptions.assumeTrue(blocked, "a read-only folder does not block deletes here");

            // Neither file can be removed, so a failed delete re-reads the pair that remains on disk.
            assertThrows(IOException.class, () -> store.delete("shop"));
            assertTrue(store.isBroken("shop"), "the resync after a failed delete refuses the oversized base file by size");
            assertTrue(store.get("shop").isEmpty(), "memory must not keep serving the old entry");
            assertEquals("Demo", store.owner("shop"), "the owner still comes from the meta file");
            assertThrows(IOException.class, () -> store.delete("bank"));
            assertTrue(store.isBroken("bank"), "the resync after a failed delete refuses the oversized meta file by size");
            assertTrue(store.get("bank").isEmpty());
            assertNull(store.owner("bank"), "the oversized meta file is refused before parsing, so it names no owner");
            assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(shopBase), "the oversized base file stays for the admin");
            assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(bankMeta), "the oversized meta file stays for the admin");

            ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());
            assertEquals(List.of("providers/bank", "providers/shop"), again.loadAll());
            assertTrue(again.isBroken("shop"));
            assertEquals("Demo", again.owner("shop"));
            assertTrue(again.isBroken("bank"));
            assertNull(again.owner("bank"));
        } finally {
            view.setPermissions(writable);
        }

        Files.writeString(shopBase, validShopBase);
        Files.writeString(shopMeta, validShopMeta);
        Files.writeString(bankMeta, validBankMeta);
        assertEquals(List.of(), store.loadAll(), "removing the padding loads clean again");
        assertFalse(store.isBroken("shop"));
        assertFalse(store.isBroken("bank"));
        assertEquals("Shop", store.get("shop").orElseThrow().base().title);
        assertEquals("Bank", store.get("bank").orElseThrow().base().title);
    }

    @Test
    void aFailedLoadAllKeepsTheLastKnownStateOfEverySmallStore() throws Exception {
        Path guiDir = dir.resolve("guis");
        GuiStore guis = new GuiStore(guiDir, Logger.getAnonymousLogger());
        guis.loadAll();
        GuiDefinition shop = new GuiDefinition();
        shop.id = "shop";
        shop.title = "Shop";
        guis.save(shop);
        Path movedGuis = replaceDirWithFile(guiDir);
        assertThrows(IOException.class, guis::loadAll);
        assertTrue(guis.has("shop"), "a failed reload keeps the GUIs in memory");
        assertEquals("Shop", guis.get("shop").orElseThrow().title);
        restoreDir(guiDir, movedGuis);
        assertEquals(List.of(), guis.loadAll());
        assertTrue(guis.has("shop"));

        Path lookDir = dir.resolve("look");
        LookStore looks = new LookStore(lookDir, Logger.getAnonymousLogger());
        looks.loadAll();
        looks.save("shop", new LookStore.Look("store", null, null));
        Path movedLook = replaceDirWithFile(lookDir);
        assertThrows(IOException.class, looks::loadAll);
        assertEquals("store", looks.get("shop").alias());
        assertEquals("shop", looks.aliasOwner("store"));
        restoreDir(lookDir, movedLook);
        assertEquals(List.of(), looks.loadAll());
        assertEquals("store", looks.get("shop").alias());

        Path itemDir = dir.resolve("items");
        ItemBindingStore items = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());
        items.loadAll();
        items.bind("stone", "shop");
        Path movedItems = replaceDirWithFile(itemDir);
        assertThrows(IOException.class, items::loadAll);
        assertEquals("shop", items.guiOf("stone"), "a failed reload keeps the bindings");
        restoreDir(itemDir, movedItems);
        assertEquals(List.of(), items.loadAll());
        assertEquals("shop", items.guiOf("stone"));

        Path providerDir = dir.resolve("providers");
        ProviderStore providers = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        providers.loadAll();
        providers.save("shop", providerRaw("shop", "Shop"), "Demo", "1");
        Path movedProviders = replaceDirWithFile(providerDir);
        assertThrows(IOException.class, providers::loadAll);
        assertTrue(providers.get("shop").isPresent(), "a failed reload keeps the provider entries");
        assertEquals("Demo", providers.owner("shop"));
        assertFalse(providers.isBroken("shop"));
        restoreDir(providerDir, movedProviders);
        assertEquals(List.of(), providers.loadAll());
        assertEquals("Shop", providers.get("shop").orElseThrow().base().title);

        Path keyDir = dir.resolve("keys");
        KeyBindingStore keys = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        keys.loadAll();
        assertNull(keys.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        Path movedKeys = replaceDirWithFile(keyDir);
        assertThrows(IOException.class, keys::loadAll);
        assertNotNull(keys.get(MenuKey.GUI, "shop"), "a failed reload keeps the menu keys");
        restoreDir(keyDir, movedKeys);
        assertEquals(List.of(), keys.loadAll());
        assertNotNull(keys.get(MenuKey.GUI, "shop"));
    }

    /** Deeply nested JSON from a hand-edited file. Parsing it overflows the stack. */
    private static String deepJson() {
        return "[".repeat(200_000) + "]".repeat(200_000);
    }

    @Test
    void aDeeplyNestedLookFileIsBrokenAndDoesNotStopTheOthers() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        String deep = deepJson();
        Files.writeString(lookDir.resolve("deep.json"), deep);
        Files.writeString(lookDir.resolve("good.json"), "{\"schema\":1,\"alias\":\"store\"}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        assertEquals(List.of("deep.json"), store.loadAll());
        assertTrue(store.isBroken("deep"));
        assertTrue(store.get("deep").empty());
        assertEquals("store", store.get("good").alias());
        assertEquals("good", store.aliasOwner("store"));
        assertEquals(deep, Files.readString(lookDir.resolve("deep.json")), "the broken file stays for the admin");

        assertEquals(List.of("deep.json"), store.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDeeplyNestedAccessFileClosesItsGuiAndDoesNotStopTheOthers() throws Exception {
        String deep = deepJson();
        Files.writeString(dir.resolve("deep.meta.json"), deep);
        Files.writeString(dir.resolve("good.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        assertEquals(List.of("deep.meta.json"), store.loadAll());
        assertTrue(store.isBroken("deep"));
        assertEquals(GuiAccess.ADMIN, store.access("deep"));
        assertEquals(GuiAccess.ALL, store.access("good"));
        assertThrows(IOException.class, () -> store.save("deep", GuiAccess.ALL));
        assertEquals(deep, Files.readString(dir.resolve("deep.meta.json")));
        assertEquals(List.of("deep.meta.json"), store.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDeeplyNestedGroupFileIsBrokenAndStaysInPlace() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        assertTrue(store.loadAll().isEmpty(), "a missing file is not broken");
        assertFalse(store.isBroken());

        String deep = deepJson();
        Files.writeString(file, deep);
        assertEquals(List.of("groups.json"), store.loadAll());
        assertTrue(store.isBroken());
        assertEquals("economy", store.title("economy"), "headings fall back to the id");
        assertThrows(IOException.class, () -> store.create("economy", "Shop"));
        assertEquals(deep, Files.readString(file));
        assertEquals(List.of("groups.json"), store.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDirectoryAtGroupsJsonIsBrokenAndStaysInPlace() throws Exception {
        Path file = dir.resolve("groups.json");
        Logger log = Logger.getLogger("test-groups-directory");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            GroupStore store = new GroupStore(file, log);
            assertEquals(List.of(), store.loadAll(), "a genuinely missing file loads empty with no problem");
            assertFalse(store.isBroken());
            store.create("economy", "Shop");
            String saved = Files.readString(file);
            assertEquals("Shop", store.title("economy"));

            block(file);
            assertEquals(List.of("groups.json"), store.loadAll(), "a directory at groups.json is reported by name");
            assertTrue(store.isBroken());
            assertFalse(store.known("economy"), "titles are cleared while the file is broken");
            assertEquals("economy", store.title("economy"), "headings fall back to the id");
            assertTrue(warnings.stream().anyMatch(message -> message.contains("broken")), warnings.toString());
            assertThrows(IOException.class, () -> store.create("other", "Other"), "create is refused as a broken write");
            assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"), "rename is refused as a broken write");
            assertThrows(IOException.class, () -> store.delete("economy"), "delete is refused as a broken write");
            assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");

            unblock(file);
            Files.writeString(file, saved);
            assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
            assertFalse(store.isBroken());
            assertTrue(store.known("economy"));
            assertEquals("Shop", store.title("economy"));
            store.rename("economy", "Shoppe");
            assertEquals("Shoppe", store.title("economy"), "writes work again after the restore");
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBrokenSymlinkAtGroupsJsonIsBrokenAndStaysInPlace() throws Exception {
        Path file = dir.resolve("groups.json");
        Logger log = Logger.getLogger("test-groups-broken-symlink");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            GroupStore missing = new GroupStore(file, log);
            assertEquals(List.of(), missing.loadAll(), "a genuinely missing file loads empty with no problem");
            assertFalse(missing.isBroken());
            assertTrue(warnings.isEmpty(), "a genuinely missing file is not reported: " + warnings);
            missing.create("economy", "Shop");
            String saved = Files.readString(file);
            assertEquals("Shop", missing.title("economy"));

            Files.delete(file);
            Path target = dir.resolve("no-such-groups-target.json");
            Files.createSymbolicLink(file, target);
            assertFalse(Files.exists(file), "the link dangles");
            assertTrue(Files.exists(file, LinkOption.NOFOLLOW_LINKS));

            GroupStore store = new GroupStore(file, log);
            assertEquals(List.of("groups.json"), store.loadAll(),
                    "a broken symlink at groups.json is reported by name");
            assertTrue(store.isBroken());
            assertFalse(store.known("economy"), "titles are cleared while the file is broken");
            assertEquals("economy", store.title("economy"), "headings fall back to the id");
            assertTrue(warnings.stream().anyMatch(message -> message.contains("broken")), warnings.toString());
            assertThrows(IOException.class, () -> store.create("other", "Other"), "create is refused as a broken write");
            assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"), "rename is refused as a broken write");
            assertThrows(IOException.class, () -> store.delete("economy"), "delete is refused as a broken write");
            assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place for the admin");
            assertEquals(target, Files.readSymbolicLink(file));
            assertFalse(Files.exists(file), "the link was not replaced by a regular file");
            assertFalse(Files.exists(target), "the link target was not created");
            assertEquals(List.of("groups.json"), store.loadAll(), "a reload completes the same way");
            assertTrue(store.isBroken());

            Files.delete(file);
            Files.writeString(file, saved);
            assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
            assertFalse(store.isBroken());
            assertTrue(store.known("economy"));
            assertEquals("Shop", store.title("economy"));
            store.rename("economy", "Shoppe");
            assertEquals("Shoppe", store.title("economy"), "writes work again after the restore");
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBrokenSymlinkAppearingAfterLoadAtGroupsJsonIsNotOverwritten() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        assertEquals(List.of(), store.loadAll(), "a genuinely missing file loads empty with no problem");
        assertFalse(store.isBroken());

        Path target = dir.resolve("no-such-groups-target.json");
        Files.createSymbolicLink(file, target);

        assertThrows(IOException.class, () -> store.create("economy", "Shop"),
                "create is refused when the broken symlink appeared after the load");
        assertTrue(store.isBroken());
        assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place for the admin");
        assertEquals(target, Files.readSymbolicLink(file));
        assertFalse(Files.exists(file), "the link was not replaced by a regular file");
        assertFalse(Files.exists(target), "the link target was not created");

        Files.delete(file);
        assertEquals(List.of(), store.loadAll(), "once the link is gone, a missing file loads empty again");
        assertFalse(store.isBroken());
        store.create("economy", "Shop");
        assertEquals("Shop", store.title("economy"), "writes work again after the link is gone");
    }

    @Test
    void aRegularFileAsGroupsParentIsBrokenAndStaysInPlace() throws Exception {
        Path parent = dir.resolve("parent");
        Path file = parent.resolve("groups.json");
        Logger log = Logger.getLogger("test-groups-parent-file");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            GroupStore missingParent = new GroupStore(file, log);
            assertEquals(List.of(), missingParent.loadAll(), "a missing parent loads empty with no problem");
            assertFalse(missingParent.isBroken());
            assertTrue(warnings.isEmpty(), "a missing parent is not reported: " + warnings);

            Files.createDirectories(parent);
            GroupStore store = new GroupStore(file, log);
            assertEquals(List.of(), store.loadAll(), "a genuinely missing file in a directory loads empty");
            assertFalse(store.isBroken());
            assertTrue(warnings.isEmpty(), "a genuinely missing file is not reported: " + warnings);
            store.create("economy", "Shop");
            assertEquals("Shop", store.title("economy"));

            Path moved = replaceDirWithFile(parent);
            assertEquals(List.of("groups.json"), store.loadAll(),
                    "a regular file as the parent of groups.json is reported by name");
            assertTrue(store.isBroken());
            assertFalse(store.known("economy"), "titles are cleared while the file is broken");
            assertEquals("economy", store.title("economy"), "headings fall back to the id");
            assertTrue(warnings.stream().anyMatch(message -> message.contains("broken")), warnings.toString());
            assertThrows(IOException.class, () -> store.create("other", "Other"), "create is refused as a broken write");
            assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"), "rename is refused as a broken write");
            assertThrows(IOException.class, () -> store.delete("economy"), "delete is refused as a broken write");
            assertTrue(Files.isRegularFile(parent), "the regular file stays in place for the admin");

            restoreDir(parent, moved);
            assertEquals(List.of(), store.loadAll(), "restoring the parent clears the problem on reload");
            assertFalse(store.isBroken());
            assertTrue(store.known("economy"));
            assertEquals("Shop", store.title("economy"));
            store.rename("economy", "Shoppe");
            assertEquals("Shoppe", store.title("economy"), "writes work again after the restore");
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    void aDirectoryAtAMetaFileIsBrokenClosedAndStaysInPlace() throws Exception {
        Path file = dir.resolve("bad.meta.json");
        Files.createDirectory(file);
        Files.writeString(dir.resolve("good.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        assertEquals(List.of("bad.meta.json"), store.loadAll());
        assertTrue(store.isBroken("bad"));
        assertTrue(store.has("bad"));
        assertEquals(GuiAccess.ADMIN, store.access("bad"), "a directory at the access file stays closed");
        assertEquals(GuiAccess.ALL, store.access("good"), "the valid sibling still loads");
        assertFalse(store.isBroken("good"));
        assertThrows(IOException.class, () -> store.save("bad", GuiAccess.ALL),
                "a broken access file is not overwritten");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
        assertEquals(List.of("bad.meta.json"), store.loadAll(), "a reload completes the same way");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");

        Files.delete(file);
        Files.writeString(file, "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
        assertFalse(store.isBroken("bad"));
        assertEquals(GuiAccess.ALL, store.access("bad"));
        store.save("bad", GuiAccess.ADMIN);
        assertEquals(GuiAccess.ADMIN, store.access("bad"), "writes work again after the restore");
    }

    @Test
    void aDirectoryAtALookFileIsBrokenAndStaysInPlace() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        Path file = lookDir.resolve("bad.json");
        Files.createDirectory(file);
        Files.writeString(lookDir.resolve("good.json"), "{\"schema\":1,\"alias\":\"store\"}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        assertEquals(List.of("bad.json"), store.loadAll());
        assertTrue(store.isBroken("bad"));
        assertTrue(store.get("bad").empty(), "a broken look reads as empty");
        assertEquals("store", store.get("good").alias(), "the valid sibling still loads");
        assertEquals("good", store.aliasOwner("store"));
        assertFalse(store.isBroken("good"));
        assertThrows(IOException.class, () -> store.save("bad", new LookStore.Look("bank", null, null)),
                "a broken look file is not overwritten");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
        assertEquals(List.of("bad.json"), store.loadAll(), "a reload completes the same way");

        Files.delete(file);
        Files.writeString(file, "{\"schema\":1,\"alias\":\"bankalias\"}");
        assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
        assertFalse(store.isBroken("bad"));
        assertEquals("bankalias", store.get("bad").alias());
        assertEquals("bad", store.aliasOwner("bankalias"));
        store.save("bad", new LookStore.Look("bankalias", "economy", null));
        assertEquals("economy", store.get("bad").group(), "writes work again after the restore");
    }

    @Test
    void aDirectoryAtAnItemBindingFileIsBrokenAndStaysInPlace() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Path file = itemDir.resolve("stone.json");
        Files.createDirectory(file);
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        assertEquals(List.of("stone.json"), store.loadAll());
        assertTrue(store.isBroken("stone"));
        assertNull(store.guiOf("stone"), "a broken binding opens nothing");
        assertEquals("shop", store.guiOf("dirt"), "the valid sibling still loads");
        assertFalse(store.isBroken("dirt"));
        assertEquals(List.of("dirt"), store.materials());
        assertThrows(IOException.class, () -> store.bind("stone", "bank"),
                "a broken binding file is not overwritten");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
        assertEquals(List.of("stone.json"), store.loadAll(), "a reload completes the same way");

        Files.delete(file);
        Files.writeString(file, "{\"schema\":1,\"gui\":\"bank\"}");
        assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
        assertFalse(store.isBroken("stone"));
        assertEquals("bank", store.guiOf("stone"));
        store.bind("stone", "shop");
        assertEquals("shop", store.guiOf("stone"), "writes work again after the restore");
    }

    @Test
    void aDirectoryAtAMenuKeyFileIsBrokenAndStaysInPlace() throws Exception {
        Path guiDir = dir.resolve("keys").resolve("gui");
        Files.createDirectories(guiDir);
        Path file = guiDir.resolve("shop.json");
        Files.createDirectory(file);
        Files.writeString(guiDir.resolve("bank.json"), "{\"schema\":1,\"key\":\"key.keyboard.t\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(dir.resolve("keys"), Logger.getAnonymousLogger());

        assertEquals(List.of("gui/shop.json"), store.loadAll());
        assertTrue(store.isBroken(MenuKey.GUI, "shop"));
        assertNull(store.get(MenuKey.GUI, "shop"), "a broken menu key opens nothing");
        assertNotNull(store.get(MenuKey.GUI, "bank"), "the valid sibling still loads");
        assertEquals("key.keyboard.t", store.get(MenuKey.GUI, "bank").chord().key());
        assertFalse(store.isBroken(MenuKey.GUI, "bank"));
        var refusal = store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false));
        assertNotNull(refusal, "a broken menu-key file is not overwritten");
        assertEquals("broken", refusal.problem());
        assertFalse(store.clear(MenuKey.GUI, "shop"), "a broken menu-key file is left in place");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
        assertEquals(List.of("gui/shop.json"), store.loadAll(), "a reload completes the same way");

        Files.delete(file);
        Files.writeString(file, "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
        assertFalse(store.isBroken(MenuKey.GUI, "shop"));
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.f6", List.of(), false)));
        assertEquals("key.keyboard.f6", store.get(MenuKey.GUI, "shop").chord().key(),
                "writes work again after the restore");
    }

    @Test
    void aRegularFileAtTheGuiMenuKeyDirectoryDoesNotHideTheBuiltinBindings() throws Exception {
        Path keyDir = dir.resolve("keys");
        Files.createDirectories(keyDir);
        Files.writeString(keyDir.resolve("gui"), "not a directory");
        Path builtinDir = Files.createDirectories(keyDir.resolve("builtin"));
        Files.writeString(builtinDir.resolve("editor.json"), "{\"schema\":1,\"key\":\"key.keyboard.h\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());

        assertEquals(List.of("gui"), store.loadAll());
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR), "the builtin binding still loads");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key());
        assertNull(store.get(MenuKey.GUI, "shop"));
        assertEquals("not a directory", Files.readString(keyDir.resolve("gui")), "the regular file stays in place");

        Files.delete(keyDir.resolve("gui"));
        Path guiDir = Files.createDirectories(keyDir.resolve("gui"));
        Files.writeString(guiDir.resolve("shop.json"), "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        assertEquals(List.of(), store.loadAll(), "after the directory is back, loading reflects the disk");
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR));
    }

    @Test
    void aRegularFileAtTheBuiltinMenuKeyDirectoryDoesNotHideTheGuiBindings() throws Exception {
        Path keyDir = dir.resolve("keys");
        Files.createDirectories(keyDir);
        Files.writeString(keyDir.resolve("builtin"), "not a directory");
        Path guiDir = Files.createDirectories(keyDir.resolve("gui"));
        Files.writeString(guiDir.resolve("shop.json"), "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());

        assertEquals(List.of("builtin"), store.loadAll());
        assertNotNull(store.get(MenuKey.GUI, "shop"), "the gui binding still loads");
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
        assertNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR));
        assertEquals("not a directory", Files.readString(keyDir.resolve("builtin")), "the regular file stays in place");

        Files.delete(keyDir.resolve("builtin"));
        Path builtinDir = Files.createDirectories(keyDir.resolve("builtin"));
        Files.writeString(builtinDir.resolve("editor.json"), "{\"schema\":1,\"key\":\"key.keyboard.h\",\"modifiers\":[]}");
        assertEquals(List.of(), store.loadAll(), "after the directory is back, loading reflects the disk");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key());
        assertNotNull(store.get(MenuKey.GUI, "shop"));
    }

    @Test
    void regularFilesAtBothMenuKeyDirectoriesKeepTheLastKnownBindings() throws Exception {
        Path keyDir = dir.resolve("keys");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        store.loadAll();
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        assertNull(store.bind(MenuKey.BUILTIN, MenuKey.EDITOR, MenuKey.chord("key.keyboard.h", List.of(), false)));

        Path movedGui = replaceDirWithFile(keyDir.resolve("gui"));
        Path movedBuiltin = replaceDirWithFile(keyDir.resolve("builtin"));
        assertThrows(IOException.class, store::loadAll);
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key(),
                "a failed reload keeps the last-known gui binding");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key(),
                "a failed reload keeps the last-known builtin binding");

        restoreDir(keyDir.resolve("gui"), movedGui);
        restoreDir(keyDir.resolve("builtin"), movedBuiltin);
        assertEquals(List.of(), store.loadAll());
        assertNotNull(store.get(MenuKey.GUI, "shop"));
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR));
    }

    /** A symlink at {@code keys/gui} is a failed subfolder like a regular file there: it is reported, the builtin sibling still loads, and nothing is read or written through the link. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSymlinkAtTheGuiMenuKeyDirectoryDoesNotHideTheBuiltinBindingsAndIsNeverWrittenThrough() throws Exception {
        Path external = dir.resolve("external-gui");
        Files.createDirectories(external);
        String externalShop = "{\"schema\":1,\"key\":\"key.keyboard.t\",\"modifiers\":[]}";
        Files.writeString(external.resolve("shop.json"), externalShop);
        Files.writeString(external.resolve("keep.txt"), "keep me");
        Path keyDir = dir.resolve("keys");
        Files.createDirectories(keyDir);
        Path link = keyDir.resolve("gui");
        Files.createSymbolicLink(link, external);
        Path builtinDir = Files.createDirectories(keyDir.resolve("builtin"));
        Files.writeString(builtinDir.resolve("editor.json"), "{\"schema\":1,\"key\":\"key.keyboard.h\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());

        assertEquals(List.of("gui"), store.loadAll());
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR), "the builtin binding still loads");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key());
        assertNull(store.get(MenuKey.GUI, "shop"), "the binding behind the link is not loaded");
        assertEquals(externalShop, Files.readString(external.resolve("shop.json")), "loading leaves the linked folder untouched");

        assertThrows(IOException.class,
                () -> store.bind(MenuKey.GUI, "bank", MenuKey.chord("key.keyboard.r", List.of(), false)),
                "bind refuses to write through the link");
        assertThrows(IOException.class, () -> store.clear(MenuKey.GUI, "shop"),
                "clear refuses to delete through the link");
        assertThrows(IOException.class, () -> store.removeGui("shop"),
                "removeGui refuses to delete through the link");
        assertTrue(Files.isSymbolicLink(link), "the symlink stays in place");
        assertEquals(externalShop, Files.readString(external.resolve("shop.json")), "the linked shop binding stays byte-identical");
        assertEquals("keep me", Files.readString(external.resolve("keep.txt")));
        assertFalse(Files.exists(external.resolve("bank.json")), "bind created nothing in the linked folder");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key(),
                "the builtin binding is still active");

        Files.delete(link);
        Path guiDir = Files.createDirectories(keyDir.resolve("gui"));
        Files.writeString(guiDir.resolve("shop.json"), "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        assertEquals(List.of(), store.loadAll(), "after the directory is back, loading reflects the disk");
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR));
        assertEquals(externalShop, Files.readString(external.resolve("shop.json")), "the former target stays untouched");
    }

    /** A symlink at {@code keys/builtin} is a failed subfolder like a regular file there: it is reported, the gui sibling still loads, and nothing is read or written through the link. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSymlinkAtTheBuiltinMenuKeyDirectoryDoesNotHideTheGuiBindingsAndIsNeverWrittenThrough() throws Exception {
        Path external = dir.resolve("external-builtin");
        Files.createDirectories(external);
        String externalEditor = "{\"schema\":1,\"key\":\"key.keyboard.t\",\"modifiers\":[]}";
        Files.writeString(external.resolve("editor.json"), externalEditor);
        Files.writeString(external.resolve("keep.txt"), "keep me");
        Path keyDir = dir.resolve("keys");
        Files.createDirectories(keyDir);
        Path link = keyDir.resolve("builtin");
        Files.createSymbolicLink(link, external);
        Path guiDir = Files.createDirectories(keyDir.resolve("gui"));
        Files.writeString(guiDir.resolve("shop.json"), "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());

        assertEquals(List.of("builtin"), store.loadAll());
        assertNotNull(store.get(MenuKey.GUI, "shop"), "the gui binding still loads");
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
        assertNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR), "the binding behind the link is not loaded");
        assertEquals(externalEditor, Files.readString(external.resolve("editor.json")), "loading leaves the linked folder untouched");

        assertThrows(IOException.class,
                () -> store.bind(MenuKey.BUILTIN, MenuKey.EDITOR, MenuKey.chord("key.keyboard.f6", List.of(), false)),
                "bind refuses to write through the link");
        assertThrows(IOException.class, () -> store.clear(MenuKey.BUILTIN, MenuKey.EDITOR),
                "clear refuses to delete through the link");
        assertTrue(Files.isSymbolicLink(link), "the symlink stays in place");
        assertEquals(externalEditor, Files.readString(external.resolve("editor.json")), "the linked editor binding stays byte-identical");
        assertEquals("keep me", Files.readString(external.resolve("keep.txt")));
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key(), "the gui binding is still active");

        Files.delete(link);
        Path builtinDir = Files.createDirectories(keyDir.resolve("builtin"));
        Files.writeString(builtinDir.resolve("editor.json"), "{\"schema\":1,\"key\":\"key.keyboard.h\",\"modifiers\":[]}");
        assertEquals(List.of(), store.loadAll(), "after the directory is back, loading reflects the disk");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key());
        assertNotNull(store.get(MenuKey.GUI, "shop"));
        assertEquals(externalEditor, Files.readString(external.resolve("editor.json")), "the former target stays untouched");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void symlinksAtBothMenuKeyDirectoriesKeepTheLastKnownBindings() throws Exception {
        Path keyDir = dir.resolve("keys");
        KeyBindingStore store = new KeyBindingStore(keyDir, Logger.getAnonymousLogger());
        store.loadAll();
        assertNull(store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false)));
        assertNull(store.bind(MenuKey.BUILTIN, MenuKey.EDITOR, MenuKey.chord("key.keyboard.h", List.of(), false)));

        Path externalGui = dir.resolve("external-gui");
        Files.createDirectories(externalGui);
        String externalShop = "{\"schema\":1,\"key\":\"key.keyboard.t\",\"modifiers\":[]}";
        Files.writeString(externalGui.resolve("shop.json"), externalShop);
        Path externalBuiltin = dir.resolve("external-builtin");
        Files.createDirectories(externalBuiltin);
        String externalEditor = "{\"schema\":1,\"key\":\"key.keyboard.y\",\"modifiers\":[]}";
        Files.writeString(externalBuiltin.resolve("editor.json"), externalEditor);

        Path movedGui = keyDir.resolve("gui-moved");
        Files.move(keyDir.resolve("gui"), movedGui);
        Files.createSymbolicLink(keyDir.resolve("gui"), externalGui);
        Path movedBuiltin = keyDir.resolve("builtin-moved");
        Files.move(keyDir.resolve("builtin"), movedBuiltin);
        Files.createSymbolicLink(keyDir.resolve("builtin"), externalBuiltin);

        assertThrows(IOException.class, store::loadAll);
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key(),
                "a failed reload keeps the last-known gui binding");
        assertEquals("key.keyboard.h", store.get(MenuKey.BUILTIN, MenuKey.EDITOR).chord().key(),
                "a failed reload keeps the last-known builtin binding");
        assertEquals(externalShop, Files.readString(externalGui.resolve("shop.json")));
        assertEquals(externalEditor, Files.readString(externalBuiltin.resolve("editor.json")));

        Files.delete(keyDir.resolve("gui"));
        Files.move(movedGui, keyDir.resolve("gui"));
        Files.delete(keyDir.resolve("builtin"));
        Files.move(movedBuiltin, keyDir.resolve("builtin"));
        assertEquals(List.of(), store.loadAll());
        assertNotNull(store.get(MenuKey.GUI, "shop"));
        assertNotNull(store.get(MenuKey.BUILTIN, MenuKey.EDITOR));
    }

    @Test
    void aDeeplyNestedItemBindingIsBrokenAndDoesNotStopTheOthers() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        String deep = deepJson();
        Files.writeString(itemDir.resolve("stone.json"), deep);
        // The sand file stays below the binding bound, so it is merely broken (not oversized)
        // and its gui value is still readable as text below.
        Files.writeString(itemDir.resolve("sand.json"),
                "[".repeat(1_000) + "{\"gui\":\"bank\"}" + "]".repeat(1_000));
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();
        assertTrue(problems.containsAll(List.of("stone.json", "sand.json")), problems.toString());
        assertTrue(store.isBroken("stone"));
        assertNull(store.guiOf("stone"));
        assertEquals("shop", store.guiOf("dirt"));
        assertEquals(deep, Files.readString(itemDir.resolve("stone.json")));

        // The sand file still carries its gui value as text, so removing that GUI drops it.
        store.removeGui("bank");
        assertFalse(Files.exists(itemDir.resolve("sand.json")));
        assertFalse(store.isBroken("sand"));
        assertEquals("shop", store.guiOf("dirt"));

        assertTrue(store.loadAll().contains("stone.json"), "a reload completes the same way");
    }

    @Test
    void anInvalidMaterialNameAndAMissingGuiFieldAreReportedAndTheOthersStillLoad() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Files.writeString(itemDir.resolve("UPPER.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        Files.writeString(itemDir.resolve("stone.json"), "{\"schema\":1}");
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.containsAll(List.of("UPPER.json", "stone.json")), problems.toString());
        assertEquals("shop", store.guiOf("dirt"), "only the valid binding is bound");
        assertNull(store.guiOf("stone"));
        assertNull(store.guiOf("UPPER"));
        assertEquals(List.of("dirt"), store.materials());
        assertTrue(store.isBroken("stone"));
        assertFalse(store.isBroken("dirt"));
        assertEquals("{\"schema\":1}", Files.readString(itemDir.resolve("stone.json")),
                "the broken file stays in place");
        assertEquals("{\"schema\":1,\"gui\":\"shop\"}", Files.readString(itemDir.resolve("UPPER.json")),
                "the invalid-name file stays in place");
    }

    @Test
    void anInvalidMaterialBindingWithAReadableGuiFieldIsDeletedWithItsGui() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Path upper = itemDir.resolve("UPPER.json");
        Files.writeString(upper, "{\"schema\":1,\"gui\":\"shop\"}");
        Path truncated = itemDir.resolve("stone.json");
        Files.writeString(truncated, "{\"schema\":1,\"gui\":\"shop\"");
        Path other = itemDir.resolve("OTHER.json");
        Files.writeString(other, "{\"schema\":1,\"gui\":\"bank\"}");
        Path unattributable = itemDir.resolve("NO_GUI.json");
        Files.writeString(unattributable, "{not-json");
        String valid = "{\"schema\":1,\"gui\":\"shop\"}";
        String padded = valid + " ".repeat((int) ItemBindingStore.MAX_FILE_BYTES + 1 - valid.length());
        Path oversized = itemDir.resolve("HUGE.json");
        Files.writeString(oversized, padded);
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertTrue(problems.containsAll(List.of("UPPER.json", "stone.json", "OTHER.json", "NO_GUI.json", "HUGE.json")), problems.toString());
        assertEquals("shop", store.guiOf("dirt"), "only the valid binding is bound");
        assertNull(store.guiOf("UPPER"), "the invalid-material file gives no binding");
        assertEquals("{\"schema\":1,\"gui\":\"shop\"}", Files.readString(upper),
                "loading leaves the invalid-material file in place");

        store.removeGui("shop");

        assertFalse(Files.exists(upper), "a readable gui field attributes the invalid-material file to the deleted GUI");
        assertFalse(Files.exists(truncated), "the truncated valid-material file goes with it");
        assertFalse(Files.exists(itemDir.resolve("dirt.json")));
        assertEquals("{\"schema\":1,\"gui\":\"bank\"}", Files.readString(other),
                "a file naming another GUI stays");
        assertEquals("{not-json", Files.readString(unattributable),
                "a file without a readable gui field stays");
        assertEquals(padded, Files.readString(oversized),
                "an oversized file is never read for attribution, so it stays");
        assertEquals(List.of("HUGE.json", "NO_GUI.json", "OTHER.json"), store.loadAll(),
                "a reload still reports the files that stayed");
    }

    @Test
    void aDeeplyNestedMenuKeyFileIsBrokenAndDoesNotStopTheOthers() throws Exception {
        Path guiDir = dir.resolve("keys").resolve("gui");
        Files.createDirectories(guiDir);
        String deep = deepJson();
        Files.writeString(guiDir.resolve("shop.json"), deep);
        Files.writeString(guiDir.resolve("bank.json"), "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(dir.resolve("keys"), Logger.getAnonymousLogger());

        assertEquals(List.of("gui/shop.json"), store.loadAll());
        assertTrue(store.isBroken(MenuKey.GUI, "shop"));
        assertNull(store.get(MenuKey.GUI, "shop"));
        assertNotNull(store.get(MenuKey.GUI, "bank"));
        assertEquals(deep, Files.readString(guiDir.resolve("shop.json")));
        assertEquals(List.of("gui/shop.json"), store.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDeeplyNestedProviderMetaFileIsBrokenAndDoesNotStopTheOthers() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");

        String deep = deepJson();
        Files.writeString(providerDir.resolve("bad.meta.json"), deep);
        Files.writeString(providerDir.resolve("bad.base.json"), providerRaw("bad", "Bad"));
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());

        assertEquals(List.of("providers/bad"), again.loadAll());
        assertTrue(again.isBroken("bad"));
        assertTrue(again.known("bad"));
        assertTrue(again.get("bad").isEmpty());
        assertNull(again.owner("bad"), "the owner cannot be read from a broken meta file");
        assertTrue(again.get("good").isPresent());
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertEquals(deep, Files.readString(providerDir.resolve("bad.meta.json")));
        assertEquals(List.of("providers/bad"), again.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDirectoryAtProviderMetaFileIsBrokenAndDoesNotStopTheOthers() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");

        Files.writeString(providerDir.resolve("bad.base.json"), providerRaw("bad", "Bad"));
        Files.createDirectory(providerDir.resolve("bad.meta.json"));
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());

        assertEquals(List.of("providers/bad"), again.loadAll());
        assertTrue(again.isBroken("bad"));
        assertTrue(again.known("bad"));
        assertTrue(again.get("bad").isEmpty());
        assertNull(again.owner("bad"), "the owner cannot be read from a directory at the meta file");
        assertTrue(Files.isDirectory(providerDir.resolve("bad.meta.json")), "the directory stays in place for the admin");
        assertTrue(again.get("good").isPresent());
        assertEquals("Good", again.get("good").orElseThrow().base().title);
        assertEquals(List.of("providers/bad"), again.loadAll(), "a reload completes the same way");
    }

    @Test
    void aDirectoryAtProviderBaseFileIsBrokenWithOwnerFromMeta() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("bad", providerRaw("bad", "Bad"), "Demo", "1");

        Path base = providerDir.resolve("bad.base.json");
        block(base);
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());

        assertEquals(List.of("providers/bad"), again.loadAll());
        assertTrue(again.isBroken("bad"));
        assertTrue(again.known("bad"));
        assertTrue(again.get("bad").isEmpty());
        assertEquals("Demo", again.owner("bad"), "the owner still comes from the meta file");
        assertTrue(Files.isDirectory(base), "the directory stays in place for the admin");
        assertEquals(List.of("providers/bad"), again.loadAll(), "a reload completes the same way");
        assertEquals("Demo", again.owner("bad"), "the owner still comes from the meta file after a reload");
    }

    @Test
    void aProviderWithOnlyAMetaFileOrOnlyABaseFileLoadsAsBroken() throws Exception {
        Path providerDir = dir.resolve("providers");
        ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());
        store.loadAll();
        store.save("good", providerRaw("good", "Good"), "Demo", "1");
        store.save("metaonly", providerRaw("metaonly", "Meta only"), "Demo", "1");
        store.save("baseonly", providerRaw("baseonly", "Base only"), "Demo", "1");
        String metaOnlyBase = Files.readString(providerDir.resolve("metaonly.base.json"));
        String baseOnlyMeta = Files.readString(providerDir.resolve("baseonly.meta.json"));

        // One partner of each pair is missing, so neither loads, but both stay known.
        Files.delete(providerDir.resolve("metaonly.base.json"));
        Files.delete(providerDir.resolve("baseonly.meta.json"));
        ProviderStore again = new ProviderStore(providerDir, Logger.getAnonymousLogger());

        assertEquals(List.of("providers/baseonly", "providers/metaonly"), again.loadAll());
        for (String id : List.of("metaonly", "baseonly")) {
            assertTrue(again.isBroken(id), id);
            assertTrue(again.known(id), id);
            assertTrue(again.get(id).isEmpty(), id);
        }
        assertEquals("Demo", again.owner("metaonly"),
                "the meta file that is still there names the owner, so MyGuiServer.removeGui can refuse while that plugin is active");
        assertNull(again.owner("baseonly"), "without the meta file nothing names the owner");
        assertFalse(again.isBroken("good"));
        assertEquals("Demo", again.owner("good"));
        assertEquals("Good", again.get("good").orElseThrow().base().title);

        // Restoring the missing base file makes the meta-only entry healthy on reload.
        Files.writeString(providerDir.resolve("metaonly.base.json"), metaOnlyBase);
        assertEquals(List.of("providers/baseonly"), again.loadAll());
        assertFalse(again.isBroken("metaonly"));
        assertTrue(again.known("metaonly"));
        assertEquals("Demo", again.owner("metaonly"));
        assertEquals("Meta only", again.get("metaonly").orElseThrow().base().title);
        assertTrue(again.isBroken("baseonly"), "the other orphan is still broken");

        // Restoring the missing meta file makes the base-only entry healthy on reload.
        Files.writeString(providerDir.resolve("baseonly.meta.json"), baseOnlyMeta);
        assertEquals(List.of(), again.loadAll());
        assertFalse(again.isBroken("baseonly"));
        assertTrue(again.known("baseonly"));
        assertEquals("Demo", again.owner("baseonly"));
        assertEquals("Base only", again.get("baseonly").orElseThrow().base().title);
    }

    @Test
    void aDeeplyNestedPlayerFileReadsAsBrokenInsteadOfThrowing() throws Exception {
        UUID player = UUID.randomUUID();
        String deep = "{\"shop\":{\"buy\":{\"pad\":" + deepJson() + "}}}";
        Files.writeString(dir.resolve(player + ".json"), deep);
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());

        assertTrue(store.forGui(player, "shop").isEmpty());
        assertNull(store.skin(player, "shop"));
        assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF000000"));
        assertEquals(deep, Files.readString(dir.resolve(player + ".json")), "the admin can still repair it");
        assertTrue(store.forGui(player, "shop").isEmpty());
    }

    @Test
    void aDeeplyNestedServerIdentityFileKeepsMenuKeysOff() throws Exception {
        Path file = dir.resolve("server.json");
        String deep = deepJson();
        Files.writeString(file, deep);
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());

        assertEquals(List.of("server.json"), identity.load());
        assertNull(identity.id());
        assertEquals(deep, Files.readString(file));
        assertEquals(List.of("server.json"), identity.load(), "a reload completes the same way");
        assertNull(identity.id());
    }

    @Test
    void aDirectoryAtServerJsonKeepsMenuKeysOff() throws Exception {
        Path file = dir.resolve("server.json");
        Files.createDirectory(file);
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());

        assertEquals(List.of("server.json"), identity.load());
        assertNull(identity.id(), "menu keys stay off while the id file is a directory");
        assertTrue(Files.isDirectory(file), "the directory stays in place for the admin");
        assertEquals(List.of("server.json"), identity.load(), "a reload completes the same way");
        assertNull(identity.id());
    }

    private static Path fifo(Path path) throws Exception {
        assertEquals(0, new ProcessBuilder("mkfifo", path.toString()).start().waitFor());
        return path;
    }

    /** Opening a fifo for reading would block forever, so each store must refuse it like a directory. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtALookFileIsBrokenAndStaysInPlace() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        Files.writeString(lookDir.resolve("good.json"), "{\"schema\":1,\"alias\":\"shop\"}");
        Path fifo = fifo(lookDir.resolve("evil.json"));
        try {
            LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

            assertEquals(List.of("evil.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()));
            assertTrue(store.isBroken("evil"));
            assertEquals(LookStore.Look.EMPTY, store.get("evil"), "a broken look reads as unset");
            assertEquals("good", store.aliasOwner("shop"), "the valid sibling still loads");
            assertThrows(IOException.class, () -> store.save("evil", new LookStore.Look("ally", null, null)),
                    "a broken look file is not overwritten");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.deleteIfExists(fifo);
        }
        LookStore again = new LookStore(lookDir, Logger.getAnonymousLogger());
        assertEquals(List.of(), again.loadAll(), "once the fifo is gone, loading is clean again");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAnItemBindingIsBrokenAndStaysInPlace() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Files.writeString(itemDir.resolve("apple.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        Path fifo = fifo(itemDir.resolve("stone.json"));
        try {
            ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

            assertEquals(List.of("stone.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()));
            assertTrue(store.isBroken("stone"));
            assertNull(store.guiOf("stone"), "a broken binding opens nothing");
            assertEquals("shop", store.guiOf("apple"), "the valid sibling still loads");
            assertEquals(List.of("apple"), store.materials());
            assertThrows(IOException.class, () -> store.bind("stone", "bank"),
                    "a broken item binding is not overwritten");
            assertFalse(store.clear("stone"), "a broken item binding is left in place");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.deleteIfExists(fifo);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAMenuKeyFileIsBrokenAndStaysInPlace() throws Exception {
        Path guiDir = dir.resolve("keys").resolve("gui");
        Files.createDirectories(guiDir);
        Path fifo = fifo(guiDir.resolve("shop.json"));
        try {
            Files.writeString(guiDir.resolve("bank.json"), "{\"schema\":1,\"key\":\"key.keyboard.t\",\"modifiers\":[]}");
            KeyBindingStore store = new KeyBindingStore(dir.resolve("keys"), Logger.getAnonymousLogger());

            assertEquals(List.of("gui/shop.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()));
            assertTrue(store.isBroken(MenuKey.GUI, "shop"));
            assertNull(store.get(MenuKey.GUI, "shop"), "a broken menu key opens nothing");
            assertNotNull(store.get(MenuKey.GUI, "bank"), "the valid sibling still loads");
            var refusal = store.bind(MenuKey.GUI, "shop", MenuKey.chord("key.keyboard.r", List.of(), false));
            assertNotNull(refusal, "a broken menu-key file is not overwritten");
            assertEquals("broken", refusal.problem());
            assertFalse(store.clear(MenuKey.GUI, "shop"), "a broken menu-key file is left in place");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
            assertEquals(List.of("gui/shop.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()),
                    "a reload completes the same way");
        } finally {
            Files.deleteIfExists(fifo);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtGroupsJsonIsBrokenAndStaysInPlace() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        assertEquals(List.of(), store.loadAll(), "a genuinely missing file loads empty with no problem");
        assertFalse(store.isBroken());
        store.create("economy", "Shop");
        String saved = Files.readString(file);
        Files.delete(file);
        Path fifo = fifo(file);
        try {
            assertEquals(List.of("groups.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()),
                    "a fifo at groups.json is reported by name, like a directory");
            assertTrue(store.isBroken());
            assertFalse(store.known("economy"), "titles are cleared while the file is broken");
            assertEquals("economy", store.title("economy"), "headings fall back to the id");
            assertThrows(IOException.class, () -> store.create("other", "Other"), "create is refused as a broken write");
            assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"), "rename is refused as a broken write");
            assertThrows(IOException.class, () -> store.delete("economy"), "delete is refused as a broken write");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.deleteIfExists(fifo);
        }
        Files.writeString(file, saved);
        assertEquals(List.of(), store.loadAll(), "restoring the file clears the problem on reload");
        assertFalse(store.isBroken());
        assertTrue(store.known("economy"));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAPlayerFileIsBrokenAndStaysInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path fifo = fifo(dir.resolve(player + ".json"));
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        try {
            assertTrue(assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.forGui(player, "shop")).isEmpty(),
                    "a fifo player file loads empty, like a directory");
            assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF000000"),
                    "a fifo player file is not overwritten");
            assertThrows(IOException.class, () -> store.reset(player, null));
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));

            // Repaired while the player is away
            store.unload(player);
        } finally {
            Files.deleteIfExists(fifo);
        }
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        assertFalse(store.forGui(player, "shop").isEmpty(), "writes work again after the restore");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBrokenSymlinkAtAPlayerFileIsBrokenAndStaysInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        Logger log = Logger.getLogger("test-player-data-broken-symlink");
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        log.addHandler(handler);
        log.setUseParentHandlers(false);
        try {
            PlayerDataStore missing = new PlayerDataStore(dir, log);
            assertTrue(missing.forGui(player, "shop").isEmpty(), "a genuinely missing file loads empty");
            assertTrue(warnings.isEmpty(), "a genuinely missing file is not reported: " + warnings);

            PlayerDataStore missingParent = new PlayerDataStore(dir.resolve("missing-players"), log);
            assertTrue(missingParent.forGui(player, "shop").isEmpty(), "a missing parent loads empty");
            assertTrue(warnings.isEmpty(), "a missing parent is not reported: " + warnings);

            Path target = dir.resolve("no-such-player-target.json");
            Files.createSymbolicLink(file, target);
            assertFalse(Files.exists(file), "the link dangles");
            assertTrue(Files.exists(file, LinkOption.NOFOLLOW_LINKS));

            PlayerDataStore store = new PlayerDataStore(dir, log);
            assertTrue(store.forGui(player, "shop").isEmpty(), "a broken-symlink player file loads empty");
            assertTrue(warnings.stream().anyMatch(message -> message.contains(file.toString()) && message.contains("broken")),
                    warnings.toString());
            assertEquals(1, warnings.size(), warnings.toString());

            IOException setFailure = assertThrows(IOException.class,
                    () -> store.set(player, "shop", "buy", "style.color", "#FF000000"));
            assertTrue(setFailure.getMessage().contains("Not overwriting the broken file"),
                    setFailure.getMessage());
            IOException skinFailure = assertThrows(IOException.class,
                    () -> store.setSkin(player, "shop", "oak"));
            assertTrue(skinFailure.getMessage().contains("Not overwriting the broken file"),
                    skinFailure.getMessage());
            assertThrows(IOException.class, () -> store.setValue(player, "shop", "volume", "5"));
            assertThrows(IOException.class, () -> store.reset(player, null));
            assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place for the admin");
            assertEquals(target, Files.readSymbolicLink(file));
            assertFalse(Files.exists(file), "the link was not replaced by a regular file");
            assertTrue(store.forGui(player, "shop").isEmpty());
            assertNull(store.skin(player, "shop"));
            assertEquals(1, warnings.size(), "one load warning until unload: " + warnings);

            // Repaired while the player is away: the admin removes the link and the player rejoins.
            store.unload(player);
            Files.deleteIfExists(file);
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty(), "writes work again after the link is gone");
            assertTrue(Files.isRegularFile(file));
            store.setSkin(player, "shop", "oak");
            assertEquals("oak", store.skin(player, "shop"));
        } finally {
            log.removeHandler(handler);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtServerJsonKeepsMenuKeysOff() throws Exception {
        Path file = dir.resolve("server.json");
        Path fifo = fifo(file);
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());
        try {
            assertEquals(List.of("server.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> identity.load()));
            assertNull(identity.id(), "menu keys stay off while the id file is a fifo");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
            assertEquals(List.of("server.json"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> identity.load()),
                    "a reload completes the same way");
            assertNull(identity.id());
        } finally {
            Files.deleteIfExists(fifo);
        }
        assertEquals(List.of(), identity.load(), "once the fifo is gone, a new id is created");
        assertNotNull(identity.id());
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBrokenSymlinkAtServerJsonKeepsMenuKeysOff() throws Exception {
        Path file = dir.resolve("server.json");
        Path target = dir.resolve("no-such-server-target.json");
        Files.createSymbolicLink(file, target);
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());
        try {
            assertFalse(Files.exists(file), "the link dangles");
            assertEquals(List.of("server.json"), identity.load());
            assertNull(identity.id(), "menu keys stay off while the id file is a broken symlink");
            assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place for the admin");
            assertEquals(target, Files.readSymbolicLink(file));
            assertEquals(List.of("server.json"), identity.load(), "a reload completes the same way");
            assertNull(identity.id());
            assertTrue(Files.isSymbolicLink(file), "the broken symlink stays in place on a reload");
            assertEquals(target, Files.readSymbolicLink(file));
        } finally {
            Files.deleteIfExists(file);
        }
        assertEquals(List.of(), identity.load(), "once the symlink is gone, a new id is created");
        assertNotNull(identity.id());
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAProviderFileIsBrokenAndStaysInPlace() throws Exception {
        Path providerDir = dir.resolve("providers");
        Files.createDirectories(providerDir);
        // shop: the meta file is a fifo, so not even the owner is known. bank: the base file is
        // a fifo, so the owner from the meta file is known but the pair stays broken.
        Files.writeString(providerDir.resolve("shop.base.json"), providerRaw("shop", "Shop"));
        Path shopMeta = fifo(providerDir.resolve("shop.meta.json"));
        Files.writeString(providerDir.resolve("bank.meta.json"),
                "{\"owner\":\"Demo\",\"sha256\":\"abc\",\"pluginVersion\":\"1\"}");
        Path bankBase = fifo(providerDir.resolve("bank.base.json"));
        try {
            ProviderStore store = new ProviderStore(providerDir, Logger.getAnonymousLogger());

            assertEquals(List.of("providers/bank", "providers/shop"),
                    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()));
            assertTrue(store.isBroken("shop"));
            assertTrue(store.isBroken("bank"));
            assertNull(store.owner("shop"), "a fifo meta file names no owner, like a directory");
            assertEquals("Demo", store.owner("bank"), "the owner stays known when only the base file is a fifo");
            assertTrue(store.get("shop").isEmpty());
            assertTrue(store.get("bank").isEmpty());
            assertTrue(Files.exists(shopMeta, LinkOption.NOFOLLOW_LINKS), "the fifo meta file stays in place");
            assertFalse(Files.isRegularFile(shopMeta, LinkOption.NOFOLLOW_LINKS));
            assertTrue(Files.exists(bankBase, LinkOption.NOFOLLOW_LINKS), "the fifo base file stays in place");
            assertFalse(Files.isRegularFile(bankBase, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.deleteIfExists(shopMeta);
            Files.deleteIfExists(bankBase);
        }
    }

    @Test
    void rateLimiterRefillsOverTimeAndStopsAtTheBurst() {
        AtomicLong clock = new AtomicLong(1000);
        RateLimiter limiter = new RateLimiter(10, 3, clock::get);
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.addAndGet(100);
        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.addAndGet(60_000);
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire(), "a long pause does not save up more than the burst");
    }

    @Test
    void aClockStepBackwardsDoesNotCreateATokenDebt() {
        AtomicLong clock = new AtomicLong(3_600_000);
        RateLimiter limiter = new RateLimiter(10, 1, clock::get);
        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.set(0);
        assertFalse(limiter.tryAcquire(), "the step itself grants nothing");
        clock.addAndGet(100);
        assertTrue(limiter.tryAcquire(), "refill starts from zero, not from the skipped hour");
    }

    @Test
    void nonStringAliasAndGroupInALookFileLoadAsBroken() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        Files.writeString(lookDir.resolve("boolalias.json"), "{\"schema\":1,\"alias\":true}");
        Files.writeString(lookDir.resolve("numalias.json"), "{\"schema\":1,\"alias\":5}");
        Files.writeString(lookDir.resolve("boolgroup.json"), "{\"schema\":1,\"group\":true}");
        Files.writeString(lookDir.resolve("numgroup.json"), "{\"schema\":1,\"group\":5}");
        Files.writeString(lookDir.resolve("claimbool.json"), "{\"schema\":99,\"alias\":true}");
        Files.writeString(lookDir.resolve("claimnum.json"), "{\"schema\":99,\"alias\":5}");
        Files.writeString(lookDir.resolve("claimstr.json"), "{\"schema\":99,\"alias\":\"store\"}");
        Files.writeString(lookDir.resolve("stringnum.json"), "{\"schema\":1,\"alias\":\"5\",\"group\":\"5\"}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(7, problems.size(), problems.toString());
        for (String id : List.of("boolalias", "numalias", "boolgroup", "numgroup", "claimbool", "claimnum", "claimstr")) {
            assertTrue(store.isBroken(id), id);
            assertTrue(store.get(id).empty(), id);
        }
        assertFalse(store.isBroken("stringnum"));
        assertEquals(new LookStore.Look("5", "5", null), store.get("stringnum"),
                "a JSON string that reads as a number still loads");
        assertEquals("stringnum", store.aliasOwner("5"));
        assertNull(store.aliasOwner("true"), "a boolean alias must not become an active alias");
        assertNull(store.brokenAliasOwner("true"), "a broken file must not claim a boolean alias");
        assertNull(store.brokenAliasOwner("5"), "a broken file must not claim a numeric alias");
        assertEquals("claimstr", store.brokenAliasOwner("store"),
                "a broken file still claims a string alias");
        assertEquals("{\"schema\":1,\"alias\":true}", Files.readString(lookDir.resolve("boolalias.json")),
                "the broken file stays in place");
        assertEquals("{\"schema\":1,\"group\":5}", Files.readString(lookDir.resolve("numgroup.json")),
                "the broken file stays in place");
    }

    @Test
    void nonStringSkinInALookFileLoadsAsBroken() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        Map<String, String> contents = Map.of(
                "skinarray", "{\"schema\":1,\"skin\":[\"vanilla\"]}",
                "skinemptyarray", "{\"schema\":1,\"skin\":[]}",
                "skinnum", "{\"schema\":1,\"skin\":5}",
                "skinbool", "{\"schema\":1,\"skin\":true}",
                "skinobject", "{\"schema\":1,\"skin\":{}}");
        for (var entry : contents.entrySet()) {
            Files.writeString(lookDir.resolve(entry.getKey() + ".json"), entry.getValue());
        }
        Files.writeString(lookDir.resolve("strvanilla.json"), "{\"schema\":1,\"skin\":\"vanilla\"}");
        Files.writeString(lookDir.resolve("strflat.json"), "{\"schema\":1,\"skin\":\"flat\"}");
        Files.writeString(lookDir.resolve("nullskin.json"), "{\"schema\":1,\"skin\":null}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(5, problems.size(), problems.toString());
        for (String id : contents.keySet()) {
            assertTrue(problems.contains(id + ".json"), id + ": " + problems);
            assertTrue(store.isBroken(id), id);
            assertEquals(LookStore.Look.EMPTY, store.get(id), id);
            assertEquals(contents.get(id), Files.readString(lookDir.resolve(id + ".json")),
                    id + ": the broken file stays in place");
            assertThrows(IOException.class, () -> store.save(id, LookStore.Look.EMPTY), id);
        }
        assertFalse(store.isBroken("strvanilla"));
        assertEquals("vanilla", store.get("strvanilla").skin());
        assertFalse(store.isBroken("strflat"));
        assertEquals("flat", store.get("strflat").skin());
        assertFalse(store.isBroken("nullskin"), "a null skin still loads as unset");
        assertNull(store.get("nullskin").skin());
    }

    @Test
    void nonStringGuiInAnItemBindingLoadsAsBroken() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Files.writeString(itemDir.resolve("stone.json"), "{\"schema\":1,\"gui\":true}");
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":5}");
        Files.writeString(itemDir.resolve("banana.json"), "{\"schema\":99,\"gui\":true}");
        Files.writeString(itemDir.resolve("cherry.json"), "{\"schema\":99,\"gui\":\"bank\"}");
        Files.writeString(itemDir.resolve("sand.json"), "{\"schema\":1,\"gui\":\"5\"}");
        Files.writeString(itemDir.resolve("apple.json"), "{\"schema\":1,\"gui\":\"shop\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(4, problems.size(), problems.toString());
        for (String material : List.of("stone", "dirt", "banana", "cherry")) {
            assertTrue(store.isBroken(material), material);
            assertNull(store.guiOf(material), material);
        }
        assertEquals("5", store.guiOf("sand"), "a JSON string that reads as a number still loads");
        assertEquals("shop", store.guiOf("apple"));
        assertEquals("{\"schema\":1,\"gui\":true}", Files.readString(itemDir.resolve("stone.json")),
                "the broken file stays in place");

        store.removeGui("true");
        assertTrue(Files.exists(itemDir.resolve("banana.json")),
                "a broken file must not claim a boolean gui, so removing that GUI leaves it");
        assertTrue(store.isBroken("banana"));

        store.removeGui("bank");
        assertFalse(Files.exists(itemDir.resolve("cherry.json")),
                "a broken file still claims a string gui, so removing that GUI drops it");
        assertFalse(store.isBroken("cherry"));
        assertEquals("5", store.guiOf("sand"));
    }

    @Test
    void nonStringPermissionInAnAccessFileLoadsAsBroken() throws Exception {
        Files.writeString(dir.resolve("boolperm.meta.json"),
                "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":true}}");
        Files.writeString(dir.resolve("numperm.meta.json"),
                "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":5}}");
        Files.writeString(dir.resolve("stringnum.meta.json"),
                "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":\"5\"}}");
        Files.writeString(dir.resolve("good.meta.json"),
                "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":\"mygui.shop\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(2, problems.size(), problems.toString());
        for (String id : List.of("boolperm", "numperm")) {
            assertTrue(store.isBroken(id), id);
            assertEquals(GuiAccess.ADMIN, store.access(id), id + " stays closed");
            assertTrue(store.has(id), id);
            assertThrows(IOException.class, () -> store.save(id, GuiAccess.ALL), id);
        }
        assertEquals("{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":true}}",
                Files.readString(dir.resolve("boolperm.meta.json")), "the broken file stays in place");
        assertEquals("{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":5}}",
                Files.readString(dir.resolve("numperm.meta.json")), "the broken file stays in place");

        assertFalse(store.isBroken("stringnum"));
        assertEquals(GuiAccess.Mode.PERMISSION, store.access("stringnum").mode());
        assertEquals("5", store.access("stringnum").permission(),
                "a JSON string that reads as a number still loads");
        assertFalse(store.isBroken("good"));
        assertEquals("mygui.shop", store.access("good").permission());
    }

    @Test
    void nonStringGroupTitleLoadsAsBroken() throws Exception {
        Path file = dir.resolve("groups.json");
        String broken = "{\"schema\":1,\"groups\":{\"bank\":5,\"economy\":true}}";
        Files.writeString(file, broken);
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());

        assertEquals(List.of("groups.json"), store.loadAll());
        assertTrue(store.isBroken());
        assertFalse(store.known("economy"));
        assertFalse(store.known("bank"));
        assertEquals("economy", store.title("economy"), "headings fall back to the id");
        assertThrows(IOException.class, () -> store.create("other", "Other"));
        assertEquals(broken, Files.readString(file), "the broken file stays in place");

        Files.writeString(file, "{\"schema\":1,\"groups\":{\"economy\":\"5\"}}");
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken());
        assertEquals("5", store.title("economy"), "a JSON string that reads as a number still loads");
    }

    @Test
    void nonIntegralSchemaInAnAccessFileLoadsAsBroken() throws Exception {
        Files.writeString(dir.resolve("strschema.meta.json"), "{\"schema\":\"1\",\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("fracschema.meta.json"), "{\"schema\":1.9,\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("boolschema.meta.json"), "{\"schema\":true,\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("nullschema.meta.json"), "{\"schema\":null,\"open\":{\"mode\":\"all\"}}");
        Files.writeString(dir.resolve("current.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(3, problems.size(), problems.toString());
        for (String id : List.of("strschema", "fracschema", "boolschema")) {
            assertTrue(store.isBroken(id), id);
            assertEquals(GuiAccess.ADMIN, store.access(id), id + " stays closed");
            assertTrue(store.has(id), id);
            assertThrows(IOException.class, () -> store.save(id, GuiAccess.ALL), id);
        }
        assertEquals("{\"schema\":\"1\",\"open\":{\"mode\":\"all\"}}",
                Files.readString(dir.resolve("strschema.meta.json")), "the broken file stays in place");
        assertEquals("{\"schema\":1.9,\"open\":{\"mode\":\"all\"}}",
                Files.readString(dir.resolve("fracschema.meta.json")), "the broken file stays in place");
        assertFalse(store.isBroken("nullschema"), "a null schema still loads as a legacy file");
        assertEquals(GuiAccess.ALL, store.access("nullschema"));
        assertFalse(store.isBroken("current"));
    }

    @Test
    void nonIntegralSchemaInALookFileLoadsAsBroken() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        Files.writeString(lookDir.resolve("strschema.json"), "{\"schema\":\"1\",\"alias\":\"store\"}");
        Files.writeString(lookDir.resolve("fracschema.json"), "{\"schema\":1.9,\"alias\":\"bank\"}");
        Files.writeString(lookDir.resolve("boolschema.json"), "{\"schema\":true,\"alias\":\"vault\"}");
        Files.writeString(lookDir.resolve("nullschema.json"), "{\"schema\":null,\"alias\":\"shop\"}");
        Files.writeString(lookDir.resolve("current.json"), "{\"schema\":1,\"alias\":\"good\"}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(3, problems.size(), problems.toString());
        for (String id : List.of("strschema", "fracschema", "boolschema")) {
            assertTrue(store.isBroken(id), id);
            assertTrue(store.get(id).empty(), id);
            assertThrows(IOException.class, () -> store.save(id, LookStore.Look.EMPTY), id);
        }
        assertNull(store.aliasOwner("store"), "a broken file must not give an active alias");
        assertEquals("strschema", store.brokenAliasOwner("store"),
                "a broken file still claims its string alias, as with schema 99");
        assertEquals("{\"schema\":\"1\",\"alias\":\"store\"}",
                Files.readString(lookDir.resolve("strschema.json")), "the broken file stays in place");
        assertEquals("{\"schema\":1.9,\"alias\":\"bank\"}",
                Files.readString(lookDir.resolve("fracschema.json")), "the broken file stays in place");
        assertFalse(store.isBroken("nullschema"), "a null schema still loads as a legacy file");
        assertEquals("shop", store.get("nullschema").alias());
        assertFalse(store.isBroken("current"));
        assertEquals("good", store.get("current").alias());
    }

    @Test
    void nonIntegralSchemaInTheGroupFileLoadsAsBroken() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        for (String schema : List.of("\"1\"", "1.9", "true")) {
            String content = "{\"schema\":" + schema + ",\"groups\":{\"economy\":\"Shop\"}}";
            Files.writeString(file, content);
            assertEquals(List.of("groups.json"), store.loadAll(), schema);
            assertTrue(store.isBroken(), schema);
            assertFalse(store.known("economy"), schema);
            assertThrows(IOException.class, () -> store.create("other", "Other"), schema);
            assertEquals(content, Files.readString(file), "the broken file stays in place");
        }
        for (String content : List.of(
                "{\"schema\":null,\"groups\":{\"economy\":\"Shop\"}}",
                "{\"groups\":{\"economy\":\"Shop\"}}",
                "{\"schema\":1,\"groups\":{\"economy\":\"Shop\"}}")) {
            Files.writeString(file, content);
            assertEquals(List.of(), store.loadAll(), content);
            assertFalse(store.isBroken(), content);
            assertEquals("Shop", store.title("economy"), content);
        }
    }

    @Test
    void nonIntegralSchemaInAnItemBindingLoadsAsBroken() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        Files.writeString(itemDir.resolve("stone.json"), "{\"schema\":\"1\",\"gui\":\"shop\"}");
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1.9,\"gui\":\"bank\"}");
        Files.writeString(itemDir.resolve("sand.json"), "{\"schema\":true,\"gui\":\"vault\"}");
        Files.writeString(itemDir.resolve("apple.json"), "{\"schema\":null,\"gui\":\"good\"}");
        Files.writeString(itemDir.resolve("banana.json"), "{\"schema\":1,\"gui\":\"current\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(3, problems.size(), problems.toString());
        for (String material : List.of("stone", "dirt", "sand")) {
            assertTrue(store.isBroken(material), material);
            assertNull(store.guiOf(material), material);
        }
        assertEquals("{\"schema\":\"1\",\"gui\":\"shop\"}",
                Files.readString(itemDir.resolve("stone.json")), "the broken file stays in place");
        assertEquals("{\"schema\":1.9,\"gui\":\"bank\"}",
                Files.readString(itemDir.resolve("dirt.json")), "the broken file stays in place");
        assertEquals("{\"schema\":true,\"gui\":\"vault\"}",
                Files.readString(itemDir.resolve("sand.json")), "the broken file stays in place");
        assertFalse(store.isBroken("apple"), "a null schema still loads as a legacy file");
        assertEquals("good", store.guiOf("apple"));
        assertFalse(store.isBroken("banana"));
        assertEquals("current", store.guiOf("banana"));
    }

    @Test
    void nonIntegralSchemaInAMenuKeyFileLoadsAsBroken() throws Exception {
        Path guiDir = dir.resolve("keys").resolve("gui");
        Files.createDirectories(guiDir);
        Files.writeString(guiDir.resolve("strschema.json"),
                "{\"schema\":\"1\",\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        Files.writeString(guiDir.resolve("fracschema.json"),
                "{\"schema\":1.9,\"key\":\"key.keyboard.t\",\"modifiers\":[]}");
        Files.writeString(guiDir.resolve("boolschema.json"),
                "{\"schema\":true,\"key\":\"key.keyboard.g\",\"modifiers\":[]}");
        Files.writeString(guiDir.resolve("nullschema.json"),
                "{\"schema\":null,\"key\":\"key.keyboard.h\",\"modifiers\":[]}");
        Files.writeString(guiDir.resolve("current.json"),
                "{\"schema\":1,\"key\":\"key.keyboard.y\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(dir.resolve("keys"), Logger.getAnonymousLogger());

        List<String> problems = store.loadAll();

        assertEquals(3, problems.size(), problems.toString());
        for (String id : List.of("strschema", "fracschema", "boolschema")) {
            assertTrue(store.isBroken(MenuKey.GUI, id), id);
            assertNull(store.get(MenuKey.GUI, id), id);
            assertNotNull(store.bind(MenuKey.GUI, id, MenuKey.chord("key.keyboard.b", List.of(), false)),
                    id + ": a broken file is not overwritten");
        }
        assertEquals("{\"schema\":\"1\",\"key\":\"key.keyboard.r\",\"modifiers\":[]}",
                Files.readString(guiDir.resolve("strschema.json")), "the broken file stays in place");
        assertEquals("{\"schema\":1.9,\"key\":\"key.keyboard.t\",\"modifiers\":[]}",
                Files.readString(guiDir.resolve("fracschema.json")), "the broken file stays in place");
        assertFalse(store.isBroken(MenuKey.GUI, "nullschema"), "a null schema still loads as a legacy file");
        assertEquals("key.keyboard.h", store.get(MenuKey.GUI, "nullschema").chord().key());
        assertFalse(store.isBroken(MenuKey.GUI, "current"));
        assertEquals("key.keyboard.y", store.get(MenuKey.GUI, "current").chord().key());
    }

    @Test
    void nonIntegralSchemaInServerJsonKeepsMenuKeysOff() throws Exception {
        Path file = dir.resolve("server.json");
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());
        String id = UUID.randomUUID().toString();
        for (String schema : List.of("\"1\"", "1.9", "true")) {
            String content = "{\"schema\":" + schema + ",\"id\":\"" + id + "\"}";
            Files.writeString(file, content);
            assertEquals(List.of("server.json"), identity.load(), schema);
            assertNull(identity.id(), schema + ": menu keys stay off");
            assertEquals(content, Files.readString(file), "the broken file stays in place");
        }
        for (String content : List.of(
                "{\"schema\":null,\"id\":\"" + id + "\"}",
                "{\"id\":\"" + id + "\"}",
                "{\"schema\":1,\"id\":\"" + id + "\"}")) {
            Files.writeString(file, content);
            assertEquals(List.of(), identity.load(), content);
            assertEquals(id, identity.id(), content);
        }
    }

    @Test
    void anOversizedAccessFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        String valid = "{\"schema\":1,\"open\":{\"mode\":\"permission\",\"permission\":\"mygui.shop\"}}";
        // A valid file padded past the bound with trailing spaces: only the size check can refuse it.
        String padded = valid + " ".repeat((int) GuiMetaStore.MAX_FILE_BYTES + 1 - valid.length());
        Path file = dir.resolve("shop.meta.json");
        Files.writeString(file, padded);
        Files.writeString(dir.resolve("good.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getAnonymousLogger());

        assertEquals(List.of("shop.meta.json"), store.loadAll());
        assertTrue(store.isBroken("shop"));
        assertTrue(store.has("shop"), "the oversized file still counts as a stored rule");
        assertEquals(GuiAccess.ADMIN, store.access("shop"), "the oversized file keeps its GUI closed");
        assertThrows(IOException.class, () -> store.save("shop", GuiAccess.ALL), "the oversized file is not overwritten");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(GuiMetaStore.MAX_FILE_BYTES + 1, Files.size(file));
        assertFalse(store.isBroken("good"));
        assertEquals(GuiAccess.ALL, store.access("good"), "a sibling file still loads");

        Files.writeString(file, valid);
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken("shop"));
        assertEquals("mygui.shop", store.access("shop").permission());
    }

    @Test
    void anOversizedLookFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path lookDir = dir.resolve("look");
        Files.createDirectories(lookDir);
        String valid = "{\"schema\":1,\"alias\":\"buy\",\"group\":\"economy\",\"skin\":\"oak\"}";
        String padded = valid + " ".repeat((int) LookStore.MAX_FILE_BYTES + 1 - valid.length());
        Path file = lookDir.resolve("shop.json");
        Files.writeString(file, padded);
        Files.writeString(lookDir.resolve("good.json"), "{\"schema\":1,\"alias\":\"goodbuy\"}");
        LookStore store = new LookStore(lookDir, Logger.getAnonymousLogger());

        assertEquals(List.of("shop.json"), store.loadAll());
        assertTrue(store.isBroken("shop"));
        assertTrue(store.get("shop").empty(), "the oversized file reads as an empty look");
        assertNull(store.aliasOwner("buy"));
        assertNull(store.brokenAliasOwner("buy"), "refused before parsing, so the file claims no alias");
        assertThrows(IOException.class, () -> store.save("shop", LookStore.Look.EMPTY), "the oversized file is not overwritten");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(LookStore.MAX_FILE_BYTES + 1, Files.size(file));
        assertFalse(store.isBroken("good"));
        assertEquals("goodbuy", store.get("good").alias(), "a sibling file still loads");

        Files.writeString(file, valid);
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken("shop"));
        assertEquals(new LookStore.Look("buy", "economy", "oak"), store.get("shop"));
        assertEquals("shop", store.aliasOwner("buy"));
    }

    @Test
    void anOversizedItemBindingFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path itemDir = dir.resolve("items");
        Files.createDirectories(itemDir);
        String valid = "{\"schema\":1,\"gui\":\"shop\"}";
        String padded = valid + " ".repeat((int) ItemBindingStore.MAX_FILE_BYTES + 1 - valid.length());
        Path file = itemDir.resolve("stone.json");
        Files.writeString(file, padded);
        Files.writeString(itemDir.resolve("dirt.json"), "{\"schema\":1,\"gui\":\"bank\"}");
        ItemBindingStore store = new ItemBindingStore(itemDir, Logger.getAnonymousLogger());

        assertEquals(List.of("stone.json"), store.loadAll());
        assertTrue(store.isBroken("stone"));
        assertNull(store.guiOf("stone"), "the oversized file gives no binding");
        assertThrows(IOException.class, () -> store.bind("stone", "shop"), "the oversized file is not overwritten");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(ItemBindingStore.MAX_FILE_BYTES + 1, Files.size(file));
        assertFalse(store.isBroken("dirt"));
        assertEquals("bank", store.guiOf("dirt"), "a sibling file still loads");

        Files.writeString(file, valid);
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken("stone"));
        assertEquals("shop", store.guiOf("stone"));
    }

    @Test
    void anOversizedMenuKeyFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path guiDir = dir.resolve("keys").resolve("gui");
        Files.createDirectories(guiDir);
        String valid = "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}";
        String padded = valid + " ".repeat((int) KeyBindingStore.MAX_FILE_BYTES + 1 - valid.length());
        Path file = guiDir.resolve("shop.json");
        Files.writeString(file, padded);
        Files.writeString(guiDir.resolve("good.json"),
                "{\"schema\":1,\"key\":\"key.keyboard.g\",\"modifiers\":[]}");
        KeyBindingStore store = new KeyBindingStore(dir.resolve("keys"), Logger.getAnonymousLogger());

        assertEquals(List.of("gui/shop.json"), store.loadAll());
        assertTrue(store.isBroken(MenuKey.GUI, "shop"));
        assertNull(store.get(MenuKey.GUI, "shop"), "the oversized file gives no binding");
        KeyBindingStore.Refusal refusal = store.bind(MenuKey.GUI, "shop",
                MenuKey.chord("key.keyboard.b", List.of(), false));
        assertNotNull(refusal, "the oversized file is not overwritten");
        assertEquals("broken", refusal.problem());
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(KeyBindingStore.MAX_FILE_BYTES + 1, Files.size(file));
        assertFalse(store.isBroken(MenuKey.GUI, "good"));
        assertEquals("key.keyboard.g", store.get(MenuKey.GUI, "good").chord().key(), "a sibling file still loads");

        Files.writeString(file, valid);
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken(MenuKey.GUI, "shop"));
        assertEquals("key.keyboard.r", store.get(MenuKey.GUI, "shop").chord().key());
    }

    @Test
    void anOversizedGroupFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        Path file = dir.resolve("groups.json");
        String valid = "{\"schema\":1,\"groups\":{\"economy\":\"Shop\"}}";
        String padded = valid + " ".repeat((int) GroupStore.MAX_FILE_BYTES + 1 - valid.length());
        Files.writeString(file, padded);
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());

        assertEquals(List.of("groups.json"), store.loadAll());
        assertTrue(store.isBroken());
        assertFalse(store.known("economy"));
        assertEquals("economy", store.title("economy"), "headings fall back to the id");
        assertThrows(IOException.class, () -> store.create("other", "Other"), "the oversized file is not overwritten");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(GroupStore.MAX_FILE_BYTES + 1, Files.size(file));

        Files.writeString(file, valid);
        assertEquals(List.of(), store.loadAll());
        assertFalse(store.isBroken());
        assertTrue(store.known("economy"));
        assertEquals("Shop", store.title("economy"));
    }

    @Test
    void anOversizedServerFileKeepsMenuKeysOffAndLoadsOnceUnpadded() throws Exception {
        Path file = dir.resolve("server.json");
        String id = UUID.randomUUID().toString();
        String valid = "{\"schema\":1,\"id\":\"" + id + "\"}";
        String padded = valid + " ".repeat((int) ServerIdentity.MAX_FILE_BYTES + 1 - valid.length());
        Files.writeString(file, padded);
        ServerIdentity identity = new ServerIdentity(file, Logger.getAnonymousLogger());

        assertEquals(List.of("server.json"), identity.load());
        assertNull(identity.id(), "menu keys stay off while the server file is oversized");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(ServerIdentity.MAX_FILE_BYTES + 1, Files.size(file));

        Files.writeString(file, valid);
        assertEquals(List.of(), identity.load());
        assertEquals(id, identity.id(), "the unpadded file loads clean again");
    }

    @Test
    void anOversizedPlayerFileIsBrokenBySizeAloneAndLoadsOnceUnpadded() throws Exception {
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        String valid = "{\"shop\":{\"buy\":{\"style.color\":\"#FF000000\"}}}";
        // A valid file padded past the bound with trailing spaces: only the size check can refuse it.
        String padded = valid + " ".repeat((int) PlayerDataStore.MAX_FILE_BYTES + 1 - valid.length());
        Files.writeString(file, padded);
        Files.writeString(dir.resolve(other + ".json"), "{\"bank\":{\"save\":{\"style.color\":\"#FF00FF00\"}}}");
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());

        assertTrue(store.forGui(player, "shop").isEmpty(), "refused before parsing, so the stored colour is not read");
        assertNull(store.skin(player, "shop"), "the player still works without adjustments");
        assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF111111"),
                "the oversized file is not overwritten");
        assertThrows(IOException.class, () -> store.setSkin(player, "shop", "oak"),
                "the oversized file is not overwritten");
        assertThrows(IOException.class, () -> store.reset(player, null), "the oversized file is not overwritten");
        assertEquals(padded, Files.readString(file), "the oversized file stays for the admin");
        assertEquals(PlayerDataStore.MAX_FILE_BYTES + 1, Files.size(file));
        assertEquals("#FF00FF00", store.forGui(other, "bank").getAsJsonObject("save").get("style.color").getAsString(),
                "another player's file still loads");

        // Repaired while the player is away: after rejoin the unpadded file loads and writes again.
        store.unload(player);
        Files.writeString(file, valid);
        assertEquals("#FF000000", store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString(),
                "the unpadded file loads clean again after rejoin");
        store.set(player, "shop", "buy", "style.color", "#FF111111");
        assertEquals("#FF111111", store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString());
    }
}
