package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.ClickContext;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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

/** Live state through {@code bind}: what the player gets, what updates carry, and that a hidden element is gone for a click too. */
class BindTest {
    private static final String HASH = "ab".repeat(32);
    @TempDir
    Path dir;
    TestServer t;
    MyGuiApi api;
    GuiExtension ext;
    final Map<String, String> values = new HashMap<>();
    final List<Map<String, String>> rows = new ArrayList<>();
    final AtomicInteger fetches = new AtomicInteger();
    final List<ClickContext> calls = new ArrayList<>();
    ClickResult answer = ClickResult.ok();

    @BeforeEach
    void setUp() throws Exception {
        t = new TestServer(dir);
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        api = t.server.api();
        ext = api.register("Demo", "demo");
        ext.values((key, context) -> values.get(key));
        ext.list(new DataSource() {
            @Override
            public String name() { return "demo-rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                fetches.incrementAndGet();
                return rows;
            }
        });
        ext.action("go", ActionInfo.of("Go"), click -> {
            calls.add(click);
            return answer;
        });
    }

    private static Element el(String id, ElementType type) {
        return new Element(id, type, new Rect(0, 0, 30, 10));
    }

    private static Element bound(String id, ElementType type, java.util.function.Consumer<Element.Bindings> setup) {
        Element e = el(id, type);
        e.bind = new Element.Bindings();
        setup.accept(e.bind);
        return e;
    }

    private static Element call(Element e) {
        e.action = new Action(ActionType.CALL, "demo:go");
        return e;
    }

    private static Element visibleIf(String id, String key) {
        return bound(id, ElementType.BUTTON, b -> b.visible = key);
    }

    private void open(Element... elements) throws Exception {
        open(0, elements);
    }

    private void open(int refresh, Element... elements) throws Exception {
        GuiDefinition g = new GuiDefinition();
        g.id = "shop";
        g.refresh = refresh > 0 ? refresh : null;
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.addAll(List.of(elements));
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/shop.json"), GuiCodec.toJson(g), StandardCharsets.UTF_8);
        t.server.reload(Map.of());
        assertEquals(OpenResult.OK, api.open(TestServer.PLAYER, "shop", Map.of("bot", "7")));
    }

    private void click(String element, Map<String, String> fieldValues) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", element);
        if (fieldValues != null) {
            JsonObject v = new JsonObject();
            fieldValues.forEach(v::addProperty);
            body.add("values", v);
        }
        t.receive(Protocol.GUI_CLICK, body);
    }

    private List<Envelope> sent(String type) throws Exception {
        List<Envelope> out = new ArrayList<>();
        for (byte[] raw : t.platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (env.type().equals(type)) out.add(env);
        }
        return out;
    }

    private GuiDefinition view() throws Exception {
        return GuiCodec.GSON.fromJson(sent(Protocol.GUI_OPEN).getLast().body().get("gui"), GuiDefinition.class);
    }

    private JsonObject lastUpdate() throws Exception {
        return sent(Protocol.GUI_UPDATE).getLast().body();
    }

    // ---- States

    @Test
    void selectedComparesWithItsText() throws Exception {
        values.put("mode", "follow");
        open(bound("a", ElementType.BUTTON, b -> { b.selected = "ext:demo.mode"; b.selectedValue = "follow"; }),
                bound("b", ElementType.BUTTON, b -> { b.selected = "ext:demo.mode"; b.selectedValue = "stay"; }),
                bound("plain", ElementType.BUTTON, b -> b.selected = "ext:demo.mode"),
                bound("tab", ElementType.BUTTON, b -> { b.selected = "gui.id"; b.selectedValue = "shop"; }),
                bound("missing", ElementType.BUTTON, b -> { b.selected = "ext:demo.none"; b.selectedValue = "x"; }));
        GuiDefinition v = view();
        assertEquals(true, v.find("a").orElseThrow().selected);
        assertNull(v.find("b").orElseThrow().selected);
        assertNull(v.find("plain").orElseThrow().selected, "without a text the value has to be true");
        assertEquals(true, v.find("tab").orElseThrow().selected, "a tab knows the page it is on");
        assertNull(v.find("missing").orElseThrow().selected);
    }

    @Test
    void aSelectedStateFromAFileIsNotBelieved() throws Exception {
        Element e = el("a", ElementType.BUTTON);
        e.selected = true;
        open(e);
        assertNull(view().find("a").orElseThrow().selected);
    }

    @Test
    void anUpdateCarriesStates() throws Exception {
        values.putAll(Map.of("mode", "stay", "can", "true", "state", "danger"));
        open(bound("a", ElementType.BUTTON, b -> { b.selected = "ext:demo.mode"; b.selectedValue = "follow"; b.enabled = "ext:demo.can"; b.variant = "ext:demo.state"; }));
        assertEquals("danger", view().find("a").orElseThrow().style.variant);
        values.putAll(Map.of("mode", "follow", "can", "false", "state", "nonsense"));
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonObject v = lastUpdate().getAsJsonObject("values").getAsJsonObject("a");
        assertTrue(v.get("selected").getAsBoolean());
        assertTrue(v.get("disabled").getAsBoolean());
        assertEquals("", v.get("variant").getAsString(), "an unknown variant removes it");
    }

    @Test
    void aMissingVariantValueKeepsTheAuthoredOne() throws Exception {
        Element e = bound("a", ElementType.BUTTON, b -> b.variant = "ext:demo.none");
        e.style.variant = "warning";
        open(e);
        assertEquals("warning", view().find("a").orElseThrow().style.variant);
    }

    @Test
    void enabledFailsClosedAndAGreyedElementCantBeClicked() throws Exception {
        open(call(bound("go", ElementType.BUTTON, b -> b.enabled = "ext:demo.can")));
        assertEquals(true, view().find("go").orElseThrow().disabled, "no value: not enabled");
        click("go", null);
        assertEquals(List.of(), calls);

        values.put("can", "TRUE");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        click("go", null);
        assertEquals(1, calls.size());

        values.put("can", "nope");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        t.clock.addAndGet(1000);
        click("go", null);
        assertEquals(1, calls.size());
    }

    @Test
    void aGreyedRowCopyCantBeClicked() throws Exception {
        rows.add(Map.of("can", "false"));
        rows.add(Map.of("can", "true"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element button = call(bound("go", ElementType.BUTTON, b -> b.enabled = "row.can"));
        button.parent = "list";
        open(list, button);
        click("go~0", null);
        assertEquals(List.of(), calls);
        click("go~1", null);
        assertEquals(1, calls.size());
    }

    @Test
    void anEmptyListShowsItsTextWithLiveValues() throws Exception {
        values.put("who", "Bob");
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        list.list.emptyText = "None for {ext:demo.who}";
        open(list);
        assertEquals("None for Bob", view().find("list~empty").orElseThrow().text);
        rows.add(Map.of());
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertTrue(lastUpdate().has("elements"), "the text leaving changes the structure");
    }

    @Test
    void aProgressBarFollowsItsValues() throws Exception {
        values.putAll(Map.of("hp", "5", "max", "20", "state", "danger"));
        open(bound("bar", ElementType.PROGRESS, b -> { b.value = "ext:demo.hp"; b.max = "ext:demo.max"; b.variant = "ext:demo.state"; }));
        Element bar = view().find("bar").orElseThrow();
        assertEquals(5.0, bar.value);
        assertEquals(20.0, bar.max);
        assertEquals("danger", bar.style.variant);
        values.put("hp", "6");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals(6.0, lastUpdate().getAsJsonObject("values").getAsJsonObject("bar").get("value").getAsDouble());
    }

    @Test
    void aCountOnlyShowsWhatMeansSomething() throws Exception {
        rows.add(Map.of("n", "32"));
        rows.add(Map.of("n", "1"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element item = bound("slot", ElementType.ITEM, b -> b.count = "row.n");
        item.item = "minecraft:stone";
        item.parent = "list";
        Element fixed = bound("fixed", ElementType.ITEM, b -> b.count = "ext:demo.n");
        fixed.item = "minecraft:stone";
        fixed.count = "99";
        values.put("n", "bad");
        open(list, item, fixed);
        assertEquals("32", view().find("slot~0").orElseThrow().count);
        assertNull(view().find("slot~1").orElseThrow().count);
        assertNull(view().find("fixed").orElseThrow().count, "nothing from a file counts");
        values.put("n", "64");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals("64", lastUpdate().getAsJsonObject("values").getAsJsonObject("fixed").get("count").getAsString());
    }

    @Test
    void slotsFillAGridAndAFreeOneCantBeClicked() throws Exception {
        rows.add(Map.of("slot", "1", "id", "a"));
        rows.add(Map.of("slot", "1", "id", "twice"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 3, 12);
        list.list.slots = 3;
        Element button = call(el("go", ElementType.BUTTON));
        button.parent = "list";
        button.action.args = Map.of("id", "{row.id}");
        open(list, button);
        GuiDefinition v = view();
        assertNull(v.find("go~0").orElseThrow().action);
        assertNotNull(v.find("go~1").orElseThrow().action);
        assertNull(v.find("go~2").orElseThrow().action);
        click("go~0", null);
        assertEquals(List.of(), calls);
        click("go~1", null);
        assertEquals("a", calls.getFirst().args().get("id"));
        assertTrue(t.platform.warnings().stream().anyMatch(line -> line.contains("without a free slot")), t.platform.warnings().toString());
    }

    @Test
    void aFieldErrorNamesOnlyAFieldTheActionReads() throws Exception {
        Element field = el("name", ElementType.TEXT_INPUT);
        field.rect = new Rect(0, 20, 30, 10);
        Element button = call(el("go", ElementType.BUTTON));
        button.action.args = Map.of("n", "{input.name}");
        open(field, button);
        answer = ClickResult.fieldError("name", "Taken");
        click("go", Map.of("name", "Bob"));
        JsonObject error = sent(Protocol.ERROR).getLast().body();
        assertEquals("mygui.error.plugin", error.get("key").getAsString());
        assertEquals("Taken", error.getAsJsonArray("args").get(0).getAsString());
        assertEquals("name", error.get("field").getAsString());

        t.clock.addAndGet(1000);
        answer = ClickResult.fieldError("elsewhere", null);
        click("go", Map.of("name", "Bob"));
        assertFalse(sent(Protocol.ERROR).getLast().body().has("field"));
    }

    @Test
    void aFieldErrorFromARowButtonNamesTheFieldItReads() throws Exception {
        rows.add(Map.of("id", "a"));
        Element field = el("amount", ElementType.TEXT_INPUT);
        field.rect = new Rect(0, 20, 30, 10);
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element button = call(el("go", ElementType.BUTTON));
        button.parent = "list";
        button.action.args = Map.of("n", "{input.amount}", "id", "{row.id}");
        open(field, list, button);
        answer = ClickResult.fieldError("amount", "Nope");
        click("go~0", Map.of("amount", "5"));
        assertEquals(1, calls.size());
        JsonObject error = sent(Protocol.ERROR).getLast().body();
        assertEquals("amount", error.get("field").getAsString());

        t.clock.addAndGet(1000);
        answer = ClickResult.fieldError("elsewhere", null);
        click("go~0", Map.of("amount", "5"));
        assertEquals(2, calls.size());
        assertFalse(sent(Protocol.ERROR).getLast().body().has("field"));
    }

    @Test
    void aMemberLeftOutClosesTheStackForThisPlayerAndComesBack() throws Exception {
        values.put("on", "false");
        Element box = el("box", ElementType.PANEL);
        box.rect = new Rect(0, 0, 50, 50);
        box.stack = new Element.StackConfig();
        Element first = visibleIf("first", "ext:demo.on");
        first.stackIn = "box";
        Element second = el("second", ElementType.LABEL);
        second.stackIn = "box";
        open(box, first, second);
        Element shown = view().find("second").orElseThrow();
        assertEquals(0, shown.rect.y);
        assertNull(shown.stackIn, "the client gets finished rectangles");
        assertNull(view().find("box").orElseThrow().stack);

        values.put("on", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonObject update = lastUpdate();
        assertTrue(update.has("elements"));
        assertTrue(update.getAsJsonArray("elements").toString().contains("\"y\":10"), update.toString());
    }

    private static Element stackPanel() {
        Element box = el("box", ElementType.PANEL);
        box.rect = new Rect(0, 0, 90, 90);
        box.stack = new Element.StackConfig();
        return box;
    }

    private static Element stackButton(String id) {
        Element e = call(el(id, ElementType.BUTTON));
        e.stackIn = "box";
        return e;
    }

    @Test
    void aHiddenPanelHidesItsMembersAndTheirClicks() throws Exception {
        Element box = stackPanel();
        box.hidden = true;
        open(box, stackButton("first"), stackButton("second"));
        GuiDefinition v = view();
        assertTrue(v.find("box").isEmpty());
        assertTrue(v.find("first").isEmpty(), "a member of a hidden panel must not reach the player");
        assertTrue(v.find("second").isEmpty());
        click("first", null);
        click("second", null);
        assertTrue(calls.isEmpty(), "a click on a former member must do nothing");
    }

    @Test
    void aBoundAwayPanelHidesItsMembersAndTheirClicks() throws Exception {
        values.put("on", "false");
        Element box = bound("box", ElementType.PANEL, b -> b.visible = "ext:demo.on");
        box.rect = new Rect(0, 0, 90, 90);
        box.stack = new Element.StackConfig();
        open(box, stackButton("first"), stackButton("second"));
        GuiDefinition v = view();
        assertTrue(v.find("box").isEmpty());
        assertTrue(v.find("first").isEmpty(), "a member of a bound-away panel must not reach the player");
        assertTrue(v.find("second").isEmpty());
        click("first", null);
        assertTrue(calls.isEmpty(), "a click on a former member must do nothing");

        values.put("on", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonObject update = lastUpdate();
        assertTrue(update.has("elements"));
        assertTrue(update.getAsJsonArray("elements").toString().contains("\"first\""), update.toString());
    }

    // ---- Async actions

    private final List<java.util.concurrent.CompletableFuture<ClickResult>> futures = new ArrayList<>();

    private Element asyncButton() {
        ext.asyncAction("slow", ActionInfo.of("Slow"), click -> {
            calls.add(click);
            var future = new java.util.concurrent.CompletableFuture<ClickResult>();
            futures.add(future);
            return future;
        });
        Element button = el("slow", ElementType.BUTTON);
        button.action = new Action(ActionType.CALL, "demo:slow");
        return button;
    }

    private void tickRefresh() {
        t.server.tick();
    }

    private boolean disabledInLastUpdate(String id) throws Exception {
        return lastUpdate().getAsJsonObject("values").getAsJsonObject(id).get("disabled").getAsBoolean();
    }

    private long pluginTimeouts() throws Exception {
        return sent(Protocol.ERROR).stream()
                .filter(env -> env.body().has("key") && "mygui.error.plugin_timeout".equals(env.body().get("key").getAsString()))
                .count();
    }

    @Test
    void aSlowActionGreysItsButtonAndRefusesASecondClick() throws Exception {
        open(asyncButton());
        click("slow", null);
        assertEquals(1, calls.size());
        tickRefresh();
        assertTrue(disabledInLastUpdate("slow"));
        t.clock.addAndGet(1000);
        click("slow", null);
        assertEquals(1, calls.size(), "still running");

        futures.getFirst().complete(ClickResult.toast("Done"));
        assertTrue(t.last().body().toString().contains("Done"), t.last().body().toString());
        tickRefresh();
        assertFalse(disabledInLastUpdate("slow"));
        t.clock.addAndGet(1000);
        click("slow", null);
        assertEquals(2, calls.size());
    }

    @Test
    void aRebuiltViewKeepsTheRunningButtonGrey() throws Exception {
        values.put("tip", "one");
        Element button = asyncButton();
        button.tooltip = "{ext:demo.tip}";
        open(button);
        click("slow", null);
        tickRefresh();
        values.put("tip", "two");
        api.refresh(TestServer.PLAYER);
        tickRefresh();
        assertTrue(disabledInLastUpdate("slow"));
    }

    @Test
    void aFailedFutureAndAThrowingStartAreReported() throws Exception {
        open(asyncButton());
        click("slow", null);
        futures.getFirst().completeExceptionally(new IllegalStateException("boom"));
        assertEquals("mygui.error.command_failed", sent(Protocol.ERROR).getLast().body().get("key").getAsString());

        ext.asyncAction("bad", ActionInfo.of("Bad"), click -> { throw new IllegalStateException("boom"); });
        Element bad = el("bad", ElementType.BUTTON);
        bad.action = new Action(ActionType.CALL, "demo:bad");
        int errors = sent(Protocol.ERROR).size();
        open(bad);
        click("bad", null);
        assertEquals(errors + 1, sent(Protocol.ERROR).size());
    }

    @Test
    void noFutureCountsAsDone() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        ext.asyncAction("none", ActionInfo.of("None"), click -> {
            runs.incrementAndGet();
            return null;
        });
        Element button = el("none", ElementType.BUTTON);
        button.action = new Action(ActionType.CALL, "demo:none");
        open(button);
        click("none", null);
        t.clock.addAndGet(1000);
        click("none", null);
        assertEquals(2, runs.get());
    }

    @Test
    void anAnswerAfterTheTimeoutOrAfterClosingIsDropped() throws Exception {
        open(asyncButton());
        click("slow", null);
        t.clock.addAndGet(31_000);
        t.server.tick();
        assertEquals("mygui.error.plugin_timeout", sent(Protocol.ERROR).getLast().body().get("key").getAsString());
        int packets = t.platform.sent.size();
        futures.getFirst().complete(ClickResult.toast("Late"));
        assertFalse(t.last().body().toString().contains("Late"));
        assertEquals(packets, t.platform.sent.size());

        click("slow", null);
        api.close(TestServer.PLAYER);
        futures.getLast().complete(ClickResult.toast("Gone"));
        assertFalse(t.last().body().toString().contains("Gone"));
    }

    @Test
    void aClockStepBackwardsRestartsTheAsyncTimeout() throws Exception {
        open(asyncButton());
        click("slow", null);
        assertEquals(1, calls.size());

        t.clock.addAndGet(-3_600_000);
        t.server.tick();
        assertEquals(0, pluginTimeouts(), "the wait restarts from the stepped-back time");
        assertTrue(disabledInLastUpdate("slow"), "still running");

        t.clock.addAndGet(30_000);
        t.server.tick();
        assertEquals(1, pluginTimeouts());
        assertEquals("mygui.error.plugin_timeout", sent(Protocol.ERROR).getLast().body().get("key").getAsString());
        assertFalse(disabledInLastUpdate("slow"));

        t.server.tick();
        assertEquals(1, pluginTimeouts(), "sent exactly once");
        click("slow", null);
        assertEquals(2, calls.size(), "the pending entry is cleared");
    }

    @Test
    void aRunningActionStaysGreyWhenTheGuiOpensAgain() throws Exception {
        open(asyncButton());
        click("slow", null);
        api.close(TestServer.PLAYER);
        assertEquals(OpenResult.OK, api.open(TestServer.PLAYER, "shop", Map.of()));
        t.server.tick();
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals(1, calls.size());
        t.clock.addAndGet(1000);
        click("slow", null);
        assertEquals(1, calls.size());
    }

    @Test
    void asyncRegistrationChecksLikeTheOther() {
        assertThrows(IllegalArgumentException.class, () -> ext.asyncAction("Bad Id", ActionInfo.of("x"), c -> null));
        assertThrows(IllegalArgumentException.class, () -> ext.asyncAction("a", null, c -> null));
        assertThrows(IllegalArgumentException.class, () -> ext.asyncAction("a", ActionInfo.of("x"), null));
        assertThrows(IllegalArgumentException.class, () -> ext.asyncAction("go", ActionInfo.of("x"), c -> null));
        assertTrue(t.server.extensions().action("demo:go").isPresent());
    }

    @Test
    void clickHelpersReadTheButtonsValues() {
        ClickContext context = new ClickContext(TestServer.PLAYER, "g", "e", Map.of(), Map.of(), Map.of(), Map.of("n", " 12 ", "bad", "x", "empty", ""));
        assertEquals(" 12 ", context.arg("n"));
        assertNull(context.arg("none"));
        assertEquals(12, context.intArg("n").orElseThrow());
        assertTrue(context.intArg("bad").isEmpty());
        assertTrue(context.intArg("none").isEmpty());
        assertEquals("x", context.requireArg("bad"));
        assertThrows(IllegalArgumentException.class, () -> context.requireArg("empty"));
        assertThrows(IllegalArgumentException.class, () -> context.requireArg("none"));
    }

    @Test
    void theServerSaysWhichApiItRuns() {
        assertEquals(MyGuiApi.API_VERSION, api.apiVersion());
    }

    // ---- What the view holds

    @Test
    void boundFieldsComeFromTheirValues() throws Exception {
        values.putAll(Map.of("v", "20", "lo", "10", "hi", "30", "on", "TRUE", "name", "Bob\u0007", "item", "minecraft:emerald", "icon", HASH));
        Element slider = bound("slider", ElementType.SLIDER, b -> { b.value = "ext:demo.v"; b.min = "ext:demo.lo"; b.max = "ext:demo.hi"; });
        Element toggle = bound("toggle", ElementType.TOGGLE, b -> b.value = "ext:demo.on");
        Element text = bound("text", ElementType.TEXT_INPUT, b -> b.value = "ext:demo.name");
        Element item = bound("item", ElementType.ITEM, b -> b.item = "ext:demo.item");
        Element image = bound("image", ElementType.IMAGE, b -> b.icon = "ext:demo.icon");
        Element param = bound("param", ElementType.TEXT_INPUT, b -> b.value = "param.bot");
        open(slider, toggle, text, item, image, param);
        GuiDefinition v = view();
        Element s = v.find("slider").orElseThrow();
        assertEquals(20.0, s.value);
        assertEquals(10.0, s.min);
        assertEquals(30.0, s.max);
        assertNull(s.bind);
        assertEquals(true, v.find("toggle").orElseThrow().checked);
        assertEquals("Bob", v.find("text").orElseThrow().text);
        assertEquals("minecraft:emerald", v.find("item").orElseThrow().item);
        assertEquals(HASH, v.find("image").orElseThrow().style.icon);
        assertEquals("7", v.find("param").orElseThrow().text);
    }

    @Test
    void aBadValueKeepsWhatWasAuthored() throws Exception {
        values.putAll(Map.of("nan", "NaN", "word", "many", "huge", "1e30", "maybe", "yes", "hash", "not-a-hash", "lo", "90", "hi", "10"));
        Element slider = bound("slider", ElementType.SLIDER, b -> b.value = "ext:demo.word");
        slider.value = 5.0;
        Element nan = bound("nan", ElementType.SLIDER, b -> b.value = "ext:demo.nan");
        nan.value = 6.0;
        Element huge = bound("huge", ElementType.SLIDER, b -> b.value = "ext:demo.huge");
        huge.value = 7.0;
        Element range = bound("range", ElementType.SLIDER, b -> { b.min = "ext:demo.lo"; b.max = "ext:demo.hi"; });
        range.min = 1.0;
        range.max = 2.0;
        Element toggle = bound("toggle", ElementType.TOGGLE, b -> b.value = "ext:demo.maybe");
        toggle.checked = true;
        Element image = bound("image", ElementType.IMAGE, b -> b.icon = "ext:demo.hash");
        image.style.icon = HASH;
        Element missing = bound("missing", ElementType.TEXT_INPUT, b -> b.value = "ext:demo.absent");
        missing.text = "authored";
        open(slider, nan, huge, range, toggle, image, missing);
        GuiDefinition v = view();
        assertEquals(5.0, v.find("slider").orElseThrow().value);
        assertEquals(6.0, v.find("nan").orElseThrow().value);
        assertEquals(7.0, v.find("huge").orElseThrow().value);
        assertEquals(1.0, v.find("range").orElseThrow().min);
        assertEquals(2.0, v.find("range").orElseThrow().max);
        assertEquals(true, v.find("toggle").orElseThrow().checked);
        assertEquals(HASH, v.find("image").orElseThrow().style.icon);
        assertEquals("authored", v.find("missing").orElseThrow().text);
    }

    @Test
    void aBadItemIdIsEmptyNotKept() throws Exception {
        values.put("item", "not an item");
        Element item = bound("item", ElementType.ITEM, b -> b.item = "ext:demo.item");
        item.item = "minecraft:stone";
        open(item);
        assertNull(view().find("item").orElseThrow().item);
    }

    @Test
    void aValueIsNeverReadAsAPlaceholder() throws Exception {
        values.put("name", "{player}");
        open(bound("text", ElementType.TEXT_INPUT, b -> b.value = "ext:demo.name"));
        assertEquals("{player}", view().find("text").orElseThrow().text);
    }

    /** The client merges kept values into persist fields only, and it can't see bind. */
    @Test
    void aBoundValueWinsOverWhatThePlayerKept() throws Exception {
        values.put("v", "20");
        Element slider = bound("slider", ElementType.SLIDER, b -> b.value = "ext:demo.v");
        slider.persist = true;
        Element plain = el("plain", ElementType.SLIDER);
        plain.persist = true;
        open(slider, plain);
        assertNull(view().find("slider").orElseThrow().persist);
        assertEquals(true, view().find("plain").orElseThrow().persist);
    }

    @Test
    void rowCopiesReadTheirOwnRow() throws Exception {
        rows.add(Map.of("n", "3", "show", "true", "item", "minecraft:dirt"));
        rows.add(Map.of("n", "4", "show", "no", "item", "minecraft:sand"));
        rows.add(Map.of("n", "5", "show", "true", "item", "../evil"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element slider = bound("slider", ElementType.SLIDER, b -> { b.value = "row.n"; b.visible = "row.show"; });
        slider.parent = "list";
        Element item = el("item", ElementType.ITEM);
        item.item = "{row.item}";
        item.parent = "list";
        open(list, slider, item);
        GuiDefinition v = view();
        assertEquals(3.0, v.find("slider~0").orElseThrow().value);
        assertTrue(v.find("slider~1").isEmpty());
        assertEquals(5.0, v.find("slider~2").orElseThrow().value);
        assertEquals("minecraft:dirt", v.find("item~0").orElseThrow().item);
        assertEquals("minecraft:sand", v.find("item~1").orElseThrow().item);
        assertNull(v.find("item~2").orElseThrow().item);
    }

    @Test
    void tooltipValuesKeepLineBreaksButAreCapped() throws Exception {
        values.put("tip", "Sharpness\nUnbreaking\u0007\r\n§cRed");
        Element plain = el("plain", ElementType.LABEL);
        plain.tooltip = "{ext:demo.tip}";
        Element label = el("label", ElementType.LABEL);
        label.text = "{ext:demo.tip}";
        values.put("long", "x\n".repeat(40) + "x");
        Element many = el("many", ElementType.LABEL);
        many.tooltip = "{ext:demo.long}";
        open(plain, label, many);
        assertEquals("Sharpness\nUnbreaking\ncRed".replace("cRed", "Red"), view().find("plain").orElseThrow().tooltip);
        assertFalse(view().find("label").orElseThrow().text.contains("\n"));
        assertEquals(Limits.MAX_TOOLTIP_LINES, view().find("many").orElseThrow().tooltip.split("\n", -1).length);
    }

    // ---- Visibility fails closed

    @Test
    void onlyExactlyTrueShowsAnElement() throws Exception {
        values.putAll(Map.of("yes", "true", "upper", "TrUe", "no", "false", "empty", "", "one", "1", "spaced", " true"));
        open(visibleIf("yes", "ext:demo.yes"), visibleIf("upper", "ext:demo.upper"), visibleIf("no", "ext:demo.no"), visibleIf("empty", "ext:demo.empty"),
                visibleIf("one", "ext:demo.one"), visibleIf("spaced", "ext:demo.spaced"), visibleIf("absent", "ext:demo.absent"), visibleIf("unknown", "ext:nobody.x"));
        GuiDefinition v = view();
        assertTrue(v.find("yes").isPresent());
        assertTrue(v.find("upper").isPresent());
        for (String id : List.of("no", "empty", "one", "spaced", "absent", "unknown")) assertTrue(v.find(id).isEmpty(), id);
    }

    @Test
    void aHiddenScrollTakesItsChildrenAndAsksNoSource() throws Exception {
        rows.add(Map.of("n", "1"));
        Element scroll = bound("list", ElementType.SCROLL, b -> b.visible = "ext:demo.off");
        scroll.list = new Element.ListConfig("demo-rows", 10, 12);
        Element row = el("row", ElementType.LABEL);
        row.parent = "list";
        open(scroll, row);
        GuiDefinition v = view();
        assertEquals(List.of(), v.elements);
        assertEquals(0, fetches.get());
    }

    // ---- A hidden element is gone for clicks

    @Test
    void aHiddenElementCantBeClicked() throws Exception {
        open(call(visibleIf("secret", "ext:demo.off")));
        click("secret", null);
        assertEquals(List.of(), calls);
        values.put("off", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        click("secret", null);
        assertEquals(1, calls.size());
        values.put("off", "false");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        t.clock.addAndGet(1000);
        click("secret", null);
        assertEquals(1, calls.size());
    }

    /** Every kind of action behind a stored id, because the check sits before the kinds split up. */
    @Test
    void noActionKindRunsWhenHidden() throws Exception {
        t.platform.commandAccess.put("give", CommandAccess.OK);
        Element run = visibleIf("run", "ext:demo.off");
        run.action = new Action(ActionType.RUN_PLAYER, null);
        run.action.command = "give x";
        Element console = visibleIf("console", "ext:demo.off");
        console.action = new Action(ActionType.RUN_CONSOLE, null);
        console.action.command = "give x";
        console.action.permission = Permissions.PUBLIC;
        Element close = visibleIf("close", "ext:demo.off");
        close.action = new Action(ActionType.CLOSE, null);
        Element url = visibleIf("url", "ext:demo.off");
        url.action = new Action(ActionType.OPEN_URL, null);
        url.action.url = "https://example.com/";
        open(run, console, close, url);
        int before = t.platform.sent.size();
        for (String id : List.of("run", "console", "close", "url")) click(id, null);
        assertTrue(t.platform.asPlayer.isEmpty());
        assertTrue(t.platform.console.isEmpty());
        assertEquals(before, t.platform.sent.size(), "no answer at all");
    }

    @Test
    void aHiddenRowCopyCantBeClicked() throws Exception {
        rows.add(Map.of("show", "true"));
        rows.add(Map.of("show", "false"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element row = call(visibleIf("row", "row.show"));
        row.parent = "list";
        open(list, row);
        click("row~1", null);
        assertEquals(List.of(), calls);
        click("row~0", null);
        assertEquals(1, calls.size());
    }

    @Test
    void aHiddenFieldCantBeRead() throws Exception {
        Element field = bound("amount", ElementType.SLIDER, b -> b.visible = "ext:demo.off");
        field.min = 1.0;
        field.max = 10.0;
        Element go = call(el("go", ElementType.BUTTON));
        go.action.args = Map.of("n", "{input.amount}");
        open(field, go);
        click("go", Map.of("amount", "5"));
        assertEquals(List.of(), calls);
        assertEquals(Protocol.ERROR, t.last().type());

        values.put("off", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        t.clock.addAndGet(1000);
        click("go", Map.of("amount", "5"));
        assertEquals("5", calls.getFirst().args().get("n"));
    }

    @Test
    void aHiddenFieldBlocksACommandToo() throws Exception {
        t.platform.commandAccess.put("give", CommandAccess.OK);
        Element field = bound("amount", ElementType.SLIDER, b -> b.visible = "ext:demo.off");
        field.min = 1.0;
        field.max = 10.0;
        Element go = el("go", ElementType.BUTTON);
        go.action = new Action(ActionType.RUN_PLAYER, null);
        go.action.command = "give {input.amount}";
        open(field, go);
        click("go", Map.of("amount", "5"));
        assertTrue(t.platform.asPlayer.isEmpty());
    }

    @Test
    void aBindDisabledFieldCantBeRead() throws Exception {
        Element field = bound("amount", ElementType.TOGGLE, b -> b.enabled = "ext:demo.off");
        Element go = call(el("go", ElementType.BUTTON));
        go.action.args = Map.of("n", "{input.amount}");
        open(field, go);
        click("go", Map.of("amount", "true"));
        assertEquals(List.of(), calls);
        assertEquals(Protocol.ERROR, t.last().type());

        values.put("off", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        t.clock.addAndGet(1000);
        click("go", Map.of("amount", "true"));
        assertEquals("true", calls.getFirst().args().get("n"));
    }

    @Test
    void aBindDisabledFieldBlocksACommandToo() throws Exception {
        t.platform.commandAccess.put("give", CommandAccess.OK);
        Element field = bound("amount", ElementType.TOGGLE, b -> b.enabled = "ext:demo.off");
        Element go = el("go", ElementType.BUTTON);
        go.action = new Action(ActionType.RUN_PLAYER, null);
        go.action.command = "give {input.amount}";
        open(field, go);
        click("go", Map.of("amount", "true"));
        assertTrue(t.platform.asPlayer.isEmpty());

        values.put("off", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        t.clock.addAndGet(1000);
        click("go", Map.of("amount", "true"));
        assertEquals(List.of("give true"), t.platform.asPlayer);
    }

    @Test
    void boundRangeOnlyShows() throws Exception {
        values.put("hi", "1000");
        Element field = bound("amount", ElementType.SLIDER, b -> b.max = "ext:demo.hi");
        field.min = 1.0;
        field.max = 10.0;
        Element go = call(el("go", ElementType.BUTTON));
        go.action.args = Map.of("n", "{input.amount}");
        open(field, go);
        assertEquals(1000.0, view().find("amount").orElseThrow().max);
        click("go", Map.of("amount", "500"));
        assertEquals(List.of(), calls);
        assertEquals("mygui.error.input_range", t.last().str("key"));
    }

    // ---- Updates

    @Test
    void anUpdateCarriesBoundFields() throws Exception {
        values.putAll(Map.of("v", "20", "lo", "0", "hi", "30", "on", "false", "name", "a", "item", "minecraft:dirt", "icon", HASH));
        open(bound("slider", ElementType.SLIDER, b -> { b.value = "ext:demo.v"; b.min = "ext:demo.lo"; b.max = "ext:demo.hi"; }),
                bound("toggle", ElementType.TOGGLE, b -> b.value = "ext:demo.on"),
                bound("text", ElementType.TEXT_INPUT, b -> b.value = "ext:demo.name"),
                bound("item", ElementType.ITEM, b -> b.item = "ext:demo.item"),
                bound("button", ElementType.BUTTON, b -> b.icon = "ext:demo.icon"));
        int before = sent(Protocol.GUI_UPDATE).size();
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals(before, sent(Protocol.GUI_UPDATE).size(), "nothing changed, nothing goes out");

        String other = "cd".repeat(32);
        values.putAll(Map.of("v", "25", "hi", "40", "on", "true", "name", "b", "item", "bad id", "icon", other));
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonObject v = lastUpdate().getAsJsonObject("values");
        assertEquals(25.0, v.getAsJsonObject("slider").get("value").getAsDouble());
        assertEquals(40.0, v.getAsJsonObject("slider").get("max").getAsDouble());
        assertTrue(v.getAsJsonObject("toggle").get("checked").getAsBoolean());
        assertEquals("b", v.getAsJsonObject("text").get("input").getAsString());
        assertEquals("", v.getAsJsonObject("item").get("item").getAsString());
        assertEquals(other, v.getAsJsonObject("button").get("icon").getAsString());
        assertFalse(lastUpdate().has("elements"));
    }

    /** An unbound field is the player's input. Its text changing must not carry a value that would reset it. */
    @Test
    void anUpdateLeavesUnboundFieldsAlone() throws Exception {
        values.put("t", "one");
        Element slider = el("slider", ElementType.SLIDER);
        slider.text = "{ext:demo.t}";
        slider.value = 5.0;
        Element toggle = el("toggle", ElementType.TOGGLE);
        toggle.text = "{ext:demo.t}";
        Element field = el("field", ElementType.TEXT_INPUT);
        field.tooltip = "{ext:demo.t}";
        open(slider, toggle, field);
        values.put("t", "two");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonObject v = lastUpdate().getAsJsonObject("values");
        assertEquals("two", v.getAsJsonObject("slider").get("text").getAsString());
        assertFalse(v.getAsJsonObject("slider").has("value"));
        assertFalse(v.getAsJsonObject("toggle").has("checked"));
        assertFalse(v.getAsJsonObject("field").has("input"));
    }

    @Test
    void liveRefreshResumesOneIntervalAfterTheClockStepsBack() throws Exception {
        values.put("t", "one");
        Element label = el("label", ElementType.LABEL);
        label.text = "{ext:demo.t}";
        open(1, label);
        int before = sent(Protocol.GUI_UPDATE).size();

        // Normal cadence: a changed value goes out only once the interval is due
        values.put("t", "two");
        t.server.tick();
        assertEquals(before, sent(Protocol.GUI_UPDATE).size(), "not due yet");
        t.clock.addAndGet(1000);
        t.server.tick();
        assertEquals(before + 1, sent(Protocol.GUI_UPDATE).size(), "due updates go out");
        assertEquals("two", lastUpdate().getAsJsonObject("values").getAsJsonObject("label").get("text").getAsString());

        // The clock steps back an hour: the wait restarts at the stepped-back time instead of waiting for the old deadline
        values.put("t", "three");
        t.clock.addAndGet(-3_600_000);
        t.server.tick();
        assertEquals(before + 1, sent(Protocol.GUI_UPDATE).size(), "the step itself sends nothing");
        t.clock.addAndGet(1000);
        t.server.tick();
        assertEquals(before + 2, sent(Protocol.GUI_UPDATE).size(), "one interval after the step the update goes out");
        assertEquals("three", lastUpdate().getAsJsonObject("values").getAsJsonObject("label").get("text").getAsString());
    }

    @Test
    void aChangedRowItemGoesOut() throws Exception {
        rows.add(Map.of("item", "minecraft:dirt"));
        Element list = el("list", ElementType.SCROLL);
        list.list = new Element.ListConfig("demo-rows", 10, 12);
        Element item = el("item", ElementType.ITEM);
        item.item = "{row.item}";
        item.parent = "list";
        open(list, item);
        rows.set(0, Map.of("item", "minecraft:sand"));
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals("minecraft:sand", lastUpdate().getAsJsonObject("values").getAsJsonObject("item~0").get("item").getAsString());
    }

    @Test
    void visibilityChangesTheStructureAndAReturningElementGetsItsValues() throws Exception {
        values.putAll(Map.of("show", "true", "v", "5"));
        open(bound("slider", ElementType.SLIDER, b -> { b.visible = "ext:demo.show"; b.value = "ext:demo.v"; }));
        values.put("show", "false");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        JsonArray elements = lastUpdate().getAsJsonArray("elements");
        assertEquals(0, elements.size());
        values.put("show", "true");
        api.refresh(TestServer.PLAYER);
        t.server.tick();
        assertEquals(1, lastUpdate().getAsJsonArray("elements").size());
        assertEquals(5.0, lastUpdate().getAsJsonObject("values").getAsJsonObject("slider").get("value").getAsDouble());
        assertFalse(lastUpdate().toString().contains("bind"));
    }

    // ---- After a call

    private Element boundToggle() {
        return call(bound("toggle", ElementType.TOGGLE, b -> b.value = "ext:demo.on"));
    }

    private void assertToggleCorrected(boolean state) throws Exception {
        t.server.tick();
        assertEquals(state, lastUpdate().getAsJsonObject("values").getAsJsonObject("toggle").get("checked").getAsBoolean());
    }

    @Test
    void aRefusedCallSendsTheTrueStateBack() throws Exception {
        values.put("on", "false");
        open(boundToggle());
        answer = ClickResult.error("Not yours");
        click("toggle", null);
        assertEquals(1, calls.size());
        assertToggleCorrected(false);
    }

    @Test
    void aThrowingOrMissingHandlerSendsTheTrueStateBackToo() throws Exception {
        values.put("on", "true");
        ext.action("boom", ActionInfo.of("Boom"), click -> { throw new IllegalStateException("boom"); });
        Element boom = boundToggle();
        boom.action.ref = "demo:boom";
        open(boom);
        click("toggle", null);
        assertToggleCorrected(true);

        Element gone = boundToggle();
        gone.action.ref = "demo:gone";
        open(gone);
        click("toggle", null);
        assertToggleCorrected(true);
    }

    @Test
    void aClickInsideTheGapStillCorrectsTheToggle() throws Exception {
        values.put("on", "false");
        open(boundToggle());
        click("toggle", null);
        t.server.tick();
        int before = sent(Protocol.GUI_UPDATE).size();
        // receive() moves the clock by a second, so step back to land inside the 250 ms gap
        t.clock.addAndGet(-900);
        click("toggle", null);
        assertEquals(1, calls.size());
        t.server.tick();
        assertEquals(before + 1, sent(Protocol.GUI_UPDATE).size());
    }

    @Test
    void aCallShowsWhatItChanged() throws Exception {
        values.put("t", "before");
        Element label = el("label", ElementType.LABEL);
        label.text = "{ext:demo.t}";
        open(call(el("go", ElementType.BUTTON)), label);
        answer = null;
        ext.action("change", ActionInfo.of("Change"), click -> {
            values.put("t", "after");
            return ClickResult.ok();
        });
        Element go = call(el("go", ElementType.BUTTON));
        go.action.ref = "demo:change";
        open(go, label);
        click("go", null);
        t.server.tick();
        assertEquals("after", lastUpdate().getAsJsonObject("values").getAsJsonObject("label").get("text").getAsString());
    }

    @Test
    void anUnboundCallSendsNothingWhenNothingChanged() throws Exception {
        open(call(el("go", ElementType.BUTTON)));
        int before = sent(Protocol.GUI_UPDATE).size();
        click("go", null);
        t.server.tick();
        assertEquals(before, sent(Protocol.GUI_UPDATE).size());
    }

    // ---- Textures

    private static byte[] png(int size) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void aPluginTextureIsStoredAndAPlayerCanFetchIt() throws Exception {
        String hash = ext.texture(png(16));
        assertEquals(hash, ext.texture(png(16)), "same picture, same hash");
        assertTrue(Files.isRegularFile(dir.resolve("textures/" + hash + ".png")));

        values.put("icon", hash);
        open(bound("image", ElementType.IMAGE, b -> b.icon = "ext:demo.icon"));
        assertEquals(hash, view().find("image").orElseThrow().style.icon);
        JsonArray wanted = new JsonArray();
        wanted.add(hash);
        JsonObject request = new JsonObject();
        request.add("hashes", wanted);
        t.receive(Protocol.TEXTURE_REQUEST, request);
        assertEquals(Protocol.TEXTURE_CHUNK, t.last().type());
    }

    @Test
    void aBadTextureIsAnIllegalArgument() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> ext.texture(new byte[]{1, 2, 3}));
        assertThrows(IllegalArgumentException.class, () -> ext.texture(null));
        assertThrows(IllegalArgumentException.class, () -> ext.texture(png(17)));
    }

    @Test
    void savingChecksOnlyAuthoredIcons() throws Exception {
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.PUBLIC));
        GuiDefinition g = new GuiDefinition();
        g.id = "pics";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.add(bound("bound", ElementType.IMAGE, b -> b.icon = "ext:demo.icon"));
        JsonObject extra = new JsonObject();
        extra.addProperty("baseVersion", 0);
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(g).getBytes(StandardCharsets.UTF_8), extra);
        assertEquals(Protocol.EDITOR_SAVED, t.last().type(), () -> "unexpected answer");

        g.elements.getFirst().style.icon = HASH;
        JsonObject next = new JsonObject();
        next.addProperty("baseVersion", 1);
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(g).getBytes(StandardCharsets.UTF_8), next);
        assertTrue(t.last().body().toString().contains("texture_missing"));
    }
}
