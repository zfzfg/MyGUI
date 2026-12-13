package io.zfzfg.mygui.client.core;

/**
 * Where the buttons of one version row sit. Beside the two text lines, as long as the
 * widest row for the current rights starts after the released/changes texts and ends
 * 8px before the right edge. At narrow scaled widths such as 480 and 640 the buttons
 * would cover the changes text (and the fixed old widths clipped the 16 character
 * German restore label), so they drop below the text lines and the row grows; the
 * texts keep their places and scrolling still covers the last row.
 */
public final class VersionsRowLayout {
    /** Space between two buttons. */
    public static final int GAP = 4;
    /** Margin the last button keeps to the right edge. */
    public static final int RIGHT_MARGIN = 8;
    public static final int BUTTON_H = 14;
    /** Classic row height with the buttons on the second text line. */
    public static final int ROW_H = 32;
    /** Row height with the buttons below the two text lines (y+28, plus 2px padding). */
    public static final int STACKED_ROW_H = 44;
    /** Button top beside the texts, on the second text line. */
    public static final int BESIDE_BUTTON_Y = 14;
    /** Button top below the two text lines. */
    public static final int STACKED_BUTTON_Y = 28;
    static final int ROW_GAP = 2;

    /** Placement of one row: stacked below the texts or beside them. */
    public record Layout(boolean stacked, int rowHeight, int rowStep, int buttonY) {}

    private VersionsRowLayout() {}

    /** Total width of {@code widths} with {@link #GAP} between neighbours. */
    public static int totalWidth(int[] widths) {
        int total = 0;
        for (int w : widths) total += w;
        return widths.length > 1 ? total + GAP * (widths.length - 1) : total;
    }

    /** Left edge of a button row ending {@link #RIGHT_MARGIN} before the right edge. */
    public static int startX(int screenWidth, int totalWidth) {
        return screenWidth - RIGHT_MARGIN - totalWidth;
    }

    /**
     * Layout for a screen of {@code screenWidth}. {@code widestWidths} are the buttons of
     * the widest row the current rights can show, sized to their labels; {@code textsRight}
     * is the right end of the texts on the button line. The buttons stack below the texts
     * when they would start before those texts end.
     */
    public static Layout layout(int screenWidth, int[] widestWidths, int textsRight) {
        boolean stacked = widestWidths.length > 0
                && startX(screenWidth, totalWidth(widestWidths)) < textsRight + GAP;
        int height = stacked ? STACKED_ROW_H : ROW_H;
        return new Layout(stacked, height, height + ROW_GAP, stacked ? STACKED_BUTTON_Y : BESIDE_BUTTON_Y);
    }

    /** Scrollable content height for {@code rows}; the last row's bottom stays inside it. */
    public static int contentHeight(int rows, Layout layout) {
        return rows <= 0 ? 0 : rows * layout.rowStep() + 2;
    }
}
