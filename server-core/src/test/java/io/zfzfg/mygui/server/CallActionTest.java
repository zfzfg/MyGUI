package io.zfzfg.mygui.server;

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
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A {@code call} handler that overflows its stack is a plugin failure, not a packet failure. */
class CallActionTest {
    private static final UUID P = TestServer.PLAYER;
    @TempDir
    Path dir;
    TestServer t;
    MyGuiApi api;
    GuiExtension ext;
    final List<ClickContext> calls = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        t = new TestServer(dir);
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        api = t.server.api();
        ext = api.register("Demo", "demo");
        ext.action("stop", ActionInfo.of("Stop"), click -> {
            calls.add(click);
            return ClickResult.ok();
        });
    }

    private static Element call(String id, String ref) {
        Element e = new Element(id, ElementType.BUTTON, new Rect(0, 24, 30, 10));
        e.action = new Action(ActionType.CALL, ref);
        return e;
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

    private static Element call(String id, String ref, Map<String, String> args) {
        Element e = call(id, ref);
        e.action.args = args;
        return e;
    }

    private void click(String gui, String element) {
        click(gui, element, null);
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

    private String lastKey() throws Exception {
        return t.last().body().get("key").getAsString();
    }

    @Test
    void aStackOverflowingHandlerIsContained() throws Exception {
        ext.action("overflow", ActionInfo.of("Overflow"), click -> {
            throw new StackOverflowError("boom");
        });
        store(gui("shop", call("bad", "demo:overflow"), call("go", "demo:stop")));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertDoesNotThrow(() -> click("shop", "bad"));
        assertEquals("mygui.error.command_failed", lastKey());
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Demo") && w.contains("shop")), t.platform.warnings.toString());
        assertEquals(List.of(), t.platform.severe);
        click("shop", "go");
        assertEquals(1, calls.size(), "the next packet works");
    }

    @Test
    void aStackOverflowingAsyncStartIsContained() throws Exception {
        ext.asyncAction("overflow", ActionInfo.of("Overflow"), click -> {
            throw new StackOverflowError("boom");
        });
        store(gui("shop", call("bad", "demo:overflow"), call("go", "demo:stop")));
        assertEquals(OpenResult.OK, api.open(P, "shop", null));
        assertDoesNotThrow(() -> click("shop", "bad"));
        assertEquals("mygui.error.command_failed", lastKey());
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Demo") && w.contains("shop")), t.platform.warnings.toString());
        assertEquals(List.of(), t.platform.severe);
        click("shop", "go");
        assertEquals(1, calls.size(), "the next packet works");
    }

    @Test
    void handEditedCallArgsAreRefusedOnClick() throws Exception {
        // Released files load despite validator problems, so a hand edit must not reach a handler.
        // The validator refuses these args on save; the click path has to refuse them again.
        t.platform.perms.add(Permissions.CREATOR);
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i <= Limits.MAX_CALL_ARGS; i++) many.put("k" + i, "v");
        Map<String, String> sixteen = new LinkedHashMap<>();
        for (int i = 0; i < Limits.MAX_CALL_ARGS; i++) sixteen.put("k" + i, "v");
        Element field = new Element("field", ElementType.TEXT_INPUT, new Rect(0, 12, 30, 10));
        field.inputType = "text";
        field.maxLength = 40;
        GuiDefinition g = gui("shop", field,
                call("many", "demo:stop", many),
                call("badkey", "demo:stop", Map.of("Bad Key!", "x")),
                call("nothing", "demo:stop", Map.of("a", "NULLSENTINEL")),
                call("long", "demo:stop", Map.of("a", "x".repeat(300))),
                call("newline", "demo:stop", Map.of("a", "line\nbreak")),
                call("papi", "demo:stop", Map.of("a", "{papi:vault_eco_balance}")),
                call("extbad", "demo:stop", Map.of("a", "{ext:demo.x}")),
                call("badparam", "demo:stop", Map.of("a", "{param.Bad.Key}")),
                call("sixteen", "demo:stop", sixteen),
                call("ok", "demo:stop", Map.of("fixed", "x", "who", "{param.bot}", "name", "<{input.field}>")));
        // A null arg value only survives a hand-written file, not the serializer above.
        Files.createDirectories(dir.resolve("guis"));
        String json = GuiCodec.toJson(g).replace("\"a\":\"NULLSENTINEL\"", "\"a\":null");
        assertTrue(json.contains("\"a\":null"), json);
        Files.writeString(dir.resolve("guis/shop.json"), json, StandardCharsets.UTF_8);
        t.server.reload(Map.of());
        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("bot", "b1")));

        for (String bad : List.of("many", "badkey", "nothing", "long", "newline")) {
            click("shop", bad);
            assertEquals("mygui.validation.call_args", lastKey(), bad);
            var args = t.last().body().getAsJsonArray("args");
            assertEquals(String.valueOf(Limits.MAX_CALL_ARGS), args.get(0).getAsString(), bad);
            assertEquals(String.valueOf(Limits.MAX_TEXT_LENGTH), args.get(1).getAsString(), bad);
        }
        assertEquals(List.of(), calls);

        click("shop", "papi");
        assertEquals("mygui.validation.call_arg_placeholder", lastKey());
        assertEquals("papi:vault_eco_balance", t.last().body().getAsJsonArray("args").get(0).getAsString());
        click("shop", "extbad");
        assertEquals("mygui.validation.call_arg_placeholder", lastKey());
        assertEquals("ext:demo.x", t.last().body().getAsJsonArray("args").get(0).getAsString());
        click("shop", "badparam");
        assertEquals("mygui.validation.call_arg_placeholder", lastKey());
        assertEquals("param.Bad.Key", t.last().body().getAsJsonArray("args").get(0).getAsString());
        assertEquals(List.of(), calls);

        click("shop", "sixteen");
        assertEquals(1, calls.size(), "sixteen args are the limit, not over it");
        assertEquals(Limits.MAX_CALL_ARGS, calls.getFirst().args().size());

        click("shop", "ok", Map.of("field", "hi there"));
        assertEquals(2, calls.size());
        assertEquals(Map.of("fixed", "x", "who", "b1", "name", "<hi there>"), calls.get(1).args());

        // Someone who cannot fix the button only reads that it is broken, never which rule failed.
        t.platform.perms.remove(Permissions.CREATOR);
        click("shop", "papi");
        assertEquals("mygui.error.button_broken", lastKey());
        click("shop", "many");
        assertEquals("mygui.error.button_broken", lastKey());
        assertEquals(2, calls.size());
    }

    @Test
    void aRowCallWithValidArgsStillRuns() throws Exception {
        ext.list(new DataSource() {
            @Override
            public String name() {
                return "demo-rows";
            }

            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return List.of(Map.of("id", "42", "name", "Tester"));
            }
        });
        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 80, 60));
        scroll.list = new Element.ListConfig("demo-rows", 5, 16);
        Element row = call("pick", "demo:stop", Map.of("who", "{row.id}:{row.name}:{param.bot}"));
        row.parent = "box";
        store(gui("shop", scroll, row));
        assertEquals(OpenResult.OK, api.open(P, "shop", Map.of("bot", "b1")));
        click("shop", ListExpander.rowId("pick", 0));
        assertEquals(1, calls.size());
        assertEquals("42:Tester:b1", calls.getFirst().args().get("who"));
    }
}
