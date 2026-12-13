package io.zfzfg.mygui.client.core;

/**
 * Size of the two converter result previews in the centre column. A small output keeps its
 * whole-number enlargement, exactly as before. A large output that cannot reach even 1× in
 * the column shrinks fractionally instead of staying at its full pixel size, so both previews
 * stay inside the column and never cover the library or the settings beside it.
 *
 * <p>The column widths themselves live here too ({@link #columns(int)}). The screen fixed
 * both side columns at 150px, so at scaled width 320 the centre kept 8px (a 1px preview)
 * and at 341 it kept 29px (9px previews). Below the width where the classic sides leave
 * the centre too little room, both sides shrink equally, down to {@link #MIN_SIDE_W}, so
 * the centre keeps at least {@link #MIN_CENTER_W}px and a 256px output still shows at
 * 45px. At 480 and above {@link #columns(int)} returns the classic sides unchanged.
 */
public final class ConverterPreviewFit {
    /** Horizontal gap between the two previews. */
    public static final int GAP = 8;
    /** Classic width of each side column, its outer margin included, as the screen drew it before. */
    public static final int SIDE_W = 150;
    /** Gap between two neighbouring columns on screen. */
    public static final int COLUMN_GAP = 6;
    /** Narrowest side column; its usable width (minus the 6px outer margin) is 94px. */
    public static final int MIN_SIDE_W = 100;
    /**
     * Centre width kept at narrow widths: room for two 45px previews of a 256px output
     * (each at least 40px), plus the gap between them and the 1px outlines on both sides.
     */
    public static final int MIN_CENTER_W = 100;

    /** Display size and scale of one preview, plus its checkerboard cell size. */
    public record Fit(int size, float scale, int checker) {
        /** Width of both previews including the gap between them. */
        public int totalWidth() {
            return size * 2 + GAP;
        }
    }

    /**
     * Widths of the library, centre and settings for a screen of {@code screenWidth} px,
     * in the screen's convention: the library is drawn at x=6 with width {@code leftW - 6},
     * the settings at x=screenWidth-{@code rightW} with width {@code rightW - 6}, and the
     * centre between them.
     */
    public record Columns(int leftW, int rightW, int centerW) {}

    private ConverterPreviewFit() {}

    /**
     * Columns for a screen of {@code screenWidth} px. Both sides shrink equally from the
     * classic {@link #SIDE_W} so the centre keeps at least {@link #MIN_CENTER_W}px, down
     * to {@link #MIN_SIDE_W} per side; from the width where the classic sides leave that
     * much room (and therefore at 480 and above) both sides stay at the classic width.
     * A screen narrower than the minimum sides plus centre still gets positive widths,
     * with the centre clamped to 1px.
     */
    public static Columns columns(int screenWidth) {
        int side = Math.max(MIN_SIDE_W,
                Math.min(SIDE_W, (screenWidth - MIN_CENTER_W - 2 * COLUMN_GAP) / 2));
        int center = Math.max(1, screenWidth - 2 * side - 2 * COLUMN_GAP);
        return new Columns(side, side, center);
    }

    /**
     * Fit for an output of {@code outputSize} px in a centre column of {@code columnW}×{@code columnH} px.
     * The box per preview follows the old layout: half the column width, capped by half the
     * column height (at least 64 px). Fractionally shrunk previews also leave 1 px on each side
     * for their outline, which the screen draws around the preview.
     */
    public static Fit of(int columnW, int columnH, int outputSize) {
        if (outputSize <= 0) return new Fit(1, 1, 4);
        int box = Math.min((columnW - GAP) / 2, Math.max(64, columnH / 2 - 20));
        int whole = box / outputSize;
        if (whole >= 1) return new Fit(outputSize * whole, whole, Math.max(4, whole * 2));
        int size = Math.max(1, Math.min(box, (columnW - GAP - 2) / 2));
        float scale = size / (float) outputSize;
        return new Fit(size, scale, 4);
    }
}
