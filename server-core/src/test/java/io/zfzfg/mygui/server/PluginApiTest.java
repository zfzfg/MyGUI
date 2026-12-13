package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.ClickContext;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.InstallResult;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.api.ValueContext;
import io.zfzfg.mygui.api.ValueSource;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** What another plugin can do, and that neither it nor a modified client gets further than the rules allow. */
class PluginApiTest {
    private static final UUID P = TestServer.PLAYER;
    @TempDir
    Path dir;
    TestServer t;
    MyGuiApi api;
    GuiExtension ext;
    final List<ClickContext> calls = new ArrayList<>();
    ClickResult answer = ClickResult.ok();

    @BeforeEach
    void setUp() throws Exception {
        PlayerView.lastLog.clear();
        t = new TestServer(dir);
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        api = t.server.api();
        ext = api.register("Demo", "demo");
        ext.action("stop", ActionInfo.of("Stop"), click -> {
            calls.add(click);
            return answer;
        });
    }

    private static Element call(String id, String ref, Map<String, String> args) {
        Element e = new Element(id, ElementType.BUTTON, new Rect(0, 24, 30, 10));
        e.action = new Action(ActionType.CALL, ref);
        e.action.args = args;
        return e;
    }

    private static Element go() {
        return call("go", "demo:stop", null);
    }

    private static GuiDefinition gui(String id, Element... elements) {
        GuiDefinition g = new GuiDefinition();
        g.id = id;
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.addAll(List.of(elements));
        return g;
    }

    /** A hand edit: on disk, past every check on save. */
    private void store(GuiDefinition... guis) throws Exception {
        Files.createDirectories(dir.resolve("guis"));
        for (GuiDefinition g : guis) Files.writeString(dir.resolve("guis/" + g.id + ".json"), GuiCodec.toJson(g), StandardCharsets.UTF_8);
        t.server.reload(Map.of());
    }

    private void open(GuiDefinition g, Map<String, String> params) throws Exception {
        store(g);
        assertEquals(OpenResult.OK, api.open(P, g.id, params));
    }

    private void click(String gui, String element, Map<String, String> values) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        body.addProperty("element", element);
        if (values != null) {
            JsonObject v = new JsonObject();
            values.forEach(v::addProperty);
            body.add("values", v);
        }
        t.receive(Protocol.GUI_CLICK, body);
    }

    private void click() {
        click("shop", "go", null);
    }

    private List<Envelope> sent(String type) throws Exception {
        List<Envelope> out = new ArrayList<>();
        for (byte[] raw : t.platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (env.type().equals(type)) out.add(env);
        }
        return out;
    }

    private GuiDefinition lastView() throws Exception {
        return GuiCodec.GSON.fromJson(sent(Protocol.GUI_OPEN).getLast().body().get("gui"), GuiDefinition.class);
    }

    private String lastKey() throws Exception {
        return t.last().body().get("key").getAsString();
    }

    private Element label(String text) {
        Element e = new Element("label", ElementType.LABEL, new Rect(0, 0, 30, 10));
        e.text = text;
        return e;
    }

    // ---- Security: commands never read context

    @Test
    void aHandEditedCommandWithParamOrExtDoesNotRun() throws Exception {
        for (String command : List.of("give {param.bot}", "give {ext:demo.x}", "give {param.broken", "give ok")) {
            Element e = new Element("go", ElementType.BUTTON, new Rect(0, 0, 10, 10));
            e.action = new Action(ActionType.RUN_PLAYER, null);
            e.action.command = "ok";
            e.action.more = List.of(command);
            t.platform.commandAccess.put("give", CommandAccess.OK);
            t.platform.commandAccess.put("ok", CommandAccess.OK);
            open(gui("shop", e), Map.of("bot", "x"));
            t.platform.asPlayer.clear();
            click();
            if (command.equals("give ok")) assertEquals(List.of("ok", "give ok"), t.platform.asPlayer);
            else {
                assertEquals(List.of(), t.platform.asPlayer, command);
                assertEquals("mygui.error.button_broken", lastKey());
            }
        }
    }

    @Test
    void savingACommandWithParamIsRejected() throws Exception {
        t.platform.perms.add(Permissions.CREATOR);
        Element e = new Element("go", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        e.action = new Action(ActionType.RUN_PLAYER, null);
        e.action.command = "give {param.bot}";
        t.platform.commandAccess.put("give", CommandAccess.OK);
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(gui("shop", e)).getBytes(StandardCharsets.UTF_8), null);
        assertEquals(Protocol.EDITOR_REJECTED, t.last().type());
        assertTrue(t.last().body().toString().contains("mygui.validation.command_context"));
    }

    // ---- Parameters

    @Test
    void paramsReachTheViewAndNoPacketCanSetThem() throws Exception {
        open(gui("shop", label("Bot {param.bot} {param.none}|"), go()), Map.of("bot", "three"));
        assertEquals("Bot three |", lastView().find("label").orElseThrow().text);
        assertFalse(sent(Protocol.GUI_OPEN).getLast().body().toString().contains("\"params\""));

        JsonObject forged = new JsonObject();
        forged.addProperty("gui", "shop");
        forged.addProperty("element", "go");
        JsonObject params = new JsonObject();
        params.addProperty("bot", "someone_else");
        forged.add("params", params);
        forged.add("param", params);
        t.receive(Protocol.GUI_CLICK, forged);
        assertEquals(Map.of("bot", "three"), calls.getFirst().params());
    }

    @Test
    void closingClearsParams() throws Exception {
        open(gui("shop", label("[{param.bot}]")), Map.of("bot", "three"));
        api.close(P);
        assertEquals(OpenResult.OK, t.server.openGui(P, "shop", true));
        assertEquals("[]", lastView().find("label").orElseThrow().text);

        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("bot", "three")));
        JsonObject closed = new JsonObject();
        closed.addProperty("gui", "shop");
        t.receive(Protocol.GUI_CLOSED, closed);
        assertEquals(OpenResult.OK, t.server.openGui(P, "shop", true));
        assertEquals("[]", lastView().find("label").orElseThrow().text);
    }

    @Test
    void openGuiActionCarriesParamsAndARefreshKeepsThem() throws Exception {
        Element tab = new Element("tab", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        tab.action = new Action(ActionType.OPEN_GUI, "other");
        store(gui("shop", tab), gui("other", label("[{param.bot}]"), go()));
        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("bot", "three")));
        click("shop", "tab", null);
        assertEquals("[three]", lastView().find("label").orElseThrow().text);

        t.platform.perms.add(Permissions.MANAGE);
        assertNull(t.server.setAccess(P, "other", "all", null));
        assertEquals("[three]", lastView().find("label").orElseThrow().text, "refreshOpen");
        click("other", "go", null);
        assertEquals(Map.of("bot", "three"), calls.getFirst().params());
    }

    @Test
    void paramLimitsAreEnforced() throws Exception {
        store(gui("shop", go()));
        Map<String, String> many = new HashMap<>();
        for (int i = 0; i <= Limits.MAX_PARAMS; i++) many.put("k" + i, "v");
        assertThrows(IllegalArgumentException.class, () -> api.open(P, "shop", many));
        assertThrows(IllegalArgumentException.class, () -> api.open(P, "shop", Map.of("Bad Key", "v")));
        assertThrows(IllegalArgumentException.class, () -> api.open(P, "shop", Map.of("k", "x".repeat(Limits.MAX_PARAM_VALUE + 1))));
        Map<String, String> nullValue = new HashMap<>();
        nullValue.put("k", null);
        assertThrows(IllegalArgumentException.class, () -> api.open(P, "shop", nullValue));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
    }

    // ---- The click path

    @Test
    void aCallNeedsTheGuiOpenAndAccess() throws Exception {
        store(gui("shop", go()));
        click();
        assertEquals(List.of(), calls, "not open");
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        click("other", "go", null);
        assertEquals(List.of(), calls, "another gui");
        t.platform.perms.remove(Permissions.USE_ALL);
        click();
        assertEquals(List.of(), calls, "no access any more");
        assertEquals(OpenResult.NOT_FOUND, api.open(P, "nope", null));
        assertEquals(OpenResult.NO_PERMISSION, api.open(P, "shop", null));
    }

    @Test
    void aFastSecondClickAndACooldownDoNotCallAgain() throws Exception {
        Element e = go();
        e.action.cooldown = 10;
        open(gui("shop", e), null);
        click();
        assertEquals(1, calls.size());
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", "go");
        t.server.onPayload(P, EnvelopeCodec.encode(new Envelope(Protocol.VERSION, Protocol.GUI_CLICK, "r", body)));
        assertEquals(1, calls.size(), "click gap");
        click();
        assertEquals(1, calls.size());
        assertEquals("mygui.error.cooldown", lastKey());
        t.clock.addAndGet(20_000);
        click();
        assertEquals(2, calls.size());
    }

    private GuiDefinition listGui(Map<String, String> args) {
        return listGui("demo-rows", args);
    }

    private GuiDefinition listGui(String source, Map<String, String> args) {
        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 80, 60));
        scroll.list = new Element.ListConfig(source, 5, 16);
        Element row = call("pick", "demo:stop", args);
        row.parent = "box";
        return gui("shop", scroll, row);
    }

    private void rows(List<Map<String, String>> rows) {
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return rows; }
        });
    }

    @Test
    void aRowClickFillsArgsOnceFromTheServerSnapshot() throws Exception {
        rows(List.of(Map.of("id", "{param.secret}", "name", "a b")));
        open(listGui(Map.of("who", "{row.id}/{row.name}/{param.secret}/{row.none}", "fixed", "x")), Map.of("secret", "s"));
        click("shop", ListExpander.rowId("pick", 0), null);
        ClickContext c = calls.getFirst();
        assertEquals("{param.secret}/a b/s/", c.args().get("who"), "an inserted value is data");
        assertEquals("x", c.args().get("fixed"));
        assertEquals(Map.of("id", "{param.secret}", "name", "a b"), c.row());
        assertEquals(ListExpander.rowId("pick", 0), c.elementId());
        assertThrows(UnsupportedOperationException.class, () -> c.args().put("a", "b"));
        click("shop", ListExpander.rowId("pick", 9), null);
        assertEquals(1, calls.size(), "no such row in the snapshot");
        click("shop", "pick", null);
        assertEquals(1, calls.size(), "the template itself");
    }

    @Test
    void rowPlaceholderOutsideAListMeansNoClick() throws Exception {
        open(gui("shop", call("go", "demo:stop", Map.of("a", "{row.id}"))), null);
        click();
        assertEquals(List.of(), calls);
    }

    @Test
    void theActionsPermissionIsCheckedOnTheClicker() throws Exception {
        ext.action("vip", new ActionInfo("Vip", null, "demo.vip"), click -> {
            calls.add(click);
            return null;
        });
        open(gui("shop", call("go", "demo:vip", null)), null);
        click();
        assertEquals(List.of(), calls);
        assertEquals("mygui.error.no_permission", lastKey());
        t.platform.perms.add("demo.vip");
        click();
        assertEquals(1, calls.size());
    }

    @Test
    void aMalformedCallPermissionIsRejectedAtRegistration() {
        // Surrounding spaces and uppercase normalize away; a wildcard, an inner space or a slash never do.
        List<String> malformed = List.of("demo.*", "*", " demo.* ", "demo vip", "demo/vip");
        for (int i = 0; i < malformed.size(); i++) {
            String bad = malformed.get(i);
            String id = "bad" + i;
            assertThrows(IllegalArgumentException.class,
                    () -> ext.action(id, new ActionInfo("Bad", null, bad), c -> null), bad);
            assertFalse(t.server.extensions().hasAction("demo:" + id), "a refused registration stores nothing: " + bad);
        }
        assertThrows(IllegalArgumentException.class,
                () -> ext.action("toolong", new ActionInfo("Bad", null, "x".repeat(Limits.MAX_PERMISSION_LENGTH + 1)), c -> null), "over length");
        assertThrows(IllegalArgumentException.class,
                () -> ext.asyncAction("wildasync", new ActionInfo("Bad", null, "demo.*"), c -> null), "async");
        assertFalse(t.server.extensions().hasAction("demo:toolong"), "a refused registration stores nothing");
        assertFalse(t.server.extensions().hasAction("demo:wildasync"), "a refused registration stores nothing");

        // Blank keeps today's meaning: no permission of its own.
        ext.action("blank", new ActionInfo("Blank", null, "   "), c -> null);
        var blank = t.server.extensions().action("demo:blank").orElseThrow();
        assertNull(blank.permission());
        assertNull(blank.info().permission());
        assertNull(t.server.extensions().action("demo:stop").orElseThrow().permission());

        // Exactly at the limit is a valid node.
        ext.action("atlimit", new ActionInfo("AtLimit", null, "x".repeat(Limits.MAX_PERMISSION_LENGTH)), c -> null);
        assertEquals("x".repeat(Limits.MAX_PERMISSION_LENGTH), t.server.extensions().action("demo:atlimit").orElseThrow().permission());
    }

    @Test
    void aNormalizedCallPermissionAgreesOnClickSaveAndCatalog() throws Exception {
        ext.action("shout", new ActionInfo("Shout", null, " Demo.VIP "), click -> {
            calls.add(click);
            return null;
        });
        var shout = t.server.extensions().action("demo:shout").orElseThrow();
        assertEquals("demo.vip", shout.permission(), "stored normalized");
        assertEquals("demo.vip", shout.info().permission(), "stored normalized");

        open(gui("shop", call("go", "demo:shout", null)), null);
        click();
        assertEquals(List.of(), calls, "the normalized node is a different right than the raw text");
        assertEquals("mygui.error.no_permission", lastKey());
        t.platform.perms.add("demo.vip");
        click();
        assertEquals(1, calls.size());

        t.platform.perms.add(Permissions.CREATOR);
        t.platform.perms.remove("demo.vip");
        // Args differ from the stored call, so the tuple is new and the rights check runs.
        assertEquals(Protocol.EDITOR_REJECTED, save(gui("shop", call("go", "demo:shout", Map.of("a", "b")))).type(), "saving needs the normalized node");
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        JsonObject catalog = t.last().obj("catalog");
        Map<String, JsonObject> actions = new HashMap<>();
        catalog.getAsJsonArray("actions").forEach(row -> actions.put(row.getAsJsonObject().get("ref").getAsString(), row.getAsJsonObject()));
        assertFalse(actions.get("demo:shout").get("hasPermission").getAsBoolean(), "the catalog agrees with saving");

        t.platform.perms.add("demo.vip");
        assertEquals(Protocol.EDITOR_SAVED, save(gui("shop", call("go", "demo:shout", Map.of("a", "b")))).type());
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        catalog = t.last().obj("catalog");
        actions.clear();
        catalog.getAsJsonArray("actions").forEach(row -> actions.put(row.getAsJsonObject().get("ref").getAsString(), row.getAsJsonObject()));
        assertTrue(actions.get("demo:shout").get("hasPermission").getAsBoolean(), "the catalog agrees with saving");
    }

    @Test
    void theButtonsOwnPermissionCountsToo() throws Exception {
        Element e = go();
        e.action.permission = "demo.button";
        open(gui("shop", e), null);
        click();
        assertEquals(List.of(), calls);
        assertEquals("mygui.error.no_permission", lastKey());
    }

    @Test
    void aMissingHandlerNamesItselfOnlyToCreators() throws Exception {
        open(gui("shop", call("go", "demo:gone", null)), null);
        click();
        assertEquals("mygui.error.button_broken", lastKey());
        assertFalse(t.last().body().toString().contains("demo:gone"));
        t.platform.perms.add(Permissions.CREATOR);
        click();
        assertEquals("mygui.error.call_missing", lastKey());
        assertTrue(t.last().body().toString().contains("demo:gone"));
    }

    @Test
    void aThrowingHandlerIsContained() throws Exception {
        ext.action("boom", ActionInfo.of("Boom"), click -> {
            throw new IllegalStateException("boom");
        });
        store(gui("shop", call("bad", "demo:boom", null), go()));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        click("shop", "bad", null);
        assertEquals("mygui.error.command_failed", lastKey());
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Demo") && w.contains("shop")), t.platform.warnings.toString());
        assertEquals(List.of(), t.platform.severe);
        click();
        assertEquals(1, calls.size(), "the next packet works");
    }

    @Test
    void aSlowHandlerIsLoggedWithItsOwner() throws Exception {
        ext.action("slow", ActionInfo.of("Slow"), click -> {
            sleep(ExtensionRegistry.SLOW_MS + 20);
            return null;
        });
        open(gui("shop", call("go", "demo:slow", null)), null);
        click();
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Demo") && w.contains("ms")), t.platform.warnings.toString());
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Inputs

    private static Element field(String id, String type, Integer maxLength) {
        Element e = new Element(id, ElementType.TEXT_INPUT, new Rect(0, 12, 30, 10));
        e.inputType = type;
        e.maxLength = maxLength;
        return e;
    }

    @Test
    void aCallTakesFreeTextAsData() throws Exception {
        Element e = call("go", "demo:stop", Map.of("name", "<{input.field}>", "secret", "{param.secret}"));
        e.action.feedback = "Named {input.field}";
        open(gui("shop", field("field", "text", 40), e), Map.of("secret", "s"));
        click("shop", "go", Map.of("field", "{param.secret} %player%"));
        ClickContext c = calls.getFirst();
        assertEquals("<{param.secret} %player%>", c.args().get("name"), "not read again");
        assertEquals("s", c.args().get("secret"));
        assertEquals("{param.secret} %player%", c.inputs().get("field"));
        assertEquals("Named {param.secret} %player%", t.last().body().getAsJsonArray("args").get(0).getAsString());
    }

    @Test
    void theFieldsRulesStillApply() throws Exception {
        Element e = call("go", "demo:stop", Map.of("name", "{input.field}"));
        open(gui("shop", field("field", "text", 3), e), null);
        click("shop", "go", Map.of("field", "too long"));
        assertEquals("mygui.error.input_length", lastKey());
        click();
        assertEquals("mygui.error.input_missing", lastKey());
        assertEquals(List.of(), calls);
    }

    @Test
    void aCallReadsOnlyRealFieldsOutsideLists() throws Exception {
        open(gui("shop", label("x"), call("go", "demo:stop", Map.of("a", "{input.label}"))), null);
        click("shop", "go", Map.of("label", "x"));
        assertEquals("mygui.error.button_broken", lastKey());

        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 80, 60));
        scroll.list = new Element.ListConfig("demo-none", 5, 16);
        Element inner = field("field", "text", 10);
        inner.parent = "box";
        open(gui("shop", scroll, inner, call("go", "demo:stop", Map.of("a", "{input.field}"))), null);
        click("shop", "go", Map.of("field", "x"));
        assertEquals("mygui.error.button_broken", lastKey());

        open(gui("shop", field("field", "text", 10), call("go", "demo:stop", Map.of("a", "{input.field"))), null);
        click("shop", "go", Map.of("field", "x"));
        assertEquals("mygui.error.button_broken", lastKey());
        assertEquals(List.of(), calls);
    }

    // ---- Rights on saving

    private Envelope save(GuiDefinition g) throws Exception {
        JsonObject extra = new JsonObject();
        extra.addProperty("baseVersion", t.server.versions().latestNumber(g.id));
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(g).getBytes(StandardCharsets.UTF_8), extra);
        return t.last();
    }

    @Test
    void storingACallNeedsItsPermissionOrConsoleRights() throws Exception {
        t.platform.perms.add(Permissions.CREATOR);
        ext.action("vip", new ActionInfo("Vip", null, "demo.vip"), click -> null);

        Envelope denied = save(gui("shop", go()));
        assertEquals(Protocol.EDITOR_REJECTED, denied.type());
        assertTrue(denied.body().toString().contains("mygui.validation.call_no_permission"));
        denied = save(gui("shop", call("go", "demo:vip", null)));
        assertTrue(denied.body().toString().contains("mygui.validation.call_no_permission"));

        t.platform.perms.add("demo.vip");
        assertEquals(Protocol.EDITOR_SAVED, save(gui("shop", call("go", "demo:vip", null))).type());
        t.platform.perms.remove("demo.vip");
        assertEquals(Protocol.EDITOR_SAVED, save(gui("shop", label("x"), call("go", "demo:vip", null))).type(), "known call");
        assertEquals(Protocol.EDITOR_REJECTED, save(gui("shop", call("go", "demo:vip", Map.of("a", "b")))).type(), "a changed call is new");

        t.platform.perms.add(Permissions.COMMAND_CONSOLE);
        assertEquals(Protocol.EDITOR_SAVED, save(gui("shop", go())).type());
    }

    @Test
    void anUnknownHandlerOrValueCannotBeSaved() throws Exception {
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.COMMAND_CONSOLE));
        Envelope result = save(gui("shop", call("go", "demo:gone", null)));
        assertTrue(result.body().toString().contains("mygui.validation.call_missing"));
        result = save(gui("shop", label("{ext:demo.health}")));
        assertTrue(result.body().toString().contains("mygui.validation.ext_unknown"));
        ext.values((key, context) -> "1");
        assertEquals(Protocol.EDITOR_SAVED, save(gui("shop", label("{ext:demo.health}"))).type());
    }

    // ---- Who sees what

    @Test
    void whenDeniedWorksForCalls() throws Exception {
        ext.action("vip", new ActionInfo("Vip", null, "demo.vip"), click -> null);
        Element hidden = call("hide", "demo:vip", null);
        hidden.action.whenDenied = "hidden";
        Element disabled = call("off", "demo:gone", null);
        disabled.action.whenDenied = "disabled";
        open(gui("shop", hidden, disabled, go()), null);
        GuiDefinition view = lastView();
        assertTrue(view.find("hide").isEmpty());
        assertEquals(Boolean.TRUE, view.find("off").orElseThrow().disabled, "a missing handler counts as blocked");
        assertNull(view.find("go").orElseThrow().disabled);
        t.platform.perms.add("demo.vip");
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertTrue(lastView().find("hide").isPresent());
    }

    @Test
    void thePlayerGetsNoCallDetails() throws Exception {
        Element e = call("go", "demo:stop", Map.of("secret", "{param.bot}", "a", "{input.field}"));
        e.bind = new Element.Bindings();
        e.bind.value = "ext:demo.secret";
        GuiDefinition g = gui("shop", field("field", null, 5), e);
        g.editPolicy = new io.zfzfg.mygui.common.model.EditPolicy();
        Element gone = label("hidden");
        gone.id = "gone";
        gone.hidden = true;
        g.elements.add(gone);
        open(g, Map.of("bot", "three"));
        String sentText = sent(Protocol.GUI_OPEN).getLast().body().toString();
        for (String secret : List.of("demo:stop", "secret", "three", "editPolicy", "bind", "\"gone\"")) assertFalse(sentText.contains(secret), secret);
        assertEquals(List.of("field"), lastView().find("go").orElseThrow().action.inputs);
        click("shop", "gone", null);
        assertEquals(List.of(), calls);
    }

    @Test
    void infoAndWarningsDescribeCalls() throws Exception {
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.MANAGE));
        ext.action("vip", new ActionInfo("Vip", null, "demo.vip"), click -> null);
        store(gui("shop", call("a", "demo:vip", null), call("b", "demo:gone", null), go()));
        MyGuiServer.GuiInfo info = t.server.describe("shop", P);
        assertEquals(3, info.buttons().size());
        assertEquals("call", info.buttons().get(0).mode());
        assertEquals("demo.vip", info.buttons().get(0).permission());
        assertTrue(info.buttons().get(0).blocked());
        assertTrue(info.buttons().get(1).blocked(), "missing handler");
        assertFalse(info.buttons().get(2).blocked());

        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        String list = t.last().body().toString();
        assertTrue(list.contains("mygui.validation.call_missing"), list);
        assertTrue(list.contains("\"commandCount\":3"), list);
        assertTrue(list.contains("\"consoleCount\":0"), list);
    }

    // ---- Click results

    @Test
    void resultsDoWhatTheySay() throws Exception {
        Element e = go();
        e.action.feedback = "Done %player%";
        e.action.cooldown = 10;
        open(gui("shop", e), null);

        answer = ClickResult.error("§cNot now");
        click();
        assertEquals("mygui.error.plugin", lastKey());
        assertEquals("Not now", t.last().body().getAsJsonArray("args").get(0).getAsString());
        answer = ClickResult.toast("Hi");
        click();
        assertEquals(2, calls.size(), "an error starts no cooldown");
        List<Envelope> toasts = sent(Protocol.TOAST);
        assertEquals("Hi", toasts.get(toasts.size() - 2).body().getAsJsonArray("args").get(0).getAsString());
        assertEquals("Done Tester", toasts.getLast().body().getAsJsonArray("args").get(0).getAsString());
        click();
        assertEquals("mygui.error.cooldown", lastKey());
    }

    @Test
    void closeResultAndCloseAfterClose() throws Exception {
        open(gui("shop", go()), null);
        answer = ClickResult.close();
        click();
        assertEquals(Protocol.GUI_CLOSE, t.last().type());
        click();
        assertEquals(1, calls.size(), "closed");

        Element e = go();
        e.action.closeAfter = true;
        open(gui("shop", e), null);
        answer = null;
        click();
        assertEquals(Protocol.GUI_CLOSE, t.last().type());
    }

    @Test
    void openResultGoesThroughTheAccessCheckAndSetsParams() throws Exception {
        Element e = go();
        e.action.closeAfter = true;
        store(gui("shop", e), gui("other", label("[{param.bot}]")));
        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("bot", "old")));

        answer = ClickResult.open("other", Map.of("bot", "new"));
        click();
        assertEquals(Protocol.GUI_OPEN, t.last().type(), "close-after does not close the new GUI");
        assertEquals("[new]", lastView().find("label").orElseThrow().text);

        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        answer = ClickResult.open("gone", Map.of());
        click();
        assertEquals("mygui.error.gui_not_found", lastKey());

        answer = ClickResult.open("other", Map.of("Bad Key", "x"));
        click();
        assertEquals("mygui.error.command_failed", lastKey());

        t.platform.perms.add(Permissions.MANAGE);
        assertNull(t.server.setAccess(P, "other", "permission", "demo.other"));
        answer = ClickResult.open("other", null);
        click();
        assertEquals("mygui.error.no_permission", lastKey());
    }

    @Test
    void aHandlerThatOpensAnotherGuiIsNotClosedByCloseAfter() throws Exception {
        ext.action("move", ActionInfo.of("Move"), click -> {
            api.open(P, "other", Map.of());
            return ClickResult.ok();
        });
        Element e = call("go", "demo:move", null);
        e.action.closeAfter = true;
        store(gui("shop", e), gui("other", label("x")));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        click();
        assertEquals(Protocol.GUI_OPEN, t.last().type());
    }

    // ---- Values and lists

    @Test
    void valuesGetContextAndStayClean() throws Exception {
        List<ValueContext> seen = new ArrayList<>();
        ext.values((key, context) -> {
            seen.add(context);
            return switch (key) {
                case "health" -> "§c20\n{player}";
                case "long" -> "x".repeat(Limits.MAX_TEXT_LENGTH + 5);
                default -> null;
            };
        });
        Element longOne = label("{ext:demo.long}");
        longOne.id = "long";
        open(gui("shop", label("{ext:demo.health} {ext:demo.none} {ext:other.x}"), longOne), Map.of("bot", "three"));
        GuiDefinition view = lastView();
        assertEquals("20 {player} {ext:demo.none} {ext:other.x}", view.find("label").orElseThrow().text);
        assertEquals(Limits.MAX_TEXT_LENGTH, view.find("long").orElseThrow().text.length());
        assertEquals(new ValueContext(P, Map.of("bot", "three")), seen.getFirst());
    }

    @Test
    void aValueCutOnTheLimitKeepsWholeCharacters() throws Exception {
        String emoji = "\uD83D\uDE00";
        ext.values((key, context) -> "x".repeat(Limits.MAX_TEXT_LENGTH - 1) + emoji + "tail");
        open(gui("shop", label("{ext:demo.x}")), null);
        assertEquals("x".repeat(Limits.MAX_TEXT_LENGTH - 1), lastView().find("label").orElseThrow().text,
                "the emoji straddles the limit, so the cut ends before it instead of on a lone surrogate");
    }

    @Test
    void aFailingValueSourceDoesNotBreakTheView() throws Exception {
        ext.values((key, context) -> {
            throw new IllegalStateException("boom");
        });
        open(gui("shop", label("a {ext:demo.x} b"), go()), null);
        assertEquals("a {ext:demo.x} b", lastView().find("label").orElseThrow().text);
        open(gui("shop", label("{ext:demo.y}"), go()), null);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("Demo")).count(), "one line, not one per view");
    }

    @Test
    void aStackOverflowingValueSourceDoesNotBreakTheView() throws Exception {
        ext.values((key, context) -> {
            throw new StackOverflowError("boom");
        });
        open(gui("shop", label("a {ext:demo.x} b"), go()), null);
        assertEquals("a {ext:demo.x} b", lastView().find("label").orElseThrow().text);
        open(gui("shop", label("{ext:demo.y}"), go()), null);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("Demo")).count(), "one line, not one per view");
    }

    @Test
    void aSlowValueSourceIsLogged() throws Exception {
        ext.values((key, context) -> {
            sleep(ExtensionRegistry.SLOW_MS + 20);
            return "1";
        });
        open(gui("shop", label("{ext:demo.x}")), null);
        assertEquals("1", lastView().find("label").orElseThrow().text);
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Demo") && w.contains(" ms")), t.platform.warnings.toString());
    }

    @Test
    void listsGetParamsAndBadRowsLeaveTheViewWhole() throws Exception {
        List<ValueContext> seen = new ArrayList<>();
        List<Map<String, String>> rows = new ArrayList<>();
        rows.add(null);
        Map<String, String> holes = new HashMap<>();
        holes.put("id", null);
        holes.put(null, "x");
        holes.put("name", "kept");
        rows.add(holes);
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { throw new AssertionError("the context version wins"); }
            @Override
            public List<Map<String, String>> fetch(ValueContext context, int limit) {
                seen.add(context);
                if (context.params().containsKey("fail")) throw new IllegalStateException("boom");
                if (context.params().containsKey("slow")) sleep(ExtensionRegistry.SLOW_MS + 20);
                return rows;
            }
        });
        GuiDefinition g = listGui(Map.of("a", "{row.name}"));
        open(g, Map.of("bot", "three"));
        assertEquals(Map.of("bot", "three"), seen.getFirst().params());
        click("shop", ListExpander.rowId("pick", 0), null);
        assertEquals("kept", calls.getFirst().args().get("a"));

        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("fail", "1")));
        assertTrue(lastView().find("box").isPresent());
        assertTrue(lastView().find(ListExpander.rowId("pick", 0)).isEmpty());
        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("slow", "1")));
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("demo-rows") && w.contains(" ms")), t.platform.warnings.toString());
    }

    @Test
    void aStackOverflowingDataSourceShowsAnEmptyList() throws Exception {
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { throw new StackOverflowError("boom"); }
        });
        assertDoesNotThrow(() -> open(listGui(Map.of("a", "{row.name}")), null));
        assertTrue(lastView().find("box").isPresent());
        assertTrue(lastView().find(ListExpander.rowId("pick", 0)).isEmpty());
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("demo-rows") && w.contains("failed")), t.platform.warnings.toString());
    }

    @Test
    void repeatedDataSourceFailuresLogOnceAMinutePerSource() throws Exception {
        for (String name : List.of("demo-failing", "demo-other-failing")) {
            ext.list(new DataSource() {
                @Override
                public String name() { return name; }
                @Override
                public List<Map<String, String>> fetch(UUID player, int limit) { throw new IllegalStateException("boom"); }
            });
        }
        GuiDefinition g = listGui("demo-failing", Map.of("a", "{row.name}"));
        open(g, null);
        open(g, null);
        open(g, null);
        assertTrue(lastView().find("box").isPresent());
        assertTrue(lastView().find(ListExpander.rowId("pick", 0)).isEmpty(), "a failed source still shows an empty list");
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-failing") && w.contains("failed")).count(),
                "one line, not one per view: " + t.platform.warnings);

        open(listGui("demo-other-failing", Map.of("a", "{row.name}")), null);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-other-failing") && w.contains("failed")).count(),
                "another source logs on its own: " + t.platform.warnings);

        PlayerView.lastLog.replaceAll((what, last) -> last - PlayerView.LOG_GAP_NANOS);
        open(g, null);
        assertEquals(2, t.platform.warnings.stream().filter(w -> w.contains("demo-failing") && w.contains("failed")).count(),
                "after the window a recurrence logs again: " + t.platform.warnings);
        assertTrue(lastView().find(ListExpander.rowId("pick", 0)).isEmpty());
    }

    @Test
    void repeatedSlowFetchesLogOnceAMinuteAndAFailureStillLogs() throws Exception {
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-slow"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return List.of(Map.of("name", "a")); }
            @Override
            public List<Map<String, String>> fetch(ValueContext context, int limit) {
                sleep(ExtensionRegistry.SLOW_MS + 20);
                if (context.params().containsKey("fail")) throw new IllegalStateException("boom");
                return List.of(Map.of("name", "a"));
            }
        });
        GuiDefinition g = listGui("demo-slow", Map.of("a", "{row.name}"));
        open(g, null);
        open(g, null);
        open(g, null);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-slow") && w.contains(" ms")).count(),
                "one line, not one per view: " + t.platform.warnings);
        click("shop", ListExpander.rowId("pick", 0), null);
        assertEquals("a", calls.getFirst().args().get("a"), "a slow source still delivers its rows");

        open(g, Map.of("fail", "1"));
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-slow") && w.contains("failed")).count(),
                "a different kind from the same source logs too: " + t.platform.warnings);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-slow") && w.contains(" ms")).count(),
                "the slow line stays throttled: " + t.platform.warnings);
        assertTrue(lastView().find(ListExpander.rowId("pick", 0)).isEmpty());
    }

    @Test
    void badSlotRowsLogOnceAMinuteAndKeptRowsStay() throws Exception {
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-slots"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return List.of(Map.of("slot", "0", "name", "a"), Map.of("slot", "0", "name", "b"),
                        Map.of("slot", "9", "name", "c"), Map.of("name", "d"));
            }
        });
        GuiDefinition g = listGui("demo-slots", Map.of("a", "{row.name}"));
        g.find("box").orElseThrow().list.slots = 2;
        open(g, null);
        open(g, null);
        open(g, null);
        assertEquals(1, t.platform.warnings.stream().filter(w -> w.contains("demo-slots") && w.contains("without a free slot")).count(),
                "one line, not one per bad row or view: " + t.platform.warnings);
        click("shop", ListExpander.rowId("pick", 0), null);
        assertEquals("a", calls.getFirst().args().get("a"), "the row in a free slot stays");
        click("shop", ListExpander.rowId("pick", 1), null);
        assertEquals(1, calls.size(), "a free slot still holds nothing to click");
    }

    // ---- Registry

    @Test
    void namespacesAndIdsFollowTheRules() {
        for (String bad : List.of("", "UP", "with-dash", "x".repeat(17))) assertThrows(IllegalArgumentException.class, () -> api.register("Demo", bad), bad);
        assertThrows(IllegalArgumentException.class, () -> api.register("Demo", null));
        assertThrows(IllegalArgumentException.class, () -> api.register(" ", "free"));
        assertThrows(IllegalArgumentException.class, () -> api.register("Other", "demo"), "taken");
        assertThrows(IllegalArgumentException.class, () -> ext.action("Bad Id", ActionInfo.of("x"), c -> null));
        assertThrows(IllegalArgumentException.class, () -> ext.action("stop", ActionInfo.of("x"), c -> null), "already there");
        assertThrows(IllegalArgumentException.class, () -> ext.action("nohandler", ActionInfo.of("x"), null));
        assertThrows(IllegalArgumentException.class, () -> ext.action("noinfo", null, c -> null));
        assertThrows(IllegalArgumentException.class, () -> ext.list(new DataSource() {
            @Override
            public String name() { return "top_kills"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return List.of(); }
        }), "foreign name");
        assertThrows(IllegalArgumentException.class, () -> ext.list(null));
        assertEquals("demo", ext.namespace());
        assertEquals("Demo", t.server.extensions().ownerOf("demo").orElseThrow());
        assertEquals(1, t.server.extensions().all().size());
        assertEquals(1, t.server.extensions().all().getFirst().actions().size());
    }

    @Test
    void registeringAgainReplacesTheOldExtension() {
        rows(List.of());
        GuiExtension second = api.register("Demo", "demo");
        assertFalse(t.server.extensions().hasAction("demo:stop"));
        assertFalse(t.server.dataSources().has("demo-rows"));
        assertThrows(IllegalStateException.class, () -> ext.action("x", ActionInfo.of("x"), c -> null), "stale handle");
        second.action("go", ActionInfo.of("Go"), c -> null);
        ext.close();
        assertTrue(t.server.extensions().hasAction("demo:go"), "a stale handle can't remove its successor");
    }

    @Test
    void closeAndOwnerRemovalTakeEverything() throws Exception {
        rows(List.of());
        ext.values((key, context) -> "1");
        ext.close();
        assertFalse(t.server.extensions().hasAction("demo:stop"));
        assertFalse(t.server.extensions().hasValues("demo"));
        assertFalse(t.server.dataSources().has("demo-rows"));
        assertTrue(t.server.extensions().ownerOf("demo").isEmpty());
        GuiExtension taken = api.register("Other", "demo");
        taken.action("a", ActionInfo.of("A"), c -> null);
        api.register("Other", "second").values((key, context) -> "1");
        t.server.extensions().removeOwner("Nobody");
        assertEquals(2, t.server.extensions().all().size());
        t.server.extensions().removeOwner("Other");
        assertEquals(List.of(), t.server.extensions().all());
    }

    @Test
    void aPluginGoingAwayRefreshesOpenGuisAndBreaksItsButtons() throws Exception {
        Element e = go();
        e.action.whenDenied = "disabled";
        e.text = "go";
        open(gui("shop", e), null);
        ext.close();
        t.server.tick();
        Envelope update = t.last();
        assertEquals(Protocol.GUI_UPDATE, update.type());
        assertTrue(update.body().toString().contains("\"disabled\":true"));
        click();
        assertEquals("mygui.error.button_broken", lastKey());
    }

    @Test
    void everyEntryChecksTheThread() {
        GuiExtension handle = ext;
        t.platform.mainThread = false;
        List<Runnable> entries = List.of(
                () -> api.register("Demo", "x"), () -> api.hasMod(P), () -> api.open(P, "x", null), () -> api.close(P),
                () -> api.refresh(P), () -> api.refreshGui("x"), () -> api.toast(P, "x"),
                () -> handle.action("a", ActionInfo.of("a"), c -> null), () -> handle.asyncAction("a", ActionInfo.of("a"), c -> null),
                () -> handle.fragment("a", "{}"), () -> handle.values(null), () -> handle.list(null),
                () -> handle.texture(new byte[0]), () -> handle.installGui("{}", "1"), handle::close);
        for (Runnable entry : entries) assertThrows(IllegalStateException.class, entry::run);
        t.platform.mainThread = true;
        assertTrue(t.server.extensions().hasAction("demo:stop"));
    }

    @Test
    void anEmptyFileIsRejected() {
        InstallResult result = ext.installGui("{}", "1");
        assertEquals(InstallResult.Status.REJECTED, result.status());
        assertFalse(result.problems().isEmpty());
    }

    @Test
    void theCatalogOffersActionsAndValuesAndSurvivesABadSource() throws Exception {
        ext.action("secret", new ActionInfo("Secret", "Opens it", "demo.secret"), click -> ClickResult.ok());
        ext.values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return null;
            }

            @Override
            public List<io.zfzfg.mygui.api.ValueInfo> catalog() {
                return java.util.Arrays.asList(new io.zfzfg.mygui.api.ValueInfo("health", "Health", "20"), null,
                        new io.zfzfg.mygui.api.ValueInfo("ext:other.foreign", "Foreign", "1"), new io.zfzfg.mygui.api.ValueInfo("bad key", "Bad", "1"));
            }
        });
        GuiExtension broken = api.register("Bad", "bad");
        broken.values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return null;
            }

            @Override
            public List<io.zfzfg.mygui.api.ValueInfo> catalog() {
                throw new IllegalStateException("boom");
            }
        });
        t.platform.perms.add("demo.secret");
        t.platform.perms.add(Permissions.CREATOR);
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        JsonObject catalog = t.last().obj("catalog");
        assertEquals("[{\"key\":\"ext:demo.health\",\"label\":\"Health\",\"sample\":\"20\"}]", catalog.get("values").toString());
        Map<String, JsonObject> actions = new HashMap<>();
        catalog.getAsJsonArray("actions").forEach(row -> actions.put(row.getAsJsonObject().get("ref").getAsString(), row.getAsJsonObject()));
        assertEquals("Opens it", actions.get("demo:secret").get("description").getAsString());
        assertTrue(actions.get("demo:secret").get("hasPermission").getAsBoolean());
        assertEquals("Stop", actions.get("demo:stop").get("label").getAsString());
        assertFalse(actions.get("demo:stop").get("hasPermission").getAsBoolean(), "without an own node it needs the console right, like saving");
    }

    @Test
    void hugeCatalogTextsAreClippedSoTheEditorListArrives() throws Exception {
        String huge = "x".repeat(2_000_000);
        ext.action("huge", new ActionInfo(huge, huge, null), click -> ClickResult.ok());
        ext.action("plain", new ActionInfo(null, null, null), click -> ClickResult.ok());
        ext.values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return null;
            }

            @Override
            public List<io.zfzfg.mygui.api.ValueInfo> catalog() {
                return List.of(new io.zfzfg.mygui.api.ValueInfo("health", huge, huge),
                        new io.zfzfg.mygui.api.ValueInfo("plain", null, null));
            }
        });
        t.platform.perms.add(Permissions.CREATOR);
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.last().type());
        JsonObject catalog = t.last().obj("catalog");
        Map<String, JsonObject> actions = new HashMap<>();
        catalog.getAsJsonArray("actions").forEach(row -> actions.put(row.getAsJsonObject().get("ref").getAsString(), row.getAsJsonObject()));
        String clipped = "x".repeat(Limits.MAX_TEXT_LENGTH);
        assertEquals(clipped, actions.get("demo:huge").get("label").getAsString());
        assertEquals(clipped, actions.get("demo:huge").get("description").getAsString());
        assertEquals("demo:plain", actions.get("demo:plain").get("label").getAsString(), "a null label still falls back to the ref");
        assertFalse(actions.get("demo:plain").has("description"), "a null description is still omitted");
        assertEquals("[{\"key\":\"ext:demo.health\",\"label\":\"" + clipped + "\",\"sample\":\"" + clipped + "\"},"
                + "{\"key\":\"ext:demo.plain\",\"label\":\"ext:demo.plain\"}]", catalog.get("values").toString());
    }

    @Test
    void aStackOverflowingCatalogStaysLocal() throws Exception {
        ext.values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return null;
            }

            @Override
            public List<io.zfzfg.mygui.api.ValueInfo> catalog() {
                return List.of(new io.zfzfg.mygui.api.ValueInfo("health", "Health", "20"));
            }
        });
        api.register("Bad", "bad").values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return null;
            }

            @Override
            public List<io.zfzfg.mygui.api.ValueInfo> catalog() {
                throw new StackOverflowError("boom");
            }
        });
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-columns"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return List.of(); }
            @Override
            public List<String> columns() { throw new StackOverflowError("boom"); }
        });
        t.platform.perms.add(Permissions.CREATOR);
        assertDoesNotThrow(() -> t.receive(Protocol.EDITOR_LIST, new JsonObject()));
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.last().type());
        JsonObject catalog = t.last().obj("catalog");
        assertTrue(catalog.getAsJsonObject("sources").has("demo-columns"));
        assertEquals(0, catalog.getAsJsonObject("sources").getAsJsonArray("demo-columns").size());
        assertEquals("[{\"key\":\"ext:demo.health\",\"label\":\"Health\",\"sample\":\"20\"}]", catalog.get("values").toString());
    }

    @Test
    void refreshIsOncePerTickAndOnlyForMarkedSessions() throws Exception {
        AtomicInteger builds = new AtomicInteger();
        ext.values(new ValueSource() {
            @Override
            public String value(String key, ValueContext context) {
                return String.valueOf(builds.incrementAndGet());
            }
        });
        store(gui("shop", label("{ext:demo.n}")), gui("other", label("{ext:demo.n}")));
        api.refresh(P);
        t.server.tick();
        assertEquals(0, builds.get(), "nothing open");

        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertEquals(1, builds.get());
        t.server.tick();
        assertEquals(1, builds.get(), "not marked, no interval");

        api.refresh(P);
        api.refresh(P);
        api.refreshGui("shop");
        t.server.tick();
        assertEquals(2, builds.get());
        assertEquals(Protocol.GUI_UPDATE, t.last().type());
        t.server.tick();
        assertEquals(2, builds.get());

        api.refreshGui("other");
        api.refreshGui(null);
        t.server.tick();
        assertEquals(2, builds.get(), "another GUI");

        api.refresh(P);
        api.close(P);
        t.server.tick();
        assertEquals(2, builds.get(), "closed in between");
    }

    @Test
    void aRefreshKeepsParams() throws Exception {
        ext.values((key, context) -> context.params().get("bot"));
        open(gui("shop", label("{ext:demo.bot}")), Map.of("bot", "one"));
        api.refresh(P);
        t.server.tick();
        click("shop", "nothing", null);
        assertEquals("one", lastView().find("label").orElseThrow().text);
        assertTrue(sent(Protocol.GUI_UPDATE).isEmpty(), "same value, nothing to send");
    }

    @Test
    void aStackOverflowingSourceDoesNotStopTheRefreshOfOthers() throws Exception {
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { throw new StackOverflowError("boom"); }
        });
        UUID other = TestServer.OTHER;
        t.helloAs(other);
        store(listGui(Map.of("a", "{row.name}")), gui("other", label("Online: {online}")));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertEquals(OpenResult.OK, api.open(other, "other", null));

        t.platform.online = 9;
        api.refresh(P);
        api.refresh(other);
        assertDoesNotThrow(() -> t.server.tick());

        Envelope update = t.lastTo(other);
        assertEquals(Protocol.GUI_UPDATE, update.type());
        assertEquals("Online: 9", update.body().getAsJsonObject("values").getAsJsonObject("label").get("text").getAsString());
    }

    @Test
    void aStackOverflowInOneRefreshStaysInThatSession() throws Exception {
        open(gui("shop", label("Online: {online}")), null);
        t.platform.online = 9;
        t.platform.overflowSendFor.add(P);
        api.refresh(P);
        assertDoesNotThrow(() -> t.server.tick());
        assertTrue(t.platform.warnings().stream().anyMatch(w -> w.contains("Live refresh failed for shop")), t.platform.warnings().toString());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void refreshOpenContinuesWhenOneSendOverflows() throws Exception {
        UUID other = TestServer.OTHER;
        t.helloAs(other);
        store(gui("shop", label("x")));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertEquals(OpenResult.OK, api.open(other, "shop", null));

        t.platform.overflowSendFor.add(P);
        assertDoesNotThrow(() -> t.server.refreshOpen("shop"));
        assertEquals(Protocol.GUI_OPEN, t.lastTo(other).type());
        assertTrue(t.platform.warnings().stream().anyMatch(w -> w.contains("Refresh failed for shop")), t.platform.warnings().toString());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void hasModToastAndNoMod() throws Exception {
        store(gui("shop", go()));
        assertTrue(api.hasMod(P));
        api.toast(P, "§cHello\nthere");
        assertEquals(Protocol.TOAST, t.last().type());
        assertEquals("Hello there", t.last().body().getAsJsonArray("args").get(0).getAsString());
        int before = t.platform.sent.size();
        api.toast(P, null);
        UUID stranger = UUID.randomUUID();
        api.toast(stranger, "x");
        assertEquals(before, t.platform.sent.size());
        assertFalse(api.hasMod(stranger));
        assertEquals(OpenResult.NO_MOD, api.open(stranger, "shop", null));
        assertEquals(List.of(), t.platform.messages, "the plugin decides what to tell them");
    }
}
