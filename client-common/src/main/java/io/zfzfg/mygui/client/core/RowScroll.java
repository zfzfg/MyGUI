package io.zfzfg.mygui.client.core;

/**
 * First visible row of a list that shows only a screenful of its rows. Scrolling moves the
 * window but never past either end: the first rows stay reachable at the top, and at the
 * bottom the last visible row is the last row of the list. A window that is too large for
 * the (possibly shrunk) list is pulled back to the top instead of showing blank space.
 */
public final class RowScroll {
    private RowScroll() {}

    /** Highest first visible row; 0 when every row fits in the window. */
    public static int maxFirst(int totalRows, int visibleRows) {
        return Math.max(0, totalRows - Math.max(1, visibleRows));
    }

    /** {@code first} brought into {@code [0, maxFirst]}. */
    public static int clamp(int first, int totalRows, int visibleRows) {
        return Math.max(0, Math.min(first, maxFirst(totalRows, visibleRows)));
    }

    /** {@code first} moved by {@code rows} (positive toward the end), clamped to the list. */
    public static int scroll(int first, int totalRows, int visibleRows, int rows) {
        return clamp(first + rows, totalRows, visibleRows);
    }
}
