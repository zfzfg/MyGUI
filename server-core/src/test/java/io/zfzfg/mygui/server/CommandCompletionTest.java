package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tab completion only offers GUIs the sender may learn about. */
class CommandCompletionTest {
    @TempDir
    Path temp;

    @Test
    void aPlayerOnlyLearnsGuisTheyMayOpen() throws Exception {
        TestServer t = new TestServer(temp);
        t.platform.perms.add(Permissions.CREATOR);
        t.platform.perms.add(Permissions.MANAGE);
        t.hello();
        save(t, named("shop"));
        save(t, named("secret"));
        assertNull(t.server.setAccess(TestServer.PLAYER, "secret", "admin", null));
        assertNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "s"));

        assertEquals(List.of("secret", "shop", "s"), t.server.completableGuis(TestServer.PLAYER), "a creator sees all");
        assertEquals(List.of("secret", "shop", "s"), t.server.completableGuis(null), "the console sees all");

        t.platform.perms.clear();
        t.platform.perms.add(Permissions.USE_ALL);
        assertEquals(List.of("shop", "s"), t.server.completableGuis(TestServer.PLAYER));

        t.platform.perms.clear();
        assertEquals(List.of(), t.server.completableGuis(TestServer.PLAYER), "without mygui.use nothing shows");
    }

    private static void save(TestServer t, GuiDefinition gui) throws Exception {
        t.server.guis().save(gui);
        t.server.reload(Map.of());
    }

    private static GuiDefinition named(String id) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.title = id;
        Element button = new Element();
        button.id = "buy";
        button.type = ElementType.BUTTON;
        button.rect = new Rect(0, 0, 20, 10);
        gui.elements = new ArrayList<>();
        gui.elements.add(button);
        return gui;
    }
}
