package io.zfzfg.mygui.client.core;

/**
 * Where the buttons of one version row sit. Beside the two text lines, as long as the
 * widest row for the current rights starts after the released/changes texts and ends
 * 8px before the right edge. At narrow scaled widths such as 480 and 640 the buttons
 * would cover the changes text (and the fixed old widths clipped the 16 character
 * German restore label), so they drop below the text lines and the row grows; the
 * texts keep their places and scrolling still covers the last row.
 *
 * <p>The released/changes texts sit at {@link #TEXT_X}. At scaled width 341 the German
 * changes text (about 150px) would end near x=390 and be cut by the screen edge, so the
 * caller clips them to {@link #rightTextWidth(int)} and they end with an ellipsis at the
 * right margin instead; at 480 they fit in full, and at 640 and above the limit is wider
 * than the texts, so the rows look as they always did.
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
    /** Left edge of the released/changes column beside the message and author texts. */
    public static final int TEXT_X = 240;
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
     * Clip width for the released/changes texts at {@link #TEXT_X} on a screen of
     * {@code screenWidth}: from the column's left edge to {@link #RIGHT_MARGIN} before
     * the right edge (72px at scaled width 320, 93px at 341). Wider than those texts at
     * 480 and above, so clipping is a no-op there.
     */
    public static int rightTextWidth(int screenWidth) {
        return Math.max(1, screenWidth - TEXT_X - RIGHT_MARGIN);
    }

    /**
     * Layout for a screen of {@code screenWidth}. {@code widestWidths} are the buttons of
     * the widest row the current rights can show, sized to their labels; {@code textsRight}
     * is the unclipped right end of the texts on the button line. The buttons stack below
     * the texts when they would start before those texts end; the end is capped at the
     * right margin, where the clipped released/changes texts actually end.
     */
    public static Layout layout(int screenWidth, int[] widestWidths, int textsRight) {
        int textsEnd = Math.min(textsRight, screenWidth - RIGHT_MARGIN);
        boolean stacked = widestWidths.length > 0
                && startX(screenWidth, totalWidth(widestWidths)) < textsEnd + GAP;
        int height = stacked ? STACKED_ROW_H : ROW_H;
        return new Layout(stacked, height, height + ROW_GAP, stacked ? STACKED_BUTTON_Y : BESIDE_BUTTON_Y);
    }

    /** Scrollable content height for {@code rows}; the last row's bottom stays inside it. */
    public static int contentHeight(int rows, Layout layout) {
        return rows <= 0 ? 0 : rows * layout.rowStep() + 2;
    }
}
