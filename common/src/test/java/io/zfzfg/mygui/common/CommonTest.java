package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CommonTest {

    static GuiDefinition sample() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.title = "Shop";
        Element b = new Element("btn_buy", ElementType.BUTTON, new Rect(10, 10, 60, 20));
        b.text = "Kaufen";
        b.style.color = "#FF28523D";
        b.action = new Action(ActionType.RUN_CONSOLE, "shop_buy");
        b.playerEditable.add("style.color");
        gui.elements.add(b);
        return gui;
    }

    @Test
    void codecRoundTrip() throws Exception {
        GuiDefinition gui = sample();
        GuiDefinition back = GuiCodec.fromJson(GuiCodec.toJson(gui));
        assertEquals("shop", back.id);
        assertEquals(ActionType.RUN_CONSOLE, back.elements.get(0).action.type);
        assertTrue(GuiCodec.toJson(gui).contains("\"run_console\""));
        assertEquals(GuiCodec.toJson(gui), GuiCodec.toJson(back));
    }

    @Test
    void codecRejectsNewerSchemaAndGarbage() {
        var e = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("{\"schema\":99}"));
        assertEquals("mygui.error.schema_newer", e.key);
        assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("[1,2]"));
        assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("{\"elements\":5}"));
    }

    @Test
    void codecMigratesSchemaZero() throws Exception {
        GuiDefinition gui = GuiCodec.fromJson("{\"id\":\"x\",\"size\":{\"w\":50,\"h\":50}}");
        assertEquals(GuiDefinition.SCHEMA, gui.schema);
    }

    @Test
    void validatorAcceptsSample() {
        assertEquals(List.of(), GuiValidator.validate(sample(), "shop_buy"::equals, id -> true));
    }

    @Test
    void validatorFindsProblems() {
        GuiDefinition gui = sample();
        Element e = gui.elements.get(0);
        e.rect.x = 500;
        e.style.color = "red";
        e.action.ref = "../etc";
        e.playerEditable.add("action.ref");
        Element dup = new Element("btn_buy", ElementType.LABEL, new Rect(0, 0, 5, 5));
        gui.elements.add(dup);
        List<String> keys = GuiValidator.validate(gui, null, null).stream().map(ValidationIssue::key).toList();
        assertTrue(keys.contains("mygui.validation.outside"));
        assertTrue(keys.contains("mygui.validation.color"));
        assertTrue(keys.contains("mygui.validation.action_ref"));
        assertTrue(keys.contains("mygui.validation.player_editable"));
        assertTrue(keys.contains("mygui.validation.element_id_duplicate"));
    }

    @Test
    void validatorChecksWhitelist() {
        List<ValidationIssue> issues = GuiValidator.validate(sample(), ref -> false, id -> true);
        assertEquals("mygui.validation.action_missing", issues.get(0).key());
    }

    @Test
    void idsAndColors() {
        assertTrue(Ids.isValid("shop_1"));
        assertFalse(Ids.isValid("Shop"));
        assertFalse(Ids.isValid("../x"));
        assertEquals("grune_wiese", Ids.sanitize("Grüne Wiese!"));
        assertEquals(0xFF112233, Colors.parse("#112233", 0));
        assertEquals(0x80112233, Colors.parse("#80112233", 0));
        assertEquals("#80112233", Colors.format(0x80112233));
        assertEquals(7, Colors.parse("nope", 7));
    }

    @Test
    void envelopeRoundTripSmallAndGzip() throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        Envelope env = new Envelope(1, Protocol.GUI_CLICK, "r1", body);
        Envelope back = EnvelopeCodec.decode(EnvelopeCodec.encode(env), Limits.MAX_SERVERBOUND_PACKET);
        assertEquals("shop", back.str("gui"));
        assertEquals("r1", back.id());

        JsonObject big = new JsonObject();
        big.addProperty("text", "a".repeat(100_000));
        byte[] encoded = EnvelopeCodec.encode(Envelope.of(Protocol.GUI_OPEN, big));
        assertEquals(EnvelopeCodec.FLAG_GZIP, encoded[0]);
        assertTrue(encoded.length < 2000);
        assertEquals(100_000, EnvelopeCodec.decode(encoded, Limits.MAX_CLIENTBOUND_PACKET).str("text").length());
    }

    @Test
    void envelopeRejectsBadPackets() {
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{0}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{4, '{', '}'}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{0, 'x', 'y'}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[200], 100));
        // Zip-Bombe: 4 MB Nullen komprimieren sich auf wenige KB
        JsonObject huge = new JsonObject();
        huge.addProperty("x", "0".repeat(4 * 1024 * 1024));
        byte[] bomb = EnvelopeCodec.encode(Envelope.of("x", huge));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(bomb, Limits.MAX_SERVERBOUND_PACKET));
        // zu tief verschachtelt
        String deep = "{\"p\":1,\"t\":\"x\",\"body\":" + "{\"a\":".repeat(40) + "1" + "}".repeat(40) + "}";
        byte[] deepBytes = new byte[deep.length() + 1];
        System.arraycopy(deep.getBytes(), 0, deepBytes, 1, deep.length());
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(deepBytes, 10_000));
    }

    @Test
    void chunksRoundTripFitsIntoServerboundLimit() throws Exception {
        byte[] data = new byte[100_000];
        new Random(1).nextBytes(data);
        List<JsonObject> parts = Chunks.split("u1", data);
        ChunkAssembler asm = new ChunkAssembler(2, 1_000_000);
        for (int i = parts.size() - 1; i >= 0; i--) { // Reihenfolge egal
            JsonObject p = parts.get(i);
            byte[] packet = EnvelopeCodec.encode(Envelope.of(Protocol.EDITOR_CHUNK, p));
            assertTrue(packet.length < Limits.MAX_SERVERBOUND_PACKET, "chunk packet " + packet.length);
            asm.accept("u1", p.get("seq").getAsInt(), p.get("total").getAsInt(), p.get("data").getAsString());
        }
        assertArrayEquals(data, asm.complete("u1"));
        assertEquals(Chunks.sha256(data), Chunks.sha256(data.clone()));
    }

    @Test
    void chunkAssemblerEnforcesLimits() throws Exception {
        AtomicLong now = new AtomicLong();
        ChunkAssembler asm = new ChunkAssembler(1, 20_000, now::get);
        asm.accept("a", 0, 2, "AAAA");
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("b", 0, 1, "AAAA"));
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("a", 0, 2, "AAAA")); // doppelt → verworfen
        assertEquals(0, asm.openUploads());
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("c", 0, 999, "AAAA"));
        asm.accept("d", 0, 2, "AAAA");
        now.addAndGet(Limits.UPLOAD_TIMEOUT_MS + 1);
        assertEquals(0, asm.openUploads());
    }
}
