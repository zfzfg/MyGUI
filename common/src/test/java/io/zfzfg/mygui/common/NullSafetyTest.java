package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
}
