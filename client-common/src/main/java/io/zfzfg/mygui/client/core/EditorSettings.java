package io.zfzfg.mygui.client.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.Skins;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** The creator's personal editor preferences. Reading never fails: bad values fall back to their default. */
public final class EditorSettings {
    /** Scale value that means "use the game's GUI scale". */
    public static final int SCALE_GAME = 0;
    public static final int MAX_SCALE = 8;
    public static final int MAX_RECENT_COLORS = 8;
    public static final int MAX_RECENT_VALUES = 6;
    public static final int[] GRID_SIZES = {1, 2, 4, 8};
    public static final int GRID_WEAK = 0, GRID_MEDIUM = 1, GRID_STRONG = 2;

    public int scale = SCALE_GAME;
    public String preset = ThemePalette.MIDNIGHT.id();
    /** Opaque ARGB, or null to use the scheme's colour. */
    public Integer canvasColor;
    public boolean wideSidebars;
    public int gridStrength = GRID_MEDIUM;
    public boolean showGrid = true;
    public int gridSize = 4;
    /** Skips appear effects of GUIs on this client. */
    public boolean reduceMotion;
    /** Newest first, as chosen in the colour popup. */
    public List<Integer> recentColors = new ArrayList<>();
    /** Newest first, placeholder keys as inserted from the value picker. */
    public List<String> recentValues = new ArrayList<>();
    /**
     * Pixel design used on every server when a GUI has no personal choice there.
     * Null follows whatever the server set.
     */
    public String guiSkin;

    public ThemePalette palette() {
        return ThemePalette.byId(preset);
    }

    public int gridIndex() {
        for (int i = 0; i < GRID_SIZES.length; i++) if (GRID_SIZES[i] == gridSize) return i;
        return 2;
    }

    public void addRecentColor(int argb) {
        recentColors.remove((Integer) argb);
        recentColors.addFirst(argb);
        while (recentColors.size() > MAX_RECENT_COLORS) recentColors.removeLast();
    }

    public void addRecentValue(String key) {
        recentValues.remove(key);
        recentValues.addFirst(key);
        while (recentValues.size() > MAX_RECENT_VALUES) recentValues.removeLast();
    }

    public static EditorSettings parse(String json) {
        EditorSettings s = new EditorSettings();
        JsonObject o;
        try {
            o = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return s;
        }
        s.scale = Math.clamp(intOf(o, "scale", s.scale), SCALE_GAME, MAX_SCALE);
        s.preset = ThemePalette.byId(stringOf(o, "preset")).id();
        String canvas = stringOf(o, "canvasColor");
        if (Colors.isValid(canvas)) s.canvasColor = 0xFF000000 | Colors.parse(canvas, 0);
        s.wideSidebars = boolOf(o, "wideSidebars", s.wideSidebars);
        s.gridStrength = Math.clamp(intOf(o, "gridStrength", s.gridStrength), GRID_WEAK, GRID_STRONG);
        s.showGrid = boolOf(o, "showGrid", s.showGrid);
        s.reduceMotion = boolOf(o, "reduceMotion", s.reduceMotion);
        String guiSkin = stringOf(o, "guiSkin");
        if (Skins.isValid(guiSkin)) s.guiSkin = guiSkin;
        int size = intOf(o, "gridSize", s.gridSize);
        for (int g : GRID_SIZES) if (g == size) s.gridSize = size;
        JsonElement recent = o.get("recentColors");
        if (recent != null && recent.isJsonArray()) {
            for (JsonElement e : recent.getAsJsonArray()) {
                if (s.recentColors.size() >= MAX_RECENT_COLORS) break;
                if (e.isJsonPrimitive() && Colors.isValid(e.getAsString())) s.recentColors.add(Colors.parse(e.getAsString(), 0));
            }
        }
        JsonElement values = o.get("recentValues");
        if (values != null && values.isJsonArray()) {
            for (JsonElement e : values.getAsJsonArray()) {
                if (s.recentValues.size() >= MAX_RECENT_VALUES) break;
                if (e.isJsonPrimitive() && Placeholders.isValidSyntax(e.getAsString())) s.recentValues.add(e.getAsString());
            }
        }
        return s;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("scale", scale);
        o.addProperty("preset", preset);
        if (canvasColor != null) o.addProperty("canvasColor", Colors.format(canvasColor));
        o.addProperty("wideSidebars", wideSidebars);
        o.addProperty("gridStrength", gridStrength);
        o.addProperty("showGrid", showGrid);
        o.addProperty("gridSize", gridSize);
        o.addProperty("reduceMotion", reduceMotion);
        if (guiSkin != null) o.addProperty("guiSkin", guiSkin);
        JsonArray recent = new JsonArray();
        for (int color : recentColors) recent.add(Colors.format(color));
        o.add("recentColors", recent);
        JsonArray values = new JsonArray();
        recentValues.forEach(values::add);
        o.add("recentValues", values);
        return o;
    }

    private static JsonPrimitive primitive(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsJsonPrimitive() : null;
    }

    private static int intOf(JsonObject o, String key, int fallback) {
        JsonPrimitive p = primitive(o, key);
        if (p == null || !p.isNumber()) return fallback;
        try {
            var value = new BigDecimal(p.getAsNumber().toString());
            if (value.stripTrailingZeros().scale() > 0) return fallback;
            return value.intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return fallback;
        }
    }

    private static boolean boolOf(JsonObject o, String key, boolean fallback) {
        JsonPrimitive p = primitive(o, key);
        return p != null && p.isBoolean() ? p.getAsBoolean() : fallback;
    }

    private static String stringOf(JsonObject o, String key) {
        JsonPrimitive p = primitive(o, key);
        return p != null && p.isString() ? p.getAsString() : null;
    }
}
