package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Skins;

/** When the mod-menu design replaces the one the server sent. A personal choice on that server wins. */
public final class GuiSkinChoice {
    private GuiSkinChoice() {}

    /**
     * @param skinFrom {@code file} or {@code server} may be replaced; {@code personal} and anything else stay
     * @param guiSkin  the mod-menu id, or null to follow the server
     */
    public static boolean applyGlobal(String skinFrom, String guiSkin) {
        if (guiSkin == null || guiSkin.isEmpty() || !Skins.isValid(guiSkin)) return false;
        return "file".equals(skinFrom) || "server".equals(skinFrom);
    }
}
