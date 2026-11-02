package io.zfzfg.mygui.client.ui;

import net.minecraft.client.input.KeyEvent;

/** Etwas, das über allem liegt und Klicks abfängt (Menü, Farbwahl, Dialog). */
public interface Popup {
    void render(Ui ui);

    /** Tab, arrows, Enter and Esc. Return true when the key was used. */
    default boolean keyPressed(KeyEvent event) {
        return false;
    }

    /** @return true, wenn das Popup das Scrollen verarbeitet hat */
    default boolean scrolled(double amount) {
        return false;
    }

    /** Modale Popups schließen nicht bei Klick daneben. */
    default boolean modal() {
        return false;
    }
}
