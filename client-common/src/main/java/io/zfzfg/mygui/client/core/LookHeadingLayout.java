package io.zfzfg.mygui.client.core;

/**
 * Group heading of the look screen: the group title and, for creators, the four
 * buttons beside it (for me, for all, rename, delete). The buttons sat at fixed
 * offsets from {@code width - 330} and the title was clipped to {@code width - 340},
 * so at scaled width 341 (1366x768 at GUI scale 4) the title kept 1px and showed
 * only an ellipsis, and at width 320 the first button started at x=-10, half off
 * screen. Below {@link #WIDE_MIN} the buttons drop below the title instead and
 * wrap at the right margin, so the title keeps the full row width; the heading
 * grows by the button lines and the caller reserves that height, so scrolling
 * still covers the last row. At width {@link #WIDE_MIN} and above the heading
 * stays inline, with the buttons ending at the right margin as before.
 *
 * <p>Each button is at least its widest German or English label plus 12px of
 * padding, as measured with the vanilla font: the classic widths ellipsised
 * "Set for everyone" (89px), "Umbenennen" (60px) and "Gruppe löschen" (79px).
 */
public final class LookHeadingLayout {
    /** Margin kept to the screen edges. */
    public static final int MARGIN = 8;
    /** Space between two buttons. */
    public static final int GAP = 4;
    public static final int BUTTON_H = 14;
    /** Classic heading height: one text line with the buttons beside it. */
    public static final int HEAD_H = 16;
    /** Top of the title text inside the heading, as before. */
    public static final int TITLE_Y = 3;
    /** Top of the first button line below the title in the stacked heading. */
    public static final int BUTTON_Y = 14;
    /** Distance of two button lines: button height plus a 4px gap. */
    public static final int LINE_STEP = BUTTON_H + GAP;
    /**
     * Width from which the inline heading is kept. At 598 the buttons start
     * at width-370=228, leaving the title the same 220px the row buttons below
     * it are clamped to (a 218px clip plus the 2px gap before the buttons);
     * one pixel narrower the title would be squeezed beside them.
     */
    public static final int WIDE_MIN = 598;
    /**
     * Button widths in order: for me, for all, rename, delete. Each is at
     * least its widest German or English label plus 12px: for me keeps the
     * classic 86px, for all fits "Set for everyone" (89px + 12), rename fits
     * "Umbenennen" (60px + 12) and delete fits "Gruppe löschen" (79px + 12).
     */
    public static final int FOR_ME_W = 86;
    public static final int FOR_ALL_W = 101;
    public static final int RENAME_W = 72;
    public static final int DELETE_W = 91;
    private static final int[] BUTTON_WIDTHS = {FOR_ME_W, FOR_ALL_W, RENAME_W, DELETE_W};
    /** Left edge of the first button: width-370, the four buttons (362px including gaps) then end at width-8. */
    private static final int BUTTONS_FROM_RIGHT = 370;
    /** Title clip: from x=8 to two pixels before the first button. */
    private static final int TITLE_FROM_RIGHT = 380;

    /** Top-left corner and size of one heading button, relative to the heading top. */
    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /**
     * Heading placement for one screen width. {@code titleW} is the clip width of
     * the title at x=8; {@code buttons} are for me, for all, rename and delete in
     * that order, empty without creator buttons. {@code height} reserves the
     * title line plus every button line, so nothing is drawn past it.
     */
    public record Heading(boolean stacked, int height, int titleW, Rect[] buttons) {}

    private LookHeadingLayout() {}

    /** Button widths in display order: for me, for all, rename, delete. */
    public static int[] buttonWidths() {
        return BUTTON_WIDTHS.clone();
    }

    /**
     * Heading for a screen of {@code width}. Without creator buttons the title
     * keeps the full width at every size. With them, width {@link #WIDE_MIN} and
     * above keeps the buttons inline ending at the right margin; below it the
     * buttons drop below the title, left-aligned, and wrap to a new line when
     * they would leave the right margin (at 320 and 341 delete wraps).
     */
    public static Heading heading(int width, boolean creatorButtons) {
        if (!creatorButtons) {
            return new Heading(false, HEAD_H, Math.max(1, width - 2 * MARGIN), new Rect[0]);
        }
        if (width >= WIDE_MIN) {
            Rect[] buttons = new Rect[BUTTON_WIDTHS.length];
            int x = width - BUTTONS_FROM_RIGHT;
            for (int i = 0; i < BUTTON_WIDTHS.length; i++) {
                buttons[i] = new Rect(x, 0, BUTTON_WIDTHS[i], BUTTON_H);
                x += BUTTON_WIDTHS[i] + GAP;
            }
            return new Heading(false, HEAD_H, Math.max(1, width - TITLE_FROM_RIGHT), buttons);
        }
        Rect[] buttons = new Rect[BUTTON_WIDTHS.length];
        int x = MARGIN;
        int y = BUTTON_Y;
        for (int i = 0; i < BUTTON_WIDTHS.length; i++) {
            int w = BUTTON_WIDTHS[i];
            if (x > MARGIN && x + w > width - MARGIN) {
                x = MARGIN;
                y += LINE_STEP;
            }
            buttons[i] = new Rect(x, y, w, BUTTON_H);
            x += w + GAP;
        }
        int height = buttons[buttons.length - 1].bottom();
        return new Heading(true, height, Math.max(1, width - 2 * MARGIN), buttons);
    }
}
