package io.zfzfg.mygui.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Plays a sound chosen by a creator. An unknown id stays silent, the GUI may come from a newer game version. */
public final class Sounds {
    private Sounds() {}

    public static void play(String id) {
        if (id == null) return;
        Identifier key = Identifier.tryParse(id);
        if (key == null) return;
        BuiltInRegistries.SOUND_EVENT.getOptional(key)
                .ifPresent(sound -> Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F)));
    }
}
