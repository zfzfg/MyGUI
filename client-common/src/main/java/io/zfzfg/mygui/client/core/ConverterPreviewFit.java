package io.zfzfg.mygui.client.core;

/**
 * Size of the two converter result previews in the centre column. A small output keeps its
 * whole-number enlargement, exactly as before. A large output that cannot reach even 1× in
 * the column shrinks fractionally instead of staying at its full pixel size, so both previews
 * stay inside the column and never cover the library or the settings beside it.
 */
public final class ConverterPreviewFit {
    /** Horizontal gap between the two previews. */
    public static final int GAP = 8;

    /** Display size and scale of one preview, plus its checkerboard cell size. */
    public record Fit(int size, float scale, int checker) {
        /** Width of both previews including the gap between them. */
        public int totalWidth() {
            return size * 2 + GAP;
        }
    }

    private ConverterPreviewFit() {}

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
