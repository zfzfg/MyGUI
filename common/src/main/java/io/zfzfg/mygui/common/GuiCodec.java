package io.zfzfg.mygui.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.SerializedName;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Liest und schreibt GUI-Definitionen. Unbekannte Felder werden verworfen. */
public final class GuiCodec {
    // serializeSpecialFloatingPointValues: a crafted commit or a hand-edited file can carry 1e999 or NaN.
    // The validator rejects those with input_bounds, but copy and the save hash run before it and must not throw.
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();
    private static final Gson PRETTY = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().serializeSpecialFloatingPointValues().create();
    // serializeNulls: a copy must keep null map entries (null list entries already stay), or a null
    // call arg would vanish instead of being reported by the validator and the click check.
    private static final Gson COPY = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().serializeNulls().create();
    // Gson reads both the serialized id and the constant name, so both name the constant in checkFieldTypes.
    private static final Set<String> ELEMENT_TYPE_NAMES = enumNames(ElementType.class);
    private static final Set<String> ACTION_TYPE_NAMES = enumNames(ActionType.class);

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
    // string as false, read 42 as "42" for a text field and "5" as 5.0 for a number field, and turn an
    // unknown enum id into null, so a hand-edited or plugin file would load silently reinterpreted
    // instead of being reported broken, unlike the schema field above. A present non-null field
    // therefore has to already have its JSON type in the tree, and an element or action type has to
    // name a known constant; missing and null keep loading as before.
    private static void checkFieldTypes(JsonObject obj) throws CodecException {
        requireInts(obj, "refresh");
        requireStrings(obj, "id", "title");
        if (obj.get("size") instanceof JsonObject size) requireInts(size, "w", "h");
        if (obj.get("background") instanceof JsonObject background)
            requireStrings(background, "color", "color2", "border", "texture", "skin");
        if (obj.get("editPolicy") instanceof JsonObject policy) {
            requireStringList(policy, "gui");
            requireStringList(policy, "defaults");
            requireStringList(policy, "zones");
            JsonElement policyElements = policy.get("elements");
            if (policyElements != null && !policyElements.isJsonNull()) {
                if (!(policyElements instanceof JsonObject grouped))
                    throw new CodecException("mygui.error.json_invalid", "elements");
                for (var groupedEntry : grouped.entrySet()) requireStringEntries(groupedEntry.getValue(), "elements");
            }
        }
        if (obj.get("elements") instanceof JsonArray elements) {
            for (JsonElement element : elements) {
                if (!(element instanceof JsonObject e)) continue;
                requireInts(e, "step", "maxLength", "rowIndex");
                requireBooleans(e, "checked", "persist", "disabled", "selected", "hidden");
                requireStrings(e, "id", "text", "placeholder", "inputType", "count", "item", "tooltip", "hoverSound",
                        "clickSound", "group", "parent", "rowTemplate", "stackIn");
                requireNumbers(e, "min", "max", "value");
                requireEnum(e, "type", ELEMENT_TYPE_NAMES);
                requireStringList(e, "playerEditable");
                if (e.get("rect") instanceof JsonObject rect) requireInts(rect, "x", "y", "w", "h");
                if (e.get("style") instanceof JsonObject style) {
                    requireInts(style, "scale");
                    requireBooleans(style, "shadow", "highlightDirty");
                    requireStrings(style, "color", "hoverColor", "textColor", "hoverTextColor", "border", "align",
                            "icon", "color2", "fit", "skin", "variant", "selectedColor", "barColor");
                }
                if (e.get("action") instanceof JsonObject action) {
                    requireInts(action, "cooldown");
                    requireBooleans(action, "closeAfter", "confirmDanger");
                    requireStrings(action, "ref", "command", "url", "permission", "confirm", "confirmYes", "confirmNo",
                            "feedback", "whenDenied");
                    requireEnum(action, "type", ACTION_TYPE_NAMES);
                    requireStringList(action, "more");
                    requireStringList(action, "inputs");
                    JsonElement args = action.get("args");
                    if (args != null && !args.isJsonNull()) {
                        if (!(args instanceof JsonObject values))
                            throw new CodecException("mygui.error.json_invalid", "args");
                        for (var arg : values.entrySet()) requireStringValue(arg.getValue(), "args");
                    }
                }
                if (e.get("list") instanceof JsonObject list) {
                    requireInts(list, "limit", "rowHeight", "columns", "columnWidth", "slots");
                    requireStrings(list, "source", "emptyText");
                }
                if (e.get("stack") instanceof JsonObject stack) {
                    requireInts(stack, "gap", "padding");
                    requireStrings(stack, "dir");
                }
                if (e.get("anim") instanceof JsonObject anim) {
                    requireInts(anim, "duration", "delay");
                    requireStrings(anim, "preset");
                }
                if (e.get("bind") instanceof JsonObject bind)
                    requireStrings(bind, "value", "min", "max", "visible", "item", "icon", "selected", "selectedValue",
                            "enabled", "variant", "count");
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

    private static void requireStrings(JsonObject obj, String... fields) throws CodecException {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            requireStringValue(value, field);
        }
    }

    private static void requireStringValue(JsonElement value, String field) throws CodecException {
        if (value.isJsonNull()) return;
        if (!(value instanceof JsonPrimitive p) || !p.isString())
            throw new CodecException("mygui.error.json_invalid", field);
    }

    private static void requireNumbers(JsonObject obj, String... fields) throws CodecException {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!(value instanceof JsonPrimitive p)) throw new CodecException("mygui.error.json_invalid", field);
            // Gson writes the special doubles as bare NaN/Infinity words, which the tree parser stores as
            // text. Those survive the codec so the validator can reject them with input_bounds.
            if (p.isNumber() || (p.isString() && isSpecialDouble(p.getAsString()))) continue;
            throw new CodecException("mygui.error.json_invalid", field);
        }
    }

    private static boolean isSpecialDouble(String text) {
        return text.equals("NaN") || text.equals("Infinity") || text.equals("-Infinity");
    }

    private static void requireStringList(JsonObject obj, String field) throws CodecException {
        JsonElement value = obj.get(field);
        if (value == null || value.isJsonNull()) return;
        requireStringEntries(value, field);
    }

    // A null entry stays a null entry, as before; any other entry has to be text.
    private static void requireStringEntries(JsonElement value, String field) throws CodecException {
        if (value.isJsonNull()) return;
        if (!(value instanceof JsonArray entries))
            throw new CodecException("mygui.error.json_invalid", field);
        for (JsonElement entry : entries) requireStringValue(entry, field);
    }

    private static <E extends Enum<E>> Set<String> enumNames(Class<E> type) {
        Set<String> names = new HashSet<>();
        for (E constant : type.getEnumConstants()) {
            names.add(constant.name());
            try {
                SerializedName serialized = type.getField(constant.name()).getAnnotation(SerializedName.class);
                if (serialized != null) {
                    names.add(serialized.value());
                    names.addAll(List.of(serialized.alternate()));
                }
            } catch (NoSuchFieldException | SecurityException ignored) {
                // The constant name alone still names the constant.
            }
        }
        return names;
    }

    private static void requireEnum(JsonObject obj, String field, Set<String> validNames) throws CodecException {
        JsonElement value = obj.get(field);
        if (value == null || value.isJsonNull()) return;
        if (!(value instanceof JsonPrimitive p) || !p.isString() || !validNames.contains(p.getAsString()))
            throw new CodecException("mygui.error.json_invalid", field);
    }

    /** Tiefe Kopie über JSON – einfach und für Undo-Schnappschüsse völlig ausreichend. */
    public static GuiDefinition copy(GuiDefinition gui) {
        return COPY.fromJson(COPY.toJsonTree(gui), GuiDefinition.class);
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
