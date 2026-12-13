package io.zfzfg.mygui.client.core;

/**
 * Scroll window of the image converter settings column. The rows from the size
 * buttons down to the tolerance stepper need {@link #CONTENT_H}px; at screen
 * heights below {@code VIEW_TOP + CONTENT_H} (246px, for example 192px at
 * 1366x768 with GUI scale 4) the outline buttons and everything below them ran
 * off the bottom of the screen with no way to reach them, so the column scrolls
 * instead. A screen that fits everything keeps the classic layout: no
 * scrolling, no margin. The hint text below the tolerance stepper is not part
 * of the scrolling content; at short heights it stays clipped under the last
 * row, as it was before.
 */
public final class ConverterScroll {
    /** Top of the settings column: below the toolbar, where the screen starts the rows. */
    public static final int VIEW_TOP = Theme.TOOLBAR_H + 6;
    /** Height of the scrolling rows, from the size label to the bottom of the tolerance stepper. */
    public static final int CONTENT_H = 218;
    /** Margin below the last row while scrolling. */
    public static final int BOTTOM_MARGIN = 8;

    private ConverterScroll() {}

    /** Bottom edge of the scrolling area. A screen that fits all rows keeps its full height. */
    public static int viewBottom(int screenH) {
        if (screenH >= VIEW_TOP + CONTENT_H) return screenH;
        return Math.max(VIEW_TOP, screenH - BOTTOM_MARGIN);
    }

    /** Height of the scrolling area; 0 when even the toolbar fills the screen. */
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
     * inside the scrolling area. A partly visible row must not take clicks or show tooltips.
     */
    public static boolean fullyVisible(int rowTop, int rowH, int screenH) {
        return rowTop >= VIEW_TOP && rowTop + rowH <= viewBottom(screenH);
    }
}
