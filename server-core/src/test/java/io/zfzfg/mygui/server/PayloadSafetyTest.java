package io.zfzfg.mygui.server;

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
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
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

/** A handler failure stays on the server: it is logged, the sender gets an answer, the next packet works. */
class PayloadSafetyTest {
    @TempDir
    Path dir;
    TestServer t;

    @BeforeEach
    void setUp() throws Exception {
        t = new TestServer(dir);
        t.platform.perms.add(Permissions.CREATOR);
        t.hello();
    }

    private void uploadGui(String json) {
        t.upload(Protocol.KIND_GUI, json.getBytes(StandardCharsets.UTF_8), null);
    }

    private static String gui(String element) {
        return "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"x\",\"title\":\"\",\"size\":{\"w\":100,\"h\":100},\"elements\":[" + element + "]}";
    }

    private static final String PANEL = "\"id\":\"a\",\"type\":\"panel\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10}";

    @Test
    void holesInAnUploadAreRejectedNotThrown() throws Exception {
        for (String element : new String[]{"{" + PANEL + ",\"anim\":{}}", "{" + PANEL + ",\"playerEditable\":[null]}", "null,{" + PANEL + ",\"parent\":\"x\"}"}) {
            uploadGui(gui(element));
            assertEquals(Protocol.EDITOR_REJECTED, t.last().type(), element);
        }
        assertFalse(t.server.guis().has("x"));
    }

    @Test
    void unexpectedFailureAnswersAndKeepsTheSessionUsable() throws Exception {
        t.platform.failRunnableCommands = true;
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        Envelope error = t.last();
        assertEquals(Protocol.ERROR, error.type());
        assertEquals("mygui.error.internal", error.str("key"));

        t.platform.failRunnableCommands = false;
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.last().type());
    }

    @Test
    void aFailingSendDuringEditorListIsSwallowedAndTheSessionKeepsWorking() throws Exception {
        t.platform.failSendFor.add(TestServer.PLAYER);
        assertDoesNotThrow(() -> t.receive(Protocol.EDITOR_LIST, new JsonObject()));
        assertEquals(List.of(), t.platform.severe);
        assertTrue(t.platform.warnings().stream().anyMatch(w -> w.contains("Failed to send")),
                () -> t.platform.warnings().toString());

        t.platform.failSendFor.clear();
        assertDoesNotThrow(() -> t.receive(Protocol.EDITOR_LIST, new JsonObject()));
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.last().type());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void anOverflowingSendDuringEditorListIsSwallowedAndTheSessionKeepsWorking() throws Exception {
        t.platform.overflowSendFor.add(TestServer.PLAYER);
        assertDoesNotThrow(() -> t.receive(Protocol.EDITOR_LIST, new JsonObject()));
        assertEquals(List.of(), t.platform.severe);

        t.platform.overflowSendFor.clear();
        assertDoesNotThrow(() -> t.receive(Protocol.EDITOR_LIST, new JsonObject()));
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.last().type());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void aFailingSendDuringGuiOpenIsSwallowedAndTheSessionKeepsWorking() throws Exception {
        t.platform.perms.add(Permissions.USE_ALL);
        GuiDefinition shop = new GuiDefinition();
        shop.id = "shop";
        shop.size = new GuiDefinition.Size(100, 100);
        shop.elements.add(new Element("label", ElementType.LABEL, new Rect(0, 0, 10, 10)));
        GuiDefinition menu = new GuiDefinition();
        menu.id = "menu";
        menu.size = new GuiDefinition.Size(100, 100);
        Element go = new Element("go", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        go.action = new Action(ActionType.OPEN_GUI, "shop");
        menu.elements.add(go);
        t.server.guis().save(menu);
        t.server.guis().save(shop);
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "menu", false));

        JsonObject click = new JsonObject();
        click.addProperty("gui", "menu");
        click.addProperty("element", "go");
        t.platform.failSendFor.add(TestServer.PLAYER);
        assertDoesNotThrow(() -> t.receive(Protocol.GUI_CLICK, click));
        assertEquals(List.of(), t.platform.severe);

        // The shop never arrived, so the session is still on the menu and the same click opens it once sends work again.
        t.platform.failSendFor.clear();
        assertDoesNotThrow(() -> t.receive(Protocol.GUI_CLICK, click));
        assertEquals(Protocol.GUI_OPEN, t.last().type());
        GuiDefinition seen = GuiCodec.fromTree(t.last().body().getAsJsonObject("gui"));
        assertEquals("shop", seen.id);
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void oversizedGuiOpenIsRefusedInsteadOfSent() throws Exception {
        // Stored texts stay within the validator limits (32 tokens = 256 chars); each token resolves to 256 chars server-side,
        // so the inflated player view passes the clientbound limit while the gzipped wire stays tiny.
        t.platform.papiActive = true;
        t.platform.papiValues.put("a", "x".repeat(Limits.MAX_TEXT_LENGTH));
        String text = "{papi:a}".repeat(Limits.MAX_TEXT_LENGTH / "{papi:a}".length());
        StringBuilder elements = new StringBuilder();
        elements.append("{\"id\":\"btn\",\"type\":\"button\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10},\"text\":\"Go\","
                + "\"action\":{\"type\":\"run_console\",\"command\":\"say hi\"}}");
        for (int i = 0; i < 200; i++) {
            elements.append(",{\"id\":\"l").append(i).append("\",\"type\":\"label\",\"rect\":{\"x\":0,\"y\":").append(i % 100)
                    .append(",\"w\":10,\"h\":10},\"text\":\"").append(text).append("\"}");
        }
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/big.json"), "{\"schema\":" + GuiDefinition.SCHEMA
                + ",\"id\":\"big\",\"size\":{\"w\":512,\"h\":320},\"elements\":[" + elements + "]}");
        t.server.reload(Map.of());

        OpenResult result = t.server.openGui(TestServer.PLAYER, "big", false);

        for (byte[] raw : t.platform.sent) {
            assertDoesNotThrow(() -> EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET));
        }
        assertEquals(Protocol.ERROR, t.last().type());
        assertEquals("mygui.error.internal", t.last().str("key"));
        assertNotEquals(OpenResult.OK, result);
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("big")), () -> t.platform.warnings.toString());

        // The client never received the GUI, so clicks for it must not run anything.
        JsonObject click = new JsonObject();
        click.addProperty("gui", "big");
        click.addProperty("element", "btn");
        t.receive(Protocol.GUI_CLICK, click);
        assertTrue(t.platform.console.isEmpty(), () -> t.platform.console.toString());
    }

    @Test
    void elementsWithHolesNeverReachThePlayer() throws Exception {
        // From a hand-edited file: loaded with a warning, shown without the parts the client cannot draw
        String panel = "\"type\":\"panel\",\"rect\":{\"x\":0,\"y\":0,\"w\":5,\"h\":5}";
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/shop.json"), "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"shop\",\"size\":{\"w\":100,\"h\":100},\"elements\":["
                + "null,{" + panel + "},{\"id\":\"norect\",\"type\":\"panel\",\"rect\":null},{\"id\":\"notype\",\"rect\":{\"w\":5,\"h\":5}},{\"id\":\"good\"," + panel + "}]}");
        t.server.reload(Map.of());

        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", false));

        GuiDefinition seen = GuiCodec.fromTree(t.last().body().getAsJsonObject("gui"));
        assertEquals(List.of("norect", "notype", "good"), seen.elements.stream().map(e -> e.id).toList());
        for (Element element : seen.elements) {
            assertNotNull(element.rect, element.id);
            assertNotNull(element.type, element.id);
        }
    }
}
