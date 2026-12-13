package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.server.CommandAccess;
import io.zfzfg.mygui.server.MyGuiServer;
import io.zfzfg.mygui.server.Permissions;
import io.zfzfg.mygui.server.PlatformBridge;
import io.zfzfg.mygui.server.storage.VersionStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /mygui open} for another player and {@code /mygui versions} must answer
 * {@code no_permission} before they look the GUI up, or the reply tells an
 * unauthorized sender which ids exist (drafts included). {@code /mygui view}
 * must not repeat the no-mod line the core already sent. {@code /mygui reset}
 * by alias must clear the data stored under the real GUI id, by plain id as
 * before, and an unknown id must still clear a stale key. {@code /mygui dev}
 * by alias must install {@code dev/<real-id>.json}, by plain id as before, and
 * an uninstalled id that only exists as a dev file name must install through
 * the raw fallback. A scalar {@code papi.allow},
 * and a non-empty list with no usable entry, must deny every placeholder instead of
 * reading as the allow-all empty list. A scalar {@code providers.skip-install} must
 * count as that one plugin instead of reading as no names, and a non-string entry
 * in scalar or list form must warn instead of becoming a plugin name. A non-string
 * {@code server-name} must fall back to empty with a warning instead of being
 * stringified into the name shown to players, and a non-boolean
 * {@code keys.allow-player-binds} (a quoted {@code 'true'} included) must fall back
 * to false with a warning instead of silently staying off. A non-string
 * {@code actions.yml} template field ({@code command}, {@code as}, {@code permission}
 * or {@code description}) must skip the whole entry and report it, instead of
 * Bukkit's {@code getString} stringifying the value into an accepted template.
 * A cached PlaceholderAPI value is fresh only for forward time below 1500 ms;
 * a clock that went back must expire it at once, so the bulk cleanup can run.
 * A bare {@code /mygui close} from the console must answer the usage text instead of
 * silence, while player self-close and admin {@code close <player>} stay unchanged.
 * Tab completion must offer only the subcommands the sender may run, and the
 * {@code versions delete} tokens and version numbers only to a creator or manager.
 */
class MyGuiCommandTest {
    @TempDir
    Path dir;

    private final Map<UUID, Set<String>> permsOf = new ConcurrentHashMap<>();
    private final Map<UUID, Player> playersById = new ConcurrentHashMap<>();
    private final Map<UUID, List<String>> chatOf = new ConcurrentHashMap<>();
    private final List<String> consoleChat = new ArrayList<>();
    /** Players the fake Bukkit server reports as online. Static because the singleton server outlives one test instance. */
    private static final Map<UUID, Player> ONLINE = new ConcurrentHashMap<>();
    private static boolean fakeServerInstalled;
    private MyGuiServer core;
    private MyGuiCommand command;

    @BeforeEach
    void setUp() throws Exception {
        Messages messages = messages();
        FakeBridge bridge = new FakeBridge(messages);
        core = new MyGuiServer(bridge, dir, "test");
        core.reload(Map.of());
        GuiDefinition draft = new GuiDefinition();
        draft.id = "draft";
        draft.title = "Draft";
        assertEquals(VersionStore.Status.SAVED,
                core.versions().save(draft, "draft", null, "tester", false, null, g -> {}).status());

        MyGuiPlugin plugin = allocate(MyGuiPlugin.class);
        setField(MyGuiPlugin.class, plugin, "core", core);
        setField(MyGuiPlugin.class, plugin, "messages", messages);
        command = new MyGuiCommand(plugin);
    }

    @Test
    void openForOtherWithoutAdminAnswersNoPermissionForDraftAndMissingAlike() {
        Player sender = player("NoAdmin");
        command.onCommand(sender, null, "mygui", new String[]{"open", "draft", "Target"});
        List<String> forDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"open", "missing", "Target"});
        List<String> forMissing = chat(sender);

        assertEquals(1, forDraft.size());
        assertTrue(forDraft.get(0).contains("don't have permission"), forDraft.toString());
        assertEquals(forDraft, forMissing, "a missing id must look exactly like an existing draft");
    }

    @Test
    void openForOtherWithAdminStillReportsMissingGui() {
        Player sender = player("Admin", Permissions.ADMIN);
        command.onCommand(sender, null, "mygui", new String[]{"open", "missing", "Target"});

        List<String> chat = chat(sender);
        assertEquals(1, chat.size());
        assertTrue(chat.get(0).contains("no GUI called \"missing\""), chat.toString());
    }

    @Test
    void versionsWithoutRightsAnswersNoPermissionForDraftAndMissingAlike() {
        Player sender = player("Plain");
        command.onCommand(sender, null, "mygui", new String[]{"versions", "draft"});
        List<String> listDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"versions", "missing"});
        List<String> listMissing = chat(sender);

        command.onCommand(sender, null, "mygui", new String[]{"versions", "draft", "delete", "old"});
        List<String> deleteDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"versions", "missing", "delete", "old"});
        List<String> deleteMissing = chat(sender);

        for (List<String> reply : List.of(listDraft, deleteDraft)) {
            assertEquals(1, reply.size());
            assertTrue(reply.get(0).contains("don't have permission"), reply.toString());
        }
        assertEquals(listDraft, listMissing, "a missing id must look exactly like an existing draft");
        assertEquals(deleteDraft, deleteMissing, "a missing id must look exactly like an existing draft");
    }

    @Test
    void versionsWithRightsStillReportsMissingGuiAndListsDraft() {
        Player viewer = player("Viewer", Permissions.VERSIONS);
        command.onCommand(viewer, null, "mygui", new String[]{"versions", "missing"});
        List<String> missing = chat(viewer);
        assertEquals(1, missing.size());
        assertTrue(missing.get(0).contains("no GUI called \"missing\""), missing.toString());

        command.onCommand(viewer, null, "mygui", new String[]{"versions", "draft"});
        List<String> listed = chat(viewer);
        assertTrue(listed.stream().anyMatch(line -> line.contains("Versions of draft")), listed.toString());
        assertTrue(listed.stream().anyMatch(line -> line.contains("v1")), listed.toString());

        Player manager = player("Manager", Permissions.MANAGE);
        command.onCommand(manager, null, "mygui", new String[]{"versions", "missing", "delete", "old"});
        List<String> deleteMissing = chat(manager);
        assertEquals(1, deleteMissing.size());
        assertTrue(deleteMissing.get(0).contains("no GUI called \"missing\""), deleteMissing.toString());
    }

    @Test
    void tabCompletionMirrorsSubcommandRightsForSinglePermissionSenders() {
        assertEquals(List.of("open", "close", "keys"),
                complete(player("TabPlain"), ""), "no rights still allows self open, close and keys");
        assertEquals(List.of("open", "edit", "list", "close", "info", "versions", "release", "alias", "keys"),
                complete(player("TabCreator", Permissions.CREATOR), ""));
        assertEquals(List.of("open", "edit", "list", "close", "info", "access", "versions", "dev", "bind", "clear", "key", "keys"),
                complete(player("TabManager", Permissions.MANAGE), ""));
        List<String> adminOnly = complete(player("TabAdmin", Permissions.ADMIN), "");
        assertEquals(List.of("open", "list", "close", "reset", "reload", "info", "keys"), adminOnly,
                "an admin may list and info, but edit needs creator or manage");
        assertFalse(adminOnly.contains("edit"), adminOnly.toString());
        assertEquals(List.of("open", "close", "versions", "view", "keys"),
                complete(player("TabViewer", Permissions.VERSIONS), ""));
        assertEquals(List.of("open", "close", "look", "keys"),
                complete(player("TabCustomizer", Permissions.CUSTOMIZE), ""));
    }

    @Test
    void versionsDeleteCompletionNeedsCreatorOrManage() {
        Player viewer = player("TabVersionsOnly", Permissions.VERSIONS);
        assertEquals(List.of(), complete(viewer, "versions", "draft", ""),
                "the versions right alone must not offer delete");
        assertEquals(List.of(), complete(viewer, "versions", "draft", "delete", ""),
                "the versions right alone must not offer old or version numbers for delete");

        Player creator = player("TabCreatorDelete", Permissions.CREATOR);
        assertEquals(List.of("delete"), complete(creator, "versions", "draft", ""));
        assertEquals(List.of("old", "1"), complete(creator, "versions", "draft", "delete", ""));

        Player manager = player("TabManagerDelete", Permissions.MANAGE);
        assertEquals(List.of("delete"), complete(manager, "versions", "draft", ""));
        assertEquals(List.of("old", "1"), complete(manager, "versions", "draft", "delete", ""));

        assertEquals(List.of(), complete(player("TabAdminDelete", Permissions.ADMIN), "versions", "draft", ""),
                "admin alone has neither the versions right nor creator or manage");
        assertEquals(List.of(), complete(player("TabPlainDelete"), "versions", "draft", "delete", ""));
    }

    private List<String> complete(Player sender, String... args) {
        return command.onTabComplete(sender, null, "mygui", args);
    }

    @Test
    void resetByAliasClearsRealGuiDataAndPlainIdStillWorks() throws Exception {
        installFakeServer();
        ONLINE.clear();
        Player admin = player("ResetAdmin", Permissions.ADMIN);
        Player target = player("ResetTarget");
        ONLINE.put(target.getUniqueId(), target);
        assertNull(core.assignAlias(null, true, "draft", "draftalias"));
        assertEquals("draft", core.resolveGuiId("draftalias"));

        core.playerData().set(target.getUniqueId(), "draft", "buy", "style.color", "#FF112233");
        command.onCommand(admin, null, "mygui", new String[]{"reset", "ResetTarget", "DraftAlias"});
        assertTrue(core.playerData().forGui(target.getUniqueId(), "draft").isEmpty(),
                "reset by alias must clear the data stored under the real GUI id");
        List<String> reply = chat(admin);
        assertTrue(reply.stream().anyMatch(line -> line.contains("Reset the custom settings of ResetTarget")),
                reply.toString());

        core.playerData().set(target.getUniqueId(), "draft", "buy", "style.color", "#FF112233");
        command.onCommand(admin, null, "mygui", new String[]{"reset", "ResetTarget", "draft"});
        assertTrue(core.playerData().forGui(target.getUniqueId(), "draft").isEmpty(),
                "reset by plain id keeps working as before");

        core.playerData().set(target.getUniqueId(), "ghostgui", "buy", "style.color", "#FF112233");
        command.onCommand(admin, null, "mygui", new String[]{"reset", "ResetTarget", "ghostgui"});
        assertTrue(core.playerData().forGui(target.getUniqueId(), "ghostgui").isEmpty(),
                "an unknown id keeps clearing its stale key instead of reporting the GUI as missing");
    }

    @Test
    void devByAliasInstallsRealGuiFileAndPlainAndUninstalledIdsKeepWorking() throws Exception {
        var ext = core.api().register("Demo", "demo");
        var installed = ext.installGui(panelJson("demo-panel", "Panel"), "1.0");
        assertEquals("INSTALLED", installed.status().name(), installed.problems().toString());
        assertNull(core.assignAlias(null, true, "demo-panel", "panelalias"));
        assertEquals("demo-panel", core.resolveGuiId("panelalias"));

        Files.createDirectories(dir.resolve("dev"));
        Files.writeString(dir.resolve("dev/demo-panel.json"), panelJson("demo-panel", "DevPanel"));

        Player manager = player("DevManager", Permissions.MANAGE);
        command.onCommand(manager, null, "mygui", new String[]{"dev", "PanelAlias"});
        List<String> byAlias = chat(manager);
        assertTrue(byAlias.stream().anyMatch(line -> line.contains("UPDATED")), byAlias.toString());
        assertEquals("DevPanel", core.guis().get("demo-panel").orElseThrow().title,
                "dev by alias must install dev/<real-id>.json for the aliased GUI");

        Files.writeString(dir.resolve("dev/demo-panel.json"), panelJson("demo-panel", "PlainPanel"));
        command.onCommand(manager, null, "mygui", new String[]{"dev", "demo-panel"});
        List<String> byId = chat(manager);
        assertTrue(byId.stream().anyMatch(line -> line.contains("UPDATED")), byId.toString());
        assertEquals("PlainPanel", core.guis().get("demo-panel").orElseThrow().title,
                "dev by plain id keeps working as before");

        Files.writeString(dir.resolve("dev/demo-extra.json"), panelJson("demo-extra", "Extra"));
        assertNull(core.resolveGuiId("demo-extra"), "the extra GUI is neither installed nor aliased");
        command.onCommand(manager, null, "mygui", new String[]{"dev", "Demo-Extra"});
        List<String> extra = chat(manager);
        assertTrue(extra.stream().anyMatch(line -> line.contains("INSTALLED")), extra.toString());
        assertEquals("Extra", core.guis().get("demo-extra").orElseThrow().title,
                "an uninstalled id that only exists as a dev file name installs through the raw fallback");
    }

    private static String panelJson(String id, String title) {
        return "{\"schema\":9,\"id\":\"" + id + "\",\"title\":\"" + title + "\",\"size\":{\"w\":200,\"h\":150},"
                + "\"elements\":[{\"id\":\"header\",\"type\":\"label\",\"text\":\"x\",\"rect\":{\"x\":0,\"y\":0,\"w\":100,\"h\":10}}]}";
    }

    @Test
    void bareCloseAnswersUsageFromConsoleAndPlayerPathsStayUnchanged() throws Exception {
        CommandSender console = consoleSender();
        command.onCommand(console, null, "mygui", new String[]{"close"});
        assertEquals(1, consoleChat.size(), consoleChat.toString());
        assertTrue(consoleChat.get(0).contains("/mygui open") && consoleChat.get(0).contains("close"),
                consoleChat.toString());

        Player self = player("SelfClose");
        command.onCommand(self, null, "mygui", new String[]{"close"});
        assertTrue(chat(self).isEmpty(), "player self-close keeps working without a usage line");

        installFakeServer();
        ONLINE.clear();
        Player target = player("CloseTarget");
        ONLINE.put(target.getUniqueId(), target);
        Player admin = player("CloseAdmin", Permissions.ADMIN);
        command.onCommand(admin, null, "mygui", new String[]{"close", "CloseTarget"});
        assertTrue(chat(admin).isEmpty(),
                "admin close <player> keeps working without a usage or not-found line");

        Player plain = player("ClosePlain");
        command.onCommand(plain, null, "mygui", new String[]{"close", "CloseTarget"});
        List<String> denied = chat(plain);
        assertEquals(1, denied.size());
        assertTrue(denied.get(0).contains("don't have permission"), denied.toString());
    }

    @Test
    void viewWithoutModSendsNoModOnce() {
        Player sender = player("Viewer", Permissions.VERSIONS);
        core.onJoin(sender.getUniqueId());
        command.onCommand(sender, null, "mygui", new String[]{"view", "draft"});

        List<String> chat = chat(sender);
        assertEquals(1, chat.size(), "the core and the command must not both send the no-mod line");
        assertTrue(chat.get(0).contains("needs the MyGUI mod"), chat.toString());
    }

    @Test
    void scalarPapiAllowDeniesAllAndWarns() throws Exception {
        List<String> warnings = new ArrayList<>();
        MyGuiPlugin plugin = pluginWithPapi("papi:\n  allow: vault_eco_balance\n", warnings);

        assertFalse(plugin.isPapiAllowed("vault_eco_balance"), "the scalar value itself must not become an allow-all");
        assertFalse(plugin.isPapiAllowed("player_ping"));
        assertEquals(List.of(), plugin.allowedPapi(), "no fake entry may leak into the list sent to clients");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("papi.allow"), warnings.toString());

        List<String> starWarnings = new ArrayList<>();
        MyGuiPlugin starScalar = pluginWithPapi("papi:\n  allow: '*'\n", starWarnings);
        assertFalse(starScalar.isPapiAllowed("vault_eco_balance"), "a non-list value denies all, also a scalar star");
        assertEquals(1, starWarnings.size(), starWarnings.toString());
        assertTrue(starWarnings.get(0).contains("papi.allow"), starWarnings.toString());
    }

    @Test
    void listPapiAllowOnlyAllowsListedIdentifiers() throws Exception {
        List<String> warnings = new ArrayList<>();
        MyGuiPlugin plugin = pluginWithPapi("papi:\n  allow:\n    - Vault_Eco_Balance\n    - player_ping\n", warnings);

        assertTrue(plugin.isPapiAllowed("vault_eco_balance"));
        assertTrue(plugin.isPapiAllowed("VAULT_ECO_BALANCE"));
        assertTrue(plugin.isPapiAllowed("player_ping"));
        assertFalse(plugin.isPapiAllowed("other_placeholder"));
        assertEquals(List.of("vault_eco_balance", "player_ping"), plugin.allowedPapi());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void listPapiAllowWithoutUsableEntryDeniesAllAndWarns() throws Exception {
        for (String yaml : List.of(
                "papi:\n  allow: [123]\n",
                "papi:\n  allow:\n    - ''\n",
                "papi:\n  allow:\n    - '  '\n",
                "papi:\n  allow: [123, '', true]\n")) {
            List<String> warnings = new ArrayList<>();
            MyGuiPlugin plugin = pluginWithPapi(yaml, warnings);

            assertFalse(plugin.isPapiAllowed("vault_eco_balance"), yaml);
            assertFalse(plugin.isPapiAllowed("player_ping"), yaml);
            assertEquals(List.of(), plugin.allowedPapi(), yaml);
            assertEquals(1, warnings.size(), yaml + warnings);
            assertTrue(warnings.get(0).contains("papi.allow"), yaml + warnings);
        }
    }

    @Test
    void mixedListPapiAllowKeepsStringEntries() throws Exception {
        List<String> warnings = new ArrayList<>();
        MyGuiPlugin plugin = pluginWithPapi(
                "papi:\n  allow:\n    - 123\n    - Vault_Eco_Balance\n    - ''\n    - player_ping\n", warnings);

        assertTrue(plugin.isPapiAllowed("vault_eco_balance"));
        assertTrue(plugin.isPapiAllowed("player_ping"));
        assertFalse(plugin.isPapiAllowed("other_placeholder"));
        assertEquals(List.of("vault_eco_balance", "player_ping"), plugin.allowedPapi());
        assertTrue(warnings.isEmpty(), warnings.toString());

        List<String> starWarnings = new ArrayList<>();
        MyGuiPlugin starMixed = pluginWithPapi("papi:\n  allow: [123, '*']\n", starWarnings);
        assertTrue(starMixed.isPapiAllowed("vault_eco_balance"), "a usable star entry keeps allowing all");
        assertTrue(starWarnings.isEmpty(), starWarnings.toString());
    }

    @Test
    void emptyUnsetAndStarPapiAllowKeepAllowingAll() throws Exception {
        for (String yaml : List.of(
                "papi:\n  allow: []\n",
                "server-name: test\n",
                "papi:\n  allow:\n    - '*'\n")) {
            List<String> warnings = new ArrayList<>();
            MyGuiPlugin plugin = pluginWithPapi(yaml, warnings);
            assertTrue(plugin.isPapiAllowed("vault_eco_balance"), yaml);
            assertTrue(plugin.isPapiAllowed("anything_else"), yaml);
            assertTrue(warnings.isEmpty(), yaml + warnings);
        }
    }

    @Test
    void papiCacheIsFreshOnlyBelow1500MsOfForwardTime() {
        long storedAt = 1_000_000L;

        assertTrue(MyGuiPlugin.papiFresh(storedAt, storedAt), "fresh at the time it was stored");
        assertTrue(MyGuiPlugin.papiFresh(storedAt, storedAt + 1499), "fresh just below the cache time");
        assertFalse(MyGuiPlugin.papiFresh(storedAt, storedAt + 1500), "expired at the cache time");
        assertFalse(MyGuiPlugin.papiFresh(storedAt, storedAt + 1501), "expired past the cache time");
        assertFalse(MyGuiPlugin.papiFresh(storedAt, storedAt - 1), "a step backwards is not fresh time");
        assertFalse(MyGuiPlugin.papiFresh(storedAt, 0L), "a step back to zero expires the entry at once");

        assertFalse(MyGuiPlugin.papiExpired(storedAt, storedAt + 1499));
        assertTrue(MyGuiPlugin.papiExpired(storedAt, storedAt + 1500));
        assertTrue(MyGuiPlugin.papiExpired(storedAt, storedAt - 1), "the bulk cleanup drops a backwards-stepped entry");
    }

    @Test
    void resolvePapiServesFreshEntryAndExpiresForwardAndBackwards() throws Exception {
        installFakeServer();
        ONLINE.clear();
        MyGuiPlugin plugin = pluginWithPapiCache();
        Map<String, MyGuiPlugin.PapiCacheEntry> cache = papiCacheOf(plugin);
        Player papiPlayer = player("PapiPlayer");
        UUID id = papiPlayer.getUniqueId();
        String key = id + ":vault_eco_balance";
        long now = System.currentTimeMillis();

        cache.put(key, new MyGuiPlugin.PapiCacheEntry("42", now));
        assertEquals("42", plugin.resolvePapi(id, "vault_eco_balance"), "a fresh entry is served as before");

        cache.put(key, new MyGuiPlugin.PapiCacheEntry("42", now - 60_000));
        assertEquals("", plugin.resolvePapi(id, "vault_eco_balance"),
                "past the cache time the value is resolved again instead of served stale (offline player resolves to empty)");

        cache.put(key, new MyGuiPlugin.PapiCacheEntry("42", now + 3_600_000));
        assertEquals("", plugin.resolvePapi(id, "vault_eco_balance"),
                "a clock that went back expires the entry at once instead of serving it until the clock catches up");
    }

    @Test
    void papiBulkCleanupDropsBackwardsAndForwardExpiredEntries() throws Exception {
        installFakeServer();
        ONLINE.clear();
        MyGuiPlugin plugin = pluginWithPapiCache();
        Map<String, MyGuiPlugin.PapiCacheEntry> cache = papiCacheOf(plugin);
        Player papiPlayer = player("PapiPlayer");
        UUID id = papiPlayer.getUniqueId();
        ONLINE.put(id, papiPlayer);

        long now = System.currentTimeMillis();
        cache.put(id + ":old", new MyGuiPlugin.PapiCacheEntry("old", now - 60_000));
        for (int i = 0; i < 2000; i++) {
            cache.put(id + ":future" + i, new MyGuiPlugin.PapiCacheEntry("stale", now + 3_600_000));
        }
        cache.put(id + ":fresh", new MyGuiPlugin.PapiCacheEntry("7", System.currentTimeMillis()));

        assertEquals("", plugin.resolvePapi(id, "new_placeholder"), "PlaceholderAPI is absent in tests, so a new resolution is empty");
        assertFalse(cache.containsKey(id + ":old"), "a forward-expired entry is dropped in bulk");
        assertFalse(cache.containsKey(id + ":future0"), "a backwards-stepped entry is dropped in bulk so the cleanup can run again");
        assertFalse(cache.containsKey(id + ":future1999"), "a backwards-stepped entry is dropped in bulk so the cleanup can run again");
        assertTrue(cache.containsKey(id + ":fresh"), "a fresh entry survives the bulk cleanup");
        assertTrue(cache.containsKey(id + ":new_placeholder"), "the just-resolved entry is cached as before");
        assertEquals(2, cache.size(), cache.keySet().toString());
    }

    @Test
    void scalarSkipInstallCountsAsOnePlugin() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals(List.of("MyPlugin"),
                MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install: MyPlugin\n"), logger),
                "a scalar must skip that one plugin, not read as no names");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void emptyUnsetAndListSkipInstallKeepWorkingAsBefore() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals(List.of(), MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install: []\n"), logger));
        assertEquals(List.of(), MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install: ''\n"), logger));
        assertEquals(List.of(), MyGuiPlugin.parseSkipInstall(config("server-name: test\n"), logger));
        assertEquals(List.of("Demo", "Other"),
                MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install:\n    - Demo\n    - Other\n"), logger));
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void wrongTypeSkipInstallSkipsNothingAndWarns() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals(List.of(), MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install: 123\n"), logger));
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("providers.skip-install"), warnings.toString());
    }

    @Test
    void nonStringListSkipInstallSkipsNothingAndWarns() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals(List.of(),
                MyGuiPlugin.parseSkipInstall(config("providers:\n  skip-install: [123, true]\n"), logger),
                "a non-string list entry must not become a plugin name");
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.stream().allMatch(warning -> warning.contains("providers.skip-install")), warnings.toString());
    }

    @Test
    void mixedListSkipInstallKeepsStringEntriesAndWarnsForNonStrings() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals(List.of("Demo", "Other"),
                MyGuiPlugin.parseSkipInstall(config(
                        "providers:\n  skip-install:\n    - 123\n    - Demo\n    - true\n    - Other\n"), logger));
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.stream().allMatch(warning -> warning.contains("providers.skip-install")), warnings.toString());
    }

    @Test
    void stringServerNameKeepsWorkingAsBefore() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertEquals("My Server", MyGuiPlugin.parseServerName(config("server-name: My Server\n"), logger));
        assertEquals("123", MyGuiPlugin.parseServerName(config("server-name: '123'\n"), logger),
                "a quoted number is a string and stays one");
        assertEquals("", MyGuiPlugin.parseServerName(config("server-name: ''\n"), logger));
        assertEquals("", MyGuiPlugin.parseServerName(config("keys:\n  allow-player-binds: true\n"), logger),
                "a missing value stays empty");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void nonStringServerNameFallsBackToEmptyAndWarns() {
        for (String yaml : List.of(
                "server-name: 123\n",
                "server-name: 1.5\n",
                "server-name: true\n",
                "server-name: [My, Server]\n",
                "server-name:\n  nested: x\n")) {
            List<String> warnings = new ArrayList<>();

            assertEquals("", MyGuiPlugin.parseServerName(config(yaml), collectingLogger(warnings)), yaml);
            assertEquals(1, warnings.size(), yaml + warnings);
            assertTrue(warnings.get(0).contains("server-name"), yaml + warnings);
        }
    }

    @Test
    void booleanPlayerBindsKeepWorkingAsBefore() {
        List<String> warnings = new ArrayList<>();
        Logger logger = collectingLogger(warnings);

        assertTrue(MyGuiPlugin.parsePlayerBinds(config("keys:\n  allow-player-binds: true\n"), logger));
        assertFalse(MyGuiPlugin.parsePlayerBinds(config("keys:\n  allow-player-binds: false\n"), logger));
        assertFalse(MyGuiPlugin.parsePlayerBinds(config("server-name: test\n"), logger),
                "a missing value stays false");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void nonBooleanPlayerBindsFallsBackToFalseAndWarns() {
        for (String yaml : List.of(
                "keys:\n  allow-player-binds: 'true'\n",
                "keys:\n  allow-player-binds: 'false'\n",
                "keys:\n  allow-player-binds: 1\n",
                "keys:\n  allow-player-binds: 0\n",
                "keys:\n  allow-player-binds: [true]\n")) {
            List<String> warnings = new ArrayList<>();

            assertFalse(MyGuiPlugin.parsePlayerBinds(config(yaml), collectingLogger(warnings)), yaml);
            assertEquals(1, warnings.size(), yaml + warnings);
            assertTrue(warnings.get(0).contains("keys.allow-player-binds"), yaml + warnings);
        }
    }

    @Test
    void stringActionsKeepWorkingAsBefore() {
        var parsed = MyGuiPlugin.parseActions(config("""
                good:
                  command: "eco give %player% 1"
                  as: console
                  permission: mygui.public
                  description: "Give money"
                quoted:
                  command: "42"
                  as: player
                  permission: "123"
                  description: "42"
                minimal:
                  command: "spawn"
                  as: player
                """));

        assertEquals(List.of(), parsed.problems());
        assertEquals(Set.of("good", "quoted", "minimal"), parsed.entries().keySet());
        var good = parsed.entries().get("good");
        assertEquals("eco give %player% 1", good.command());
        assertTrue(good.asConsole());
        assertEquals("mygui.public", good.permission());
        assertEquals("Give money", good.description());
        var quoted = parsed.entries().get("quoted");
        assertEquals("42", quoted.command(), "a quoted number is a string and stays one");
        assertFalse(quoted.asConsole());
        assertEquals("123", quoted.permission(), "a quoted number is a string and stays one");
        assertEquals("42", quoted.description(), "a quoted number is a string and stays one");
        var minimal = parsed.entries().get("minimal");
        assertEquals("spawn", minimal.command());
        assertFalse(minimal.asConsole());
        assertEquals(null, minimal.permission());
        assertEquals(null, minimal.description());
    }

    @Test
    void nonStringActionFieldSkipsEntryAndReportsIt() {
        String good = "good:\n  command: \"spawn\"\n  as: player\n";
        for (String badFields : List.of(
                "  command: 42\n  as: player\n",
                "  command: [eco, give]\n  as: player\n",
                "  command:\n    nested: x\n  as: player\n",
                "  command: \"spawn\"\n  as: 123\n",
                "  command: \"spawn\"\n  as: true\n",
                "  command: \"spawn\"\n  as: [player]\n",
                "  command: \"spawn\"\n  as: player\n  permission: 123\n",
                "  command: \"spawn\"\n  as: player\n  permission: true\n",
                "  command: \"spawn\"\n  as: player\n  permission: 1.5\n",
                "  command: \"spawn\"\n  as: player\n  permission: [mygui.public]\n",
                "  command: \"spawn\"\n  as: player\n  description: 42\n",
                "  command: \"spawn\"\n  as: player\n  description: true\n",
                "  command: \"spawn\"\n  as: player\n  description: [Greet]\n")) {
            var parsed = MyGuiPlugin.parseActions(config("bad:\n" + badFields + good));

            assertEquals(Set.of("good"), parsed.entries().keySet(), badFields);
            assertEquals(List.of("actions: bad"), parsed.problems(), badFields);
        }
    }

    @Test
    void nonSectionActionEntrySkipsEntryAndReportsIt() {
        var parsed = MyGuiPlugin.parseActions(config(
                "bad: hello\ngood:\n  command: \"spawn\"\n  as: player\n"));

        assertEquals(Set.of("good"), parsed.entries().keySet());
        assertEquals(List.of("actions: bad"), parsed.problems());
    }

    private static YamlConfiguration config(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }

    private static Logger collectingLogger(List<String> warnings) {
        Logger logger = Logger.getLogger("mygui-config-test-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }
            @Override public void flush() {}
            @Override public void close() {}
        });
        return logger;
    }

    /** A plugin whose {@code papi.allow} comes from the given config text, warnings collected. */
    private MyGuiPlugin pluginWithPapi(String yaml, List<String> warnings) throws Exception {
        MyGuiPlugin plugin = allocate(MyGuiPlugin.class);
        plugin.applyPapiAllow(MyGuiPlugin.parsePapiAllow(config(yaml), collectingLogger(warnings)));
        return plugin;
    }

    /** A plugin with an empty PlaceholderAPI cache; {@code allocate} skips the field initializer, so the map is set here. */
    private MyGuiPlugin pluginWithPapiCache() throws Exception {
        MyGuiPlugin plugin = allocate(MyGuiPlugin.class);
        setField(MyGuiPlugin.class, plugin, "papiCache", new ConcurrentHashMap<>());
        return plugin;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, MyGuiPlugin.PapiCacheEntry> papiCacheOf(MyGuiPlugin plugin) throws Exception {
        Field field = MyGuiPlugin.class.getDeclaredField("papiCache");
        field.setAccessible(true);
        return (Map<String, MyGuiPlugin.PapiCacheEntry>) field.get(plugin);
    }

    /** A fake singleton server whose {@code getPlayer} answers from {@link #ONLINE}; installed once per JVM. */
    private static void installFakeServer() throws Exception {
        if (fakeServerInstalled) return;
        fakeServerInstalled = true;
        if (Bukkit.getServer() != null) return;
        Server server = (Server) Proxy.newProxyInstance(MyGuiCommandTest.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getPlayer" -> offlinePlayer(args[0]);
                    case "getPlayerExact" -> offlinePlayer(args[0]);
                    case "getOfflinePlayerIfCached" -> offlinePlayer(args[0]);
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "fake-server";
                    default -> defaultValue(method.getReturnType());
                });
        // Bukkit.setServer also logs a version message through Paper's build info, which is absent in tests; set the field it sets.
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        if (serverField.get(null) == null) serverField.set(null, server);
    }

    /** The cached offline player for a name or id in {@link #ONLINE}, or null. */
    private static Player offlinePlayer(Object arg) {
        if (arg instanceof UUID uuid) return ONLINE.get(uuid);
        if (!(arg instanceof String name)) return null;
        for (Player online : ONLINE.values()) {
            if (name.equalsIgnoreCase(online.getName())) return online;
        }
        return null;
    }

    private List<String> chat(Player player) {
        List<String> chat = chatOf.getOrDefault(player.getUniqueId(), List.of());
        chatOf.put(player.getUniqueId(), new ArrayList<>());
        return chat;
    }

    /** A {@link Player} stub that records chat as plain text and reads its rights from {@link #permsOf}. */
    private Player player(String name, String... permissions) {
        UUID id = UUID.randomUUID();
        permsOf.put(id, Set.of(permissions));
        chatOf.put(id, new ArrayList<>());
        Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "locale" -> Locale.ENGLISH;
                    case "hasPermission" -> args[0] instanceof Permission permission
                            ? permsOf.get(id).contains(permission.getName())
                            : permsOf.get(id).contains((String) args[0]);
                    case "sendMessage" -> {
                        chatOf.computeIfAbsent(id, ignored -> new ArrayList<>()).add(plain(args[0]));
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> name;
                    default -> defaultValue(method.getReturnType());
                });
        playersById.put(id, player);
        return player;
    }

    /** A console {@link CommandSender} stub (never a {@link Player}) that records chat and holds every right. */
    private CommandSender consoleSender() {
        return (CommandSender) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CommandSender.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "CONSOLE";
                    case "locale" -> Locale.ENGLISH;
                    case "hasPermission" -> true;
                    case "sendMessage" -> {
                        consoleChat.add(plain(args[0]));
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "CONSOLE";
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static String plain(Object value) {
        if (value instanceof Component component) return PlainTextComponentSerializer.plainText().serialize(component);
        if (value instanceof ComponentLike like) return PlainTextComponentSerializer.plainText().serialize(like.asComponent());
        if (value instanceof String[] lines) return String.join("\n", lines);
        return String.valueOf(value);
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }

    /** The core sends through the bridge; the bridge writes chat like PaperBridge does. */
    private final class FakeBridge implements PlatformBridge {
        private final Messages messages;
        private final Logger logger = Logger.getAnonymousLogger();

        FakeBridge(Messages messages) {
            this.messages = messages;
            logger.setUseParentHandlers(false);
        }

        @Override public String serverType() { return "test"; }
        @Override public void send(UUID player, byte[] payload) {}
        @Override public boolean hasPermission(UUID player, String permission) {
            return permsOf.getOrDefault(player, Set.of()).contains(permission);
        }
        @Override public String name(UUID player) {
            Player found = playersById.get(player);
            return found == null ? "Tester" : found.getName();
        }
        @Override public boolean isOnline(String name) { return false; }
        @Override public boolean runAsPlayer(UUID player, String command) { return false; }
        @Override public boolean runAsConsole(String command) { return false; }
        @Override public CommandAccess checkCommand(UUID player, String commandLine) { return CommandAccess.UNKNOWN; }
        @Override public List<String> runnableCommands(UUID player) { return List.of(); }
        @Override public List<String> suggestCommand(UUID player, String partial) { return List.of(); }
        @Override public String itemMaterial(String token) { return null; }
        @Override public void message(UUID player, String key, Object... args) {
            Player target = playersById.get(player);
            if (target != null) messages.send(target, key, args);
        }
        @Override public Logger logger() { return logger; }
    }

    /** Real language files, without a JavaPlugin to load them from. */
    private static Messages messages() throws Exception {
        Messages messages = allocate(Messages.class);
        setField(Messages.class, messages, "en", properties("messages_en.properties"));
        setField(Messages.class, messages, "de", properties("messages_de.properties"));
        return messages;
    }

    private static Properties properties(String name) throws Exception {
        Properties properties = new Properties();
        try (InputStream in = MyGuiCommandTest.class.getResourceAsStream("/" + name)) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }

    private static void setField(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** A plugin instance with only the fields the command reads; no server ever starts. */
    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        return (T) ((sun.misc.Unsafe) theUnsafe.get(null)).allocateInstance(type);
    }
}
