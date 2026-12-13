package io.zfzfg.mygui.client.core;

import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What the value picker offers, typing a placeholder, list columns and saved blocks. */
class ValueCatalogTest {
    private static final ValueCatalog CATALOG = ValueCatalog.of(JsonParser.parseString("""
            {"sources":{"online_players":["rank","name","ping"],"none":[]},"papi":["vault_eco_balance","*"],"papiEnabled":true}
            """).getAsJsonObject());

    private static GuiDefinition gui() {
        GuiDefinition g = new GuiDefinition();
        g.id = "g";
        g.size = new GuiDefinition.Size(200, 200);
        return g;
    }

    @Test
    void theOrderedListCoversEveryBuiltInValue() {
        Set<String> expected = new HashSet<>(Placeholders.BUILT_IN_SCALARS);
        Placeholders.SUPPORTED_STATS.forEach(stat -> expected.add("stat:" + stat));
        assertEquals(expected, new HashSet<>(ValueCatalog.BUILT_IN));
    }

    @Test
    void aRowSeesTheColumnsOfItsSourceFirst() {
        GuiDefinition g = gui();
        Element list = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 100));
        list.list = new Element.ListConfig("online_players", 5, 12);
        Element row = new Element("row", ElementType.LABEL, new Rect(0, 0, 50, 10));
        row.parent = "list";
        g.elements.addAll(List.of(list, row));
        assertEquals(List.of("row.rank", "row.name", "row.ping", "player"), CATALOG.keysFor(g, row).subList(0, 4));
        assertFalse(CATALOG.keysFor(g, list).contains("row.rank"), "outside a row there is no row value");
    }

    @Test
    void releasedPapiEntriesAreListedButAWildcardIsNot() {
        List<String> keys = CATALOG.keysFor(gui(), null);
        assertTrue(keys.contains("papi:vault_eco_balance"));
        assertFalse(keys.contains("papi:*"));
        assertFalse(ValueCatalog.EMPTY.keysFor(gui(), null).stream().anyMatch(Placeholders::isPapi));
        assertTrue(CATALOG.isPapiEnabled());
    }

    @Test
    void textsCanReadEveryFieldButCommandsOnlyFixedFormats() {
        GuiDefinition g = gui();
        Element slider = new Element("amount", ElementType.SLIDER, new Rect(0, 0, 10, 10));
        Element text = new Element("note", ElementType.TEXT_INPUT, new Rect(0, 0, 10, 10));
        Element label = new Element("l", ElementType.LABEL, new Rect(0, 0, 10, 10));
        g.elements.addAll(List.of(slider, text, label));
        assertTrue(CATALOG.keysFor(g, label).containsAll(List.of("input.amount", "input.note")));
        assertEquals(List.of("input.amount"), ValueCatalog.commandKeys(g));
        assertFalse(CATALOG.keysFor(g, text).contains("input.amount"), "a start value can't follow a field");
    }

    @Test
    void paramsOnlyInResolvedBindFieldsOrPlaceholderAreOfferedElsewhere() {
        // bind.enabled is resolved by the server as a bare key, like the other bind fields.
        for (String field : List.of(BindFields.SELECTED, BindFields.ENABLED, BindFields.VARIANT, BindFields.COUNT)) {
            GuiDefinition g = gui();
            ElementType type = BindFields.COUNT.equals(field) ? ElementType.ITEM : ElementType.BUTTON;
            Element bound = new Element("bound", type, new Rect(0, 0, 10, 10));
            BindFields.set(bound, field, "param.shipping");
            Element other = new Element("other", ElementType.LABEL, new Rect(0, 20, 10, 10));
            g.elements.addAll(List.of(bound, other));
            assertTrue(CATALOG.keysFor(g, other).contains("param.shipping"), field);
            assertTrue(CATALOG.callArgKeys(g, other).contains("param.shipping"), field);
        }

        // A text input's placeholder text is resolved the same way as its text.
        GuiDefinition g = gui();
        Element input = new Element("name", ElementType.TEXT_INPUT, new Rect(0, 0, 10, 10));
        input.placeholder = "Ship to {param.shipping}";
        Element other = new Element("other", ElementType.LABEL, new Rect(0, 20, 10, 10));
        g.elements.addAll(List.of(input, other));
        assertTrue(CATALOG.keysFor(g, other).contains("param.shipping"), "placeholder");
        assertTrue(CATALOG.callArgKeys(g, other).contains("param.shipping"), "placeholder");

        // selectedValue is literal comparison text, not a resolved key, so it stays unoffered.
        GuiDefinition g2 = gui();
        Element tab = new Element("tab", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        BindFields.set(tab, BindFields.SELECTED_VALUE, "param.shipping");
        Element other2 = new Element("other2", ElementType.LABEL, new Rect(0, 20, 10, 10));
        g2.elements.addAll(List.of(tab, other2));
        assertFalse(CATALOG.keysFor(g2, other2).contains("param.shipping"), "selectedValue stays excluded");
        assertFalse(CATALOG.callArgKeys(g2, other2).contains("param.shipping"), "selectedValue stays excluded");
    }

    @Test
    void columnsFallBackToTheCommonOnes() {
        assertEquals(List.of("rank", "name", "ping"), CATALOG.columns("online_players"));
        assertEquals(List.of("rank", "name", "value"), CATALOG.columns("none"));
        assertEquals(List.of("rank", "name", "value"), CATALOG.columns("unknown"));
    }

    @Test
    void damagedCatalogsAreTolerated() {
        for (String json : List.of("{}", "{\"sources\":5,\"papi\":{},\"papiEnabled\":\"no\"}", "{\"sources\":{\"a\":[1,{},null,\"bad key!\"]},\"papi\":[null]}")) {
            ValueCatalog catalog = ValueCatalog.of(JsonParser.parseString(json).getAsJsonObject());
            assertFalse(catalog.keysFor(gui(), null).isEmpty(), json);
        }
        assertSame(ValueCatalog.EMPTY, ValueCatalog.of(null));
    }

    @Test
    void anOpenBraceAtTheCursorIsTyping() {
        ValueCatalog.Typing typing = ValueCatalog.typingAt("Hi {onl", 7);
        assertEquals(new ValueCatalog.Typing(3, "onl"), typing);
        assertEquals("Hi {online} there", typing.apply("Hi {onl there", 7, "online"));
        assertEquals(List.of("online"), typing.matches(List.of("player", "online")));
        assertEquals(new ValueCatalog.Typing(0, ""), ValueCatalog.typingAt("{", 1));
    }

    @Test
    void cursorInsideAClosedPlaceholderReplacesTheWholeSpan() {
        ValueCatalog.Typing typing = ValueCatalog.typingAt("{online}", 4);
        assertEquals(new ValueCatalog.Typing(0, "onl"), typing);
        assertEquals("{online}", typing.apply("{online}", 4, "online"), "the rest after the cursor is not duplicated");
        assertEquals("{player}", typing.apply("{online}", 4, "player"));
        assertEquals("{player}", new ValueCatalog.Typing(0, "onl").apply("{online}", 4, "player"), "apply alone replaces the span");
        assertEquals("{player} next", typing.apply("{online} next", 4, "player"));
        assertEquals("Hi {player} there", ValueCatalog.typingAt("Hi {online} there", 7).apply("Hi {online} there", 7, "player"));
        assertEquals("{player}", ValueCatalog.typingAt("{online}", 7).apply("{online}", 7, "player"), "cursor right before the closing brace");
        assertEquals("{online}", ValueCatalog.typingAt("{}", 1).apply("{}", 1, "online"), "cursor right after the opening brace");
        // Still open: what follows a space stays where it is.
        assertEquals("Hi {online} there", ValueCatalog.typingAt("Hi {onl", 7).apply("Hi {onl there", 7, "online"));
    }

    @Test
    void anythingElseIsNotTyping() {
        assertNull(ValueCatalog.typingAt("no brace", 3));
        assertNull(ValueCatalog.typingAt("{online} next", 13), "the placeholder is closed");
        assertNull(ValueCatalog.typingAt("{on line", 7), "a space ends it");
        assertNull(ValueCatalog.typingAt("{online", 0));
        assertNull(ValueCatalog.typingAt("x", 5));
        assertNull(ValueCatalog.typingAt(null, 0));
    }

    // ── EditorState ──────────────────────────────────────────────────────────

    @Test
    void theFirstSourceBringsOneLabelPerColumn() {
        EditorState doc = new EditorState(gui());
        Element scroll = doc.add(ElementType.SCROLL, 60, 50, "");
        doc.setListSource(scroll, "online_players", List.of("rank", "name", "ping", "world"));
        List<Element> cells = doc.gui().elements.stream().filter(e -> scroll.id.equals(e.parent)).toList();
        assertEquals(List.of("{row.rank}", "{row.name}", "{row.ping}"), cells.stream().map(e -> e.text).toList(), "at most three, the others are in the picker");
        assertTrue(cells.getFirst().rect.w < cells.get(1).rect.w, "a rank needs less room than a name");
        for (Element cell : cells) {
            assertTrue(cell.rect.x >= scroll.rect.x && cell.rect.right() <= scroll.rect.right(), cell.id);
            assertTrue(doc.issuesOf(cell.id).isEmpty(), cell.id);
        }
        assertEquals("online_players", scroll.list.source);
    }

    @Test
    void aListWithARowKeepsIt() {
        EditorState doc = new EditorState(gui());
        Element scroll = doc.add(ElementType.SCROLL, 60, 50, "");
        doc.setListSource(scroll, "top_kills", List.of("rank", "name", "value"));
        int size = doc.gui().elements.size();
        doc.setListSource(scroll, "top_deaths", List.of("rank", "name", "value"));
        assertEquals(size, doc.gui().elements.size());
        assertEquals("top_deaths", scroll.list.source);
    }

    @Test
    void aSourceWithoutColumnsGetsTheStarterRow() {
        EditorState doc = new EditorState(gui());
        Element scroll = doc.add(ElementType.SCROLL, 60, 50, "");
        doc.setListSource(scroll, "x", List.of());
        assertEquals(2, doc.gui().elements.size());
    }

    @Test
    void aPastedButtonReadsItsOwnCopyOfTheField() {
        GuiDefinition g = gui();
        Element slider = new Element("amount", ElementType.SLIDER, new Rect(0, 0, 10, 10));
        Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
        button.action = new Action(ActionType.RUN_PLAYER, null);
        button.action.command = "give {input.amount} {input.other}";
        button.text = "{input.amount}";
        g.elements.addAll(List.of(slider, button));
        EditorState doc = new EditorState(g);
        doc.select("amount", false);
        doc.select("b", true);
        doc.copy();
        doc.paste();
        Element newSlider = g.elements.get(2), newButton = g.elements.get(3);
        assertNotEquals("amount", newSlider.id);
        assertEquals("give {input." + newSlider.id + "} {input.other}", newButton.action.command);
        assertEquals("{input." + newSlider.id + "}", newButton.text);
        assertEquals("give {input.amount} {input.other}", button.action.command, "the original stays");
    }

    @Test
    void anElementFromAnotherGuiLosesAParentThatIsNotHere() {
        EditorState doc = new EditorState(gui());
        Element orphan = new Element("o", ElementType.LABEL, new Rect(0, 0, 10, 10));
        orphan.parent = "elsewhere";
        doc.insert(List.of(orphan));
        assertNull(doc.gui().elements.getFirst().parent);
        doc.insert(List.of());
        assertEquals(1, doc.gui().elements.size());
    }

    @Test
    void recentValuesAreRememberedAndLimited() {
        EditorSettings settings = new EditorSettings();
        for (int i = 0; i < EditorSettings.MAX_RECENT_VALUES + 2; i++) settings.addRecentValue("k" + i);
        settings.addRecentValue("k3");
        assertEquals("k3", settings.recentValues.getFirst());
        assertEquals(EditorSettings.MAX_RECENT_VALUES, settings.recentValues.size());
        EditorSettings again = EditorSettings.parse(settings.toJson().toString());
        assertEquals(settings.recentValues, again.recentValues);
        assertTrue(EditorSettings.parse("{\"recentValues\":[1,\"bad key!\",null]}").recentValues.stream().noneMatch(v -> v.contains(" ")));
    }

    // ── Blocks ───────────────────────────────────────────────────────────────

    @Test
    void blocksRoundTripWithoutOverwriting(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir.resolve("blocks"));
        assertEquals(List.of(), store.names());
        Element label = new Element("Geld Zeile!", ElementType.LABEL, new Rect(1, 2, 3, 4));
        String first = store.save(label.id, List.of(label));
        String second = store.save(label.id, List.of(label));
        assertNotEquals(first, second);
        assertEquals(List.of(first, second), store.names());
        assertEquals(new Rect(1, 2, 3, 4).w, store.load(first).getFirst().rect.w);
        store.delete(first);
        assertEquals(List.of(second), store.names());
    }

    @Test
    void blockSaveLeavesNoTemporaryFile(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir);
        Element label = new Element("Geld Zeile!", ElementType.LABEL, new Rect(1, 2, 3, 4));
        String name = store.save(label.id, List.of(label));
        try (var files = Files.list(dir)) {
            assertEquals(List.of(dir.resolve(name + ".json")), files.toList());
        }
        assertEquals(List.of(name), store.names());
        assertEquals(1, store.load(name).size());
        // A temp file left behind by a crash during a later save is not a listed block.
        Files.writeString(dir.resolve("half.json.tmp"), "[{");
        assertEquals(List.of(name), store.names());
    }

    @Test
    void aBrokenBlockYieldsNothingAndStaysInPlace(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir);
        for (String content : List.of("{ nope", "{}", "5")) {
            Files.writeString(dir.resolve("bad.json"), content);
            assertEquals(List.of(), store.load("bad"), content);
            assertEquals(content, Files.readString(dir.resolve("bad.json")));
        }
        Files.writeString(dir.resolve("mixed.json"), "[null,{\"id\":\"ok\",\"type\":\"label\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1}},{\"type\":\"label\"}]");
        assertEquals(1, store.load("mixed").size());
        assertEquals(List.of(), store.load("../evil"));
        assertEquals(List.of(), store.load("missing"));
        store.delete("../evil");
        Files.writeString(dir.resolve("NOT VALID.json"), "[]");
        assertFalse(store.names().contains("NOT VALID"));
    }

    @Test
    void aDirectoryWithAJsonSuffixIsNotListedAsABlock(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir);
        Files.createDirectory(dir.resolve("dirblock.json"));
        Files.writeString(dir.resolve("realblock.json"), "[]");
        Files.writeString(dir.resolve("testblock.json"), "[]");
        assertEquals(List.of("realblock", "testblock"), store.names());
    }

    @Test
    void unusableBlockEntriesAreSkippedIndividually(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir);
        String valid = "{\"id\":\"%s\",\"type\":\"label\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1}}";
        String badRect = "{\"id\":\"badrect\",\"type\":\"label\",\"rect\":{\"x\":\"no\",\"y\":0,\"w\":1,\"h\":1}}";
        Files.writeString(dir.resolve("mixed.json"),
                "[" + valid.formatted("first") + ",\"garbage\",42," + badRect + "," + valid.formatted("second") + "]");
        List<Element> loaded = store.load("mixed");
        assertEquals(List.of("first", "second"), loaded.stream().map(e -> e.id).toList());
    }

    @Test
    void wrongTypedNumberAndBooleanBlockEntriesAreSkipped(@TempDir Path dir) throws Exception {
        BlockStore store = new BlockStore(dir);
        String valid = "{\"id\":\"%s\",\"type\":\"label\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1}}";
        String stringStep = "{\"id\":\"stringstep\",\"type\":\"slider\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1},\"step\":\"10\"}";
        String stringChecked = "{\"id\":\"stringchecked\",\"type\":\"toggle\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1},\"checked\":\"yes\"}";
        String fractionalRect = "{\"id\":\"fractionalrect\",\"type\":\"label\",\"rect\":{\"x\":1.9,\"y\":0,\"w\":1,\"h\":1}}";
        String overflowRect = "{\"id\":\"overflowrect\",\"type\":\"label\",\"rect\":{\"x\":9999999999,\"y\":0,\"w\":1,\"h\":1}}";
        String fractionalCooldown = "{\"id\":\"fractionalcooldown\",\"type\":\"button\",\"rect\":{\"x\":0,\"y\":0,\"w\":1,\"h\":1},\"action\":{\"cooldown\":2.9}}";
        Files.writeString(dir.resolve("mixed.json"),
                "[" + valid.formatted("first") + "," + stringStep + "," + stringChecked + "," + fractionalRect + ","
                        + overflowRect + "," + fractionalCooldown + "," + valid.formatted("second") + "]");
        List<Element> loaded = store.load("mixed");
        assertEquals(List.of("first", "second"), loaded.stream().map(e -> e.id).toList());
    }
}
