package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Grids, item ids from a row, tooltips with several lines and the rules for {@code bind}. */
class DynamicListTest {
    private static final List<Map<String, String>> FIVE = List.of(Map.of("item", "minecraft:dirt"), Map.of("item", "not valid"), Map.of(),
            Map.of("item", "../up"), Map.of("item", "a:b"));

    private static GuiDefinition gui(Element... elements) {
        GuiDefinition g = new GuiDefinition();
        g.id = "gui";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.addAll(List.of(elements));
        return g;
    }

    private static Element list(Integer columns, Integer width) {
        Element s = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 50));
        s.list = new Element.ListConfig("rows", 50, 20);
        s.list.columns = columns;
        s.list.columnWidth = width;
        return s;
    }

    private static Element child(String id, ElementType type, String item) {
        Element e = new Element(id, type, new Rect(2, 3, 10, 10));
        e.parent = "list";
        e.item = item;
        return e;
    }

    private static Element panel(String id) {
        Element p = new Element(id, ElementType.PANEL, new Rect(0, 0, 90, 90));
        p.stack = new Element.StackConfig();
        return p;
    }

    private static Element member(String id, String stackIn) {
        Element m = new Element(id, ElementType.BUTTON, new Rect(0, 0, 30, 10));
        m.stackIn = stackIn;
        m.action = new Action(ActionType.CLOSE, null);
        return m;
    }

    private static List<Element> expand(GuiDefinition g, List<Map<String, String>> rows) {
        return ListExpander.expand(g.elements, s -> rows, k -> null);
    }

    @Test
    void slotsKeepTheirPlaceAndBadRowsStayOut() {
        List<String> bad = new java.util.ArrayList<>();
        List<Map<String, String>> rows = List.of(Map.of("slot", "2", "name", "b"), Map.of("slot", " 0 ", "name", "a"),
                Map.of("slot", "2", "name", "twice"), Map.of("slot", "9", "name", "far"), Map.of("slot", "x"), Map.of("name", "none"), Map.of("slot", "-1"));
        List<Map<String, String>> slots = ListExpander.inSlots(rows, 3, bad::add);
        assertEquals(3, slots.size());
        assertEquals("a", slots.get(0).get("name"));
        assertEquals(Map.of(), slots.get(1));
        assertEquals("b", slots.get(2).get("name"));
        assertEquals(List.of("2", "9", "x", "null", "-1"), bad);
        assertEquals(Limits.MAX_LIST_LIMIT, ListExpander.inSlots(List.of(), Integer.MAX_VALUE, s -> { }).size());
        assertEquals(List.of(), ListExpander.inSlots(rows.subList(0, 1), -3, s -> { }));
    }

    @Test
    void slotsSkipNullRows() {
        List<String> bad = new ArrayList<>();
        List<Map<String, String>> rows = new ArrayList<>();
        rows.add(null);
        rows.add(Map.of("slot", "0", "name", "a"));
        rows.add(null);
        rows.add(Map.of("slot", "2", "name", "c"));
        List<Map<String, String>> slots = ListExpander.inSlots(rows, 3, bad::add);
        assertEquals(3, slots.size());
        assertEquals("a", slots.get(0).get("name"));
        assertEquals(Map.of(), slots.get(1), "a null row leaves its slot free");
        assertEquals("c", slots.get(2).get("name"));
        assertTrue(bad.isEmpty(), "a null row is absent, not a bad row: " + bad);
        List<Map<String, String>> onlyNull = new ArrayList<>();
        onlyNull.add(null);
        assertEquals(List.of(Map.of(), Map.of()), ListExpander.inSlots(onlyNull, 2, bad::add));
        assertEquals(List.of(Map.of(), Map.of()), ListExpander.inSlots(null, 2, bad::add));
        assertTrue(bad.isEmpty(), "a null row is absent, not a bad row: " + bad);
    }

    @Test
    void expandSkipsNullRows() {
        Element list = list(null, null);
        list.list.emptyText = "Nothing";
        Element c = child("c", ElementType.LABEL, "{row.item}");
        c.text = "{row.name}";
        GuiDefinition g = gui(list, c);
        List<Map<String, String>> rows = new ArrayList<>();
        rows.add(null);
        rows.add(Map.of("name", "b", "item", "minecraft:dirt"));
        rows.add(null);
        rows.add(Map.of("name", "d", "item", "minecraft:stone"));
        List<Element> out = expand(g, rows);
        assertEquals(List.of("list", "c~1", "c~3"), out.stream().map(e -> e.id).toList());
        assertEquals(1, out.get(1).rowIndex, "a real row keeps its place so clicks read the same row");
        assertEquals(3, out.get(2).rowIndex);
        assertEquals("b", out.get(1).text);
        assertEquals("d", out.get(2).text);
        assertEquals("minecraft:dirt", out.get(1).item);
        assertEquals(23, out.get(1).rect.y, "the skipped row leaves its line empty");
        assertEquals(63, out.get(2).rect.y);

        List<Map<String, String>> onlyNull = new ArrayList<>();
        onlyNull.add(null);
        List<Element> empty = expand(g, onlyNull);
        assertEquals(List.of("list", "list~empty"), empty.stream().map(e -> e.id).toList(),
                "only null rows show the empty text");
        assertEquals(List.of("list", "list~empty"),
                ListExpander.expand(g.elements, s -> null, k -> null).stream().map(e -> e.id).toList(),
                "a null row list shows the empty text");
    }

    @Test
    void slotsAreChecked() {
        Element list = list(null, null);
        list.list.slots = list.list.limit;
        assertEquals(List.of(), keys(gui(list)));
        list.list.slots = list.list.limit + 1;
        assertTrue(keys(gui(list)).contains("mygui.validation.list_slots"));
        list.list.slots = 0;
        assertTrue(keys(gui(list)).contains("mygui.validation.list_slots"));
    }

    @Test
    void thePreviewShowsFreeSlots() {
        Element list = list(null, null);
        list.list.slots = 5;
        Element button = child("c", ElementType.BUTTON, null);
        button.action = new Action(ActionType.CLOSE, null);
        button.action.confirm = "Hi {row.name} {player}";
        button.text = "go";
        GuiDefinition view = PreviewView.sample(gui(list, button));
        assertEquals(6, view.elements.size());
        assertEquals("Hi Notch Steve", view.find("c~0").orElseThrow().action.confirm);
        assertNotNull(view.find("c~0").orElseThrow().action);
        assertNull(view.find("c~4").orElseThrow().action);
    }

    @Test
    void thePreviewDoesNotCrashOnANegativeNestedRowIndex() {
        Element outer = list(null, null);
        outer.list.slots = 3;
        // A hand-edited file can carry this: a list scroll inside a slots list with a negative rowIndex.
        Element inner = new Element("inner", ElementType.SCROLL, new Rect(0, 0, 90, 40));
        inner.parent = "list";
        inner.list = new Element.ListConfig("rows", 5, 12);
        inner.rowIndex = -1;
        inner.action = new Action(ActionType.CLOSE, null);
        Element button = new Element("c", ElementType.BUTTON, new Rect(2, 3, 10, 10));
        button.parent = "inner";
        button.action = new Action(ActionType.CLOSE, null);
        GuiDefinition view = assertDoesNotThrow(() -> PreviewView.sample(gui(outer, inner, button)));
        assertNotNull(view.find("inner").orElseThrow().action,
                "a negative rowIndex is not a free slot, so the action stays");
    }

    @Test
    void onlyANumberThatMeansSomethingIsShownAsCount() {
        assertEquals("12", Element.Bindings.shownCount("12"));
        assertEquals("12", Element.Bindings.shownCount("0012"));
        for (String none : new String[]{null, "", "0", "1", "x", "-5", "12345", "1.5"}) assertNull(Element.Bindings.shownCount(none), none);
    }

    @Test
    void anEmptyListShowsItsTextUntilRowsArrive() {
        Element list = list(null, null);
        list.list.emptyText = "Nothing {player}";
        GuiDefinition g = gui(list, child("c", ElementType.LABEL, null));
        Element shown = expand(g, List.of()).stream().filter(e -> e.id.equals("list~empty")).findFirst().orElseThrow();
        assertEquals(ElementType.LABEL, shown.type);
        assertEquals("list", shown.parent);
        assertEquals("Nothing {player}", shown.text, "the view resolves it once, like every other label");
        assertNull(shown.action);
        assertTrue(expand(g, List.of(Map.of())).stream().noneMatch(e -> e.id.equals("list~empty")));
        list.list.emptyText = " ";
        assertTrue(expand(g, List.of()).stream().noneMatch(e -> e.id.equals("list~empty")));
    }

    @Test
    void rowCopyIdsStayDistinctWhenTemplateIdsDifferOnlyAfterCharacter30() {
        String shared = "a".repeat(30);
        // Templates that agree up to character 30, in 31- and 32-char ids
        List<String[]> pairs = List.of(new String[]{shared + "b", shared + "c"},
                new String[]{shared + "bx", shared + "cx"}, new String[]{shared + "xb", shared + "xc"});
        for (String[] pair : pairs) {
            for (int row = 0; row < Limits.MAX_LIST_LIMIT; row++) {
                String first = ListExpander.rowId(pair[0], row);
                String second = ListExpander.rowId(pair[1], row);
                assertTrue(first.length() <= 32, first);
                assertTrue(second.length() <= 32, second);
                assertNotEquals(first, second, pair[0] + " / " + pair[1] + " row " + row);
            }
        }
        String first = shared + "b";
        String second = shared + "c";
        List<Element> clones = expand(gui(list(null, null),
                        child(first, ElementType.LABEL, null), child(second, ElementType.LABEL, null)),
                List.of(Map.of(), Map.of(), Map.of())).stream().skip(1).toList();
        assertEquals(6, clones.size());
        assertEquals(6, clones.stream().map(e -> e.id).distinct().count(),
                "row clones of both templates must not share an id, or a click finds the wrong template");
        assertTrue(clones.stream().allMatch(e -> e.id.length() <= 32));
        assertEquals("c~0", ListExpander.rowId("c", 0), "short ids keep their current form");

        List<String> emptyIds = ListExpander.expand(List.of(longScroll(first), longScroll(second)), s -> List.of(), k -> null)
                .stream().map(e -> e.id).filter(id -> id.endsWith("~empty")).toList();
        assertEquals(2, emptyIds.size());
        assertNotEquals(emptyIds.get(0), emptyIds.get(1), "empty labels differ the same way");
        assertTrue(emptyIds.stream().allMatch(id -> id.length() <= 32));
    }

    @Test
    void rowCopyIdsStayDistinctWhenTemplateIdsDifferOnlyInTheDroppedMiddle() {
        // 32-char pair differing only at index 15, inside the segment plain head-plus-tail
        // truncation drops for ~0 (and a wider segment for ~empty)
        String first32 = "abcdefghijklmno1qrstuvwxyzabcdef";
        String second32 = "abcdefghijklmno2qrstuvwxyzabcdef";
        String first31 = first32.substring(0, 31);
        String second31 = second32.substring(0, 31);
        for (String[] pair : List.of(new String[]{first32, second32}, new String[]{first31, second31})) {
            assertEquals(1, java.util.stream.IntStream.range(0, Math.min(pair[0].length(), pair[1].length()))
                    .filter(i -> pair[0].charAt(i) != pair[1].charAt(i)).count(),
                    "the pair differs only in the dropped middle");
            for (int row = 0; row < Limits.MAX_LIST_LIMIT; row++) {
                String first = ListExpander.rowId(pair[0], row);
                String second = ListExpander.rowId(pair[1], row);
                assertTrue(first.length() <= 32, first);
                assertTrue(second.length() <= 32, second);
                assertNotEquals(first, second, pair[0] + " / " + pair[1] + " row " + row);
            }
        }
        List<Element> clones = expand(gui(list(null, null),
                        child(first32, ElementType.LABEL, null), child(second32, ElementType.LABEL, null)),
                List.of(Map.of(), Map.of(), Map.of())).stream().skip(1).toList();
        assertEquals(6, clones.size());
        assertEquals(6, clones.stream().map(e -> e.id).distinct().count(),
                "row clones of both templates must not share an id, or a click finds the wrong template");
        assertTrue(clones.stream().allMatch(e -> e.id.length() <= 32));
        assertEquals("c~0", ListExpander.rowId("c", 0), "short ids keep their current form");

        for (String[] pair : List.of(new String[]{first32, second32}, new String[]{first31, second31})) {
            List<String> emptyIds = ListExpander.expand(List.of(longScroll(pair[0]), longScroll(pair[1])), s -> List.of(), k -> null)
                    .stream().map(e -> e.id).filter(id -> id.endsWith("~empty")).toList();
            assertEquals(2, emptyIds.size());
            assertNotEquals(emptyIds.get(0), emptyIds.get(1), "empty labels differ the same way: " + pair[0].length());
            assertTrue(emptyIds.stream().allMatch(id -> id.length() <= 32));
        }
    }

    private static Element longScroll(String id) {
        Element s = new Element(id, ElementType.SCROLL, new Rect(0, 0, 100, 50));
        s.list = new Element.ListConfig("rows", 50, 20);
        s.list.emptyText = "Nothing";
        return s;
    }

    @Test
    void theEmptyTextPassesTheSameChecksAsOtherTexts() {
        Element list = list(null, null);
        list.list.emptyText = "x".repeat(Limits.MAX_TEXT_LENGTH + 1);
        assertTrue(keys(gui(list)).contains("mygui.validation.text_length"));
        list.list.emptyText = "{row.name}";
        assertTrue(keys(gui(list)).contains("mygui.validation.placeholder_row_outside"));
    }

    private static List<String> keys(GuiDefinition g) {
        return GuiValidator.validate(g, null, null).stream().map(i -> i.key()).toList();
    }

    private static Element toggle(Consumer<Element.Bindings> setup) {
        Element e = new Element("e", ElementType.TOGGLE, new Rect(0, 0, 10, 10));
        e.bind = new Element.Bindings();
        setup.accept(e.bind);
        return e;
    }

    // ---- Grid

    @Test
    void rowsFillLinesLeftToRight() {
        GuiDefinition g = gui(list(2, 30), child("c", ElementType.LABEL, null));
        List<Element> out = expand(g, FIVE);
        int[][] expected = {{2, 3}, {32, 3}, {2, 23}, {32, 23}, {2, 43}};
        for (int i = 0; i < 5; i++) {
            Rect r = out.get(i + 1).rect;
            assertEquals(expected[i][0], r.x, "x" + i);
            assertEquals(expected[i][1], r.y, "y" + i);
        }
    }

    @Test
    void scrollingCountsLinesNotRows() {
        GuiDefinition g = gui(list(2, 30), child("c", ElementType.LABEL, null));
        g.elements = new ArrayList<>(expand(g, FIVE));
        // Last line ends at 43 + 10, the scroll area at 50
        assertEquals(3, g.scrollMax(g.find("list").orElseThrow()));
    }

    @Test
    void oversizedGridValuesAreClamped() {
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 0; i < 40; i++) rows.add(Map.of());
        List<Element> out = expand(gui(list(100000, Integer.MAX_VALUE), child("c", ElementType.LABEL, null)), rows);
        assertEquals(41, out.size(), "every row still shows");
        // Width clamps to 512, so the second row sits at 2 + 512 instead of wrapping negative
        assertEquals(2 + Limits.MAX_GUI_WIDTH, out.get(2).rect.x);
        assertEquals(3, out.get(2).rect.y);
        // Columns clamp to 32, so row 32 starts the second line
        assertEquals(2, out.get(33).rect.x);
        assertEquals(23, out.get(33).rect.y);
        assertTrue(out.stream().skip(1).allMatch(e -> e.rect.x >= 0 && e.rect.y >= 0), "no wrapped coordinates");
    }

    @Test
    void aGridWithoutWidthStaysAList() {
        for (Integer[] bad : new Integer[][]{{3, null}, {3, 0}, {3, -5}, {1, 30}, {null, 30}, {0, 30}}) {
            List<Element> out = expand(gui(list(bad[0], bad[1]), child("c", ElementType.LABEL, null)), FIVE);
            assertEquals(2, out.get(2).rect.x);
            assertEquals(23, out.get(2).rect.y);
        }
    }

    @Test
    void thePreviewUsesTheGridAndSampleItems() {
        GuiDefinition view = PreviewView.sample(gui(list(2, 30), child("c", ElementType.ITEM, "{row.item}")));
        assertEquals(32, view.find("c~1").orElseThrow().rect.x);
        assertEquals("minecraft:diamond", view.find("c~0").orElseThrow().item);
        assertEquals("minecraft:emerald", view.find("c~1").orElseThrow().item);
    }

    @Test
    void thePreviewShowsABoundItem() {
        Element item = new Element("i", ElementType.ITEM, new Rect(0, 0, 10, 10));
        item.bind = new Element.Bindings();
        item.bind.item = "ext:demo.item";
        GuiDefinition view = PreviewView.sample(gui(item));
        assertTrue(Ids.isResource(view.find("i").orElseThrow().item));
        assertNull(view.find("i").orElseThrow().bind);
    }

    @Test
    void thePreviewResolvesRowBindsAgainstTheSampleRow() {
        Element item = child("c", ElementType.ITEM, "{row.item}");
        item.bind = new Element.Bindings();
        item.bind.count = "row.rank";
        item.bind.selected = "row.rank";
        item.bind.selectedValue = "2";
        item.bind.enabled = "row.rank";
        GuiDefinition view = PreviewView.sample(gui(list(null, null), item));
        assertEquals("2", view.find("c~1").orElseThrow().count);
        assertEquals(true, view.find("c~1").orElseThrow().selected);
        assertEquals(true, view.find("c~1").orElseThrow().disabled);
        assertNull(view.find("c~0").orElseThrow().count);
        assertNull(view.find("c~0").orElseThrow().selected);
        assertEquals("3", view.find("c~2").orElseThrow().count);
        assertNull(view.find("c~2").orElseThrow().selected);
    }

    @Test
    void thePreviewKeepsTheAuthoredVariantWhenTheRealVariantIsNull() {
        Element button = new Element("b", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        button.style().variant = "success";
        button.bind = new Element.Bindings();
        button.bind.variant = "ext:demo.state";
        Map<String, String> real = new HashMap<>();
        real.put("ext:demo.state", null);
        assertEquals("success", PreviewView.sample(gui(button), real).find("b").orElseThrow().style().variant,
                "a null real value leaves the authored variant in place");
        assertEquals("danger", PreviewView.sample(gui(button), Map.of("ext:demo.state", "danger")).find("b").orElseThrow().style().variant);
        assertNull(PreviewView.sample(gui(button), Map.of("ext:demo.state", "bogus")).find("b").orElseThrow().style().variant);
    }

    @Test
    void thePreviewAppliesSampleRowBindVisible() {
        Element held = child("c", ElementType.LABEL, null);
        held.bind = new Element.Bindings();
        held.bind.visible = "row.name";
        GuiDefinition hidden = PreviewView.sample(gui(list(null, null), held));
        assertTrue(hidden.find("c~0").isEmpty(), "row.name is Notch, not true");
        assertTrue(hidden.find("c~1").isEmpty());
        assertTrue(hidden.find("c~2").isEmpty());
        assertTrue(hidden.find("list").isPresent());

        Element unknown = child("c", ElementType.LABEL, null);
        unknown.bind = new Element.Bindings();
        unknown.bind.visible = "row.missing";
        GuiDefinition shown = PreviewView.sample(gui(list(null, null), unknown));
        assertTrue(shown.find("c~0").isPresent(), "a field the sample rows do not hold stays shown");
        assertTrue(shown.find("c~2").isPresent());

        Element slots = list(null, null);
        slots.list.slots = 5;
        Element slotChild = child("c", ElementType.LABEL, null);
        slotChild.bind = new Element.Bindings();
        slotChild.bind.visible = "row.name";
        GuiDefinition slotted = PreviewView.sample(gui(slots, slotChild));
        assertTrue(slotted.find("c~0").isEmpty());
        assertTrue(slotted.find("c~3").isPresent(), "an empty sample row holds no field");
        assertTrue(slotted.find("c~4").isPresent());

        Element scalar = child("c", ElementType.LABEL, null);
        scalar.bind = new Element.Bindings();
        scalar.bind.visible = "ext:demo.on";
        GuiDefinition g = gui(list(null, null), scalar);
        assertTrue(PreviewView.sample(g, Map.of("ext:demo.on", "false")).find("c~0").isEmpty());
        assertTrue(PreviewView.sample(g, Map.of("ext:demo.on", "true")).find("c~0").isPresent());
    }

    @Test
    void columnRules() {
        assertEquals(List.of(), keys(gui(list(null, null))));
        assertEquals(List.of(), keys(gui(list(1, null))));
        assertEquals(List.of(), keys(gui(list(Limits.MAX_LIST_COLUMNS, 1))));
        assertEquals(List.of(), keys(gui(list(2, Limits.MAX_GUI_WIDTH))));
        assertEquals(List.of("mygui.validation.list_columns"), keys(gui(list(0, null))));
        assertEquals(List.of("mygui.validation.list_columns"), keys(gui(list(Limits.MAX_LIST_COLUMNS + 1, 10))));
        assertEquals(List.of("mygui.validation.list_column_width"), keys(gui(list(2, null))));
        assertEquals(List.of("mygui.validation.list_column_width"), keys(gui(list(2, 0))));
        assertEquals(List.of("mygui.validation.list_column_width"), keys(gui(list(2, Limits.MAX_GUI_WIDTH + 1))));
    }

    // ---- Items from a row

    @Test
    void aBadRowItemLeavesTheRowEmpty() {
        List<Element> out = expand(gui(list(null, null), child("c", ElementType.ITEM, "{row.item}")), FIVE);
        assertEquals("minecraft:dirt", out.get(1).item);
        assertNull(out.get(2).item, "invalid");
        assertNull(out.get(3).item, "missing");
        assertNull(out.get(4).item, "path escape");
        assertEquals("a:b", out.get(5).item);
    }

    @Test
    void aFixedItemStaysOnEveryRow() {
        List<Element> out = expand(gui(list(null, null), child("c", ElementType.ITEM, "minecraft:stone")), FIVE);
        assertEquals("minecraft:stone", out.get(3).item);
    }

    @Test
    void rowItemsOnlyWorkOnListTemplates() {
        assertEquals(List.of(), keys(gui(list(null, null), child("c", ElementType.ITEM, "{row.item}"))));
        assertEquals(List.of("mygui.validation.item"), keys(gui(list(null, null), child("c", ElementType.LABEL, "{row.item}"))));

        Element outside = new Element("o", ElementType.ITEM, new Rect(0, 0, 10, 10));
        outside.item = "{row.item}";
        assertEquals(List.of("mygui.validation.item"), keys(gui(outside)));

        Element plainScroll = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 50));
        assertEquals(List.of("mygui.validation.item"), keys(gui(plainScroll, child("c", ElementType.ITEM, "{row.item}"))));

        for (String bad : List.of("{param.x}", "{row.}", "minecraft:{row.item}", "{row.a}{row.b}", "{ext:demo.x}"))
            assertEquals(List.of("mygui.validation.item"), keys(gui(list(null, null), child("c", ElementType.ITEM, bad))), bad);
    }

    // ---- Tooltips

    @Test
    void cleanTooltipKeepsOnlyLineBreaks() {
        assertEquals("a\nb c", Placeholders.cleanTooltip("  §1a\n\tb\u0000 &2c\r "));
        assertEquals("", Placeholders.cleanTooltip(null));
        assertEquals("a b", Placeholders.clean("a\nb"));
    }

    @Test
    void hexColourCodesLeaveNoPrefixBehind() {
        assertEquals("Hello", Placeholders.clean("§x§F§F§0§0§0§0Hello"));
        assertEquals("Hello", Placeholders.cleanTooltip("§x§F§F§0§0§0§0Hello"));
        assertEquals("Hello", Placeholders.clean("&x&F&F&0&0&0&0Hello"));
        assertEquals("Hello", Placeholders.cleanTooltip("&x&F&F&0&0&0&0Hello"));
        assertEquals("Hello", Placeholders.clean("§X§f§f§0§0§0§0Hello"));
        assertEquals("Hello", Placeholders.clean("§xFF0000Hello"));
        assertEquals("Hello", Placeholders.clean("&#FF0000Hello"));
        assertEquals("Hello", Placeholders.cleanTooltip("§#FF0000Hello"));
        assertEquals("example text x", Placeholders.clean("example text x"));
        assertEquals("example text x", Placeholders.cleanTooltip("example text x"));
    }

    @Test
    void replaceTooltipCapsLines() {
        String many = "x\n".repeat(Limits.MAX_TOOLTIP_LINES - 1) + "x";
        assertEquals(many, Placeholders.replaceTooltip("{k}", k -> many));
        assertEquals(Limits.MAX_TOOLTIP_LINES, Placeholders.replaceTooltip("{k}\nend", k -> many).split("\n", -1).length);
        assertEquals(Limits.MAX_TOOLTIP_LINES, Placeholders.replaceTooltip("a\n".repeat(30), k -> null).split("\n", -1).length);
        assertEquals("{left}", Placeholders.replaceTooltip("{left}", k -> null));
        assertNull(Placeholders.replaceTooltip(null, k -> ""));
    }

    @Test
    void thePreviewCapsTooltipLinesLikeThePlayerView() {
        Element e = new Element("e", ElementType.LABEL, new Rect(0, 0, 10, 10));
        e.tooltip = "a\n".repeat(30) + "a";
        assertEquals(List.of(), keys(gui(e)), "31 short lines fit the 256-char validator limit");
        String tooltip = PreviewView.sample(gui(e)).find("e").orElseThrow().tooltip;
        assertEquals(Limits.MAX_TOOLTIP_LINES, tooltip.split("\n", -1).length);

        Element filled = new Element("e", ElementType.LABEL, new Rect(0, 0, 10, 10));
        filled.tooltip = "{ext:demo.t}\nend";
        String filledTooltip = PreviewView.sample(gui(filled), Map.of("ext:demo.t", "x\n".repeat(30)))
                .find("e").orElseThrow().tooltip;
        assertEquals(Limits.MAX_TOOLTIP_LINES, filledTooltip.split("\n", -1).length,
                "lines a filled value brings in count towards the cap");
    }

    @Test
    void rowTooltipsKeepLineBreaks() {
        Element c = child("c", ElementType.LABEL, null);
        c.tooltip = "{row.t}";
        List<Element> out = expand(gui(list(null, null), c), List.of(Map.of("t", "a\nb")));
        assertEquals("a\nb", out.get(1).tooltip);
    }

    // ---- bind

    @Test
    void bindKeysNeedAKnownKind() {
        for (String ok : List.of("ext:demo.on", "param.bot", "online", "stat:deaths", "player"))
            assertEquals(List.of(), keys(gui(toggle(b -> b.value = ok))), ok);
        for (String bad : List.of("", "has space", "{param.x}", "nope", "input.e", "ext:BAD.x", "param.", "x".repeat(65)))
            assertFalse(keys(gui(toggle(b -> b.value = bad))).isEmpty(), bad);
    }

    @Test
    void rowKeysOnlyInsideLists() {
        assertEquals(List.of("mygui.validation.placeholder_row_outside"), keys(gui(toggle(b -> b.value = "row.x"))));
        Element inside = toggle(b -> b.value = "row.x");
        inside.parent = "list";
        assertEquals(List.of(), keys(gui(list(null, null), inside)));
        Element plain = toggle(b -> b.visible = "row.x");
        plain.parent = "list";
        Element scroll = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 50));
        assertEquals(List.of("mygui.validation.placeholder_row_outside"), keys(gui(scroll, plain)));
    }

    @Test
    void unknownExtensionsAreRefusedWhereTheServerKnowsThem() {
        ValidationContext context = new ValidationContext(null, null, null, null, null, null, ns -> ns.equals("demo"));
        assertEquals(List.of(), GuiValidator.validate(gui(toggle(b -> b.value = "ext:demo.x")), context));
        assertEquals("mygui.validation.ext_unknown", GuiValidator.validate(gui(toggle(b -> b.value = "ext:other.x")), context).getFirst().key());
    }

    @Test
    void bindFitsTheElementType() {
        record Case(ElementType type, Consumer<Element.Bindings> set, boolean ok, String inputType) {}
        for (Case c : List.of(
                new Case(ElementType.SLIDER, b -> b.value = "param.x", true, null),
                new Case(ElementType.TOGGLE, b -> b.value = "param.x", true, null),
                new Case(ElementType.TEXT_INPUT, b -> b.value = "param.x", true, null),
                new Case(ElementType.LABEL, b -> b.value = "param.x", false, null),
                new Case(ElementType.SLIDER, b -> b.min = "param.x", true, null),
                new Case(ElementType.TEXT_INPUT, b -> b.max = "param.x", false, null),
                new Case(ElementType.TOGGLE, b -> b.max = "param.x", false, null),
                new Case(ElementType.LABEL, b -> b.visible = "param.x", true, null),
                new Case(ElementType.PANEL, b -> b.visible = "param.x", true, null),
                new Case(ElementType.BUTTON, b -> b.icon = "param.x", true, null),
                new Case(ElementType.IMAGE, b -> b.icon = "param.x", true, null),
                new Case(ElementType.LABEL, b -> b.icon = "param.x", false, null),
                new Case(ElementType.LABEL, b -> b.item = "param.x", false, null))) {
            Element e = new Element("e", c.type, new Rect(0, 0, 10, 10));
            e.bind = new Element.Bindings();
            c.set.accept(e.bind);
            assertEquals(c.ok ? List.of() : List.of("mygui.validation.bind_type"), keys(gui(e)), c.type.toString());
        }
    }

    @Test
    void aNumberFieldTakesABoundRange() {
        Element e = new Element("e", ElementType.TEXT_INPUT, new Rect(0, 0, 10, 10));
        e.inputType = InputRules.INTEGER;
        e.min = 1.0;
        e.max = 5.0;
        e.bind = new Element.Bindings();
        e.bind.max = "param.x";
        assertEquals(List.of(), keys(gui(e)));
    }

    @Test
    void anItemMayLeaveItsIdToTheBinding() {
        Element item = new Element("i", ElementType.ITEM, new Rect(0, 0, 10, 10));
        assertEquals(List.of("mygui.validation.item"), keys(gui(item)));
        item.bind = new Element.Bindings();
        assertEquals(List.of("mygui.validation.item"), keys(gui(item)));
        item.bind.item = "ext:demo.item";
        assertEquals(List.of(), keys(gui(item)));
    }

    @Test
    void aBoundValueMayPersist() {
        Element e = new Element("e", ElementType.SLIDER, new Rect(0, 0, 10, 10));
        e.persist = true;
        e.bind = new Element.Bindings();
        e.bind.value = "param.x";
        assertEquals(List.of(), keys(gui(e)));
    }

    @Test
    void anEmptyBindIsFine() {
        assertEquals(List.of(), keys(gui(toggle(b -> { }))));
    }

    // ---- Hidden stack containers

    @Test
    void aHiddenPanelHidesItsStackMembers() {
        Element box = panel("box");
        box.hidden = true;
        Element m1 = member("m1", "box");
        Element m2 = member("m2", "box");
        Element inner = new Element("inner", ElementType.LABEL, new Rect(0, 0, 10, 10));
        inner.parent = "m1";
        Element free = new Element("free", ElementType.LABEL, new Rect(0, 0, 10, 10));
        List<Element> all = List.of(box, m1, m2, inner, free);
        assertEquals(Set.of("box", "m1", "m2", "inner"), ListExpander.hiddenIds(all),
                "panel members have no parent, so hiding has to follow stackIn");
        assertEquals(List.of("free"), ListExpander.withoutHidden(all).stream().map(e -> e.id).toList());
    }

    @Test
    void thePreviewLeavesOutTheMembersOfAHiddenPanelWithIt() {
        Element box = panel("box");
        box.hidden = true;
        Element free = new Element("free", ElementType.LABEL, new Rect(0, 0, 10, 10));
        GuiDefinition view = PreviewView.sample(gui(box, member("m1", "box"), member("m2", "box"), free));
        assertTrue(view.find("box").isEmpty());
        assertTrue(view.find("m1").isEmpty(), "a member of a hidden panel must not float in the preview");
        assertTrue(view.find("m2").isEmpty());
        assertTrue(view.find("free").isPresent());
    }

    @Test
    void thePreviewLeavesOutTheMembersOfABoundAwayPanelWithIt() {
        Element box = panel("box");
        box.bind = new Element.Bindings();
        box.bind.visible = "ext:demo.on";
        GuiDefinition g = gui(box, member("m1", "box"), member("m2", "box"));
        GuiDefinition hidden = PreviewView.sample(g, Map.of("ext:demo.on", "false"));
        assertTrue(hidden.find("box").isEmpty());
        assertTrue(hidden.find("m1").isEmpty());
        assertTrue(hidden.find("m2").isEmpty());
        GuiDefinition shown = PreviewView.sample(g, Map.of("ext:demo.on", "true"));
        assertTrue(shown.find("m1").isPresent(), "a shown panel keeps its members");
        assertTrue(shown.find("m2").isPresent());
    }
}
