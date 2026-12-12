package io.zfzfg.mygui.client.core;

/**
 * Where the editor toolbar buttons sit. They run left to right and wrap to a second row
 * instead of leaving the screen or sliding under the close button: the first row ends
 * before the close button, later rows may use the full width. As long as everything fits
 * on one row, the spacing and the height are exactly the classic single-row toolbar.
 */
public final class ToolbarLayout {
    public static final int START_X = 4;
    public static final int TOP_Y = 4;
    public static final int BUTTON_H = 14;
    /** Space between two buttons on one row. */
    public static final int GAP = 3;
    /** Extra space before a new button group. */
    public static final int GROUP_GAP = 4;
    /** Distance of the row starts: button height plus a 4px gap. */
    public static final int ROW_STEP = BUTTON_H + 4;

    /** Top-left corner of one button. */
    public record Place(int x, int y) {}

    private ToolbarLayout() {}

    /**
     * Places {@code widths} left to right. {@code groupBefore[i]} is extra space before
     * button i and drops when the button starts a row. Row 0 must end at
     * {@code firstRowLimit}, later rows at {@code restLimit}. A button wider than a whole
     * row still gets placed at the row start instead of vanishing.
     */
    public static Place[] place(int[] widths, int[] groupBefore, int firstRowLimit, int restLimit) {
        Place[] out = new Place[widths.length];
        int x = START_X, row = 0;
        boolean rowEmpty = true;
        for (int i = 0; i < widths.length; i++) {
            int gap = rowEmpty ? 0 : GAP + (groupBefore != null && i < groupBefore.length ? Math.max(0, groupBefore[i]) : 0);
            int limit = row == 0 ? firstRowLimit : restLimit;
            if (!rowEmpty && x + gap + widths[i] > limit) {
                row++;
                x = START_X;
                rowEmpty = true;
                gap = 0;
                limit = restLimit;
            }
            x += gap;
            out[i] = new Place(x, TOP_Y + row * ROW_STEP);
            x += widths[i];
            rowEmpty = false;
        }
        return out;
    }

    /** Rows used by these placements; 1 when there are none (the close button sits on row one). */
    public static int rows(Place[] places) {
        int rows = 1;
        for (Place p : places) rows = Math.max(rows, (p.y() - TOP_Y) / ROW_STEP + 1);
        return rows;
    }

    /** Toolbar height for {@code rows} rows; one row is the classic {@link Theme#TOOLBAR_H}. */
    public static int height(int rows) {
        return Theme.TOOLBAR_H + (Math.max(1, rows) - 1) * ROW_STEP;
    }

    /**
     * Cursor behind the last button of the first row, including the usual gap after it:
     * the spot the old single-row layout reported after its last button.
     */
    public static int firstRowEnd(int[] widths, Place[] places) {
        int end = START_X;
        for (int i = 0; i < places.length; i++) {
            if (places[i].y() != TOP_Y) break;
            end = places[i].x() + widths[i] + GAP;
        }
        return end;
    }
}
