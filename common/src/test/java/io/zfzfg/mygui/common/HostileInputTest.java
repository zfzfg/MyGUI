package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.validation.ValidationContext;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Anything a client or a text editor produces ends as a valid object or the declared exception, never as another one. */
class HostileInputTest {
    private static void decode(byte[] data, String hint) {
        try {
            EnvelopeCodec.decode(data, Limits.MAX_SERVERBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException expected) {
            // the declared answer
        } catch (Throwable t) {
            throw new AssertionError(hint, t);
        }
    }

    /** Runs what the server and the editor do with a loaded GUI. */
    static void exercise(String json, String hint) {
        try {
            GuiDefinition gui;
            try {
                gui = GuiCodec.fromJson(json);
            } catch (GuiCodec.CodecException expected) {
                return;
            }
            GuiValidator.validate(gui, null, null);
            GuiValidator.validate(gui, new ValidationContext(a -> true, g -> false, () -> true, p -> false, s -> false, h -> false, x -> false));
            GuiCodec.toJson(GuiCodec.copy(gui));
            PreviewView.sample(gui);
            GuiDiff.between(gui, gui);
            GuiDiff.between(null, gui);
            GuiDiff.between(gui, null);
            if (gui.elements != null) {
                ListExpander.expand(gui.elements, e -> List.of(Map.of("name", "n")), key -> "v");
                for (Element element : gui.elements) GuiDiff.tuple(gui, element);
            }
        } catch (Throwable t) {
            throw new AssertionError(hint + "\n" + json, t);
        }
    }

    private static byte[] plainPacket(String json) {
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        byte[] data = new byte[utf8.length + 1];
        System.arraycopy(utf8, 0, data, 1, utf8.length);
        return data;
    }

    @Test
    void randomBytesAreRefused() {
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            byte[] data = new byte[random.nextInt(400)];
            random.nextBytes(data);
            if (data.length > 0) data[0] = (byte) random.nextInt(2);
            decode(data, "seed " + seed);
        }
    }

    @Test
    void damagedPacketsAreRefusedOrRead() {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        body.addProperty("padding", "x".repeat(10_000));
        byte[] plain = EnvelopeCodec.encode(new Envelope(Protocol.VERSION, Protocol.GUI_CLICK, "r", new JsonObject()));
        byte[] zipped = EnvelopeCodec.encode(new Envelope(Protocol.VERSION, Protocol.GUI_CLICK, "r", body));
        assertEquals(EnvelopeCodec.FLAG_GZIP, zipped[0]);
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            byte[] data = (seed % 2 == 0 ? plain : zipped).clone();
            for (int i = 0; i < 1 + random.nextInt(4); i++) data[random.nextInt(data.length)] = (byte) random.nextInt(256);
            decode(data, "seed " + seed);
            decode(java.util.Arrays.copyOf(data, random.nextInt(data.length)), "cut, seed " + seed);
        }
    }

    @Test
    void headerFieldsWithTheWrongTypeAreRefused() {
        for (String json : new String[]{"{}", "[]", "1", "null", "\"x\"", "{\"p\":[],\"t\":\"x\"}", "{\"p\":1}", "{\"p\":1,\"t\":{}}", "{\"p\":\"a\",\"t\":\"x\"}", "{\"p\":1,\"t\":null}",
                "{\"p\":\"7\",\"t\":\"x\"}", "{\"p\":7.9,\"t\":\"x\"}", "{\"p\":true,\"t\":\"x\"}", "{\"p\":null,\"t\":\"x\"}",
                "{\"p\":9999999999,\"t\":\"x\"}", "{\"p\":1e999,\"t\":\"x\"}",
                "{\"p\":7,\"t\":7}", "{\"p\":7,\"t\":true}", "{\"p\":7,\"t\":[]}",
                "{\"p\":7,\"t\":\"x\",\"id\":7}", "{\"p\":7,\"t\":\"x\",\"id\":true}", "{\"p\":7,\"t\":\"x\",\"id\":null}", "{\"p\":7,\"t\":\"x\",\"id\":[]}"})
            assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(plainPacket(json), Limits.MAX_SERVERBOUND_PACKET), json);
    }

    @Test
    void gzipBombStopsAtTheLimit() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(EnvelopeCodec.FLAG_GZIP);
        try (GZIPOutputStream zip = new GZIPOutputStream(out)) {
            zip.write(new byte[Limits.MAX_INFLATED_BYTES * 8]);
        }
        assertTrue(out.size() < Limits.MAX_SERVERBOUND_PACKET, "the bomb has to fit into a packet: " + out.size());
        var e = assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(out.toByteArray(), Limits.MAX_SERVERBOUND_PACKET));
        assertEquals("inflated packet too large", e.getMessage());
    }

    @Test
    void deepNestingIsRefused() {
        for (int depth : new int[]{40, 200, 5_000, 15_000}) {
            String nested = "[".repeat(depth) + "]".repeat(depth);
            assertThrows(EnvelopeCodec.ProtocolException.class,
                    () -> EnvelopeCodec.decode(plainPacket("{\"p\":1,\"t\":\"x\",\"body\":{\"a\":" + nested + "}}"), Limits.MAX_SERVERBOUND_PACKET), "depth " + depth);
            exercise("{\"schema\":6,\"id\":\"x\",\"elements\":" + nested + "}", "depth " + depth);
        }
    }

    @Test
    void deepTreeIsRefusedByFromTree() throws Exception {
        JsonArray nested = new JsonArray();
        for (int i = 0; i < 5_000; i++) {
            JsonArray wrapper = new JsonArray();
            wrapper.add(nested);
            nested = wrapper;
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", 6);
        root.addProperty("id", "x");
        root.add("elements", nested);
        var e = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromTree(root));
        assertEquals("mygui.error.json_invalid", e.key);
        assertEquals("mygui.error.json_invalid",
                assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("{")).key);
        // Normal trees stay unchanged.
        GuiDefinition gui = GuiCodec.fromJson(FuzzGui.RICH);
        assertEquals("rich", GuiCodec.fromTree(GuiCodec.toTree(gui)).id);
    }

    @Test
    void theRichSampleIsValid() throws Exception {
        assertEquals(List.of(), GuiValidator.validate(GuiCodec.fromJson(FuzzGui.RICH), null, null));
    }

    @Test
    void everySingleDamageToAGuiIsHandled() {
        FuzzGui.everySingleDamage(FuzzGui.RICH, json -> exercise(json, "single damage"));
    }

    @Test
    void randomDamageToAGuiIsHandled() {
        for (int seed = 0; seed < FuzzGui.RUNS; seed++)
            exercise(FuzzGui.randomDamage(FuzzGui.RICH, seed, 1 + seed % 12), "seed " + seed);
    }

    @Test
    void textDamageToAGuiIsHandled() {
        for (int seed = 0; seed < FuzzGui.RUNS; seed++) {
            Random random = new Random(seed);
            char[] text = FuzzGui.RICH.toCharArray();
            for (int i = 0; i < 1 + random.nextInt(8); i++) text[random.nextInt(text.length)] = "{}[]\",:0n\\".charAt(random.nextInt(10));
            exercise(new String(text), "seed " + seed);
        }
    }
}
