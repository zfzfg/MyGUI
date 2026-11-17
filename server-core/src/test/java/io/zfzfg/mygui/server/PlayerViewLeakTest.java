package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.FuzzGui;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** What only the server may know, in every field of every action kind, must not appear in any packet to a player. */
class PlayerViewLeakTest {
    private static final List<String> SECRETS = List.of("secretcmd", "secretchain", "secretref", "secret.node", "secreturl.example", "secretfeedback", "secretgroup");

    @TempDir
    Path dir;

    /** Sets every server-side field, also the ones an action kind does not use: a hand-edited file can hold them. */
    private static Action marked(ActionType type) {
        Action action = new Action(type, type == ActionType.OPEN_GUI ? "visiblegui" : "secretref");
        action.command = "secretcmd arg";
        action.more = new ArrayList<>(List.of("secretchain"));
        action.url = "https://secreturl.example/";
        action.permission = "secret.node";
        action.feedback = "secretfeedback";
        action.confirm = "Visible confirm";
        return action;
    }

    private static GuiDefinition randomGui(long seed) {
        Random random = new Random(seed);
        GuiDefinition gui = new GuiDefinition();
        gui.id = "leak";
        gui.size = new GuiDefinition.Size(300, 300);
        gui.refresh = 1;
        Element list = new Element("list", ElementType.SCROLL, new Rect(0, 200, 100, 50));
        list.list = new Element.ListConfig("online", 5, 12);
        gui.elements.add(list);
        int n = 1 + random.nextInt(12);
        for (int i = 0; i < n; i++) {
            ActionType[] types = ActionType.values();
            Element element = new Element("e" + i, ElementType.BUTTON, new Rect(i, i, 10, 10));
            element.text = "%online%";
            element.group = "secretgroup";
            element.action = marked(types[random.nextInt(types.length)]);
            element.action.whenDenied = random.nextBoolean() ? "disabled" : random.nextBoolean() ? "hidden" : null;
            if (random.nextBoolean()) element.parent = "list";
            gui.elements.add(element);
        }
        return gui;
    }

    private static void assertClean(TestServer t, int from, String hint, List<String> secrets) throws Exception {
        for (byte[] packet : t.platform.sent.subList(from, t.platform.sent.size())) {
            var env = EnvelopeCodec.decode(packet, Limits.MAX_CLIENTBOUND_PACKET);
            String text = env.body().toString();
            for (String secret : secrets) assertFalse(text.contains(secret), hint + ": " + secret + " in " + env.type() + " " + text);
        }
    }

    @Test
    void noPacketToAPlayerCarriesAServerSideField() throws Exception {
        int rounds = Math.min(FuzzGui.RUNS, 100);
        for (int seed = 0; seed < rounds; seed++) {
            TestServer t = new TestServer(dir.resolve("s" + seed));
            t.server.dataSources().register(new OneRow());
            t.platform.commandAccess.put("secretcmd", CommandAccess.OK);
            t.hello();
            GuiDefinition gui = randomGui(seed);
            t.server.guis().save(gui);
            t.server.reload(Map.of());
            // Rights and no rights both matter: whenDenied only takes effect when the click is not allowed
            if (seed % 2 == 0) t.platform.perms.addAll(List.of("secret.node", Permissions.USE_ALL));
            int from = t.platform.sent.size();

            assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, "leak", false));
            assertClean(t, from, "open, seed " + seed, SECRETS);

            // The live refresh sends updates when a list changes
            OneRow.value = "row" + seed;
            t.platform.online = 7 + seed;
            t.clock.addAndGet(5_000);
            t.server.tick();
            assertClean(t, from, "refresh, seed " + seed, SECRETS);

            // A click answers with toasts and errors
            for (Element element : gui.elements) {
                JsonObject click = new JsonObject();
                click.addProperty("gui", "leak");
                click.addProperty("element", element.id);
                t.receive(Protocol.GUI_CLICK, click);
            }
            for (byte[] packet : t.platform.sent.subList(from, t.platform.sent.size())) {
                var env = EnvelopeCodec.decode(packet, Limits.MAX_CLIENTBOUND_PACKET);
                // The toast after a click is the creator's visible text, and open_url has to send its link
                if (env.type().equals(Protocol.TOAST) || env.type().equals(Protocol.GUI_OPEN_URL)) continue;
                String text = env.body().toString();
                // Naming a missing target GUI is fine, that id is no secret and the player clicked on it
                boolean missingGui = "mygui.error.gui_not_found".equals(env.str("key"));
                for (String secret : List.of("secretcmd", "secretchain", missingGui ? "secret.node" : "secretref", "secret.node", "secretgroup"))
                    assertFalse(text.contains(secret), "click, seed " + seed + ": " + secret + " in " + env.type() + " " + text);
            }
        }
    }

    @Test
    void versionPreviewCarriesNoServerSideField() throws Exception {
        TestServer t = new TestServer(dir.resolve("preview"));
        t.platform.commandAccess.put("secretcmd", CommandAccess.OK);
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.VERSIONS, Permissions.COMMAND_CONSOLE));
        t.hello();
        GuiDefinition gui = randomGui(3);
        gui.elements.removeIf(e -> e.parent != null);
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        int from = t.platform.sent.size();

        JsonObject view = new JsonObject();
        view.addProperty("gui", "leak");
        t.receive(Protocol.GUI_VIEW, view);

        assertEquals(Protocol.GUI_OPEN, t.last().type());
        // The preview toast names the target of an open_gui button, for people who may read versions anyway
        assertClean(t, from, "preview", SECRETS.stream().filter(s -> !s.equals("secretref")).toList());
    }

    @Test
    void theClientKeepsWhatItNeedsToShowAButton() throws Exception {
        TestServer t = new TestServer(dir.resolve("keep"));
        t.hello();
        GuiDefinition gui = new GuiDefinition();
        gui.id = "keep";
        Element element = new Element("run", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        element.action = marked(ActionType.RUN_PLAYER);
        gui.elements.add(element);
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        t.server.openGui(TestServer.PLAYER, "keep", false);

        GuiDefinition seen = GuiCodec.fromTree(t.last().body().getAsJsonObject("gui"));
        Action action = seen.elements.getFirst().action;
        assertEquals(ActionType.RUN_PLAYER, action.type);
        assertEquals("Visible confirm", action.confirm);
    }

    @Test
    void aBrokenButtonNamesItsCommandOnlyToCreators() throws Exception {
        TestServer t = new TestServer(dir.resolve("broken"));
        t.platform.commandAccess.put("gonecommand", CommandAccess.UNKNOWN);
        t.hello();
        GuiDefinition gui = new GuiDefinition();
        gui.id = "broken";
        Element element = new Element("run", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        element.action = new Action(ActionType.RUN_PLAYER, null);
        element.action.command = "gonecommand arg";
        Element template = new Element("tpl", ElementType.BUTTON, new Rect(0, 20, 10, 10));
        template.action = new Action(ActionType.RUN_PLAYER, "gonetemplate");
        gui.elements.add(element);
        gui.elements.add(template);
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        t.server.openGui(TestServer.PLAYER, "broken", false);

        for (String id : List.of("run", "tpl")) {
            JsonObject click = new JsonObject();
            click.addProperty("gui", "broken");
            click.addProperty("element", id);
            t.receive(Protocol.GUI_CLICK, click);
            assertEquals("mygui.error.button_broken", t.last().str("key"), id);
            assertEquals(0, t.last().arr("args").size(), id);
        }

        t.platform.perms.add(Permissions.CREATOR);
        JsonObject click = new JsonObject();
        click.addProperty("gui", "broken");
        click.addProperty("element", "run");
        t.receive(Protocol.GUI_CLICK, click);
        assertEquals("mygui.error.command_unknown", t.last().str("key"));
        assertEquals("gonecommand", t.last().arr("args").get(0).getAsString());
    }

    @Test
    void hiddenButtonsAreNotSentAtAll() throws Exception {
        TestServer t = new TestServer(dir.resolve("hidden"));
        t.platform.commandAccess.put("warp", CommandAccess.DENIED);
        t.hello();
        GuiDefinition gui = new GuiDefinition();
        gui.id = "hide";
        Element element = new Element("hiddenbutton", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        element.text = "invisibletext";
        element.action = new Action(ActionType.RUN_PLAYER, null);
        element.action.command = "warp";
        element.action.whenDenied = "hidden";
        gui.elements.add(element);
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        t.server.openGui(TestServer.PLAYER, "hide", false);

        assertFalse(new String(t.platform.sent.getLast(), StandardCharsets.UTF_8).contains("invisibletext"));
    }

    @Test
    void aBadLinkTellsTheCreatorInsteadOfDoingNothing() throws Exception {
        TestServer t = new TestServer(dir.resolve("bad-url"));
        t.hello();
        GuiDefinition gui = new GuiDefinition();
        gui.id = "links";
        Element element = new Element("go", ElementType.BUTTON, new Rect(0, 0, 10, 10));
        element.action = new Action(ActionType.OPEN_URL, null);
        element.action.url = "https://trusted.example@evil.example";
        gui.elements.add(element);
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        t.server.openGui(TestServer.PLAYER, "links", false);
        JsonObject click = new JsonObject();
        click.addProperty("gui", "links");
        click.addProperty("element", "go");
        t.receive(Protocol.GUI_CLICK, click);
        assertEquals("mygui.error.button_broken", t.last().str("key"));
        assertTrue(t.platform.sent.stream().noneMatch(bytes -> new String(bytes, StandardCharsets.UTF_8).contains("gui.open_url")));

        t.platform.perms.add(Permissions.CREATOR);
        t.receive(Protocol.GUI_CLICK, click);
        assertEquals("mygui.validation.url", t.last().str("key"));
    }

    private static final class OneRow implements DataSource {
        static volatile String value = "row";

        public String name() { return "online"; }
        public List<Map<String, String>> fetch(java.util.UUID player, int limit) { return List.of(Map.of("name", value)); }
    }


    @Test
    void placeholdersResolveForThePlayer() throws Exception {
        TestServer t = new TestServer(dir.resolve("placeholders"));
        FakePlatform p = t.platform;
        p.online = 7;
        p.max = 42;
        p.worldName = "nether";
        p.currentTps = 19.5;
        p.ping = 33;
        var player = TestServer.PLAYER;
        assertEquals("7", PlayerView.resolveScalar(player, "online", p));
        assertEquals("42", PlayerView.resolveScalar(player, "max_players", p));
        assertEquals("Tester", PlayerView.resolveScalar(player, "player", p));
        assertEquals("nether", PlayerView.resolveScalar(player, "world", p));
        assertEquals("19.5", PlayerView.resolveScalar(player, "tps", p));
        assertEquals("33", PlayerView.resolveScalar(player, "ping", p));
        assertEquals("0", PlayerView.resolveScalar(player, "stat:deaths", p));
        assertNull(PlayerView.resolveScalar(player, "nope", p), "unknown stays as written");
        assertNull(PlayerView.resolveScalar(player, null, p));
        assertNull(PlayerView.resolveScalar(player, "online", null));

        assertEquals("Player", PlayerView.resolveScalar(null, "player", p), "no player, for previews");
        assertEquals("world", PlayerView.resolveScalar(null, "world", p));
        assertEquals("0", PlayerView.resolveScalar(null, "ping", p));
        assertEquals("0", PlayerView.resolveScalar(null, "stat:deaths", p));

        assertEquals("", PlayerView.resolveScalar(player, "papi:eco", p), "without PlaceholderAPI");
        p.papiActive = true;
        p.papiValues.put("eco", "12");
        assertEquals("12", PlayerView.resolveScalar(player, "papi:eco", p));
        assertEquals("", PlayerView.resolveScalar(player, "papi:unset", p));
        p.allowedPapiList.add("other");
        assertEquals("", PlayerView.resolveScalar(player, "papi:eco", p), "not on the allowlist");
    }

    @Test
    void viewResolvesTextsAndHandlesDenials() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "v";
        gui.title = "{player}";
        Element shown = new Element("shown", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        shown.text = "{online}";
        shown.tooltip = "{online}";
        shown.placeholder = "{online}";
        shown.group = "secretgroup";
        Element off = new Element("off", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        off.action = new Action(ActionType.RUN_PLAYER, "x");
        off.action.whenDenied = "disabled";
        Element gone = new Element("gone", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        gone.action = new Action(ActionType.RUN_PLAYER, "x");
        gone.action.whenDenied = "hidden";
        Element normal = new Element("normal", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        normal.action = new Action(ActionType.RUN_PLAYER, "x");
        normal.action.confirm = "Hi {player}";
        normal.action.confirmYes = "{online}";
        normal.action.confirmNo = "Keep {input.note}";
        Element shout = new Element("shout", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        shout.action = new Action(ActionType.RUN_PLAYER, "x");
        shout.action.whenDenied = "HIDDEN ";
        Element grey = new Element("grey", ElementType.BUTTON, new Rect(0, 0, 5, 5));
        grey.action = new Action(ActionType.RUN_PLAYER, "x");
        grey.action.whenDenied = " Disabled";
        gui.elements.addAll(List.of(shown, off, gone, normal, shout, grey));
        FakePlatform p = new FakePlatform();
        p.online = 9;

        GuiDefinition view = PlayerView.of(gui, TestServer.PLAYER, e -> e.action != null, p, null, null);

        assertEquals("Tester", view.title);
        assertEquals(List.of("shown", "off", "normal", "grey"), view.elements.stream().map(e -> e.id).toList());
        assertEquals(Boolean.TRUE, view.find("grey").orElseThrow().disabled);
        Action normalAction = view.find("normal").orElseThrow().action;
        assertEquals("Hi Tester", normalAction.confirm);
        assertEquals("9", normalAction.confirmYes);
        assertEquals("Keep {input.note}", normalAction.confirmNo);
        assertEquals("9", view.elements.get(0).text);
        assertEquals("9", view.elements.get(0).tooltip);
        assertEquals("9", view.elements.get(0).placeholder);
        assertNull(view.elements.get(0).group);
        assertEquals(true, view.elements.get(1).disabled);
        assertNull(view.elements.get(2).disabled);
        assertEquals("{player}", gui.title, "the stored GUI stays as written");

        assertNull(PlayerView.of(gui, e -> false).elements.get(1).disabled);
        assertEquals("{player}", PlayerView.of(gui, e -> false).title, "without a platform nothing resolves");
        GuiDefinition noElements = new GuiDefinition();
        noElements.elements = null;
        assertNotNull(PlayerView.of(noElements, null));
    }

    @Test
    void listDataIsCollectedAndFailuresShowAnEmptyList() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "v";
        Element list = new Element("list", ElementType.SCROLL, new Rect(0, 0, 50, 50));
        list.list = new Element.ListConfig("online", 2, 10);
        Element row = new Element("row", ElementType.LABEL, new Rect(0, 0, 5, 5));
        row.parent = "list";
        row.text = "{row.name}";
        gui.elements.addAll(List.of(list, row));
        DataSourceRegistry sources = new DataSourceRegistry();
        int[] askedLimit = {0};
        sources.register(new DataSource() {
            public String name() { return "online"; }
            public List<Map<String, String>> fetch(java.util.UUID player, int limit) {
                askedLimit[0] = limit;
                return List.of(Map.of("name", "a"), Map.of("name", "b"), Map.of("name", "c"));
            }
        });
        Map<String, List<Map<String, String>>> data = new java.util.HashMap<>();

        GuiDefinition view = PlayerView.of(gui, TestServer.PLAYER, null, new FakePlatform(), sources, data);

        assertEquals(2, askedLimit[0]);
        assertEquals(3, data.get("list").size());
        assertEquals(List.of("list", "row~0", "row~1"), view.elements.stream().map(e -> e.id).toList());
        assertEquals("b", view.elements.get(2).text);

        assertEquals(1, PlayerView.of(gui, TestServer.PLAYER, null, new FakePlatform(), new DataSourceRegistry(), null).elements.size(), "unknown source");
        assertEquals(1, PlayerView.of(gui, TestServer.PLAYER, null, new FakePlatform(), null, null).elements.size(), "no sources at all");
        sources.register(new DataSource() {
            public String name() { return "online"; }
            public List<Map<String, String>> fetch(java.util.UUID player, int limit) { return null; }
        });
        assertEquals(1, PlayerView.of(gui, TestServer.PLAYER, null, new FakePlatform(), sources, null).elements.size(), "null rows");
    }
}
