package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.VersionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A server updates the plugin over data folders from any older release: nothing is lost, nothing is invented. */
class DataUpgradeTest {
    @TempDir
    Path dir;

    private static String fixture(int version) throws IOException {
        try (InputStream in = DataUpgradeTest.class.getResourceAsStream("/schema/v" + version + ".json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private TestServer startWithOpenPlayer() throws IOException {
        TestServer t = new TestServer(dir);
        t.platform.perms.add(Permissions.USE_ALL);
        t.hello();
        return t;
    }

    @Test
    void aFolderFromBeforeVersionsAndAccessFilesLoadsCompletely() throws Exception {
        // First releases only had guis/<id>.json
        Files.createDirectories(dir.resolve("guis"));
        for (int v = 0; v <= GuiDefinition.SCHEMA; v++) Files.writeString(dir.resolve("guis/v" + v + ".json"), fixture(v));

        TestServer t = startWithOpenPlayer();

        for (int v = 0; v <= GuiDefinition.SCHEMA; v++) {
            String id = "v" + v;
            GuiDefinition before = GuiCodec.fromJson(fixture(v));
            assertEquals(GuiAccess.ALL, t.server.meta().access(id), id);
            assertEquals(1, t.server.versions().versionCount(id), id);
            assertEquals(Integer.valueOf(1), t.server.versions().releasedNumber(id), id);
            assertEquals(GuiCodec.toJson(before), GuiCodec.toJson(t.server.guis().get(id).orElseThrow()), id);
            assertEquals(OpenResult.OK, t.server.openGui(TestServer.PLAYER, id, true), id);
            assertEquals(Protocol.GUI_OPEN, t.last().type(), id);
        }
        assertEquals(List.of(), t.platform.severe);
    }

    @Test
    void loadingTwiceChangesNothing() throws Exception {
        Files.createDirectories(dir.resolve("guis"));
        Files.writeString(dir.resolve("guis/v1.json"), fixture(1));
        TestServer t = startWithOpenPlayer();
        String after = Files.readString(dir.resolve("guis/v1.json"));

        TestServer again = new TestServer(dir);

        assertEquals(1, again.server.versions().versionCount("v1"));
        assertEquals(after, Files.readString(dir.resolve("guis/v1.json")));
        assertEquals(t.server.versions().meta("v1", 1).sha256, again.server.versions().meta("v1", 1).sha256);
    }

    /** Files written by the release before a schema step: index, version file and live file all in the old schema. */
    @Test
    void aSchemaStepIsNotAHandEdit() throws Exception {
        String old = fixture(5);
        Files.createDirectories(dir.resolve("guis"));
        Files.createDirectories(dir.resolve("versions/v5"));
        Files.writeString(dir.resolve("guis/v5.json"), old);
        Files.writeString(dir.resolve("versions/v5/1.json"), old);
        JsonObject tree = com.google.gson.JsonParser.parseString(old).getAsJsonObject();
        String oldHash = Chunks.sha256(tree.toString());
        Files.writeString(dir.resolve("versions/v5/index.json"), "{\"schema\":1,\"next\":2,\"released\":1,\"versions\":["
                + "{\"v\":1,\"message\":\"First\",\"by\":\"u\",\"byName\":\"Ann\",\"at\":\"2026-01-01T00:00:00Z\",\"sha256\":\"" + oldHash + "\",\"title\":\"Schema 5\"}]}");

        TestServer t = startWithOpenPlayer();

        VersionStore versions = t.server.versions();
        assertEquals(1, versions.versionCount("v5"), "no new version only because the format moved on");
        assertEquals(Integer.valueOf(1), versions.releasedNumber("v5"));
        assertEquals("First", versions.meta("v5", 1).message);
        assertEquals(GuiCodec.toJson(GuiCodec.fromJson(old)), GuiCodec.toJson(t.server.guis().get("v5").orElseThrow()));

        // A real hand edit after the upgrade is still noticed
        String edited = Files.readString(dir.resolve("guis/v5.json")).replace("Schema 5", "Edited");
        Files.writeString(dir.resolve("guis/v5.json"), edited);
        TestServer next = new TestServer(dir);
        assertEquals(2, next.server.versions().versionCount("v5"));
        assertEquals(VersionStore.HAND_MESSAGE, next.server.versions().meta("v5", 2).message);
    }

    @Test
    void aGuiFromANewerPluginStaysUntouched() throws Exception {
        Files.createDirectories(dir.resolve("guis"));
        String future = "{\"schema\":" + (GuiDefinition.SCHEMA + 1) + ",\"id\":\"future\",\"newField\":true}";
        Files.writeString(dir.resolve("guis/future.json"), future);

        TestServer t = startWithOpenPlayer();

        assertFalse(t.server.guis().has("future"));
        assertEquals(future, Files.readString(dir.resolve("guis/future.json")));
    }

    @Test
    void anOldClientIsToldSoAndGetsNoFurther() throws Exception {
        TestServer t = new TestServer(dir);
        t.platform.perms.add(Permissions.CREATOR);
        JsonObject hello = new JsonObject();
        hello.addProperty("protocol", Protocol.VERSION - 1);
        t.receive(Protocol.HELLO, hello);

        assertEquals(Protocol.WELCOME, t.last().type());
        assertFalse(t.last().bool("compatible"));
        assertEquals(Protocol.VERSION, t.last().integer("protocol", -1));
        assertFalse(t.server.hasMod(TestServer.PLAYER));

        int sent = t.platform.sent.size();
        t.receive(Protocol.EDITOR_LIST, new JsonObject());
        assertEquals(sent, t.platform.sent.size());
    }
}
