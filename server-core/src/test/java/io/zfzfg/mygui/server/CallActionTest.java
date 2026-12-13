package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.ClickContext;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.GuiCodec;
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

    private void click(String gui, String element) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        body.addProperty("element", element);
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
}
