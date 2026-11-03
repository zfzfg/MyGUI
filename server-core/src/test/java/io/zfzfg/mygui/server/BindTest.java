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
        GuiDefinition g = new GuiDefinition();
        g.id = "shop";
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
