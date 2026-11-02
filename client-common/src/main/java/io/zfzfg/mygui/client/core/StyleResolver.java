package io.zfzfg.mygui.client.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.Style;

/**
 * Löst die tatsächlichen Farben eines Elements auf: Spielerwert (falls freigegeben) → Element-Style → Typ-Standard.
 * Editor und Spieler-Ansicht nutzen dieselbe Logik, damit die Vorschau exakt stimmt.
 */
public final class StyleResolver {
    private StyleResolver() {}

    public static int color(Element e, JsonObject overrides) {
        return pick(e, overrides, "style.color", defaultColor(e.type));
    }

    public static int hoverColor(Element e, JsonObject overrides) {
        int base = color(e, overrides);
        return pick(e, overrides, "style.hoverColor", e.type == ElementType.BUTTON || e.type == ElementType.TOGGLE ? Colors.shade(base, 0.18f) : base);
    }

    public static int textColor(Element e, JsonObject overrides) {
        return pick(e, overrides, "style.textColor", 0xFFFFFFFF);
    }

    public static int hoverTextColor(Element e, JsonObject overrides) {
        Style s = e.style;
        return s != null && Colors.isValid(s.hoverTextColor) ? Colors.parse(s.hoverTextColor, 0) : textColor(e, overrides);
    }

    public static int border(Element e, JsonObject overrides) {
        return pick(e, overrides, "style.border", defaultBorder(e.type));
    }

    public static String align(Element e) {
        String a = e.style == null ? null : e.style.align;
        if (a != null) return a;
        return e.type == ElementType.BUTTON ? "center" : "left";
    }

    public static int scale(Element e) {
        return e.style != null && e.style.scale != null && e.style.scale == 2 ? 2 : 1;
    }

    public static boolean shadow(Element e) {
        return e.style == null || e.style.shadow == null || e.style.shadow;
    }

    public static int defaultColor(ElementType type) {
        return switch (type) {
            case PANEL, SCROLL -> 0xC0111B26;
            case BUTTON -> 0xFF28523D;
            case TOGGLE, SLIDER -> 0xFF273446;
            case TEXT_INPUT -> 0xFF101720;
            case LABEL, IMAGE, ITEM -> 0x00000000;
        };
    }

    public static int defaultBorder(ElementType type) {
        return switch (type) {
            case BUTTON -> 0xFF437858;
            case PANEL, SCROLL, TOGGLE, SLIDER, TEXT_INPUT -> 0xFF334254;
            case LABEL, IMAGE, ITEM -> 0x00000000;
        };
    }

    private static int pick(Element e, JsonObject overrides, String path, int fallback) {
        if (overrides != null && e.playerEditable != null && e.playerEditable.contains(path)) {
            JsonElement v = overrides.get(path);
            if (v != null && v.isJsonPrimitive() && Colors.isValid(v.getAsString())) return Colors.parse(v.getAsString(), fallback);
        }
        String own = e.style == null ? null : e.style.get(path);
        return Colors.isValid(own) ? Colors.parse(own, fallback) : fallback;
    }
}
