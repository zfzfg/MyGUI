package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The editor settings rows below the colour scheme tiles (canvas colour, four segment rows,
 * two checkboxes, GUI design, Reset and Done) end 229px from the top. At scaled heights
 * 192 and 180 (for example 1366x768 at GUI scale 4 and below) they used to run off the
 * bottom of the screen with no way to reach them. The rows now scroll; a screen of 229px
 * or more keeps the classic layout with no scrolling at all.
 */
class SettingsScrollTest {
    /** Top of each scrolling row at scroll 0, in layout order. */
    private static final int[] ROW_TOPS = {69, 88, 105, 122, 139, 157, 176, 194, 213};
    /** Height of each row: fields and segment buttons, checkboxes, bottom buttons. */
    private static final int[] ROW_HEIGHTS = {14, 14, 14, 14, 14, 11, 11, 14, 16};
    private static final int GUISKIN = 7;
    private static final int BUTTONS = 8;

    @Test
    void aScreenOf229OrMoreKeepsTheClassicLayout() {
        for (int h = 229; h <= 400; h++) {
            assertEquals(0, SettingsScroll.maxScroll(h), "height " + h + " must not scroll");
            assertEquals(h, SettingsScroll.viewBottom(h), "height " + h + " keeps the full height");
            assertEquals(0, SettingsScroll.clamp(50, h), "height " + h + " pins the scroll to the top");
            for (int i = 0; i < ROW_TOPS.length; i++)
                assertTrue(SettingsScroll.fullyVisible(ROW_TOPS[i], ROW_HEIGHTS[i], h),
                        "row " + i + " must sit at its classic spot at height " + h);
        }
        assertEquals(69 + 160, SettingsScroll.VIEW_TOP + SettingsScroll.CONTENT_H,
                "the content ends where the classic layout ends");
    }

    @Test
    void everyRowIsReachableAt192And180() {
        for (int h : new int[] {192, 180}) {
            int max = SettingsScroll.maxScroll(h);
            assertTrue(max > 0, "height " + h + " must be scrollable");
            for (int i = 0; i < ROW_TOPS.length; i++) {
                boolean reachable = false;
                for (int s = 0; s <= max && !reachable; s++)
                    reachable = SettingsScroll.fullyVisible(ROW_TOPS[i] - s, ROW_HEIGHTS[i], h);
                assertTrue(reachable, "row " + i + " is never fully visible at height " + h);
            }
            assertTrue(SettingsScroll.fullyVisible(ROW_TOPS[BUTTONS] - max, ROW_HEIGHTS[BUTTONS], h),
                    "Reset and Done end on screen at the furthest scroll at height " + h);
            assertTrue(SettingsScroll.fullyVisible(ROW_TOPS[GUISKIN] - max, ROW_HEIGHTS[GUISKIN], h),
                    "GUI design is fully visible at the furthest scroll at height " + h);
            assertEquals(SettingsScroll.viewBottom(h), ROW_TOPS[BUTTONS] - max + ROW_HEIGHTS[BUTTONS],
                    "the buttons end flush with the scrolling area at height " + h);
        }
    }

    @Test
    void theWheelScrollIsClampedAtBothEnds() {
        int max = SettingsScroll.maxScroll(180);
        assertEquals(18, SettingsScroll.scrollBy(0, 180, 18));
        assertEquals(0, SettingsScroll.scrollBy(0, 180, -5), "scrolling up at the top stays at the top");
        assertEquals(0, SettingsScroll.scrollBy(10, 180, -18));
        assertEquals(max, SettingsScroll.scrollBy(max, 180, 18), "scrolling down at the end stays at the end");
        assertEquals(max, SettingsScroll.scrollBy(max - 3, 180, 18));
        assertEquals(0, SettingsScroll.scrollBy(10, 229, 18), "a fitting screen never scrolls");
    }

    @Test
    void aRowCutByTheScrollingAreaIsNotFullyVisible() {
        assertEquals(172, SettingsScroll.viewBottom(180));
        assertTrue(SettingsScroll.fullyVisible(69, 14, 180), "the canvas row at the top edge");
        assertFalse(SettingsScroll.fullyVisible(68, 14, 180), "one pixel under the header");
        assertTrue(SettingsScroll.fullyVisible(158, 14, 180), "ending exactly at the bottom edge");
        assertFalse(SettingsScroll.fullyVisible(159, 14, 180), "one pixel past the bottom edge");
    }

    @Test
    void aTinyScreenStillClampsInsteadOfGoingNegative() {
        for (int h = 0; h <= 229; h++) {
            assertTrue(SettingsScroll.viewHeight(h) >= 0, "view height at " + h);
            assertTrue(SettingsScroll.maxScroll(h) >= 0, "max scroll at " + h);
            assertTrue(SettingsScroll.clamp(-1, h) == 0 && SettingsScroll.clamp(9999, h) == SettingsScroll.maxScroll(h),
                    "clamp at " + h);
        }
        assertEquals(0, SettingsScroll.viewHeight(40));
        assertFalse(SettingsScroll.fullyVisible(69, 14, 40), "no field fits a screen without room for the header");
    }
}
