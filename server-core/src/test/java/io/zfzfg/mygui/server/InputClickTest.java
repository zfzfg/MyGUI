package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** From the field to the command: what a click carries, what the server makes of it and when nothing runs. */
class InputClickTest {
    @TempDir
    Path dir;
    TestServer t;

    @BeforeEach
    void setUp() throws Exception {
        t = new TestServer(dir);
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.COMMAND_CONSOLE, Permissions.USE_ALL, Permissions.PUBLIC));
        t.platform.commandAccess.put("give", CommandAccess.OK);
        t.platform.commandAccess.put("eco", CommandAccess.OK);
        t.hello();
    }

    private static Element slider(String id, double min, double max) {
        Element e = new Element(id, ElementType.SLIDER, new Rect(0, 0, 30, 10));
        e.min = min;
        e.max = max;
        return e;
    }

    private static Element field(String id, String type) {
        Element e = new Element(id, ElementType.TEXT_INPUT, new Rect(0, 12, 30, 10));
        e.inputType = type;
        return e;
    }

    private static Element button(String command, ActionType type) {
        Element e = new Element("go", ElementType.BUTTON, new Rect(0, 24, 30, 10));
        e.action = new Action(type, null);
        e.action.command = command;
        if (type == ActionType.RUN_CONSOLE) e.action.permission = Permissions.PUBLIC;
        return e;
    }

    private static GuiDefinition gui(Element... elements) {
        GuiDefinition g = new GuiDefinition();
        g.id = "shop";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.addAll(List.of(elements));
        return g;
    }

    /** Puts the GUI on disk the way a hand edit does, past every check on save. */
    private void storeByHand(GuiDefinition g) throws Exception {
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/shop.json"), GuiCodec.toJson(g), StandardCharsets.UTF_8);
        t.server.reload(Map.of());
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
    }

    private Envelope save(GuiDefinition g) throws Exception {
        JsonObject extra = new JsonObject();
        extra.addProperty("release", true);
        extra.addProperty("baseVersion", t.server.versions().latestNumber(g.id));
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(g).getBytes(StandardCharsets.UTF_8), extra);
        return t.last();
    }

    private void saveAndOpen(GuiDefinition g) throws Exception {
        assertEquals(Protocol.EDITOR_SAVED, save(g).type(), () -> {
            try {
                return t.last().body().toString();
            } catch (Exception e) {
                return e.toString();
            }
        });
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
    }

    private void click(Map<String, String> values) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", "go");
        if (values != null) {
            JsonObject v = new JsonObject();
            values.forEach(v::addProperty);
            body.add("values", v);
        }
        t.receive(Protocol.GUI_CLICK, body);
    }

    private void assertRefused(String key) throws Exception {
        assertTrue(t.platform.asPlayer.isEmpty(), "ran " + t.platform.asPlayer);
        assertTrue(t.platform.console.isEmpty(), "ran " + t.platform.console);
        assertEquals(Protocol.ERROR, t.last().type());
        assertEquals(key, t.last().str("key"));
    }

    @Test
    void aValidValueReachesTheCommand() throws Exception {
        saveAndOpen(gui(slider("amount", 1, 64), button("give %player% diamond {input.amount}", ActionType.RUN_PLAYER)));
        click(Map.of("amount", "5"));
        assertEquals(List.of("give Tester diamond 5"), t.platform.asPlayer);
    }

    @Test
    void theValueIsRewrittenBeforeItRuns() throws Exception {
        Element number = field("amount", "integer");
        number.min = 1.0;
        number.max = 64.0;
        saveAndOpen(gui(number, button("give %player% diamond {input.amount}", ActionType.RUN_PLAYER)));
        click(Map.of("amount", "007"));
        assertEquals(List.of("give Tester diamond 7"), t.platform.asPlayer);
    }

    @Test
    void chainsAndFeedbackGetTheValueToo() throws Exception {
        Element go = button("give a {input.amount}", ActionType.RUN_CONSOLE);
        go.action.more = List.of("eco take %player% {input.amount}");
        go.action.feedback = "Bought {input.amount} for {player}";
        saveAndOpen(gui(slider("amount", 1, 64), go));
        click(Map.of("amount", "3"));
        assertEquals(List.of("give a 3", "eco take Tester 3"), t.platform.console);
        assertEquals(Protocol.TOAST, t.last().type());
        assertTrue(t.last().body().toString().contains("Bought 3 for Tester"), t.last().body().toString());
    }

    @Test
    void valuesOutsideTheRulesRunNothing() throws Exception {
        saveAndOpen(gui(slider("amount", 1, 64), button("give %player% diamond {input.amount}", ActionType.RUN_CONSOLE)));
        click(Map.of("amount", "65"));
        assertRefused("mygui.error.input_range");
        t.clock.addAndGet(1000);
        click(Map.of("amount", "1 @a"));
        assertRefused("mygui.error.input_number");
        t.clock.addAndGet(1000);
        click(null);
        assertRefused("mygui.error.input_missing");
    }

    @Test
    void aRefusedClickStartsNoCooldown() throws Exception {
        Element go = button("give %player% diamond {input.amount}", ActionType.RUN_PLAYER);
        go.action.cooldown = 60;
        saveAndOpen(gui(slider("amount", 1, 64), go));
        click(Map.of("amount", "999"));
        assertRefused("mygui.error.input_range");
        click(Map.of("amount", "2"));
        assertEquals(List.of("give Tester diamond 2"), t.platform.asPlayer);
    }

    @Test
    void aPlayerFieldNeedsSomeoneOnline() throws Exception {
        saveAndOpen(gui(field("target", "player"), button("give {input.target} diamond", ActionType.RUN_CONSOLE)));
        click(Map.of("target", "Ghost"));
        assertRefused("mygui.error.input_offline");
        click(Map.of("target", "@a"));
        assertRefused("mygui.error.input_player");
        t.platform.onlineNames.add("Alex");
        click(Map.of("target", "Alex"));
        assertEquals(List.of("give Alex diamond"), t.platform.console);
    }

    @Test
    void aToggleBecomesTrueOrFalse() throws Exception {
        Element flag = new Element("flag", ElementType.TOGGLE, new Rect(0, 0, 30, 10));
        saveAndOpen(gui(flag, button("give a {input.flag}", ActionType.RUN_PLAYER)));
        click(Map.of("flag", "true"));
        assertEquals(List.of("give a true"), t.platform.asPlayer);
    }

    @Test
    void theViewNamesFieldsButHidesTheCommand() throws Exception {
        saveAndOpen(gui(slider("amount", 1, 64), button("eco give secret-token {input.amount}", ActionType.RUN_PLAYER)));
        GuiDefinition view = GuiCodec.fromTree(t.last().body().getAsJsonObject("gui"));
        assertEquals(List.of("amount"), view.find("go").orElseThrow().action.inputs);
        assertFalse(t.last().body().toString().contains("secret-token"));
    }

    @Test
    void aForgedInputsListIsNotStored() throws Exception {
        Element go = button("give a", ActionType.RUN_PLAYER);
        go.action.inputs = List.of("anything");
        assertEquals(Protocol.EDITOR_SAVED, save(gui(go)).type());
        assertNull(t.server.versions().latest("shop").orElseThrow().find("go").orElseThrow().action.inputs);
    }

    @Test
    void textInACommandIsRejectedOnSave() throws Exception {
        Envelope reply = save(gui(field("note", null), button("give {input.note}", ActionType.RUN_PLAYER)));
        assertEquals(Protocol.EDITOR_REJECTED, reply.type());
        assertTrue(reply.body().toString().contains("mygui.validation.input_text_in_command"), reply.body().toString());
    }

    // ── Hand-edited files skip the validator, so the click has to hold the rules on its own ──

    @Test
    void freeTextFromAHandEditedFileNeverRuns() throws Exception {
        t.platform.perms.remove(Permissions.CREATOR);
        storeByHand(gui(field("note", null), button("give {input.note}", ActionType.RUN_CONSOLE)));
        click(Map.of("note", "x; op me"));
        assertRefused("mygui.error.button_broken");
        t.platform.perms.add(Permissions.CREATOR);
        click(Map.of("note", "x; op me"));
        assertRefused("mygui.error.input_broken");
    }

    @Test
    void aHandEditedReferenceToNothingNeverRuns() throws Exception {
        storeByHand(gui(button("give {input.gone}", ActionType.RUN_PLAYER)));
        click(Map.of("gone", "1"));
        assertRefused("mygui.error.input_broken");
    }

    @Test
    void aBrokenReferenceNeverRunsAsLiteralText() throws Exception {
        storeByHand(gui(slider("amount", 1, 10), button("give {input.amount", ActionType.RUN_PLAYER)));
        click(Map.of("amount", "1"));
        assertRefused("mygui.error.input_broken");
    }

    @Test
    void aFieldInARowTemplateIsNotReadable() throws Exception {
        Element list = new Element("list", ElementType.SCROLL, new Rect(0, 40, 60, 40));
        list.list = new Element.ListConfig("online_players", 5, 12);
        Element inside = slider("amount", 1, 10);
        inside.parent = "list";
        inside.rect = new Rect(0, 42, 30, 10);
        storeByHand(gui(list, inside, button("give {input.amount}", ActionType.RUN_PLAYER)));
        click(Map.of("amount", "1"));
        assertRefused("mygui.error.input_broken");
    }

    @Test
    void aRowButtonReadsAFieldOutsideTheList() throws Exception {
        Element list = new Element("list", ElementType.SCROLL, new Rect(0, 40, 60, 40));
        list.list = new Element.ListConfig("online_players", 5, 12);
        Element row = button("give {row.name} {input.amount}", ActionType.RUN_PLAYER);
        row.id = "pick";
        row.parent = "list";
        row.rect = new Rect(0, 42, 30, 10);
        saveAndOpen(gui(slider("amount", 1, 10), list, row));
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", "pick~0");
        JsonObject values = new JsonObject();
        values.addProperty("amount", "4");
        body.add("values", values);
        t.receive(Protocol.GUI_CLICK, body);
        assertEquals(List.of("give Tester 4"), t.platform.asPlayer);
    }

    // ── Rights ───────────────────────────────────────────────────────────────

    /** Regression: an approved console command must not grow through a wider field. */
    @Test
    void wideningAFieldOfAnApprovedConsoleCommandNeedsTheConsoleRight() throws Exception {
        GuiDefinition approved = gui(slider("amount", 1, 10), button("eco give %player% {input.amount}", ActionType.RUN_CONSOLE));
        assertEquals(Protocol.EDITOR_SAVED, save(approved).type());

        t.platform.perms.remove(Permissions.COMMAND_CONSOLE);
        GuiDefinition moved = GuiCodec.copy(approved);
        moved.find("amount").orElseThrow().rect.x = 5;
        assertEquals(Protocol.EDITOR_SAVED, save(moved).type(), "a change that doesn't touch the rules passes");

        GuiDefinition wider = GuiCodec.copy(approved);
        wider.find("amount").orElseThrow().max = 1_000_000.0;
        Envelope reply = save(wider);
        assertEquals(Protocol.EDITOR_REJECTED, reply.type());
        assertEquals(1, reply.arr("issues").size(), reply.body().toString());
        assertEquals("mygui.validation.console_no_permission",
                reply.arr("issues").get(0).getAsJsonObject().get("key").getAsString());
        assertEquals(1, reply.arr("args").get(0).getAsInt(), reply.body().toString());
    }

    @Test
    void aTemplateCannotReadFields() {
        ActionWhitelist whitelist = new ActionWhitelist();
        assertEquals(java.util.Set.of("bad"), whitelist.replace(Map.of(
                "bad", new ActionWhitelist.Entry("eco give {input.amount}", true, Permissions.PUBLIC),
                "good", new ActionWhitelist.Entry("eco give 1", true, Permissions.PUBLIC))));
        assertTrue(whitelist.has("good"));
    }

    // ── Kept values ──────────────────────────────────────────────────────────

    private GuiDefinition withKeptSlider() throws Exception {
        Element volume = slider("volume", 0, 100);
        volume.persist = true;
        Element close = new Element("go", ElementType.BUTTON, new Rect(0, 24, 30, 10));
        close.action = new Action(ActionType.CLOSE, null);
        GuiDefinition g = gui(volume, slider("other", 0, 100), close);
        saveAndOpen(g);
        return g;
    }

    private JsonObject persist(String id, String value) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        JsonObject kept = new JsonObject();
        kept.addProperty(id, value);
        body.add("persist", kept);
        return body;
    }

    private String kept(String id) throws Exception {
        t.platform.sent.clear();
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
        JsonObject player = t.last().body().getAsJsonObject("player");
        return player.has(id) ? player.getAsJsonObject(id).get("value").getAsString() : null;
    }

    @Test
    void closingKeepsAMarkedValueForTheNextOpen() throws Exception {
        withKeptSlider();
        t.receive(Protocol.GUI_CLOSED, persist("volume", "70"));
        assertEquals("70", kept("volume"));
    }

    @Test
    void aCloseButtonKeepsTheValueToo() throws Exception {
        withKeptSlider();
        JsonObject body = persist("volume", "30");
        body.addProperty("element", "go");
        t.receive(Protocol.GUI_CLICK, body);
        assertEquals("30", kept("volume"));
    }

    @Test
    void onlyMarkedFieldsAndValidValuesAreKept() throws Exception {
        withKeptSlider();
        t.receive(Protocol.GUI_CLOSED, persist("other", "70"));
        assertNull(kept("other"), "the creator did not mark this field");
        t.receive(Protocol.GUI_CLOSED, persist("volume", "101"));
        assertNull(kept("volume"), "out of range");
        t.receive(Protocol.GUI_CLOSED, persist("nothing", "1"));
        assertNull(kept("nothing"));
    }

    @Test
    void customizeCannotWriteAKeptValue() throws Exception {
        withKeptSlider();
        t.platform.perms.add(Permissions.CUSTOMIZE);
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", "volume");
        body.addProperty("path", "value");
        body.addProperty("value", "#FF000000");
        t.receive(Protocol.GUI_CUSTOM, body);
        assertEquals("mygui.error.not_editable", t.last().str("key"));
    }

    // ── Editor values ────────────────────────────────────────────────────────

    @Test
    void theCatalogListsColumnsAndReleasedPapi() throws Exception {
        t.platform.papiActive = true;
        t.platform.allowedPapiList.add("vault_eco_balance");
        t.server.registerDataSource(new DataSource() {
            public String name() { return "bad"; }
            public List<Map<String, String>> fetch(java.util.UUID player, int limit) { return List.of(); }
            public List<String> columns() { throw new IllegalStateException("boom"); }
        });
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        JsonObject catalog = t.last().obj("catalog");
        assertEquals("[\"rank\",\"name\",\"value\",\"ping\",\"world\"]", catalog.getAsJsonObject("sources").get("online_players").toString());
        assertEquals("[\"rank\",\"name\",\"value\"]", catalog.getAsJsonObject("sources").get("top_kills").toString());
        assertEquals("[]", catalog.getAsJsonObject("sources").get("bad").toString(), "a failing source only loses its columns");
        assertEquals("[\"vault_eco_balance\"]", catalog.get("papi").toString());
        assertTrue(catalog.get("papiEnabled").getAsBoolean());
    }

    private JsonObject resolve(String... keys) throws Exception {
        JsonObject body = new JsonObject();
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (String key : keys) array.add(key);
        body.add("keys", array);
        t.receive(Protocol.EDITOR_RESOLVE, body);
        assertEquals(Protocol.EDITOR_RESOLVE_RESULT, t.last().type());
        return t.last().obj("values");
    }

    @Test
    void resolveAnswersWithTheCreatorsOwnValues() throws Exception {
        JsonObject values = resolve("online", "player", "row.name", "input.amount", "nonsense", "bad key!");
        assertEquals("1", values.get("online").getAsString());
        assertEquals("Tester", values.get("player").getAsString());
        assertEquals(2, values.size(), "row values, fields and unknown keys have no real value here: " + values);
    }

    @Test
    void resolveKeepsToThePapiAllowList() throws Exception {
        t.platform.papiActive = true;
        t.platform.allowedPapiList.add("allowed");
        t.platform.papiValues.put("allowed", "§c1,500");
        t.platform.papiValues.put("secret", "hidden");
        JsonObject values = resolve("papi:allowed", "papi:secret");
        assertEquals("1,500", values.get("papi:allowed").getAsString());
        assertEquals("", values.get("papi:secret").getAsString());
    }

    @Test
    void resolveCutsLongValuesOnACharacterBoundary() throws Exception {
        t.platform.papiActive = true;
        t.platform.allowedPapiList.add("long");
        String emoji = "\uD83D\uDE00";
        t.platform.papiValues.put("long", "x".repeat(Limits.MAX_TEXT_LENGTH - 1) + emoji + "tail");
        JsonObject values = resolve("papi:long");
        assertEquals("x".repeat(Limits.MAX_TEXT_LENGTH - 1), values.get("papi:long").getAsString(),
                "the emoji straddles the limit, so the cut ends before it instead of on a lone surrogate");
    }

    @Test
    void theServerNameIsCutOnACharacterBoundary() {
        String emoji = "\uD83D\uDE00";
        t.server.setServerName("x".repeat(Limits.MAX_SERVER_NAME - 2) + emoji);
        assertEquals("x".repeat(Limits.MAX_SERVER_NAME - 2) + emoji, t.server.serverName(),
                "an emoji that fits whole stays");
        t.server.setServerName("x".repeat(Limits.MAX_SERVER_NAME - 1) + emoji + "tail");
        assertEquals("x".repeat(Limits.MAX_SERVER_NAME - 1), t.server.serverName(),
                "an emoji straddling the limit goes entirely");
    }

    @Test
    void resolveIsLimited() throws Exception {
        String[] many = new String[io.zfzfg.mygui.common.Limits.MAX_RESOLVE_KEYS + 10];
        for (int i = 0; i < many.length; i++) many[i] = i < io.zfzfg.mygui.common.Limits.MAX_RESOLVE_KEYS ? "nonsense" : "online";
        assertEquals(0, resolve(many).size(), "keys past the limit are not read");
    }

    @Test
    void resolveNeedsTheCreatorRight() throws Exception {
        t.platform.perms.remove(Permissions.CREATOR);
        JsonObject body = new JsonObject();
        body.add("keys", new com.google.gson.JsonArray());
        t.receive(Protocol.EDITOR_RESOLVE, body);
        assertEquals(Protocol.EDITOR_REJECTED, t.last().type());
    }
}
