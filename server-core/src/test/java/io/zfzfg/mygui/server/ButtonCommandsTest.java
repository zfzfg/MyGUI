package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Cases from the button-command plan: view, save, click, access, versions. */
class ButtonCommandsTest {
    @TempDir
    Path dir;
    FakePlatform platform;
    MyGuiServer server;
    final AtomicLong clock = new AtomicLong(10_000_000);
    int uploads;
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000099");
    private static final UUID CREATOR_ONLY = UUID.fromString("00000000-0000-0000-0000-000000000098");
    private static final UUID MANAGE_ONLY = UUID.fromString("00000000-0000-0000-0000-000000000097");

    @BeforeEach
    void setUp() throws Exception {
        platform = new FakePlatform();
        server = new MyGuiServer(platform, dir, "test");
        server.setClock(clock::get);
        server.reload(Map.of(
                "shop_buy", new ActionWhitelist.Entry("eco take %player% 100", true, Permissions.PUBLIC, "Buy"),
                "vip", new ActionWhitelist.Entry("kit vip", false, "group.vip", "Kit")));
        server.onJoin(MyGuiServerTest.P);
        platform.perms.add(Permissions.CREATOR);
        platform.perms.add(Permissions.MANAGE);
        platform.perms.add(Permissions.COMMAND_CONSOLE);
        platform.perms.add(Permissions.USE_ALL);
        platform.perms.add(Permissions.PUBLIC);
        platform.commandAccess.put("warp", CommandAccess.OK);
        platform.commandAccess.put("give", CommandAccess.OK);
        hello();
    }

    @Test
    void openHidesCommandTextAndLoadKeepsIt() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_CONSOLE, "warp secret-token", "vip.node"));
        gui.elements.get(0).action.confirm = "Sure?";
        assertNull(save(gui, true));
        assertEquals(OpenResult.OK, server.openGui(MyGuiServerTest.P, "shop", true));
        String open = last().body().toString();
        assertFalse(open.contains("secret-token"));
        assertFalse(open.contains("vip.node"));
        assertTrue(open.contains("Sure?"));

        JsonObject load = new JsonObject();
        load.addProperty("gui", "shop");
        receive(Protocol.EDITOR_LOAD, load);
        String full = last().body().toString();
        assertTrue(full.contains("secret-token"));
        assertTrue(full.contains("vip.node"));
    }

    @Test
    void saveRejectsBadCommands() throws Exception {
        platform.commandAccess.put("warp", CommandAccess.UNKNOWN);
        assertEquals("mygui.validation.command_unknown", issue(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp x", null)), true)));

        platform.commandAccess.put("warp", CommandAccess.DENIED);
        assertEquals("mygui.validation.command_no_permission", issue(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp x", null)), true)));

        platform.commandAccess.put("warp", CommandAccess.OK);
        platform.perms.remove(Permissions.COMMAND_CONSOLE);
        assertEquals("mygui.validation.console_no_permission", issue(save(buttonGui("shop", "buy", command(ActionType.RUN_CONSOLE, "warp x", Permissions.PUBLIC)), true)));

        platform.perms.add(Permissions.COMMAND_CONSOLE);
        Action missing = command(ActionType.RUN_CONSOLE, "warp x", null);
        assertEquals("mygui.validation.permission_required", issue(save(buttonGui("shop", "buy", missing), true)));
        assertEquals("mygui.validation.command_placeholder", issue(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp %name%", null)), true)));
        assertFalse(server.guis().has("shop"));
    }

    @Test
    void unchangedTupleSkipsTheRightsCheck() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null));
        assertNull(save(gui, true));
        platform.commandAccess.put("warp", CommandAccess.DENIED);

        GuiDefinition moved = server.versions().latest("shop").orElseThrow();
        moved.elements.get(0).rect.x = 8;
        assertNull(save(moved, false));

        GuiDefinition copy = server.versions().latest("shop").orElseThrow();
        Element extra = new Element("copy", ElementType.BUTTON, new Rect(5, 30, 40, 16));
        extra.action = command(ActionType.RUN_PLAYER, "warp spawn", null);
        copy.elements.add(extra);
        assertNull(save(copy, false));

        GuiDefinition edited = server.versions().latest("shop").orElseThrow();
        edited.elements.get(0).action.command = "warp other";
        assertEquals("mygui.validation.command_no_permission", issue(save(edited, false)));

        GuiDefinition permission = server.versions().latest("shop").orElseThrow();
        permission.elements.get(0).action.permission = "shop.vip";
        assertEquals("mygui.validation.command_no_permission", issue(save(permission, false)));

        assertEquals("mygui.validation.command_no_permission", issue(save(buttonGui("other", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true)));
    }

    @Test
    void clickChecksTheClickerAndSurvivesFailures() throws Exception {
        Action player = command(ActionType.RUN_PLAYER, "warp spawn", null);
        Action console = command(ActionType.RUN_CONSOLE, "give %player% diamond", Permissions.PUBLIC);
        console.cooldown = 5;
        console.feedback = "ok %player%";
        console.closeAfter = true;
        GuiDefinition gui = buttonGui("shop", "player", player);
        Element second = new Element("console", ElementType.BUTTON, new Rect(5, 30, 40, 16));
        second.action = console;
        gui.elements.add(second);
        assertNull(save(gui, true));
        // A hand edit can add a console button with no permission. That button must never run.
        GuiDefinition live = server.guis().get("shop").orElseThrow();
        Element bare = new Element("bare", ElementType.BUTTON, new Rect(5, 50, 40, 16));
        bare.action = command(ActionType.RUN_CONSOLE, "give %player% stone", null);
        live.elements.add(bare);
        server.guis().save(live);

        platform.commandAccess.put("warp", CommandAccess.DENIED);
        open();
        click("shop", "player");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(platform.asPlayer.isEmpty());

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        platform.commandAccess.put("warp", CommandAccess.OK);
        click("shop", "player");
        assertEquals(java.util.List.of("warp spawn"), platform.asPlayer);

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        platform.perms.remove(Permissions.PUBLIC);
        click("shop", "console");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(platform.console.isEmpty());

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        platform.perms.add(Permissions.PUBLIC);
        int before = platform.sent.size();
        click("shop", "console");
        assertEquals(java.util.List.of("give Tester diamond"), platform.console);
        assertTrue(sentSince(before).stream().anyMatch(e -> Protocol.TOAST.equals(e.type()) && "ok Tester".equals(e.arr("args").get(0).getAsString())));
        assertEquals(Protocol.GUI_CLOSE, last().type());
        GuiDefinition keptOpen = server.guis().get("shop").orElseThrow();
        keptOpen.find("console").orElseThrow().action.closeAfter = false;
        server.guis().save(keptOpen);

        open();
        click("shop", "bare");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertEquals(1, platform.console.size());

        clock.addAndGet(5_000);
        platform.explode = true;
        click("shop", "console");
        assertEquals("mygui.error.command_failed", last().str("key"));
        platform.explode = false;

        clock.addAndGet(5_000);
        int runs = platform.console.size();
        click("shop", "console");
        click("shop", "console");
        assertEquals(runs + 1, platform.console.size());
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        click("shop", "console");
        assertEquals("mygui.error.cooldown", last().str("key"));
        clock.addAndGet(5_000);
        click("shop", "console");
        assertEquals(runs + 2, platform.console.size());
    }

    @Test
    void aClockStepBackwardsDoesNotLockOutClicks() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp plain", null));
        Action cool = command(ActionType.RUN_PLAYER, "warp cool", null);
        cool.cooldown = 5;
        Element second = new Element("cool", ElementType.BUTTON, new Rect(5, 30, 40, 16));
        second.action = cool;
        gui.elements.add(second);
        assertNull(save(gui, true));
        open();
        click("shop", "buy");
        click("shop", "cool");
        assertEquals(java.util.List.of("warp plain", "warp cool"), platform.asPlayer);

        clock.addAndGet(-3_600_000);
        click("shop", "buy");
        assertEquals(java.util.List.of("warp plain", "warp cool", "warp plain"), platform.asPlayer,
                "a step backwards counts as elapsed time for the click gap");

        click("shop", "cool");
        assertEquals("mygui.error.cooldown", last().str("key"));
        long reported = Long.parseLong(last().arr("args").get(0).getAsString());
        assertTrue(reported >= 1 && reported <= 5, "the wait restarts from the stepped-back time, was " + reported);
        assertEquals(3, platform.asPlayer.size());

        clock.addAndGet(5_000);
        click("shop", "cool");
        assertEquals(java.util.List.of("warp plain", "warp cool", "warp plain", "warp cool"), platform.asPlayer);
    }

    @Test
    void handEditedCommandsAreRevalidatedOnClick() throws Exception {
        // Released files load despite validator problems, so a hand edit must not reach a command.
        platform.commandAccess.put("say", CommandAccess.OK);
        GuiDefinition gui = buttonGui("shop", "ok", command(ActionType.RUN_CONSOLE, "give %player% diamond", Permissions.PUBLIC));
        addButton(gui, "nl", command(ActionType.RUN_CONSOLE, "say hello\nstop", Permissions.PUBLIC));
        addButton(gui, "ph", command(ActionType.RUN_CONSOLE, "say %world%", Permissions.PUBLIC));
        addButton(gui, "long", command(ActionType.RUN_CONSOLE, "say " + "x".repeat(2000), Permissions.PUBLIC));
        Action chained = command(ActionType.RUN_CONSOLE, "give %player% stone", Permissions.PUBLIC);
        chained.more = new java.util.ArrayList<>(java.util.List.of("say %world%"));
        addButton(gui, "chain", chained);
        addButton(gui, "nlplayer", command(ActionType.RUN_PLAYER, "say hello\nstop", null));
        addButton(gui, "tpl", new Action(ActionType.RUN_PLAYER, "shop_buy"));
        server.guis().save(gui);
        open();

        click("shop", "ok");
        assertEquals(java.util.List.of("give Tester diamond"), platform.console);

        click("shop", "nl");
        assertEquals("mygui.validation.command", last().str("key"));
        assertEquals(1, platform.console.size());

        click("shop", "ph");
        assertEquals("mygui.validation.command_placeholder", last().str("key"));
        assertEquals(1, platform.console.size());

        click("shop", "long");
        assertEquals("mygui.validation.command", last().str("key"));
        assertEquals(1, platform.console.size());

        // One bad link stops the whole chain, so the valid first command must not run either.
        click("shop", "chain");
        assertEquals("mygui.validation.command_placeholder", last().str("key"));
        assertEquals(1, platform.console.size());

        click("shop", "nlplayer");
        assertEquals("mygui.validation.command", last().str("key"));
        assertTrue(platform.asPlayer.isEmpty());

        click("shop", "tpl");
        assertEquals(java.util.List.of("give Tester diamond", "eco take Tester 100"), platform.console);

        // Someone who cannot fix the button only reads that it is broken, never which command it holds.
        platform.perms.remove(Permissions.CREATOR);
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        click("shop", "nl");
        assertEquals("mygui.error.button_broken", last().str("key"));
        assertEquals(2, platform.console.size());
    }

    @Test
    void overlongChainFromHandEditedFileRunsNothingOnClick() throws Exception {
        // Released files load despite validator problems, so the chain cap from the validator
        // must hold again at click time: an over-long free-text chain runs none of its commands.
        platform.commandAccess.put("say", CommandAccess.OK);
        GuiDefinition gui = buttonGui("shop", "exact", chain(Limits.MAX_CHAIN_COMMANDS));
        addButton(gui, "over", chain(Limits.MAX_CHAIN_COMMANDS + 1));
        Action template = new Action(ActionType.RUN_PLAYER, "shop_buy");
        template.more = new java.util.ArrayList<>(java.util.List.of("say ignored"));
        addButton(gui, "tpl", template);
        server.guis().save(gui);
        open();

        // Exactly at the cap the whole chain runs, as before.
        click("shop", "exact");
        assertEquals(chainCommands(Limits.MAX_CHAIN_COMMANDS), platform.console);

        // One over the cap nothing runs, and a creator reads why the button is broken.
        click("shop", "over");
        assertEquals("mygui.validation.chain_length", last().str("key"));
        assertEquals(String.valueOf(Limits.MAX_CHAIN_COMMANDS), last().arr("args").get(0).getAsString());
        assertEquals(chainCommands(Limits.MAX_CHAIN_COMMANDS), platform.console);

        // A template button has no free-text chain, so a hand-edited `more` changes nothing.
        click("shop", "tpl");
        assertEquals("eco take Tester 100", platform.console.get(platform.console.size() - 1));
        assertEquals(Limits.MAX_CHAIN_COMMANDS + 1, platform.console.size());

        // Someone who cannot fix the button only reads that it is broken, never which rule it breaks.
        platform.perms.remove(Permissions.CREATOR);
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        click("shop", "over");
        assertEquals("mygui.error.button_broken", last().str("key"));
        assertEquals(Limits.MAX_CHAIN_COMMANDS + 1, platform.console.size());
    }

    private static Action chain(int total) {
        Action action = command(ActionType.RUN_CONSOLE, "say c1", Permissions.PUBLIC);
        java.util.List<String> more = new java.util.ArrayList<>();
        for (int i = 2; i <= total; i++) more.add("say c" + i);
        action.more = more;
        return action;
    }

    private static java.util.List<String> chainCommands(int total) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int i = 1; i <= total; i++) out.add("say c" + i);
        return out;
    }

    @Test
    void templateModeBeatsTheButtonType() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", new Action(ActionType.RUN_PLAYER, "shop_buy"));
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals(java.util.List.of("eco take Tester 100"), platform.console);
        assertTrue(platform.asPlayer.isEmpty());
    }

    @Test
    void templateClickChecksTheButtonsOwnPermission() throws Exception {
        Action action = new Action(ActionType.RUN_PLAYER, "shop_buy");
        action.permission = "shop.vip";
        action.whenDenied = "disabled";
        server.guis().save(buttonGui("shop", "buy", action));

        assertTrue(server.describe("shop", MyGuiServerTest.P).buttons().get(0).blocked());
        server.openGui(MyGuiServerTest.P, "shop", false);
        assertEquals(Boolean.TRUE, GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled,
                "whenDenied greys out the button the player may not run");
        click("shop", "buy");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(platform.console.isEmpty());
        assertTrue(platform.asPlayer.isEmpty());

        platform.perms.add("shop.vip");
        assertFalse(server.describe("shop", MyGuiServerTest.P).buttons().get(0).blocked());
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        server.openGui(MyGuiServerTest.P, "shop", false);
        assertNull(GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled);
        click("shop", "buy");
        assertEquals(java.util.List.of("eco take Tester 100"), platform.console);
    }

    @Test
    void whenDeniedWithBindEnabledStillReachesTheRightsCheck() throws Exception {
        Action action = new Action(ActionType.RUN_PLAYER, "shop_buy");
        action.permission = "shop.vip";
        action.whenDenied = "disabled";
        GuiDefinition gui = buttonGui("shop", "buy", action);
        gui.elements.get(0).bind = new Element.Bindings();
        gui.elements.get(0).bind.enabled = "param.ok";
        server.guis().save(gui);

        // bind.enabled resolves true, so only whenDenied greys the button out: the click must reach the rights check
        assertEquals(OpenResult.OK, server.openGui(MyGuiServerTest.P, "shop", false, Map.of("ok", "true")));
        assertEquals(Boolean.TRUE, GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled,
                "whenDenied greys out the button the player may not run");
        click("shop", "buy");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(platform.console.isEmpty());
        assertTrue(platform.asPlayer.isEmpty());

        // bind.enabled resolves false and nothing blocks the click: still refused, and silently
        platform.perms.add("shop.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        assertEquals(OpenResult.OK, server.openGui(MyGuiServerTest.P, "shop", false, Map.of("ok", "false")));
        assertEquals(Boolean.TRUE, GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled,
                "bind.enabled greys out the button");
        int mark = platform.sent.size();
        click("shop", "buy");
        assertEquals(mark, platform.sent.size(), "a bind-disabled click is refused without a message");
        assertTrue(platform.console.isEmpty());
        assertTrue(platform.asPlayer.isEmpty());
    }

    @Test
    void templatesWithUnfillablePlaceholdersAreSkipped() throws Exception {
        // Only %player% fills in a template at click time. Row, param, plugin, papi, stat and
        // built-in values would run as literal text, closed or not, so reload must skip and list them.
        Map<String, ActionWhitelist.Entry> raw = new java.util.LinkedHashMap<>();
        raw.put("row_closed", new ActionWhitelist.Entry("eco give {row.name} 1", true, Permissions.PUBLIC));
        raw.put("row_open", new ActionWhitelist.Entry("eco give {row.name 1", true, Permissions.PUBLIC));
        raw.put("param_closed", new ActionWhitelist.Entry("eco give {param.target} 1", true, Permissions.PUBLIC));
        raw.put("param_open", new ActionWhitelist.Entry("eco give {param.target 1", true, Permissions.PUBLIC));
        raw.put("ext_closed", new ActionWhitelist.Entry("eco give {ext:companion.health} 1", true, Permissions.PUBLIC));
        raw.put("ext_open", new ActionWhitelist.Entry("eco give {ext:companion.health 1", true, Permissions.PUBLIC));
        raw.put("input_closed", new ActionWhitelist.Entry("eco give {input.amount} 1", true, Permissions.PUBLIC));
        raw.put("papi_closed", new ActionWhitelist.Entry("eco give {papi:vault_eco_balance} 1", true, Permissions.PUBLIC));
        raw.put("papi_open", new ActionWhitelist.Entry("eco give {papi:vault_eco_balance 1", true, Permissions.PUBLIC));
        raw.put("stat_closed", new ActionWhitelist.Entry("eco give {stat:deaths} 1", true, Permissions.PUBLIC));
        raw.put("stat_open", new ActionWhitelist.Entry("eco give {stat:deaths 1", true, Permissions.PUBLIC));
        raw.put("online_closed", new ActionWhitelist.Entry("eco give {online} 1", true, Permissions.PUBLIC));
        raw.put("online_open", new ActionWhitelist.Entry("eco give {online 1", true, Permissions.PUBLIC));
        raw.put("guiid_closed", new ActionWhitelist.Entry("eco give {gui.id} 1", true, Permissions.PUBLIC));
        raw.put("guiid_open", new ActionWhitelist.Entry("eco give {gui.id 1", true, Permissions.PUBLIC));
        raw.put("hello", new ActionWhitelist.Entry("tellraw %player% {\"text\":\"Hallo von MyGUI!\",\"color\":\"green\"}", true, Permissions.PUBLIC));
        raw.put("plain", new ActionWhitelist.Entry("spawn", false, null));
        ActionWhitelist whitelist = new ActionWhitelist();
        assertEquals(java.util.Set.of("row_closed", "row_open", "param_closed", "param_open",
                "ext_closed", "ext_open", "input_closed", "papi_closed", "papi_open",
                "stat_closed", "stat_open", "online_closed", "online_open",
                "guiid_closed", "guiid_open"), whitelist.replace(raw));
        assertTrue(whitelist.has("hello"), "the shipped tellraw template keeps its JSON braces");
        assertTrue(whitelist.has("plain"));

        var problems = server.reload(raw);
        assertTrue(problems.contains("actions: row_closed"), problems.toString());
        assertTrue(problems.contains("actions: param_open"), problems.toString());
        assertTrue(problems.contains("actions: ext_closed"), problems.toString());
        assertTrue(problems.contains("actions: papi_closed"), problems.toString());
        assertTrue(problems.contains("actions: stat_open"), problems.toString());
        assertTrue(problems.contains("actions: online_closed"), problems.toString());
        assertTrue(problems.contains("actions: guiid_open"), problems.toString());
        assertFalse(server.actions().has("row_closed"));
        assertFalse(server.actions().has("papi_closed"));
        assertTrue(server.actions().has("hello"));
    }

    @Test
    void accessModesAndRevokedRights() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        platform.perms.remove(Permissions.USE_ALL);
        assertFalse(server.mayOpen(MyGuiServerTest.P, "shop"));
        platform.perms.add(Permissions.USE_ALL);

        assertNull(server.setAccess(MyGuiServerTest.P, "shop", "permission", "shop.vip"));
        assertFalse(server.mayOpen(MyGuiServerTest.P, "shop"));
        platform.perms.add("shop.vip");
        assertTrue(server.mayOpen(MyGuiServerTest.P, "shop"));

        assertNull(server.setAccess(MyGuiServerTest.P, "shop", "admin", null));
        assertFalse(server.mayOpen(MyGuiServerTest.P, "shop"));
        platform.perms.add(Permissions.ADMIN);
        assertTrue(server.mayOpen(MyGuiServerTest.P, "shop"));
        platform.perms.remove(Permissions.ADMIN);

        assertNull(server.setAccess(MyGuiServerTest.P, "shop", "all", null));
        open();
        int mark = platform.sent.size();
        platform.perms.remove(Permissions.USE_ALL);
        click("shop", "buy");
        assertTrue(sentSince(mark).stream().anyMatch(e -> "mygui.error.no_permission".equals(e.str("key"))));
        assertEquals(Protocol.GUI_CLOSE, last().type());

        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals(java.util.List.of("warp spawn"), platform.asPlayer);
    }

    @Test
    void rolesFollowThePermissionTable() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), false));
        platform.perms.remove(Permissions.CREATOR);
        platform.perms.add(Permissions.MANAGE);
        receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(Protocol.EDITOR_LIST_RESULT, last().type());
        JsonObject access = new JsonObject();
        access.addProperty("gui", "shop");
        access.addProperty("mode", "admin");
        receive(Protocol.EDITOR_ACCESS, access);
        assertEquals(Protocol.KIND_ACCESS, last().str("kind"));
        JsonObject load = new JsonObject();
        load.addProperty("gui", "shop");
        receive(Protocol.EDITOR_LOAD, load);
        assertEquals(Protocol.EDITOR_REJECTED, last().type());
        assertNotNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), false));

        platform.perms.clear();
        platform.perms.add(Permissions.ADMIN);
        assertNotNull(save(buttonGui("other", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        assertFalse(server.versions().has("other"));
    }

    @Test
    void metaFileIsSeparateFromTheDesign() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        server.meta().save("shop", GuiAccess.parse("permission", "shop.vip"));
        GuiDefinition renamed = server.versions().latest("shop").orElseThrow();
        renamed.title = "Renamed";
        assertNull(save(renamed, true));
        assertEquals("shop.vip", server.meta().access("shop").permission());

        Files.writeString(dir.resolve("guis").resolve("shop.meta.json"), "{");
        var problems = server.reload(Map.of());
        assertTrue(problems.stream().anyMatch(p -> p.contains("shop.meta")));
        assertEquals(GuiAccess.Mode.ADMIN, server.meta().access("shop").mode());
        assertTrue(server.guis().has("shop"));

        Files.deleteIfExists(dir.resolve("guis").resolve("shop.meta.json"));
        server.reload(Map.of());
        assertEquals(GuiAccess.Mode.ALL, server.meta().access("shop").mode());

        server.meta().save("shop", GuiAccess.parse("admin", null));
        assertTrue(server.deleteGui(MyGuiServerTest.P, "shop"));
        assertFalse(Files.exists(dir.resolve("guis").resolve("shop.meta.json")));
        assertFalse(Files.exists(dir.resolve("versions").resolve("shop")));
    }

    @Test
    void setAccessRefusesABrokenAccessFile() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        Path file = dir.resolve("guis").resolve("shop.meta.json");
        Files.writeString(file, "{ nope");
        server.reload(Map.of());
        assertTrue(server.meta().isBroken("shop"));

        var result = server.setAccess(MyGuiServerTest.P, "shop", "all", null);
        assertNotNull(result);
        assertEquals("mygui.error.storage", result.key());
        assertEquals("{ nope", Files.readString(file), "the broken file is not overwritten");
        assertEquals(GuiAccess.Mode.ADMIN, server.meta().access("shop").mode());

        // Repaired and reloaded: setting the access works again.
        Files.writeString(file, "{\"schema\":1,\"open\":{\"mode\":\"admin\"}}");
        server.reload(Map.of());
        assertNull(server.setAccess(MyGuiServerTest.P, "shop", "all", null));
        assertEquals(GuiAccess.Mode.ALL, server.meta().access("shop").mode());
    }

    @Test
    void versionsStayDraftsUntilRelease() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null));
        gui.title = "One";
        assertNull(save(gui, true));
        gui.title = "Two";
        assertNull(save(gui, false));
        open();
        assertEquals("One", last().obj("gui").get("title").getAsString());
        assertNull(server.release(MyGuiServerTest.P, false, "shop", 2));
        open();
        assertEquals("Two", last().obj("gui").get("title").getAsString());

        assertNull(save(buttonGui("draft", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), false));
        platform.perms.add(Permissions.VERSIONS);
        assertEquals(OpenResult.NOT_RELEASED, server.openGui(MyGuiServerTest.P, "draft", true));
        platform.perms.remove(Permissions.VERSIONS);
        assertEquals(OpenResult.NOT_FOUND, server.openGui(MyGuiServerTest.P, "draft", true));

        assertNull(save(server.versions().latest("shop").orElseThrow(), false));
        assertEquals(2, server.versions().latestNumber("shop"));
    }

    @Test
    void oldVersionIsPreviewOnly() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_CONSOLE, "warp secret-token", Permissions.PUBLIC)), true));
        GuiDefinition next = server.versions().latest("shop").orElseThrow();
        next.title = "Next";
        assertNull(save(next, false));
        JsonObject view = new JsonObject();
        view.addProperty("gui", "shop");
        view.addProperty("version", 2);
        receive(Protocol.GUI_VIEW, view);
        assertEquals("mygui.error.no_permission", last().str("key"));

        platform.perms.add(Permissions.VERSIONS);
        receive(Protocol.GUI_VIEW, view);
        Envelope preview = last();
        assertTrue(preview.bool("preview"));
        assertFalse(preview.body().toString().contains("secret-token"));
        click("shop", "buy");
        assertEquals(0, platform.console.size());
    }

    @Test
    void releaseRechecksCommandsThatAreNotLive() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), false));
        platform.commandAccess.put("warp", CommandAccess.DENIED);
        var denied = server.release(MyGuiServerTest.P, false, "shop", 1);
        assertEquals("mygui.validation.command_no_permission", denied.issues().get(0).key());
        assertNull(server.release(null, true, "shop", 1));
        assertEquals(1, server.versions().releasedNumber("shop"));

        GuiDefinition broken = server.versions().get("shop", 1).orElseThrow();
        broken.elements.get(0).rect.w = 0;
        Files.writeString(dir.resolve("versions").resolve("shop").resolve("1.json"), GuiCodec.toPrettyJson(broken));
        var invalid = server.release(null, true, "shop", 1);
        assertEquals("mygui.error.validation_failed", invalid.key());
    }

    @Test
    void deleteProtectsTheReleasedVersionAndDropsHistoryWithTheGui() throws Exception {
        assertNull(save(buttonGui("shop", "a", command(ActionType.RUN_PLAYER, "warp one", null)), true));
        GuiDefinition second = server.versions().latest("shop").orElseThrow();
        second.title = "v2";
        assertNull(save(second, false));
        GuiDefinition third = server.versions().latest("shop").orElseThrow();
        third.title = "v3";
        assertNull(save(third, false));
        assertEquals("mygui.error.version_released", server.deleteVersions(MyGuiServerTest.P, "shop", java.util.List.of(1), false).key());
        assertNull(server.deleteVersions(MyGuiServerTest.P, "shop", java.util.List.of(), true));
        assertNotNull(server.versions().get("shop", 1));
        assertNotNull(server.versions().get("shop", 3));
        assertTrue(server.versions().get("shop", 2).isEmpty());

        third.title = "v4";
        assertNull(save(third, false));
        assertEquals(4, server.versions().latestNumber("shop"));
        assertTrue(server.deleteGui(MyGuiServerTest.P, "shop"));
        assertFalse(server.versions().has("shop"));
    }

    @Test
    void coreMutatorsRefuseAPlayerWithoutTheRight() throws Exception {
        platform.permsOf.put(OTHER, java.util.Set.of());
        platform.permsOf.put(CREATOR_ONLY, java.util.Set.of(Permissions.CREATOR));
        platform.permsOf.put(MANAGE_ONLY, java.util.Set.of(Permissions.MANAGE));
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        GuiDefinition draft = server.versions().latest("shop").orElseThrow();
        draft.title = "Two";
        assertNull(save(draft, false));
        draft.title = "Three";
        assertNull(save(draft, false));
        assertEquals(3, server.versions().versionCount("shop"));
        assertEquals(1, server.versions().releasedNumber("shop"));

        assertEquals("mygui.error.no_permission", server.setAccess(OTHER, "shop", "admin", null).key());
        assertEquals("mygui.error.no_permission", server.setAccess(CREATOR_ONLY, "shop", "admin", null).key(),
                "the access rule needs manage, creator alone is not enough");
        assertEquals(GuiAccess.Mode.ALL, server.meta().access("shop").mode());

        assertEquals("mygui.error.no_permission", server.release(OTHER, false, "shop", 2).key());
        assertEquals("mygui.error.no_permission", server.release(OTHER, true, "shop", 2).key(),
                "the console flag does not turn a player into the console");
        assertEquals("mygui.error.no_permission", server.release(MANAGE_ONLY, false, "shop", 2).key());
        assertEquals(1, server.versions().releasedNumber("shop"));

        assertEquals("mygui.error.no_permission", server.deleteVersions(OTHER, "shop", java.util.List.of(), true).key());
        assertEquals(3, server.versions().versionCount("shop"));

        assertEquals("mygui.error.no_permission", server.resetGui(OTHER, "shop").key());
        assertEquals(3, server.versions().versionCount("shop"));

        assertEquals("mygui.error.no_permission", server.removeGui(OTHER, "shop").key());
        assertFalse(server.deleteGui(OTHER, "shop"));
        assertTrue(server.guis().has("shop"));
        assertTrue(server.versions().has("shop"));

        assertNull(server.deleteVersions(MANAGE_ONLY, "shop", java.util.List.of(2), false));
        assertTrue(server.versions().get("shop", 2).isEmpty());

        assertNull(server.setAccess(null, "shop", "admin", null));
        assertEquals(GuiAccess.Mode.ADMIN, server.meta().access("shop").mode());
        assertTrue(server.deleteGui(null, "shop"));
        assertFalse(server.guis().has("shop"));
    }

    @Test
    void deleteFinishesCleanupAndRefreshWhenLookAndItemFilesAreBlocked() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        platform.items.addAll(java.util.Set.of("dirt", "stone"));
        assertNull(server.bindItem(null, true, "dirt", "shop"));
        assertNull(server.bindItem(null, true, "stone", "shop"));
        assertNull(server.setMenuKey(null, true, MenuKey.GUI, "shop", "r"));
        open();

        // A non-empty directory where the look file was, and where the dirt binding was.
        Path look = dir.resolve("look").resolve("shop.json");
        Files.createDirectory(look);
        Files.writeString(look.resolve("child"), "x");
        Path dirt = dir.resolve("items").resolve("dirt.json");
        Files.deleteIfExists(dirt);
        Files.createDirectory(dirt);
        Files.writeString(dirt.resolve("child"), "x");

        int mark = platform.sent.size();
        assertThrows(IOException.class, () -> server.deleteGui(MyGuiServerTest.P, "shop"));

        assertFalse(server.guis().has("shop"));
        assertFalse(server.versions().has("shop"));
        assertFalse(Files.exists(dir.resolve("guis").resolve("shop.json")));
        assertFalse(Files.exists(dir.resolve("versions").resolve("shop")));
        assertNull(server.menuKeys().get(MenuKey.GUI, "shop"));
        assertFalse(Files.exists(dir.resolve("keys").resolve("gui").resolve("shop.json")));
        // The blocked dirt clear keeps its binding; stone, cleared after it, is gone.
        assertEquals(java.util.List.of("dirt"), server.boundItems());
        assertFalse(Files.exists(dir.resolve("items").resolve("stone.json")));
        assertTrue(Files.isDirectory(look), "the blocked look file stays for the admin");

        var sent = sentSince(mark);
        assertTrue(sent.stream().anyMatch(e -> Protocol.GUI_CLOSE.equals(e.type())), "the open GUI is closed");
        Envelope sync = sent.stream().filter(e -> Protocol.KEYS_SYNC.equals(e.type())).findFirst().orElseThrow();
        assertEquals(0, sync.arr("binds").size(), "the key sync no longer lists the deleted GUI");
    }

    @Test
    void deleteKeepsTheAccessRuleWhenTheGuiFileIsBlocked() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        assertNull(server.setAccess(MyGuiServerTest.P, "shop", "admin", null));

        Path file = dir.resolve("guis").resolve("shop.json");
        Files.delete(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("child"), "x");

        assertThrows(IOException.class, () -> server.deleteGui(MyGuiServerTest.P, "shop"));
        assertTrue(server.guis().has("shop"));
        assertTrue(Files.isRegularFile(dir.resolve("guis").resolve("shop.meta.json")),
                "the access rule stays while the GUI file is blocked");
        assertEquals(GuiAccess.ADMIN, server.meta().access("shop"));

        var fresh = new io.zfzfg.mygui.server.storage.GuiMetaStore(dir.resolve("guis"),
                java.util.logging.Logger.getLogger("test"));
        fresh.loadAll();
        assertEquals(GuiAccess.ADMIN, fresh.access("shop"), "a restart still reads the access rule");

        Files.delete(file.resolve("child"));
        Files.delete(file);
        assertTrue(server.deleteGui(MyGuiServerTest.P, "shop"));
        assertFalse(server.guis().has("shop"));
        assertFalse(Files.exists(dir.resolve("guis").resolve("shop.meta.json")));
    }

    @Test
    void versionLimitDropsUnlabeledCopiesAndRefusesWhenEveryCopyIsLabeled() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null));
        assertNull(save(gui, true));
        for (int i = 1; i < Limits.MAX_VERSIONS_PER_GUI; i++) {
            gui.title = "t" + i;
            assertNull(save(gui, false, null));
        }
        assertEquals(Limits.MAX_VERSIONS_PER_GUI, server.versions().versionCount("shop"));
        gui.title = "dropped";
        assertNull(save(gui, false, null));
        assertEquals(Limits.MAX_VERSIONS_PER_GUI, server.versions().versionCount("shop"));
        assertNotNull(server.versions().releasedNumber("shop"));

        Envelope rejected = null;
        for (int i = 0; i < Limits.MAX_VERSIONS_PER_GUI + 5 && rejected == null; i++) {
            gui.title = "note" + i;
            rejected = save(gui, false, "keep");
        }
        assertNotNull(rejected);
        assertEquals("mygui.error.too_many_versions", rejected.str("key"));
        assertNotNull(server.versions().releasedNumber("shop"));
    }

    @Test
    void adoptExistingFilesAndIgnoreASecondLoad() throws Exception {
        server.guis().save(buttonGui("shop", "buy", new Action(ActionType.CLOSE, null)));
        server.reload(Map.of());
        assertEquals(1, server.versions().latestNumber("shop"));
        assertEquals(1, server.versions().releasedNumber("shop"));
        assertEquals(OpenResult.OK, server.openGui(MyGuiServerTest.P, "shop", true));

        GuiDefinition hand = server.guis().get("shop").orElseThrow();
        hand.title = "Hand";
        server.guis().save(hand);
        server.reload(Map.of());
        assertEquals(2, server.versions().latestNumber("shop"));
        assertEquals(VersionStore.HAND_MESSAGE, server.versions().meta("shop", 2).message);
        int latest = server.versions().latestNumber("shop");
        server.reload(Map.of());
        assertEquals(latest, server.versions().latestNumber("shop"));
    }

    @Test
    void reloadContinuesPastAnUnreadableStore() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null)), true));
        platform.items.add("stone");
        assertNull(server.bindItem(null, true, "stone", "shop"));
        assertNull(server.setMenuKey(null, true, MenuKey.GUI, "shop", "r"));

        // A hand edit after the last load: reload must pick it up and adopt it as a new version.
        GuiDefinition hand = server.guis().get("shop").orElseThrow();
        hand.title = "Hand";
        Files.writeString(dir.resolve("guis").resolve("shop.json"), GuiCodec.toPrettyJson(hand));

        // The items directory is replaced by a regular file, so listing it fails.
        Path itemsDir = dir.resolve("items");
        Files.move(itemsDir, dir.resolve("items-moved"));
        Files.writeString(itemsDir, "not a directory");

        int mark = platform.sent.size();
        var problems = server.reload(Map.of(
                "new_buy", new ActionWhitelist.Entry("eco take %player% 5", true, Permissions.PUBLIC, "Buy")));
        assertTrue(problems.stream().anyMatch(p -> p.contains("items")), "problems name the failed store: " + problems);
        assertEquals("Hand", server.guis().get("shop").orElseThrow().title);
        assertEquals(2, server.versions().latestNumber("shop"));
        assertEquals(VersionStore.HAND_MESSAGE, server.versions().meta("shop", 2).message);
        assertTrue(server.actions().names().contains("new_buy"), "the whitelist is still replaced");
        assertFalse(server.actions().names().contains("shop_buy"));
        assertEquals(java.util.List.of("stone"), server.boundItems(), "the failed store keeps its last-known bindings");
        assertTrue(sentSince(mark).stream().anyMatch(e -> Protocol.KEYS_SYNC.equals(e.type())),
                "the menu keys are still broadcast");
    }

    @Test
    void staleBaseVersionConflictsUnlessForced() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp spawn", null));
        gui.title = "A";
        assertNull(save(gui, true));
        gui.title = "B";
        assertNull(save(gui, false));
        gui.title = "C";
        Envelope stale = save(gui, false, null, 1, false);
        assertEquals("mygui.error.gui_changed", stale.str("key"));
        assertEquals("B", server.versions().get("shop", 2).orElseThrow().title);
        assertNull(save(gui, false, null, 1, true));
        assertEquals("C", server.versions().get("shop", 3).orElseThrow().title);
        assertEquals("B", server.versions().get("shop", 2).orElseThrow().title);
    }

    @Test
    void nullFieldsDoNotCrash() throws Exception {
        assertTrue(ActionWhitelist.build("spawn", "nope", null, null).isEmpty());
        assertTrue(ActionWhitelist.build("spawn", null, null, null).isEmpty());
        GuiDefinition gui = buttonGui("shop", "buy", new Action(ActionType.OPEN_GUI, null));
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        gui.elements.get(0).action.type = null;
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        receive(Protocol.EDITOR_LOAD, new JsonObject());
        assertEquals(Protocol.EDITOR_REJECTED, last().type());
        upload("{\"schema\":2}");
        assertEquals(Protocol.EDITOR_REJECTED, last().type());
    }

    @Test
    void refLessButtonsNameNothingInsteadOfNull() throws Exception {
        // A hand-written released GUI skips the validator, so a click can meet a null ref.
        // String.valueOf(null) used to report the literal "null" as the missing name.
        GuiDefinition gui = buttonGui("shop", "buy", new Action(ActionType.OPEN_GUI, null));
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals("mygui.error.gui_not_found", last().str("key"));
        assertEquals("", last().arr("args").get(0).getAsString());

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        gui.elements.get(0).action = new Action(ActionType.RUN_PLAYER, null);
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals("mygui.error.action_missing", last().str("key"));
        assertEquals("", last().arr("args").get(0).getAsString());

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        gui.elements.get(0).action = new Action(ActionType.CALL, null);
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals("mygui.error.call_missing", last().str("key"));
        assertEquals("", last().arr("args").get(0).getAsString());
    }

    @Test
    void namedMissingRefsStillNameTheRef() throws Exception {
        GuiDefinition gui = buttonGui("shop", "buy", new Action(ActionType.OPEN_GUI, "ghost"));
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals("mygui.error.gui_not_found", last().str("key"));
        assertEquals("ghost", last().arr("args").get(0).getAsString());

        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        gui.elements.get(0).action = new Action(ActionType.RUN_PLAYER, "ghost_template");
        server.guis().save(gui);
        server.openGui(MyGuiServerTest.P, "shop", false);
        click("shop", "buy");
        assertEquals("mygui.error.action_missing", last().str("key"));
        assertEquals("ghost_template", last().arr("args").get(0).getAsString());
    }

    @Test
    void editorListCallWarningNamesNothingInsteadOfNull() throws Exception {
        GuiDefinition gui = buttonGui("shop", "a", new Action(ActionType.CALL, null));
        Element named = new Element("b", ElementType.BUTTON, new Rect(4, 24, 40, 16));
        named.action = new Action(ActionType.CALL, "demo:gone");
        gui.elements.add(named);
        server.guis().save(gui);
        receive(Protocol.EDITOR_LIST, new JsonObject());
        JsonObject row = last().arr("guis").get(0).getAsJsonObject();
        java.util.Map<String, String> byElement = new java.util.HashMap<>();
        for (var warning : row.getAsJsonArray("warnings")) {
            JsonObject w = warning.getAsJsonObject();
            assertEquals("mygui.validation.call_missing", w.get("key").getAsString());
            byElement.put(w.get("element").getAsString(), w.getAsJsonArray("args").get(0).getAsString());
        }
        assertEquals("", byElement.get("a"));
        assertEquals("demo:gone", byElement.get("b"));
    }

    @Test
    void chainRunsInOrderAndChecksEveryLinkFirst() throws Exception {
        Action action = command(ActionType.RUN_PLAYER, "warp a", null);
        action.more = new java.util.ArrayList<>(java.util.List.of("/give b"));
        assertNull(save(buttonGui("shop", "buy", action), true));
        open();
        assertFalse(last().body().toString().contains("give"));
        click("shop", "buy");
        assertEquals(java.util.List.of("warp a", "give b"), platform.asPlayer);

        platform.commandAccess.put("give", CommandAccess.DENIED);
        clock.addAndGet(1_000);
        click("shop", "buy");
        assertEquals(2, platform.asPlayer.size());
    }

    @Test
    void addingToAKnownChainRechecksTheCreatorsRights() throws Exception {
        assertNull(save(buttonGui("shop", "buy", command(ActionType.RUN_PLAYER, "warp a", null)), true));
        platform.commandAccess.put("secret", CommandAccess.DENIED);
        GuiDefinition next = server.versions().latest("shop").orElseThrow();
        next.elements.get(0).action.more = new java.util.ArrayList<>(java.util.List.of("secret x"));
        assertEquals("mygui.validation.command_no_permission", issue(save(next, true)));
    }

    @Test
    void linkGoesThroughTheServerAndStaysOutOfTheView() throws Exception {
        Action bad = new Action(ActionType.OPEN_URL, null);
        bad.url = "file:///etc/passwd";
        assertEquals("mygui.validation.url", issue(save(buttonGui("shop", "buy", bad), true)));
        Action good = new Action(ActionType.OPEN_URL, null);
        good.url = "https://example.com/secret";
        assertNull(save(buttonGui("shop", "buy", good), true));
        open();
        assertFalse(last().body().toString().contains("example.com"));
        click("shop", "buy");
        assertEquals(Protocol.GUI_OPEN_URL, last().type());
        assertEquals(good.url, last().str("url"));
    }

    @Test
    void linkClickChecksItsOwnPermission() throws Exception {
        Action action = new Action(ActionType.OPEN_URL, null);
        action.url = "https://example.com/secret";
        action.permission = "shop.vip";
        action.whenDenied = "disabled";
        assertNull(save(buttonGui("shop", "buy", action), true));
        open();
        assertEquals(Boolean.TRUE, GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled,
                "whenDenied greys out the link button the player may not run");
        int mark = platform.sent.size();
        click("shop", "buy");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(sentSince(mark).stream().noneMatch(e -> Protocol.GUI_OPEN_URL.equals(e.type())));

        platform.perms.add("shop.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        server.openGui(MyGuiServerTest.P, "shop", false);
        assertNull(GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow().disabled);
        click("shop", "buy");
        assertEquals(Protocol.GUI_OPEN_URL, last().type());
        assertEquals(action.url, last().str("url"));
    }

    @Test
    void linkButtonHiddenWhenDenied() throws Exception {
        Action action = new Action(ActionType.OPEN_URL, null);
        action.url = "https://example.com/secret";
        action.permission = "shop.vip";
        action.whenDenied = "hidden";
        assertNull(save(buttonGui("shop", "buy", action), true));
        open();
        assertTrue(GuiCodec.fromTree(last().obj("gui")).find("buy").isEmpty(),
                "whenDenied hides the link button the player may not run");
        int mark = platform.sent.size();
        click("shop", "buy");
        assertTrue(sentSince(mark).stream().noneMatch(e -> Protocol.GUI_OPEN_URL.equals(e.type())));

        platform.perms.add("shop.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        server.openGui(MyGuiServerTest.P, "shop", false);
        assertTrue(GuiCodec.fromTree(last().obj("gui")).find("buy").isPresent());
        click("shop", "buy");
        assertEquals(Protocol.GUI_OPEN_URL, last().type());
        assertEquals(action.url, last().str("url"));
    }

    @Test
    void openGuiClickChecksItsOwnPermission() throws Exception {
        saveTarget();
        Action action = new Action(ActionType.OPEN_GUI, "other");
        action.permission = "shop.vip";
        action.whenDenied = "disabled";
        action.cooldown = 60;
        assertNull(save(buttonGui("shop", "buy", action), true));
        open();
        Element buy = GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow();
        assertEquals(Boolean.TRUE, buy.disabled,
                "whenDenied greys out the navigation button the player may not run");
        assertNull(buy.action.ref, "a player who may not run the button does not learn the target");
        int mark = platform.sent.size();
        click("shop", "buy");
        assertEquals("mygui.error.no_permission", last().str("key"));
        assertTrue(sentSince(mark).stream().noneMatch(e -> Protocol.GUI_OPEN.equals(e.type())));

        platform.perms.add("shop.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        server.openGui(MyGuiServerTest.P, "shop", false);
        Element granted = GuiCodec.fromTree(last().obj("gui")).find("buy").orElseThrow();
        assertNull(granted.disabled);
        assertEquals("other", granted.action.ref);
        click("shop", "buy");
        assertEquals(Protocol.GUI_OPEN, last().type());
        assertEquals("other", GuiCodec.fromTree(last().obj("gui")).id,
                "the denied click started no cooldown, so this click opens at once");
    }

    @Test
    void openGuiButtonHiddenWhenDenied() throws Exception {
        saveTarget();
        Action action = new Action(ActionType.OPEN_GUI, "other");
        action.permission = "shop.vip";
        action.whenDenied = "hidden";
        assertNull(save(buttonGui("shop", "buy", action), true));
        open();
        assertTrue(GuiCodec.fromTree(last().obj("gui")).find("buy").isEmpty(),
                "whenDenied hides the navigation button the player may not run");
        int mark = platform.sent.size();
        click("shop", "buy");
        assertTrue(sentSince(mark).stream().noneMatch(e -> Protocol.GUI_OPEN.equals(e.type())));

        platform.perms.add("shop.vip");
        clock.addAndGet(Limits.MIN_CLICK_GAP_MS);
        server.openGui(MyGuiServerTest.P, "shop", false);
        assertTrue(GuiCodec.fromTree(last().obj("gui")).find("buy").isPresent());
        click("shop", "buy");
        assertEquals(Protocol.GUI_OPEN, last().type());
        assertEquals("other", GuiCodec.fromTree(last().obj("gui")).id);
    }

    private void saveTarget() throws Exception {
        assertNull(save(buttonGui("other", "back", new Action(ActionType.CLOSE, null)), true));
    }

    private void hello() {
        JsonObject body = new JsonObject();
        body.addProperty("protocol", Protocol.VERSION);
        receive(Protocol.HELLO, body);
    }

    private void open() {
        assertEquals(OpenResult.OK, server.openGui(MyGuiServerTest.P, "shop", true));
    }

    private void click(String gui, String element) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        body.addProperty("element", element);
        receive(Protocol.GUI_CLICK, body);
    }

    private void receive(String type, JsonObject body) {
        server.onPayload(MyGuiServerTest.P, EnvelopeCodec.encode(new Envelope(Protocol.VERSION, type, "r", body)));
    }

    private Envelope last() throws Exception {
        return EnvelopeCodec.decode(platform.sent.get(platform.sent.size() - 1), Limits.MAX_CLIENTBOUND_PACKET);
    }

    private java.util.List<Envelope> sentSince(int from) throws Exception {
        java.util.List<Envelope> out = new java.util.ArrayList<>();
        for (int i = from; i < platform.sent.size(); i++)
            out.add(EnvelopeCodec.decode(platform.sent.get(i), Limits.MAX_CLIENTBOUND_PACKET));
        return out;
    }

    /** @return null when the server accepted the save, otherwise the rejection */
    private Envelope save(GuiDefinition gui, boolean release) throws Exception {
        return save(gui, release, null, server.versions().latestNumber(gui.id), false);
    }

    private Envelope save(GuiDefinition gui, boolean release, String message) throws Exception {
        return save(gui, release, message, server.versions().latestNumber(gui.id), false);
    }

    private Envelope save(GuiDefinition gui, boolean release, String message, int base, boolean force) throws Exception {
        clock.addAndGet(1_000);
        byte[] data = GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8);
        String upload = "u" + (++uploads);
        for (JsonObject chunk : Chunks.split(upload, data)) receive(Protocol.EDITOR_CHUNK, chunk);
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", upload);
        commit.addProperty("kind", Protocol.KIND_GUI);
        commit.addProperty("sha256", Chunks.sha256(data));
        commit.addProperty("release", release);
        commit.addProperty("baseVersion", base);
        commit.addProperty("force", force);
        if (message != null) commit.addProperty("message", message);
        receive(Protocol.EDITOR_COMMIT, commit);
        Envelope reply = last();
        return Protocol.EDITOR_REJECTED.equals(reply.type()) ? reply : null;
    }

    private void upload(String json) {
        clock.addAndGet(1_000);
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        String upload = "u" + (++uploads);
        for (JsonObject chunk : Chunks.split(upload, data)) receive(Protocol.EDITOR_CHUNK, chunk);
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", upload);
        commit.addProperty("kind", Protocol.KIND_GUI);
        commit.addProperty("sha256", Chunks.sha256(data));
        receive(Protocol.EDITOR_COMMIT, commit);
    }

    private static String issue(Envelope rejected) {
        assertNotNull(rejected);
        return rejected.arr("issues").get(0).getAsJsonObject().get("key").getAsString();
    }

    private static GuiDefinition buttonGui(String id, String element, Action action) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.size = new GuiDefinition.Size(80, 80);
        Element button = new Element(element, ElementType.BUTTON, new Rect(4, 4, 40, 16));
        button.action = action;
        gui.elements.add(button);
        return gui;
    }

    private static void addButton(GuiDefinition gui, String id, Action action) {
        Element button = new Element(id, ElementType.BUTTON, new Rect(4, 4 + gui.elements.size() * 20, 40, 16));
        button.action = action;
        gui.elements.add(button);
    }

    private static Action command(ActionType type, String command, String permission) {
        Action action = new Action(type, null);
        action.command = command;
        action.permission = permission;
        return action;
    }
}
