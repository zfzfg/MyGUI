package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.VersionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Server menu keys: files, welcome, and who an activate actually opens for. */
class MenuKeyServerTest {
    @TempDir
    Path temp;

    @Test
    void bindReplaceClearLimitDuplicateAndGuiDeleteUseTheFiles() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "shop", "Shop");
        save(t, "vault", "Vault");
        save(t, "editor", "Editor Gui");
        t.platform.perms.add(Permissions.MANAGE);
        t.platform.permsOf.put(TestServer.OTHER, Set.of());

        assertEquals("mygui.error.no_permission", t.server.setMenuKey(TestServer.OTHER, false, MenuKey.GUI, "shop", "r").key());
        assertNull(t.server.setMenuKey(null, true, MenuKey.GUI, "shop", "r"));
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "shift+f6"));
        assertTrue(Files.readString(temp.resolve("keys/gui/shop.json")).contains("key.keyboard.f6"));
        assertFalse(Files.readString(temp.resolve("keys/gui/shop.json")).contains("key.keyboard.r"));
        assertEquals("mygui.key.duplicate", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "vault", "shift+f6").key());
        assertEquals("mygui.key.bad_key", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "shift").key());
        assertEquals("mygui.key.bad_key", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "mouse.left").key());
        assertEquals("mygui.key.bad_key", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "ü").key());

        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "editor", "g"));
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.BUILTIN, MenuKey.EDITOR, "f8"));
        assertTrue(Files.exists(temp.resolve("keys/gui/editor.json")));
        assertTrue(Files.readString(temp.resolve("keys/builtin/editor.json")).contains("key.keyboard.f8"));
        assertTrue(Files.readString(temp.resolve("keys/gui/editor.json")).contains("key.keyboard.g"));

        List<String> tokens = new ArrayList<>();
        for (char c = 'a'; c <= 'z'; c++) if (c != 'g') tokens.add(String.valueOf(c));
        tokens.addAll(List.of("1", "2", "3", "4", "5"));
        int made = t.server.menuKeys().bindings().size();
        for (String token : tokens) {
            if (made >= Limits.MAX_MENU_KEYS) break;
            save(t, "k" + made, "K" + made);
            assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "k" + made, token), token);
            made++;
        }
        assertEquals(Limits.MAX_MENU_KEYS, t.server.menuKeys().bindings().size());
        save(t, "extra", "Extra");
        assertEquals("mygui.key.limit", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "extra", "mouse4").key());
        assertFalse(Files.exists(temp.resolve("keys/gui/extra.json")));

        assertNull(t.server.clearMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop"));
        assertFalse(Files.exists(temp.resolve("keys/gui/shop.json")));
        assertEquals("mygui.key.not_published", t.server.clearMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop").key());

        assertTrue(t.server.deleteGui(TestServer.PLAYER, "editor"));
        assertFalse(Files.exists(temp.resolve("keys/gui/editor.json")));
        assertTrue(Files.exists(temp.resolve("keys/builtin/editor.json")));
    }

    @Test
    void aBrokenFileAndADuplicateChordStayOnDisk() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "shop", "Shop");
        save(t, "vault", "Vault");
        t.platform.perms.add(Permissions.MANAGE);
        Path shop = temp.resolve("keys/gui/shop.json");
        Path vault = temp.resolve("keys/gui/vault.json");
        Files.createDirectories(shop.getParent());
        Files.writeString(shop, "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        Files.writeString(vault, "{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}");
        List<String> problems = t.server.reload(java.util.Map.of());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("vault.json")));
        assertEquals("{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}", Files.readString(vault));
        assertEquals("mygui.error.storage", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "vault", "g").key());
        assertEquals("{\"schema\":1,\"key\":\"key.keyboard.r\",\"modifiers\":[]}", Files.readString(vault));
        assertEquals("shop", t.server.menuKeys().get(MenuKey.GUI, "shop").id());

        Files.writeString(shop, "{not-json");
        problems = t.server.reload(java.util.Map.of());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("shop.json")));
        assertEquals("{not-json", Files.readString(shop));
        assertEquals("mygui.error.storage", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "g").key());
        assertEquals("{not-json", Files.readString(shop));
        assertNull(t.server.menuKeys().get(MenuKey.GUI, "shop"));
    }

    @Test
    void welcomeCarriesTheServerIdAndAnOldProtocolGetsNoKeyList() throws Exception {
        TestServer t = new TestServer(temp);
        t.server.setServerName("  My Server  ");
        t.hello();
        Envelope welcome = sent(t).stream().filter(env -> Protocol.WELCOME.equals(env.type())).findFirst().orElseThrow();
        String id = JsonParser.parseString(Files.readString(temp.resolve("server.json"))).getAsJsonObject().get("id").getAsString();
        assertEquals(id, welcome.str("serverId"));
        assertEquals("My Server", welcome.str("serverName"));
        Envelope sync = sent(t).stream().filter(env -> Protocol.KEYS_SYNC.equals(env.type())).findFirst().orElseThrow();
        assertEquals(id, sync.str("serverId"));
        assertEquals(0, sync.arr("binds").size());

        t.server.setServerName("x".repeat(60));
        t.hello();
        Envelope again = sent(t).get(sent(t).size() - 2);
        assertEquals(Protocol.WELCOME, again.type());
        assertEquals(Limits.MAX_SERVER_NAME, again.str("serverName").length());

        TestServer old = new TestServer(temp.resolve("old"));
        JsonObject hello = new JsonObject();
        hello.addProperty("protocol", 3);
        old.receive(Protocol.HELLO, hello);
        assertFalse(old.last().body().has("serverId"));
        int sent = old.platform.sent.size();
        old.receive(Protocol.KEYS_LIST, new JsonObject());
        old.receive(Protocol.KEYS_ACTIVATE, new JsonObject());
        assertEquals(sent, old.platform.sent.size());

        Files.writeString(temp.resolve("server.json"), "{");
        List<String> problems = t.server.reload(java.util.Map.of());
        assertTrue(problems.contains("server.json"));
        assertEquals("{", Files.readString(temp.resolve("server.json")));
        assertFalse(t.server.menuKeysReady());
        t.hello();
        assertFalse(t.last().body().has("serverId"));
    }

    @Test
    void activateOpensOnlyAPublishedMenuThePlayerMayOpen() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "shop", "Shop");
        save(t, "secret", "Secret");
        t.server.meta().save("secret", GuiAccess.ADMIN);
        assertEquals(VersionStore.Status.SAVED, t.server.versions().save(gui("draft", "Draft"), "draft", null, "test", false, null, g -> {}).status());
        t.platform.perms.add(Permissions.MANAGE);
        assertEquals("mygui.key.not_released", t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "draft", "r").key());
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "shop", "r"));
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.GUI, "secret", "t"));
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.BUILTIN, MenuKey.EDITOR, "f6"));
        assertNull(t.server.setMenuKey(TestServer.PLAYER, false, MenuKey.BUILTIN, MenuKey.LOOK, "f7"));
        String summary = t.server.menuKeySummary();
        assertTrue(summary.contains("R: Shop"), summary);
        assertTrue(summary.contains("F6: Editor"), summary);
        assertTrue(summary.contains("F7: Designs"), summary);

        t.platform.perms.clear();
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        int opens = count(t, Protocol.GUI_OPEN);
        activate(t, MenuKey.GUI, "shop");
        assertEquals("shop", t.last().obj("gui").get("id").getAsString());
        activate(t, MenuKey.GUI, "secret");
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        assertEquals(opens + 1, count(t, Protocol.GUI_OPEN));
        activate(t, MenuKey.GUI, "draft");
        assertEquals("mygui.key.not_published", t.last().str("key"));
        activate(t, MenuKey.BUILTIN, MenuKey.EDITOR);
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        assertEquals(0, count(t, Protocol.EDITOR_OPEN));

        t.platform.perms.add(Permissions.CREATOR);
        activate(t, MenuKey.BUILTIN, MenuKey.EDITOR);
        assertEquals(Protocol.EDITOR_OPEN, t.last().type());
        t.platform.perms.add(Permissions.CUSTOMIZE);
        activate(t, MenuKey.BUILTIN, MenuKey.LOOK);
        assertEquals(Protocol.LOOK_OPEN, t.last().type());

        assertNull(t.server.clearMenuKey(null, true, MenuKey.GUI, "shop"));
        activate(t, MenuKey.GUI, "shop");
        assertEquals("mygui.key.not_published", t.last().str("key"));
        assertEquals(opens + 1, count(t, Protocol.GUI_OPEN));

        Files.writeString(temp.resolve("keys/gui/draft.json"), "{\"schema\":1,\"key\":\"key.keyboard.y\",\"modifiers\":[]}");
        t.server.reload(java.util.Map.of());
        t.hello();
        t.platform.perms.add(Permissions.VERSIONS);
        activate(t, MenuKey.GUI, "draft");
        assertEquals("mygui.error.gui_not_released", t.last().str("key"));

        t.platform.perms.remove(Permissions.MANAGE);
        JsonObject set = new JsonObject();
        set.addProperty("kind", "gui");
        set.addProperty("id", "shop");
        set.addProperty("key", "key.keyboard.g");
        set.addProperty("command", "op");
        set.add("modifiers", new JsonArray());
        t.receive(Protocol.KEYS_SET, set);
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        t.receive(Protocol.KEYS_CLEAR, set);
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        assertFalse(Files.exists(temp.resolve("keys/gui/shop.json")));

        t.platform.perms.add(Permissions.MANAGE);
        t.receive(Protocol.KEYS_SET, set);
        assertTrue(Files.readString(temp.resolve("keys/gui/shop.json")).contains("key.keyboard.g"));
        assertFalse(Files.readString(temp.resolve("keys/gui/shop.json")).contains("op"));
        Envelope sync = t.last();
        assertEquals(Protocol.KEYS_SYNC, sync.type());
        assertTrue(sync.arr("binds").toString().contains("shop"));
        t.receive(Protocol.KEYS_LIST, new JsonObject());
        assertEquals(Protocol.KEYS_SYNC, t.last().type());
        assertFalse(t.last().bool("open"));
        assertTrue(t.server.openMenuKeys(TestServer.PLAYER));
        assertTrue(t.last().bool("open"));

        JsonArray badMods = new JsonArray();
        badMods.add(new JsonObject());
        set.add("modifiers", badMods);
        t.receive(Protocol.KEYS_SET, set);
        assertEquals("mygui.key.bad_key", t.last().str("key"));

        JsonObject unreleased = new JsonObject();
        unreleased.addProperty("kind", "gui");
        unreleased.addProperty("id", "draft");
        unreleased.addProperty("key", "key.keyboard.h");
        unreleased.add("modifiers", new JsonArray());
        t.receive(Protocol.KEYS_SET, unreleased);
        assertEquals("mygui.key.not_released", t.last().str("key"));

        Files.writeString(temp.resolve("keys/gui/missing.json"), "{\"schema\":1,\"key\":\"key.keyboard.j\",\"modifiers\":[]}");
        t.server.reload(java.util.Map.of());
        t.hello();
        activate(t, MenuKey.GUI, "missing");
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));

        Files.writeString(temp.resolve("server.json"), "{\"schema\":2,\"id\":\"6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f20\"}");
        t.server.reload(java.util.Map.of());
        t.hello();
        t.receive(Protocol.KEYS_SET, set);
        assertEquals("mygui.error.storage", t.last().str("key"));
        activate(t, MenuKey.GUI, "shop");
        assertEquals("mygui.key.not_published", t.last().str("key"));
        assertFalse(t.server.openMenuKeys(TestServer.PLAYER));
    }

    @Test
    void loadLeavesABadNameABadSchemaAndTheThirtyThirdKeyAlone() throws Exception {
        TestServer t = new TestServer(temp);
        Path gui = temp.resolve("keys/gui");
        Files.createDirectories(gui);
        Files.createDirectories(temp.resolve("keys/builtin"));
        List<String> alphabet = new ArrayList<>();
        for (char c = 'a'; c <= 'z'; c++) alphabet.add("key.keyboard." + c);
        alphabet.addAll(List.of("key.keyboard.0", "key.keyboard.1", "key.keyboard.2", "key.keyboard.3", "key.keyboard.4",
                "key.keyboard.5", "key.keyboard.6", "key.keyboard.7"));
        for (int i = 0; i < alphabet.size(); i++) {
            String id = String.format("a%02d", i);
            Files.writeString(gui.resolve(id + ".json"), "{\"schema\":1,\"key\":\"" + alphabet.get(i) + "\",\"modifiers\":[]}");
        }
        Files.writeString(gui.resolve("NOT.json"), "{\"schema\":1,\"key\":\"key.keyboard.8\",\"modifiers\":[]}");
        Files.writeString(gui.resolve("a00.json"), "{\"schema\":9,\"key\":\"key.keyboard.a\",\"modifiers\":[]}");
        Files.writeString(temp.resolve("keys/builtin/nope.json"), "{\"schema\":1,\"key\":\"key.keyboard.9\",\"modifiers\":[]}");
        List<String> problems = t.server.reload(java.util.Map.of());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("NOT.json")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("nope.json")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("a00.json")));
        assertTrue(t.server.menuKeys().isBroken(MenuKey.GUI, "a00"));
        assertTrue(t.server.menuKeys().isBroken(MenuKey.GUI, "a33"));
        assertEquals(Limits.MAX_MENU_KEYS, t.server.menuKeys().bindings().size());
        assertEquals("{\"schema\":1,\"key\":\"key.keyboard.7\",\"modifiers\":[]}", Files.readString(gui.resolve("a33.json")));
    }

    private static void activate(TestServer t, String kind, String id) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind);
        body.addProperty("id", id);
        t.receive(Protocol.KEYS_ACTIVATE, body);
    }

    private static List<Envelope> sent(TestServer t) throws Exception {
        List<Envelope> out = new ArrayList<>();
        for (byte[] raw : t.platform.sent) out.add(EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET));
        return out;
    }

    private static int count(TestServer t, String type) throws Exception {
        int n = 0;
        for (Envelope env : sent(t)) if (type.equals(env.type())) n++;
        return n;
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
