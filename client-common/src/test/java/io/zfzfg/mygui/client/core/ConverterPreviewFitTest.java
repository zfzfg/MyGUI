package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The converter previews at scaled widths 480 and 640 (1920x1080 at GUI scale 4 and 3):
 * the centre column is the screen width minus the 150px library and settings panels and
 * their gaps (168px at 480, 328px at 640 wide), and the preview row gets the screen height
 * minus toolbar and margins (236px at 270 high, 326px at 360 high). Both previews must fit
 * in that column; the small outputs keep their old whole-number sizes.
 */
class ConverterPreviewFitTest {
    private static final int COLUMN_480 = 480 - 312;
    private static final int COLUMN_640 = 640 - 312;
    private static final int HEIGHT_480 = 270 - 34;
    private static final int HEIGHT_640 = 360 - 34;

    private static void assertFit(int columnW, int columnH, int output, int size, float scale, int checker) {
        var fit = ConverterPreviewFit.of(columnW, columnH, output);
        String what = output + "px in a " + columnW + "px column";
        assertEquals(size, fit.size(), what + ": display size");
        assertEquals(scale, fit.scale(), 0.000001, what + ": scale");
        assertEquals(checker, fit.checker(), what + ": checker cell");
        assertEquals(size * 2 + ConverterPreviewFit.GAP, fit.totalWidth(), what + ": total width");
    }

    private static void assertInsideColumn(int columnW, int columnH, int output) {
        var fit = ConverterPreviewFit.of(columnW, columnH, output);
        int start = (columnW - fit.totalWidth()) / 2;
        assertTrue(start >= 0, output + "px preview starts at " + start + ", left of a " + columnW + "px column");
        assertTrue(start + fit.totalWidth() <= columnW,
                output + "px previews end at " + (start + fit.totalWidth()) + ", past a " + columnW + "px column");
    }

    @Test
    void outputs16To64KeepTheirWholeNumberSizesAt480And640() {
        // At 480 the box per preview is 80px, at 640 it is 143px (height-capped).
        assertFit(COLUMN_480, HEIGHT_480, 16, 80, 5, 10);
        assertFit(COLUMN_480, HEIGHT_480, 32, 64, 2, 4);
        assertFit(COLUMN_480, HEIGHT_480, 64, 64, 1, 4);
        assertFit(COLUMN_640, HEIGHT_640, 16, 128, 8, 16);
        assertFit(COLUMN_640, HEIGHT_640, 32, 128, 4, 8);
        assertFit(COLUMN_640, HEIGHT_640, 64, 128, 2, 4);
        // On a wide screen the box is 323px, so 256 still fits at 1× unchanged.
        assertFit(968, 686, 16, 320, 20, 40);
        assertFit(968, 686, 256, 256, 1, 4);
    }

    @Test
    void output128ShrinksFractionallyAt480ButStaysWholeAt640() {
        var narrow = ConverterPreviewFit.of(COLUMN_480, HEIGHT_480, 128);
        assertEquals(79, narrow.size(), "1px outline room on each side of the pair");
        assertEquals(79 / 128f, narrow.scale(), 0.000001);
        assertEquals(166, narrow.totalWidth());
        assertFit(COLUMN_640, HEIGHT_640, 128, 128, 1, 4);
    }

    @Test
    void output256ShrinksFractionallyAt480And640InsteadOfDrawingOverThePanels() {
        // Before the fix both previews stayed 256px (520px in total) at these widths.
        var at480 = ConverterPreviewFit.of(COLUMN_480, HEIGHT_480, 256);
        assertEquals(79, at480.size());
        assertEquals(79 / 256f, at480.scale(), 0.000001);
        assertEquals(4, at480.checker());
        assertEquals(166, at480.totalWidth());
        assertEquals(1, (COLUMN_480 - at480.totalWidth()) / 2, "the outline fits inside the column too");

        var at640 = ConverterPreviewFit.of(COLUMN_640, HEIGHT_640, 256);
        assertEquals(143, at640.size(), "height-capped box, the column is not full");
        assertEquals(143 / 256f, at640.scale(), 0.000001);
        assertEquals(294, at640.totalWidth());
        assertTrue(at640.scale() < 1, "fractional, so the screen draws it through the pose scale");
    }

    @Test
    void everyOutputSizeFitsInsideTheColumnAt480And640() {
        for (int output : new int[] {16, 32, 64, 128, 256}) {
            assertInsideColumn(COLUMN_480, HEIGHT_480, output);
            assertInsideColumn(COLUMN_640, HEIGHT_640, output);
        }
    }

    @Test
    void aShortColumnCapsTheBoxAndAZeroHeightColumnKeepsTheOldMinimum() {
        // Height cap 64px: 256 shrinks to it, 64 fits whole.
        assertFit(COLUMN_640, 100, 256, 64, 0.25f, 4);
        assertFit(COLUMN_640, 100, 64, 64, 1, 4);
        assertFit(COLUMN_640, 0, 64, 64, 1, 4);
    }

    @Test
    void aNonPositiveOutputSizeFallsBackToOnePixel() {
        var fit = ConverterPreviewFit.of(COLUMN_480, HEIGHT_480, 0);
        assertEquals(1, fit.size());
        assertEquals(1, fit.scale(), 0.000001);
        assertEquals(4, fit.checker());
    }
}
