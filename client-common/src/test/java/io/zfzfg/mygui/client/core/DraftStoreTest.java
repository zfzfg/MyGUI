package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    void aDraftForAnotherGuiGivesNullAndStays() throws Exception {
        Files.writeString(temp.resolve("shop.json"), """
                {"schema":9,"id":"other","title":"Other","size":{"w":176,"h":120},"elements":[]}
                """);
        DraftStore store = new DraftStore(temp);
        assertNull(store.read("shop", null));
        assertNull(store.read("shop", gui("B")));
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
    void aFailedMoveRemovesTheTempFileAndKeepsTheDirectory() throws Exception {
        Path target = temp.resolve("shop.json");
        Files.createDirectory(target);
        Path child = target.resolve("keep.txt");
        Files.writeString(child, "keep");

        new DraftStore(temp).write(gui("A")); // never throws, also not when the move fails

        assertTrue(Files.isDirectory(target));
        assertEquals("keep", Files.readString(child));
        assertFalse(Files.exists(temp.resolve("shop.json.tmp")), "a failed move must not leave the temp file behind");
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

    @Test
    void aDamagedDraftRestoresAndStaysOneUndoableCheckpoint() throws Exception {
        Files.writeString(temp.resolve("shop.json"), """
                {"schema":9,"id":"shop","title":"Draft","size":{"w":176,"h":120},"refresh":9,
                 "background":{"color":"#FF000000"},
                 "elements":[null,
                   {"id":null,"type":"button","rect":{"x":0,"y":0,"w":10,"h":10},"text":"repaired"},
                   {"id":"buy","type":"button","rect":{"x":10,"y":10,"w":80,"h":20},"text":"Buy"}]}
                """);
        GuiDefinition current = gui("Current");
        current.size = new GuiDefinition.Size(200, 100);
        current.refresh = 5;
        current.elements.add(new Element("old", ElementType.BUTTON, new Rect(0, 0, 10, 10)));
        EditorState doc = new EditorState(current);

        doc.restoreDraft(null);
        assertFalse(doc.canUndo(), "no checkpoint for nothing");

        DraftStore store = new DraftStore(temp);
        GuiDefinition draft = store.read("shop", doc.gui());
        assertNotNull(draft);
        assertEquals(2, draft.elements.size(), "the null entry is gone");
        assertTrue(draft.elements.stream().noneMatch(e -> e == null));
        assertNotNull(draft.elements.getFirst().id, "the element without an id got one");

        doc.select("old", false);
        doc.restoreDraft(draft);
        assertEquals("Draft", doc.gui().title);
        assertEquals(176, doc.gui().size.w);
        assertEquals(Integer.valueOf(9), doc.gui().refresh);
        assertEquals(2, doc.gui().elements.size());
        assertTrue(doc.gui().elements.stream().noneMatch(e -> e == null));
        assertTrue(doc.selection().isEmpty());
        assertTrue(doc.selected().isEmpty());
        doc.select("buy", false);
        assertEquals(java.util.List.of("buy"), doc.selected().stream().map(e -> e.id).toList());
        assertEquals("buy", doc.elementAt(15, 15).id);

        assertTrue(doc.canUndo());
        doc.undo();
        assertEquals("Current", doc.gui().title);
        assertEquals(200, doc.gui().size.w);
        assertEquals(Integer.valueOf(5), doc.gui().refresh);
        assertEquals(java.util.List.of("old"), doc.gui().elements.stream().map(e -> e.id).toList());
        assertFalse(doc.canUndo(), "the restore was one checkpoint, not two");

        // A plugin's GUI keeps its size and refresh against the draft, too.
        doc.gui().editPolicy = new EditPolicy();
        doc.restoreDraft(store.read("shop", doc.gui()));
        assertEquals("Draft", doc.gui().title);
        assertEquals(200, doc.gui().size.w);
        assertEquals(Integer.valueOf(5), doc.gui().refresh);
        assertEquals(2, doc.gui().elements.size());
        assertTrue(doc.canUndo());
        doc.undo();
        assertFalse(doc.canUndo());
    }

    private static GuiDefinition gui(String title) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.title = title;
        return gui;
    }
}
