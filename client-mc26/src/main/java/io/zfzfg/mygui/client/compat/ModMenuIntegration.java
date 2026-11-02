package io.zfzfg.mygui.client.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import io.zfzfg.mygui.client.screen.EditorSettingsScreen;

/** Loaded only through the "modmenu" entrypoint, so the mod still runs without Mod Menu installed. */
public final class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return EditorSettingsScreen::new;
    }
}
