package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One player's session does not leak into another's. */
class TwoPlayersTest {
    @TempDir
    Path temp;

    @Test
    void aClickCountsOnlyForThePlayerWhoHasTheGuiOpen() throws Exception {
        TestServer t = twoPlayers();
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
        t.receiveAs(TestServer.OTHER, Protocol.GUI_CLICK, click());
        assertEquals(0, t.platform.console.size());
        t.receive(Protocol.GUI_CLICK, click());
        assertEquals(1, t.platform.console.size());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void rightsArePerPlayer() throws Exception {
        TestServer t = twoPlayers();
        t.platform.permsOf.put(TestServer.OTHER, new HashSet<>());
        t.platform.perms.add(Permissions.CREATOR);
        t.receiveAs(TestServer.OTHER, Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_REJECTED, t.lastTo(TestServer.OTHER).type());
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, t.lastTo(TestServer.PLAYER).type());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void closingOnePlayerLeavesTheOtherOpen() throws Exception {
        TestServer t = twoPlayers();
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.OTHER, "shop", true));
        t.server.closeGui(TestServer.PLAYER);
        t.receive(Protocol.GUI_CLICK, click());
        assertEquals(0, t.platform.console.size());
        t.receiveAs(TestServer.OTHER, Protocol.GUI_CLICK, click());
        assertEquals(1, t.platform.console.size());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void quitRemovesOnlyThatSession() throws Exception {
        TestServer t = twoPlayers();
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.OTHER, "shop", true));
        t.server.onQuit(TestServer.PLAYER);
        assertFalse(t.server.hasMod(TestServer.PLAYER));
        assertTrue(t.server.hasMod(TestServer.OTHER));
        t.receiveAs(TestServer.OTHER, Protocol.GUI_CLICK, click());
        assertEquals(1, t.platform.console.size());
        assertEquals(List.of(), t.platform.severe);
    }

    private TestServer twoPlayers() throws Exception {
        TestServer t = new TestServer(temp);
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.title = "Shop";
        Element buy = new Element("buy", ElementType.BUTTON, new Rect(5, 5, 50, 20));
        buy.action = new Action(ActionType.RUN_CONSOLE, "shop_buy");
        gui.elements.add(buy);
        t.server.guis().save(gui);
        // reload replaces the template list, so pass the template the button uses
        t.server.reload(Map.of("shop_buy", new ActionWhitelist.Entry("eco take %player% 100", true, Permissions.PUBLIC, "Buy")));
        t.platform.perms.add(Permissions.USE_ALL);
        t.platform.perms.add(Permissions.PUBLIC);
        t.server.onJoin(TestServer.OTHER);
        t.hello();
        t.helloAs(TestServer.OTHER);
        return t;
    }

    private static JsonObject click() {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("element", "buy");
        return body;
    }
}
