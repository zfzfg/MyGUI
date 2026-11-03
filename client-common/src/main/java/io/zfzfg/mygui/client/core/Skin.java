package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

import java.util.Map;

/**
 * Palette of a pixel design. The painter derives bevels from the fill colour, so a colour
 * the creator picks for one element keeps the Minecraft look.
 */
public record Skin(String id, int panel, SkinPattern pattern, int button, int inset, int field, int outline,
                   int text, int buttonText, int fieldText, boolean shadow, int accent) {
    public static final String DEFAULT = "vanilla";

    private static final Map<String, Skin> ALL = Map.of(
            "vanilla", new Skin("vanilla", 0xFFC6C6C6, SkinPattern.NONE, 0xFF7A7A7A, 0xFF8B8B8B, 0xFF101010, 0xFF000000, 0xFF404040, 0xFFFFFFFF, 0xFFFFFFFF, false, 0xFF3F8F3F),
            "deepslate", new Skin("deepslate", 0xFF3A3A44, SkinPattern.SPECKLE, 0xFF55555F, 0xFF23232A, 0xFF101014, 0xFF0C0C10, 0xFFE6E6EC, 0xFFFFFFFF, 0xFFFFFFFF, true, 0xFF7BE0A3),
            "stone", new Skin("stone", 0xFF7F7F7F, SkinPattern.SPECKLE, 0xFF626262, 0xFF4F4F4F, 0xFF1C1C1C, 0xFF1E1E1E, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, true, 0xFF9CE06B),
            "oak", new Skin("oak", 0xFF9C7A48, SkinPattern.PLANKS, 0xFF6E5230, 0xFF5A4326, 0xFF2B1E0E, 0xFF2B1E0E, 0xFFFFF2D6, 0xFFFFFFFF, 0xFFFFF2D6, true, 0xFFB8E06B),
            "parchment", new Skin("parchment", 0xFFE8D9AE, SkinPattern.PAPER, 0xFF8A6A3A, 0xFFCDB98A, 0xFFF5ECD0, 0xFF4A3518, 0xFF3B2A14, 0xFFFFFFFF, 0xFF3B2A14, false, 0xFF3F7A3A),
            "nether", new Skin("nether", 0xFF5A1C1C, SkinPattern.BRICK, 0xFF7A2A20, 0xFF2C0D0D, 0xFF170606, 0xFF140505, 0xFFFFD9B0, 0xFFFFFFFF, 0xFFFFD9B0, true, 0xFFFF8A2A),
            "end", new Skin("end", 0xFF4B3A66, SkinPattern.BRICK, 0xFF6E5592, 0xFF241A38, 0xFF120C1E, 0xFF120A20, 0xFFF0E6C8, 0xFFFFFFFF, 0xFFF0E6C8, true, 0xFFC77DFF),
            "prismarine", new Skin("prismarine", 0xFF4E8F85, SkinPattern.SPECKLE, 0xFF356E68, 0xFF1F4A47, 0xFF0E2725, 0xFF0E2725, 0xFFE9FFFA, 0xFFFFFFFF, 0xFFE9FFFA, true, 0xFF8FF5DC));

    /** @return the palette, or {@code null} for no id, {@code flat} or an unknown id (old look) */
    public static Skin of(String id) {
        return id == null ? null : ALL.get(id);
    }

    public static Skin of(GuiDefinition gui) {
        return gui == null || gui.background == null ? null : of(gui.background.skin);
    }

    /** The element's own design wins over the GUI's, and {@code flat} switches it off. */
    public static Skin of(Skin guiSkin, Element e) {
        return e.style == null || e.style.skin == null ? guiSkin : of(e.style.skin);
    }

    /**
     * Gives the whole GUI a design. Colours chosen earlier would hide it, so they go; images and text settings stay.
     * @param id a design id, or {@code null} / {@code flat} for the old look
     */
    public static void apply(GuiDefinition gui, String id) {
        applyToBackground(gui, id);
        if (gui.elements == null) return;
        for (Element e : gui.elements) {
            if (e == null || e.style == null) continue;
            Style s = e.style;
            s.skin = s.color = s.color2 = s.hoverColor = s.textColor = s.hoverTextColor = s.border = null;
        }
    }

    /** Only the GUI's own look, for a plugin's GUI where the elements' styles may be locked. */
    public static void applyToBackground(GuiDefinition gui, String id) {
        String texture = gui.background == null ? null : gui.background.texture;
        boolean design = of(id) != null;
        gui.background = design ? new GuiDefinition.Background() : GuiDefinition.Background.plain();
        gui.background.texture = texture;
        if (design) gui.background.skin = id;
    }

    public int fill(ElementType type) {
        return switch (type) {
            case PANEL -> panel;
            case BUTTON, SLIDER -> button;
            case SCROLL, TOGGLE, ITEM, PROGRESS -> inset;
            case TEXT_INPUT -> field;
            case LABEL, IMAGE -> 0;
        };
    }

    /** Sunken parts have no outline of their own, like inventory slots. */
    public int border(ElementType type) {
        return switch (type) {
            case PANEL, BUTTON, SLIDER, TEXT_INPUT -> outline;
            case SCROLL, TOGGLE, ITEM, LABEL, IMAGE, PROGRESS -> 0;
        };
    }

    public int textColor(ElementType type) {
        return switch (type) {
            case BUTTON -> buttonText;
            case TEXT_INPUT -> fieldText;
            default -> text;
        };
    }
}
