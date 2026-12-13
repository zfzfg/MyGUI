package io.zfzfg.mygui.server;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.api.ValueContext;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.PlayerDataStore;
import io.zfzfg.mygui.server.storage.VersionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Designs, groups and aliases stay beside the GUI file. */
class LookTest {
    @TempDir
    Path temp;
    int n;

    @Test
    void personalBeatsTheServerDefaultAndTheFileStays() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        String file = Files.readString(guiFile(t, "shop"));
        int versions = t.server.versions().versionCount("shop");
        set(t, "shop", "oak", "all");
        set(t, "shop", "stone", "self");
        assertEquals(file, Files.readString(guiFile(t, "shop")));
        assertEquals(versions, t.server.versions().versionCount("shop"));
        assertEquals("nether", t.server.guis().get("shop").orElseThrow().background.skin);
        t.server.openGui(TestServer.PLAYER, "shop", true);
        Envelope open = t.last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        assertEquals("personal", open.str("skinFrom"));
        GuiDefinition view = GuiCodec.fromTree(open.obj("gui"));
        assertEquals("stone", view.background.skin);
        assertNull(view.elements.getFirst().style.color);
        assertEquals("danger", view.elements.getFirst().style.variant);
        assertEquals("end", view.elements.get(1).style.skin);
        assertEquals("#FF0000FF", view.elements.get(1).style.color);
        assertEquals("tex", view.background.texture);
    }

    @Test
    void serverDefaultShowsWhenThereIsNoPersonalChoice() throws Exception {
        TestServer t = ready();
        save(t, shop(null));
        set(t, "shop", "oak", "all");
        t.server.openGui(TestServer.PLAYER, "shop", true);
        assertEquals("server", t.last().str("skinFrom"));
        assertEquals("oak", GuiCodec.fromTree(t.last().obj("gui")).background.skin);
    }

    @Test
    void scopeAllAndMissingCustomizeAreRejected() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        t.platform.perms.remove(Permissions.CREATOR);
        JsonObject all = skin("shop", "oak", "all");
        t.receive(Protocol.LOOK_SET, all);
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        t.platform.perms.remove(Permissions.CUSTOMIZE);
        t.receive(Protocol.LOOK_SET, skin("shop", "oak", "self"));
        assertEquals("mygui.error.no_permission", t.last().str("key"));
        assertEquals("nether", t.server.guis().get("shop").orElseThrow().background.skin);
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
    }

    @Test
    void unknownSkinAndAClosedGuiAreRejected() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        t.receive(Protocol.LOOK_SET, skin("shop", "nope", "self"));
        assertEquals("mygui.look.bad_skin", t.last().str("key"));
        t.platform.perms.remove(Permissions.USE_ALL);
        t.receive(Protocol.LOOK_SET, skin("shop", "oak", "self"));
        assertEquals("mygui.look.not_open", t.last().str("key"));
        t.receive(Protocol.LOOK_SET, skin("missing", "oak", "all"));
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));
    }

    @Test
    void aDraftAnswersLookSetSelfLikeAMissingGuiAndStoresNoSkin() throws Exception {
        TestServer t = ready();
        t.platform.perms.remove(Permissions.CREATOR);
        save(t, shop("nether"));
        t.server.meta().save("shop", GuiAccess.ADMIN);
        assertEquals(VersionStore.Status.SAVED,
                t.server.versions().save(named("draft"), "draft", null, "test", false, null, g -> {}).status());
        // The draft has the default access, so mayOpen alone would let this through and reveal it.
        t.receive(Protocol.LOOK_SET, skin("draft", "oak", "self"));
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "draft"));
        t.receive(Protocol.LOOK_SET, skin("missing", "oak", "self"));
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));
        // A released GUI the player may not open keeps its distinct answer.
        t.receive(Protocol.LOOK_SET, skin("shop", "oak", "self"));
        assertEquals("mygui.look.not_open", t.last().str("key"));
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
    }

    @Test
    void aGroupApplyDoesNotTouchAGuiAddedLaterAndDeleteKeepsTheDesign() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        save(t, named("other"));
        t.receive(Protocol.LOOK_GROUP, op("create", "economy", null, "Shop"));
        assertEquals(Protocol.LOOK_LIST_RESULT, t.last().type());
        add(t, "economy", "shop");
        setGroup(t, "economy", "oak", "all");
        assertEquals("oak", skinOf(t, "shop"));
        add(t, "economy", "other");
        assertNull(skinOf(t, "other"));
        t.receive(Protocol.LOOK_GROUP, op("delete", "economy", null, null));
        assertEquals("oak", skinOf(t, "shop"));
        assertFalse(Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        t.platform.perms.remove(Permissions.CREATOR);
        t.receive(Protocol.LOOK_GROUP, op("create", "more", null, "More"));
        assertEquals("mygui.error.no_permission", t.last().str("key"));
    }

    @Test
    void aPackSetsOnlyThatPluginsGuisAndLeavesTheFiles() throws Exception {
        TestServer t = ready();
        GuiDefinition shop = shop("nether");
        GuiDefinition other = named("other");
        save(t, shop);
        save(t, other);
        t.server.providers().save("shop", GuiCodec.toJson(shop), "Demo", "1");
        t.server.providers().save("other", GuiCodec.toJson(other), "Other", "1");
        String base = Files.readString(t.dir.resolve("providers").resolve("shop.base.json"));
        String gui = Files.readString(guiFile(t, "shop"));
        int versions = t.server.versions().versionCount("shop");
        JsonObject body = skin("shop", "oak", "all");
        body.remove("gui");
        body.addProperty("pack", "Demo");
        t.receive(Protocol.LOOK_SET, body);
        assertEquals("oak", skinOf(t, "shop"));
        assertNull(skinOf(t, "other"));
        assertEquals(base, Files.readString(t.dir.resolve("providers").resolve("shop.base.json")));
        assertEquals(gui, Files.readString(guiFile(t, "shop")));
        assertEquals(versions, t.server.versions().versionCount("shop"));
    }

    @Test
    void aliasResolvesForCommandsButNotForOpening() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        save(t, named("market"));
        JsonObject taken = new JsonObject();
        taken.addProperty("gui", "shop");
        taken.addProperty("alias", "market");
        t.receive(Protocol.LOOK_ALIAS, taken);
        assertEquals("mygui.look.alias_taken", t.last().str("key"));
        JsonObject bad = new JsonObject();
        bad.addProperty("gui", "shop");
        bad.addProperty("alias", "../evil");
        t.receive(Protocol.LOOK_ALIAS, bad);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, Files.list(t.dir.resolve("look")).count());
        JsonObject ok = new JsonObject();
        ok.addProperty("gui", "shop");
        ok.addProperty("alias", "buy");
        t.receive(Protocol.LOOK_ALIAS, ok);
        assertEquals("shop", t.server.resolveGuiId("buy"));
        assertEquals("shop", t.server.resolveGuiId("shop"));
        assertEquals(OpenResult.NOT_FOUND, t.server.openGui(TestServer.PLAYER, "buy", true));
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
    }

    @Test
    void aBrokenLookFileIsLeftInPlaceAndTheGuiStillOpens() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        Files.createDirectories(t.dir.resolve("look"));
        Path broken = t.dir.resolve("look").resolve("shop.json");
        Files.writeString(broken, "[");
        t.server.reload(Map.of());
        t.receive(Protocol.LOOK_SET, skin("shop", "oak", "all"));
        assertEquals("mygui.error.storage", t.last().str("key"));
        assertEquals("[", Files.readString(broken));
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "shop", true));
        assertEquals("file", t.last().str("skinFrom"));
    }

    @Test
    void aBrokenMiddleLookDoesNotStopAPackDesign() throws Exception {
        TestServer t = ready();
        GuiDefinition alpha = named("alpha");
        GuiDefinition middle = named("middle");
        GuiDefinition zeta = named("zeta");
        save(t, alpha);
        save(t, middle);
        save(t, zeta);
        t.server.providers().save("alpha", GuiCodec.toJson(alpha), "Demo", "1");
        t.server.providers().save("middle", GuiCodec.toJson(middle), "Demo", "1");
        t.server.providers().save("zeta", GuiCodec.toJson(zeta), "Demo", "1");
        Files.createDirectories(t.dir.resolve("look"));
        Path broken = t.dir.resolve("look").resolve("middle.json");
        Files.writeString(broken, "[");
        t.server.reload(Map.of());
        t.server.onJoin(TestServer.OTHER);
        t.helloAs(TestServer.OTHER);
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "alpha", true));
        assertEquals(OpenResult.OK, t.server.openGui(TestServer.OTHER, "zeta", true));
        int playerBefore = t.platform.sentTo.getOrDefault(TestServer.PLAYER, java.util.List.of()).size();
        int otherBefore = t.platform.sentTo.getOrDefault(TestServer.OTHER, java.util.List.of()).size();
        JsonObject body = skin("alpha", "oak", "all");
        body.remove("gui");
        body.addProperty("pack", "Demo");
        t.receive(Protocol.LOOK_SET, body);
        assertEquals("mygui.error.storage", t.last().str("key"));
        assertEquals("oak", skinOf(t, "alpha"));
        assertEquals("oak", skinOf(t, "zeta"));
        assertEquals("[", Files.readString(broken));
        assertTrue(refreshed(t, TestServer.PLAYER, playerBefore), "alpha reopened with the new design");
        assertTrue(refreshed(t, TestServer.OTHER, otherBefore), "zeta reopened with the new design");
    }

    @Test
    void aBrokenLookFileStillClaimsItsAlias() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        save(t, named("market"));
        Files.createDirectories(t.dir.resolve("look"));
        Path broken = t.dir.resolve("look").resolve("shop.json");
        Files.writeString(broken, "{\"alias\":\"buy\",\"skin\":\"nope\"}");
        t.server.reload(Map.of());
        var refused = t.server.assignAlias(TestServer.PLAYER, false, "market", "buy");
        assertNotNull(refused);
        assertEquals("mygui.look.alias_taken", refused.key());
        assertFalse(Files.exists(t.dir.resolve("look").resolve("market.json")));
        assertEquals("{\"alias\":\"buy\",\"skin\":\"nope\"}", Files.readString(broken));
        assertNull(t.server.resolveGuiId("buy"), "a broken look does not resolve, it only reserves");
        Files.writeString(broken, "{\"alias\":\"buy\",\"skin\":\"oak\"}");
        t.server.reload(Map.of());
        assertEquals("shop", t.server.resolveGuiId("buy"));
    }

    @Test
    void personalSkinSurvivesColoursAndIsNotACustomField() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        gui.elements.getFirst().playerEditable.add("style.color");
        gui.elements.getFirst().persist = false;
        save(t, gui);
        t.server.playerData().set(TestServer.PLAYER, "shop", "buy", "style.color", "#FF112233");
        t.server.playerData().setSkin(TestServer.PLAYER, "shop", "oak");
        JsonObject kept = t.server.playerData().forGui(TestServer.PLAYER, "shop");
        assertEquals("#FF112233", kept.getAsJsonObject("buy").get("style.color").getAsString());
        assertEquals("oak", kept.get(PlayerDataStore.SKIN).getAsString());
        t.server.openGui(TestServer.PLAYER, "shop", true);
        JsonObject custom = new JsonObject();
        custom.addProperty("gui", "shop");
        custom.addProperty("element", PlayerDataStore.SKIN);
        custom.addProperty("path", "style.color");
        custom.addProperty("value", "#FF00FF00");
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals("mygui.error.not_editable", t.last().str("key"));
        assertEquals("oak", t.server.playerData().skin(TestServer.PLAYER, "shop"));
    }

    @Test
    void aLockedPluginGuiHasNoEditor() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        save(t, gui);
        t.server.providers().save("shop", GuiCodec.toJson(gui), "Demo", "1");
        JsonObject load = new JsonObject();
        load.addProperty("gui", "shop");
        t.receive(Protocol.EDITOR_LOAD, load);
        assertEquals("mygui.look.editor_locked", t.last().str("key"));
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        JsonObject row = t.last().arr("guis").get(0).getAsJsonObject();
        assertFalse(row.get("editorOpen").getAsBoolean());
    }

    @Test
    void groupsComeBackSortedAndEveryBadRequestIsRefused() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        t.receive(Protocol.LOOK_GROUP, op("create", "zeta", null, "Z"));
        t.receive(Protocol.LOOK_GROUP, op("create", "alpha", null, "A"));
        var list = t.last().arr("groups");
        assertEquals("alpha", list.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("zeta", list.get(1).getAsJsonObject().get("id").getAsString());
        refused(t, op(null, null, null, null), "mygui.look.usage");
        refused(t, op("nope", null, null, null), "mygui.look.usage");
        refused(t, op("create", "../x", null, "T"), "mygui.look.usage");
        refused(t, op("create", "alpha", null, "T"), "mygui.look.group_exists");
        refused(t, op("rename", "ghost", null, "T"), "mygui.look.group_missing");
        refused(t, op("rename", "alpha", null, " "), "mygui.look.usage");
        refused(t, op("delete", "../x", null, null), "mygui.look.usage");
        refused(t, op("add", "ghost", "shop", null), "mygui.look.group_missing");
        refused(t, op("add", "alpha", "ghost", null), "mygui.error.gui_not_found");
        refused(t, op("remove", null, "ghost", null), "mygui.error.gui_not_found");
        t.receive(Protocol.LOOK_GROUP, op("rename", "alpha", null, "New"));
        assertEquals("New", t.last().arr("groups").get(0).getAsJsonObject().get("title").getAsString());
        add(t, "alpha", "shop");
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals("alpha", t.last().arr("guis").get(0).getAsJsonObject().get("group").getAsString());
        assertEquals(2, t.last().arr("groups").size());
        t.receive(Protocol.LOOK_GROUP, op("remove", null, "shop", null));
        assertFalse(t.last().arr("guis").get(0).getAsJsonObject().has("group"));
    }

    @Test
    void theGroupLimitHolds() throws Exception {
        TestServer t = ready();
        for (int i = 0; i < Limits.MAX_GROUPS; i++) t.receive(Protocol.LOOK_GROUP, op("create", "g" + i, null, "T"));
        refused(t, op("create", "more", null, "T"), "mygui.look.group_full");
    }

    @Test
    void aBrokenGroupFileStaysAndDeletingKeepsMemberships() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        t.receive(Protocol.LOOK_GROUP, op("create", "economy", null, "Shop"));
        add(t, "economy", "shop");
        Path file = t.dir.resolve("groups.json");
        Files.writeString(file, "{");
        t.server.reload(Map.of());
        refused(t, op("delete", "economy", null, null), "mygui.error.storage");
        refused(t, op("create", "other", null, "T"), "mygui.error.storage");
        assertEquals("{", Files.readString(file));
        assertTrue(Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        // The members still answer to the id, and the design can still be applied
        setGroup(t, "economy", "oak", "all");
        assertEquals("oak", skinOf(t, "shop"));
    }

    @Test
    void playersOnlySeeWhatTheyCanOpenAndNoAlias() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        save(t, named("hidden"));
        JsonObject alias = new JsonObject();
        alias.addProperty("gui", "shop");
        alias.addProperty("alias", "buy");
        t.receive(Protocol.LOOK_ALIAS, alias);
        t.server.meta().save("hidden", GuiAccess.ADMIN);
        t.platform.perms.remove(Permissions.CREATOR);
        t.receive(Protocol.LOOK_LIST, new JsonObject());
        var rows = t.last().arr("guis");
        assertEquals(1, rows.size());
        JsonObject row = rows.get(0).getAsJsonObject();
        assertEquals("shop", row.get("id").getAsString());
        assertFalse(row.has("alias"));
        assertEquals("file", row.get("skinFrom").getAsString());
        assertEquals("nether", row.get("skin").getAsString());
        assertFalse(t.last().bool("creator"));
    }

    @Test
    void lookListResolvesTheTitleForTheViewerButEditorViewsKeepItRaw() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        gui.title = "Shop ({online}/{max_players})|{player}|{stat:deaths}|{papi:vault_eco_balance}|{papi:secret}|{ext:demo.shop}|{ext:demo.none}|{gui.id}|{unknown}|{param.bot}";
        save(t, gui);
        t.platform.online = 8;
        t.platform.max = 100;
        t.platform.papiActive = true;
        t.platform.allowedPapiList.add("vault_eco_balance");
        t.platform.papiValues.put("vault_eco_balance", "1,500$");
        t.platform.papiValues.put("secret", "hidden");
        ArrayList<ValueContext> seen = new ArrayList<>();
        t.server.api().register("Demo", "demo").values((key, context) -> {
            seen.add(context);
            return "shop".equals(key) ? "Open" : null;
        });

        t.receive(Protocol.LOOK_LIST, new JsonObject());
        assertEquals(Protocol.LOOK_LIST_RESULT, t.last().type());
        JsonObject row = t.last().arr("guis").get(0).getAsJsonObject();
        assertEquals("shop", row.get("id").getAsString());
        assertEquals("Shop (8/100)|Tester|0|1,500$||Open|{ext:demo.none}|shop|{unknown}|{param.bot}",
                row.get("title").getAsString());
        assertFalse(seen.isEmpty());
        assertTrue(seen.stream().allMatch(context -> TestServer.PLAYER.equals(context.player()) && context.params().isEmpty()),
                "the extension values are asked for the viewing player, without open-GUI parameters");

        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(gui.title, t.last().arr("guis").get(0).getAsJsonObject().get("title").getAsString(),
                "the editor list keeps the stored title");
        assertEquals(gui.title, t.server.describe("shop", TestServer.PLAYER).title(), "/mygui info keeps it too");
        assertEquals(gui.title, t.server.guis().get("shop").orElseThrow().title, "resolution does not change the stored GUI");
    }

    @Test
    void aGroupOrPackNeedsACreatorAndSelfSkipsWhatCannotOpen() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        save(t, named("hidden"));
        t.server.meta().save("hidden", GuiAccess.ADMIN);
        t.receive(Protocol.LOOK_GROUP, op("create", "economy", null, "Shop"));
        add(t, "economy", "shop");
        add(t, "economy", "hidden");
        setGroup(t, "economy", "oak", "self");
        assertEquals("oak", t.server.playerData().skin(TestServer.PLAYER, "shop"));
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "hidden"));
        setGroup(t, "ghost", "oak", "all");
        assertEquals("mygui.look.group_missing", t.last().str("key"));
        JsonObject pack = skin("x", "oak", "all");
        pack.remove("gui");
        pack.addProperty("pack", "Nobody");
        t.receive(Protocol.LOOK_SET, pack);
        assertEquals("mygui.look.pack_empty", t.last().str("key"));
        pack.addProperty("pack", " ");
        t.receive(Protocol.LOOK_SET, pack);
        assertEquals("mygui.look.usage", t.last().str("key"));
        t.platform.perms.remove(Permissions.CREATOR);
        setGroup(t, "economy", "oak", "self");
        assertEquals("mygui.error.no_permission", t.last().str("key"));
    }

    @Test
    void malformedSetsAreRefusedAndNullClears() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        JsonObject noSkin = new JsonObject();
        noSkin.addProperty("gui", "shop");
        t.receive(Protocol.LOOK_SET, noSkin);
        assertEquals("mygui.look.bad_skin", t.last().str("key"));
        t.receive(Protocol.LOOK_SET, skin("shop", "oak", "world"));
        assertEquals("mygui.look.usage", t.last().str("key"));
        JsonObject two = skin("shop", "oak", "all");
        two.addProperty("group", "economy");
        t.receive(Protocol.LOOK_SET, two);
        assertEquals("mygui.look.usage", t.last().str("key"));
        set(t, "shop", "oak", "all");
        set(t, "shop", "stone", "self");
        set(t, "shop", null, "self");
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
        assertEquals("oak", skinOf(t, "shop"));
        set(t, "shop", null, "all");
        assertNull(skinOf(t, "shop"));
    }

    @Test
    void wrongTypedSkinScopeGuiGroupAliasAndColourAreRefusedAndNullStillClears() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        gui.elements.getFirst().playerEditable.add("style.color");
        save(t, gui);
        set(t, "shop", "stone", "self");
        JsonObject numericSkin = skin("shop", "oak", "self");
        numericSkin.addProperty("skin", 123);
        t.receive(Protocol.LOOK_SET, numericSkin);
        assertEquals("mygui.look.bad_skin", t.last().str("key"));
        assertEquals("stone", t.server.playerData().skin(TestServer.PLAYER, "shop"));
        JsonObject numericScope = skin("shop", "oak", "self");
        numericScope.addProperty("scope", 42);
        t.receive(Protocol.LOOK_SET, numericScope);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals("stone", t.server.playerData().skin(TestServer.PLAYER, "shop"));
        set(t, "shop", null, "self");
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
        JsonObject alias = new JsonObject();
        alias.addProperty("gui", "shop");
        alias.addProperty("alias", "store");
        t.receive(Protocol.LOOK_ALIAS, alias);
        assertEquals("shop", t.server.resolveGuiId("store"));
        alias.addProperty("alias", 42);
        t.receive(Protocol.LOOK_ALIAS, alias);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals("shop", t.server.resolveGuiId("store"));
        alias.add("alias", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_ALIAS, alias);
        assertEquals(Protocol.LOOK_LIST_RESULT, t.last().type());
        assertNull(t.server.resolveGuiId("store"));
        JsonObject numericGui = skin("shop", "oak", "self");
        numericGui.addProperty("gui", 123);
        t.receive(Protocol.LOOK_SET, numericGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
        numericGui.add("gui", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_SET, numericGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
        set(t, "shop", "stone", "self");
        assertEquals("stone", t.server.playerData().skin(TestServer.PLAYER, "shop"));
        JsonObject numericGroup = skin("ignored", "oak", "all");
        numericGroup.remove("gui");
        numericGroup.addProperty("group", 123);
        t.receive(Protocol.LOOK_SET, numericGroup);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(skinOf(t, "shop"));
        numericGroup.add("group", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_SET, numericGroup);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(skinOf(t, "shop"));
        JsonObject numericAliasGui = new JsonObject();
        numericAliasGui.addProperty("gui", 123);
        numericAliasGui.addProperty("alias", "store");
        t.receive(Protocol.LOOK_ALIAS, numericAliasGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(t.server.resolveGuiId("store"));
        numericAliasGui.add("gui", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_ALIAS, numericAliasGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertNull(t.server.resolveGuiId("store"));
        t.receive(Protocol.LOOK_GROUP, op("create", "economy", null, "Shop"));
        assertEquals(Protocol.LOOK_LIST_RESULT, t.last().type());
        JsonObject numericRenameId = op("rename", null, null, "Changed");
        numericRenameId.addProperty("id", 123);
        t.receive(Protocol.LOOK_GROUP, numericRenameId);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        numericRenameId.add("id", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_GROUP, numericRenameId);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        t.receive(Protocol.LOOK_LIST, new JsonObject());
        assertEquals("Shop", t.last().arr("groups").get(0).getAsJsonObject().get("title").getAsString());
        JsonObject numericAddGui = op("add", "economy", null, null);
        numericAddGui.addProperty("gui", 123);
        t.receive(Protocol.LOOK_GROUP, numericAddGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertFalse(Files.exists(t.dir.resolve("look").resolve("shop.json"))
                && Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        JsonObject numericAddId = op("add", null, "shop", null);
        numericAddId.addProperty("id", 123);
        t.receive(Protocol.LOOK_GROUP, numericAddId);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        numericAddId.add("id", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_GROUP, numericAddId);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertFalse(Files.exists(t.dir.resolve("look").resolve("shop.json"))
                && Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        add(t, "economy", "shop");
        assertTrue(Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        JsonObject numericRemoveGui = op("remove", null, null, null);
        numericRemoveGui.addProperty("gui", 123);
        t.receive(Protocol.LOOK_GROUP, numericRemoveGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertTrue(Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        numericRemoveGui.add("gui", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_GROUP, numericRemoveGui);
        assertEquals("mygui.look.usage", t.last().str("key"));
        assertEquals(0, t.last().arr("args").size());
        assertTrue(Files.readString(t.dir.resolve("look").resolve("shop.json")).contains("economy"));
        t.server.openGui(TestServer.PLAYER, "shop", true);
        JsonObject custom = new JsonObject();
        custom.addProperty("gui", "shop");
        custom.addProperty("element", "buy");
        custom.addProperty("path", "style.color");
        custom.addProperty("value", "#FF00FF00");
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals(Protocol.GUI_CUSTOM_RESULT, t.last().type());
        assertEquals("#FF00FF00", customColour(t));
        custom.addProperty("value", 123);
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals("mygui.error.not_editable", t.last().str("key"));
        assertEquals("#FF00FF00", customColour(t));
        custom.add("value", JsonNull.INSTANCE);
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals(Protocol.GUI_CUSTOM_RESULT, t.last().type());
        assertNull(customColour(t));
        custom.addProperty("value", "#FF00FF00");
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals("#FF00FF00", customColour(t));
        custom.remove("value");
        t.receive(Protocol.GUI_CUSTOM, custom);
        assertEquals(Protocol.GUI_CUSTOM_RESULT, t.last().type());
        assertNull(customColour(t));
    }

    @Test
    void anOpenGuiGetsTheNewDesignRightAway() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        t.server.openGui(TestServer.PLAYER, "shop", true);
        int before = t.platform.sent.size();
        set(t, "shop", "oak", "all");
        boolean reopened = false;
        for (int i = before; i < t.platform.sent.size(); i++) {
            Envelope sent = EnvelopeCodec.decode(t.platform.sent.get(i), Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.GUI_OPEN.equals(sent.type())) {
                reopened = true;
                assertEquals("oak", GuiCodec.fromTree(sent.obj("gui")).background.skin);
            }
        }
        assertTrue(reopened);
    }

    @Test
    void anAliasCanBeClearedAndAnIdThatAppearsLaterWins() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        assertNotNull(t.server.assignAlias(TestServer.PLAYER, false, "ghost", "x"));
        assertNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "later"));
        assertEquals(java.util.List.of("later"), t.server.aliases());
        save(t, named("later"));
        assertEquals("later", t.server.resolveGuiId("LATER"));
        assertNull(t.server.resolveGuiId("../x"));
        assertNull(t.server.resolveGuiId(null));
        assertNull(t.server.assignAlias(null, true, "shop", null));
        assertEquals(java.util.List.of(), t.server.aliases());
        t.platform.perms.remove(Permissions.CREATOR);
        assertEquals("mygui.error.no_permission", t.server.assignAlias(TestServer.PLAYER, false, "shop", "x").key());
    }

    @Test
    void aDeletedGuiLeavesNothingForANewOneWithItsId() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        set(t, "shop", "oak", "all");
        assertNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "buy"));
        assertTrue(t.server.deleteGui(TestServer.PLAYER, "shop"));
        assertFalse(Files.exists(t.dir.resolve("look").resolve("shop.json")));
        assertNull(t.server.resolveGuiId("buy"));
    }

    @Test
    void aDeletedGuiLeavesNoBrokenLookForANewOneWithItsId() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        set(t, "shop", "oak", "all");
        assertNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "buy"));
        Path broken = t.dir.resolve("look").resolve("shop.json");
        Files.writeString(broken, "[");
        t.server.reload(Map.of());
        assertEquals("[", Files.readString(broken), "a broken look is left alone while the GUI exists");

        assertTrue(t.server.deleteGui(TestServer.PLAYER, "shop"));
        assertFalse(Files.exists(broken), "the broken look goes with its GUI");

        save(t, shop("nether"));
        assertNull(t.server.resolveGuiId("buy"), "a new GUI with the id inherits no alias");
        assertNull(skinOf(t, "shop"), "a new GUI with the id inherits no server default");
        assertNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "buy"),
                "the look file is really gone, not just forgotten in memory");
    }

    @Test
    void aLockedPluginGuiOpensTheDesignListAndCanStillBeDuplicated() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        save(t, gui);
        t.server.providers().save("shop", GuiCodec.toJson(gui), "Demo", "1");
        assertTrue(t.server.openEditor(TestServer.PLAYER, "shop"));
        assertEquals(Protocol.LOOK_OPEN, t.last().type());
        JsonObject copy = new JsonObject();
        copy.addProperty("gui", "shop");
        copy.addProperty("copy", true);
        t.receive(Protocol.EDITOR_LOAD, copy);
        assertEquals(Protocol.EDITOR_LOAD_RESULT, t.last().type());
    }

    @Test
    void lookOpensForCustomizeOnlyAndWithTheMod() throws Exception {
        TestServer t = ready();
        assertTrue(t.server.openLook(TestServer.PLAYER, null));
        assertEquals(Protocol.LOOK_OPEN, t.last().type());
        assertFalse(t.server.openLook(java.util.UUID.randomUUID(), null));
        t.platform.perms.remove(Permissions.CUSTOMIZE);
        assertFalse(t.server.openLook(TestServer.PLAYER, null));
    }

    @Test
    void handEditedLookAndGroupFilesAreReportedAndLeftAlone() throws Exception {
        TestServer t = ready();
        for (String json : java.util.List.of("{\"schema\":99}", "{\"alias\":\"../x\"}", "{\"group\":\"A B\"}", "{\"skin\":\"nope\"}", "[]")) {
            save(t, shop("nether"));
            Path file = t.dir.resolve("look").resolve("shop.json");
            Files.writeString(file, json);
            t.server.reload(Map.of());
            assertNotNull(t.server.assignAlias(TestServer.PLAYER, false, "shop", "x"));
            refused(t, op("add", "any", "shop", null), "mygui.look.group_missing");
            refused(t, op("remove", null, "shop", null), "mygui.error.storage");
            assertEquals(json, Files.readString(file));
        }
        Files.writeString(t.dir.resolve("look").resolve("Bad Name.json"), "{}");
        for (String json : java.util.List.of("{\"schema\":99,\"groups\":{}}", "{}", "{\"groups\":{\"A B\":\"T\"}}", "{\"groups\":{\"a\":[]}}", "{\"groups\":{\"a\":\" \"}}")) {
            Path file = t.dir.resolve("groups.json");
            Files.writeString(file, json);
            t.server.reload(Map.of());
            refused(t, op("create", "fresh", null, "T"), "mygui.error.storage");
            assertEquals(json, Files.readString(file));
        }
    }

    @Test
    void aHandEditedPersonalSkinCountsAsUnset() throws Exception {
        TestServer t = ready();
        save(t, shop("nether"));
        Files.createDirectories(t.dir.resolve("players"));
        t.server.playerData().unload(TestServer.PLAYER);
        for (String value : java.util.List.of("\"nope\"", "{}")) {
            Files.writeString(t.dir.resolve("players").resolve(TestServer.PLAYER + ".json"), "{\"shop\":{\"$skin\":" + value + "}}");
            t.server.playerData().unload(TestServer.PLAYER);
            assertNull(t.server.playerData().skin(TestServer.PLAYER, "shop"));
        }
        assertNull(t.server.playerData().skin(null, "shop"));
        assertNull(t.server.playerData().skin(TestServer.PLAYER, "../x"));
        assertThrows(IllegalArgumentException.class, () -> t.server.playerData().setSkin(TestServer.PLAYER, "shop", "nope"));
    }

    @Test
    void aPolicyThatReleasesSomethingKeepsTheEditorAndAPersonalRowSaysSo() throws Exception {
        TestServer t = ready();
        GuiDefinition gui = shop("nether");
        gui.editPolicy = new io.zfzfg.mygui.common.model.EditPolicy();
        gui.editPolicy.gui = new ArrayList<>(java.util.List.of(io.zfzfg.mygui.common.model.EditPolicy.TEXT));
        save(t, gui);
        t.server.providers().save("shop", GuiCodec.toJson(gui), "Demo", "1");
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertTrue(t.last().arr("guis").get(0).getAsJsonObject().get("editorOpen").getAsBoolean());
        assertTrue(t.server.openEditor(TestServer.PLAYER, "shop"));
        assertEquals(Protocol.EDITOR_OPEN, t.last().type());
        set(t, "shop", "stone", "self");
        JsonObject row = t.last().arr("guis").get(0).getAsJsonObject();
        assertEquals("personal", row.get("skinFrom").getAsString());
        assertEquals("stone", row.get("skin").getAsString());
        assertEquals("Demo", row.get("provider").getAsString());
        JsonObject noAlias = new JsonObject();
        noAlias.addProperty("gui", "shop");
        t.receive(Protocol.LOOK_ALIAS, noAlias);
        assertEquals("mygui.look.usage", t.last().str("key"));
        noAlias.addProperty("gui", "../x");
        noAlias.add("alias", JsonNull.INSTANCE);
        t.receive(Protocol.LOOK_ALIAS, noAlias);
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));
    }

    @Test
    void lookListReadsTheLatestVersionOnlyWithoutAReleasedGui() throws Exception {
        TestServer t = ready();
        // Released GUI in memory: the row comes from it, so a broken latest version file stays unread.
        save(t, shop("nether"));
        GuiDefinition draft = named("shop");
        draft.title = "draft-title";
        draft.background.skin = "oak";
        VersionStore.Outcome saved = t.server.versions().save(draft, "draft", null, "test", false, null, g -> {});
        assertEquals(VersionStore.Status.SAVED, saved.status());
        Path latestFile = t.dir.resolve("versions").resolve("shop").resolve(saved.version() + ".json");
        assertTrue(Files.isRegularFile(latestFile));
        Files.writeString(latestFile, "{ broken");
        t.platform.warnings.clear();
        t.platform.warnings().clear();

        t.receive(Protocol.LOOK_LIST, new JsonObject());
        assertEquals(Protocol.LOOK_LIST_RESULT, t.last().type());
        JsonObject released = row(t.last(), "shop");
        assertEquals("shop", released.get("title").getAsString());
        assertEquals("nether", released.get("fileSkin").getAsString());
        assertTrue(t.platform.warnings().stream().noneMatch(warning -> warning.contains("unreadable")),
                "a released GUI must not re-read its latest version file: " + t.platform.warnings());

        // Draft only: no released GUI, so the row takes title and file skin from the latest version.
        GuiDefinition draftOnly = named("draftonly");
        draftOnly.title = "draft-only-title";
        draftOnly.background.skin = "oak";
        assertEquals(VersionStore.Status.SAVED,
                t.server.versions().save(draftOnly, "draft", null, "test", false, null, g -> {}).status());

        t.receive(Protocol.LOOK_LIST, new JsonObject());
        JsonObject row = row(t.last(), "draftonly");
        assertEquals("draft-only-title", row.get("title").getAsString());
        assertEquals("oak", row.get("fileSkin").getAsString());
    }

    private static JsonObject row(Envelope list, String id) {
        for (com.google.gson.JsonElement element : list.arr("guis")) {
            JsonObject candidate = element.getAsJsonObject();
            if (id.equals(candidate.get("id").getAsString())) return candidate;
        }
        fail("no look row for " + id);
        return null;
    }

    private static void refused(TestServer t, JsonObject body, String key) throws Exception {
        t.receive(Protocol.LOOK_GROUP, body);
        assertEquals(key, t.last().str("key"));
    }

    private TestServer ready() throws Exception {
        TestServer t = new TestServer(temp.resolve("s" + n++));
        t.platform.perms.add(Permissions.CREATOR);
        t.platform.perms.add(Permissions.CUSTOMIZE);
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        return t;
    }

    private static void save(TestServer t, GuiDefinition gui) throws Exception {
        t.server.guis().save(gui);
        t.server.reload(Map.of());
    }

    private static GuiDefinition shop(String skin) {
        GuiDefinition gui = named("shop");
        gui.background.skin = skin;
        gui.background.texture = "tex";
        gui.elements.getFirst().style.color = "#FF00FF00";
        gui.elements.getFirst().style.variant = "danger";
        Element own = new Element();
        own.id = "mark";
        own.type = ElementType.LABEL;
        own.rect = new Rect(0, 12, 20, 10);
        own.style.skin = "end";
        own.style.color = "#FF0000FF";
        gui.elements.add(own);
        return gui;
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

    private static void set(TestServer t, String gui, String skin, String scope) {
        t.receive(Protocol.LOOK_SET, skin(gui, skin, scope));
    }

    private static JsonObject skin(String gui, String skin, String scope) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        body.addProperty("scope", scope);
        if (skin == null) body.add("skin", JsonNull.INSTANCE);
        else body.addProperty("skin", skin);
        return body;
    }

    private static JsonObject op(String op, String id, String gui, String title) {
        JsonObject body = new JsonObject();
        if (op != null) body.addProperty("op", op);
        if (id != null) body.addProperty("id", id);
        if (gui != null) body.addProperty("gui", gui);
        if (title != null) body.addProperty("title", title);
        return body;
    }

    private static void add(TestServer t, String group, String gui) {
        t.receive(Protocol.LOOK_GROUP, op("add", group, gui, null));
    }

    private static void setGroup(TestServer t, String group, String skin, String scope) {
        JsonObject body = skin("ignored", skin, scope);
        body.remove("gui");
        body.addProperty("group", group);
        t.receive(Protocol.LOOK_SET, body);
    }

    private static boolean refreshed(TestServer t, java.util.UUID player, int from) throws Exception {
        var sent = t.platform.sentTo.getOrDefault(player, java.util.List.of());
        for (int i = from; i < sent.size(); i++) {
            Envelope sentEnv = EnvelopeCodec.decode(sent.get(i), Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.GUI_OPEN.equals(sentEnv.type())
                    && "oak".equals(GuiCodec.fromTree(sentEnv.obj("gui")).background.skin)) return true;
        }
        return false;
    }

    private static String customColour(TestServer t) {
        JsonObject gui = t.server.playerData().forGui(TestServer.PLAYER, "shop");
        if (!gui.has("buy") || !gui.getAsJsonObject("buy").has("style.color")) return null;
        return gui.getAsJsonObject("buy").get("style.color").getAsString();
    }

    private static String skinOf(TestServer t, String id) throws Exception {
        Path file = t.dir.resolve("look").resolve(id + ".json");
        if (!Files.isRegularFile(file)) return null;
        JsonObject root = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        return root.has("skin") ? root.get("skin").getAsString() : null;
    }

    private static Path guiFile(TestServer t, String id) {
        return t.dir.resolve("guis").resolve(id + ".json");
    }
}
