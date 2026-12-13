package io.zfzfg.mygui.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.math.BigDecimal;

/** Liest und schreibt GUI-Definitionen. Unbekannte Felder werden verworfen. */
public final class GuiCodec {
    // serializeSpecialFloatingPointValues: a crafted commit or a hand-edited file can carry 1e999 or NaN.
    // The validator rejects those with input_bounds, but copy and the save hash run before it and must not throw.
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();
    private static final Gson PRETTY = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().serializeSpecialFloatingPointValues().create();

    private GuiCodec() {}

    public static String toJson(GuiDefinition gui) {
        return GSON.toJson(gui);
    }

    public static String toPrettyJson(GuiDefinition gui) {
        return PRETTY.toJson(gui);
    }

    public static JsonObject toTree(GuiDefinition gui) {
        return GSON.toJsonTree(gui).getAsJsonObject();
    }

    public static GuiDefinition fromJson(String json) throws CodecException {
        try {
            return fromTree(JsonParser.parseString(json));
        } catch (JsonParseException | IllegalStateException | StackOverflowError e) {
            // Files have no depth limit, unlike packets. A tree nested too deeply must not take the caller down.
            throw new CodecException("mygui.error.json_invalid", e instanceof StackOverflowError ? "too deep" : e.getMessage());
        }
    }

    public static GuiDefinition fromTree(JsonElement tree) throws CodecException {
        try {
            if (tree == null || !tree.isJsonObject()) throw new CodecException("mygui.error.json_invalid", "no object");
            JsonObject obj = tree.getAsJsonObject().deepCopy();
            boolean hasSchema = obj.has("schema");
            int schema;
            if (!hasSchema) {
                schema = 0;
            } else {
                // A present schema must be an integral JSON number: getAsInt would parse "9" and truncate 9.9,
                // so a fractional future schema would load as current and later be overwritten by a save.
                if (!(obj.get("schema") instanceof JsonPrimitive field) || !field.isNumber())
                    throw new CodecException("mygui.error.json_invalid", "schema");
                try {
                    var value = new BigDecimal(field.getAsNumber().toString());
                    if (value.stripTrailingZeros().scale() > 0)
                        throw new CodecException("mygui.error.json_invalid", "schema");
                    schema = value.intValueExact();
                } catch (NumberFormatException | ArithmeticException e) {
                    throw new CodecException("mygui.error.json_invalid", "schema");
                }
            }
            // Only a missing field means a schema 0 draft. An explicit 0 or below is a broken file, like in the sibling stores.
            if (hasSchema && schema < 1) throw new CodecException("mygui.error.json_invalid", "schema");
            if (schema > GuiDefinition.SCHEMA) throw new CodecException("mygui.error.schema_newer", String.valueOf(schema));
            obj = SchemaMigrator.migrate(obj, schema);
            checkFieldTypes(obj);
            try {
                GuiDefinition gui = GSON.fromJson(obj, GuiDefinition.class);
                if (gui == null) throw new CodecException("mygui.error.json_invalid", "empty");
                return gui;
            } catch (JsonParseException | IllegalStateException | NumberFormatException | UnsupportedOperationException e) {
                throw new CodecException("mygui.error.json_invalid", e.getMessage());
            }
        } catch (StackOverflowError e) {
            // Direct callers hand us trees the parser never saw. Deep-copying or reading one must not leak past the declared exception.
            throw new CodecException("mygui.error.json_invalid", "too deep");
        }
    }

    // Gson adapters parse "10" as 10, truncate 1.9 to 1, wrap overflowing numbers and read any other
    // string as false, so a hand-edited or plugin file would load silently reinterpreted instead of
    // being reported broken, unlike the schema field above. A present non-null integer or boolean
    // field therefore has to already be one in the JSON tree; missing and null keep loading as before.
    private static void checkFieldTypes(JsonObject obj) throws CodecException {
        requireInts(obj, "refresh");
        if (obj.get("size") instanceof JsonObject size) requireInts(size, "w", "h");
        if (obj.get("elements") instanceof JsonArray elements) {
            for (JsonElement element : elements) {
                if (!(element instanceof JsonObject e)) continue;
                requireInts(e, "step", "maxLength", "rowIndex");
                requireBooleans(e, "checked", "persist", "disabled", "selected", "hidden");
                if (e.get("rect") instanceof JsonObject rect) requireInts(rect, "x", "y", "w", "h");
                if (e.get("style") instanceof JsonObject style) {
                    requireInts(style, "scale");
                    requireBooleans(style, "shadow", "highlightDirty");
                }
                if (e.get("action") instanceof JsonObject action) {
                    requireInts(action, "cooldown");
                    requireBooleans(action, "closeAfter", "confirmDanger");
                }
                if (e.get("list") instanceof JsonObject list)
                    requireInts(list, "limit", "rowHeight", "columns", "columnWidth", "slots");
                if (e.get("stack") instanceof JsonObject stack) requireInts(stack, "gap", "padding");
                if (e.get("anim") instanceof JsonObject anim) requireInts(anim, "duration", "delay");
            }
        }
    }

    private static void requireInts(JsonObject obj, String... fields) throws CodecException {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!(value instanceof JsonPrimitive p) || !p.isNumber())
                throw new CodecException("mygui.error.json_invalid", field);
            try {
                var number = new BigDecimal(p.getAsNumber().toString());
                if (number.stripTrailingZeros().scale() > 0) throw new CodecException("mygui.error.json_invalid", field);
                number.intValueExact();
            } catch (NumberFormatException | ArithmeticException ex) {
                throw new CodecException("mygui.error.json_invalid", field);
            }
        }
    }

    private static void requireBooleans(JsonObject obj, String... fields) throws CodecException {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!(value instanceof JsonPrimitive p) || !p.isBoolean())
                throw new CodecException("mygui.error.json_invalid", field);
        }
    }

    /** Tiefe Kopie über JSON – einfach und für Undo-Schnappschüsse völlig ausreichend. */
    public static GuiDefinition copy(GuiDefinition gui) {
        return GSON.fromJson(GSON.toJsonTree(gui), GuiDefinition.class);
    }

    /** Fehler mit Übersetzungsschlüssel, damit Client und Server ihn in der Spielersprache zeigen können. */
    public static final class CodecException extends Exception {
        public final String key;
        public final String detail;

        public CodecException(String key, String detail) {
            super(key + (detail == null ? "" : ": " + detail));
            this.key = key;
            this.detail = detail;
        }
    }
}
