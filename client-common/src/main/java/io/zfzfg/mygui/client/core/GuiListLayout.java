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
}
