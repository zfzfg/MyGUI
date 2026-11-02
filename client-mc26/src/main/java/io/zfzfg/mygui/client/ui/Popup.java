package io.zfzfg.mygui.client.ui;

/** Etwas, das über allem liegt und Klicks abfängt (Menü, Farbwahl, Dialog). */
public interface Popup {
    void render(Ui ui);

    /** @return true, wenn das Popup das Scrollen verarbeitet hat */
    default boolean scrolled(double amount) {
        return false;
    }

    /** Modale Popups schließen nicht bei Klick daneben. */
    default boolean modal() {
        return false;
    }
}
