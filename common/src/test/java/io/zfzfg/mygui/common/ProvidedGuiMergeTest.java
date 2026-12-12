package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProvidedGuiMergeTest {
    private static GuiDefinition base() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "demo-panel";
        gui.title = "Panel";
        gui.size = new GuiDefinition.Size(200, 150);
        Element header = new Element("header", ElementType.LABEL, new Rect(0, 0, 100, 10));
        header.text = "Hi";
        Element go = new Element("go", ElementType.BUTTON, new Rect(0, 20, 50, 10));
        go.action = new Action(ActionType.CALL, "demo:stop");
        Element area = new Element("area", ElementType.PANEL, new Rect(0, 50, 100, 50));
        gui.elements = new ArrayList<>(List.of(header, go, area));
        EditPolicy policy = new EditPolicy();
        policy.gui = new ArrayList<>(List.of(EditPolicy.TITLE));
        policy.defaults = new ArrayList<>(List.of(EditPolicy.STYLE));
        policy.elements.put("header", new ArrayList<>(List.of(EditPolicy.TEXT, EditPolicy.STYLE)));
        policy.zones = new ArrayList<>(List.of("area"));
        gui.editPolicy = policy;
        return gui;
    }

    private static Element custom(int y) {
        return new Element("custom_x", ElementType.LABEL, new Rect(0, y, 10, 10));
    }

    private static List<String> locked(GuiDefinition sent) {
        GuiDefinition base = base();
        return ProvidedGuiMerge.violations(base, base.editPolicy, sent).stream().map(ValidationIssue::elementId).toList();
    }

    @Test
    void adminStyleStaysWhilePluginTextChanges() {
        GuiDefinition now = base();
        now.find("go").get().style.color = "#FF112233";
        GuiDefinition next = base();
        next.find("go").get().text = "New";
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, next);
        Element go = result.gui().find("go").get();
        assertEquals("#FF112233", go.style.color);
        assertEquals("New", go.text);
        assertEquals(List.of(), result.notes());
    }

    @Test
    void unchangedAdminStateEqualsTheNewBase() {
        GuiDefinition next = base();
        next.title = "Other";
        assertEquals(GuiCodec.toJson(GuiCodec.copy(next)), GuiCodec.toJson(ProvidedGuiMerge.merge(base(), base(), next).gui()));
    }

    @Test
    void elementRemovedByThePluginGoesWithItsChanges() {
        GuiDefinition now = base();
        now.find("go").get().style.color = "#FF112233";
        GuiDefinition next = base();
        next.elements.removeIf(e -> e.id.equals("go"));
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, next);
        assertTrue(result.gui().find("go").isEmpty());
        assertTrue(result.notes().stream().anyMatch(n -> n.text().contains("go") && n.args().contains("go") && n.key().startsWith("mygui.update.")));
    }

    @Test
    void withdrawnReleaseDropsTheOverrideWithANote() {
        GuiDefinition now = base();
        now.title = "Mine";
        now.find("header").get().text = "Mine";
        GuiDefinition next = base();
        next.editPolicy = new EditPolicy();
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, next);
        assertEquals("Panel", result.gui().title);
        assertEquals("Hi", result.gui().find("header").get().text);
        assertEquals(2, result.notes().size());
    }

    @Test
    void functionChangesInAHandEditNeverSurvive() {
        GuiDefinition now = base();
        now.find("go").get().action = new Action(ActionType.RUN_CONSOLE, null);
        now.size = new GuiDefinition.Size(10, 10);
        now.elements.add(new Element("extra", ElementType.LABEL, new Rect(0, 0, 5, 5)));
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, base());
        assertEquals(ActionType.CALL, result.gui().find("go").get().action.type);
        assertEquals(200, result.gui().size.w);
        assertTrue(result.gui().find("extra").isEmpty());
        assertEquals(3, result.notes().size());
    }

    @Test
    void handEditedHolesDoNotBreakTheMerge() {
        GuiDefinition now = base();
        now.elements = new ArrayList<>(Arrays.asList(null, now.elements.get(0)));
        now.elements.get(1).style = null;
        now.background = null;
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, base());
        assertTrue(result.gui().find("go").isPresent());
        now.editPolicy = null;
        assertNotNull(ProvidedGuiMerge.merge(null, null, base()).gui());
    }

    @Test
    void customElementsStayInsideAZoneAndGoLast() {
        GuiDefinition now = base();
        now.elements.addFirst(custom(60));
        List<Element> merged = ProvidedGuiMerge.merge(base(), now, base()).gui().elements;
        assertEquals("custom_x", merged.getLast().id);

        GuiDefinition moved = base();
        moved.find("area").get().rect = new Rect(0, 100, 100, 50);
        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(base(), now, moved);
        assertTrue(result.gui().find("custom_x").isEmpty());
        assertFalse(result.notes().isEmpty());
    }

    @Test
    void customElementLosesAParentThatWentAway() {
        GuiDefinition now = base();
        Element child = custom(60);
        child.parent = "gone";
        now.elements.add(child);
        assertTrue(ProvidedGuiMerge.merge(base(), now, base()).gui().find("custom_x").isEmpty());
    }

    @Test
    void releasedChangesPass() {
        GuiDefinition sent = base();
        sent.title = "T";
        sent.find("header").get().text = "T";
        sent.find("go").get().style.color = "#FF112233";
        sent.find("go").get().group = "any";
        sent.elements.add(custom(60));
        assertEquals(List.of(), locked(sent));
    }

    @Test
    void functionFieldIsLockedEvenWithStyleReleased() {
        GuiDefinition sent = base();
        sent.find("go").get().action.ref = "demo:other";
        assertEquals(List.of("go"), locked(sent));
        for (var change : List.<java.util.function.Consumer<Element>>of(
                e -> e.min = 1.0, e -> e.max = 1.0, e -> e.step = 1, e -> e.inputType = "x", e -> e.maxLength = 1, e -> e.persist = true,
                e -> e.playerEditable = List.of("color"), e -> e.item = "minecraft:stone", e -> e.parent = "area", e -> e.type = ElementType.LABEL,
                e -> e.list = new Element.ListConfig(), e -> e.bind = new Element.Bindings(), e -> e.value = 1.0)) {
            GuiDefinition other = base();
            change.accept(other.find("go").get());
            assertEquals(List.of("go"), locked(other));
        }
    }

    @Test
    void unreleasedGroupsAreLocked() {
        for (var change : List.<java.util.function.Consumer<Element>>of(
                e -> e.text = "x", e -> e.tooltip = "x", e -> e.placeholder = "x", e -> e.rect = new Rect(1, 1, 1, 1),
                e -> e.hoverSound = "x", e -> e.clickSound = "x", e -> e.hidden = true)) {
            GuiDefinition other = base();
            change.accept(other.find("go").get());
            assertEquals(List.of("go"), locked(other));
        }
        GuiDefinition falseIsDefault = base();
        falseIsDefault.find("go").get().hidden = false;
        assertEquals(List.of(), locked(falseIsDefault));
    }

    @Test
    void guiLevelChangesOutsideThePolicyAreLocked() {
        GuiDefinition size = base();
        size.size = new GuiDefinition.Size(10, 10);
        GuiDefinition refresh = base();
        refresh.refresh = 5;
        GuiDefinition background = base();
        background.background.color = "#FF000000";
        for (GuiDefinition sent : List.of(size, refresh, background)) assertEquals(Arrays.asList((String) null), locked(sent));
    }

    @Test
    void baseElementsCantBeRemovedOrMoved() {
        GuiDefinition removed = base();
        removed.elements.removeIf(e -> e.id.equals("go"));
        assertEquals(List.of("go"), locked(removed));
        GuiDefinition reordered = base();
        java.util.Collections.swap(reordered.elements, 0, 1);
        assertEquals(List.of("go"), locked(reordered));
    }

    @Test
    void customElementInsideAnOverflowingZoneStays() {
        // A hand-edited zone can extend past Integer.MAX_VALUE, where int right() wraps negative.
        GuiDefinition base = base();
        Rect zone = base.find("area").orElseThrow().rect;
        zone.x = Integer.MAX_VALUE - 100;
        zone.y = Integer.MAX_VALUE - 100;
        zone.w = 200;
        zone.h = 200;

        GuiDefinition sent = GuiCodec.copy(base);
        sent.elements.add(new Element("custom_x", ElementType.LABEL,
                new Rect(Integer.MAX_VALUE - 100, Integer.MAX_VALUE - 100, 40, 40)));
        assertEquals(List.of(), ProvidedGuiMerge.violations(base, base.editPolicy, sent).stream()
                .map(ValidationIssue::elementId).toList(), "inside the zone, in mathematical coordinates");

        GuiDefinition outside = GuiCodec.copy(base);
        outside.elements.add(new Element("custom_x", ElementType.LABEL,
                new Rect(Integer.MAX_VALUE - 100, Integer.MAX_VALUE - 100, 201, 40)));
        assertEquals(List.of("custom_x"), ProvidedGuiMerge.violations(base, base.editPolicy, outside).stream()
                .map(ValidationIssue::elementId).toList(), "past the zone's far edge is still outside");

        ProvidedGuiMerge.Result result = ProvidedGuiMerge.merge(GuiCodec.copy(base), sent, GuiCodec.copy(base));
        assertTrue(result.gui().find("custom_x").isPresent(), "merge keeps a custom element inside an overflowing zone");
        assertTrue(result.notes().stream().noneMatch(n -> n.key().equals("mygui.update.zone_gone") && n.args().contains("custom_x")));
    }

    @Test
    void addedElementsNeedPrefixZoneAndAFreeParent() {
        GuiDefinition noPrefix = base();
        noPrefix.elements.add(new Element("extra", ElementType.LABEL, new Rect(0, 60, 5, 5)));
        assertEquals(List.of("extra"), locked(noPrefix));

        GuiDefinition outside = base();
        outside.elements.add(custom(0));
        assertEquals(List.of("custom_x"), locked(outside));

        GuiDefinition base = base();
        base.find("area").get().type = ElementType.SCROLL;
        base.find("area").get().list = new Element.ListConfig("s", 1, 1);
        GuiDefinition inList = GuiCodec.copy(base);
        Element child = custom(60);
        child.parent = "area";
        inList.elements.add(child);
        assertEquals(List.of("custom_x"), ProvidedGuiMerge.violations(base, base.editPolicy, inList).stream().map(ValidationIssue::elementId).toList());
    }

    @Test
    void duplicatesAndHolesAreHandled() {
        GuiDefinition sent = base();
        sent.elements.add(GuiCodec.copy(base()).find("go").get());
        sent.elements.add(null);
        assertEquals(List.of("go"), locked(sent));
        GuiDefinition noId = base();
        noId.elements.add(new Element(null, ElementType.LABEL, new Rect()));
        assertEquals(Arrays.asList((String) null), locked(noId));
    }

    @Test
    void nullPolicyReleasesNothing() {
        GuiDefinition sent = base();
        sent.title = "x";
        assertFalse(ProvidedGuiMerge.violations(base(), null, sent).isEmpty());
        assertFalse(EditPolicy.allows(null, "go", EditPolicy.STYLE));
        assertFalse(EditPolicy.allowsGui(null, EditPolicy.TITLE));
    }

    @Test
    void allowsCopesWithHandEditedPolicies() {
        EditPolicy policy = new EditPolicy();
        policy.defaults = null;
        policy.gui = null;
        assertFalse(EditPolicy.allows(policy, "go", EditPolicy.STYLE));
        assertFalse(EditPolicy.allowsGui(policy, EditPolicy.TITLE));
        policy.elements = null;
        assertFalse(EditPolicy.allows(policy, "go", EditPolicy.STYLE));
        assertFalse(EditPolicy.allows(policy, null, EditPolicy.STYLE));
        assertFalse(EditPolicy.allows(policy, "go", null));
        assertTrue(EditPolicy.allows(policy, "custom_x", EditPolicy.STYLE));
        policy = new EditPolicy();
        policy.defaults = List.of(EditPolicy.STYLE);
        policy.elements = new java.util.HashMap<>(Map.of("a", List.of(EditPolicy.TEXT)));
        policy.elements.put("b", null);
        assertFalse(EditPolicy.allows(policy, "a", EditPolicy.STYLE), "an own entry replaces the defaults");
        assertFalse(EditPolicy.allows(policy, "b", EditPolicy.STYLE));
        assertTrue(EditPolicy.allows(policy, "c", EditPolicy.STYLE));
    }

    @Test
    void bundleCheckNamesEveryProblem() {
        assertEquals(List.of(), ProvidedGuiMerge.checkBundle(base(), "demo"));
        assertFalse(ProvidedGuiMerge.checkBundle(base(), "other").isEmpty());
        assertFalse(ProvidedGuiMerge.checkBundle(null, "demo").isEmpty());

        GuiDefinition prefix = base();
        prefix.elements.add(custom(60));
        assertEquals(1, ProvidedGuiMerge.checkBundle(prefix, "demo").size(), "keeps plugin ids and admin ids from colliding");

        GuiDefinition bad = base();
        bad.editPolicy.gui = new ArrayList<>(Arrays.asList("nope", null));
        bad.editPolicy.defaults = new ArrayList<>(List.of("action"));
        bad.editPolicy.elements.put("ghost", new ArrayList<>(List.of("bind")));
        bad.editPolicy.zones = new ArrayList<>(Arrays.asList("ghost", null));
        assertEquals(7, ProvidedGuiMerge.checkBundle(bad, "demo").size());

        GuiDefinition none = base();
        none.editPolicy = null;
        assertEquals(List.of(), ProvidedGuiMerge.checkBundle(none, "demo"));
    }

    @Test
    void aZoneMustNotReleaseLayout() {
        GuiDefinition own = base();
        own.editPolicy.elements.put("area", new ArrayList<>(List.of(EditPolicy.STYLE, EditPolicy.LAYOUT)));
        assertEquals(1, ProvidedGuiMerge.checkBundle(own, "demo").size(), "through its own entry");

        GuiDefinition defaults = base();
        defaults.editPolicy.defaults = new ArrayList<>(List.of(EditPolicy.LAYOUT));
        assertEquals(1, ProvidedGuiMerge.checkBundle(defaults, "demo").size(), "through the defaults");

        GuiDefinition replaced = base();
        replaced.editPolicy.defaults = new ArrayList<>(List.of(EditPolicy.LAYOUT));
        replaced.editPolicy.elements.put("area", new ArrayList<>(List.of(EditPolicy.STYLE)));
        assertEquals(List.of(), ProvidedGuiMerge.checkBundle(replaced, "demo"), "an own entry replaces the defaults");
    }

    @Test
    void hiddenReachesEverythingInside() {
        Element scroll = new Element("s", ElementType.SCROLL, new Rect());
        scroll.hidden = true;
        Element child = new Element("c", ElementType.LABEL, new Rect());
        child.parent = "s";
        Element grand = new Element("g", ElementType.LABEL, new Rect());
        grand.parent = "c";
        List<Element> list = Arrays.asList(grand, child, scroll, null, new Element("k", ElementType.LABEL, new Rect()));
        assertEquals(java.util.Set.of("s", "c", "g"), ListExpander.hiddenIds(list));
        assertEquals(2, ListExpander.withoutHidden(list).size());
        assertTrue(ListExpander.hiddenIds(null).isEmpty());

        GuiDefinition gui = base();
        gui.elements = new ArrayList<>(List.of(scroll, child));
        scroll.list = new Element.ListConfig("s", 3, 10);
        assertEquals(List.of(), PreviewView.sample(gui).elements);
    }
}
