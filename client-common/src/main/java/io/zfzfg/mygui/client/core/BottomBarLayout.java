package io.zfzfg.mygui.client.core;

/**
 * Places of the bottom bars of the GUI list (access, duplicate) and of the look
 * screen. The buttons sat at fixed x positions beside the bar field, which
 * assumed at least 468px: at scaled width 341 (1366x768 at GUI scale 4) the
 * look alias-clear button at x=388 was fully off screen and the access
 * permission button at x=268 with width 140 ended at 408, past the edge. As
 * long as the classic row ends {@link #MARGIN} before the right edge every spot
 * and width stays exactly as it was, so at width 480 and above nothing moves.
 * The access mode buttons are sized to their DE/EN labels at Minecraft font
 * width plus 12px padding (DE admin 150px, EN admin 143px, DE permission
 * 122px, EN permission 109px, DE all 57px, EN all 67px), so {@code Ui.button},
 * which clips at width minus 6px, never truncates them; the admin button
 * needs 162px and the permission button's classic 140px already fits.
 * One pixel narrower, the buttons that no longer fit drop to a new row below
 * the field and the bar grows upward by one row step; the width-relative
 * Save/Cancel of the access bar keep their row and their places in both cases.
 * The permission field of the access bar stays with {@link AccessBarLayout}:
 * its last row is the Save row at every width, so it never moves here.
 */
public final class BottomBarLayout {
    /** Margin kept to the screen edges. */
    public static final int MARGIN = 8;
    /** Space between two buttons or between a field and a button. */
    public static final int GAP = 4;
    public static final int BUTTON_H = 14;
    /** Distance of two bar rows: button height plus a 4px gap. */
    public static final int ROW_STEP = BUTTON_H + GAP;
    /** Classic widths of the access mode buttons, sized to their DE/EN labels plus padding. */
    public static final int ACCESS_ALL_W = 90;
    public static final int ACCESS_ADMIN_W = 162;
    public static final int ACCESS_PERMISSION_W = 140;
    /** Classic width of every Save/Cancel/Duplicate/clear button of the bars. */
    public static final int ACTION_W = 80;
    /** Classic field widths beside the buttons. */
    public static final int DUPLICATE_FIELD_W = 160;
    public static final int LOOK_FIELD_W = 200;

    /** Classic left edges of the fixed buttons, from the old single-row bars. */
    private static final int ACCESS_ADMIN_X = 102;
    private static final int ACCESS_PERMISSION_X = 268;
    private static final int ACCESS_SAVE_FROM_RIGHT = 180;
    private static final int ACCESS_CANCEL_FROM_RIGHT = 96;
    private static final int PAIR_X = 220;
    private static final int SECOND_X = 304;
    private static final int CLEAR_X = 388;

    /** Space the GUI list reserves below its rows while the duplicate bar is open. */
    private static final int DUPLICATE_RESERVE = 70;

    /** Top-left corner and size of a bar button or field. */
    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /** Access bar: mode buttons, width-relative Save/Cancel, and the list reserve. */
    public record Access(int top, int reserve, Rect all, Rect admin, Rect permission, Rect save, Rect cancel) {}

    /** Duplicate bar: the new-id field above or beside the buttons. */
    public record Duplicate(int top, Rect field, Rect duplicate, Rect cancel) {}

    /** Look alias/group bar: the field, Save/Cancel, and the alias-clear button. */
    public record Look(int top, int reserve, Rect field, Rect save, Rect cancel, Rect clear) {}

    private BottomBarLayout() {}

    private static Rect rect(int x, int y, int w) {
        return new Rect(x, y, w, BUTTON_H);
    }

    /** Whether a classic row ending at {@code end} keeps the right margin. */
    private static boolean fits(int width, int end) {
        return end <= width - MARGIN;
    }

    /** List space the taller access bar needs below the rows: fill height plus 2px. */
    public static int accessReserve(int width) {
        return fits(width, ACCESS_PERMISSION_X + ACCESS_PERMISSION_W) ? 70 : 88;
    }

    /** List space the taller look bar needs: fill height plus 2px. */
    public static int lookReserve(int width) {
        return fits(width, CLEAR_X + ACTION_W) ? 52 : 70;
    }

    /** List space for the duplicate bar, unchanged in both layouts. */
    public static int duplicateReserve() {
        return DUPLICATE_RESERVE;
    }

    /**
     * Access bar for a screen of {@code width}×{@code height}. The classic bar
     * top is {@code height - 64} with the mode buttons at {@code top + 14} and
     * Save/Cancel at {@code top + 32}. When the permission button would leave
     * the margin it wraps to the second row, Save/Cancel drop to a third row,
     * and the bar top moves up one row step.
     */
    public static Access access(int width, int height) {
        Rect save = rect(width - ACCESS_SAVE_FROM_RIGHT, height - 32, ACTION_W);
        Rect cancel = rect(width - ACCESS_CANCEL_FROM_RIGHT, height - 32, ACTION_W);
        if (fits(width, ACCESS_PERMISSION_X + ACCESS_PERMISSION_W)) {
            int top = height - 64;
            return new Access(top, accessReserve(width),
                    rect(MARGIN, top + 14, ACCESS_ALL_W),
                    rect(ACCESS_ADMIN_X, top + 14, ACCESS_ADMIN_W),
                    rect(ACCESS_PERMISSION_X, top + 14, ACCESS_PERMISSION_W),
                    save, cancel);
        }
        int top = height - 64 - ROW_STEP;
        return new Access(top, accessReserve(width),
                rect(MARGIN, top + 14, ACCESS_ALL_W),
                rect(ACCESS_ADMIN_X, top + 14, ACCESS_ADMIN_W),
                rect(MARGIN, top + 14 + ROW_STEP, ACCESS_PERMISSION_W),
                save, cancel);
    }

    /**
     * Duplicate bar for a screen of {@code width}×{@code height}. The classic
     * bar top is {@code height - 48} with the field and both buttons at
     * {@code top + 12}. When the pair would leave the margin the buttons drop
     * below the field, left-aligned, and the bar top moves up one row step.
     */
    public static Duplicate duplicate(int width, int height) {
        Rect field = rect(MARGIN, height - 36, DUPLICATE_FIELD_W);
        if (fits(width, SECOND_X + ACTION_W)) {
            int top = height - 48;
            return new Duplicate(top, field,
                    rect(PAIR_X, top + 12, ACTION_W),
                    rect(SECOND_X, top + 12, ACTION_W));
        }
        int top = height - 48 - ROW_STEP;
        return new Duplicate(top, rect(MARGIN, top + 12, DUPLICATE_FIELD_W),
                rect(MARGIN, top + 12 + ROW_STEP, ACTION_W),
                rect(MARGIN + ACTION_W + GAP, top + 12 + ROW_STEP, ACTION_W));
    }

    /**
     * Look bar for a screen of {@code width}×{@code height}. The classic bar
     * top is {@code height - 44} with the field and the buttons at
     * {@code top + 14}. When the buttons would leave the margin they drop
     * below the field, left-aligned, and the bar top moves up one row step.
     * The alias-clear button is always placed; the bar only shows it for an
     * alias, where it must stay reachable too.
     */
    public static Look look(int width, int height) {
        if (fits(width, CLEAR_X + ACTION_W)) {
            int top = height - 44;
            return new Look(top, lookReserve(width),
                    rect(MARGIN, top + 14, LOOK_FIELD_W),
                    rect(PAIR_X, top + 14, ACTION_W),
                    rect(SECOND_X, top + 14, ACTION_W),
                    rect(CLEAR_X, top + 14, ACTION_W));
        }
        int top = height - 44 - ROW_STEP;
        int buttonsY = top + 14 + ROW_STEP;
        return new Look(top, lookReserve(width),
                rect(MARGIN, top + 14, LOOK_FIELD_W),
                rect(MARGIN, buttonsY, ACTION_W),
                rect(MARGIN + ACTION_W + GAP, buttonsY, ACTION_W),
                rect(MARGIN + 2 * (ACTION_W + GAP), buttonsY, ACTION_W));
    }
}
