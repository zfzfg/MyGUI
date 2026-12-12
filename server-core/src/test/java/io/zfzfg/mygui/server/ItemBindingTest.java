package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.VersionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Item bindings go through the same server the Paper command and the interact listener call. */
class ItemBindingTest {
    @TempDir
    Path temp;

    private static final UUID FRESH = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    void bindUseClearDeleteAndReloadUseTheStoredFiles() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "shop", "Shop");
        save(t, "vault", "Vault");
        t.server.reload(Map.of());
        t.platform.items.addAll(Set.of("diamond", "emerald", "gold", "stone", "../x"));
        t.platform.permsOf.put(TestServer.PLAYER, Set.of(Permissions.MANAGE, Permissions.USE_ALL));
        t.platform.permsOf.put(TestServer.OTHER, Set.of(Permissions.CREATOR));

        assertEquals("mygui.error.no_permission", t.server.bindItem(TestServer.OTHER, false, "diamond", "shop").key());
        assertEquals("mygui.item.unknown", t.server.bindItem(TestServer.PLAYER, false, "not_a_real_item", "shop").key());
        assertEquals("mygui.item.unknown", t.server.bindItem(TestServer.PLAYER, false, "../x", "shop").key());
        assertFalse(Files.exists(temp.resolve("x.json")));
        assertEquals("mygui.item.unbound", t.server.clearItem(TestServer.PLAYER, false, "stone").key());
        assertEquals("mygui.error.gui_not_found", t.server.bindItem(TestServer.PLAYER, false, "diamond", "missing").key());

        assertEquals(VersionStore.Status.SAVED, t.server.versions().save(gui("draft", "Draft"), "draft", null, "test", false, null, g -> {}).status());
        assertEquals("mygui.error.gui_not_released", t.server.bindItem(TestServer.PLAYER, false, "emerald", "draft").key());

        assertNull(t.server.bindItem(TestServer.PLAYER, false, "DIAMOND", "shop"));
        assertNull(t.server.bindItem(TestServer.PLAYER, false, "diamond", "vault"));
        assertEquals(List.of("diamond"), t.server.boundItems());
        assertFalse(Files.readString(temp.resolve("guis").resolve("shop.json")).contains("diamond"));
        assertFalse(Files.readString(temp.resolve("guis").resolve("vault.json")).contains("diamond"));

        t.hello();
        t.server.onJoin(TestServer.OTHER);
        t.helloAs(TestServer.OTHER);
        t.server.onJoin(FRESH);

        assertEquals(OpenResult.OK, t.server.useItem(TestServer.PLAYER, "diamond"));
        assertEquals("vault", opened(t, TestServer.PLAYER));

        int deniedBefore = opens(t, TestServer.OTHER);
        assertEquals(OpenResult.NO_PERMISSION, t.server.useItem(TestServer.OTHER, "diamond"));
        assertEquals(deniedBefore, opens(t, TestServer.OTHER));

        int playerOpens = opens(t, TestServer.PLAYER);
        assertNull(t.server.useItem(TestServer.PLAYER, "stone"));
        assertNull(t.server.useItem(TestServer.PLAYER, "not_a_real_item"));
        assertEquals(playerOpens, opens(t, TestServer.PLAYER));

        assertEquals(OpenResult.NO_MOD, t.server.useItem(FRESH, "minecraft:diamond"));
        assertTrue(t.platform.messages.contains("no_mod"));

        assertNull(t.server.clearItem(TestServer.PLAYER, false, "diamond"));
        assertNull(t.server.useItem(TestServer.PLAYER, "diamond"));
        assertFalse(Files.exists(temp.resolve("items").resolve("diamond.json")));
        assertEquals(playerOpens, opens(t, TestServer.PLAYER));

        assertNull(t.server.bindItem(null, true, "diamond", "shop"));
        assertNull(t.server.bindItem(TestServer.PLAYER, false, "gold", "vault"));

        TestServer again = new TestServer(temp);
        again.platform.items.addAll(Set.of("diamond", "gold", "emerald"));
        again.platform.permsOf.put(TestServer.PLAYER, Set.of(Permissions.MANAGE, Permissions.USE_ALL));
        again.hello();
        assertEquals(OpenResult.OK, again.server.useItem(TestServer.PLAYER, "diamond"));
        assertEquals("shop", opened(again, TestServer.PLAYER));
        assertEquals(OpenResult.OK, again.server.useItem(TestServer.PLAYER, "gold"));
        assertEquals("vault", opened(again, TestServer.PLAYER));

        Path broken = again.dir.resolve("items").resolve("emerald.json");
        Files.writeString(broken, "{not-json");
        List<String> problems = again.server.reload(Map.of());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("emerald.json")));
        assertEquals("{not-json", Files.readString(broken));
        assertEquals("mygui.error.storage", again.server.bindItem(TestServer.PLAYER, false, "emerald", "shop").key());
        assertEquals("{not-json", Files.readString(broken));
        assertEquals(OpenResult.OK, again.server.useItem(TestServer.PLAYER, "diamond"));
        assertEquals("shop", opened(again, TestServer.PLAYER));
        assertEquals(OpenResult.OK, again.server.useItem(TestServer.PLAYER, "gold"));
        assertEquals("vault", opened(again, TestServer.PLAYER));

        assertTrue(again.server.deleteGui(TestServer.PLAYER, "vault"));
        assertNull(again.server.useItem(TestServer.PLAYER, "gold"));
        assertFalse(Files.exists(again.dir.resolve("items").resolve("gold.json")));
        assertEquals(OpenResult.OK, again.server.useItem(TestServer.PLAYER, "diamond"));
        assertEquals("shop", opened(again, TestServer.PLAYER));
        assertTrue(again.server.deleteGui(TestServer.PLAYER, "shop"));
        assertNull(again.server.useItem(TestServer.PLAYER, "diamond"));
        assertFalse(Files.exists(again.dir.resolve("items").resolve("diamond.json")));
        assertEquals("{not-json", Files.readString(broken));
    }

    @Test
    void aDeletedGuiLeavesNoAttributableBrokenBindingForANewOneWithItsId() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "shop", "Shop");
        t.server.reload(Map.of());
        t.platform.items.addAll(Set.of("diamond", "emerald", "gold"));
        t.platform.permsOf.put(TestServer.PLAYER, Set.of(Permissions.MANAGE, Permissions.USE_ALL));
        t.hello();
        assertNull(t.server.bindItem(TestServer.PLAYER, false, "diamond", "shop"));
        assertNull(t.server.bindItem(TestServer.PLAYER, false, "gold", "shop"));

        Path truncated = t.dir.resolve("items").resolve("gold.json");
        Files.writeString(truncated, "{\"schema\":1,\"gui\":\"shop\"");
        Path attributable = t.dir.resolve("items").resolve("diamond.json");
        Files.writeString(attributable, "{\"schema\":99,\"gui\":\"shop\"}");
        Path unattributable = t.dir.resolve("items").resolve("emerald.json");
        Files.writeString(unattributable, "{not-json");
        List<String> problems = t.server.reload(Map.of());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("diamond.json")));
        assertEquals("mygui.error.storage", t.server.bindItem(TestServer.PLAYER, false, "diamond", "shop").key());
        assertEquals("{\"schema\":99,\"gui\":\"shop\"}", Files.readString(attributable),
                "a broken binding is left alone while the GUI exists");

        assertTrue(t.server.deleteGui(TestServer.PLAYER, "shop"));
        assertFalse(Files.exists(attributable), "a broken binding whose gui field names the GUI goes with it");
        assertFalse(Files.exists(truncated), "a truncated binding whose gui value survived goes with it too");
        assertEquals("{not-json", Files.readString(unattributable),
                "a broken binding without a readable gui field cannot be attributed and stays");

        save(t, "shop", "Shop again");
        t.server.reload(Map.of());
        assertNull(t.server.useItem(TestServer.PLAYER, "diamond"), "a new GUI with the id inherits no binding");
        assertFalse(t.server.boundItems().contains("diamond"));
        assertNull(t.server.bindItem(TestServer.PLAYER, false, "diamond", "shop"),
                "the binding file is really gone, not just forgotten in memory");
        assertEquals(OpenResult.OK, t.server.useItem(TestServer.PLAYER, "diamond"));
        assertEquals("shop", opened(t, TestServer.PLAYER));
    }

    private static String opened(TestServer t, UUID player) throws Exception {
        var env = t.lastTo(player);
        assertEquals(Protocol.GUI_OPEN, env.type());
        return env.obj("gui").get("id").getAsString();
    }

    private static int opens(TestServer t, UUID player) throws Exception {
        int count = 0;
        for (byte[] raw : t.platform.sentTo.getOrDefault(player, List.of())) {
            if (Protocol.GUI_OPEN.equals(EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET).type())) count++;
        }
        return count;
    }

    private static void save(TestServer t, String id, String title) throws Exception {
        t.server.guis().save(gui(id, title));
    }

    private static GuiDefinition gui(String id, String title) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.title = title;
        return gui;
    }
}
