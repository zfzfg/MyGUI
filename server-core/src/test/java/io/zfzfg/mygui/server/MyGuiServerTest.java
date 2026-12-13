package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.VersionStore;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MyGuiServerTest {
    static final UUID P = UUID.randomUUID();

    @TempDir
    Path dir;
    FakePlatform platform;
    MyGuiServer server;

    @BeforeEach
    void setUp() throws Exception {
        platform = new FakePlatform();
        server = new MyGuiServer(platform, dir, "test");
        server.reload(Map.of("shop_buy", new ActionWhitelist.Entry("eco take %player% 100", true, null),
                "vip", new ActionWhitelist.Entry("/kit vip", false, "group.vip")));
        server.onJoin(P);
    }

    void receive(String type, JsonObject body) {
        server.onPayload(P, EnvelopeCodec.encode(new Envelope(Protocol.VERSION, type, "r", body)));
    }

    void hello() {
        JsonObject b = new JsonObject();
        b.addProperty("protocol", Protocol.VERSION);
        b.addProperty("locale", "de_de");
        receive(Protocol.HELLO, b);
    }

    Envelope last() throws Exception {
        return EnvelopeCodec.decode(platform.sent.get(platform.sent.size() - 1), Limits.MAX_CLIENTBOUND_PACKET);
    }

    /** The latest welcome. A compatible hello is followed by {@code keys.sync}, so it is not always last. */
    Envelope latestWelcome() throws Exception {
        Envelope found = null;
        for (byte[] raw : platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.WELCOME.equals(env.type())) found = env;
        }
        return found;
    }

    static GuiDefinition shop() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        Element buy = new Element("buy", ElementType.BUTTON, new Rect(5, 5, 50, 20));
        buy.action = new Action(ActionType.RUN_CONSOLE, "shop_buy");
        buy.playerEditable.add("style.color");
        Element vip = new Element("vip", ElementType.BUTTON, new Rect(5, 30, 50, 20));
        vip.action = new Action(ActionType.RUN_PLAYER, "vip");
        gui.elements.add(buy);
        gui.elements.add(vip);
        return gui;
    }

    void upload(String kind, byte[] data) {
        upload(kind, data, null);
    }

    void upload(String kind, byte[] data, JsonObject extra) {
        for (JsonObject c : Chunks.split("u1", data)) receive(Protocol.EDITOR_CHUNK, c);
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", "u1");
        commit.addProperty("kind", kind);
        commit.addProperty("sha256", Chunks.sha256(data));
        if (extra != null) extra.entrySet().forEach(e -> commit.add(e.getKey(), e.getValue()));
        receive(Protocol.EDITOR_COMMIT, commit);
    }

    static JsonObject release() {
        JsonObject extra = new JsonObject();
        extra.addProperty("release", true);
        return extra;
    }

    @Test
    void handshakeReportsCreatorAndServerType() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        Envelope w = latestWelcome();
        assertEquals(Protocol.WELCOME, w.type());
        assertTrue(w.bool("compatible"));
        assertTrue(w.bool("creator"));
        assertEquals("test-platform", w.str("serverType"));
        assertTrue(server.hasMod(P));
    }

    @Test
    void wrongProtocolIsNotAccepted() throws Exception {
        JsonObject b = new JsonObject();
        b.addProperty("protocol", 999);
        receive(Protocol.HELLO, b);
        assertFalse(last().bool("compatible"));
        assertFalse(server.hasMod(P));
    }

    @Test
    void openWithoutModSendsChatMessage() throws Exception {
        server.guis().save(shop());
        assertEquals(OpenResult.NO_MOD, server.openGui(P, "shop", false));
        assertEquals(List.of("no_mod"), platform.messages);
    }

    @Test
    void clickRunsOnlyWhitelistedCommandOfOpenGui() throws Exception {
        AtomicLong clock = new AtomicLong(5_000_000);
        server.setClock(clock::get);
        server.onQuit(P);
        server.onJoin(P);
        server.guis().save(shop());
        hello();
        JsonObject click = new JsonObject();
        click.addProperty("gui", "shop");
        click.addProperty("element", "buy");
        receive(Protocol.GUI_CLICK, click); // GUI nicht geöffnet → ignoriert
        assertTrue(platform.console.isEmpty());

        assertEquals(OpenResult.OK, server.openGui(P, "shop", false));
        receive(Protocol.GUI_CLICK, click);
        assertEquals(List.of("eco take Tester 100"), platform.console);

        click.addProperty("element", "vip"); // braucht group.vip
        receive(Protocol.GUI_CLICK, click);
        assertEquals("mygui.error.no_permission", last().str("key"));
        platform.perms.add("group.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        receive(Protocol.GUI_CLICK, click);
        assertEquals(List.of("kit vip"), platform.asPlayer);
    }

    @Test
    void editorRequestsNeedCreatorEveryTime() throws Exception {
        hello();
        receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_REJECTED, last().type());
        platform.perms.add(Permissions.CREATOR);
        receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, last().type());
        assertEquals(2, last().arr("actionInfo").size());
        platform.perms.remove(Permissions.CREATOR); // Recht entzogen
        upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8));
        assertFalse(server.guis().has("shop"));
    }

    @Test
    void listsUseReleasedGuiWhenLatestIsTheReleasedVersion() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        GuiDefinition releasedGui = shop();
        releasedGui.title = "released-title";
        upload(Protocol.KIND_GUI, GuiCodec.toJson(releasedGui).getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertEquals(Integer.valueOf(1), server.versions().releasedNumber("shop"));
        assertEquals(1, server.versions().latestNumber("shop"));

        // Latest and released are the same version: the lists must take the GUI already in memory,
        // so a broken latest version file stays unread and logs no warning on every list.
        Path latestFile = dir.resolve("versions").resolve("shop").resolve("1.json");
        assertTrue(Files.isRegularFile(latestFile));
        Files.writeString(latestFile, "{ broken");
        platform.warnings.clear();
        platform.warnings().clear();

        receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, last().type());
        assertEquals("released-title", guiRow(last(), "shop").get("title").getAsString());
        assertEquals("released-title", server.describe("shop", null).title());
        assertEquals(1, server.listPage(List.of()).rows().size());
        assertEquals("released-title", server.listPage(List.of()).rows().get(0).title());
        assertTrue(platform.warnings().stream().noneMatch(warning -> warning.contains("unreadable")),
                "a released GUI must not re-read its latest version file: " + platform.warnings());

        // A draft ahead of the released version still supplies the row title from the latest version.
        GuiDefinition draft = shop();
        draft.title = "draft-title";
        VersionStore.Outcome saved = server.versions().save(draft, "draft", null, "test", false,
                server.guis().get("shop").orElse(null), g -> {});
        assertEquals(VersionStore.Status.SAVED, saved.status());
        assertEquals(2, server.versions().latestNumber("shop"));

        receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals("draft-title", guiRow(last(), "shop").get("title").getAsString());
        assertEquals("draft-title", server.describe("shop", null).title());

        // No released copy in memory: the row falls back to the latest version file.
        GuiDefinition fileOnly = shop();
        fileOnly.id = "fileonly";
        fileOnly.title = "file-only-title";
        upload(Protocol.KIND_GUI, GuiCodec.toJson(fileOnly).getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertTrue(server.guis().delete("fileonly"));
        assertTrue(server.guis().get("fileonly").isEmpty());
        assertEquals(Integer.valueOf(1), server.versions().releasedNumber("fileonly"));
        assertEquals("file-only-title", server.describe("fileonly", null).title());
    }

    @Test
    void saveValidGuiAndRejectInvalid() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertTrue(server.guis().has("shop"));

        GuiDefinition bad = shop();
        bad.id = "bad";
        bad.elements.get(0).action.ref = "rm_rf"; // nicht in der Whitelist
        upload(Protocol.KIND_GUI, GuiCodec.toJson(bad).getBytes(StandardCharsets.UTF_8));
        Envelope r = last();
        assertEquals(Protocol.EDITOR_REJECTED, r.type());
        JsonArray issues = r.arr("issues");
        assertEquals("mygui.validation.action_missing", issues.get(0).getAsJsonObject().get("key").getAsString());
        assertFalse(server.guis().has("bad"));
    }

    @Test
    void textureUploadIsValidatedAndReencoded() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        upload(Protocol.KIND_TEXTURE, png(32, 32));
        Envelope ok = last();
        assertEquals(Protocol.EDITOR_SAVED, ok.type());
        String hash = ok.str("hash");

        upload(Protocol.KIND_TEXTURE, png(30, 30));
        assertEquals("mygui.error.texture_size", last().str("key"));
        upload(Protocol.KIND_TEXTURE, "not a png".getBytes());
        assertEquals("mygui.error.texture_invalid", last().str("key"));

        JsonObject req = new JsonObject();
        JsonArray hashes = new JsonArray();
        hashes.add(hash);
        req.add("hashes", hashes);
        receive(Protocol.TEXTURE_REQUEST, req);
        assertEquals(Protocol.TEXTURE_CHUNK, last().type());
        assertEquals(hash, last().str("upload"));
    }

    @Test
    void customizationOnlyForReleasedProperties() throws Exception {
        server.guis().save(shop());
        platform.perms.add(Permissions.CUSTOMIZE);
        hello();
        server.openGui(P, "shop", false);
        JsonObject c = new JsonObject();
        c.addProperty("gui", "shop");
        c.addProperty("element", "buy");
        c.addProperty("path", "style.color");
        c.addProperty("value", "#FF00FF00");
        receive(Protocol.GUI_CUSTOM, c);
        assertEquals(Protocol.GUI_CUSTOM_RESULT, last().type());
        assertEquals("#FF00FF00", server.playerData().forGui(P, "shop").getAsJsonObject("buy").get("style.color").getAsString());

        c.addProperty("path", "style.textColor"); // nicht freigegeben
        receive(Protocol.GUI_CUSTOM, c);
        assertEquals("mygui.error.not_editable", last().str("key"));
    }

    @Test
    void floodIsRateLimited() {
        hello();
        int before = platform.sent.size();
        for (int i = 0; i < 200; i++) receive(Protocol.EDITOR_LIST, new JsonObject());
        assertTrue(platform.sent.size() - before < 60);
    }

    @Test
    void expandFiltersPlayerName() {
        assertEquals("give Bob_1 x", ActionWhitelist.expand("give %player% x", "Bob_1"));
        assertEquals("give op x", ActionWhitelist.expand("give %player% x", "o;p"));
    }

    @Test
    void welcomeTellsOnlyCreatorsWhatTheServerAllows() throws Exception {
        platform.allowedPapiList.add("vault_eco_balance");
        hello();
        assertFalse(latestWelcome().body().has("allowedPapi"));
        assertFalse(latestWelcome().body().has("dataSources"));
    }

    @Test
    void welcomeIncludesPapiAndDataSources() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        platform.papiActive = true;
        platform.allowedPapiList.add("vault_eco_balance");
        hello();
        Envelope welcome = latestWelcome();
        assertEquals(Protocol.WELCOME, welcome.type());
        assertTrue(welcome.body().get("papiEnabled").getAsBoolean());
        assertTrue(welcome.body().getAsJsonArray("allowedPapi").toString().contains("vault_eco_balance"));
        assertTrue(welcome.body().getAsJsonArray("dataSources").toString().contains("online_players"));
    }

    @Test
    void liveDataPlaceholderResolutionAndRefresh() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.PUBLIC);
        platform.papiActive = true;
        platform.allowedPapiList.add("vault_eco_balance");
        platform.papiValues.put("vault_eco_balance", "1,500$");
        platform.online = 8;
        platform.max = 100;
        platform.worldName = "survival";
        hello();

        GuiDefinition gui = new GuiDefinition();
        gui.id = "stats";
        gui.refresh = 2;
        Element lbl = new Element("lbl_info", ElementType.LABEL, new Rect(5, 5, 100, 10));
        lbl.text = "Online: {online}/{max_players} · Geld: {papi:vault_eco_balance}";
        gui.elements.add(lbl);

        upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), release());

        // Open GUI
        server.openGui(P, "stats", false);
        Envelope open = last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        JsonObject openTree = open.body().getAsJsonObject("gui");
        GuiDefinition view = GuiCodec.fromTree(openTree);
        assertEquals("Online: 8/100 · Geld: 1,500$", view.elements.get(0).text);

        // Advance clock and change values
        AtomicLong testClock = new AtomicLong(1000L);
        server.setClock(testClock::get);
        server.openGui(P, "stats", false); // re-open to register clock
        int sentBefore = platform.sent.size();

        // Tick before refresh interval expires: no update sent
        server.tick();
        assertEquals(sentBefore, platform.sent.size());

        // Advance clock past 2 seconds, values unchanged: no update sent
        testClock.addAndGet(3000L);
        server.tick();
        assertEquals(sentBefore, platform.sent.size());

        // Change online count, advance clock, tick: gui.update sent with ONLY changed values
        platform.online = 9;
        testClock.addAndGet(3000L);
        server.tick();
        assertTrue(platform.sent.size() > sentBefore);
        Envelope update = last();
        assertEquals(Protocol.GUI_UPDATE, update.type());
        assertEquals("stats", update.str("gui"));
        JsonObject values = update.body().getAsJsonObject("values");
        assertTrue(values.has("lbl_info"));
        assertEquals("Online: 9/100 · Geld: 1,500$", values.getAsJsonObject("lbl_info").get("text").getAsString());
    }

    @Test
    void defaultAllowAllPapiWhenConfigEmpty() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.PUBLIC);
        platform.papiActive = true;
        // allowedPapiList is left empty (default config: all placeholders allowed)
        platform.papiValues.put("any_custom_placeholder", "Works!");
        hello();

        GuiDefinition gui = new GuiDefinition();
        gui.id = "papi_default";
        Element lbl = new Element("lbl", ElementType.LABEL, new Rect(5, 5, 50, 10));
        lbl.text = "Value: {papi:any_custom_placeholder}";
        gui.elements.add(lbl);

        upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), release());

        server.openGui(P, "papi_default", false);
        Envelope open = last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        GuiDefinition view = GuiCodec.fromTree(open.body().getAsJsonObject("gui"));
        assertEquals("Value: Works!", view.elements.get(0).text);

        // Now restrict allowlist to only "specific_one"
        platform.allowedPapiList.add("specific_one");
        // A GUI with an unallowed placeholder must now be rejected on commit
        GuiDefinition blockedGui = new GuiDefinition();
        blockedGui.id = "papi_blocked";
        Element lblBlocked = new Element("lbl", ElementType.LABEL, new Rect(5, 5, 50, 10));
        lblBlocked.text = "Value: {papi:unallowed}";
        blockedGui.elements.add(lblBlocked);

        upload(Protocol.KIND_GUI, GuiCodec.toJson(blockedGui).getBytes(StandardCharsets.UTF_8), release());
        Envelope rejected = last();
        assertEquals(Protocol.EDITOR_REJECTED, rejected.type());
        assertEquals("mygui.error.validation_failed", rejected.str("key"));
        assertTrue(rejected.body().getAsJsonArray("issues").toString().contains("mygui.validation.papi_not_allowed"));
    }

    private static String sliderJson(String id, String fields) {
        return "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"" + id + "\",\"title\":\"T\",\"size\":{\"w\":176,\"h\":120},"
                + "\"elements\":[{\"id\":\"s1\",\"type\":\"slider\",\"rect\":{\"x\":0,\"y\":0,\"w\":100,\"h\":12}," + fields + "}]}";
    }

    @Test
    void craftedCommitWithNonFiniteSliderValueIsValidationFailed() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        // 1e999 parses to Infinity and bare NaN to NaN. The save hash used to throw before validation,
        // so the reply was a SEVERE log and mygui.error.internal instead of input_bounds.
        for (String fields : new String[]{"\"value\":1e999", "\"max\":NaN"}) {
            upload(Protocol.KIND_GUI, sliderJson("crafty", fields).getBytes(StandardCharsets.UTF_8), release());
            Envelope rejected = last();
            assertEquals(Protocol.EDITOR_REJECTED, rejected.type(), fields);
            assertEquals("mygui.error.validation_failed", rejected.str("key"), fields);
            assertTrue(rejected.body().getAsJsonArray("issues").toString().contains("mygui.validation.input_bounds"), fields);
        }
        assertEquals(List.of(), platform.severe);
    }

    @Test
    void wrongTypedVersionMessageIsRejected() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        // env.str returns null for a non-string, so 123 and {} used to save as if no message
        // had been sent, while an over-long string is rejected. A wrong-typed message that
        // mutates stored data must reject like the over-long one and save no version.
        for (String raw : new String[]{"123", "{\"note\":\"x\"}"}) {
            JsonObject extra = new JsonObject();
            extra.add("message", JsonParser.parseString(raw));
            upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8), extra);
            Envelope rejected = last();
            assertEquals(Protocol.EDITOR_REJECTED, rejected.type(), raw);
            assertEquals("mygui.validation.version_message", rejected.str("key"), raw);
            assertEquals(0, server.versions().latestNumber("shop"), raw);
            assertFalse(server.guis().has("shop"), raw);
        }
        // An explicit null message still means no note, as before.
        JsonObject nullExtra = new JsonObject();
        nullExtra.add("message", JsonParser.parseString("null"));
        upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8), nullExtra);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertEquals(1, server.versions().latestNumber("shop"));
        assertNull(server.versions().meta("shop", 1).message);
        // A string message is still stored, as before.
        GuiDefinition second = shop();
        second.title = "v2";
        JsonObject stringExtra = new JsonObject();
        stringExtra.addProperty("message", "second note");
        stringExtra.addProperty("baseVersion", 1);
        upload(Protocol.KIND_GUI, GuiCodec.toJson(second).getBytes(StandardCharsets.UTF_8), stringExtra);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertEquals(2, server.versions().latestNumber("shop"));
        assertEquals("second note", server.versions().meta("shop", 2).message);
        // A missing message still saves with no note, as before.
        GuiDefinition third = shop();
        third.title = "v3";
        JsonObject baseExtra = new JsonObject();
        baseExtra.addProperty("baseVersion", 2);
        upload(Protocol.KIND_GUI, GuiCodec.toJson(third).getBytes(StandardCharsets.UTF_8), baseExtra);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertEquals(3, server.versions().latestNumber("shop"));
        assertNull(server.versions().meta("shop", 3).message);
    }

    @Test
    void handEditedReleasedGuiWithNonFiniteValueStillOpens() throws Exception {
        // Files can be edited by hand and load despite validation problems. Opening one must not throw
        // out of openGui (the Paper /mygui open command has no catch), and the packet must stay decodable.
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/handedit.json"),
                sliderJson("handedit", "\"value\":1e999"), StandardCharsets.UTF_8);
        server = new MyGuiServer(platform, dir, "test");
        server.reload(Map.of());
        server.onJoin(P);
        hello();
        assertEquals(OpenResult.OK, server.openGui(P, "handedit", false));
        Envelope open = last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        assertTrue(open.body().has("gui"));
        assertEquals(List.of(), platform.severe);
    }

    @Test
    void listScrollExpansionAndClickableRow() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.PUBLIC);
        platform.commandAccess.put("tp", CommandAccess.OK);
        hello();

        GuiDefinition gui = new GuiDefinition();
        gui.id = "top_list";
        Element scroll = new Element("scroll_area", ElementType.SCROLL, new Rect(10, 10, 120, 80));
        scroll.list = new Element.ListConfig("top_kills", 10, 15);
        gui.elements.add(scroll);

        // Row template: rank label + action button
        Element rankLbl = new Element("r_rank", ElementType.LABEL, new Rect(12, 12, 30, 10));
        rankLbl.parent = "scroll_area";
        rankLbl.text = "#{row.rank}";
        gui.elements.add(rankLbl);

        Element tpBtn = new Element("r_btn", ElementType.BUTTON, new Rect(45, 12, 60, 12));
        tpBtn.parent = "scroll_area";
        tpBtn.text = "{row.name}";
        tpBtn.action = new Action(ActionType.RUN_CONSOLE, null);
        tpBtn.action.command = "tp %player% {row.name}";
        tpBtn.action.permission = Permissions.PUBLIC;
        tpBtn.action.confirm = "Kick {row.name}?";
        tpBtn.action.feedback = "Sent {row.name} to {player}";
        gui.elements.add(tpBtn);

        // Populate fake statistics
        platform.topStats.put("mob_kills", List.of(
                Map.of("rank", "1", "name", "Notch", "value", "500"),
                Map.of("rank", "2", "name", "Jeb", "value", "350")
        ));

        upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), release());

        // Open GUI: verify rows expanded
        server.openGui(P, "top_list", false);
        Envelope open = last();
        GuiDefinition view = GuiCodec.fromTree(open.body().getAsJsonObject("gui"));

        // Expect: scroll element + 2 rows * 2 children = 5 elements
        assertEquals(5, view.elements.size());
        assertEquals("scroll_area", view.elements.get(0).id);

        Element row0Rank = view.find("r_rank~0").orElseThrow();
        assertEquals("#1", row0Rank.text);
        assertEquals(12, row0Rank.rect.y);

        Element row0Btn = view.find("r_btn~0").orElseThrow();
        assertEquals("Notch", row0Btn.text);
        assertEquals("Kick Notch?", row0Btn.action.confirm);
        assertEquals(12, row0Btn.rect.y);

        Element row1Rank = view.find("r_rank~1").orElseThrow();
        assertEquals("#2", row1Rank.text);
        assertEquals(12 + 15, row1Rank.rect.y);

        Element row1Btn = view.find("r_btn~1").orElseThrow();
        assertEquals("Jeb", row1Btn.text);
        assertEquals(12 + 15, row1Btn.rect.y);

        // Click row 0 button: client sends ONLY element "r_btn~0"
        JsonObject click = new JsonObject();
        click.addProperty("gui", "top_list");
        click.addProperty("element", "r_btn~0");
        receive(Protocol.GUI_CLICK, click);

        // Server executed command with verified player name Notch
        assertTrue(platform.console.contains("tp Tester Notch"));
        assertEquals(Protocol.TOAST, last().type());
        assertTrue(last().body().toString().contains("Sent Notch to Tester"), last().body().toString());

        // The template itself is never clickable, only its generated rows
        platform.console.clear();
        JsonObject templateClick = new JsonObject();
        templateClick.addProperty("gui", "top_list");
        templateClick.addProperty("element", "r_btn");
        receive(Protocol.GUI_CLICK, templateClick);
        assertTrue(platform.console.isEmpty());

        // Injection attempt: if data contained malicious string, server rejects
        platform.topStats.put("mob_kills", List.of(
                Map.of("rank", "1", "name", "Notch; op hacker", "value", "500")
        ));
        server.openGui(P, "top_list", false);
        platform.console.clear();
        receive(Protocol.GUI_CLICK, click);
        // Command must NOT be run!
        assertTrue(platform.console.isEmpty());
    }

    @Test
    void rowCopiesShareTemplateCooldownAndClickGap() throws Exception {
        // Row copies are copies of one template button, so they share its cooldown and click gap:
        // a click on r_btn~1 inside r_btn~0's cooldown must not run, and one inside the 250 ms gap counts as one click.
        AtomicLong clock = new AtomicLong(5_000_000);
        server.setClock(clock::get);
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.PUBLIC);
        platform.commandAccess.put("tp", CommandAccess.OK);
        hello();

        GuiDefinition gui = new GuiDefinition();
        gui.id = "row_cooldown";
        Element scroll = new Element("scroll_area", ElementType.SCROLL, new Rect(10, 10, 120, 80));
        scroll.list = new Element.ListConfig("top_kills", 10, 15);
        gui.elements.add(scroll);

        Element tpBtn = new Element("r_btn", ElementType.BUTTON, new Rect(45, 12, 60, 12));
        tpBtn.parent = "scroll_area";
        tpBtn.text = "{row.name}";
        tpBtn.action = new Action(ActionType.RUN_CONSOLE, null);
        tpBtn.action.command = "tp %player% {row.name}";
        tpBtn.action.permission = Permissions.PUBLIC;
        tpBtn.action.cooldown = 60;
        gui.elements.add(tpBtn);

        platform.topStats.put("mob_kills", List.of(
                Map.of("rank", "1", "name", "Notch", "value", "500"),
                Map.of("rank", "2", "name", "Jeb", "value", "350")
        ));

        server.guis().save(gui);
        assertEquals(OpenResult.OK, server.openGui(P, "row_cooldown", false));

        JsonObject first = new JsonObject();
        first.addProperty("gui", "row_cooldown");
        first.addProperty("element", "r_btn~0");
        receive(Protocol.GUI_CLICK, first);
        assertEquals(List.of("tp Tester Notch"), platform.console);

        // Inside the shared click gap the other row copy counts as the same click: nothing runs, nothing is sent
        clock.addAndGet(100);
        int sent = platform.sent.size();
        JsonObject second = new JsonObject();
        second.addProperty("gui", "row_cooldown");
        second.addProperty("element", "r_btn~1");
        receive(Protocol.GUI_CLICK, second);
        assertEquals(List.of("tp Tester Notch"), platform.console);
        assertEquals(sent, platform.sent.size());

        // Past the gap but inside the shared 60 s cooldown the other row copy is refused with the cooldown error
        clock.addAndGet(900);
        receive(Protocol.GUI_CLICK, second);
        assertEquals(List.of("tp Tester Notch"), platform.console);
        assertEquals("mygui.error.cooldown", last().str("key"));

        // After the cooldown the other row copy runs as before
        clock.addAndGet(60_000);
        receive(Protocol.GUI_CLICK, second);
        assertEquals(List.of("tp Tester Notch", "tp Tester Jeb"), platform.console);
    }

    @Test
    void rowChainSkipsNullMoreEntryInsteadOfThrowingOnClick() throws Exception {
        // A hand-edited released GUI can hold a null entry in a row button's command chain
        // (GuiCodec.copy keeps null list entries). Clicking the row must skip it, not throw.
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.PUBLIC);
        hello();

        GuiDefinition gui = new GuiDefinition();
        gui.id = "row_null_chain";
        Element scroll = new Element("scroll_area", ElementType.SCROLL, new Rect(10, 10, 120, 80));
        scroll.list = new Element.ListConfig("top_kills", 10, 15);
        gui.elements.add(scroll);

        Element tpBtn = new Element("r_btn", ElementType.BUTTON, new Rect(45, 12, 60, 12));
        tpBtn.parent = "scroll_area";
        tpBtn.text = "{row.name}";
        tpBtn.action = new Action(ActionType.RUN_CONSOLE, null);
        tpBtn.action.command = "tp %player% {row.name}";
        tpBtn.action.more = new java.util.ArrayList<>();
        tpBtn.action.more.add(null);
        tpBtn.action.more.add("say {row.name} wins");
        tpBtn.action.permission = Permissions.PUBLIC;
        gui.elements.add(tpBtn);

        platform.topStats.put("mob_kills", List.of(
                Map.of("rank", "1", "name", "Notch", "value", "500")
        ));

        // Hand-save bypasses upload validation, like an admin editing the released file.
        server.guis().save(gui);
        assertEquals(OpenResult.OK, server.openGui(P, "row_null_chain", false));

        JsonObject click = new JsonObject();
        click.addProperty("gui", "row_null_chain");
        click.addProperty("element", "r_btn~0");
        receive(Protocol.GUI_CLICK, click);

        assertEquals(List.of("tp Tester Notch", "say Notch wins"), platform.console);
        for (byte[] raw : platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.ERROR.equals(env.type())) {
                assertNotEquals("mygui.error.internal", env.str("key"));
            }
        }
        assertEquals(List.of(), platform.severe);
    }

    @Test
    void failingDataSourceShowsEmptyListInsteadOfBreakingTheGui() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.PUBLIC);
        hello();
        server.registerDataSource(new DataSource() {
            @Override
            public String name() { return "broken"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { throw new IllegalStateException("boom"); }
        });

        GuiDefinition gui = new GuiDefinition();
        gui.id = "broken_list";
        Element scroll = new Element("broken_scroll", ElementType.SCROLL, new Rect(10, 10, 120, 80));
        scroll.list = new Element.ListConfig("broken", 10, 15);
        gui.elements.add(scroll);
        Element rowLbl = new Element("broken_row", ElementType.LABEL, new Rect(12, 12, 30, 10));
        rowLbl.parent = "broken_scroll";
        rowLbl.text = "{row.name}";
        gui.elements.add(rowLbl);

        upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), release());
        server.openGui(P, "broken_list", false);
        Envelope open = last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        assertEquals(1, GuiCodec.fromTree(open.body().getAsJsonObject("gui")).elements.size());
    }

    @Test
    void linkageErrorFromColumnsShowsEmptyCatalogColumnsInsteadOfBreakingEditorList() throws Exception {
        platform.perms.add(Permissions.CREATOR);
        hello();
        server.registerDataSource(new DataSource() {
            @Override
            public String name() { return "broken_columns"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return List.of(); }
            @Override
            public List<String> columns() { throw new NoClassDefFoundError("missing dependency"); }
        });
        assertDoesNotThrow(() -> receive(Protocol.EDITOR_LIST, new JsonObject()));
        Envelope reply = last();
        assertEquals(Protocol.EDITOR_LIST_RESULT, reply.type());
        JsonObject sources = reply.body().getAsJsonObject("catalog").getAsJsonObject("sources");
        assertTrue(sources.has("broken_columns"));
        assertEquals(0, sources.getAsJsonArray("broken_columns").size());
    }

    static GuiDefinition liveStats() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "live_stats";
        Element lbl = new Element("lbl_info", ElementType.LABEL, new Rect(5, 5, 100, 10));
        lbl.text = "Online: {online}";
        gui.elements.add(lbl);
        return gui;
    }

    List<String> sentTypesSince(int mark) throws Exception {
        List<String> types = new ArrayList<>();
        for (int i = mark; i < platform.sent.size(); i++) {
            types.add(EnvelopeCodec.decode(platform.sent.get(i), Limits.MAX_CLIENTBOUND_PACKET).type());
        }
        return types;
    }

    @Test
    void liveRefreshClosesGuiWhenAccessIsRevoked() throws Exception {
        server.guis().save(liveStats());
        server.meta().save("live_stats", GuiAccess.parse("permission", "live.open"));
        platform.perms.add("live.open");
        hello();
        assertEquals(OpenResult.OK, server.openGui(P, "live_stats", true));

        platform.perms.remove("live.open");
        platform.online = 9; // would change the label if a refresh still went out
        int mark = platform.sent.size();
        server.markRefresh(P);
        server.tick();

        assertEquals(List.of(Protocol.GUI_CLOSE), sentTypesSince(mark));
    }

    @Test
    void liveRefreshClosesGuiWhenFileDeletedAndReloaded() throws Exception {
        server.guis().save(liveStats());
        platform.perms.add(Permissions.USE_ALL);
        hello();
        assertEquals(OpenResult.OK, server.openGui(P, "live_stats", true));

        Files.delete(dir.resolve("guis/live_stats.json"));
        server.reload(Map.of());
        platform.online = 9;
        int mark = platform.sent.size();
        server.markRefresh(P);
        server.tick();

        assertEquals(List.of(Protocol.GUI_CLOSE), sentTypesSince(mark));
        server.tick();
        assertEquals(List.of(Protocol.GUI_CLOSE), sentTypesSince(mark));
    }

    @Test
    void liveRefreshKeepsForcedOpenGuiWhenAccessWouldFail() throws Exception {
        server.guis().save(liveStats());
        server.meta().save("live_stats", GuiAccess.parse("permission", "live.open"));
        hello();
        assertEquals(OpenResult.OK, server.openGui(P, "live_stats", false));

        platform.online = 9;
        int mark = platform.sent.size();
        server.markRefresh(P);
        server.tick();

        assertEquals(List.of(Protocol.GUI_UPDATE), sentTypesSince(mark));
    }

    @Test
    void oversizedLiveRefreshClosesGuiInsteadOfAdoptingUndeliveredView() throws Exception {
        // The list grows past the clientbound packet limit. The refresh must not adopt the new
        // view the client never received: it closes the GUI, so a click on the row the client
        // still shows cannot run the new row's command.
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.PUBLIC);
        hello();
        AtomicReference<List<Map<String, String>>> rows = new AtomicReference<>(
                List.of(Map.of("rank", "1", "name", "Alice", "value", "500")));
        server.registerDataSource(new DataSource() {
            @Override
            public String name() { return "volatile_rows"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) { return rows.get(); }
        });

        GuiDefinition gui = new GuiDefinition();
        gui.id = "volatile_list";
        Element scroll = new Element("volatile_scroll", ElementType.SCROLL, new Rect(10, 10, 120, 80));
        scroll.list = new Element.ListConfig("volatile_rows", 100, 15);
        gui.elements.add(scroll);
        Element btn = new Element("r_btn", ElementType.BUTTON, new Rect(45, 12, 60, 12));
        btn.parent = "volatile_scroll";
        btn.text = "{row.name}";
        btn.action = new Action(ActionType.RUN_CONSOLE, null);
        btn.action.command = "say {row.name}";
        btn.action.permission = Permissions.PUBLIC;
        gui.elements.add(btn);
        // Nine value labels with tooltips: with 100 rows of 256-char values the structural
        // gui.update passes the inflated packet limit, as in the reported probe.
        for (int i = 0; i < 9; i++) {
            Element lbl = new Element("r_v" + i, ElementType.LABEL, new Rect(12, 12, 30, 10));
            lbl.parent = "volatile_scroll";
            lbl.text = "{row.value}";
            lbl.tooltip = "{row.value}";
            gui.elements.add(lbl);
        }
        // Hand-save bypasses upload validation, like an admin editing the released file.
        server.guis().save(gui);
        assertEquals(OpenResult.OK, server.openGui(P, "volatile_list", false));
        assertEquals("Alice", GuiCodec.fromTree(last().body().getAsJsonObject("gui")).find("r_btn~0").orElseThrow().text);

        String big = "x".repeat(Limits.MAX_TEXT_LENGTH);
        List<Map<String, String>> grown = new ArrayList<>();
        grown.add(Map.of("rank", "1", "name", "Erin", "value", big));
        for (int i = 1; i < 100; i++) grown.add(Map.of("rank", String.valueOf(i + 1), "name", "Bob" + i, "value", big));
        rows.set(grown);

        int mark = platform.sent.size();
        server.markRefresh(P);
        server.tick();

        assertEquals(List.of(Protocol.GUI_CLOSE), sentTypesSince(mark));
        assertTrue(platform.warnings().stream().anyMatch(w -> w.contains("too large to send")), platform.warnings().toString());

        JsonObject click = new JsonObject();
        click.addProperty("gui", "volatile_list");
        click.addProperty("element", "r_btn~0");
        receive(Protocol.GUI_CLICK, click);
        assertEquals(List.of(), platform.console);
        assertEquals(List.of(), platform.severe);
    }

    @Test
    void refreshOpenContinuesWhenSendingToOnePlayerFails() throws Exception {
        UUID other = UUID.randomUUID();
        server.onJoin(other);
        JsonObject helloBody = new JsonObject();
        helloBody.addProperty("protocol", Protocol.VERSION);
        helloBody.addProperty("locale", "de_de");
        server.onPayload(other, EnvelopeCodec.encode(new Envelope(Protocol.VERSION, Protocol.HELLO, "r", helloBody)));

        server.guis().save(shop());
        server.meta().save("shop", GuiAccess.parse("permission", "live.open"));
        platform.perms.add("live.open");
        platform.permsOf.put(other, new HashSet<>(Set.of("live.open")));
        hello();
        assertEquals(OpenResult.OK, server.openGui(P, "shop", true));
        assertEquals(OpenResult.OK, server.openGui(other, "shop", true));

        // Refresh: P's send fails, the other player still gets the refreshed GUI and nothing propagates.
        platform.failSendFor.add(P);
        assertDoesNotThrow(() -> server.refreshOpen("shop"));
        assertEquals(Protocol.GUI_OPEN, lastSentTo(other).type());
        assertTrue(platform.warnings().stream().anyMatch(w -> w.contains("Refresh failed for shop")),
                "failure is logged: " + platform.warnings());

        // Close: access revoked for both, P still fails, the other player still gets closed.
        platform.perms.remove("live.open");
        platform.permsOf.put(other, new HashSet<>());
        assertDoesNotThrow(() -> server.refreshOpen("shop"));
        assertEquals(Protocol.GUI_CLOSE, lastSentTo(other).type());
        assertEquals(List.of(), platform.severe);
    }

    @Test
    void versionDeleteRejectsNonIntegralVersionsWhole() throws Exception {
        // getAsInt() would truncate 1.9 to 1 and parse "1" as 1, so a buggy or modified client
        // could delete a version it never named. Any non-integral entry must reject the whole
        // request and delete nothing, like Envelope.integer does for single numbers.
        platform.perms.add(Permissions.CREATOR);
        hello();
        upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        GuiDefinition second = shop();
        second.title = "v2";
        JsonObject base1 = new JsonObject();
        base1.addProperty("baseVersion", 1);
        upload(Protocol.KIND_GUI, GuiCodec.toJson(second).getBytes(StandardCharsets.UTF_8), base1);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        GuiDefinition third = shop();
        third.title = "v3";
        JsonObject base2 = new JsonObject();
        base2.addProperty("baseVersion", 2);
        upload(Protocol.KIND_GUI, GuiCodec.toJson(third).getBytes(StandardCharsets.UTF_8), base2);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertEquals(3, server.versions().latestNumber("shop"));

        for (String versions : new String[]{"[1.9]", "[\"1\"]", "[2.9]", "[\"2\"]", "[2,1.9]", "[true]", "[{}]", "[[]]", "[null]", "[2147483648]"}) {
            JsonObject body = new JsonObject();
            body.addProperty("gui", "shop");
            body.addProperty("old", false);
            body.add("versions", JsonParser.parseString(versions));
            receive(Protocol.EDITOR_VERSION_DELETE, body);
            Envelope rejected = last();
            assertEquals(Protocol.EDITOR_REJECTED, rejected.type(), versions);
            assertEquals("mygui.error.gui_not_found", rejected.str("key"), versions);
            assertTrue(server.versions().get("shop", 1).isPresent(), versions);
            assertTrue(server.versions().get("shop", 2).isPresent(), versions);
            assertTrue(server.versions().get("shop", 3).isPresent(), versions);
        }

        // An integral entry still deletes exactly that version, as before.
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("old", false);
        body.add("versions", JsonParser.parseString("[2]"));
        receive(Protocol.EDITOR_VERSION_DELETE, body);
        assertEquals(Protocol.EDITOR_SAVED, last().type());
        assertTrue(server.versions().get("shop", 1).isPresent());
        assertTrue(server.versions().get("shop", 2).isEmpty());
        assertTrue(server.versions().get("shop", 3).isPresent());
    }

    @Test
    void malformedGuiFieldIsRejectedWithoutNullArgument() throws Exception {
        // env.str returns null for a missing or wrong-typed gui, and toArray used to stringify
        // that to a literal "null" argument in gui_not_found (or gui_not_provided for reset).
        // gui_not_found has one %s in DE and EN, so the reply must carry one empty-string argument:
        // no argument would show the raw %s, and a null argument showed the literal "null".
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.MANAGE);
        platform.perms.add(Permissions.VERSIONS);
        hello();
        upload(Protocol.KIND_GUI, GuiCodec.toJson(shop()).getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, last().type());

        List<String> editorTypes = List.of(Protocol.EDITOR_LOAD, Protocol.EDITOR_VERSIONS, Protocol.EDITOR_ACCESS,
                Protocol.EDITOR_RELEASE, Protocol.EDITOR_VERSION_DELETE, Protocol.EDITOR_RESET, Protocol.EDITOR_DELETE);
        List<String> malformed = List.of("123", "true", "{}", "[]", "null");
        for (String type : editorTypes) {
            for (String raw : malformed) {
                JsonObject body = new JsonObject();
                body.add("gui", JsonParser.parseString(raw));
                if (Protocol.EDITOR_ACCESS.equals(type)) body.addProperty("mode", "admin");
                if (Protocol.EDITOR_RELEASE.equals(type)) body.addProperty("version", 1);
                if (Protocol.EDITOR_VERSION_DELETE.equals(type)) {
                    body.add("versions", JsonParser.parseString("[1]"));
                    body.addProperty("old", false);
                }
                receive(type, body);
                Envelope rejected = last();
                assertEquals(Protocol.EDITOR_REJECTED, rejected.type(), type + " gui=" + raw);
                assertEquals("mygui.error.gui_not_found", rejected.str("key"), type + " gui=" + raw);
                assertEquals(1, rejected.arr("args").size(), type + " gui=" + raw);
                assertEquals("", rejected.arr("args").get(0).getAsString(), type + " gui=" + raw);
            }
            receive(type, new JsonObject());
            Envelope rejected = last();
            assertEquals(Protocol.EDITOR_REJECTED, rejected.type(), type + " without gui");
            assertEquals("mygui.error.gui_not_found", rejected.str("key"), type + " without gui");
            assertEquals(1, rejected.arr("args").size(), type + " without gui");
            assertEquals("", rejected.arr("args").get(0).getAsString(), type + " without gui");
        }
        // A fresh session, so the packet rate limiter does not drop the view requests after the editor loop
        server.onQuit(P);
        server.onJoin(P);
        hello();
        for (String raw : malformed) {
            JsonObject body = new JsonObject();
            body.add("gui", JsonParser.parseString(raw));
            receive(Protocol.GUI_VIEW, body);
            Envelope rejected = last();
            assertEquals(Protocol.ERROR, rejected.type(), "gui.view gui=" + raw);
            assertEquals("mygui.error.gui_not_found", rejected.str("key"), "gui.view gui=" + raw);
            assertEquals(1, rejected.arr("args").size(), "gui.view gui=" + raw);
            assertEquals("", rejected.arr("args").get(0).getAsString(), "gui.view gui=" + raw);
        }
        receive(Protocol.GUI_VIEW, new JsonObject());
        assertEquals(Protocol.ERROR, last().type(), "gui.view without gui");
        assertEquals("mygui.error.gui_not_found", last().str("key"), "gui.view without gui");
        assertEquals(1, last().arr("args").size(), "gui.view without gui");
        assertEquals("", last().arr("args").get(0).getAsString(), "gui.view without gui");

        // Nothing on disk changed: the shop, its version and its access rule are as released.
        assertTrue(server.guis().has("shop"));
        assertEquals(1, server.versions().latestNumber("shop"));
        assertTrue(server.versions().get("shop", 1).isPresent());
        assertEquals(GuiAccess.Mode.ALL, server.meta().access("shop").mode());
        assertTrue(Files.isRegularFile(dir.resolve("guis").resolve("shop.json")));
        assertTrue(Files.isRegularFile(dir.resolve("versions").resolve("shop").resolve("1.json")));
        assertEquals(List.of(), platform.severe);

        // A valid string id behaves as before, including naming a missing gui.
        JsonObject load = new JsonObject();
        load.addProperty("gui", "shop");
        receive(Protocol.EDITOR_LOAD, load);
        assertEquals(Protocol.EDITOR_LOAD_RESULT, last().type());
        receive(Protocol.EDITOR_VERSIONS, load);
        assertEquals(Protocol.EDITOR_VERSIONS_RESULT, last().type());
        JsonObject view = new JsonObject();
        view.addProperty("gui", "shop");
        view.addProperty("version", 1);
        receive(Protocol.GUI_VIEW, view);
        assertEquals(Protocol.GUI_OPEN, last().type());
        JsonObject ghost = new JsonObject();
        ghost.addProperty("gui", "ghost");
        receive(Protocol.EDITOR_LOAD, ghost);
        assertEquals(Protocol.EDITOR_REJECTED, last().type());
        assertEquals("mygui.error.gui_not_found", last().str("key"));
        assertEquals(1, last().arr("args").size());
        assertEquals("ghost", last().arr("args").get(0).getAsString());
    }

    JsonObject guiRow(Envelope envelope, String id) {
        for (com.google.gson.JsonElement element : envelope.arr("guis")) {
            JsonObject candidate = element.getAsJsonObject();
            if (id.equals(candidate.get("id").getAsString())) return candidate;
        }
        fail("no gui row for " + id);
        return null;
    }

    Envelope lastSentTo(UUID player) throws Exception {
        List<byte[]> to = platform.sentTo.getOrDefault(player, List.of());
        return EnvelopeCodec.decode(to.get(to.size() - 1), Limits.MAX_CLIENTBOUND_PACKET);
    }

    static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }
}
