package io.zfzfg.mygui.client.core;

/**
 * Header checkboxes and third text column of the GUI list. At scaled width 480
 * (1920x1080 at GUI scale 4) the warnings-only checkbox at x=340 with width 160 ended
 * at 500, so its label and part of its click rect were off screen; the status text
 * clipped to 180px at x=370 reached 550 and was cut by the screen edge without an
 * ellipsis, and the warning mark at width-18 overprinted that text. Only the parts
 * that would leave their margin shrink: the first checkbox, the title and commands
 * columns and every classic spot stay, so at width 640 and above the header and rows
 * are unchanged. A clipped row text gains its ellipsis from Ui.clip.
 */
public final class GuiListLayout {
    /** Margin kept to the right edge. */
    public static final int MARGIN = 8;
    /** Classic spots of the two filter checkboxes beside the search field. */
    public static final int FIRST_CHECK_X = 180;
    public static final int FIRST_CHECK_W = 150;
    public static final int SECOND_CHECK_X = 340;
    public static final int SECOND_CHECK_W = 160;
    /** Classic left edge of the status and by/provider column. */
    public static final int THIRD_X = 370;
    /** Classic clip widths of the status text and of the by/provider text below it. */
    public static final int STATUS_W = 180;
    public static final int SUB_W = 140;
    /** The warning mark sits this far from the right edge. */
    public static final int WARN_FROM_RIGHT = 18;
    /** Gap the status text keeps to the warning mark when the row has warnings. */
    public static final int WARN_GAP = 4;

    /** Placement of the two header checkboxes. */
    public record Header(int firstX, int firstW, int secondX, int secondW) {}

    /**
     * Clip widths of the third column for one row. {@code warnX} is the warning mark's
     * left edge; with warnings the status text ends {@link #WARN_GAP} before it instead
     * of running under it. The by/provider text sits on the next line, so the mark
     * cannot reach it and it only keeps the right margin.
     */
    public record Third(int statusW, int subW, int warnX) {}

    private GuiListLayout() {}

    /**
     * Header checkboxes for a screen of {@code width}. The first checkbox keeps its
     * classic spot and width; the second shrinks only when it would end past the right
     * margin. Ui.checkbox clips its label to the given width and shows the full label
     * as a tooltip, so a shrunk checkbox stays readable and clickable.
     */
    public static Header header(int width) {
        int secondW = Math.min(SECOND_CHECK_W, Math.max(1, width - SECOND_CHECK_X - MARGIN));
        return new Header(FIRST_CHECK_X, FIRST_CHECK_W, SECOND_CHECK_X, secondW);
    }

    /** Third column clip widths for a screen of {@code width}. */
    public static Third third(int width, boolean warn) {
        int statusLimit = warn ? width - WARN_FROM_RIGHT - WARN_GAP : width - MARGIN;
        int statusW = Math.min(STATUS_W, Math.max(1, statusLimit - THIRD_X));
        int subW = Math.min(SUB_W, Math.max(1, width - MARGIN - THIRD_X));
        return new Third(statusW, subW, width - WARN_FROM_RIGHT);
    }
}
