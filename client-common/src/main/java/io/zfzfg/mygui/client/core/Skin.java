package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Palette of a pixel design. The painter derives bevels from the fill colour, so a colour
 * the creator picks for one element keeps the Minecraft look.
 */
public record Skin(String id, int panel, SkinPattern pattern, int button, int inset, int field, int outline,
                   int text, int buttonText, int fieldText, boolean shadow, int accent) {
    public static final String DEFAULT = "vanilla";

    private static final Map<String, Skin> ALL = Map.ofEntries(
            Map.entry("vanilla", new Skin("vanilla", 0xFFC6C6C6, SkinPattern.NONE, 0xFF7A7A7A, 0xFF8B8B8B, 0xFF101010, 0xFF000000, 0xFF404040, 0xFFFFFFFF, 0xFFFFFFFF, false, 0xFF3F8F3F)),
            Map.entry("deepslate", new Skin("deepslate", 0xFF3A3A44, SkinPattern.SPECKLE, 0xFF55555F, 0xFF23232A, 0xFF101014, 0xFF0C0C10, 0xFFE6E6EC, 0xFFFFFFFF, 0xFFFFFFFF, true, 0xFF7BE0A3)),
            Map.entry("stone", new Skin("stone", 0xFF7F7F7F, SkinPattern.SPECKLE, 0xFF626262, 0xFF4F4F4F, 0xFF1C1C1C, 0xFF1E1E1E, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, true, 0xFF9CE06B)),
            Map.entry("oak", new Skin("oak", 0xFF9C7A48, SkinPattern.PLANKS, 0xFF6E5230, 0xFF5A4326, 0xFF2B1E0E, 0xFF2B1E0E, 0xFFFFF2D6, 0xFFFFFFFF, 0xFFFFF2D6, true, 0xFFB8E06B)),
            Map.entry("parchment", new Skin("parchment", 0xFFE8D9AE, SkinPattern.PAPER, 0xFF8A6A3A, 0xFFCDB98A, 0xFFF5ECD0, 0xFF4A3518, 0xFF3B2A14, 0xFFFFFFFF, 0xFF3B2A14, false, 0xFF3F7A3A)),
            Map.entry("nether", new Skin("nether", 0xFF5A1C1C, SkinPattern.BRICK, 0xFF7A2A20, 0xFF2C0D0D, 0xFF170606, 0xFF140505, 0xFFFFD9B0, 0xFFFFFFFF, 0xFFFFD9B0, true, 0xFFFF8A2A)),
            Map.entry("end", new Skin("end", 0xFF4B3A66, SkinPattern.BRICK, 0xFF6E5592, 0xFF241A38, 0xFF120C1E, 0xFF120A20, 0xFFF0E6C8, 0xFFFFFFFF, 0xFFF0E6C8, true, 0xFFC77DFF)),
            Map.entry("prismarine", new Skin("prismarine", 0xFF4E8F85, SkinPattern.SPECKLE, 0xFF356E68, 0xFF1F4A47, 0xFF0E2725, 0xFF0E2725, 0xFFE9FFFA, 0xFFFFFFFF, 0xFFE9FFFA, true, 0xFF8FF5DC)),
            Map.entry("blossom", new Skin("blossom", 0xFFE7C4CC, SkinPattern.PETALS, 0xFF8E4558, 0xFFC48A96, 0xFFFFF6F7, 0xFF5A2834, 0xFF4A2430, 0xFFFFFFFF, 0xFF4A2430, false, 0xFF3E8A45)),
            Map.entry("dusk", new Skin("dusk", 0xFF3A2432, SkinPattern.PETALS, 0xFF5C3348, 0xFF241620, 0xFF140C12, 0xFF140C12, 0xFFFFE0EA, 0xFFFFFFFF, 0xFFFFE0EA, true, 0xFFFF8AAD)),
            Map.entry("lantern", new Skin("lantern", 0xFF3C2A1C, SkinPattern.PAPER, 0xFF7A4A22, 0xFF24180E, 0xFF120C08, 0xFF1A1008, 0xFFFFE6C0, 0xFFFFF4E0, 0xFFFFE6C0, true, 0xFFFFB020)),
            Map.entry("honey", new Skin("honey", 0xFFF0D090, SkinPattern.NONE, 0xFF8A5414, 0xFFE0BC70, 0xFFFFF6E4, 0xFF5A3810, 0xFF3A2808, 0xFFFFF8EC, 0xFF3A2808, false, 0xFFD06018)),
            Map.entry("overgrown", new Skin("overgrown", 0xFF3A4E30, SkinPattern.SPECKLE, 0xFF2A3C22, 0xFF243018, 0xFF12180C, 0xFF1A2412, 0xFFF0F6D8, 0xFFF4F8E4, 0xFFF0F6D8, true, 0xFFC6E050)),
            Map.entry("tide", new Skin("tide", 0xFF1A3C4A, SkinPattern.RIPPLE, 0xFF1E5A68, 0xFF0E2830, 0xFF08161C, 0xFF08141A, 0xFFE4F6F8, 0xFFFFFFFF, 0xFFE4F6F8, true, 0xFFFF8A6A)),
            Map.entry("frost", new Skin("frost", 0xFFE6F3F6, SkinPattern.RIPPLE, 0xFF3E6E80, 0xFFC5DCE6, 0xFFF7FCFD, 0xFF2A4A56, 0xFF1A3040, 0xFFFFFFFF, 0xFF1A3040, false, 0xFFE08830)),
            Map.entry("ink", new Skin("ink", 0xFF1C2438, SkinPattern.PAPER, 0xFF31405F, 0xFF12182A, 0xFFF3EFE4, 0xFF0E1424, 0xFFF4E8C8, 0xFFFFFFFF, 0xFF1A2030, true, 0xFFE2C15A)),
            Map.entry("royal", new Skin("royal", 0xFF2A2044, SkinPattern.NONE, 0xFF40305F, 0xFF1A142C, 0xFF100C1A, 0xFF100C18, 0xFFF6E8C8, 0xFFFFF6E8, 0xFFF6E8C8, true, 0xFFE2C15A)));

    /**
     * Editor menu, grouped from light to cool. The ids are not stored; {@code Skins.IDS} is what a file may contain.
     * Group keys are {@code mygui.design.group.<id>}.
     */
    public static final List<String> MENU_GROUPS = List.of("light", "warm", "cool");
    public static final List<List<String>> MENU = List.of(
            List.of("vanilla", "parchment", "blossom", "frost", "honey"),
            List.of("oak", "lantern", "nether", "overgrown"),
            List.of("deepslate", "stone", "tide", "prismarine", "dusk", "ink", "royal", "end"));

    public static Set<String> ids() {
        return ALL.keySet();
    }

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
