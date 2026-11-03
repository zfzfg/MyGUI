package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

/**
 * Shows a GUI in another pixel design without changing the stored file.
 * Same idea as the editor's design change: authored colours would hide the palette, so they go on the copy.
 * An element with its own design, including {@code flat}, keeps that design and its colours.
 */
public final class SkinOverride {
    private SkinOverride() {}

    /** @param skinId a {@link Skins} id, including {@code flat} for the plain look */
    public static GuiDefinition apply(GuiDefinition gui, String skinId) {
        GuiDefinition copy = GuiCodec.copy(gui);
        applyInPlace(copy, skinId);
        return copy;
    }

    public static void applyInPlace(GuiDefinition gui, String skinId) {
        if (gui == null || !Skins.isValid(skinId)) return;
        String texture = gui.background == null ? null : gui.background.texture;
        boolean design = Skins.IDS.contains(skinId);
        gui.background = design ? new GuiDefinition.Background() : GuiDefinition.Background.plain();
        gui.background.texture = texture;
        if (design) gui.background.skin = skinId;
        if (gui.elements == null) return;
        for (Element element : gui.elements) {
            if (element == null || element.style == null || element.style.skin != null) continue;
            Style style = element.style;
            style.color = style.color2 = style.hoverColor = style.textColor = style.hoverTextColor = style.border = null;
        }
    }
}
