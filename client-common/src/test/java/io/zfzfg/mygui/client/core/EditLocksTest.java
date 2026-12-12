package io.zfzfg.mygui.client.core;

import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.ProvidedGuiMerge;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** A plugin's GUI in the editor: what the state refuses, and that what it allows is what the server accepts. */
class EditLocksTest {
    private static Element element(String id, ElementType type, int x, int y, int w, int h) {
        return new Element(id, type, new Rect(x, y, w, h));
    }

    /** {@code free} may be moved and styled, {@code locked} nothing, {@code zone} takes new elements. */
    private static GuiDefinition base() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "demo-page";
        gui.size = new GuiDefinition.Size(300, 200);
        gui.elements.add(element("zone", ElementType.PANEL, 100, 100, 100, 80));
        gui.elements.add(element("free", ElementType.BUTTON, 0, 0, 40, 12));
        gui.elements.add(element("locked", ElementType.BUTTON, 0, 20, 40, 12));
        Element list = element("rows", ElementType.SCROLL, 120, 110, 60, 40);
        list.list = new Element.ListConfig("online_players", 5, 16);
        gui.elements.add(list);
        EditPolicy policy = new EditPolicy();
        policy.gui.add(EditPolicy.TITLE);
        policy.elements.put("free", List.of(EditPolicy.LAYOUT, EditPolicy.STYLE));
        policy.zones.add("zone");
        gui.editPolicy = policy;
        return gui;
    }

    private static EditorState doc() {
        return new EditorState(base());
    }

    private static int[] rect(EditorState doc, String id) {
        Rect r = doc.gui().find(id).orElseThrow().rect;
        return new int[]{r.x, r.y, r.w, r.h};
    }

    @Test
    void aNormalGuiHasNoLocks() {
        GuiDefinition gui = base();
        gui.editPolicy = null;
        Element e = gui.find("locked").orElseThrow();
        assertTrue(EditLocks.allows(gui, e, EditPolicy.TEXT));
        assertTrue(EditLocks.functionEditable(gui, e));
        assertTrue(EditLocks.guiAllows(gui, EditPolicy.BACKGROUND));
        assertTrue(EditLocks.guiFunctionEditable(gui));
        assertTrue(EditLocks.zones(gui).isEmpty());
        assertFalse(EditLocks.isPluginGui(gui));
        EditorState doc = new EditorState(gui);
        assertEquals("button_1", doc.add(ElementType.BUTTON, 5, 5, "x").id, "no prefix, no zone needed");
    }

    @Test
    void groupsFollowThePolicyAndFunctionsStayLocked() {
        GuiDefinition gui = base();
        Element free = gui.find("free").orElseThrow(), custom = element("custom_a", ElementType.LABEL, 0, 0, 1, 1);
        assertTrue(EditLocks.isPluginGui(gui));
        assertTrue(EditLocks.allows(gui, free, EditPolicy.LAYOUT));
        assertFalse(EditLocks.allows(gui, free, EditPolicy.TEXT));
        assertFalse(EditLocks.functionEditable(gui, free), "a released layout doesn't release the function");
        assertTrue(EditLocks.allows(gui, custom, EditPolicy.TEXT));
        assertTrue(EditLocks.functionEditable(gui, custom));
        assertTrue(EditLocks.guiAllows(gui, EditPolicy.TITLE));
        assertFalse(EditLocks.guiAllows(gui, EditPolicy.BACKGROUND));
        assertFalse(EditLocks.guiFunctionEditable(gui));
    }

    @Test
    void moveAlignAndDistributeSkipLockedMembers() {
        EditorState doc = doc();
        doc.select("free", false);
        doc.select("locked", true);
        assertEquals(List.of("locked"), doc.blockedBy(EditPolicy.LAYOUT).stream().map(e -> e.id).toList());
        doc.moveSelected(5, 5);
        assertArrayEquals(new int[]{5, 5, 40, 12}, rect(doc, "free"));
        assertArrayEquals(new int[]{0, 20, 40, 12}, rect(doc, "locked"));
        doc.align(2);
        assertArrayEquals(new int[]{0, 20, 40, 12}, rect(doc, "locked"));
        doc.select("zone", true);
        doc.distribute(false);
        assertArrayEquals(new int[]{100, 100, 100, 80}, rect(doc, "zone"));
        assertArrayEquals(new int[]{0, 20, 40, 12}, rect(doc, "locked"));
    }

    @Test
    void deleteDuplicateAndReorderLeaveThePluginsElements() {
        EditorState doc = doc();
        List<String> order = doc.gui().elements.stream().map(e -> e.id).toList();
        doc.selectAll();
        assertEquals(4, doc.blockedStructure().size());
        doc.deleteSelected();
        assertEquals(0, doc.duplicateSelected());
        doc.reorderSelected(1);
        doc.reorderSelected(-1);
        doc.reorderToEdge(true);
        doc.moveToIndex("free", 0);
        assertEquals(order, doc.gui().elements.stream().map(e -> e.id).toList());
    }

    @Test
    void anOwnElementCanBeDeletedAndReorderedAndKeepsThePluginsOrder() {
        EditorState doc = doc();
        Element own = doc.add(ElementType.LABEL, 150, 170, "x");
        doc.reorderToEdge(false);
        assertEquals(own, doc.gui().elements.getFirst());
        doc.select(own.id, false);
        doc.reorderSelected(1);
        assertEquals(own, doc.gui().elements.get(1));
        doc.moveToIndex(own.id, 4);
        assertEquals(own, doc.gui().elements.getLast());
        assertTrue(ProvidedGuiMerge.violations(base(), base().editPolicy, doc.gui()).isEmpty());
        doc.select(own.id, false);
        doc.deleteSelected();
        assertTrue(doc.gui().find(own.id).isEmpty());
    }

    @Test
    void addingNeedsAZoneAndGivesThePrefix() {
        EditorState doc = doc();
        assertNull(doc.add(ElementType.BUTTON, 10, 10, "x"), "outside every zone");
        assertEquals(4, doc.gui().elements.size());
        Element own = doc.add(ElementType.BUTTON, 110, 110, "x");
        assertTrue(own.id.startsWith(EditPolicy.CUSTOM_PREFIX));
        assertTrue(EditLocks.inside(new Rect(100, 100, 100, 80), own.rect), "nudged into the zone");
        assertArrayEquals(new int[]{150, 140}, doc.defaultDropPoint());
    }

    @Test
    void aPluginsListTakesNoNewRow() {
        EditorState doc = doc();
        assertNull(doc.add(ElementType.LABEL, 150, 130, "x").parent, "the plugin's row template stays");
        Element ownList = doc.add(ElementType.SCROLL, 120, 165, null);
        ownList.list = new Element.ListConfig("online_players", 5, 16);
        assertTrue(doc.mayParent(ownList));
        assertFalse(doc.mayParent(doc.gui().find("rows").orElseThrow()));
    }

    @Test
    void pastingOutsideAZoneIsCountedAndInsideGetsThePrefix() {
        EditorState doc = doc();
        doc.select("locked", false);
        doc.copy();
        assertEquals(1, doc.paste());
        assertEquals(4, doc.gui().elements.size());

        Element inZone = element("thing_3", ElementType.BUTTON, 160, 160, 40, 12);
        inZone.hidden = true;
        inZone.parent = "rows";
        assertEquals(0, doc.insert(List.of(inZone)));
        Element pasted = doc.selected().getFirst();
        assertEquals("custom_thing_1", pasted.id);
        assertNull(pasted.hidden);
        assertNull(pasted.parent, "not into the plugin's list");
        assertTrue(EditLocks.inside(new Rect(100, 100, 100, 80), pasted.rect));
    }

    @Test
    void duplicatingAnOwnElementKeepsASingleCustomPrefix() {
        EditorState doc = doc();
        Element own = doc.add(ElementType.BUTTON, 120, 120, "x");
        assertEquals("custom_button_1", own.id, "a newly added element still gets the prefix");

        doc.select(own.id, false);
        assertEquals(0, doc.duplicateSelected());
        Element copy = doc.selected().getFirst();
        assertEquals("custom_button_2", copy.id);

        doc.select(copy.id, false);
        assertEquals(0, doc.duplicateSelected());
        Element copyOfCopy = doc.selected().getFirst();
        assertEquals("custom_button_3", copyOfCopy.id);

        doc.select(own.id, false);
        doc.copy();
        assertEquals(0, doc.paste());
        assertEquals("custom_button_4", doc.selected().getFirst().id);

        // An id already doubled by the old bug comes back to one prefix.
        assertEquals(0, doc.insert(List.of(element("custom_custom_widget_1", ElementType.BUTTON, 120, 120, 40, 12))));
        assertEquals("custom_widget_1", doc.selected().getFirst().id);

        // A plugin element pasted in still gets the prefix, exactly once.
        assertEquals(0, doc.insert(List.of(element("thing_3", ElementType.BUTTON, 130, 130, 40, 12))));
        assertEquals("custom_thing_1", doc.selected().getFirst().id);

        List<String> ids = doc.gui().elements.stream().map(e -> e.id).toList();
        assertEquals(ids.size(), ids.stream().distinct().count(), "every copy has its own id");
        for (String id : ids) {
            if (!id.startsWith(EditPolicy.CUSTOM_PREFIX)) continue;
            assertFalse(id.startsWith(EditPolicy.CUSTOM_PREFIX + EditPolicy.CUSTOM_PREFIX), id);
            assertTrue(Ids.isValid(id), id);
        }
        assertEquals(List.of(), ProvidedGuiMerge.violations(base(), base().editPolicy, GuiCodec.copy(doc.gui())));
    }

    @Test
    void anOwnElementStaysInItsZoneAndNearestZoneWins() {
        GuiDefinition gui = base();
        gui.elements.add(element("zone2", ElementType.PANEL, 0, 100, 50, 50));
        gui.editPolicy.zones.add("zone2");
        gui.editPolicy.zones.add("gone");
        EditorState doc = new EditorState(gui);
        Element own = doc.add(ElementType.PANEL, 110, 110, null);
        doc.moveSelected(-1000, -1000);
        assertTrue(EditLocks.inside(new Rect(0, 100, 50, 50), own.rect), "it ends up in the zone closest to where it went");
        own.rect.x = 5;
        own.rect.y = 105;
        own.rect.w = 60;
        doc.clamp(own);
        assertEquals(50, own.rect.w, "shrinks to fit");
        assertEquals(0, own.rect.x);
    }

    @Test
    void clampingIntoAZoneThatOverflowsIntMaxDoesNotThrow() {
        // A hand-edited file loads despite validation problems, so a zone whose far edge
        // passes Integer.MAX_VALUE must not crash the editor when a custom element is clamped.
        GuiDefinition gui = base();
        Rect zone = gui.find("zone").orElseThrow().rect;
        zone.x = Integer.MAX_VALUE - 100;
        zone.y = Integer.MAX_VALUE - 100;
        zone.w = 200;
        zone.h = 200;
        EditorState doc = new EditorState(gui);
        Element own = element("custom_a", ElementType.BUTTON, 0, 0, 40, 12);
        gui.elements.add(own);
        assertDoesNotThrow(() -> doc.clamp(own));
        assertEquals(Integer.MAX_VALUE - 100, own.rect.x);
        assertEquals(Integer.MAX_VALUE - 100, own.rect.y);
        assertEquals(40, own.rect.w);
        assertEquals(12, own.rect.h);
        assertTrue(EditLocks.inside(zone, own.rect), "inside the zone, in mathematical coordinates");

        Element big = element("custom_b", ElementType.BUTTON, 0, 0, 500, 500);
        gui.elements.add(big);
        assertDoesNotThrow(() -> doc.clamp(big));
        assertEquals(200, big.rect.w, "still shrinks to fit the zone");
        assertEquals(200, big.rect.h);
        assertEquals(Integer.MAX_VALUE - 100, big.rect.x);
        assertEquals(Integer.MAX_VALUE - 100, big.rect.y);
    }

    @Test
    void stylePasteOnlyReachesReleasedElements() {
        EditorState doc = doc();
        doc.gui().find("free").orElseThrow().style().color = "#112233";
        doc.select("free", false);
        doc.copyStyle();
        doc.select("locked", false);
        doc.select("free", true);
        doc.pasteStyle();
        assertNull(doc.gui().find("locked").orElseThrow().style().color);
    }

    @Test
    void idsOnAPluginsGuiStayWhereTheServerWantsThem() {
        EditorState doc = doc();
        assertFalse(doc.rename(doc.gui().find("free").orElseThrow(), "other"));
        Element own = doc.add(ElementType.LABEL, 150, 170, "x");
        assertFalse(doc.rename(own, "mine"), "without the prefix it would count as the plugin's");
        assertFalse(doc.rename(own, null));
        assertTrue(doc.rename(own, "custom_mine"));
    }

    @Test
    void sizeAndParentStayThePluginsAndUndoWorks() {
        EditorState doc = doc();
        doc.resizeGui(500, 500);
        assertEquals(300, doc.gui().size.w);
        doc.setScrollParent(doc.gui().find("free").orElseThrow(), "rows");
        assertNull(doc.gui().find("free").orElseThrow().parent);

        doc.select("free", false);
        doc.checkpoint();
        doc.moveSelected(3, 3);
        doc.undo();
        assertArrayEquals(new int[]{0, 0, 40, 12}, rect(doc, "free"));
        assertNotNull(doc.gui().editPolicy, "undo keeps the locks");
        doc.moveSelected(0, 0);
        doc.redo();
        assertArrayEquals(new int[]{3, 3, 40, 12}, rect(doc, "free"));
    }

    @Test
    void aDuplicateIsANormalGuiThatShowsEverything() {
        GuiDefinition gui = base();
        gui.find("free").orElseThrow().hidden = true;
        EditLocks.detach(gui);
        assertNull(gui.editPolicy);
        assertNull(gui.find("free").orElseThrow().hidden);
        gui.elements = null;
        EditLocks.detach(gui);
    }

    /** The state's whole purpose: whatever a session does through it, the server has nothing to refuse. */
    @Test
    void randomSessionsNeverProduceALockedChange() {
        for (long seed = 0; seed < 40; seed++) {
            Random random = new Random(seed);
            EditorState doc = doc();
            for (int i = 0; i < 60; i++) {
                doc.checkpoint();
                String id = doc.gui().elements.get(random.nextInt(doc.gui().elements.size())).id;
                switch (random.nextInt(13)) {
                    case 0 -> doc.add(ElementType.values()[random.nextInt(ElementType.values().length)], random.nextInt(300), random.nextInt(200), "x");
                    case 1 -> doc.select(id, random.nextBoolean());
                    case 2 -> doc.selectAll();
                    case 3 -> doc.moveSelected(random.nextInt(41) - 20, random.nextInt(41) - 20);
                    case 4 -> doc.align(random.nextInt(6));
                    case 5 -> doc.distribute(random.nextBoolean());
                    case 6 -> doc.deleteSelected();
                    case 7 -> doc.duplicateSelected();
                    case 8 -> {
                        doc.copy();
                        doc.paste();
                    }
                    case 9 -> doc.reorderSelected(random.nextBoolean() ? 1 : -1);
                    case 10 -> doc.reorderToEdge(random.nextBoolean());
                    case 11 -> doc.moveToIndex(id, random.nextInt(doc.gui().elements.size() + 1));
                    default -> {
                        if (random.nextBoolean()) doc.undo();
                        else doc.redo();
                    }
                }
                GuiDefinition sent = GuiCodec.copy(doc.gui());
                assertEquals(List.of(), ProvidedGuiMerge.violations(base(), base().editPolicy, sent), "seed " + seed + " step " + i);
            }
        }
    }

    // ── Plugin action values and bindings ─────────────────────────────────────

    @Test
    void callArgRowsKeepTheirPlaceAndRespectTheLimit() {
        Action action = new Action(ActionType.CALL, "demo:stop");
        assertEquals(List.of(), CallArgs.names(action));
        assertTrue(CallArgs.add(action));
        assertTrue(CallArgs.add(action));
        assertEquals(List.of("value1", "value2"), CallArgs.names(action));
        CallArgs.setValue(action, 1, "{row.name}");
        CallArgs.setValue(action, 9, "ignored");

        assertTrue(CallArgs.rename(action, 0, "bot"));
        assertTrue(CallArgs.rename(action, 0, "bot"));
        assertEquals(List.of("bot", "value2"), CallArgs.names(action), "typing a name doesn't move the row");
        assertFalse(CallArgs.rename(action, 0, "value2"), "taken");
        assertFalse(CallArgs.rename(action, 0, ""), "half typed");
        assertFalse(CallArgs.rename(action, 7, "other"));
        assertEquals("{row.name}", action.args.get("value2"));

        CallArgs.remove(action, 7);
        CallArgs.remove(action, 0);
        assertTrue(CallArgs.add(action), "a free name is found after a removal");
        assertEquals(2, action.args.size());
        CallArgs.remove(action, 1);
        CallArgs.remove(action, 0);
        assertNull(action.args, "no empty map in the saved file");

        for (int i = 0; i < Limits.MAX_CALL_ARGS; i++) assertTrue(CallArgs.add(action));
        assertFalse(CallArgs.add(action));
    }

    @Test
    void renamingAFieldAlsoReachesPluginActionValues() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "g";
        gui.size = new GuiDefinition.Size(100, 100);
        Element field = element("amount", ElementType.SLIDER, 0, 0, 10, 10);
        Element button = element("go", ElementType.BUTTON, 0, 20, 10, 10);
        button.action = new Action(ActionType.CALL, "demo:stop");
        button.action.args = new java.util.LinkedHashMap<>(Map.of("n", "{input.amount}"));
        gui.elements.addAll(List.of(field, button));
        EditorState doc = new EditorState(gui);
        assertTrue(doc.rename(field, "count"));
        assertEquals("{input.count}", button.action.args.get("n"));
    }

    @Test
    void bindFieldsFitTheElementType() {
        Element slider = element("a", ElementType.SLIDER, 0, 0, 1, 1), toggle = element("b", ElementType.TOGGLE, 0, 0, 1, 1);
        Element number = element("c", ElementType.TEXT_INPUT, 0, 0, 1, 1), text = element("d", ElementType.TEXT_INPUT, 0, 0, 1, 1);
        number.inputType = "integer";
        assertEquals(List.of("value", "min", "max", "visible"), BindFields.fieldsFor(slider));
        assertEquals(List.of("value", "visible", "enabled"), BindFields.fieldsFor(toggle));
        assertEquals(List.of("value", "min", "max", "visible"), BindFields.fieldsFor(number));
        assertEquals(List.of("value", "visible"), BindFields.fieldsFor(text));
        assertEquals(List.of("item", "count", "visible", "enabled", "selected", "selected_value"), BindFields.fieldsFor(element("e", ElementType.ITEM, 0, 0, 1, 1)));
        assertEquals(List.of("icon", "visible", "enabled", "selected", "selected_value", "variant"), BindFields.fieldsFor(element("f", ElementType.BUTTON, 0, 0, 1, 1)));
        assertEquals(List.of("icon", "visible", "enabled", "selected", "selected_value"), BindFields.fieldsFor(element("g", ElementType.IMAGE, 0, 0, 1, 1)));
        assertEquals(List.of("visible", "variant"), BindFields.fieldsFor(element("h", ElementType.LABEL, 0, 0, 1, 1)));
        assertEquals(List.of("value", "min", "max", "visible", "variant"), BindFields.fieldsFor(element("i", ElementType.PROGRESS, 0, 0, 1, 1)));
    }

    @Test
    void bindValuesAreBareKeysAndAnEmptyBindGoesAway() {
        Element e = element("a", ElementType.SLIDER, 0, 0, 1, 1);
        BindFields.set(e, BindFields.VALUE, "  ");
        assertNull(e.bind, "clearing nothing creates nothing");
        assertNull(BindFields.get(e, BindFields.VALUE));
        for (String field : List.of(BindFields.VALUE, BindFields.MIN, BindFields.MAX, BindFields.VISIBLE, BindFields.ITEM, BindFields.ICON)) {
            BindFields.set(e, field, " {ext:demo." + field + "} ");
            assertEquals("ext:demo." + field, BindFields.get(e, field));
        }
        assertNull(BindFields.get(e, "nothing"));
        BindFields.set(e, "nothing", "x");
        for (String field : List.of(BindFields.VALUE, BindFields.MIN, BindFields.MAX, BindFields.VISIBLE, BindFields.ITEM)) {
            BindFields.set(e, field, "");
            assertNotNull(e.bind);
        }
        BindFields.set(e, BindFields.ICON, null);
        assertNull(e.bind, "so a cleared field saves like one never set");
    }

    @Test
    void theCatalogOffersPluginActionsAndValues() {
        ValueCatalog catalog = ValueCatalog.of(JsonParser.parseString("""
                {"actions":[{"ref":"demo:stop","label":"Stop","description":"Stops it","hasPermission":true},
                            {"ref":"demo:raw"},{"ref":"broken"},7],
                 "values":[{"key":"ext:demo.hp","label":"Health","sample":"20"},{"key":"ext:demo.bare"},{"key":"nope","label":"x"},7]}
                """).getAsJsonObject());
        assertEquals(new ValueCatalog.ActionEntry("demo:stop", "Stop", "Stops it", true), catalog.action("demo:stop"));
        assertEquals(new ValueCatalog.ActionEntry("demo:raw", "demo:raw", null, false), catalog.action("demo:raw"));
        assertNull(catalog.action("broken"));
        assertEquals(2, catalog.actions().size());
        assertEquals("Health", catalog.valueLabel("ext:demo.hp"));
        assertEquals("ext:demo.bare", catalog.valueLabel("ext:demo.bare"));
        assertNull(catalog.valueLabel("nope"));
        assertEquals(Map.of("ext:demo.hp", "20"), catalog.samples());

        GuiDefinition gui = base();
        Element button = gui.find("free").orElseThrow();
        button.text = "{param.bot}";
        List<String> keys = catalog.keysFor(gui, button);
        assertTrue(keys.containsAll(List.of("ext:demo.hp", "ext:demo.bare", "param.bot")));
    }

    @Test
    void parametersInUseAreOfferedAndAnyNameCanBeTyped() {
        GuiDefinition gui = base();
        Element a = gui.find("free").orElseThrow(), b = gui.find("locked").orElseThrow(), slider = element("s", ElementType.SLIDER, 0, 0, 1, 1);
        a.tooltip = "{param.one}";
        a.action = new Action(ActionType.CALL, "demo:stop");
        a.action.args = Map.of("x", "{param.two}");
        b.bind = new Element.Bindings();
        b.bind.visible = "param.three";
        gui.elements.add(slider);
        ValueCatalog catalog = ValueCatalog.EMPTY;
        List<String> args = catalog.callArgKeys(gui, a);
        assertTrue(args.containsAll(List.of("param.one", "param.two", "param.three", "input.s")));
        assertFalse(args.contains("player"), "a plugin action's value can't read those");
        Element row = element("r", ElementType.LABEL, 0, 0, 1, 1);
        row.parent = "rows";
        gui.elements.add(row);
        assertTrue(catalog.callArgKeys(gui, row).contains("row.rank"));

        ValueCatalog.Typing typing = ValueCatalog.typingAt("{param.ne", 9);
        assertEquals(List.of("param.ne"), typing.matchesOrParam(List.of("player")));
        assertEquals(List.of("param.ne"), typing.matchesOrParam(new ArrayList<>(List.of("param.ne"))), "no double entry");
        assertEquals(List.of(), typing.matches(List.of("input.a")), "commands get no free name");
        assertEquals(List.of(), ValueCatalog.typingAt("{pla", 4).matchesOrParam(List.of("online")));
    }

    @Test
    void aDesignOnlyChangesTheBackground() {
        GuiDefinition gui = base();
        gui.find("free").orElseThrow().style().color = "#112233";
        Skin.applyToBackground(gui, Skin.of("x") == null ? null : "x");
        assertEquals("#112233", gui.find("free").orElseThrow().style().color);
        Skin.apply(gui, null);
        assertNull(gui.find("free").orElseThrow().style().color);
    }
}
