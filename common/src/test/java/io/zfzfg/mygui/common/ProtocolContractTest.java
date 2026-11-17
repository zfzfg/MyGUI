package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a released client and server rely on, written out. When this test fails: if an old client would break,
 * raise {@link Protocol#VERSION} and update docs/ARCHITEKTUR.md. Either way, update the lists here on purpose.
 */
class ProtocolContractTest {
    private static final int VERSION = 7;

    private static final Map<String, String> CONSTANTS = Map.ofEntries(
            Map.entry("NAMESPACE", "mygui"), Map.entry("CHANNEL", "mygui:main"),
            Map.entry("HELLO", "hello"), Map.entry("WELCOME", "welcome"), Map.entry("ERROR", "error"), Map.entry("TOAST", "toast"),
            Map.entry("GUI_OPEN", "gui.open"), Map.entry("GUI_CLOSE", "gui.close"), Map.entry("GUI_UPDATE", "gui.update"),
            Map.entry("GUI_OPEN_URL", "gui.open_url"), Map.entry("GUI_CLICK", "gui.click"), Map.entry("GUI_CLOSED", "gui.closed"),
            Map.entry("GUI_CUSTOM", "gui.custom"), Map.entry("GUI_CUSTOM_RESULT", "gui.custom.result"), Map.entry("GUI_VIEW", "gui.view"),
            Map.entry("TEXTURE_REQUEST", "texture.request"), Map.entry("TEXTURE_CHUNK", "texture.chunk"),
            Map.entry("EDITOR_OPEN", "editor.open"), Map.entry("EDITOR_LIST", "editor.list"), Map.entry("EDITOR_LIST_RESULT", "editor.list.result"),
            Map.entry("EDITOR_LOAD", "editor.load"), Map.entry("EDITOR_LOAD_RESULT", "editor.load.result"), Map.entry("EDITOR_DELETE", "editor.delete"),
            Map.entry("EDITOR_CHUNK", "editor.chunk"), Map.entry("EDITOR_COMMIT", "editor.commit"), Map.entry("EDITOR_SAVED", "editor.saved"),
            Map.entry("EDITOR_REJECTED", "editor.rejected"), Map.entry("EDITOR_ACCESS", "editor.access"), Map.entry("EDITOR_VERSIONS", "editor.versions"),
            Map.entry("EDITOR_VERSIONS_RESULT", "editor.versions.result"), Map.entry("EDITOR_RELEASE", "editor.release"),
            Map.entry("EDITOR_VERSION_DELETE", "editor.version.delete"), Map.entry("EDITOR_SUGGEST", "editor.suggest"),
            Map.entry("EDITOR_SUGGEST_RESULT", "editor.suggest.result"), Map.entry("EDITOR_TEST", "editor.test"),
            Map.entry("EDITOR_RESOLVE", "editor.resolve"), Map.entry("EDITOR_RESET", "editor.reset"), Map.entry("EDITOR_RESOLVE_RESULT", "editor.resolve.result"),
            Map.entry("KEYS_SYNC", "keys.sync"), Map.entry("KEYS_LIST", "keys.list"), Map.entry("KEYS_ACTIVATE", "keys.activate"),
            Map.entry("KEYS_SET", "keys.set"), Map.entry("KEYS_CLEAR", "keys.clear"),
            Map.entry("LOOK_OPEN", "look.open"), Map.entry("LOOK_LIST", "look.list"), Map.entry("LOOK_LIST_RESULT", "look.list.result"),
            Map.entry("LOOK_SET", "look.set"), Map.entry("LOOK_GROUP", "look.group"), Map.entry("LOOK_ALIAS", "look.alias"),
            Map.entry("KIND_GUI", "gui"), Map.entry("KIND_TEXTURE", "texture"), Map.entry("KIND_ACCESS", "access"), Map.entry("KIND_RELEASE", "release"),
            Map.entry("KIND_VERSION_DELETE", "version_delete"), Map.entry("KIND_TEST", "test"), Map.entry("KIND_RESET", "reset"),
            Map.entry("SERVER_PAPER", "paper"), Map.entry("SERVER_FABRIC", "fabric"));

    @Test
    void theProtocolVersionIsTheOneThisContractDescribes() {
        assertEquals(VERSION, Protocol.VERSION, "check the lists in this test against the new version");
    }

    @Test
    void messageNamesDoNotChange() throws Exception {
        Map<String, String> actual = new TreeMap<>();
        for (Field field : Protocol.class.getFields())
            if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())) actual.put(field.getName(), (String) field.get(null));
        assertEquals(new TreeMap<>(CONSTANTS), actual);
    }

    @Test
    void limitsBothSidesAgreeOnDoNotChange() {
        assertEquals(32_000, Limits.MAX_SERVERBOUND_PACKET);
        assertEquals(1024 * 1024, Limits.MAX_CLIENTBOUND_PACKET);
        assertEquals(1024 * 1024, Limits.MAX_INFLATED_BYTES);
        assertEquals(18 * 1024, Limits.CHUNK_RAW_BYTES);
        assertEquals(64, Limits.MAX_CHUNKS);
        assertEquals(1, EnvelopeCodec.FLAG_GZIP);
        assertEquals(8 * 1024, EnvelopeCodec.GZIP_THRESHOLD);
    }

    @Test
    void thePacketFormatDoesNotChange() throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("protocol", VERSION);
        body.addProperty("locale", "de_de");
        byte[] packet = EnvelopeCodec.encode(new Envelope(VERSION, "hello", "r1", body));
        assertEquals(0, packet[0]);
        assertEquals("{\"p\":7,\"t\":\"hello\",\"id\":\"r1\",\"body\":{\"protocol\":7,\"locale\":\"de_de\"}}",
                new String(packet, 1, packet.length - 1, StandardCharsets.UTF_8));
    }

    @Test
    void aPacketFromAnOlderClientStillDecodes() throws Exception {
        String json = "{\"p\":3,\"t\":\"hello\",\"body\":{\"protocol\":3,\"extra\":[1,2]}}";
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        byte[] packet = new byte[utf8.length + 1];
        System.arraycopy(utf8, 0, packet, 1, utf8.length);
        Envelope env = EnvelopeCodec.decode(packet, Limits.MAX_SERVERBOUND_PACKET);
        assertEquals(3, env.protocol());
        assertEquals(3, env.integer("protocol", -1));
        assertNull(env.id());
    }

    @Test
    void chunkBodiesKeepTheirFields() {
        JsonObject chunk = Chunks.split("up", new byte[]{1, 2, 3}).getFirst();
        assertEquals("{\"upload\":\"up\",\"seq\":0,\"total\":1,\"data\":\"AQID\"}", chunk.toString());
    }

    @Test
    void theLargestChunkFitsIntoAServerboundPacket() {
        byte[] data = new byte[Limits.CHUNK_RAW_BYTES];
        new java.util.Random(1).nextBytes(data);
        JsonObject chunk = Chunks.split("x".repeat(32), data).getFirst();
        byte[] packet = EnvelopeCodec.encode(new Envelope(VERSION, Protocol.EDITOR_CHUNK, "r".repeat(64), chunk));
        assertTrue(packet.length < Limits.MAX_SERVERBOUND_PACKET, "packet " + packet.length);
    }

    @Test
    void theLargestUploadsFitIntoTheChunkLimit() {
        assertTrue(Limits.MAX_GUI_JSON_BYTES <= Limits.MAX_CHUNKS * Limits.CHUNK_RAW_BYTES);
        assertTrue(Limits.MAX_TEXTURE_BYTES <= Limits.MAX_CHUNKS * Limits.CHUNK_RAW_BYTES);
    }

    @Test
    void argumentsAreAlwaysAnArray() {
        assertEquals(new JsonArray(), new Envelope(VERSION, "x", null, new JsonObject()).arr("args"));
    }
}
