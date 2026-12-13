package io.zfzfg.mygui.client.core;

/**
 * Scroll window of the image converter settings column. The rows from the size
 * buttons down to the tolerance stepper need {@link #CONTENT_H}px at the classic
 * column width (144px): the German mode row wraps to a second button line there
 * ("Strecken" under "Ganz"/"Ausschnitt") because its labels do not fit the equal
 * split, while the English rows fit on one line in 218px. At screen heights below
 * {@code VIEW_TOP + CONTENT_H} (264px for the German layout; for example 192px at
 * 1366x768 with GUI scale 4) the outline buttons and everything below them ran
 * off the bottom of the screen with no way to reach them, so the column scrolls
 * instead. A screen that fits everything keeps the classic layout: no scrolling,
 * no margin. The hint text below the tolerance stepper is not part of the
 * scrolling content; at short heights it stays clipped under the last row, as it
 * was before.
 *
 * <p>The screen measures its actual content height each frame (wrapping depends
 * on the language and, at narrow widths, more rows wrap to second or third
 * lines) and passes it to the overloads below, so the tolerance stepper stays
 * reachable there too. {@link #CONTENT_H} is the classic-width German height and
 * the fallback before the first measurement; the one-argument methods use it.
 */
public final class ConverterScroll {
    /** Top of the settings column: below the toolbar, where the screen starts the rows. */
    public static final int VIEW_TOP = Theme.TOOLBAR_H + 6;
    /**
     * Height of the scrolling rows at the classic column width, from the size label to
     * the bottom of the tolerance stepper, German layout (the mode row wrapped once).
     */
    public static final int CONTENT_H = 236;
    /** Margin below the last row while scrolling. */
    public static final int BOTTOM_MARGIN = 8;

    private ConverterScroll() {}

    /** Bottom edge of the scrolling area. A screen that fits all rows keeps its full height. */
    public static int viewBottom(int screenH) {
        return viewBottom(screenH, CONTENT_H);
    }

    /** {@link #viewBottom(int)} for content of {@code contentH}px. */
    public static int viewBottom(int screenH, int contentH) {
        if (screenH >= VIEW_TOP + contentH) return screenH;
        return Math.max(VIEW_TOP, screenH - BOTTOM_MARGIN);
    }

    /** Height of the scrolling area; 0 when even the toolbar fills the screen. */
    public static int viewHeight(int screenH) {
        return viewHeight(screenH, CONTENT_H);
    }

    /** {@link #viewHeight(int)} for content of {@code contentH}px. */
    public static int viewHeight(int screenH, int contentH) {
        return Math.max(0, viewBottom(screenH, contentH) - VIEW_TOP);
    }

    /** Furthest scroll offset; 0 when every row fits. */
    public static int maxScroll(int screenH) {
        return maxScroll(screenH, CONTENT_H);
    }

    /** {@link #maxScroll(int)} for content of {@code contentH}px. */
    public static int maxScroll(int screenH, int contentH) {
        return Math.max(0, contentH - viewHeight(screenH, contentH));
    }

    /** {@code scroll} brought into {@code [0, maxScroll]}. */
    public static int clamp(int scroll, int screenH) {
        return clamp(scroll, screenH, CONTENT_H);
    }

    /** {@link #clamp(int, int)} for content of {@code contentH}px. */
    public static int clamp(int scroll, int screenH, int contentH) {
        return Math.max(0, Math.min(scroll, maxScroll(screenH, contentH)));
    }

    /** {@code scroll} moved by {@code delta} (positive toward the end), clamped to the content. */
    public static int scrollBy(int scroll, int screenH, int delta) {
        return scrollBy(scroll, screenH, delta, CONTENT_H);
    }

    /** {@link #scrollBy(int, int, int)} for content of {@code contentH}px. */
    public static int scrollBy(int scroll, int screenH, int delta, int contentH) {
        return clamp(scroll + delta, screenH, contentH);
    }

    /**
     * Whether a row drawn at {@code rowTop} (already shifted by the scroll offset) lies fully
     * inside the scrolling area. A partly visible row must not take clicks or show tooltips.
     */
    public static boolean fullyVisible(int rowTop, int rowH, int screenH) {
        return fullyVisible(rowTop, rowH, screenH, CONTENT_H);
    }

    /** {@link #fullyVisible(int, int, int)} for content of {@code contentH}px. */
    public static boolean fullyVisible(int rowTop, int rowH, int screenH, int contentH) {
        return rowTop >= VIEW_TOP && rowTop + rowH <= viewBottom(screenH, contentH);
    }
}
