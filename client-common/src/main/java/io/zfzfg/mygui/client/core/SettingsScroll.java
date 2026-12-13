package io.zfzfg.mygui.client.core;

/**
 * Scroll window of the editor settings screen below the colour scheme tiles.
 * The rows from the canvas colour down to the Reset and Done buttons need
 * {@link #CONTENT_H}px; at screen heights below {@code VIEW_TOP + CONTENT_H}
 * (229px, for example 192px at 1366x768 with GUI scale 4) that no longer fits,
 * so the rows scroll instead of running off the bottom of the screen. A screen
 * that fits everything keeps the classic layout: no scrolling, no margin.
 */
public final class SettingsScroll {
    /** Bottom of the fixed preset tiles plus their gap; the first scrolling row sits here at scroll 0. */
    public static final int VIEW_TOP = 69;
    /** Height of the scrolling rows, from the canvas row to the bottom of the Done button. */
    public static final int CONTENT_H = 160;
    /** Margin below the last row while scrolling. */
    public static final int BOTTOM_MARGIN = 8;

    private SettingsScroll() {}

    /** Bottom edge of the scrolling area. A screen that fits all rows keeps its full height. */
    public static int viewBottom(int screenH) {
        if (screenH >= VIEW_TOP + CONTENT_H) return screenH;
        return Math.max(VIEW_TOP, screenH - BOTTOM_MARGIN);
    }

    /** Height of the scrolling area; 0 when even the fixed header fills the screen. */
    public static int viewHeight(int screenH) {
        return Math.max(0, viewBottom(screenH) - VIEW_TOP);
    }

    /** Furthest scroll offset; 0 when every row fits. */
    public static int maxScroll(int screenH) {
        return Math.max(0, CONTENT_H - viewHeight(screenH));
    }

    /** {@code scroll} brought into {@code [0, maxScroll]}. */
    public static int clamp(int scroll, int screenH) {
        return Math.max(0, Math.min(scroll, maxScroll(screenH)));
    }

    /** {@code scroll} moved by {@code delta} (positive toward the end), clamped to the content. */
    public static int scrollBy(int scroll, int screenH, int delta) {
        return clamp(scroll + delta, screenH);
    }

    /**
     * Whether a row drawn at {@code rowTop} (already shifted by the scroll offset) lies fully
     * inside the scrolling area. A partly visible row must not take clicks, and the canvas
     * colour field is only shown while its row is fully visible.
     */
    public static boolean fullyVisible(int rowTop, int rowH, int screenH) {
        return rowTop >= VIEW_TOP && rowTop + rowH <= viewBottom(screenH);
    }
}
