package io.zfzfg.mygui.common;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code docs/mygui-gui.schema.json} gives plugin authors completion and checks in their editor. It is generated from the
 * model, so it can't drift: after a change to the model run {@code ./gradlew :common:test -Dmygui.golden.update=true}.
 */
class JsonSchemaTest {
    private static final Path FILE = Path.of("../docs/mygui-gui.schema.json");
    /** Set by the server on the player view. Authors never write them. */
    private static final Set<String> GENERATED = Set.of("Element.disabled", "Element.selected", "Element.count", "Element.rowIndex", "Element.rowTemplate", "Action.inputs");
    /** Text fields with fixed values the model can't express. */
    private static final Map<String, List<String>> CHOICES = Map.of(
            "Style.align", List.of("left", "center", "right"),
            "Style.fit", List.of("stretch", "contain", "cover"),
            "Style.variant", Style.VARIANTS,
            "StackConfig.dir", List.of(StackLayout.COLUMN, StackLayout.ROW),
            "Action.whenDenied", List.of("normal", "disabled", "hidden"));

    private static String generate() {
        JsonObject definitions = new JsonObject();
        Map<String, Class<?>> todo = new TreeMap<>();
        Deque<Class<?>> queue = new ArrayDeque<>(List.of(GuiDefinition.class));
        while (!queue.isEmpty()) {
            Class<?> type = queue.poll();
            if (todo.putIfAbsent(type.getSimpleName(), type) != null) continue;
            definitions.add(type.getSimpleName(), describe(type, queue));
        }
        JsonObject root = new JsonObject();
        root.addProperty("$schema", "http://json-schema.org/draft-07/schema#");
        root.addProperty("title", "MyGUI GUI file, schema " + GuiDefinition.SCHEMA);
        root.addProperty("$ref", "#/definitions/GuiDefinition");
        JsonObject sorted = new JsonObject();
        new TreeMap<>(definitions.asMap()).forEach(sorted::add);
        addBundleFields(sorted.getAsJsonObject("GuiDefinition"));
        root.add("definitions", sorted);
        return new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(root) + "\n";
    }

    /** What only a plugin's file holds. The server reads them on install and doesn't store them in the GUI. */
    private static void addBundleFields(JsonObject gui) {
        JsonObject properties = gui.getAsJsonObject("properties");
        JsonObject access = new JsonObject();
        access.addProperty("type", "object");
        properties.add("access", access);
        JsonObject include = new JsonObject();
        JsonObject entry = new JsonObject();
        entry.addProperty("type", "object");
        JsonObject entryProperties = new JsonObject();
        entryProperties.add("fragment", simple("string"));
        entryProperties.add("dx", simple("integer"));
        entryProperties.add("dy", simple("integer"));
        entry.add("properties", entryProperties);
        JsonArray required = new JsonArray();
        required.add("fragment");
        entry.add("required", required);
        include.addProperty("type", "array");
        include.add("items", entry);
        properties.add("include", include);
    }

    private static JsonObject describe(Class<?> type, Deque<Class<?>> queue) {
        JsonObject properties = new JsonObject();
        for (Field field : type.getFields()) {
            String name = type.getSimpleName() + "." + field.getName();
            if (Modifier.isStatic(field.getModifiers()) || GENERATED.contains(name)) continue;
            JsonObject schema = schema(field.getGenericType(), queue);
            if (CHOICES.containsKey(name)) schema.add("enum", strings(CHOICES.get(name)));
            properties.add(field.getName(), schema);
        }
        JsonObject out = new JsonObject();
        out.addProperty("type", "object");
        out.add("properties", properties);
        out.addProperty("additionalProperties", false);
        return out;
    }

    private static JsonObject schema(Type type, Deque<Class<?>> queue) {
        if (type instanceof ParameterizedType generic) {
            Type[] args = generic.getActualTypeArguments();
            JsonObject out = new JsonObject();
            if (generic.getRawType() == List.class) {
                out.addProperty("type", "array");
                out.add("items", schema(args[0], queue));
            } else {
                out.addProperty("type", "object");
                out.add("additionalProperties", schema(args[1], queue));
            }
            return out;
        }
        Class<?> raw = (Class<?>) type;
        if (raw == String.class) return simple("string");
        if (raw == Boolean.class || raw == boolean.class) return simple("boolean");
        if (raw == Integer.class || raw == int.class) return simple("integer");
        if (raw == Double.class || raw == double.class) return simple("number");
        if (raw.isEnum()) return enumOf(raw);
        queue.add(raw);
        JsonObject ref = new JsonObject();
        ref.addProperty("$ref", "#/definitions/" + raw.getSimpleName());
        return ref;
    }

    private static JsonObject enumOf(Class<?> raw) {
        JsonArray names = new JsonArray();
        for (Field constant : raw.getFields()) {
            if (constant.isEnumConstant()) names.add(constant.getAnnotation(SerializedName.class).value());
        }
        JsonObject out = simple("string");
        out.add("enum", names);
        return out;
    }

    private static JsonObject simple(String type) {
        JsonObject out = new JsonObject();
        out.addProperty("type", type);
        return out;
    }

    private static JsonArray strings(List<String> values) {
        JsonArray out = new JsonArray();
        values.forEach(out::add);
        return out;
    }

    @Test
    void theSchemaMatchesTheModel() throws Exception {
        String actual = generate();
        if (Boolean.getBoolean("mygui.golden.update")) Files.writeString(FILE, actual);
        assertEquals(Files.readString(FILE).replace("\r\n", "\n"), actual, "The model changed. See the class comment.");
    }
}
