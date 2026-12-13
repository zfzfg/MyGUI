package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-edited files reach the validator and the expander with holes in them. Holes are findings, not crashes. */
class NullSafetyTest {
    private static List<String> keys(String json) throws Exception {
        return GuiValidator.validate(GuiCodec.fromJson(json), null, null).stream().map(ValidationIssue::key).toList();
    }

    private static String gui(String element) {
        return "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"x\",\"title\":\"\",\"size\":{\"w\":100,\"h\":100},\"elements\":[" + element + "]}";
    }

    private static final String BASE = "\"id\":\"a\",\"type\":\"panel\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10}";

    @Test
    void animWithoutPresetIsAFinding() throws Exception {
        assertEquals(List.of("mygui.validation.anim"), keys(gui("{" + BASE + ",\"anim\":{}}")));
    }

    @Test
    void nullInPlayerEditableIsAFinding() throws Exception {
        assertEquals(List.of("mygui.validation.player_editable"), keys(gui("{" + BASE + ",\"playerEditable\":[null]}")));
    }

    @Test
    void nullElementDoesNotBreakParentLookup() throws Exception {
        List<String> found = keys(gui("null,{" + BASE + ",\"parent\":\"nope\"}"));
        assertTrue(found.contains("mygui.validation.element_null"), found.toString());
        assertTrue(found.contains("mygui.validation.scroll_parent"), found.toString());
    }

    @Test
    void findSkipsNullElements() {
        GuiDefinition gui = new GuiDefinition();
        gui.elements = new ArrayList<>();
        gui.elements.add(null);
        gui.elements.add(new Element("a", ElementType.PANEL, new Rect(0, 0, 1, 1)));
        assertTrue(gui.find("a").isPresent());
        assertTrue(gui.find("b").isEmpty());
    }

    @Test
    void scrollMaxSkipsNullsAndChildrenWithoutRect() {
        GuiDefinition gui = new GuiDefinition();
        Element scroll = new Element("s", ElementType.SCROLL, new Rect(0, 0, 10, 10));
        Element noRect = new Element("c", ElementType.LABEL, null);
        noRect.parent = "s";
        gui.elements = new ArrayList<>();
        gui.elements.add(null);
        gui.elements.add(scroll);
        gui.elements.add(noRect);
        assertEquals(0, gui.scrollMax(scroll));
    }

    @Test
    void scrollMaxStaysNonNegativeForExtremeRects() {
        // Hand-edited released files can carry rects the validator would reject at save time.
        // int bottoms wrap near Integer.MAX_VALUE and used to make scrollMax negative,
        // which breaks the client's Math.clamp(value, 0, scrollMax).
        GuiDefinition gui = new GuiDefinition();
        Element scroll = new Element("s", ElementType.SCROLL, new Rect(0, Integer.MAX_VALUE - 10, 10, 100));
        Element low = new Element("c", ElementType.LABEL, new Rect(0, 0, 10, 10));
        low.parent = "s";
        gui.elements = new ArrayList<>(List.of(scroll, low));
        assertEquals(0, gui.scrollMax(scroll));

        Element tall = new Element("d", ElementType.LABEL, new Rect(0, Integer.MAX_VALUE - 10, 10, 200));
        tall.parent = "s";
        gui.elements.add(tall);
        assertEquals(100, gui.scrollMax(scroll));

        Element farScroll = new Element("f", ElementType.SCROLL, new Rect(0, 0, 10, 10));
        Element far = new Element("e", ElementType.LABEL, new Rect(0, Integer.MAX_VALUE - 10, 10, 100));
        far.parent = "f";
        gui.elements = new ArrayList<>(List.of(farScroll, far));
        assertEquals(Integer.MAX_VALUE, gui.scrollMax(farScroll));
    }

    @Test
    void expanderSkipsTemplateChildWithoutRectAndListWithoutId() {
        Element list = new Element("s", ElementType.SCROLL, new Rect(0, 0, 10, 10));
        list.list = new Element.ListConfig();
        Element noRect = new Element("c", ElementType.LABEL, null);
        noRect.parent = "s";
        Element good = new Element("d", ElementType.LABEL, new Rect(0, 0, 5, 5));
        good.parent = "s";
        Element noId = new Element(null, ElementType.SCROLL, new Rect(0, 0, 10, 10));
        noId.list = new Element.ListConfig();

        List<Element> out = ListExpander.expand(new ArrayList<>(java.util.Arrays.asList(list, noRect, good, noId, null)),
                s -> List.of(Map.of("a", "b")), key -> null);
        assertEquals(List.of("s", "d~0"), out.stream().map(e -> e.id).filter(java.util.Objects::nonNull).toList());
    }

    @Test
    void hiddenIdsResolvesALongReversedChainQuickly() {
        // A hand-edited stored GUI can carry far more elements than the editor allows.
        // Listed deepest-first, the old rescan added one link per pass over the whole
        // list, so 20000 links took seconds on every open, refresh and click.
        int n = 20000;
        List<Element> elements = new ArrayList<>(n);
        for (int i = n - 1; i >= 0; i--) {
            Element e = new Element("e" + i, ElementType.LABEL, new Rect(0, 0, 1, 1));
            if (i == 0) e.hidden = true;
            else if (i % 2 == 0) e.stackIn = "e" + (i - 1);
            else e.parent = "e" + (i - 1);
            elements.add(e);
        }
        Set<String> hidden = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> ListExpander.hiddenIds(elements));
        assertEquals(n, hidden.size());
        assertTrue(hidden.contains("e0"));
        assertTrue(hidden.contains("e" + (n - 1)));
    }

    @Test
    void hiddenIdsTerminatesOnParentCyclesAndMergesDuplicates() {
        // An unseeded cycle hides nothing, and must not spin forever.
        Element a = new Element("a", ElementType.LABEL, new Rect(0, 0, 1, 1));
        a.parent = "b";
        Element b = new Element("b", ElementType.LABEL, new Rect(0, 0, 1, 1));
        b.stackIn = "a";
        Element self = new Element("self", ElementType.LABEL, new Rect(0, 0, 1, 1));
        self.parent = "self";
        assertEquals(Set.of(), assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> ListExpander.hiddenIds(List.of(a, b, self))));

        // A hidden seed travels around the whole cycle, through parent and stackIn alike.
        a.hidden = true;
        assertEquals(Set.of("a", "b"), ListExpander.hiddenIds(List.of(a, b, self)));

        // Duplicate ids merge by id: one copy under a hidden parent hides the id,
        // and everything hanging under that id with it.
        Element root = new Element("root", ElementType.PANEL, new Rect(0, 0, 1, 1));
        root.hidden = true;
        Element copy1 = new Element("x", ElementType.LABEL, new Rect(0, 0, 1, 1));
        Element copy2 = new Element("x", ElementType.LABEL, new Rect(0, 0, 1, 1));
        copy2.parent = "root";
        Element leaf = new Element("leaf", ElementType.LABEL, new Rect(0, 0, 1, 1));
        leaf.parent = "x";
        assertEquals(Set.of("root", "x", "leaf"), ListExpander.hiddenIds(List.of(copy1, leaf, copy2, root)));
    }
}
