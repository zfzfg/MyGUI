package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** A broken file only affects itself, and a failed write leaves the old file in place. */
class StoreFilesTest {
    @TempDir
    Path dir;

    private static String guiJson(String id, String extra) {
        return "{\"schema\":6,\"id\":\"" + id + "\",\"title\":\"\",\"size\":{\"w\":100,\"h\":100},\"elements\":[" + extra + "]}";
    }

    private static final String PANEL = "\"id\":\"a\",\"type\":\"panel\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10}";

    /** The largest GUI the validator accepts: 256 elements, every authored text and command at its cap. */
    static GuiDefinition maximalGui(String id) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.title = "x".repeat(Limits.MAX_TITLE_LENGTH);
        gui.size = new GuiDefinition.Size(Limits.MAX_GUI_WIDTH, Limits.MAX_GUI_HEIGHT);
        for (int i = 0; i < Limits.MAX_ELEMENTS; i++) {
            Element e = new Element();
            e.id = "e" + i;
            e.rect = new Rect(0, 0, 10, 10);
            e.text = "x".repeat(Limits.MAX_TEXT_LENGTH);
            e.tooltip = "x".repeat(Limits.MAX_TEXT_LENGTH);
            e.placeholder = "x".repeat(Limits.MAX_TEXT_LENGTH);
            Action a = new Action();
            a.type = ActionType.RUN_PLAYER;
            a.command = "x".repeat(Limits.MAX_COMMAND_LENGTH);
            a.more = new ArrayList<>();
            for (int c = 1; c < Limits.MAX_CHAIN_COMMANDS; c++) a.more.add("x".repeat(Limits.MAX_COMMAND_LENGTH));
            a.permission = "p".repeat(Limits.MAX_PERMISSION_LENGTH);
            a.confirm = "x".repeat(Limits.MAX_TEXT_LENGTH);
            a.confirmYes = "x".repeat(Limits.MAX_TEXT_LENGTH);
            a.confirmNo = "x".repeat(Limits.MAX_TEXT_LENGTH);
            a.feedback = "x".repeat(Limits.MAX_TEXT_LENGTH);
            e.action = a;
            gui.elements.add(e);
        }
        return gui;
    }

    @Test
    void aMaximalGuiSavedThroughTheStoreStillLoads() throws Exception {
        GuiDefinition gui = maximalGui("big");
        assertTrue(GuiValidator.isValid(gui), "the maximal GUI is validator-clean");

        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        store.save(gui);

        long size = Files.size(dir.resolve("big.json"));
        assertTrue(size > Limits.MAX_GUI_JSON_BYTES, "the pretty form exceeds the compact upload bound: " + size);
        assertTrue(size <= GuiStore.MAX_STORED_BYTES, "but stays under the stored-file bound: " + size);

        GuiStore fresh = new GuiStore(dir, Logger.getLogger("test"));
        assertEquals(List.of(), fresh.loadAll());
        assertEquals(Limits.MAX_ELEMENTS, fresh.get("big").orElseThrow().elements.size());
    }

    @Test
    void anOversizedGuiFileIsSkippedBySizeAndStays() throws Exception {
        Files.writeString(dir.resolve("good.json"), guiJson("good", ""));
        Path big = dir.resolve("big.json");
        // A valid GUI padded past the bound: only the size check can refuse it.
        String valid = guiJson("big", "");
        Files.writeString(big, valid + " ".repeat(GuiStore.MAX_STORED_BYTES + 1 - valid.length()));

        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        assertEquals(List.of("big.json"), store.loadAll());
        assertEquals(List.of("good"), store.ids(), "other GUIs still load");
        assertEquals(GuiStore.MAX_STORED_BYTES + 1L, Files.size(big), "the oversized file stays for the admin");
    }

    @Test
    void oneBadGuiFileDoesNotStopTheOthers() throws Exception {
        Files.writeString(dir.resolve("good.json"), guiJson("good", ""));
        Files.writeString(dir.resolve("garbage.json"), "{ nope");
        Files.writeString(dir.resolve("array.json"), "[]");
        Files.writeString(dir.resolve("mismatch.json"), guiJson("other", ""));
        Files.writeString(dir.resolve("newer.json"), "{\"schema\":999,\"id\":\"newer\"}");
        Files.write(dir.resolve("binary.json"), new byte[]{(byte) 0xff, (byte) 0xfe, 0, 1});
        Files.writeString(dir.resolve("anim.json"), guiJson("anim", "{" + PANEL + ",\"anim\":{}}"));
        Files.writeString(dir.resolve("hole.json"), guiJson("hole", "null,{" + PANEL + ",\"parent\":\"x\"}"));
        Files.writeString(dir.resolve("editable.json"), guiJson("editable", "{" + PANEL + ",\"playerEditable\":[null]}"));

        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        List<String> problems = store.loadAll();

        assertTrue(store.has("good"));
        assertEquals(List.of(
                "check: anim.json",
                "array.json",
                "binary.json",
                "check: editable.json",
                "garbage.json",
                "check: hole.json",
                "mismatch.json",
                "newer.json"), problems);
        assertEquals("{ nope", Files.readString(dir.resolve("garbage.json")), "a broken file stays for the admin");
    }

    @Test
    void badIdFilenamesAndDirectoryAreReportedAndLeftAlone() throws Exception {
        Files.writeString(dir.resolve("good.json"), guiJson("good", ""));
        String upper = guiJson("UPPER", "");
        Files.writeString(dir.resolve("UPPER.json"), upper);
        String emptyId = guiJson("emptyid", "");
        Files.writeString(dir.resolve(".json"), emptyId);
        Path dirGui = dir.resolve("dirgui.json");
        Files.createDirectory(dirGui);
        Files.writeString(dirGui.resolve("keep.txt"), "keep");

        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        List<String> problems = store.loadAll();

        assertEquals(List.of("good"), store.ids(), "only the good GUI loads");
        assertEquals(List.of(".json", "UPPER.json", "dirgui.json"), problems);
        assertEquals(upper, Files.readString(dir.resolve("UPPER.json")), "a reported file stays for the admin");
        assertEquals(emptyId, Files.readString(dir.resolve(".json")), "a reported file stays for the admin");
        assertTrue(Files.isDirectory(dirGui), "a directory at a GUI path stays in place");
        assertEquals("keep", Files.readString(dirGui.resolve("keep.txt")));

        GuiStore fresh = new GuiStore(dir, Logger.getLogger("test"));
        List<String> again = fresh.loadAll();
        assertEquals(problems, again, "a fresh load reports the same problems in the same order");
        assertEquals(List.of("good"), fresh.ids());
    }

    @Test
    void metaFilesAreNotReportedAsGuis() throws Exception {
        Files.writeString(dir.resolve("a.meta.json"), "{}");
        assertTrue(new GuiStore(dir, Logger.getLogger("test")).loadAll().isEmpty());
    }

    @Test
    void aFailedGuiDeleteKeepsTheGui() throws Exception {
        Files.writeString(dir.resolve("shop.json"), guiJson("shop", ""));
        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertTrue(store.has("shop"));
        Path file = dir.resolve("shop.json");
        Files.delete(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("child"), "x");

        assertThrows(IOException.class, () -> store.delete("shop"));
        assertTrue(store.has("shop"), "a failed delete keeps the GUI, matching the file");

        Files.delete(file.resolve("child"));
        Files.delete(file);
        assertTrue(store.delete("shop"));
        assertFalse(store.has("shop"));
    }

    @Test
    void aFailedGuiDeleteKeepsTheAccessRule() throws Exception {
        Files.writeString(dir.resolve("shop.json"), guiJson("shop", ""));
        Files.writeString(dir.resolve("shop.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"admin\"}}");
        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertTrue(store.has("shop"));
        GuiMetaStore meta = new GuiMetaStore(dir, Logger.getLogger("test"));
        meta.loadAll();
        assertEquals(GuiAccess.ADMIN, meta.access("shop"));

        Path file = dir.resolve("shop.json");
        Files.delete(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("child"), "x");

        assertThrows(IOException.class, () -> store.delete("shop"));
        assertTrue(store.has("shop"), "a failed delete keeps the GUI, matching the file");
        assertTrue(Files.isRegularFile(dir.resolve("shop.meta.json")),
                "the access rule stays while the GUI file is blocked");

        GuiMetaStore fresh = new GuiMetaStore(dir, Logger.getLogger("test"));
        fresh.loadAll();
        assertEquals(GuiAccess.ADMIN, fresh.access("shop"), "a restart still reads the access rule");

        Files.delete(file.resolve("child"));
        Files.delete(file);
        assertTrue(store.delete("shop"));
        assertFalse(store.has("shop"));
        assertFalse(Files.exists(dir.resolve("shop.meta.json")));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aGuiDeleteRemovesSymlinksToANonEmptyDirectory() throws Exception {
        Files.writeString(dir.resolve("shop.json"), guiJson("shop", ""));
        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertTrue(store.has("shop"));

        Path target = dir.resolve("target-dir");
        Files.createDirectory(target);
        Files.writeString(target.resolve("keep.txt"), "keep");
        Path file = dir.resolve("shop.json");
        Files.delete(file);
        Files.createSymbolicLink(file, target);
        Path meta = dir.resolve("shop.meta.json");
        Files.createSymbolicLink(meta, target);

        assertTrue(store.delete("shop"));
        assertFalse(store.has("shop"), "the GUI is forgotten");
        assertFalse(Files.exists(file, LinkOption.NOFOLLOW_LINKS), "the GUI link is removed");
        assertFalse(Files.exists(meta, LinkOption.NOFOLLOW_LINKS), "the meta link is removed");
        assertTrue(Files.isDirectory(target), "the link target stays in place");
        assertEquals("keep", Files.readString(target.resolve("keep.txt")), "the link target contents stay untouched");
    }

    @Test
    void aFailedGuiSaveLeavesMemoryAtTheOldGui() throws Exception {
        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        GuiDefinition shop = new GuiDefinition();
        shop.id = "shop";
        shop.title = "Shop";
        store.save(shop);
        Path file = dir.resolve("shop.json");
        String before = Files.readString(file);
        Path tmp = dir.resolve("shop.json.tmp");
        Files.createDirectory(tmp);

        GuiDefinition changed = new GuiDefinition();
        changed.id = "shop";
        changed.title = "Shoppe";
        assertThrows(IOException.class, () -> store.save(changed));
        assertEquals("Shop", store.get("shop").orElseThrow().title, "a failed save keeps the old GUI in memory");
        assertEquals(before, Files.readString(file), "a failed save leaves the file unchanged");

        GuiDefinition bank = new GuiDefinition();
        bank.id = "bank";
        bank.title = "Bank";
        Path bankTmp = dir.resolve("bank.json.tmp");
        Files.createDirectory(bankTmp);
        assertThrows(IOException.class, () -> store.save(bank));
        assertFalse(store.has("bank"), "a failed first save must not appear in memory");
        assertFalse(Files.exists(dir.resolve("bank.json")));

        Files.delete(tmp);
        Files.delete(bankTmp);
        store.save(changed);
        GuiStore again = new GuiStore(dir, Logger.getLogger("test"));
        assertEquals(List.of(), again.loadAll());
        assertEquals("Shoppe", again.get("shop").orElseThrow().title, "after the retry, memory and disk agree");
        assertFalse(again.has("bank"));
    }

    @Test
    void aFailedGuiMetaDeleteKeepsMemoryMatchingDisk() throws Exception {
        Files.writeString(dir.resolve("shop.json"), guiJson("shop", ""));
        Files.writeString(dir.resolve("shop.meta.json"), "{}");
        GuiStore store = new GuiStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertTrue(store.has("shop"));
        Path meta = dir.resolve("shop.meta.json");
        Files.delete(meta);
        Files.createDirectory(meta);
        Files.writeString(meta.resolve("child"), "x");

        assertThrows(IOException.class, () -> store.delete("shop"));
        assertEquals(Files.isRegularFile(dir.resolve("shop.json")), store.has("shop"),
                "memory matches the GUI file on disk");
        GuiStore fresh = new GuiStore(dir, Logger.getLogger("test"));
        fresh.loadAll();
        assertEquals(fresh.has("shop"), store.has("shop"), "memory matches a fresh load");

        Files.delete(meta.resolve("child"));
        Files.delete(meta);
        assertTrue(store.delete("shop"));
        assertFalse(store.has("shop"));
        assertFalse(Files.exists(dir.resolve("shop.json")));
        assertFalse(Files.exists(meta));
    }

    @Test
    void deeplyNestedFilesAreBrokenAndDoNotStopTheOthers() throws Exception {
        String deep = "[".repeat(200_000) + "]".repeat(200_000);
        Files.writeString(dir.resolve("deep.json"), deep);
        Files.writeString(dir.resolve("deep.meta.json"), deep);
        Files.writeString(dir.resolve("good.json"), guiJson("good", ""));
        Files.writeString(dir.resolve("good.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");

        GuiStore guis = new GuiStore(dir, Logger.getLogger("test"));
        assertTrue(guis.loadAll().contains("deep.json"));
        assertTrue(guis.has("good"));

        GuiMetaStore meta = new GuiMetaStore(dir, Logger.getLogger("test"));
        assertEquals(List.of("deep.meta.json"), meta.loadAll());
        assertTrue(meta.isBroken("deep"));
        assertEquals(GuiAccess.ADMIN, meta.access("deep"));
        assertEquals(GuiAccess.ALL, meta.access("good"));
        assertEquals(deep, Files.readString(dir.resolve("deep.meta.json")), "a broken file stays for the admin");
    }

    @Test
    void textureStoreRepairsATruncatedFile() throws Exception {
        TextureStore store = new TextureStore(dir);
        String hash = store.store(png());
        byte[] clean = Files.readAllBytes(dir.resolve(hash + ".png"));
        Files.write(dir.resolve(hash + ".png"), new byte[]{1, 2, 3});

        assertEquals(hash, store.store(png()));

        assertArrayEquals(clean, Files.readAllBytes(dir.resolve(hash + ".png")));
        assertEquals(hash, Chunks.sha256(store.read(hash).orElseThrow()));
    }

    @Test
    void failedPlayerDataWriteLeavesTheOldFile() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, java.util.logging.Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        Path file = dir.resolve(player + ".json");
        String before = Files.readString(file);
        Files.createDirectory(dir.resolve(player + ".json.tmp"));

        assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FFFFFFFF"));

        assertEquals(before, Files.readString(file));
    }

    @Test
    void failedPlayerDataWriteWhenDirectoryCreationFailsDropsTheCache() throws Exception {
        UUID player = UUID.randomUUID();
        Path players = dir.resolve("players");
        PlayerDataStore store = new PlayerDataStore(players, java.util.logging.Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        Path file = players.resolve(player + ".json");
        String before = Files.readString(file);
        Files.delete(file);
        Files.delete(players);
        Files.writeString(players, "not a directory");

        assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FFFFFFFF"));

        Files.delete(players);
        Files.createDirectories(players);
        Files.writeString(file, before);

        assertEquals(before, Files.readString(file));
        assertEquals("#FF000000", store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString(),
                "the cache must not keep the unsaved value");
    }

    @Test
    void aFailedAtomicMoveRemovesTheTempFile() throws Exception {
        Path target = dir.resolve("target.json");
        Files.createDirectory(target);
        Path child = target.resolve("keep.txt");
        Files.writeString(child, "keep");
        Path tmp = dir.resolve("target.json.tmp");

        assertThrows(IOException.class, () -> AtomicFiles.write(target, "content"));

        assertTrue(Files.isDirectory(target), "the directory at the target path stays in place");
        assertEquals("keep", Files.readString(child), "the directory contents stay untouched");
        assertFalse(Files.exists(tmp), "a failed move must not leave the temp file behind");
    }

    /**
     * A read-only regular temp file passes the non-regular-file guard, so the write
     * itself fails (as it would on a full disk) instead of the guard refusing it.
     */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFailedAtomicWriteRemovesTheTempFile() throws Exception {
        Path target = dir.resolve("target.json");
        Files.writeString(target, "before");
        Path tmp = dir.resolve("target.json.tmp");
        Files.writeString(tmp, "blocked");
        assertTrue(tmp.toFile().setReadOnly(), "the temp file is made read-only");
        assumeFalse(Files.isWritable(tmp), "root ignores the read-only bit, so the write would succeed");

        try {
            assertThrows(IOException.class, () -> AtomicFiles.write(target, "content"));
        } finally {
            tmp.toFile().setWritable(true);
        }

        assertEquals("before", Files.readString(target), "the target stays untouched");
        assertFalse(Files.exists(tmp), "a failed write must not leave the temp file behind");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtTheTempPathFailsPromptlyAndStays() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path tmp = dir.resolve("shop.json.tmp");
        assertEquals(0, new ProcessBuilder("mkfifo", tmp.toString()).start().waitFor());
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(IOException.class, () -> AtomicFiles.write(target, "after")));
            assertTrue(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(tmp, LinkOption.NOFOLLOW_LINKS));
            assertEquals("before", Files.readString(target), "the target stays untouched");
        } finally {
            Files.deleteIfExists(tmp);
        }
        AtomicFiles.write(target, "after");
        assertEquals("after", Files.readString(target), "once the fifo is gone, saving works again");
        assertFalse(Files.exists(tmp));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSymlinkAtTheTempPathFailsPromptlyAndStays() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path external = dir.resolve("external.txt");
        Files.writeString(external, "SENTINEL");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.createSymbolicLink(tmp, external);
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(IOException.class, () -> AtomicFiles.write(target, "after")));
            assertTrue(Files.isSymbolicLink(tmp), "the symlink stays in place");
            assertEquals(external, Files.readSymbolicLink(tmp));
            assertArrayEquals("SENTINEL".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(external), "the external file stays untouched");
            assertArrayEquals("before".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(target), "the target stays untouched");
        } finally {
            Files.deleteIfExists(tmp);
        }
        AtomicFiles.write(target, "after");
        assertEquals("after", Files.readString(target), "once the symlink is gone, saving works again");
        assertFalse(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aHardlinkAtTheTempPathFailsPromptlyAndStays() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path external = dir.resolve("external.txt");
        Files.writeString(external, "SENTINEL");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.createLink(tmp, external);
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(IOException.class, () -> AtomicFiles.write(target, "after")));
            assertTrue(Files.isSameFile(tmp, external), "the hardlink stays in place");
            assertArrayEquals("SENTINEL".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(external), "the external file stays untouched");
            assertArrayEquals("before".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(target), "the target stays untouched");
            assertFalse(Files.isSameFile(target, external), "the target is not linked to the external file");
        } finally {
            Files.deleteIfExists(tmp);
        }
        AtomicFiles.write(target, "after");
        assertEquals("after", Files.readString(target), "once the hardlink is gone, saving works again");
        assertArrayEquals("SENTINEL".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Files.readAllBytes(external), "the external file stays untouched");
        assertFalse(Files.isSameFile(target, external), "the target is not linked to the external file");
        assertFalse(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void aLeftoverTempFileWithUnknownLinkCountDoesNotBlockSaving() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.writeString(tmp, "leftover from a crashed write");

        AtomicFiles.write(target, "after".getBytes(java.nio.charset.StandardCharsets.UTF_8), path -> -1L);

        assertEquals("after", Files.readString(target), "a crashed write's leftover temp file is reused, not a permanent save failure");
        assertFalse(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS), "the temp file is moved onto the target");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void anUnknownLinkCountDoesNotTruncateAHardlinkedTempFile() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path external = dir.resolve("external.txt");
        Files.writeString(external, "SENTINEL");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.createLink(tmp, external);

        AtomicFiles.write(target, "after".getBytes(java.nio.charset.StandardCharsets.UTF_8), path -> -1L);

        assertEquals("after", Files.readString(target), "saving works again after the crashed write");
        assertArrayEquals("SENTINEL".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Files.readAllBytes(external), "the linked file stays untouched when the leftover temp name is unlinked");
        assertFalse(Files.isSameFile(target, external), "the target is not linked to the external file");
        assertFalse(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void aTempFileReportedWithSeveralLinksStillFails() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.writeString(tmp, "leftover from a crashed write");

        assertThrows(IOException.class, () ->
                AtomicFiles.write(target, "after".getBytes(java.nio.charset.StandardCharsets.UTF_8), path -> 2L));
        assertEquals("before", Files.readString(target), "the target stays untouched");
        assertTrue(Files.isRegularFile(tmp, LinkOption.NOFOLLOW_LINKS), "the refused temp file stays in place");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSymlinkAtTheTempPathWithUnknownLinkCountStillFails() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path external = dir.resolve("external.txt");
        Files.writeString(external, "SENTINEL");
        Path tmp = dir.resolve("shop.json.tmp");
        Files.createSymbolicLink(tmp, external);
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(IOException.class, () ->
                            AtomicFiles.write(target, "after".getBytes(java.nio.charset.StandardCharsets.UTF_8), path -> -1L)));
            assertTrue(Files.isSymbolicLink(tmp), "the symlink stays in place");
            assertArrayEquals("SENTINEL".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(external), "the external file stays untouched");
            assertEquals("before", Files.readString(target), "the target stays untouched");
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtTheTempPathWithUnknownLinkCountStillFailsPromptly() throws Exception {
        Path target = dir.resolve("shop.json");
        Files.writeString(target, "before");
        Path tmp = dir.resolve("shop.json.tmp");
        assertEquals(0, new ProcessBuilder("mkfifo", tmp.toString()).start().waitFor());
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(IOException.class, () ->
                            AtomicFiles.write(target, "after".getBytes(java.nio.charset.StandardCharsets.UTF_8), path -> -1L)));
            assertTrue(Files.exists(tmp, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(tmp, LinkOption.NOFOLLOW_LINKS));
            assertEquals("before", Files.readString(target), "the target stays untouched");
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Opening a fifo for reading would block forever, so a load must refuse it like a directory. */
    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAGuiPathIsBrokenAndStaysInPlace() throws Exception {
        Files.writeString(dir.resolve("good.json"), guiJson("good", ""));
        Path fifo = fifo(dir.resolve("evil.json"));
        try {
            GuiStore store = new GuiStore(dir, Logger.getLogger("test"));

            List<String> problems = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll());
            assertEquals(List.of("evil.json"), problems, "a fifo at a GUI path is reported like a directory");
            assertEquals(List.of("good"), store.ids(), "only the good GUI loads");
            assertFalse(store.has("evil"));
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
            assertEquals(problems, assertTimeoutPreemptively(Duration.ofSeconds(5), () -> store.loadAll()),
                    "a reload completes the same way");
        } finally {
            Files.deleteIfExists(fifo);
        }
        assertEquals(List.of(), new GuiStore(dir, Logger.getLogger("test")).loadAll(),
                "once the fifo is gone, loading is clean again");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aFifoAtAMetaPathStaysClosedAndStaysInPlace() throws Exception {
        Files.writeString(dir.resolve("good.meta.json"), "{\"schema\":1,\"open\":{\"mode\":\"all\"}}");
        Path fifo = fifo(dir.resolve("evil.meta.json"));
        try {
            GuiMetaStore meta = new GuiMetaStore(dir, Logger.getLogger("test"));

            assertEquals(List.of("evil.meta.json"),
                    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> meta.loadAll()));
            assertTrue(meta.isBroken("evil"));
            assertEquals(GuiAccess.ADMIN, meta.access("evil"), "a fifo access file fails closed, like a directory");
            assertEquals(GuiAccess.ALL, meta.access("good"), "the valid sibling still loads");
            assertTrue(Files.exists(fifo, LinkOption.NOFOLLOW_LINKS), "the fifo stays in place");
            assertFalse(Files.isRegularFile(fifo, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.deleteIfExists(fifo);
        }
    }

    private static Path fifo(Path path) throws Exception {
        assertEquals(0, new ProcessBuilder("mkfifo", path.toString()).start().waitFor());
        return path;
    }

    @Test
    void atomicWriteToParentlessPathRoundTrips() throws Exception {
        Path bare = Path.of("atomic-files-parentless-" + UUID.randomUUID() + ".json");
        Path tmp = bare.resolveSibling(bare.getFileName().toString() + ".tmp");
        try {
            AtomicFiles.write(bare, "parentless");
            assertEquals("parentless", Files.readString(bare));
            AtomicFiles.write(bare, "again".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertEquals("again", Files.readString(bare));
            assertFalse(Files.exists(tmp), "temp file must be moved away");
        } finally {
            Files.deleteIfExists(bare);
            Files.deleteIfExists(tmp);
        }
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }
}
