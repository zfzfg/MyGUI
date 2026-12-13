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
 *
 * <p>The title at {@link #TITLE_X} shares its line with the back button, and the version
 * message shares its line with the released column. Both neighbours are fixed, so the
 * caller clips the title to {@link #titleWidth(int)} and the message to
 * {@link #messageWidth(int)} (the space left after the {@code v<n>} prefix), each ending
 * with an ellipsis {@link #GAP} before the neighbour instead of running under it. At
 * width 480 the widest valid title (268px in the game font) fits the title limit in
 * full, and a message within the message limit is unclipped there as before, so those
 * rows look unchanged.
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
    /** Left edge of the title, on the back button's line. */
    public static final int TITLE_X = 8;
    /** Left edge of the row texts (message prefix and author line). */
    public static final int ROW_TEXT_X = 12;
    /** Width of the back button on the title line. */
    public static final int BACK_BUTTON_W = 62;
    /** Widest message clip before {@link #TEXT_X} existed; {@link #messageWidth} never exceeds it. */
    private static final int MESSAGE_MAX_W = 220;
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

    /** Left edge of the back button: {@link #BACK_BUTTON_W} wide, ending {@link #RIGHT_MARGIN} before the edge. */
    public static int backButtonX(int screenWidth) {
        return screenWidth - RIGHT_MARGIN - BACK_BUTTON_W;
    }

    /**
     * Clip width for the title at {@link #TITLE_X}: from its left edge to {@link #GAP}
     * before the back button (238px at scaled width 320, 259px at 341). At 480 it is
     * 398px, wider than the widest valid title, so clipping is a no-op there.
     */
    public static int titleWidth(int screenWidth) {
        return Math.max(1, backButtonX(screenWidth) - GAP - TITLE_X);
    }

    /**
     * Clip width for the version message after its {@code v<n>} prefix of
     * {@code prefixWidth}: from the end of the prefix to {@link #GAP} before
     * {@link #TEXT_X}, capped at the old fixed clip. A long message therefore ends
     * before the released column at every width instead of running under it;
     * a message that fits stays unclipped.
     */
    public static int messageWidth(int prefixWidth) {
        return Math.max(1, Math.min(MESSAGE_MAX_W, TEXT_X - GAP - ROW_TEXT_X - prefixWidth));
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

    /**
     * Whether a version row was saved without a message. The server stores a blank
     * message as {@code null} and omits the field then, which is the common case for
     * saves without a version message; the caller shows the no-message placeholder
     * for such a row, not the empty-history text.
     */
    public static boolean isMessageless(String message) {
        return message == null || message.isBlank();
    }

    /** Scrollable content height for {@code rows}; the last row's bottom stays inside it. */
    public static int contentHeight(int rows, Layout layout) {
        return rows <= 0 ? 0 : rows * layout.rowStep() + 2;
    }
}
