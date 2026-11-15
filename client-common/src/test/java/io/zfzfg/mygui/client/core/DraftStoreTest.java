package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.GuiDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Draft files survive a crash mid-write and never follow an id out of their directory. */
class DraftStoreTest {
    @TempDir
    Path temp;

    @Test
    void aDraftThatDiffersComesBack() {
        DraftStore store = new DraftStore(temp);
        store.write(gui("A"));
        GuiDefinition read = store.read("shop", gui("B"));
        assertEquals("A", read.title);
    }

    @Test
    void aDraftEqualToTheCurrentGuiIsDeleted() {
        DraftStore store = new DraftStore(temp);
        store.write(gui("A"));
        assertNull(store.read("shop", gui("A")));
        assertFalse(Files.exists(temp.resolve("shop.json")));
    }

    @Test
    void aBrokenFileGivesNullAndStays() throws Exception {
        Files.writeString(temp.resolve("shop.json"), "{not json");
        assertNull(new DraftStore(temp).read("shop", null));
        assertTrue(Files.exists(temp.resolve("shop.json")));
    }

    @Test
    void anInvalidIdTouchesNothing() throws Exception {
        DraftStore store = new DraftStore(temp);
        GuiDefinition evil = new GuiDefinition();
        evil.id = "../evil";
        evil.title = "no";
        store.write(evil);
        try (var files = Files.list(temp)) {
            assertEquals(0, files.count());
        }
        assertFalse(Files.exists(temp.getParent().resolve("evil.json")));
        assertNull(store.read("../evil", null));
    }

    @Test
    void writeLeavesNoTemporaryFile() throws Exception {
        new DraftStore(temp).write(gui("A"));
        try (var files = Files.list(temp)) {
            assertEquals(java.util.List.of(temp.resolve("shop.json")), files.toList());
        }
    }

    @Test
    void deleteRemovesTheDraft() {
        DraftStore store = new DraftStore(temp);
        store.write(gui("A"));
        store.delete("shop");
        assertNull(store.read("shop", null));
    }

    /** The six cases above leave the failure paths uncovered, which drops the module under its line floor. */
    @Test
    void aNullGuiAnInvalidDeleteAndABlockedDirectoryStayQuiet() throws Exception {
        DraftStore store = new DraftStore(temp);
        store.write(null);
        store.delete("../evil");
        store.write(gui("A"));
        assertEquals("A", store.read("shop", null).title);

        Path blocked = temp.resolve("not-a-directory");
        Files.writeString(blocked, "x");
        new DraftStore(blocked).write(gui("A"));
        assertTrue(Files.isRegularFile(blocked));
        assertFalse(Files.exists(blocked.resolve("shop.json")));

        Path occupied = temp.resolve("nested.json");
        Files.createDirectories(occupied);
        Files.writeString(occupied.resolve("child"), "x");
        store.delete("nested");
        assertTrue(Files.exists(occupied.resolve("child")));
    }

    private static GuiDefinition gui(String title) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.title = title;
        return gui;
    }
}
