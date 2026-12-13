package io.zfzfg.mygui.client.core;

/**
 * Geometry of the colour picker popup's bottom buttons. The popup is only as wide as its
 * 8-column colour grid (106px), so two side-by-side buttons got 47px each and
 * {@code Ui.button} clipped their labels at 41px. Measured with the game font,
 * "Transparent" is 64px wide in German and English and the German "Standard" 46px,
 * so both clipped at every screen width.
 *
 * <p>With transparency, the two buttons stack at the full inner width instead, adding one
 * button row to the popup height; the screen clamp in the popup uses that height, so the
 * taller popup still opens fully on screen. Without transparency, "Default" takes the
 * whole remaining width beside the current-colour swatch.</p>
 */
public final class ColorPopupLayout {
    /** Colour cell size in the grid. */
    public static final int CELL = 10;
    /** Colour columns in the grid. */
    public static final int COLS = 8;
    /** Popup width: the grid plus its 5px side padding. */
    public static final int WIDTH = COLS * (CELL + 2) + 10;
    /** Side padding inside the popup, also left of the stacked buttons. */
    public static final int SIDE = 4;
    /** Height of one bottom button. */
    public static final int BUTTON_H = 13;
    /** Gap between the two stacked button rows. */
    public static final int BUTTON_GAP = 2;
    /** Distance of the stacked button row starts: button height plus gap. */
    public static final int BUTTON_STEP = BUTTON_H + BUTTON_GAP;
    /** {@code Ui.button} clips a label at button width minus this much. */
    public static final int TEXT_CHROME = 6;
    /** Size of the current-colour swatch left of "Default" when there is no "Transparent" button. */
    public static final int SWATCH = 11;
    /** Gap between that swatch and the "Default" button. */
    public static final int SWATCH_GAP = 4;
    /** Vertical step of one path tab button in the popup header. */
    private static final int TAB_STEP = 12;

    /** A bottom button, relative to the popup's left edge and the button row's top. */
    public record Place(int x, int y, int w, int h) {
        /** Text width left inside the button; a label fits when it is not wider than this. */
        public int textWidth() {
            return Math.max(0, w - TEXT_CHROME);
        }
    }

    private ColorPopupLayout() {}

    /** The "Transparent" button: full inner width, on the first stacked row. */
    public static Place transparentButton() {
        return new Place(SIDE, 0, WIDTH - 2 * SIDE, BUTTON_H);
    }

    /**
     * The "Default" button. With transparency it stacks full-width below "Transparent";
     * without, it takes the width remaining beside the current-colour swatch.
     */
    public static Place defaultButton(boolean allowTransparent) {
        if (allowTransparent) return new Place(SIDE, BUTTON_STEP, WIDTH - 2 * SIDE, BUTTON_H);
        int x = SIDE + SWATCH + SWATCH_GAP;
        return new Place(x, 0, WIDTH - SIDE - x, BUTTON_H);
    }

    /**
     * Popup height for {@code paths} colour paths, with or without the recent-colours row
     * and the stacked "Transparent" row. This is the classic height plus one button row
     * when the buttons stack, so the bottom margin stays as it was.
     */
    public static int height(int paths, boolean hasRecent, boolean allowTransparent) {
        int tabs = paths > 1 ? paths * TAB_STEP : 0;
        return 16 + tabs + 6 * (CELL + 2) + 22 + (hasRecent ? CELL + 4 : 0)
                + (allowTransparent ? BUTTON_STEP : 0);
    }
}
