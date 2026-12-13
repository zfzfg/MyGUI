package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.Map;

/**
 * Puts shared pieces into a plugin's GUI file. This works on the JSON text and runs before anything else looks at the
 * file, so stored GUIs, merging, policies and the editor only ever see a plain GUI.
 */
public final class GuiFragments {
    private static final String INCLUDE = "include", ELEMENTS = "elements", EDIT_POLICY = "editPolicy", RECT = "rect";

    /** The text says what is wrong, for the plugin author. */
    public static final class Problem extends Exception {
        Problem(String message) {
            super(message);
        }
    }

    private GuiFragments() {}

    /** @return the text unchanged when it includes nothing, so its hash stays what it was */
    public static String resolve(String json, Map<String, String> fragments) throws Problem {
        JsonObject root = object(json, "The file");
        JsonElement include = root.remove(INCLUDE);
        if (include == null) return json;
        if (!include.isJsonArray()) throw new Problem("include must be a list");
        JsonArray list = include.getAsJsonArray();
        if (list.size() > Limits.MAX_INCLUDES) throw new Problem("A GUI can include at most " + Limits.MAX_INCLUDES + " fragments");

        // Fragments come first, so they lie below what the page itself adds
        JsonArray elements = new JsonArray();
        for (JsonElement entry : list) {
            if (!entry.isJsonObject()) throw new Problem("Each include needs an object with fragment, dx and dy");
            add(entry.getAsJsonObject(), root, elements, fragments);
        }
        if (root.has(ELEMENTS)) {
            if (!root.get(ELEMENTS).isJsonArray()) throw new Problem("elements must be a list");
            elements.addAll(root.getAsJsonArray(ELEMENTS));
        }
        root.add(ELEMENTS, elements);
        try {
            return GuiCodec.GSON.toJson(root);
        } catch (StackOverflowError e) {
            // The writer walks the tree recursively; a file nested this deep must not take the caller down
            throw new Problem("The file is nested too deeply");
        }
    }

    private static void add(JsonObject entry, JsonObject root, JsonArray elements, Map<String, String> fragments) throws Problem {
        String name = text(entry, "fragment");
        String source = name == null || fragments == null ? null : fragments.get(name);
        if (source == null) throw new Problem("Unknown fragment: " + name + ". Call fragment() before installGui()");
        JsonObject fragment = object(source, "Fragment " + name);
        if (fragment.has(INCLUDE)) throw new Problem("Fragment " + name + " can't include another fragment");
        int dx = number(entry, "dx"), dy = number(entry, "dy");
        if (fragment.has(ELEMENTS)) {
            if (!fragment.get(ELEMENTS).isJsonArray()) throw new Problem("Fragment " + name + ": elements must be a list");
            for (JsonElement element : fragment.getAsJsonArray(ELEMENTS)) elements.add(moved(element, name, dx, dy));
        }
        if (fragment.has(EDIT_POLICY)) mergePolicy(root, fragment.get(EDIT_POLICY), name);
    }

    private static JsonElement moved(JsonElement element, String fragment, int dx, int dy) throws Problem {
        if (!(element instanceof JsonObject object) || !(object.get(RECT) instanceof JsonObject rect)) throw new Problem("Fragment " + fragment + ": each element needs a rect");
        rect.addProperty("x", number(rect, "x") + dx);
        rect.addProperty("y", number(rect, "y") + dy);
        return object;
    }

    /** Only names of elements and zones: what a page allows by default stays the page's decision. */
    private static void mergePolicy(JsonObject root, JsonElement policy, String fragment) throws Problem {
        if (!policy.isJsonObject()) throw new Problem("Fragment " + fragment + ": editPolicy must be an object");
        JsonObject from = policy.getAsJsonObject();
        JsonObject target = root.has(EDIT_POLICY) && root.get(EDIT_POLICY).isJsonObject() ? root.getAsJsonObject(EDIT_POLICY) : new JsonObject();
        if (from.get("elements") instanceof JsonObject elements) {
            JsonObject merged = target.get("elements") instanceof JsonObject own ? own : new JsonObject();
            for (var entry : elements.entrySet()) if (!merged.has(entry.getKey())) merged.add(entry.getKey(), entry.getValue());
            target.add("elements", merged);
        }
        if (from.get("zones") instanceof JsonArray zones) {
            JsonArray merged = target.get("zones") instanceof JsonArray own ? own : new JsonArray();
            merged.addAll(zones);
            target.add("zones", merged);
        }
        root.add(EDIT_POLICY, target);
    }

    private static JsonObject object(String json, String what) throws Problem {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed.isJsonObject()) return parsed.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new Problem(what + " is no valid JSON: " + e.getMessage());
        }
        throw new Problem(what + " must be a JSON object");
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private static int number(JsonObject object, String key) throws Problem {
        JsonElement value = object.get(key);
        if (value == null) return 0;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new Problem(key + " must be a number");
        double raw = value.getAsDouble();
        // A file that large has no use for it, and rect is checked by the validator afterwards
        if (Math.abs(raw) > Limits.MAX_SCROLL_BOTTOM) throw new Problem(key + " is out of range: " + raw);
        // Pixel positions are whole numbers; truncating a fraction would silently move an element
        if (raw != Math.rint(raw)) throw new Problem(key + " must be a whole number: " + raw);
        return (int) raw;
    }
}
