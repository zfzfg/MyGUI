package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.InstallResult;
import io.zfzfg.mygui.api.InstallResult.Status;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GuiAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Plugin GUIs: install, update, and what a client can't get past the rules. */
class ProvidedGuiTest {
    private static final String ID = "demo-panel";
    private static final UUID P = TestServer.PLAYER;

    @TempDir
    Path dir;
    TestServer t;
    GuiExtension ext;
    final AtomicInteger calls = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        t = new TestServer(dir);
        t.platform.perms.addAll(List.of(Permissions.CREATOR, Permissions.USE_ALL));
        t.hello();
        ext = t.server.api().register("Demo", "demo");
        ext.action("stop", ActionInfo.of("Stop"), click -> {
            calls.incrementAndGet();
            return ClickResult.ok();
        });
    }

    private static GuiDefinition bundle() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = ID;
        gui.title = "Panel";
        gui.size = new GuiDefinition.Size(200, 150);
        Element header = new Element("header", ElementType.LABEL, new Rect(0, 0, 100, 10));
        header.text = "Hi";
        Element go = new Element("go", ElementType.BUTTON, new Rect(0, 20, 50, 10));
        go.action = new Action(ActionType.CALL, "demo:stop");
        Element area = new Element("area", ElementType.PANEL, new Rect(0, 50, 100, 50));
        gui.elements = new ArrayList<>(List.of(header, go, area));
        EditPolicy policy = new EditPolicy();
        policy.defaults = new ArrayList<>(List.of(EditPolicy.STYLE));
        policy.zones = new ArrayList<>(List.of("area"));
        gui.editPolicy = policy;
        return gui;
    }

    /** Everything but the zone: a zone can't release layout, checkBundle refuses that. */
    private static void releaseLayout(GuiDefinition gui) {
        gui.editPolicy.defaults = new ArrayList<>(List.of(EditPolicy.LAYOUT));
        gui.editPolicy.elements.put("area", new ArrayList<>(List.of(EditPolicy.STYLE)));
    }

    private InstallResult install(GuiDefinition gui) {
        return ext.installGui(GuiCodec.toJson(gui), "1.0");
    }

    private GuiDefinition live() {
        return t.server.guis().get(ID).orElseThrow();
    }

    /** Saves as the player, like the editor does. */
    private Envelope save(GuiDefinition gui, boolean release) throws Exception {
        JsonObject extra = new JsonObject();
        extra.addProperty("release", release);
        extra.addProperty("force", true);
        t.upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), extra);
        return t.last();
    }

    private static List<String> issueElements(Envelope env) {
        assertEquals(Protocol.EDITOR_REJECTED, env.type());
        List<String> out = new ArrayList<>();
        env.arr("issues").forEach(i -> out.add(i.getAsJsonObject().get("key").getAsString()));
        return out;
    }

    private Envelope request(String type, String gui) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        t.receive(type, body);
        return t.last();
    }

    private static Element customCall() {
        Element button = new Element("custom_go", ElementType.BUTTON, new Rect(0, 60, 20, 10));
        button.action = new Action(ActionType.CALL, "demo:stop");
        return button;
    }

    private static final String PAGE = "{\"schema\":9,\"id\":\"" + ID + "\",\"title\":\"t\",\"size\":{\"w\":200,\"h\":150},\"include\":[{\"fragment\":\"nav\",\"dy\":5}],"
            + "\"elements\":[{\"id\":\"own\",\"type\":\"label\",\"text\":\"x\",\"rect\":{\"x\":0,\"y\":40,\"w\":50,\"h\":10}}]}";

    private static String nav(String text) {
        return "{\"elements\":[{\"id\":\"tab\",\"type\":\"label\",\"text\":\"" + text + "\",\"rect\":{\"x\":0,\"y\":0,\"w\":50,\"h\":10}}]}";
    }

    @Test
    void aChangedFragmentCountsAsAnUpdateAndAnUnchangedOneDoesnt() throws Exception {
        ext.fragment("nav", nav("One"));
        assertEquals(Status.INSTALLED, ext.installGui(PAGE, "1").status());
        assertEquals("One", live().find("tab").orElseThrow().text);
        assertEquals(5, live().find("tab").orElseThrow().rect.y);
        assertEquals(Status.UNCHANGED, ext.installGui(PAGE, "1").status());
        ext.fragment("nav", nav("Two"));
        assertEquals(Status.UPDATED, ext.installGui(PAGE, "2").status());
        assertEquals("Two", live().find("tab").orElseThrow().text);
        assertFalse(GuiCodec.toJson(live()).contains("include"), "what is stored is a plain GUI");
    }

    @Test
    void aDevFileInstallsLikeThePluginsOwn() throws Exception {
        ext.fragment("nav", nav("Dev"));
        Files.createDirectories(dir.resolve("dev"));
        Files.writeString(dir.resolve("dev/" + ID + ".json"), PAGE);
        assertEquals(Status.INSTALLED, t.server.installDevFile(ID).status());
        assertEquals("Dev", live().find("tab").orElseThrow().text);
        assertEquals("Demo", t.server.providers().get(ID).orElseThrow().owner());
        assertEquals(Status.UNCHANGED, t.server.installDevFile(ID).status());
    }

    @Test
    void aDevFileNeedsAPluginAndASaneFile() throws Exception {
        assertTrue(t.server.installDevFile("../evil").problems().getFirst().contains("Invalid"));
        assertTrue(t.server.installDevFile("nodash").problems().getFirst().contains("namespace"));
        assertTrue(t.server.installDevFile("other-gui").problems().getFirst().contains("namespace"));
        assertTrue(t.server.installDevFile(ID).problems().getFirst().contains("No file"));
        Files.createDirectories(dir.resolve("dev"));
        Files.writeString(dir.resolve("dev/" + ID + ".json"), "x".repeat(Limits.MAX_GUI_JSON_BYTES + 1));
        assertTrue(t.server.installDevFile(ID).problems().getFirst().contains("too large"));
        Files.writeString(dir.resolve("dev/" + ID + ".json"), "{ nope");
        assertEquals(Status.REJECTED, t.server.installDevFile(ID).status());
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void aDevFileNamingAnotherGuiIsRejected() throws Exception {
        GuiDefinition other = bundle();
        other.id = "demo-other";
        Files.createDirectories(dir.resolve("dev"));
        Files.writeString(dir.resolve("dev/" + ID + ".json"), GuiCodec.toJson(other));
        InstallResult rejected = t.server.installDevFile(ID);
        assertEquals(Status.REJECTED, rejected.status());
        assertTrue(rejected.problems().getFirst().contains("demo-other"), rejected.problems().toString());
        assertFalse(t.server.guiIds().contains(ID), "the requested GUI stays absent");
        assertFalse(t.server.guiIds().contains("demo-other"), "the GUI named in the file is not installed either");
        assertTrue(t.server.providers().get("demo-other").isEmpty());

        Files.writeString(dir.resolve("dev/" + ID + ".json"), GuiCodec.toJson(bundle()));
        assertEquals(Status.INSTALLED, t.server.installDevFile(ID).status());
        GuiDefinition changed = bundle();
        changed.title = "Changed";
        Files.writeString(dir.resolve("dev/" + ID + ".json"), GuiCodec.toJson(changed));
        assertEquals(Status.UPDATED, t.server.installDevFile(ID).status());
        assertEquals("Changed", live().title);
    }

    @Test
    void whatAnUpdateDroppedReachesTheEditorAndSurvivesARestart() throws Exception {
        GuiDefinition first = bundle();
        first.editPolicy.defaults = new ArrayList<>(List.of(EditPolicy.TEXT));
        install(first);
        // The admin's text, as a save would store it
        GuiDefinition edited = GuiCodec.copy(first);
        edited.find("header").orElseThrow().text = "Mine";
        assertEquals(Protocol.EDITOR_SAVED, save(edited, true).type());
        GuiDefinition second = bundle();
        second.title = "Second";
        install(second);

        var entry = t.server.providers().get(ID).orElseThrow();
        assertEquals("mygui.update.not_released", entry.notes().getFirst().key());
        assertEquals(List.of("header", "text"), entry.notes().getFirst().args());

        t.platform.perms.add(Permissions.CREATOR);
        JsonObject load = new JsonObject();
        load.addProperty("gui", ID);
        t.receive(Protocol.EDITOR_LOAD, load);
        assertEquals("mygui.update.not_released", t.last().body().getAsJsonArray("updateNotes").get(0).getAsJsonObject().get("key").getAsString());
        assertEquals(entry.sha256(), t.last().body().get("updateId").getAsString());

        TestServer again = new TestServer(dir);
        assertEquals(entry.notes().getFirst().args(), again.server.providers().get(ID).orElseThrow().notes().getFirst().args());

        // The next clean update has nothing to report any more
        GuiDefinition third = bundle();
        third.title = "Third";
        third.find("header").orElseThrow().text = "Mine";
        third.editPolicy.defaults = new ArrayList<>(List.of(EditPolicy.TEXT));
        install(third);
        assertEquals(List.of(), t.server.providers().get(ID).orElseThrow().notes());
    }

    @Test
    void unreadableNotesLeaveTheProviderFilesUsable() throws Exception {
        install(bundle());
        var meta = dir.resolve("providers/" + ID + ".meta.json");
        JsonObject tree = com.google.gson.JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
        com.google.gson.JsonArray notes = new com.google.gson.JsonArray();
        notes.add(1);
        notes.add(new JsonObject());
        JsonObject good = new JsonObject();
        good.addProperty("key", "mygui.update.draft_kept");
        good.addProperty("args", "not a list");
        notes.add(good);
        tree.add("notes", notes);
        Files.writeString(meta, tree.toString());
        TestServer again = new TestServer(dir);
        var entry = again.server.providers().get(ID).orElseThrow();
        assertEquals(1, entry.notes().size());
        assertEquals(List.of(), entry.notes().getFirst().args());
    }

    @Test
    void aBadFragmentIsARefusalNotAnException() {
        InstallResult missing = ext.installGui(PAGE, "1");
        assertEquals(Status.REJECTED, missing.status());
        assertTrue(missing.problems().getFirst().contains("nav"));
        assertThrows(IllegalArgumentException.class, () -> ext.fragment("Bad Name", "{}"));
        assertThrows(IllegalArgumentException.class, () -> ext.fragment("nav", null));
        assertThrows(IllegalArgumentException.class, () -> ext.fragment("nav", "x".repeat(Limits.MAX_GUI_JSON_BYTES + 1)));
    }

    @Test
    void aDeeplyNestedFileIsRefusedNotAnException() {
        ext.fragment("nav", nav("x"));
        int depth = 80_000;
        String nested = "{\"a\":".repeat(depth) + "1" + "}".repeat(depth);
        String page = "{\"schema\":9,\"id\":\"" + ID + "\",\"title\":\"t\",\"size\":{\"w\":200,\"h\":150},"
                + "\"include\":[{\"fragment\":\"nav\"}],\"elements\":[" + nested + "]}";
        InstallResult result = ext.installGui(page, "1");
        assertEquals(Status.REJECTED, result.status());
        assertTrue(result.problems().getFirst().contains("deeply"), result.problems().toString());
    }

    @Test
    void aFileTooLargeWithItsFragmentsIsRefused() {
        ext.fragment("nav", nav("x".repeat(Limits.MAX_GUI_JSON_BYTES - 200)));
        ext.fragment("other", nav("y".repeat(Limits.MAX_GUI_JSON_BYTES - 200)));
        String page = PAGE.replace("{\"fragment\":\"nav\",\"dy\":5}", "{\"fragment\":\"nav\"},{\"fragment\":\"other\"}");
        assertTrue(ext.installGui(page, "1").problems().getFirst().contains("too large"));
    }

    @Test
    void installsReleasedWithAccessFromTheFileOnce() throws Exception {
        JsonObject raw = GuiCodec.toTree(bundle());
        JsonObject access = new JsonObject();
        access.addProperty("mode", "permission");
        access.addProperty("permission", "demo.use");
        raw.add("access", access);
        InstallResult result = ext.installGui(raw.toString(), "1.0");
        assertEquals(Status.INSTALLED, result.status());
        assertEquals(1, result.version());
        assertEquals(GuiAccess.Mode.PERMISSION, t.server.meta().access(ID).mode());
        assertFalse(GuiCodec.toJson(live()).contains("demo.use"), "access is no part of the GUI");
        assertTrue(Files.exists(dir.resolve("providers/" + ID + ".base.json")));

        t.server.meta().save(ID, GuiAccess.ADMIN);
        raw.addProperty("title", "New");
        assertEquals(Status.UPDATED, ext.installGui(raw.toString(), "2.0").status());
        assertEquals(GuiAccess.Mode.ADMIN, t.server.meta().access(ID).mode(), "an update never touches access");
        var row = t.server.versions().meta(ID, 2);
        assertEquals("plugin:Demo", row.by);
        assertEquals("Update from Demo 2.0", row.message);
    }

    @Test
    void badFilesAreRejected() {
        assertEquals(Status.REJECTED, ext.installGui(null, "1").status());
        assertEquals(Status.REJECTED, ext.installGui("{nope", "1").status());
        assertEquals(Status.REJECTED, ext.installGui("x".repeat(3_000_000), "1").status());
        GuiDefinition wrongId = bundle();
        wrongId.id = "other-panel";
        assertEquals(Status.REJECTED, install(wrongId).status());
        GuiDefinition badId = bundle();
        badId.id = "demo-BAD";
        assertEquals(Status.REJECTED, install(badId).status());
        GuiDefinition missing = bundle();
        missing.find("go").get().action.ref = "demo:nothing";
        assertEquals(Status.REJECTED, install(missing).status(), "handlers have to exist when installing");
        JsonObject raw = GuiCodec.toTree(bundle());
        raw.add("access", new JsonPrimitive("all"));
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status());
        JsonObject mode = new JsonObject();
        mode.addProperty("mode", "nope");
        raw.add("access", mode);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status());
        assertFalse(t.server.guiIds().contains(ID));
    }

    @Test
    void nonStringAccessIsRejected() {
        JsonObject raw = GuiCodec.toTree(bundle());
        JsonObject access = new JsonObject();
        access.addProperty("mode", "permission");
        access.addProperty("permission", 123);
        raw.add("access", access);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status(), "a numeric permission is not a string");

        access.addProperty("permission", true);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status(), "a boolean permission is not a string");

        access.addProperty("permission", 4.2);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status(), "a fractional permission is not a string");

        JsonObject numericMode = new JsonObject();
        numericMode.addProperty("mode", 123);
        raw.add("access", numericMode);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status(), "a numeric mode is not a string");

        JsonObject booleanMode = new JsonObject();
        booleanMode.addProperty("mode", true);
        raw.add("access", booleanMode);
        assertEquals(Status.REJECTED, ext.installGui(raw.toString(), "1").status(), "a boolean mode is not a string");

        assertFalse(t.server.guiIds().contains(ID), "nothing was installed");
    }

    @Test
    void linksInsideTheNamespaceMayPointAhead() {
        GuiDefinition gui = bundle();
        gui.find("go").get().action = new Action(ActionType.OPEN_GUI, "demo-later");
        assertEquals(Status.INSTALLED, install(gui).status());
        GuiDefinition foreign = bundle();
        foreign.id = "demo-two";
        foreign.find("go").get().action = new Action(ActionType.OPEN_GUI, "else-where");
        assertEquals(Status.REJECTED, install(foreign).status());
    }

    @Test
    void pagesOfOnePluginMayOpenEachOtherInACycle() throws Exception {
        GuiDefinition one = bundle();
        one.id = "demo-one";
        one.find("go").get().action = new Action(ActionType.OPEN_GUI, "demo-two");
        GuiDefinition two = bundle();
        two.id = "demo-two";
        two.find("go").get().action = new Action(ActionType.OPEN_GUI, "demo-one");
        assertEquals(Status.INSTALLED, install(one).status());
        assertEquals(Status.INSTALLED, install(two).status());

        // A target that never arrives: the editor list warns, a click reports it as not found
        GuiDefinition dangling = bundle();
        dangling.id = "demo-three";
        dangling.find("go").get().action = new Action(ActionType.OPEN_GUI, "demo-never");
        assertEquals(Status.INSTALLED, install(dangling).status());
        boolean warned = false;
        for (var row : request(Protocol.EDITOR_LIST, "demo-three").arr("guis")) {
            JsonObject summary = row.getAsJsonObject();
            if (summary.get("id").getAsString().equals("demo-three")) warned = summary.toString().contains("mygui.validation.gui_missing");
        }
        assertTrue(warned);
        t.server.openGui(P, "demo-three", true);
        JsonObject click = new JsonObject();
        click.addProperty("gui", "demo-three");
        click.addProperty("element", "go");
        t.receive(Protocol.GUI_CLICK, click);
        assertEquals("mygui.error.gui_not_found", t.last().str("key"));
    }

    @Test
    void skipInstallLeavesEverythingAlone() {
        t.server.setSkipInstall(List.of("Demo"));
        assertEquals(Status.SKIPPED, install(bundle()).status());
        assertFalse(t.server.guiIds().contains(ID));
    }

    @Test
    void sameFileDoesNothing() {
        install(bundle());
        InstallResult again = ext.installGui(GuiCodec.toJson(bundle()), "9.9");
        assertEquals(Status.UNCHANGED, again.status());
        assertEquals(1, again.version());
        assertEquals(1, t.server.versions().latestNumber(ID));
    }

    @Test
    void usersGuiOfTheSameIdIsAConflictAndUntouched() throws Exception {
        t.platform.perms.add(Permissions.COMMAND_CONSOLE);
        GuiDefinition user = bundle();
        user.editPolicy = null;
        user.title = "Mine";
        save(user, true);
        assertEquals(Status.CONFLICT, install(bundle()).status());
        assertEquals("Mine", live().title);
        assertNull(live().editPolicy);
    }

    @Test
    void anotherOwnersIdIsAConflict() throws Exception {
        install(bundle());
        ext.close();
        GuiExtension other = t.server.api().register("Other", "demo");
        other.action("stop", ActionInfo.of("Stop"), click -> ClickResult.ok());
        GuiDefinition changed = bundle();
        changed.title = "Taken";
        assertEquals(Status.CONFLICT, other.installGui(GuiCodec.toJson(changed), "1").status());
        assertEquals("Panel", live().title);
    }

    @Test
    void updateKeepsReleasedChangesAndDropsTheRest() throws Exception {
        install(bundle());
        GuiDefinition admin = GuiCodec.copy(live());
        admin.find("go").get().style.color = "#FF112233";
        assertEquals(Protocol.EDITOR_SAVED, save(admin, true).type());

        GuiDefinition next = bundle();
        next.find("header").get().text = "New";
        InstallResult result = install(next);
        assertEquals(Status.UPDATED, result.status());
        assertEquals("New", live().find("header").get().text);
        assertEquals("#FF112233", live().find("go").get().style.color);
        assertEquals(result.version(), t.server.versions().releasedNumber(ID));
    }

    @Test
    void draftStaysSeparateFromTheRelease() throws Exception {
        install(bundle());
        GuiDefinition draft = GuiCodec.copy(live());
        draft.find("go").get().style.color = "#FF445566";
        save(draft, false);

        GuiDefinition next = bundle();
        next.find("header").get().text = "New";
        install(next);
        assertNull(live().find("go").get().style.color, "the draft stays out of the release");
        assertEquals("New", live().find("header").get().text);
        int latest = t.server.versions().latestNumber(ID);
        assertNotEquals(latest, t.server.versions().releasedNumber(ID));
        GuiDefinition merged = t.server.versions().latest(ID).orElseThrow();
        assertEquals("#FF445566", merged.find("go").get().style.color);
        assertEquals("New", merged.find("header").get().text);
        assertEquals(t.server.versions().meta(ID, latest).baseHash, t.server.versions().meta(ID, t.server.versions().releasedNumber(ID)).baseHash);
    }

    @Test
    void invalidDraftMergeIsLeftInTheHistory() throws Exception {
        GuiDefinition released = bundle();
        releaseLayout(released);
        install(released);
        GuiDefinition draft = GuiCodec.copy(live());
        draft.find("go").get().rect = new Rect(150, 140, 50, 10);
        save(draft, false);
        int before = t.server.versions().latestNumber(ID);

        GuiDefinition small = bundle();
        releaseLayout(small);
        small.size = new GuiDefinition.Size(120, 120);
        InstallResult result = install(small);
        assertEquals(Status.UPDATED, result.status());
        assertEquals(before + 1, t.server.versions().latestNumber(ID));
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("draft")));
    }

    @Test
    void invalidMergeFallsBackToThePluginsFile() throws Exception {
        GuiDefinition first = bundle();
        releaseLayout(first);
        install(first);
        GuiDefinition admin = GuiCodec.copy(live());
        admin.find("go").get().rect = new Rect(150, 140, 50, 10);
        save(admin, true);
        int adminVersion = t.server.versions().releasedNumber(ID);

        GuiDefinition small = bundle();
        releaseLayout(small);
        small.size = new GuiDefinition.Size(120, 120);
        InstallResult result = install(small);
        assertEquals(Status.UPDATED_WITHOUT_CHANGES, result.status());
        assertEquals(20, live().find("go").get().rect.y);
        assertTrue(t.server.versions().get(ID, adminVersion).isPresent(), "the admin's version stays");
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("dropped")));
    }

    @Test
    void handEditCountsAsTheAdminState() throws Exception {
        install(bundle());
        GuiDefinition hand = GuiCodec.copy(live());
        hand.find("go").get().style.color = "#FF112233";
        hand.find("go").get().action = new Action(ActionType.RUN_CONSOLE, "x");
        hand.elements.add(null);
        Files.writeString(dir.resolve("guis/" + ID + ".json"), GuiCodec.toJson(hand));
        t.server.reload(Map.of());
        assertNull(t.server.versions().meta(ID, t.server.versions().latestNumber(ID)).baseHash);

        GuiDefinition next = bundle();
        next.title = "New";
        InstallResult result = install(next);
        assertEquals(Status.UPDATED, result.status());
        assertEquals("#FF112233", live().find("go").get().style.color);
        assertEquals(ActionType.CALL, live().find("go").get().action.type);
    }

    @Test
    void brokenProviderFileIsReportedAndLeftInPlace() throws Exception {
        install(bundle());
        Path base = dir.resolve("providers/" + ID + ".base.json");
        Files.writeString(base, "{broken");
        Files.writeString(dir.resolve("providers/BAD.base.json"), "{}");
        GuiDefinition other = bundle();
        other.id = "demo-other";
        install(other);

        List<String> problems = t.server.reload(Map.of());
        assertTrue(problems.contains("providers/" + ID), problems.toString());
        assertTrue(problems.contains("providers/BAD.base.json"), problems.toString());
        assertEquals("{broken", Files.readString(base));
        assertTrue(t.server.guis().get("demo-other").isPresent());

        GuiDefinition next = bundle();
        next.title = "New";
        assertEquals(Status.CONFLICT, install(next).status());
        assertEquals("Panel", live().title);
        assertEquals("mygui.error.provider_broken", save(live(), false).str("key"));
        assertEquals("mygui.error.provider_broken", request(Protocol.EDITOR_RESET, ID).str("key"));
        assertEquals("mygui.error.provider_broken", t.server.release(P, true, ID, 1).key());
        assertEquals(Status.UNCHANGED, ext.installGui(GuiCodec.toJson(other), "1").status(), "the other GUI is fine");
    }

    @Test
    void tamperedAndHalfMissingProviderFilesCountAsBroken() throws Exception {
        install(bundle());
        Files.writeString(dir.resolve("providers/" + ID + ".base.json"), GuiCodec.toJson(bundle()) + " ");
        assertTrue(t.server.reload(Map.of()).contains("providers/" + ID));
        Files.delete(dir.resolve("providers/" + ID + ".meta.json"));
        assertTrue(t.server.reload(Map.of()).contains("providers/" + ID));
        JsonObject summary = request(Protocol.EDITOR_LIST, ID).arr("guis").get(0).getAsJsonObject();
        assertEquals("?", summary.get("provider").getAsString());
        assertFalse(summary.get("providerActive").getAsBoolean());
        assertNull(t.server.removeGui(P, ID), "deleting is the way out");
        assertFalse(Files.exists(dir.resolve("providers/" + ID + ".base.json")));
    }

    @Test
    void clientCantWidenThePolicy() throws Exception {
        install(bundle());
        GuiDefinition sent = GuiCodec.copy(live());
        sent.editPolicy.defaults = new ArrayList<>(EditPolicy.ELEMENT_GROUPS);
        sent.find("go").get().style.color = "#FF112233";
        assertEquals(Protocol.EDITOR_SAVED, save(sent, true).type());
        assertEquals(List.of(EditPolicy.STYLE), live().editPolicy.defaults);

        GuiDefinition wider = GuiCodec.copy(live());
        wider.editPolicy.defaults = new ArrayList<>(EditPolicy.ELEMENT_GROUPS);
        wider.find("go").get().text = "x";
        assertTrue(issueElements(save(wider, true)).contains("mygui.validation.locked"));

        GuiDefinition removed = GuiCodec.copy(live());
        removed.editPolicy = null;
        removed.find("go").get().text = "x";
        assertTrue(issueElements(save(removed, true)).contains("mygui.validation.locked"));
    }

    @Test
    void nonPluginGuisLoseAPolicyTheClientSends() throws Exception {
        t.platform.perms.add(Permissions.COMMAND_CONSOLE);
        GuiDefinition gui = bundle();
        gui.id = "free";
        assertEquals(Protocol.EDITOR_SAVED, save(gui, true).type());
        assertNull(t.server.guis().get("free").orElseThrow().editPolicy);
    }

    @Test
    void functionFieldRejectedEvenWithStyleReleased() throws Exception {
        install(bundle());
        GuiDefinition sent = GuiCodec.copy(live());
        sent.find("go").get().action.args = Map.of("a", "b");
        assertTrue(issueElements(save(sent, true)).contains("mygui.validation.locked"));
    }

    @Test
    void baseElementRemovalRejected() throws Exception {
        install(bundle());
        GuiDefinition sent = GuiCodec.copy(live());
        sent.elements.removeIf(e -> e.id.equals("header"));
        assertTrue(issueElements(save(sent, true)).contains("mygui.validation.locked"));
    }

    @Test
    void customElementOutsideAZoneRejected() throws Exception {
        install(bundle());
        GuiDefinition sent = GuiCodec.copy(live());
        sent.elements.add(new Element("custom_x", ElementType.LABEL, new Rect(150, 0, 10, 10)));
        assertTrue(issueElements(save(sent, true)).contains("mygui.validation.locked"));
    }

    @Test
    void callOnACustomButtonNeedsCreatorRights() throws Exception {
        install(bundle());
        GuiDefinition sent = GuiCodec.copy(live());
        sent.elements.add(customCall());
        assertTrue(issueElements(save(sent, false)).contains("mygui.validation.call_no_permission"), "the plugin's own button proves nothing");

        t.platform.perms.add(Permissions.COMMAND_CONSOLE);
        assertEquals(Protocol.EDITOR_SAVED, save(sent, true).type());
        t.platform.perms.remove(Permissions.COMMAND_CONSOLE);
        GuiDefinition again = GuiCodec.copy(live());
        again.title = "Panel";
        again.find("custom_go").get().style.color = "#FF112233";
        assertEquals(Protocol.EDITOR_SAVED, save(again, false).type(), "a known custom button needs no rights");
    }

    @Test
    void resetPutsTheBaseBackAndKeepsAccess() throws Exception {
        install(bundle());
        t.server.meta().save(ID, GuiAccess.ADMIN);
        GuiDefinition admin = GuiCodec.copy(live());
        admin.find("go").get().style.color = "#FF112233";
        save(admin, true);

        Envelope saved = request(Protocol.EDITOR_RESET, ID);
        assertEquals(Protocol.EDITOR_SAVED, saved.type());
        assertEquals(Protocol.KIND_RESET, saved.str("kind"));
        assertNull(live().find("go").get().style.color);
        assertEquals(GuiAccess.Mode.ADMIN, t.server.meta().access(ID).mode());
        assertEquals(3, t.server.versions().releasedNumber(ID));
    }

    @Test
    void resetNeedsARightAndAPluginGui() throws Exception {
        install(bundle());
        t.platform.perms.remove(Permissions.CREATOR);
        assertEquals("mygui.error.no_permission", request(Protocol.EDITOR_RESET, ID).str("key"));
        t.platform.perms.add(Permissions.MANAGE);
        assertEquals(Protocol.EDITOR_SAVED, request(Protocol.EDITOR_RESET, ID).type());
        assertEquals("mygui.error.gui_not_provided", request(Protocol.EDITOR_RESET, "none").str("key"));
    }

    @Test
    void resetFailsCleanlyWithoutThePlugin() throws Exception {
        install(bundle());
        ext.close();
        assertEquals("mygui.error.validation_failed", request(Protocol.EDITOR_RESET, ID).str("key"));
    }

    @Test
    void versionOnAnOldBaseCantBeReleased() throws Exception {
        install(bundle());
        GuiDefinition next = bundle();
        next.title = "New";
        install(next);
        assertEquals("mygui.error.version_old_base", t.server.release(P, true, ID, 1).key());
        assertEquals("New", live().title);
        assertNull(t.server.release(P, true, ID, 2));

        JsonObject body = new JsonObject();
        body.addProperty("gui", ID);
        body.addProperty("version", 1);
        t.receive(Protocol.EDITOR_LOAD, body);
        assertTrue(t.last().bool("oldBase"));
        t.receive(Protocol.EDITOR_RELEASE, body);
        assertEquals("mygui.error.version_old_base", t.last().str("key"));
    }

    @Test
    void versionSavedWhilePluginWasAwayIsCheckedOnRelease() throws Exception {
        install(bundle());
        ext.close();
        GuiDefinition free = GuiCodec.copy(live());
        free.find("go").get().action = null;
        free.find("go").get().text = "changed";
        assertEquals(Protocol.EDITOR_SAVED, save(free, false).type());
        int version = t.server.versions().latestNumber(ID);

        ext = t.server.api().register("Demo", "demo");
        ext.action("stop", ActionInfo.of("Stop"), click -> ClickResult.ok());
        assertEquals("mygui.error.validation_failed", t.server.release(P, true, ID, version).key());
    }

    @Test
    void sameDesignFromANewFileMovesTheVersionToTheNewBase() throws Exception {
        install(bundle());
        JsonObject raw = GuiCodec.toTree(bundle());
        raw.addProperty("unknownField", "changes the hash only");
        assertEquals(Status.UPDATED, ext.installGui(raw.toString(), "2").status());
        assertEquals(1, t.server.versions().latestNumber(ID));
        assertNull(t.server.release(P, true, ID, 1));
    }

    @Test
    void deleteIsRefusedWhileThePluginRuns() throws Exception {
        install(bundle());
        assertEquals("mygui.error.gui_provided", request(Protocol.EDITOR_DELETE, ID).str("key"));
        assertFalse(t.server.deleteGui(P, ID));
        assertTrue(t.server.guis().has(ID));

        ext.close();
        assertTrue(t.server.deleteGui(P, ID));
        assertFalse(Files.exists(dir.resolve("providers/" + ID + ".base.json")));
        assertFalse(Files.exists(dir.resolve("providers/" + ID + ".meta.json")));
        ext = t.server.api().register("Demo", "demo");
        ext.action("stop", ActionInfo.of("Stop"), click -> ClickResult.ok());
        assertEquals(Status.INSTALLED, install(bundle()).status());
    }

    @Test
    void editorSeesWhoShipsAGui() throws Exception {
        t.platform.perms.add(Permissions.COMMAND_CONSOLE);
        install(bundle());
        GuiDefinition free = bundle();
        free.id = "free";
        free.editPolicy = null;
        save(free, true);

        JsonObject load = request(Protocol.EDITOR_LOAD, ID).body();
        assertEquals("Demo", load.get("provider").getAsString());
        assertTrue(load.get("providerActive").getAsBoolean());
        assertFalse(load.get("oldBase").getAsBoolean());
        assertTrue(load.getAsJsonObject("gui").has("editPolicy"));
        assertFalse(request(Protocol.EDITOR_LOAD, "free").body().has("provider"));

        var rows = request(Protocol.EDITOR_LIST, ID).arr("guis");
        for (var row : rows) {
            JsonObject summary = row.getAsJsonObject();
            assertEquals(summary.get("id").getAsString().equals(ID), summary.has("provider"));
        }
        assertFalse(request(Protocol.EDITOR_VERSIONS, ID).type().isEmpty());
        ext.close();
        assertFalse(request(Protocol.EDITOR_LOAD, ID).body().get("providerActive").getAsBoolean());
    }

    @Test
    void versionHistoryMarksOldBases() throws Exception {
        t.platform.perms.add(Permissions.VERSIONS);
        install(bundle());
        GuiDefinition next = bundle();
        next.title = "New";
        install(next);
        var rows = request(Protocol.EDITOR_VERSIONS, ID).arr("versions");
        assertFalse(rows.get(0).getAsJsonObject().get("oldBase").getAsBoolean());
        assertTrue(rows.get(1).getAsJsonObject().get("oldBase").getAsBoolean());
    }

    @Test
    void hiddenScrollKeepsItsRowsOutOfTheViewAndClicksRefused() throws Exception {
        AtomicInteger fetched = new AtomicInteger();
        ext.list(new DataSource() {
            @Override public String name() { return "demo-rows"; }
            @Override public List<Map<String, String>> fetch(UUID player, int limit) {
                fetched.incrementAndGet();
                return List.of(Map.of("name", "a"));
            }
        });
        GuiDefinition gui = bundle();
        Element scroll = new Element("rows", ElementType.SCROLL, new Rect(100, 0, 90, 80));
        scroll.list = new Element.ListConfig("demo-rows", 5, 10);
        Element row = new Element("row", ElementType.BUTTON, new Rect(100, 0, 90, 10));
        row.parent = "rows";
        row.action = new Action(ActionType.CALL, "demo:stop");
        Element plainScroll = new Element("plain", ElementType.SCROLL, new Rect(100, 90, 90, 40));
        Element inside = new Element("inside", ElementType.BUTTON, new Rect(100, 90, 90, 10));
        inside.parent = "plain";
        inside.action = new Action(ActionType.CALL, "demo:stop");
        gui.elements.addAll(List.of(scroll, row, plainScroll, inside));
        gui.editPolicy.elements.put("rows", new ArrayList<>(List.of(EditPolicy.HIDE)));
        gui.editPolicy.elements.put("plain", new ArrayList<>(List.of(EditPolicy.HIDE)));
        assertEquals(Status.INSTALLED, install(gui).status());

        GuiDefinition admin = GuiCodec.copy(live());
        admin.find("rows").get().hidden = true;
        admin.find("plain").get().hidden = true;
        assertEquals(Protocol.EDITOR_SAVED, save(admin, true).type());

        fetched.set(0);
        t.server.openGui(P, ID, true);
        Envelope open = t.last();
        assertEquals(Protocol.GUI_OPEN, open.type());
        GuiDefinition view = GuiCodec.fromTree(open.obj("gui"));
        assertTrue(view.find("rows").isEmpty());
        assertTrue(view.find("row~0").isEmpty());
        assertTrue(view.find("inside").isEmpty());
        assertEquals(0, fetched.get(), "a hidden list isn't asked for rows");

        for (String element : List.of("inside", "row~0", "row")) {
            JsonObject click = new JsonObject();
            click.addProperty("gui", ID);
            click.addProperty("element", element);
            t.receive(Protocol.GUI_CLICK, click);
        }
        assertEquals(0, calls.get());
    }
}
