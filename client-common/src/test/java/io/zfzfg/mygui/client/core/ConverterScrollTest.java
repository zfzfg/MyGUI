package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The image converter settings (size, mode, zoom, padding, sampling, colours, outline, key
 * colour and tolerance) end 246px from the top. At scaled heights 192 and 180 (for example
 * 1366x768 at GUI scale 4 and below) the outline row was cut off and the key and tolerance
 * rows sat off the bottom of the screen with no way to reach them. The column now scrolls;
 * a screen of 246px or more (and therefore 270px and up) keeps the classic layout.
 */
class ConverterScrollTest {
    /** Top of each setting row at scroll 0, in layout order (label and controls). */
    private static final int[] ROW_TOPS = {28, 55, 82, 99, 116, 143, 170, 202, 216, 233};
    /** Height of each row down to the bottom of its controls. */
    private static final int[] ROW_HEIGHTS = {23, 23, 13, 13, 23, 23, 23, 11, 13, 13};
    private static final int TOLERANCE = 9;

    @Test
    void aScreenOf246OrMoreKeepsTheClassicLayout() {
        for (int h = 246; h <= 400; h++) {
            assertEquals(0, ConverterScroll.maxScroll(h), "height " + h + " must not scroll");
            assertEquals(h, ConverterScroll.viewBottom(h), "height " + h + " keeps the full height");
            assertEquals(0, ConverterScroll.clamp(50, h), "height " + h + " pins the scroll to the top");
            for (int i = 0; i < ROW_TOPS.length; i++)
                assertTrue(ConverterScroll.fullyVisible(ROW_TOPS[i], ROW_HEIGHTS[i], h),
                        "row " + i + " must sit at its classic spot at height " + h);
        }
        assertEquals(28 + 218, ConverterScroll.VIEW_TOP + ConverterScroll.CONTENT_H,
                "the content ends where the classic layout ends");
    }

    @Test
    void everyRowIsReachableAt192And180() {
        for (int h : new int[] {192, 180}) {
            int max = ConverterScroll.maxScroll(h);
            assertTrue(max > 0, "height " + h + " must be scrollable");
            for (int i = 0; i < ROW_TOPS.length; i++) {
                boolean reachable = false;
                for (int s = 0; s <= max && !reachable; s++)
                    reachable = ConverterScroll.fullyVisible(ROW_TOPS[i] - s, ROW_HEIGHTS[i], h);
                assertTrue(reachable, "row " + i + " is never fully visible at height " + h);
            }
            assertTrue(ConverterScroll.fullyVisible(ROW_TOPS[TOLERANCE] - max, ROW_HEIGHTS[TOLERANCE], h),
                    "tolerance is fully visible at the furthest scroll at height " + h);
            assertEquals(ConverterScroll.viewBottom(h), ROW_TOPS[TOLERANCE] - max + ROW_HEIGHTS[TOLERANCE],
                    "tolerance ends flush with the scrolling area at height " + h);
        }
    }

    @Test
    void theWheelScrollIsClampedAtBothEnds() {
        int max = ConverterScroll.maxScroll(180);
        assertEquals(18, ConverterScroll.scrollBy(0, 180, 18));
        assertEquals(0, ConverterScroll.scrollBy(0, 180, -5), "scrolling up at the top stays at the top");
        assertEquals(0, ConverterScroll.scrollBy(10, 180, -18));
        assertEquals(max, ConverterScroll.scrollBy(max, 180, 18), "scrolling down at the end stays at the end");
        assertEquals(max, ConverterScroll.scrollBy(max - 3, 180, 18));
        assertEquals(0, ConverterScroll.scrollBy(10, 246, 18), "a fitting screen never scrolls");
    }

    @Test
    void aRowCutByTheScrollingAreaIsNotFullyVisible() {
        assertEquals(172, ConverterScroll.viewBottom(180));
        assertTrue(ConverterScroll.fullyVisible(28, 23, 180), "the size row at the top edge");
        assertFalse(ConverterScroll.fullyVisible(27, 23, 180), "one pixel under the toolbar");
        assertTrue(ConverterScroll.fullyVisible(159, 13, 180), "ending exactly at the bottom edge");
        assertFalse(ConverterScroll.fullyVisible(160, 13, 180), "one pixel past the bottom edge");
    }

    @Test
    void aTinyScreenStillClampsInsteadOfGoingNegative() {
        for (int h = 0; h <= 246; h++) {
            assertTrue(ConverterScroll.viewHeight(h) >= 0, "view height at " + h);
            assertTrue(ConverterScroll.maxScroll(h) >= 0, "max scroll at " + h);
            assertTrue(ConverterScroll.clamp(-1, h) == 0 && ConverterScroll.clamp(9999, h) == ConverterScroll.maxScroll(h),
                    "clamp at " + h);
        }
        assertEquals(0, ConverterScroll.viewHeight(20));
        assertFalse(ConverterScroll.fullyVisible(28, 23, 20), "no row fits a screen without room for the toolbar");
    }
}
