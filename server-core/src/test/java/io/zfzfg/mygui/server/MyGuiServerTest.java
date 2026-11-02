package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.CommandText;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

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
        Envelope w = last();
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
        assertEquals(MyGuiServer.OpenResult.NO_MOD, server.openGui(P, "shop", false));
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

        assertEquals(MyGuiServer.OpenResult.OK, server.openGui(P, "shop", false));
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
    void welcomeIncludesPapiAndDataSources() throws Exception {
        platform.papiActive = true;
        platform.allowedPapiList.add("vault_eco_balance");
        hello();
        Envelope welcome = last();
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

    static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    static final class FakePlatform implements PlatformBridge {
        final List<byte[]> sent = new ArrayList<>();
        final Set<String> perms = new HashSet<>();
        final List<String> console = new ArrayList<>(), asPlayer = new ArrayList<>(), messages = new ArrayList<>();

        final Map<String, CommandAccess> commandAccess = new java.util.HashMap<>();
        final List<String> suggestions = new ArrayList<>();
        boolean explode;

        int online = 1;
        int max = 20;
        String worldName = "world";
        double currentTps = 20.0;
        int ping = 10;
        boolean papiActive = false;
        final List<String> allowedPapiList = new ArrayList<>();
        final Map<String, String> papiValues = new java.util.HashMap<>();
        final Map<String, List<Map<String, String>>> topStats = new java.util.HashMap<>();

        public String serverType() { return "test-platform"; }
        public void send(UUID player, byte[] payload) { sent.add(payload); }
        public boolean hasPermission(UUID player, String permission) { return perms.contains(permission); }
        public String name(UUID player) { return "Tester"; }
        public int onlineCount() { return online; }
        public int maxPlayers() { return max; }
        public String playerWorld(UUID player) { return worldName; }
        public double tps() { return currentTps; }
        public int playerPing(UUID player) { return ping; }
        public boolean isPapiAvailable() { return papiActive; }
        public boolean isPapiAllowed(String identifier) {
            if (allowedPapiList.isEmpty() || allowedPapiList.contains("*")) return true;
            return allowedPapiList.contains(identifier);
        }
        public String resolvePapi(UUID player, String identifier) { return papiValues.get(identifier); }
        public List<String> allowedPapi() { return allowedPapiList; }
        public List<Map<String, String>> topStatistic(String stat, int limit) { return topStats.getOrDefault(stat, List.of()); }
        public List<Map<String, String>> onlinePlayers(int limit) {
            return List.of(Map.of("rank", "1", "name", "Tester", "ping", ping + "ms", "world", worldName));
        }
        public boolean runAsPlayer(UUID player, String command) {
            if (explode) throw new IllegalStateException("boom");
            asPlayer.add(command);
            return true;
        }
        public boolean runAsConsole(String command) {
            if (explode) throw new IllegalStateException("boom");
            console.add(command);
            return true;
        }
        public CommandAccess checkCommand(UUID player, String commandLine) {
            return commandAccess.getOrDefault(CommandText.firstToken(commandLine), CommandAccess.UNKNOWN);
        }
        public List<String> runnableCommands(UUID player) {
            return commandAccess.entrySet().stream().filter(e -> e.getValue() == CommandAccess.OK).map(Map.Entry::getKey).sorted().toList();
        }
        public List<String> suggestCommand(UUID player, String partial) { return suggestions; }
        public void message(UUID player, String key, Object... args) { messages.add(key); }
        public Logger logger() { return Logger.getLogger("test"); }
    }
}
