package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every GUI ever saved has to keep loading and keep its look. {@code schema/vN.json} holds a GUI as schema N wrote it,
 * {@code schema/expected/vN.json} what it must become today. Never edit an old {@code vN.json}.
 *
 * <p>After an intended change of the model, review the differences of
 * {@code ./gradlew :common:test -Dmygui.golden.update=true} before committing them.
 */
class SchemaGoldenTest {
    private static String resource(String path) throws IOException {
        try (InputStream in = SchemaGoldenTest.class.getResourceAsStream("/schema/" + path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    void everySchemaLoadsIntoTheExpectedGui() throws Exception {
        for (int version = 0; version <= GuiDefinition.SCHEMA; version++) {
            String source = resource("v" + version + ".json");
            assertNotNull(source, "a new schema needs schema/v" + version + ".json with every new field");
            GuiDefinition gui = GuiCodec.fromJson(source);
            assertEquals(GuiDefinition.SCHEMA, gui.schema, "v" + version);
            assertEquals(List.of(), GuiValidator.validate(gui, null, null), "v" + version);

            String actual = GuiCodec.toPrettyJson(gui) + "\n";
            if (Boolean.getBoolean("mygui.golden.update")) {
                Path file = Path.of("src/test/resources/schema/expected/v" + version + ".json");
                Files.createDirectories(file.getParent());
                Files.writeString(file, actual);
            } else {
                assertEquals(resource("expected/v" + version + ".json"), actual, "v" + version + " changed. See the class comment.");
            }
            assertEquals(GuiCodec.toJson(gui), GuiCodec.toJson(GuiCodec.fromJson(GuiCodec.toJson(gui))), "second round v" + version);
        }
    }

    @Test
    void fixturesDeclareTheirSchemaAndNoneComesFromTheFuture() throws Exception {
        assertFalse(resource("v0.json").contains("\"schema\""), "drafts of schema 0 have no such field");
        for (int version = 1; version <= GuiDefinition.SCHEMA; version++)
            assertTrue(resource("v" + version + ".json").contains("\"schema\": " + version + ","), "v" + version);
        assertNull(resource("v" + (GuiDefinition.SCHEMA + 1) + ".json"), "raise GuiDefinition.SCHEMA and add a SchemaMigrator step");
    }

    /** A field that no fixture uses would not be protected. Generated view fields are the only exceptions. */
    @Test
    void theNewestFixtureUsesEveryField() throws Exception {
        GuiDefinition gui = GuiCodec.fromJson(resource("v" + GuiDefinition.SCHEMA + ".json"));
        List<String> unused = new ArrayList<>();
        check(GuiDefinition.class, List.of(gui), Set.of(), unused);
        check(GuiDefinition.Background.class, List.of(gui.background), Set.of(), unused);
        check(Element.class, gui.elements, Set.of("disabled", "selected", "count", "rowIndex", "rowTemplate"), unused);
        check(Element.Bindings.class, gui.elements.stream().map(e -> e.bind).filter(Objects::nonNull).toList(), Set.of(), unused);
        check(EditPolicy.class, List.of(gui.editPolicy), Set.of(), unused);
        check(Style.class, gui.elements.stream().map(e -> e.style).toList(), Set.of(), unused);
        check(Action.class, gui.elements.stream().map(e -> e.action).filter(Objects::nonNull).toList(), Set.of("inputs"), unused);
        check(Anim.class, gui.elements.stream().map(e -> e.anim).filter(Objects::nonNull).toList(), Set.of(), unused);
        check(Element.ListConfig.class, gui.elements.stream().map(e -> e.list).filter(Objects::nonNull).toList(), Set.of(), unused);
        check(Element.StackConfig.class, gui.elements.stream().map(e -> e.stack).filter(Objects::nonNull).toList(), Set.of(), unused);
        assertEquals(List.of(), unused, "add these to the newest schema/vN.json");
    }

    private static void check(Class<?> type, List<?> objects, Set<String> generated, List<String> unused) throws Exception {
        for (Field field : type.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) || generated.contains(field.getName())) continue;
            boolean used = false;
            for (Object object : objects) used |= field.get(object) != null;
            if (!used) unused.add(type.getSimpleName() + "." + field.getName());
        }
    }

    @Test
    void explicitSchemaZeroOrBelowIsRejectedButAMissingSchemaLoads() throws Exception {
        String draft = resource("v0.json");
        assertFalse(draft.contains("\"schema\""), "drafts of schema 0 have no such field");
        // A missing schema field is a schema 0 draft and migrates as before.
        assertEquals(GuiDefinition.SCHEMA, GuiCodec.fromJson(draft).schema);
        for (int bogus : new int[]{0, -1}) {
            String explicit = draft.replaceFirst("\\{", "{ \"schema\": " + bogus + ",");
            GuiCodec.CodecException error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(explicit), "schema " + bogus);
            assertEquals("mygui.error.json_invalid", error.key, "schema " + bogus);
        }
    }

    @Test
    void nonIntegralSchemaIsRejectedButIntegralNumbersLoad() throws Exception {
        String draft = resource("v0.json");
        assertFalse(draft.contains("\"schema\""), "drafts of schema 0 have no such field");
        // A missing schema still loads as a legacy draft.
        assertEquals(GuiDefinition.SCHEMA, GuiCodec.fromJson(draft).schema);
        // Integral JSON numbers load and migrate as before, with or without a fractional part of zero.
        String current = GuiCodec.toJson(GuiCodec.fromJson(draft.replaceFirst("\\{", "{ \"schema\": " + GuiDefinition.SCHEMA + ",")));
        assertEquals(current, GuiCodec.toJson(GuiCodec.fromJson(draft.replaceFirst("\\{", "{ \"schema\": " + GuiDefinition.SCHEMA + ".0,"))));
        // An integral value above the current schema is still a newer file, not a broken one.
        for (String newer : new String[]{String.valueOf(GuiDefinition.SCHEMA + 1), (GuiDefinition.SCHEMA + 1) + ".0"}) {
            String explicit = draft.replaceFirst("\\{", "{ \"schema\": " + newer + ",");
            GuiCodec.CodecException error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(explicit), "schema " + newer);
            assertEquals("mygui.error.schema_newer", error.key, "schema " + newer);
        }
        // String, fractional and boolean schemas are broken files, even when getAsInt would parse or truncate them to a supported version.
        for (String bogus : new String[]{"\"" + GuiDefinition.SCHEMA + "\"", GuiDefinition.SCHEMA + ".9", GuiDefinition.SCHEMA + ".5", "true", "false", "null"}) {
            String explicit = draft.replaceFirst("\\{", "{ \"schema\": " + bogus + ",");
            GuiCodec.CodecException error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(explicit), "schema " + bogus);
            assertEquals("mygui.error.json_invalid", error.key, "schema " + bogus);
        }
    }

    // Like the schema field above: Gson would parse, truncate or wrap these, so they are broken files.
    // The exhaustive sweep over every integer and boolean field is in HostileInputTest.
    @Test
    void wrongTypedIntegerAndBooleanFieldsAreRejectedButIntegralNumbersLoad() throws Exception {
        String source = resource("v" + GuiDefinition.SCHEMA + ".json");
        String expected = GuiCodec.toJson(GuiCodec.fromJson(source));

        JsonObject integral = JsonParser.parseString(source).getAsJsonObject();
        integral.add("refresh", new JsonPrimitive(new BigDecimal("5.0")));
        assertEquals(expected, GuiCodec.toJson(GuiCodec.fromJson(integral.toString())));
        JsonObject missing = JsonParser.parseString(source).getAsJsonObject();
        missing.remove("refresh");
        assertDoesNotThrow(() -> GuiCodec.fromJson(missing.toString()));
        JsonObject nullValue = JsonParser.parseString(source).getAsJsonObject();
        nullValue.add("refresh", JsonNull.INSTANCE);
        assertDoesNotThrow(() -> GuiCodec.fromJson(nullValue.toString()));

        for (String bad : new String[]{"\"5\"", "5.5", "9999999999", "true"}) {
            JsonObject broken = JsonParser.parseString(source).getAsJsonObject();
            broken.add("refresh", JsonParser.parseString(bad));
            GuiCodec.CodecException error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(broken.toString()), "refresh " + bad);
            assertEquals("mygui.error.json_invalid", error.key, "refresh " + bad);
        }
        // A boolean written as text must not quietly become true or, for any other text, false.
        for (String bad : new String[]{"\"true\"", "\"junk\"", "1"}) {
            JsonObject broken = JsonParser.parseString(source).getAsJsonObject();
            broken.getAsJsonArray("elements").get(1).getAsJsonObject().add("hidden", JsonParser.parseString(bad));
            GuiCodec.CodecException error = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson(broken.toString()), "hidden " + bad);
            assertEquals("mygui.error.json_invalid", error.key, "hidden " + bad);
        }
    }

    @Test
    void oldBackgroundsKeepTheirLook() throws Exception {
        // Without a design a missing colour meant the default
        GuiDefinition.Background draft = GuiCodec.fromJson(resource("v0.json")).background;
        assertEquals("#F01A222D", draft.color);
        assertEquals(GuiDefinition.Background.DEFAULT_BORDER, draft.border);
        // Under a design the default colours were noise, an own colour stays
        assertNull(GuiCodec.fromJson(resource("v5.json")).background.color);
        assertEquals("#FF101010", GuiCodec.fromJson(resource("v6.json")).background.color);
    }

    @Test
    void oldListsKeepTheirDefaults() throws Exception {
        for (int version = 4; version <= GuiDefinition.SCHEMA; version++) {
            Element.ListConfig list = GuiCodec.fromJson(resource("v" + version + ".json")).find("default").orElseThrow().list;
            assertEquals(10, list.limit, "v" + version);
            assertEquals(16, list.rowHeight, "v" + version);
        }
    }
}
