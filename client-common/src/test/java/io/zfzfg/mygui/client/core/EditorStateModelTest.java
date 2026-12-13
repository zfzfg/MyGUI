package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.FuzzGui;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Random editing sessions, driven the way the screens do it: checkpoint, change, revalidate. */
class EditorStateModelTest {
    private static final int STEPS = 60;

    private static GuiDefinition start() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "model";
        gui.size = new GuiDefinition.Size(300, 200);
        return gui;
    }

    private static String randomId(EditorState doc, Random random) {
        List<Element> elements = doc.gui().elements;
        return elements.isEmpty() ? "none" : elements.get(random.nextInt(elements.size())).id;
    }

    /** One random user action. The name is for the failure message. */
    private static String step(EditorState doc, Random random) {
        ElementType[] types = ElementType.values();
        switch (random.nextInt(19)) {
            case 0, 1, 2 -> {
                if (doc.canAdd()) doc.add(types[random.nextInt(types.length)], random.nextInt(320), random.nextInt(220), "Text");
                return "add";
            }
            case 3 -> {
                if (!doc.gui().elements.isEmpty()) doc.select(randomId(doc, random), random.nextBoolean());
                return "select";
            }
            case 4 -> {
                doc.selectAll();
                return "selectAll";
            }
            case 5 -> {
                doc.deleteSelected();
                return "delete";
            }
            case 6 -> {
                doc.duplicateSelected();
                return "duplicate";
            }
            case 7 -> {
                doc.copy();
                doc.paste();
                return "copyPaste";
            }
            case 8 -> {
                doc.moveSelected(random.nextInt(800) - 400, random.nextInt(800) - 400);
                return "move";
            }
            case 9 -> {
                doc.reorderSelected(random.nextBoolean() ? 1 : -1);
                return "reorder";
            }
            case 10 -> {
                doc.reorderToEdge(random.nextBoolean());
                return "reorderToEdge";
            }
            case 11 -> {
                doc.moveToIndex(randomId(doc, random), random.nextInt(40) - 5);
                return "moveToIndex";
            }
            case 12 -> {
                doc.align(random.nextInt(6));
                return "align";
            }
            case 13 -> {
                doc.distribute(random.nextBoolean());
                return "distribute";
            }
            case 14 -> {
                doc.copyStyle();
                if (!doc.gui().elements.isEmpty()) doc.select(randomId(doc, random), false);
                doc.pasteStyle();
                return "style";
            }
            case 15 -> {
                if (random.nextBoolean()) doc.groupSelected();
                else doc.ungroupSelected();
                return "group";
            }
            case 16 -> {
                doc.resizeGui(Limits.MIN_GUI_SIZE + random.nextInt(600), Limits.MIN_GUI_SIZE + random.nextInt(400));
                return "resize";
            }
            case 17 -> {
                doc.gui().find(randomId(doc, random)).ifPresent(e -> doc.rename(e, "r" + random.nextInt(50)));
                return "rename";
            }
            default -> {
                var element = doc.gui().find(randomId(doc, random));
                var scroll = doc.gui().elements.stream().filter(e -> e.type == ElementType.SCROLL).findFirst();
                if (element.isPresent() && element.get().type != ElementType.SCROLL && scroll.isPresent())
                    doc.setScrollParent(element.get(), random.nextBoolean() ? scroll.get().id : null);
                return "parent";
            }
        }
    }

    private static void assertSound(EditorState doc, String hint) {
        GuiDefinition gui = doc.gui();
        Set<String> ids = new HashSet<>();
        for (Element element : gui.elements) {
            assertNotNull(element, hint);
            assertTrue(ids.add(element.id), hint + ": duplicate id " + element.id);
        }
        assertTrue(ids.containsAll(doc.selection()), hint + ": selection " + doc.selection() + " of " + ids);
        assertTrue(gui.elements.size() <= Limits.MAX_ELEMENTS, hint);
        assertEquals(List.of(), GuiValidator.validate(gui, null, null), hint);
        assertDoesNotThrow(() -> GuiCodec.fromJson(GuiCodec.toJson(gui)), hint);
    }

    @Test
    void everyStepKeepsTheDocumentValid() {
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            EditorState doc = new EditorState(start());
            List<String> done = new ArrayList<>();
            for (int i = 0; i < STEPS; i++) {
                doc.checkpoint();
                done.add(step(doc, random));
                doc.revalidate();
                assertSound(doc, "seed " + seed + " " + done);
            }
        }
    }

    @Test
    void undoWalksBackExactlyAndRedoForward() {
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            EditorState doc = new EditorState(start());
            List<String> states = new ArrayList<>();
            List<String> done = new ArrayList<>();
            states.add(GuiCodec.toJson(doc.gui()));
            for (int i = 0; i < STEPS; i++) {
                doc.checkpoint();
                done.add(step(doc, random));
                doc.revalidate();
                states.add(GuiCodec.toJson(doc.gui()));
            }
            String hint = "seed " + seed + " " + done;
            for (int i = STEPS - 1; i >= 0; i--) {
                assertTrue(doc.canUndo(), hint);
                doc.undo();
                assertEquals(states.get(i), GuiCodec.toJson(doc.gui()), hint + " undo to " + i);
                assertSound(doc, hint);
            }
            assertFalse(doc.canUndo(), hint);
            for (int i = 1; i <= STEPS; i++) {
                assertTrue(doc.canRedo(), hint);
                doc.redo();
                assertEquals(states.get(i), GuiCodec.toJson(doc.gui()), hint + " redo to " + i);
            }
            assertFalse(doc.canRedo(), hint);
        }
    }

    @Test
    void aNewChangeAfterUndoDropsTheRedoBranch() {
        EditorState doc = new EditorState(start());
        doc.checkpoint();
        doc.add(ElementType.PANEL, 10, 10, null);
        doc.undo();
        assertTrue(doc.canRedo());
        doc.checkpoint();
        doc.add(ElementType.LABEL, 10, 10, "x");
        assertFalse(doc.canRedo());
    }

    @Test
    void aNoChangeCheckpointAfterUndoKeepsTheRedoBranch() {
        EditorState doc = new EditorState(start());
        doc.checkpoint();
        doc.add(ElementType.PANEL, 10, 10, null);
        doc.undo();
        assertTrue(doc.canRedo());
        doc.checkpoint();
        assertTrue(doc.dropCheckpointIfUnchanged());
        assertTrue(doc.canRedo());
        doc.redo();
        assertEquals(1, doc.gui().elements.size());
        assertEquals(ElementType.PANEL, doc.gui().elements.getFirst().type);
    }

    @Test
    void anEditRunBackAtItsStartValueRestoresTheRedoBranch() {
        EditorState doc = new EditorState(start());
        doc.checkpoint();
        doc.add(ElementType.PANEL, 10, 10, null);
        doc.undo();
        assertTrue(doc.canRedo());

        // EditorScreen.edit() checkpoints once per field run, then drops after every
        // keystroke: the first keystroke already differs from the checkpoint, and
        // deleting back to the start value must still restore the redo branch.
        doc.checkpoint();
        doc.gui().title = "X";
        assertFalse(doc.dropCheckpointIfUnchanged());
        assertFalse(doc.canRedo());
        doc.gui().title = "";
        assertTrue(doc.dropCheckpointIfUnchanged());
        assertTrue(doc.canRedo());
        doc.redo();
        assertEquals(1, doc.gui().elements.size());
        assertEquals(ElementType.PANEL, doc.gui().elements.getFirst().type);

        // A run that ends changed discards the branch for good: the next checkpoint
        // supersedes it, so dropping that one unchanged must not resurrect it.
        doc.undo();
        assertTrue(doc.canRedo());
        doc.checkpoint();
        doc.gui().title = "Y";
        assertFalse(doc.dropCheckpointIfUnchanged());
        assertFalse(doc.canRedo());
        doc.checkpoint();
        assertTrue(doc.dropCheckpointIfUnchanged());
        assertFalse(doc.canRedo());
        assertEquals("Y", doc.gui().title);
    }

    @Test
    void historyIsBoundedAndKeepsTheNewestSteps() {
        EditorState doc = new EditorState(start());
        for (int i = 0; i < 150; i++) {
            doc.checkpoint();
            doc.gui().title = "t" + i;
        }
        int undone = 0;
        while (doc.canUndo()) {
            doc.undo();
            undone++;
        }
        assertEquals(100, undone);
        assertEquals("t49", doc.gui().title);
    }

    @Test
    void dirtyFollowsTheSavedState() {
        EditorState doc = new EditorState(start());
        assertFalse(doc.isDirty());
        doc.checkpoint();
        doc.add(ElementType.PANEL, 10, 10, null);
        assertTrue(doc.isDirty());
        doc.undo();
        assertFalse(doc.isDirty(), "back at the saved state");
        doc.redo();
        doc.markSaved();
        assertFalse(doc.isDirty());
        doc.markUnsaved();
        assertTrue(doc.isDirty());
    }

    @Test
    void anEditAfterTheSentSnapshotStaysDirty() {
        EditorState doc = new EditorState(start());
        doc.checkpoint();
        doc.add(ElementType.PANEL, 10, 10, null);
        // What save() uploads before the acknowledgement comes back
        String sentSnapshot = GuiCodec.toJson(doc.gui());
        // An edit made while the upload is in flight
        doc.checkpoint();
        doc.add(ElementType.LABEL, 30, 30, "late");
        assertTrue(doc.isDirty());
        doc.markSaved(sentSnapshot);
        assertTrue(doc.isDirty(), "the in-flight edit is not part of the saved snapshot");
        doc.undo();
        assertFalse(doc.isDirty(), "back at the sent snapshot");
    }

    @Test
    void addStopsAtTheElementLimit() {
        EditorState doc = new EditorState(start());
        for (int i = 0; i < Limits.MAX_ELEMENTS; i++) doc.add(ElementType.PANEL, 5, 5, null);
        assertEquals(Limits.MAX_ELEMENTS, doc.gui().elements.size());
        assertFalse(doc.canAdd());
        doc.selectAll();
        doc.duplicateSelected();
        doc.copy();
        doc.paste();
        assertEquals(Limits.MAX_ELEMENTS, doc.gui().elements.size(), "paste must not pass the limit");
    }

    @Test
    void aPasteThatAddsNothingKeepsTheSelection() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "model";
        gui.size = new GuiDefinition.Size(300, 200);
        gui.elements.add(new Element("zone", ElementType.PANEL, new Rect(100, 100, 100, 80)));
        gui.elements.add(new Element("outside_a", ElementType.BUTTON, new Rect(0, 0, 40, 12)));
        gui.elements.add(new Element("outside_b", ElementType.BUTTON, new Rect(0, 20, 40, 12)));
        EditPolicy policy = new EditPolicy();
        policy.zones.add("zone");
        gui.editPolicy = policy;
        EditorState doc = new EditorState(gui);

        doc.select("outside_a", false);
        doc.select("outside_b", true);
        doc.copy();
        doc.select("zone", false);
        assertEquals(2, doc.paste(), "both copies land outside every zone");
        assertEquals(Set.of("zone"), doc.selection(), "nothing was added, so the selection stays");
        assertEquals(3, doc.gui().elements.size());

        // One copy outside, one inside: the added copy alone is selected.
        Element outside = new Element("outside_c", ElementType.BUTTON, new Rect(0, 40, 40, 12));
        Element inside = new Element("inside", ElementType.BUTTON, new Rect(120, 120, 40, 12));
        assertEquals(1, doc.insert(List.of(outside, inside)));
        assertEquals(Set.of("custom_inside_1"), doc.selection(), "a paste that adds a copy selects exactly that copy");
        assertEquals(4, doc.gui().elements.size());
    }

    @Test
    void aPasteAtTheElementLimitKeepsTheSelection() {
        EditorState doc = new EditorState(start());
        for (int i = 0; i < Limits.MAX_ELEMENTS; i++) doc.add(ElementType.PANEL, 5, 5, null);
        String kept = doc.gui().elements.get(1).id;
        doc.select(doc.gui().elements.getFirst().id, false);
        doc.copy();
        doc.select(kept, false);
        assertEquals(0, doc.paste());
        assertEquals(Set.of(kept), doc.selection(), "nothing was added, so the selection stays");
        assertEquals(Limits.MAX_ELEMENTS, doc.gui().elements.size());
    }

    @Test
    void aReaddedElementDoesNotInheritLockOrHideFromItsDeletedPredecessor() {
        EditorState doc = new EditorState(start());
        Element button = doc.add(ElementType.BUTTON, 50, 50, "Buy");
        assertEquals("button_1", button.id);
        doc.toggleLocked(button.id);
        doc.toggleHidden(button.id);
        assertTrue(doc.isLocked("button_1"));
        assertTrue(doc.isHidden("button_1"));
        assertFalse(doc.isPickable("button_1"));

        // The layer list selects a locked, hidden element by id on a double-click
        doc.select("button_1", false);
        doc.checkpoint();
        doc.deleteSelected();
        assertTrue(doc.gui().elements.isEmpty());

        // The lowest free number is reused, but the lock and hide marks must not come with it
        Element fresh = doc.add(ElementType.BUTTON, 50, 50, "Buy again");
        assertEquals("button_1", fresh.id);
        assertFalse(doc.isLocked(fresh.id), "the new button must not start out locked");
        assertFalse(doc.isHidden(fresh.id), "the new button must not start out hidden");
        assertTrue(doc.isPickable(fresh.id), "the new button must be pickable at once");
    }

    /** A file edited by hand opens in the editor with its problems marked. It must not take the screen down. */
    @Test
    void aDamagedGuiCanBeOpenedAndWorkedOn() {
        FuzzGui.everySingleDamage(FuzzGui.RICH, json -> {
            GuiDefinition gui;
            try {
                gui = GuiCodec.fromJson(json);
            } catch (GuiCodec.CodecException expected) {
                return;
            }
            try {
                // What the server sends: leaving null fields out of the JSON brings the defaults back
                EditorState doc = new EditorState(GuiCodec.fromTree(GuiCodec.toTree(gui)));
                doc.issueCount();
                doc.elementAt(10, 10);
                doc.selectAll();
                doc.checkpoint();
                doc.moveSelected(1, 1);
                doc.copy();
                doc.paste();
                doc.align(0);
                doc.deleteSelected();
                doc.undo();
                doc.redo();
                doc.contentBottom();
            } catch (GuiCodec.CodecException | RuntimeException e) {
                throw new AssertionError(json, e);
            }
        });
    }

    /**
     * The import path keeps explicit JSON nulls, unlike a round trip through a tree.
     * They must become the model defaults instead of crashing the editor.
     */
    @Test
    void explicitNullsFromJsonAreNormalizedOnLoad() throws Exception {
        GuiDefinition noElements = GuiCodec.fromJson(
                "{\"schema\":9,\"id\":\"broken\",\"size\":null,\"elements\":null}");
        EditorState empty = assertDoesNotThrow(() -> new EditorState(noElements));
        assertNotNull(empty.gui().elements);
        assertTrue(empty.gui().elements.isEmpty());
        assertNotNull(empty.gui().size);
        assertEquals(176, empty.gui().size.w);
        assertEquals(120, empty.gui().size.h);
        assertDoesNotThrow(() -> {
            empty.revalidate();
            empty.elementAt(10, 10);
            empty.selectAll();
            empty.checkpoint();
            empty.moveSelected(1, 1);
            empty.contentBottom();
        });

        GuiDefinition nullRectAndType = GuiCodec.fromJson(
                "{\"schema\":9,\"id\":\"broken\",\"size\":null,\"elements\":["
                        + "{\"id\":\"a\",\"type\":null,\"rect\":null,\"text\":\"hi\"}]}");
        EditorState doc = assertDoesNotThrow(() -> new EditorState(nullRectAndType));
        assertNotNull(doc.gui().size);
        assertEquals(176, doc.gui().size.w);
        assertEquals(120, doc.gui().size.h);
        Element element = doc.gui().elements.getFirst();
        assertEquals(ElementType.BUTTON, element.type);
        assertNotNull(element.rect);
        assertDoesNotThrow(() -> {
            doc.revalidate();
            doc.elementAt(10, 10);
            doc.selectAll();
            doc.checkpoint();
            doc.moveSelected(1, 1);
            doc.contentBottom();
        });
        assertEquals(Set.of("a"), doc.selection());

        GuiDefinition nullEditableAndActionType = GuiCodec.fromJson(
                "{\"schema\":9,\"id\":\"broken\",\"elements\":["
                        + "{\"id\":\"buy\",\"type\":\"button\",\"rect\":{\"x\":10,\"y\":10,\"w\":80,\"h\":20},"
                        + "\"playerEditable\":null,\"action\":{\"type\":null,\"command\":\"say hi\"}}]}");
        EditorState imported = assertDoesNotThrow(() -> new EditorState(nullEditableAndActionType));
        Element buy = imported.gui().elements.getFirst();
        assertNotNull(buy.playerEditable);
        assertTrue(buy.playerEditable.isEmpty());
        assertDoesNotThrow(() -> buy.playerEditable.contains("style.color"), "the inspector reads the list");
        assertNotNull(buy.action);
        assertEquals(io.zfzfg.mygui.common.model.ActionType.CLOSE, buy.action.type);
        assertDoesNotThrow(() -> buy.action.type.name().toLowerCase(java.util.Locale.ROOT),
                "the preview click path reads the action type");
    }

    /**
     * An explicit JSON null background must take the plain defaults on load, like an absent one.
     * Otherwise the inspector's plain() assignment on first draw marks the GUI changed.
     */
    @Test
    void aNullBackgroundIsNormalizedOnLoadWithoutInventingAChange() throws Exception {
        GuiDefinition gui = GuiCodec.fromJson(
                "{\"schema\":9,\"id\":\"broken\",\"background\":null,\"elements\":[]}");
        assertNull(gui.background, "the import path keeps the explicit null");

        EditorState doc = new EditorState(gui);
        assertNotNull(doc.gui().background);
        assertEquals(GuiDefinition.Background.DEFAULT_COLOR, doc.gui().background.color);
        assertEquals(GuiDefinition.Background.DEFAULT_BORDER, doc.gui().background.border);
        assertNull(doc.gui().background.color2);
        assertNull(doc.gui().background.texture);
        assertNull(doc.gui().background.skin);
        assertFalse(doc.isDirty(), "loading must not mark the GUI changed");

        // The inspector step at EditorScreen: when the background group opens unlocked and the
        // background is still null, it assigns plain() before drawing the colour fields.
        doc.gui().background = GuiDefinition.Background.plain();
        assertFalse(doc.isDirty(), "the inspector must not invent a change nobody made");

        // A recovered draft goes through the same cleanup, so its null background is plain too.
        GuiDefinition draft = GuiCodec.fromJson(
                "{\"schema\":9,\"id\":\"broken\",\"background\":null,\"elements\":[]}");
        doc.restoreDraft(draft);
        assertNotNull(doc.gui().background);
        assertEquals(GuiDefinition.Background.DEFAULT_COLOR, doc.gui().background.color);
        assertFalse(doc.isDirty(), "restoring an unchanged draft must not invent a change");
    }

    @Test
    void duplicateIdsGetFreshIdsOnLoadAndEachElementIsSelectableAlone() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "dup";
        gui.size = new GuiDefinition.Size(300, 200);
        Element first = new Element("btn", ElementType.BUTTON, new Rect(0, 0, 80, 20));
        first.text = "First";
        Element second = new Element("btn", ElementType.BUTTON, new Rect(0, 30, 80, 20));
        second.text = "Second";
        Element third = new Element("btn", ElementType.BUTTON, new Rect(0, 60, 80, 20));
        third.text = "Third";
        Element existingSuffix = new Element("btn_1", ElementType.BUTTON, new Rect(0, 90, 80, 20));
        existingSuffix.text = "Existing";
        gui.elements.addAll(List.of(first, second, third, existingSuffix));

        EditorState doc = new EditorState(gui);

        assertEquals("btn", first.id, "the first element keeps its id, so references to it still resolve");
        assertEquals("btn_2", second.id, "the fresh id must not steal btn_1 from the element that already has it");
        assertEquals("btn_3", third.id);
        assertEquals("btn_1", existingSuffix.id);
        assertEquals(4, new HashSet<>(doc.gui().elements.stream().map(e -> e.id).toList()).size());

        doc.select(second.id, false);
        assertEquals(List.of(second), doc.selected());
        assertSame(second, doc.primary());

        doc.select(first.id, false);
        assertEquals(List.of(first), doc.selected());
        assertSame(first, doc.primary());

        assertTrue(doc.rename(second, "btn_second"), "the second element can be renamed on its own");
        assertEquals("btn", first.id);
        assertEquals("btn_second", second.id);

        // A restored draft goes through the same cleanup as a loaded GUI.
        GuiDefinition draft = new GuiDefinition();
        draft.id = "dup";
        draft.size = new GuiDefinition.Size(300, 200);
        Element draftFirst = new Element("btn", ElementType.BUTTON, new Rect(0, 0, 80, 20));
        Element draftSecond = new Element("btn", ElementType.BUTTON, new Rect(0, 30, 80, 20));
        draft.elements.addAll(List.of(draftFirst, draftSecond));
        doc.restoreDraft(draft);
        assertEquals("btn", draftFirst.id);
        assertEquals("btn_1", draftSecond.id);
        doc.select(draftSecond.id, false);
        assertEquals(List.of(draftSecond), doc.selected());
        assertSame(draftSecond, doc.primary());
    }

    @Test
    void renamingAFieldUpdatesEverythingThatReadsIt() {
        io.zfzfg.mygui.common.model.GuiDefinition g = new io.zfzfg.mygui.common.model.GuiDefinition();
        g.id = "g";
        var field = new io.zfzfg.mygui.common.model.Element("amount", io.zfzfg.mygui.common.model.ElementType.SLIDER, new io.zfzfg.mygui.common.model.Rect(0, 0, 10, 10));
        var button = new io.zfzfg.mygui.common.model.Element("b", io.zfzfg.mygui.common.model.ElementType.BUTTON, new io.zfzfg.mygui.common.model.Rect(0, 20, 10, 10));
        button.text = "Buy {input.amount} of {input.other}";
        button.tooltip = "{input.amount}";
        button.action = new io.zfzfg.mygui.common.model.Action(io.zfzfg.mygui.common.model.ActionType.RUN_PLAYER, null);
        button.action.command = "give {input.amount}";
        button.action.more = new java.util.ArrayList<>(java.util.List.of("say {input.amount}"));
        button.action.confirm = "{input.amount}?";
        button.action.confirmYes = "Buy {input.amount}";
        button.action.confirmNo = "Keep {input.amount}";
        button.action.feedback = "{input.amount}!";
        g.elements.add(field);
        g.elements.add(button);
        EditorState doc = new EditorState(g);

        assertTrue(doc.rename(field, "count"));

        assertEquals("Buy {input.count} of {input.other}", button.text);
        assertEquals("{input.count}", button.tooltip);
        assertEquals("give {input.count}", button.action.command);
        assertEquals("say {input.count}", button.action.more.getFirst());
        assertEquals("{input.count}?", button.action.confirm);
        assertEquals("Buy {input.count}", button.action.confirmYes);
        assertEquals("Keep {input.count}", button.action.confirmNo);
        assertEquals("{input.count}!", button.action.feedback);
    }

    @Test
    void stackMembershipFollowsRenamePasteAndDelete() {
        io.zfzfg.mygui.common.model.GuiDefinition g = new io.zfzfg.mygui.common.model.GuiDefinition();
        g.id = "g";
        var box = new io.zfzfg.mygui.common.model.Element("box", io.zfzfg.mygui.common.model.ElementType.PANEL, new io.zfzfg.mygui.common.model.Rect(0, 0, 80, 40));
        box.stack = new io.zfzfg.mygui.common.model.Element.StackConfig();
        var member = new io.zfzfg.mygui.common.model.Element("a", io.zfzfg.mygui.common.model.ElementType.LABEL, new io.zfzfg.mygui.common.model.Rect(0, 0, 20, 10));
        member.stackIn = "box";
        member.text = "A";
        g.elements.add(box);
        g.elements.add(member);
        EditorState doc = new EditorState(g);

        assertTrue(doc.rename(box, "crate"));
        assertEquals("crate", member.stackIn);

        doc.select("a", false);
        doc.copy();
        doc.paste();
        io.zfzfg.mygui.common.model.Element alone = doc.gui().elements.getLast();
        assertEquals("crate", alone.stackIn, "a member copied on its own stays in the same stack");

        doc.select("crate", false);
        doc.select("a", true);
        doc.copy();
        doc.paste();
        io.zfzfg.mygui.common.model.Element copiedBox = doc.gui().find("crate_1").orElseThrow();
        io.zfzfg.mygui.common.model.Element copiedMember = doc.selected().stream()
                .filter(e -> "crate_1".equals(e.stackIn)).findFirst().orElseThrow();
        assertNotEquals("crate", copiedMember.stackIn);
        assertEquals(copiedBox.id, copiedMember.stackIn);

        doc.select("crate", false);
        doc.deleteSelected();
        assertNull(member.stackIn, "deleting the stack must not leave its id behind");
        assertTrue(doc.issuesOf("a").stream().noneMatch(i -> "mygui.validation.stack_target".equals(i.key())));
    }

    @Test
    void theFormatDecidesWhichLimitsAFieldHas() {
        io.zfzfg.mygui.common.model.GuiDefinition g = new io.zfzfg.mygui.common.model.GuiDefinition();
        g.id = "g";
        var field = new io.zfzfg.mygui.common.model.Element("f", io.zfzfg.mygui.common.model.ElementType.TEXT_INPUT, new io.zfzfg.mygui.common.model.Rect(0, 0, 10, 10));
        field.maxLength = 5;
        g.elements.add(field);
        EditorState doc = new EditorState(g);

        doc.setInputType(field, io.zfzfg.mygui.common.InputRules.INTEGER);
        assertEquals("integer", field.inputType);
        assertNotNull(field.min);
        assertNotNull(field.max);
        assertNull(field.maxLength);
        assertTrue(doc.issuesOf("f").isEmpty(), "a new number field is valid right away");

        field.persist = true;
        doc.setInputType(field, io.zfzfg.mygui.common.InputRules.PLAYER);
        assertNull(field.min);
        assertNull(field.persist);

        doc.setInputType(field, io.zfzfg.mygui.common.InputRules.TEXT);
        assertNull(field.inputType);
    }
}
