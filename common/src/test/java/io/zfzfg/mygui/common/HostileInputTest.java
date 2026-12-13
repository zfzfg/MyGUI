package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.validation.ValidationContext;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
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
                "{\"p\":7,\"t\":\"x\",\"id\":7}", "{\"p\":7,\"t\":\"x\",\"id\":true}", "{\"p\":7,\"t\":\"x\",\"id\":null}", "{\"p\":7,\"t\":\"x\",\"id\":[]}",
                "{\"p\":7,\"t\":\"hello\",\"body\":[]}", "{\"p\":7,\"t\":\"hello\",\"body\":\"x\"}", "{\"p\":7,\"t\":\"hello\",\"body\":null}",
                "{\"p\":7,\"t\":\"hello\",\"body\":42}", "{\"p\":7,\"t\":\"hello\",\"body\":true}"})
            assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(plainPacket(json), Limits.MAX_SERVERBOUND_PACKET), json);
        // An absent body still decodes to an empty object, as does an object body.
        assertDoesNotThrow(() -> assertTrue(EnvelopeCodec.decode(plainPacket("{\"p\":7,\"t\":\"hello\"}"), Limits.MAX_SERVERBOUND_PACKET).body().isEmpty()));
        assertDoesNotThrow(() -> assertTrue(EnvelopeCodec.decode(plainPacket("{\"p\":7,\"t\":\"hello\",\"body\":{}}"), Limits.MAX_SERVERBOUND_PACKET).body().isEmpty()));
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

    // Gson reads "10" as 10, 1.9 as 1, a too-large number wrapped and any other string as false.
    // A present integer or boolean field in a hand-edited or plugin file must be broken instead.
    @Test
    void wrongTypedIntegerAndBooleanGuiFieldsAreRejected() {
        Function<JsonObject, JsonObject> root = gui -> gui;
        Function<JsonObject, JsonObject> size = gui -> gui.getAsJsonObject("size");
        Function<JsonObject, JsonObject> panel = gui -> richElement(gui, "panel");
        Function<JsonObject, JsonObject> rect = gui -> panel.apply(gui).getAsJsonObject("rect");
        Function<JsonObject, JsonObject> style = gui -> panel.apply(gui).getAsJsonObject("style");
        Function<JsonObject, JsonObject> anim = gui -> panel.apply(gui).getAsJsonObject("anim");
        Function<JsonObject, JsonObject> slider = gui -> richElement(gui, "slider");
        Function<JsonObject, JsonObject> action = gui -> richElement(gui, "run").getAsJsonObject("action");
        Function<JsonObject, JsonObject> list = gui -> richElement(gui, "list").getAsJsonObject("list");
        Function<JsonObject, JsonObject> stack = gui -> {
            JsonObject p = panel.apply(gui);
            if (!p.has("stack") || p.get("stack").isJsonNull()) p.add("stack", new JsonObject());
            return p.getAsJsonObject("stack");
        };
        wrongIntRejected("refresh", root, "refresh");
        wrongIntRejected("size", size, "w");
        wrongIntRejected("size", size, "h");
        for (String field : List.of("x", "y", "w", "h")) wrongIntRejected("rect", rect, field);
        for (String field : List.of("step", "maxLength", "rowIndex")) wrongIntRejected("element", slider, field);
        wrongIntRejected("style", style, "scale");
        wrongIntRejected("action", action, "cooldown");
        for (String field : List.of("limit", "rowHeight", "columns", "columnWidth", "slots")) wrongIntRejected("list", list, field);
        for (String field : List.of("gap", "padding")) wrongIntRejected("stack", stack, field);
        for (String field : List.of("duration", "delay")) wrongIntRejected("anim", anim, field);

        for (String field : List.of("checked", "persist", "disabled", "selected", "hidden")) wrongBooleanRejected("element", slider, field);
        for (String field : List.of("shadow", "highlightDirty")) wrongBooleanRejected("style", style, field);
        for (String field : List.of("closeAfter", "confirmDanger")) wrongBooleanRejected("action", action, field);
    }

    // Gson reads 42 as "42" and true as "true" for a text field, "5" as 5.0 for a slider bound and
    // an unknown enum id as null, which a later copy turns into the default element or action type.
    // A present text, number or enum field in a hand-edited or plugin file must be broken instead.
    @Test
    void wrongTypedStringNumberAndEnumGuiFieldsAreRejected() {
        Function<JsonObject, JsonObject> root = gui -> gui;
        Function<JsonObject, JsonObject> background = gui -> gui.getAsJsonObject("background");
        Function<JsonObject, JsonObject> panel = gui -> richElement(gui, "panel");
        Function<JsonObject, JsonObject> style = gui -> panel.apply(gui).getAsJsonObject("style");
        Function<JsonObject, JsonObject> anim = gui -> panel.apply(gui).getAsJsonObject("anim");
        Function<JsonObject, JsonObject> slider = gui -> richElement(gui, "slider");
        Function<JsonObject, JsonObject> action = gui -> richElement(gui, "run").getAsJsonObject("action");
        Function<JsonObject, JsonObject> list = gui -> richElement(gui, "list").getAsJsonObject("list");
        Function<JsonObject, JsonObject> bind = gui -> {
            JsonObject s = slider.apply(gui);
            if (!s.has("bind") || s.get("bind").isJsonNull()) s.add("bind", new JsonObject());
            return s.getAsJsonObject("bind");
        };
        Function<JsonObject, JsonObject> stack = gui -> {
            JsonObject p = panel.apply(gui);
            if (!p.has("stack") || p.get("stack").isJsonNull()) p.add("stack", new JsonObject());
            return p.getAsJsonObject("stack");
        };
        Function<JsonObject, JsonObject> editPolicy = gui -> {
            if (!gui.has("editPolicy") || gui.get("editPolicy").isJsonNull()) gui.add("editPolicy", new JsonObject());
            return gui.getAsJsonObject("editPolicy");
        };

        for (String field : List.of("id", "title")) wrongStringRejected("root", root, field);
        for (String field : List.of("color", "color2", "border", "texture", "skin")) wrongStringRejected("background", background, field);
        for (String field : List.of("id", "text", "placeholder", "inputType", "count", "item", "tooltip", "hoverSound",
                "clickSound", "group", "parent", "rowTemplate", "stackIn")) wrongStringRejected("element", slider, field);
        for (String field : List.of("color", "hoverColor", "textColor", "hoverTextColor", "border", "align", "icon",
                "color2", "fit", "skin", "variant", "selectedColor", "barColor")) wrongStringRejected("style", style, field);
        for (String field : List.of("ref", "command", "url", "permission", "confirm", "confirmYes", "confirmNo",
                "feedback", "whenDenied")) wrongStringRejected("action", action, field);
        for (String field : List.of("source", "emptyText")) wrongStringRejected("list", list, field);
        wrongStringRejected("anim", anim, "preset");
        for (String field : List.of("value", "min", "max", "visible", "item", "icon", "selected", "selectedValue",
                "enabled", "variant", "count")) wrongStringRejected("bind", bind, field);
        wrongStringRejected("stack", stack, "dir");

        for (String field : List.of("min", "max", "value")) wrongNumberRejected("element", slider, field);

        wrongStringListRejected("element", panel, "playerEditable");
        wrongStringListRejected("action", action, "more");
        wrongStringListRejected("action", action, "inputs");
        for (String field : List.of("gui", "defaults", "zones")) wrongStringListRejected("editPolicy", editPolicy, field);
        wrongArgsRejected("action", action);
        wrongPolicyElementsRejected("editPolicy", editPolicy);

        wrongEnumRejected("element", slider, "type",
                List.of("panel", "PANEL", "label", "LABEL", "button", "BUTTON", "image", "IMAGE", "toggle", "TOGGLE",
                        "slider", "SLIDER", "text_input", "TEXT_INPUT", "item", "ITEM", "scroll", "SCROLL", "progress", "PROGRESS"));
        wrongEnumRejected("action", action, "type",
                List.of("open_gui", "OPEN_GUI", "close", "CLOSE", "open_url", "OPEN_URL", "run_player", "RUN_PLAYER",
                        "run_console", "RUN_CONSOLE", "call", "CALL"));
    }

    private static JsonObject richTree() {
        return JsonParser.parseString(FuzzGui.RICH).getAsJsonObject();
    }

    private static JsonObject richElement(JsonObject gui, String id) {
        for (JsonElement element : gui.getAsJsonArray("elements"))
            if (element instanceof JsonObject e && id.equals(e.get("id") != null && e.get("id").isJsonPrimitive() ? e.get("id").getAsString() : null)) return e;
        throw new AssertionError("no element " + id);
    }

    private static void wrongIntRejected(String label, Function<JsonObject, JsonObject> at, String field) {
        for (JsonElement bad : List.of(new JsonPrimitive("10"), new JsonPrimitive(1.9), new JsonPrimitive(9_999_999_999L),
                new JsonPrimitive(true), new JsonObject(), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        // An integral number with a zero fraction, null and a missing field load as before.
        JsonObject integral = richTree();
        at.apply(integral).add(field, new JsonPrimitive(new BigDecimal("10.0")));
        assertDoesNotThrow(() -> GuiCodec.fromJson(integral.toString()), label + "." + field + " = 10.0");
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static void wrongBooleanRejected(String label, Function<JsonObject, JsonObject> at, String field) {
        for (JsonElement bad : List.of(new JsonPrimitive("true"), new JsonPrimitive("junk"), new JsonPrimitive(1),
                new JsonPrimitive(0), new JsonObject(), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        for (boolean valid : new boolean[]{true, false}) {
            JsonObject gui = richTree();
            at.apply(gui).addProperty(field, valid);
            assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + valid);
        }
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static void wrongStringRejected(String label, Function<JsonObject, JsonObject> at, String field) {
        for (JsonElement bad : List.of(new JsonPrimitive(42), new JsonPrimitive(1.5), new JsonPrimitive(true),
                new JsonObject(), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        JsonObject text = richTree();
        at.apply(text).addProperty(field, "x");
        assertDoesNotThrow(() -> GuiCodec.fromJson(text.toString()), label + "." + field + " = text");
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static void wrongNumberRejected(String label, Function<JsonObject, JsonObject> at, String field) {
        for (JsonElement bad : List.of(new JsonPrimitive("5"), new JsonPrimitive(true), new JsonObject(), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        // The special doubles survive the codec as before; the validator rejects them with input_bounds.
        for (JsonElement valid : List.of(new JsonPrimitive(5), new JsonPrimitive(2.5), new JsonPrimitive("NaN"),
                new JsonPrimitive("Infinity"), new JsonPrimitive("-Infinity"))) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, valid.deepCopy());
            assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + valid);
        }
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static void wrongEnumRejected(String label, Function<JsonObject, JsonObject> at, String field, List<String> valid) {
        for (JsonElement bad : List.of(new JsonPrimitive("bogus"), new JsonPrimitive(""), new JsonPrimitive(123),
                new JsonPrimitive(true), new JsonObject(), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        for (String name : valid) {
            JsonObject gui = richTree();
            at.apply(gui).addProperty(field, name);
            assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + name);
        }
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static void wrongStringListRejected(String label, Function<JsonObject, JsonObject> at, String field) {
        List<JsonElement> bads = new java.util.ArrayList<>(List.of(new JsonPrimitive(42), new JsonPrimitive("x"),
                new JsonPrimitive(true), new JsonObject()));
        for (JsonElement entry : List.of(new JsonPrimitive(42), new JsonPrimitive(true), new JsonObject(), new JsonArray())) {
            JsonArray array = new JsonArray();
            array.add(entry.deepCopy());
            bads.add(array);
        }
        for (JsonElement bad : bads) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + "." + field + " = " + bad);
        }
        // Text entries, an empty list, a null entry and a null or missing field load as before.
        for (JsonElement valid : List.of(stringArray("x"), new JsonArray())) {
            JsonObject gui = richTree();
            at.apply(gui).add(field, valid.deepCopy());
            assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + "." + field + " = " + valid);
        }
        JsonObject nullEntry = richTree();
        JsonArray withNull = new JsonArray();
        withNull.add(JsonNull.INSTANCE);
        at.apply(nullEntry).add(field, withNull);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullEntry.toString()), label + "." + field + " = [null]");
        JsonObject nullValue = richTree();
        at.apply(nullValue).add(field, JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + "." + field + " = null");
        JsonObject missing = richTree();
        at.apply(missing).remove(field);
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + "." + field + " missing");
    }

    private static JsonArray stringArray(String value) {
        JsonArray array = new JsonArray();
        array.add(value);
        return array;
    }

    private static void wrongArgsRejected(String label, Function<JsonObject, JsonObject> at) {
        List<JsonElement> bads = new java.util.ArrayList<>(List.of(new JsonPrimitive(42), new JsonPrimitive("x"),
                new JsonPrimitive(true), new JsonArray()));
        for (JsonElement value : List.of(new JsonPrimitive(42), new JsonPrimitive(true), new JsonObject(), new JsonArray())) {
            JsonObject args = new JsonObject();
            args.add("k", value.deepCopy());
            bads.add(args);
        }
        for (JsonElement bad : bads) {
            JsonObject gui = richTree();
            at.apply(gui).add("args", bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + ".args = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + ".args = " + bad);
        }
        JsonObject text = new JsonObject();
        text.addProperty("k", "v");
        JsonObject gui = richTree();
        at.apply(gui).add("args", text);
        assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + ".args = text");
        JsonObject nullValue = richTree();
        at.apply(nullValue).add("args", JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + ".args = null");
        JsonObject missing = richTree();
        at.apply(missing).remove("args");
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + ".args missing");
    }

    private static void wrongPolicyElementsRejected(String label, Function<JsonObject, JsonObject> at) {
        List<JsonElement> bads = new java.util.ArrayList<>(List.of(new JsonPrimitive(42), new JsonPrimitive("x"), new JsonArray()));
        for (JsonElement value : List.of(new JsonPrimitive(42), new JsonPrimitive("text"), new JsonPrimitive(true), new JsonObject())) {
            JsonObject elements = new JsonObject();
            elements.add("b", value.deepCopy());
            bads.add(elements);
        }
        JsonObject badEntry = new JsonObject();
        JsonArray entry = new JsonArray();
        entry.add(new JsonPrimitive(42));
        badEntry.add("b", entry);
        bads.add(badEntry);
        for (JsonElement bad : bads) {
            JsonObject gui = richTree();
            at.apply(gui).add("elements", bad.deepCopy());
            var error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(gui.toString()), label + ".elements = " + bad);
            assertEquals("mygui.error.json_invalid", error.key, label + ".elements = " + bad);
        }
        JsonObject valid = new JsonObject();
        valid.add("b", stringArray("text"));
        JsonObject gui = richTree();
        at.apply(gui).add("elements", valid);
        assertDoesNotThrow(() -> GuiCodec.fromJson(gui.toString()), label + ".elements = text");
        JsonObject nullValue = richTree();
        at.apply(nullValue).add("elements", JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()), label + ".elements = null");
        JsonObject missing = richTree();
        at.apply(missing).remove("elements");
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()), label + ".elements missing");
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
