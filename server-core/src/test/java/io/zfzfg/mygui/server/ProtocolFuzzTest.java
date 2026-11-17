package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.OpenResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.FuzzGui;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Every message, every role, damaged bodies: nothing may fail inside the core, and no one without rights changes a file. */
class ProtocolFuzzTest {
    /** Every message a client can send. {@link PermissionMatrixTest} checks that the list is complete. */
    static final List<String> SERVERBOUND = List.of(
            Protocol.HELLO, Protocol.GUI_CLICK, Protocol.GUI_CLOSED, Protocol.GUI_CUSTOM, Protocol.GUI_VIEW, Protocol.TEXTURE_REQUEST,
            Protocol.EDITOR_LIST, Protocol.EDITOR_LOAD, Protocol.EDITOR_DELETE, Protocol.EDITOR_CHUNK, Protocol.EDITOR_COMMIT,
            Protocol.EDITOR_ACCESS, Protocol.EDITOR_VERSIONS, Protocol.EDITOR_RELEASE, Protocol.EDITOR_VERSION_DELETE,
            Protocol.EDITOR_SUGGEST, Protocol.EDITOR_TEST, Protocol.EDITOR_RESOLVE, Protocol.EDITOR_RESET,
            Protocol.LOOK_LIST, Protocol.LOOK_SET, Protocol.LOOK_GROUP, Protocol.LOOK_ALIAS,
            Protocol.KEYS_LIST, Protocol.KEYS_ACTIVATE, Protocol.KEYS_SET, Protocol.KEYS_CLEAR);

    private static final List<String> KEYS = List.of("gui", "element", "upload", "seq", "total", "data", "kind", "sha256", "version", "versions",
            "hashes", "path", "value", "message", "mode", "permission", "release", "force", "baseVersion", "protocol", "locale", "text", "command",
            "as", "index", "rowIndex", "row", "old", "modVersion", "values", "persist", "keys");

    private static final List<JsonElement> VALUES = List.of(JsonNull.INSTANCE, new JsonPrimitive(""), new JsonPrimitive("rich"), new JsonPrimitive("shop"),
            new JsonPrimitive("run"), new JsonPrimitive("../../evil"), new JsonPrimitive("CON"), new JsonPrimitive("x".repeat(3000)), new JsonPrimitive("gui"),
            new JsonPrimitive("texture"), new JsonPrimitive("permission"), new JsonPrimitive(-1), new JsonPrimitive(0), new JsonPrimitive(1), new JsonPrimitive(Integer.MAX_VALUE),
            new JsonPrimitive(Long.MAX_VALUE), new JsonPrimitive(1.5), new JsonPrimitive(true), new JsonArray(), new JsonObject(),
            JsonParser.parseString("[\"rich\",1,null,{},[]]"), JsonParser.parseString("{\"a\":{\"b\":1}}"), new JsonPrimitive("A".repeat(64)));

    private static final Map<String, List<String>> ROLES = Map.of(
            "none", List.of(),
            "creator", List.of(Permissions.CREATOR),
            "manager", List.of(Permissions.MANAGE),
            "versions", List.of(Permissions.VERSIONS),
            "everything", List.of(Permissions.CREATOR, Permissions.MANAGE, Permissions.VERSIONS, Permissions.COMMAND_CONSOLE,
                    Permissions.USE_ALL, Permissions.CUSTOMIZE, Permissions.PUBLIC, Permissions.ADMIN));

    @TempDir
    Path temp;
    String rich;

    private TestServer serverFor(String role) throws Exception {
        Path data = temp.resolve(role).resolve("data");
        TestServer t = new TestServer(data);
        t.platform.commandAccess.put("warp", CommandAccess.OK);
        t.server.dataSources().register(new TestSource());
        t.platform.perms.addAll(ROLES.get("everything"));
        t.hello();
        t.upload(Protocol.KIND_TEXTURE, MyGuiServerTest.png(16, 16), null);
        rich = FuzzGui.RICH.replace(FuzzGui.RICH_ICON, t.last().str("hash"));
        t.upload(Protocol.KIND_GUI, rich.getBytes(StandardCharsets.UTF_8), release());
        assertEquals(Protocol.EDITOR_SAVED, t.last().type(), t.last().body().toString());
        t.platform.perms.clear();
        t.platform.perms.addAll(ROLES.get(role));
        t.server.openGui(TestServer.PLAYER, "rich", false);
        return t;
    }

    private static JsonObject release() {
        JsonObject extra = new JsonObject();
        extra.addProperty("release", true);
        return extra;
    }

    private static JsonObject randomBody(Random random) {
        JsonObject body = new JsonObject();
        for (int i = random.nextInt(6); i > 0; i--) body.add(KEYS.get(random.nextInt(KEYS.size())), VALUES.get(random.nextInt(VALUES.size())));
        return body;
    }

    /** Relative path to file content of everything below the data folder. */
    private static Map<String, String> snapshot(Path dir) throws IOException {
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path file : walk.filter(Files::isRegularFile).toList())
                files.put(dir.relativize(file).toString(), new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1));
        }
        return files;
    }

    private static List<String> topLevel(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.map(p -> p.getFileName().toString()).toList();
        }
    }

    @Test
    void damagedBodiesNeverFailInsideTheCore() throws Exception {
        for (String role : ROLES.keySet()) {
            TestServer t = serverFor(role);
            for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
                Random random = new Random(seed);
                for (String type : SERVERBOUND) {
                    JsonObject body = randomBody(random);
                    t.receive(type, body);
                    assertEquals(List.of(), t.platform.severe, role + " " + type + " seed " + seed + " " + body);
                }
                if (seed % 20 == 0) t.server.tick();
            }
            assertEquals(List.of("data"), topLevel(temp.resolve(role)), "nothing may land outside the data folder");
        }
    }

    @Test
    void withoutRightsNoFileChanges() throws Exception {
        TestServer t = serverFor("none");
        Map<String, String> before = snapshot(t.dir);
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            for (String type : SERVERBOUND) t.receive(type, randomBody(random));
            t.upload(Protocol.KIND_GUI, rich.getBytes(StandardCharsets.UTF_8), release());
        }
        assertEquals(before, snapshot(t.dir));
    }

    @Test
    void damagedGuiUploadsAreSavedOnlyWhenTheyAreValid() throws Exception {
        TestServer t = serverFor("everything");
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            String json = FuzzGui.randomDamage(rich, seed, 1 + seed % 6);
            JsonObject extra = release();
            extra.addProperty("force", true);
            t.upload(Protocol.KIND_GUI, json.getBytes(StandardCharsets.UTF_8), extra);
            assertEquals(List.of(), t.platform.severe, "seed " + seed + "\n" + json);
            assertTrue(List.of(Protocol.EDITOR_SAVED, Protocol.EDITOR_REJECTED, Protocol.ERROR).contains(t.last().type()), "seed " + seed);
        }
        // Whatever got through can be read again and opened
        TestServer restarted = new TestServer(t.dir);
        restarted.platform.perms.addAll(ROLES.get("everything"));
        restarted.hello();
        for (String id : restarted.server.guis().ids()) {
            GuiCodec.toJson(restarted.server.guis().get(id).orElseThrow());
            assertEquals(OpenResult.OK, restarted.server.openGui(TestServer.PLAYER, id, false));
        }
        assertEquals(List.of(), restarted.platform.severe);
    }

    @Test
    void everyPacketBeforeTheHandshakeIsIgnored() throws Exception {
        TestServer t = new TestServer(temp.resolve("nohello"));
        t.platform.perms.addAll(ROLES.get("everything"));
        for (String type : SERVERBOUND) {
            if (type.equals(Protocol.HELLO)) continue;
            t.receive(type, new JsonObject());
        }
        assertTrue(t.platform.sent.isEmpty());
    }

    private static final class TestSource implements DataSource {
        public String name() { return "online"; }
        public List<Map<String, String>> fetch(java.util.UUID player, int limit) { return List.of(Map.of("name", "a")); }
    }
}
