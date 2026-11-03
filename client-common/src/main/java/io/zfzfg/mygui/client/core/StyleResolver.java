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
    /** Selection mark without a design, the green a checked toggle has there. */
    private static final int FLAT_ACCENT = 0xFF7BE0A3;

    private StyleResolver() {}

    /** What the element's state asks for as its fill, or null. A label takes the variant as text colour instead. */
    private static Integer stateFill(Element e) {
        Style s = e.style;
        if (s == null) return null;
        if (Boolean.TRUE.equals(e.selected) && Colors.isValid(s.selectedColor)) return Colors.parse(s.selectedColor, 0);
        if (e.type == ElementType.LABEL || e.type == ElementType.PROGRESS) return null;
        return variantFill(s);
    }

    private static Integer variantFill(Style s) {
        if (s.variant == null) return null;
        return switch (s.variant) {
            case "danger" -> 0xFFB3362E;
            case "warning" -> 0xFFB07F1E;
            case "success" -> 0xFF2F8A3E;
            default -> null;
        };
    }

    /** Colour for what a design marks as active. {@code skin} may be null. */
    public static int accent(Skin skin) {
        return skin == null ? FLAT_ACCENT : skin.accent();
    }

    /** The filled part of a progress bar. */
    public static int barColor(Element e, Skin skin) {
        Style s = e.style;
        if (s == null) return accent(skin);
        if (Colors.isValid(s.barColor)) return Colors.parse(s.barColor, 0);
        Integer variant = variantFill(s);
        return variant != null ? variant : accent(skin);
    }

    private static Integer stateText(Element e) {
        if (e.type != ElementType.LABEL || e.style == null || e.style.variant == null) return null;
        return switch (e.style.variant) {
            case "danger" -> 0xFFE0443A;
            case "warning" -> 0xFFD9962B;
            case "success" -> 0xFF3FA84F;
            default -> null;
        };
    }

    public static boolean isSelected(Element e) {
        return Boolean.TRUE.equals(e.selected);
    }

    public static int color(Element e, JsonObject overrides) {
        return pick(e, overrides, "style.color", defaultColor(e.type));
    }

    public static int hoverColor(Element e, JsonObject overrides) {
        int base = color(e, overrides);
        // An authored hover colour belongs to the authored fill, not to a state's
        if (stateFill(e) != null) return e.type == ElementType.BUTTON || e.type == ElementType.TOGGLE ? Colors.shade(base, 0.18f) : base;
        return pick(e, overrides, "style.hoverColor", e.type == ElementType.BUTTON || e.type == ElementType.TOGGLE ? Colors.shade(base, 0.18f) : base);
    }

    public static int textColor(Element e, JsonObject overrides) {
        Integer state = overridden(e, overrides, "style.textColor") ? null : stateText(e);
        return state != null ? state : pick(e, overrides, "style.textColor", 0xFFFFFFFF);
    }

    public static int hoverTextColor(Element e, JsonObject overrides) {
        Style s = e.style;
        return s != null && Colors.isValid(s.hoverTextColor) ? Colors.parse(s.hoverTextColor, 0) : textColor(e, overrides);
    }

    public static int border(Element e, JsonObject overrides) {
        if (isSelected(e)) return accent(null);
        return pick(e, overrides, "style.border", defaultBorder(e.type));
    }

    /** With a design its palette replaces the type defaults. {@code skin} may be null. */
    public static int color(Element e, JsonObject overrides, Skin skin) {
        return skin == null ? color(e, overrides) : pick(e, overrides, "style.color", skin.fill(e.type));
    }

    public static int hoverColor(Element e, JsonObject overrides, Skin skin) {
        if (skin == null) return hoverColor(e, overrides);
        int base = color(e, overrides, skin);
        boolean lights = e.type == ElementType.BUTTON || e.type == ElementType.TOGGLE || e.type == ElementType.SLIDER;
        if (stateFill(e) != null) return lights ? Colors.shade(base, 0.18f) : base;
        return pick(e, overrides, "style.hoverColor", lights ? Colors.shade(base, 0.18f) : base);
    }

    public static int textColor(Element e, JsonObject overrides, Skin skin) {
        if (skin == null) return textColor(e, overrides);
        Integer state = overridden(e, overrides, "style.textColor") ? null : stateText(e);
        return state != null ? state : pick(e, overrides, "style.textColor", skin.textColor(e.type));
    }

    public static int hoverTextColor(Element e, JsonObject overrides, Skin skin) {
        Style s = e.style;
        return s != null && Colors.isValid(s.hoverTextColor) ? Colors.parse(s.hoverTextColor, 0) : textColor(e, overrides, skin);
    }

    public static int border(Element e, JsonObject overrides, Skin skin) {
        if (skin == null) return border(e, overrides);
        return isSelected(e) ? accent(skin) : pick(e, overrides, "style.border", skin.border(e.type));
    }

    public static boolean shadow(Element e, Skin skin) {
        if (e.style != null && e.style.shadow != null) return e.style.shadow;
        return skin == null || skin.shadow();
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
            case TEXT_INPUT, PROGRESS -> 0xFF101720;
            case LABEL, IMAGE, ITEM -> 0x00000000;
        };
    }

    public static int defaultBorder(ElementType type) {
        return switch (type) {
            case BUTTON -> 0xFF437858;
            case PANEL, SCROLL, TOGGLE, SLIDER, TEXT_INPUT, PROGRESS -> 0xFF334254;
            case LABEL, IMAGE, ITEM -> 0x00000000;
        };
    }

    private static boolean overridden(Element e, JsonObject overrides, String path) {
        if (overrides == null || e.playerEditable == null || !e.playerEditable.contains(path)) return false;
        JsonElement v = overrides.get(path);
        return v != null && v.isJsonPrimitive() && Colors.isValid(v.getAsString());
    }

    /** Player value, then for the fill the element's state, then the element's own style, then the default. */
    private static int pick(Element e, JsonObject overrides, String path, int fallback) {
        if (overridden(e, overrides, path)) return Colors.parse(overrides.get(path).getAsString(), fallback);
        if ("style.color".equals(path)) {
            Integer state = stateFill(e);
            if (state != null) return state;
        }
        String own = e.style == null ? null : e.style.get(path);
        return Colors.isValid(own) ? Colors.parse(own, fallback) : fallback;
    }
}
