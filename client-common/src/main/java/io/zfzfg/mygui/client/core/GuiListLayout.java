package io.zfzfg.mygui.client.core;

/**
 * Header checkboxes and text columns of the GUI list. At scaled width 480
 * (1920x1080 at GUI scale 4) the warnings-only checkbox at x=340 with width 160 ended
 * at 500, so its label and part of its click rect were off screen; the status text
 * clipped to 180px at x=370 reached 550 and was cut by the screen edge without an
 * ellipsis, and the warning mark at width-18 overprinted that text. Only the parts
 * that would leave their margin shrink: the title and commands columns and every
 * classic spot stay, so at width 640 and above the header and rows are unchanged.
 * A clipped row text gains its ellipsis from Ui.clip.
 *
 * <p>Below width {@link #WIDE_MIN} the classic spots themselves no longer fit: at
 * scaled width 341 (1366x768 at GUI scale 4) the second checkbox sat at x=340 with
 * width 1 and the status, by and provider texts were drawn at x=370, fully off
 * screen, and at width 320 even the first checkbox ended at x=330, past the edge.
 * There the two checkboxes share the space beside the search field, and the three
 * row text columns (title/id, commands/access, status/by/provider) share the row
 * width in equal segments, each clipped with an ellipsis by the caller. Nothing is
 * dropped, and every placement at width 480 and above stays as it was.
 *
 * <p>The row buttons are separate again: beside the row texts they only fit once
 * they start after x=516 and end {@link #BUTTONS_RIGHT_INSET} before the right
 * edge, so below that threshold they drop below the texts. On that line at scaled
 * width 320 and 341 the widest German labels (design, released fields, duplicate,
 * reset, access, versions: about 375px with padding and gaps) still ended past
 * the right edge, so a stacked row whose buttons do not fit on one line wraps
 * them at the right margin and grows by a button line; the caller reserves that
 * height for every row, so scrolling still covers the last row. A stacked row
 * that fits on one line, and every beside row, keeps its classic right-aligned
 * spot.
 */
public final class GuiListLayout {
    /** Margin kept to the right edge. */
    public static final int MARGIN = 8;
    /** Width from which every classic spot is kept unchanged. */
    public static final int WIDE_MIN = 480;
    /** Classic spots of the two filter checkboxes beside the search field. */
    public static final int FIRST_CHECK_X = 180;
    public static final int FIRST_CHECK_W = 150;
    public static final int SECOND_CHECK_X = 340;
    public static final int SECOND_CHECK_W = 160;
    /** Gap between the two checkboxes: the first classic one ends at 330, the second starts at 340. */
    public static final int CHECKBOX_GAP = 10;
    /** Classic left edge and clip widths of the row text columns. */
    public static final int ROW_X = 12;
    public static final int TITLE_W = 180;
    public static final int SECOND_COL_X = 200;
    public static final int SECOND_COL_W = 160;
    /** Classic left edge of the status and by/provider column. */
    public static final int THIRD_X = 370;
    /** Classic clip widths of the status text and of the by/provider text below it. */
    public static final int STATUS_W = 180;
    public static final int SUB_W = 140;
    /** Gap between two row text columns. */
    public static final int COLUMN_GAP = 8;
    /** The warning mark sits this far from the right edge. */
    public static final int WARN_FROM_RIGHT = 18;
    /** Gap the status text keeps to the warning mark when the row has warnings. */
    public static final int WARN_GAP = 4;
    /** Space between two row buttons. */
    public static final int BUTTON_GAP = 4;
    public static final int BUTTON_H = 14;
    /** Classic row height with the buttons beside the row texts. */
    public static final int BESIDE_ROW_H = 34;
    /** Classic row height with the buttons on one line below the row texts. */
    public static final int STACKED_ROW_H = 50;
    /** Button top beside the row texts, on the second text line. */
    public static final int BESIDE_BUTTON_Y = 16;
    /** Button top below the two row text lines. */
    public static final int STACKED_BUTTON_Y = 32;
    /** Distance of two stacked button lines: button height plus a 4px gap. */
    public static final int BUTTON_LINE_STEP = BUTTON_H + BUTTON_GAP;
    /** The buttons beside the row texts never start left of the classic x=516. */
    public static final int BESIDE_MIN_X = 516;
    /** Classic inset the last button keeps to the right edge on one button line. */
    public static final int BUTTONS_RIGHT_INSET = 10;
    /** Gap below one row, as before: the row step is the row height plus this. */
    public static final int ROW_GAP = 2;

    /** Placement of the two header checkboxes. */
    public record Header(int firstX, int firstW, int secondX, int secondW) {}

    /**
     * Clip widths of the first two row text columns and the left edge of the third.
     * Title and id share the first segment, commands and access the second, and the
     * caller clips each text to its segment width.
     */
    public record Columns(int titleW, int secondX, int secondW, int thirdX) {}

    /**
     * Left edge and clip widths of the third column for one row. {@code warnX} is the
     * warning mark's left edge; with warnings the status text ends {@link #WARN_GAP}
     * before it instead of running under it. The by/provider text sits on the next
     * line, so the mark cannot reach it and it only keeps the right margin.
     */
    public record Third(int x, int statusW, int subW, int warnX) {}

    /** Top-left corner and size of one row button, relative to the row top. */
    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /**
     * Placement of one row's buttons. {@code rects} are in display order, {@code lines}
     * counts the button lines below the texts (0 without buttons, 1 beside the texts),
     * and {@code rowHeight}/{@code rowStep} reserve every line, so no button is drawn
     * past the row and scrolling still covers the last row.
     */
    public record Buttons(boolean stacked, int lines, int rowHeight, int rowStep, Rect[] rects) {}

    private GuiListLayout() {}

    /**
     * Header checkboxes for a screen of {@code width}. At width {@link #WIDE_MIN} and
     * above the first checkbox keeps its classic spot and width and the second shrinks
     * only when it would end past the right margin. Below that width the classic second
     * spot may itself sit past the margin, so both checkboxes share the space from
     * {@link #FIRST_CHECK_X} to the right margin with a {@link #CHECKBOX_GAP} between
     * them. Ui.checkbox clips its label to the given width and shows the full label
     * as a tooltip, so a shrunk checkbox stays readable and clickable.
     */
    public static Header header(int width) {
        if (width >= WIDE_MIN) {
            int secondW = Math.min(SECOND_CHECK_W, Math.max(1, width - SECOND_CHECK_X - MARGIN));
            return new Header(FIRST_CHECK_X, FIRST_CHECK_W, SECOND_CHECK_X, secondW);
        }
        int avail = width - MARGIN - FIRST_CHECK_X;
        int firstW = Math.max(1, (avail - CHECKBOX_GAP) / 2);
        int secondW = Math.max(1, avail - CHECKBOX_GAP - firstW);
        return new Header(FIRST_CHECK_X, firstW, FIRST_CHECK_X + firstW + CHECKBOX_GAP, secondW);
    }

    /** Width of one row text segment below {@link #WIDE_MIN}: the row split into three. */
    private static int segmentW(int width) {
        int avail = width - MARGIN - ROW_X;
        return Math.max(1, (avail - 2 * COLUMN_GAP) / 3);
    }

    /**
     * Row text columns for a screen of {@code width}. At width {@link #WIDE_MIN} and
     * above every classic spot and clip width stays. Below it the third column's
     * classic left edge (x=370) is off screen even at width 341, so the three columns
     * share the row width in equal segments; the caller clips each text to its segment
     * width, so a long text ends with an ellipsis instead of reaching past the edge or
     * overprinting the next column.
     */
    public static Columns columns(int width) {
        if (width >= WIDE_MIN) return new Columns(TITLE_W, SECOND_COL_X, SECOND_COL_W, THIRD_X);
        int segmentW = segmentW(width);
        int secondX = ROW_X + segmentW + COLUMN_GAP;
        return new Columns(segmentW, secondX, segmentW, secondX + segmentW + COLUMN_GAP);
    }

    /** Third column left edge and clip widths for a screen of {@code width}. */
    public static Third third(int width, boolean warn) {
        int warnX = width - WARN_FROM_RIGHT;
        if (width < WIDE_MIN) {
            Columns columns = columns(width);
            int statusLimit = warn ? warnX - WARN_GAP : width - MARGIN;
            int statusW = Math.min(columns.titleW(), Math.max(1, statusLimit - columns.thirdX()));
            int subW = Math.min(SUB_W, columns.titleW());
            return new Third(columns.thirdX(), statusW, subW, warnX);
        }
        int statusLimit = warn ? warnX - WARN_GAP : width - MARGIN;
        int statusW = Math.min(STATUS_W, Math.max(1, statusLimit - THIRD_X));
        int subW = Math.min(SUB_W, Math.max(1, width - MARGIN - THIRD_X));
        return new Third(THIRD_X, statusW, subW, warnX);
    }

    /** Total width of {@code widths} with {@link #BUTTON_GAP} between neighbours. */
    public static int totalWidth(int[] widths) {
        int total = 0;
        for (int w : widths) total += w;
        return widths.length > 1 ? total + BUTTON_GAP * (widths.length - 1) : total;
    }

    /**
     * Whether the buttons of the widest row drop below the row texts on a screen of
     * {@code width}: beside the texts they only fit once they start at {@link #BESIDE_MIN_X}
     * and end {@link #BUTTONS_RIGHT_INSET} before the right edge. This is the classic
     * threshold of the GUI list, unchanged.
     */
    public static boolean stacked(int width, int[] widestWidths) {
        return widestWidths.length > 0
                && BESIDE_MIN_X + totalWidth(widestWidths) > width - BUTTONS_RIGHT_INSET;
    }

    /**
     * Placements for the widest row's buttons on a screen of {@code width}; the stacked
     * decision comes from {@link #stacked(int, int[])}. The caller reserves the returned
     * row height for every row, so all rows keep one height.
     */
    public static Buttons rowButtons(int width, int[] widestWidths) {
        return rowButtons(width, widestWidths, stacked(width, widestWidths));
    }

    /**
     * Placements of one row's buttons, in display order, relative to the row top.
     * Beside the texts and on a stacked line that fits, the buttons keep their classic
     * right-aligned spot ending {@link #BUTTONS_RIGHT_INSET} before the right edge.
     * A stacked row that does not fit on one line wraps left-aligned at {@link #MARGIN}
     * and ends at most that margin before the right edge instead;
     * the row grows by {@link #BUTTON_LINE_STEP} per extra line. A single button wider
     * than the row still starts at the margin, so its label is never clipped.
     */
    public static Buttons rowButtons(int width, int[] widths, boolean stacked) {
        Rect[] rects = new Rect[widths.length];
        if (!stacked) {
            int x = Math.max(BESIDE_MIN_X, width - totalWidth(widths) - BUTTONS_RIGHT_INSET);
            for (int i = 0; i < widths.length; i++) {
                rects[i] = new Rect(x, BESIDE_BUTTON_Y, widths[i], BUTTON_H);
                x += widths[i] + BUTTON_GAP;
            }
            int lines = widths.length == 0 ? 0 : 1;
            return new Buttons(false, lines, BESIDE_ROW_H, BESIDE_ROW_H + ROW_GAP, rects);
        }
        if (widths.length == 0) {
            return new Buttons(true, 0, STACKED_ROW_H, STACKED_ROW_H + ROW_GAP, rects);
        }
        int total = totalWidth(widths);
        if (total <= width - 2 * MARGIN) {
            int x = width - total - BUTTONS_RIGHT_INSET;
            for (int i = 0; i < widths.length; i++) {
                rects[i] = new Rect(x, STACKED_BUTTON_Y, widths[i], BUTTON_H);
                x += widths[i] + BUTTON_GAP;
            }
            return new Buttons(true, 1, STACKED_ROW_H, STACKED_ROW_H + ROW_GAP, rects);
        }
        int x = MARGIN;
        int y = STACKED_BUTTON_Y;
        int lines = 1;
        for (int i = 0; i < widths.length; i++) {
            int w = widths[i];
            if (x > MARGIN && x + w > width - MARGIN) {
                x = MARGIN;
                y += BUTTON_LINE_STEP;
                lines++;
            }
            rects[i] = new Rect(x, y, w, BUTTON_H);
            x += w + BUTTON_GAP;
        }
        int height = rects[rects.length - 1].bottom() + BUTTON_GAP;
        return new Buttons(true, lines, height, height + ROW_GAP, rects);
    }

    /**
     * Scrollable content height of {@code rows} rows with this button placement, without
     * group headings. The last row's bottom stays inside it: every row reserves its
     * height plus {@link #ROW_GAP}, including the last one.
     */
    public static int contentHeight(int rows, Buttons buttons) {
        return rows <= 0 ? 0 : rows * buttons.rowStep();
    }
}
