package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GuiBundleCheckTest {
    private static final String GOOD = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"elements\":[]}";

    private static List<String> problems(String source) {
        return GuiBundleCheck.prepare(source, "demo", Map.of()).problems();
    }

    @Test
    void aGoodFileComesBackWithAPolicyThatReleasesNothing() {
        GuiBundleCheck.Prepared prepared = GuiBundleCheck.prepare(GOOD, "demo", null);
        assertEquals(List.of(), prepared.problems());
        assertSame(GOOD, prepared.json());
        assertEquals("demo-a", prepared.gui().id);
        assertNotNull(prepared.gui().editPolicy);
    }

    @Test
    void badFilesAreNamed() {
        assertEquals(List.of("No file"), problems(null));
        assertEquals(List.of("The file is too large"), problems("x".repeat(Limits.MAX_GUI_JSON_BYTES + 1)));
        assertFalse(problems("{ nope").isEmpty());
        assertFalse(problems("{\"include\":[{\"fragment\":\"none\"}]}").isEmpty());
        assertTrue(problems(GOOD.replace("demo-a", "other-a")).getFirst().contains("must start with demo-"));
        assertEquals(List.of("Invalid GUI id: demo-BAD"), problems(GOOD.replace("demo-a", "demo-BAD")));
        assertNull(GuiBundleCheck.prepare(null, "demo", null).gui());
        assertTrue(problems(GOOD.replace("\"schema\":9", "\"schema\":999")).getFirst().contains("newer MyGUI"));
    }

    @Test
    void aFileGrowingTooLargeWithItsFragmentsIsNamed() {
        String padding = "\"" + "x".repeat(Limits.MAX_GUI_JSON_BYTES - 100) + "\"";
        String small = "{\"include\":[{\"fragment\":\"a\"},{\"fragment\":\"a\"}],\"elements\":[]}";
        String big = "{\"elements\":[{\"id\":\"e\",\"rect\":{},\"text\":" + padding + "}]}";
        assertEquals(List.of("The file is too large with its fragments"), GuiBundleCheck.prepare(small, "demo", Map.of("a", big)).problems());
    }

    @Test
    void deepNestingIsRefusedWithAReadableProblem() {
        int depth = 80_000;
        String nested = "{\"a\":".repeat(depth) + "1" + "}".repeat(depth);
        String page = "{\"include\":[{\"fragment\":\"f\"}],\"elements\":[" + nested + "]}";
        GuiBundleCheck.Prepared prepared = GuiBundleCheck.prepare(page, "demo", Map.of("f", "{\"elements\":[]}"));
        assertNull(prepared.json());
        assertNull(prepared.gui());
        assertTrue(prepared.problems().getFirst().contains("deeply"), prepared.problems().toString());
    }

    @Test
    void normalizingTidiesWhatASaveWouldTidy() {
        GuiDefinition gui = new GuiDefinition();
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        button.disabled = true;
        button.selected = true;
        button.count = "999";
        button.rowIndex = 1;
        button.rowTemplate = "t";
        Action action = new Action(ActionType.RUN_PLAYER, " ");
        action.inputs = List.of("x");
        action.command = "/ ";
        action.more = new ArrayList<>(Arrays.asList(" ", null));
        action.args = Map.of();
        action.confirm = " ";
        action.feedback = " ";
        button.action = action;
        gui.elements = new ArrayList<>(Arrays.asList(button, null, new Element("plain", ElementType.LABEL, new Rect())));
        GuiBundleCheck.normalize(gui);
        assertNull(button.disabled);
        assertNull(button.selected);
        assertNull(button.count);
        assertNull(button.rowIndex);
        assertNull(button.rowTemplate);
        assertNull(action.inputs);
        assertNull(action.command);
        assertNull(action.more);
        assertNull(action.ref);
        assertNull(action.args);
        assertNull(action.confirm);
        assertNull(action.feedback);

        gui.elements = null;
        GuiBundleCheck.normalize(gui);
    }

    @Test
    void aChainKeepsItsRealCommands() {
        GuiDefinition gui = new GuiDefinition();
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        button.action = new Action(ActionType.RUN_PLAYER, null);
        button.action.command = "/say a";
        button.action.more = new ArrayList<>(List.of("/say b", " "));
        gui.elements = new ArrayList<>(List.of(button));
        GuiBundleCheck.normalize(gui);
        assertEquals("say a", button.action.command);
        assertEquals(List.of("say b"), button.action.more);
    }

    @Test
    void onlyLinksInsideTheNamespaceAreForgiven() {
        ValidationIssue own = new ValidationIssue("b", "mygui.validation.gui_missing", "demo-b");
        ValidationIssue foreign = new ValidationIssue("b", "mygui.validation.gui_missing", "other");
        ValidationIssue bare = new ValidationIssue("b", "mygui.validation.gui_missing");
        ValidationIssue unrelated = new ValidationIssue("b", "mygui.validation.color", "demo-b");
        assertEquals(List.of(foreign, bare, unrelated), GuiBundleCheck.withoutOwnLinks(List.of(own, foreign, bare, unrelated), "demo"));
        assertTrue(GuiBundleCheck.describe(List.of(foreign)).getFirst().contains("other"));
    }

    // ---- Stacks

    private static Element stack(String dir, Integer gap, Integer padding) {
        Element panel = new Element("box", ElementType.PANEL, new Rect(10, 20, 80, 60));
        panel.stack = new Element.StackConfig();
        panel.stack.dir = dir;
        panel.stack.gap = gap;
        panel.stack.padding = padding;
        return panel;
    }

    private static Element member(String id, int w, int h) {
        Element e = new Element(id, ElementType.LABEL, new Rect(15, 30, w, h));
        e.stackIn = "box";
        return e;
    }

    private static GuiDefinition stacked(Element... elements) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "gui";
        gui.size = new GuiDefinition.Size(100, 100);
        gui.elements = new ArrayList<>(List.of(elements));
        return gui;
    }

    private static List<String> stackIssues(Element... elements) {
        return io.zfzfg.mygui.common.validation.GuiValidator.validate(stacked(elements), null, null).stream().map(ValidationIssue::key).toList();
    }

    @Test
    void aColumnFollowsElementOrderAndKeepsTheOtherAxis() {
        Element a = member("a", 10, 10), b = member("b", 10, 12), free = new Element("free", ElementType.LABEL, new Rect(1, 2, 3, 4));
        List<Element> elements = new ArrayList<>(Arrays.asList(stack(null, 2, 3), a, null, free, b));
        StackLayout.apply(elements);
        assertEquals(23, a.rect.y);
        assertEquals(35, b.rect.y);
        assertEquals(15, b.rect.x);
        assertEquals(2, free.rect.y);
    }

    @Test
    void aRowRunsSideways() {
        Element a = member("a", 10, 10), b = member("b", 7, 10);
        StackLayout.apply(List.of(stack("row", 4, 1), a, b));
        assertEquals(11, a.rect.x);
        assertEquals(25, b.rect.x);
        assertEquals(30, b.rect.y);
    }

    @Test
    void anUnchangedRectStaysTheSameObject() {
        Element a = member("a", 10, 10);
        a.rect = new Rect(15, 20, 10, 10);
        Rect before = a.rect;
        StackLayout.apply(List.of(stack(null, null, null), a));
        assertSame(before, a.rect);
    }

    @Test
    void handEditedStacksDontBreakTheLayout() {
        StackLayout.apply(null);
        Element noRect = stack(null, 9999, -5);
        noRect.rect = null;
        Element noId = stack(null, null, null);
        noId.id = null;
        Element nested = stack(null, null, null);
        nested.id = "inner";
        nested.stackIn = "box";
        Element rectless = member("r", 1, 1);
        rectless.rect = null;
        Element a = member("a", 10, 10);
        StackLayout.apply(new ArrayList<>(Arrays.asList(noRect, noId, stack(null, 9999, -5), nested, rectless, a)));
        assertEquals(20, a.rect.y, "spacing is clamped, and a stack can't be a member");
    }

    @Test
    void aStackIsChecked() {
        assertEquals(List.of(), stackIssues(stack("column", 2, 2), member("a", 10, 10)));
        Element label = new Element("box", ElementType.LABEL, new Rect(0, 0, 10, 10));
        label.stack = new Element.StackConfig();
        assertEquals(List.of("mygui.validation.stack_type"), stackIssues(label));
        Element list = new Element("box", ElementType.SCROLL, new Rect(0, 0, 10, 10));
        list.stack = new Element.StackConfig();
        list.list = new Element.ListConfig("rows", 5, 12);
        assertEquals(List.of("mygui.validation.stack_type"), stackIssues(list));
        assertEquals(List.of("mygui.validation.stack_values"), stackIssues(stack("diagonal", null, null)));
        assertEquals(List.of("mygui.validation.stack_values"), stackIssues(stack(null, -1, null)));
        assertTrue(stackIssues(stack(null, null, StackLayout.MAX_SPACING + 1)).contains("mygui.validation.stack_values"));
    }

    @Test
    void aStackHasToHoldEveryMember() {
        assertEquals(List.of("mygui.validation.stack_overflow"), stackIssues(stack(null, null, null), member("a", 10, 40), member("b", 10, 40)));
        assertEquals(List.of("mygui.validation.stack_overflow"), stackIssues(stack("row", null, null), member("a", 50, 10), member("b", 50, 10)));
    }

    @Test
    void aStackWithoutAnIdIsReportedInsteadOfCrashingTheValidator() {
        Element panel = stack(null, null, null);
        panel.id = null;
        Element button = new Element("b", ElementType.BUTTON, new Rect(15, 30, 10, 10));
        assertTrue(stackIssues(panel, button).contains("mygui.validation.element_id"));
    }

    @Test
    void extentToleratesNulls() {
        Element panel = stack(null, 2, 3);
        Element noId = stack(null, 2, 3);
        noId.id = null;
        Element noStack = new Element("plain", ElementType.PANEL, new Rect(0, 0, 10, 10));
        assertEquals(0, StackLayout.extent(null, List.of(member("a", 10, 10))));
        assertEquals(0, StackLayout.extent(panel, null));
        assertEquals(0, StackLayout.extent(noStack, List.of(member("a", 10, 10))));
        assertEquals(0, StackLayout.extent(noId, List.of(member("a", 10, 10))));
        assertEquals(0, StackLayout.extent(null, null));
    }

    @Test
    void aScrollOnlyRunsOutOfWidth() {
        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 40, 10));
        scroll.stack = new Element.StackConfig();
        Element a = member("a", 10, 40);
        a.parent = "box";
        assertEquals(List.of(), stackIssues(scroll, a));
        scroll.stack.dir = StackLayout.ROW;
        Element wide = member("b", 50, 5);
        wide.parent = "box";
        a.rect = new Rect(0, 0, 10, 5);
        assertEquals(List.of("mygui.validation.stack_overflow"), stackIssues(scroll, a, wide));
    }

    @Test
    void aMemberNeedsAFittingStack() {
        String target = "mygui.validation.stack_target";
        assertEquals(List.of(target), stackIssues(member("a", 1, 1)), "no such element");
        Element plain = new Element("box", ElementType.PANEL, new Rect(0, 0, 50, 50));
        assertEquals(List.of(target), stackIssues(plain, member("a", 1, 1)), "not a stack");
        Element nested = stack(null, null, null);
        nested.id = "inner";
        nested.stackIn = "box";
        assertEquals(List.of(target), stackIssues(stack(null, null, null), nested), "no stacks in stacks");

        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 50, 50));
        scroll.stack = new Element.StackConfig();
        assertEquals(List.of(target), stackIssues(scroll, member("a", 1, 1)), "outside the scroll");
        Element other = new Element("other", ElementType.SCROLL, new Rect(0, 0, 50, 50));
        Element inOther = member("a", 1, 1);
        inOther.parent = "other";
        assertEquals(List.of(target), stackIssues(stack(null, null, null), other, inOther), "in a scroll, but the stack is a panel");
    }

    @Test
    void thePreviewClosesUpAndHidesTheStackFields() {
        Element gone = member("gone", 10, 10);
        gone.bind = new Element.Bindings();
        gone.bind.visible = "off";
        Element a = member("a", 10, 10);
        GuiDefinition view = PreviewView.sample(stacked(stack(null, null, null), gone, a), Map.of("off", "false"));
        assertEquals(20, view.find("a").orElseThrow().rect.y);
        assertNull(view.find("a").orElseThrow().stackIn);
        assertNull(view.find("box").orElseThrow().stack);
    }

    // ---- The preview, which the render run shows

    private static Element bound(String id, ElementType type, java.util.function.Consumer<Element.Bindings> setup) {
        Element e = new Element(id, type, new Rect(0, 0, 10, 10));
        e.bind = new Element.Bindings();
        setup.accept(e.bind);
        return e;
    }

    private static GuiDefinition preview(Map<String, String> real, Element... elements) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "gui";
        gui.size = new GuiDefinition.Size(100, 100);
        gui.elements = new ArrayList<>(List.of(elements));
        return PreviewView.sample(gui, real);
    }

    @Test
    void realValuesDriveThePreview() {
        GuiDefinition view = preview(Map.of("v", "7", "bad", "x", "on", "true", "off", "false", "text", "Hi", "state", "danger", "odd", "pink"),
                bound("slider", ElementType.SLIDER, b -> b.value = "v"),
                bound("bar", ElementType.PROGRESS, b -> b.value = "bad"),
                bound("toggle", ElementType.TOGGLE, b -> b.value = "on"),
                bound("text", ElementType.TEXT_INPUT, b -> b.value = "text"),
                bound("label", ElementType.LABEL, b -> b.value = "v"),
                bound("gone", ElementType.LABEL, b -> b.visible = "off"),
                bound("shown", ElementType.LABEL, b -> b.visible = "on"),
                bound("off", ElementType.BUTTON, b -> b.enabled = "off"),
                bound("on", ElementType.BUTTON, b -> b.enabled = "on"),
                bound("tinted", ElementType.BUTTON, b -> b.variant = "state"),
                bound("odd", ElementType.BUTTON, b -> b.variant = "odd"),
                bound("tab", ElementType.BUTTON, b -> { b.selected = "gui.id"; b.selectedValue = "gui"; }));
        assertEquals(7.0, view.find("slider").orElseThrow().value);
        assertNull(view.find("bar").orElseThrow().value);
        assertEquals(true, view.find("toggle").orElseThrow().checked);
        assertEquals("Hi", view.find("text").orElseThrow().text);
        assertTrue(view.find("gone").isEmpty());
        assertTrue(view.find("shown").isPresent());
        assertEquals(true, view.find("off").orElseThrow().disabled);
        assertNull(view.find("on").orElseThrow().disabled);
        assertEquals("danger", view.find("tinted").orElseThrow().style.variant);
        assertNull(view.find("odd").orElseThrow().style.variant);
        assertEquals(true, view.find("tab").orElseThrow().selected);
    }

    @Test
    void realValuesDriveBoundIconAndItemInThePreview() {
        String hash = "ab".repeat(32);
        String authored = "cd".repeat(32);
        Element button = bound("button", ElementType.BUTTON, b -> b.icon = "ext:demo.icon");
        button.style.icon = authored;
        Element image = bound("image", ElementType.IMAGE, b -> b.icon = "ext:demo.icon");
        Element missingIcon = bound("missingIcon", ElementType.BUTTON, b -> b.icon = "ext:demo.missing");
        missingIcon.style.icon = authored;
        Element invalidIcon = bound("invalidIcon", ElementType.BUTTON, b -> b.icon = "ext:demo.badIcon");
        invalidIcon.style.icon = authored;
        Element item = bound("item", ElementType.ITEM, b -> b.item = "ext:demo.item");
        item.item = "minecraft:emerald";
        Element invalidItem = bound("invalidItem", ElementType.ITEM, b -> b.item = "ext:demo.badItem");
        invalidItem.item = "minecraft:emerald";
        Element unbound = bound("unbound", ElementType.ITEM, b -> b.item = "ext:demo.missingItem");
        Element authoredItem = bound("authoredItem", ElementType.ITEM, b -> b.item = "ext:demo.missingItem");
        authoredItem.item = "minecraft:emerald";
        GuiDefinition view = preview(Map.of("ext:demo.icon", hash, "ext:demo.badIcon", "not-a-hash",
                        "ext:demo.item", "minecraft:diamond", "ext:demo.badItem", "not an item"),
                button, image, missingIcon, invalidIcon, item, invalidItem, unbound, authoredItem);
        assertEquals(hash, view.find("button").orElseThrow().style.icon);
        assertEquals(hash, view.find("image").orElseThrow().style.icon);
        assertEquals(authored, view.find("missingIcon").orElseThrow().style.icon);
        assertEquals(authored, view.find("invalidIcon").orElseThrow().style.icon);
        assertEquals("minecraft:diamond", view.find("item").orElseThrow().item);
        assertEquals("minecraft:stone", view.find("invalidItem").orElseThrow().item);
        assertEquals("minecraft:stone", view.find("unbound").orElseThrow().item);
        assertEquals("minecraft:emerald", view.find("authoredItem").orElseThrow().item);
    }

    @Test
    void badBoundNumbersKeepTheAuthoredValue() {
        for (String bad : List.of("NaN", "Infinity", "-Infinity", "2147483648", "-2147483648", "1e20")) {
            Element slider = bound("slider", ElementType.SLIDER, b -> b.value = "v");
            slider.value = 5.0;
            assertEquals(5.0, preview(Map.of("v", bad), slider).find("slider").orElseThrow().value, bad);
            Element bar = bound("bar", ElementType.PROGRESS, b -> b.value = "v");
            bar.value = 42.0;
            assertEquals(42.0, preview(Map.of("v", bad), bar).find("bar").orElseThrow().value, bad);
        }
        Element atBound = bound("slider", ElementType.SLIDER, b -> b.value = "v");
        atBound.value = 5.0;
        assertEquals((double) InputRules.MAX_BOUND,
                preview(Map.of("v", String.valueOf(InputRules.MAX_BOUND)), atBound).find("slider").orElseThrow().value);
        Element noAuthored = bound("slider", ElementType.SLIDER, b -> b.value = "v");
        assertNull(preview(Map.of("v", "NaN"), noAuthored).find("slider").orElseThrow().value);
    }

    @Test
    void aToggleBoundToAnythingButTrueOrFalseKeepsItsAuthoredValue() {
        for (String bad : List.of("yes", "1", "", "on", "TRUEE")) {
            Element on = bound("toggle", ElementType.TOGGLE, b -> b.value = "v");
            on.checked = true;
            assertEquals(true, preview(Map.of("v", bad), on).find("toggle").orElseThrow().checked, bad);
            Element off = bound("toggle", ElementType.TOGGLE, b -> b.value = "v");
            off.checked = false;
            assertEquals(false, preview(Map.of("v", bad), off).find("toggle").orElseThrow().checked, bad);
        }
        Element flippedOn = bound("toggle", ElementType.TOGGLE, b -> b.value = "v");
        flippedOn.checked = false;
        assertEquals(true, preview(Map.of("v", "TRUE"), flippedOn).find("toggle").orElseThrow().checked);
        Element flippedOff = bound("toggle", ElementType.TOGGLE, b -> b.value = "v");
        flippedOff.checked = true;
        assertEquals(false, preview(Map.of("v", "False"), flippedOff).find("toggle").orElseThrow().checked);
    }

    @Test
    void sampleTextsDontGreyAnythingOut() {
        Element kept = bound("a", ElementType.BUTTON, b -> {
            b.enabled = "ext:demo.can";
            b.variant = "ext:demo.state";
            b.selected = "ext:demo.mode";
            b.selectedValue = "x";
        });
        kept.style = new Style();
        kept.style.variant = "warning";
        kept.selected = true;
        Element shown = preview(Map.of(), kept).find("a").orElseThrow();
        assertNull(shown.disabled);
        assertEquals("warning", shown.style.variant);
        assertNull(shown.selected);
    }

    @Test
    void authoredStateDoesNotReachThePreview() {
        Element plain = new Element("plain", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        plain.disabled = true;
        plain.selected = true;
        plain.count = "999";
        Element boundEnabled = bound("bound", ElementType.BUTTON, b -> b.enabled = "ext:demo.can");
        boundEnabled.disabled = true;
        boundEnabled.selected = true;
        boundEnabled.count = "999";
        Element item = new Element("item", ElementType.ITEM, new Rect(0, 0, 10, 10));
        item.disabled = true;
        item.selected = true;
        item.count = "999";
        GuiDefinition view = preview(Map.of(), plain, boundEnabled, item);
        for (String id : List.of("plain", "bound", "item")) {
            Element shown = view.find(id).orElseThrow();
            assertNull(shown.disabled, id);
            assertNull(shown.selected, id);
            assertNull(shown.count, id);
        }
        assertEquals(true, preview(Map.of("off", "false"), bound("off", ElementType.BUTTON, b -> b.enabled = "off"))
                .find("off").orElseThrow().disabled, "bind.enabled still greys out");
    }

    @Test
    void aSampleCountOnlyShowsWhenItIsANumber() {
        Element item = bound("i", ElementType.ITEM, b -> b.count = "n");
        item.item = "minecraft:stone";
        assertEquals("5", preview(Map.of("n", "5"), item).find("i").orElseThrow().count);
        assertNull(preview(Map.of("n", "x"), item).find("i").orElseThrow().count);
    }

    @Test
    void aMissingIdOrAnEmptySelectionNeverSelects() {
        Element.Bindings bind = new Element.Bindings();
        assertFalse(bind.selects(null));
        assertFalse(bind.selects("false"));
        assertTrue(bind.selects("TRUE"));
        bind.selectedValue = "Follow";
        assertFalse(bind.selects("follow"), "a compared text is exact");
        assertTrue(bind.selects("Follow"));
    }
}
