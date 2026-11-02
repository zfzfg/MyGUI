package io.zfzfg.mygui.client.core;

/** Scale for the player view. Shrinks a GUI that doesn't fit the window, never enlarges one (keeps the font sharp). */
public final class GuiFit {
    private GuiFit() {}

    public static float scale(int guiW, int guiH, int screenW, int screenH) {
        if (guiW <= 0 || guiH <= 0 || screenW <= 0 || screenH <= 0) return 1;
        return Math.min(1f, Math.min(screenW / (float) guiW, screenH / (float) guiH));
    }
}
