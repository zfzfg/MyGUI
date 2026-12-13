package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The permission field of the GUI list access bar. At scaled width 480 (1920x1080 at GUI
 * scale 4) the classic spot at x=412 with width 140 ends at 552, so its right 72px and the
 * caret of a long permission were off screen. Wide widths keep the classic spot, 4px right
 * of the permission mode button (x=268, width 140) after the admin button grew to 162px.
 */
class AccessBarLayoutTest {
    private static final int HEIGHT = 480;

    private static AccessBarLayout.Field field(int width) {
        return AccessBarLayout.field(width, HEIGHT);
    }

    @Test
    void aWideScreenKeepsTheClassicSpotBesideTheModeButtons() {
        for (int width : new int[] {560, 640, 683, 855, 1280}) {
            AccessBarLayout.Field f = field(width);
            assertEquals(412, f.x(), "width " + width);
            assertEquals(HEIGHT - 50, f.y(), "width " + width + " keeps the mode button row");
            assertEquals(140, f.w(), "width " + width);
            int permissionRight = BottomBarLayout.access(width, HEIGHT).permission().right();
            assertTrue(f.x() >= permissionRight + BottomBarLayout.GAP,
                    "field stays clear of the permission button at width " + width);
        }
    }

    @Test
    void theFieldDropsToTheSaveRowAt480() {
        AccessBarLayout.Field f = field(480);
        assertEquals(8, f.x());
        assertEquals(HEIGHT - 32, f.y(), "second bar row, beside Save and Cancel");
        assertEquals(140, f.w(), "the field keeps its full width at 480");
        assertTrue(f.x() + f.w() <= 480 - AccessBarLayout.MARGIN, "fully on screen at 480");
        assertTrue(f.x() + f.w() <= 480 - AccessBarLayout.SAVE_FROM_RIGHT - 4,
                "ends before the Save button, without overlap");
    }

    @Test
    void theWideSpotEndsExactlyWhereItWouldLeaveTheMargin() {
        assertEquals(HEIGHT - 50, field(560).y(), "552 ends 8px before the right edge at 560");
        assertEquals(HEIGHT - 32, field(559).y(), "one pixel narrower already drops to the Save row");
    }

    @Test
    void theFieldStaysOnScreenAndClearOfSaveAtEveryWidth() {
        for (int width = 200; width <= 1280; width += 7) {
            AccessBarLayout.Field f = field(width);
            assertTrue(f.x() >= 0 && f.w() >= 1, "usable field at width " + width);
            assertTrue(f.x() + f.w() <= width - AccessBarLayout.MARGIN,
                    "field ends at " + (f.x() + f.w()) + " at width " + width);
            int saveY = HEIGHT - 64 + 32;
            if (f.y() == saveY) {
                assertTrue(f.x() + f.w() <= width - AccessBarLayout.SAVE_FROM_RIGHT - 4,
                        "field overlaps Save at width " + width);
            }
        }
    }

    @Test
    void aTinyWidthStillGetsANarrowerField() {
        // Below the widths the bar buttons themselves survive, the field only shrinks.
        AccessBarLayout.Field f = field(240);
        assertEquals(8, f.x());
        assertEquals(48, f.w(), "ends 4px before Save at width - 180");
        assertEquals(1, field(120).w(), "never a zero or negative width");
    }
}
