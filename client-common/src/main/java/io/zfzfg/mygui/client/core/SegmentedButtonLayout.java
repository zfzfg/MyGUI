package io.zfzfg.mygui.client.core;

/**
 * Layout of one segmented button row in the editor inspector. While every label fits the
 * equal split of the sidebar width, the row looks exactly as it always did. A label that
 * does not fit gets a button sized to its label instead, and such buttons pack left to
 * right, wrapping to a second (or further) button line rather than clipping their text.
 * The caller measures the labels with the game font, so this stays testable without a game.
 */
public final class SegmentedButtonLayout {
    /** Space between two buttons on one line. */
    public static final int GAP = 3;
    /** Height of one button. */
    public static final int BUTTON_H = 14;
    /** Distance of the button line starts: button height plus a 4px gap. */
    public static final int ROW_STEP = BUTTON_H + 4;
    /** {@code Ui.button} clips a label at button width minus this much. */
    public static final int TEXT_CHROME = 6;
    /** Room around the label of a button sized to its label, like the other screens. */
    public static final int WRAPPED_PADDING = 12;

    /** Top-left offset and width of one button, relative to the row's top-left corner. */
    public record Place(int x, int y, int width) {}

    private SegmentedButtonLayout() {}

    /**
     * Places {@code labelWidths} in a row of {@code width} px. When every label fits its
     * equal share, each button gets that share on one line. Otherwise each button is as
     * wide as its label plus {@link #WRAPPED_PADDING} (capped at the row width) and the
     * buttons wrap to the next line when they no longer fit. A label wider than the row
     * still gets a full-width button at the line start instead of vanishing.
     */
    public static Place[] place(int width, int[] labelWidths) {
        int n = labelWidths.length;
        Place[] out = new Place[n];
        if (n == 0) return out;
        int equal = (width - (n - 1) * GAP) / n;
        boolean fits = true;
        for (int labelW : labelWidths) {
            if (Math.max(0, labelW) > equal - TEXT_CHROME) {
                fits = false;
                break;
            }
        }
        if (fits) {
            for (int i = 0; i < n; i++) out[i] = new Place(i * (equal + GAP), 0, equal);
            return out;
        }
        int x = 0, row = 0;
        boolean rowEmpty = true;
        for (int i = 0; i < n; i++) {
            int bw = Math.min(Math.max(0, width), Math.max(0, labelWidths[i]) + WRAPPED_PADDING);
            if (!rowEmpty && x + GAP + bw > width) {
                row++;
                x = 0;
                rowEmpty = true;
            }
            if (!rowEmpty) x += GAP;
            out[i] = new Place(x, row * ROW_STEP, bw);
            x += bw;
            rowEmpty = false;
        }
        return out;
    }

    /** Button lines used by these placements; 1 when there are none. */
    public static int rows(Place[] places) {
        int rows = 1;
        for (Place p : places) rows = Math.max(rows, p.y() / ROW_STEP + 1);
        return rows;
    }

    /** Height one segmented row advances the inspector cursor; one line is the classic 18px. */
    public static int height(int rows) {
        return Math.max(1, rows) * ROW_STEP;
    }
}
