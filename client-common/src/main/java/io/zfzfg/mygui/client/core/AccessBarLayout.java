package io.zfzfg.mygui.client.core;

/**
 * Place of the permission field in the GUI list access bar. Beside the mode buttons it
 * sits at the classic spot as long as it fits; at narrow widths such as 480 it would run
 * off screen and hide the caret at the end of a long permission, so it drops to the
 * second bar row, left of the width-relative Save button, where that row is empty.
 */
public final class AccessBarLayout {
    /** Classic field width and left edge, beside the mode buttons (after the permission button at 268+140). */
    public static final int FIELD_W = 140;
    public static final int FIELD_X = 412;
    /** Margin kept to the screen edges. */
    public static final int MARGIN = 8;
    /** Left edge of the Save button is this far from the right edge, as drawn by the bar. */
    public static final int SAVE_FROM_RIGHT = 180;

    /** Top-left corner and width of the permission field. */
    public record Field(int x, int y, int w) {}

    private AccessBarLayout() {}

    /**
     * Field for a screen of {@code width}×{@code height}. The wide spot (the mode button
     * row, 14px below the bar top at {@code height - 64}) is kept while the field ends
     * {@link #MARGIN} before the right edge. Below that the field uses the Save row
     * ({@code height - 32}), shrunk only when even that row's space before Save runs out.
     */
    public static Field field(int width, int height) {
        if (FIELD_X + FIELD_W <= width - MARGIN) return new Field(FIELD_X, height - 50, FIELD_W);
        int beforeSave = width - SAVE_FROM_RIGHT - MARGIN - 4;
        return new Field(MARGIN, height - 32, Math.min(FIELD_W, Math.max(1, beforeSave)));
    }
}
