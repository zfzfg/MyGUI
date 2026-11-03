package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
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
    void elementsWithHolesNeverReachThePlayer() throws Exception {
        // From a hand-edited file: loaded with a warning, shown without the parts the client cannot draw
        String panel = "\"type\":\"panel\",\"rect\":{\"x\":0,\"y\":0,\"w\":5,\"h\":5}";
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/shop.json"), "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"shop\",\"size\":{\"w\":100,\"h\":100},\"elements\":["
                + "null,{" + panel + "},{\"id\":\"norect\",\"type\":\"panel\",\"rect\":null},{\"id\":\"notype\",\"type\":\"nope\",\"rect\":{\"w\":5,\"h\":5}},{\"id\":\"good\"," + panel + "}]}");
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
