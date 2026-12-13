package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The version row buttons at scaled widths 480 and 640 (1920x1080 at GUI scale 4 and 3):
 * every button must stay on screen with its unclipped label (widths sized to the label),
 * and beside the texts they must start after the released/changes texts instead of
 * covering them. The widths mirror the DE/EN labels (view, restore, release, delete) at
 * roughly 6px per character plus 12px padding like the other screens; {@code textsRight}
 * mirrors the right end of the changes text at x=240 with two-digit counts (about 150px
 * in DE, 145px in EN), which is past the released text.
 */
class VersionsRowLayoutTest {
    private static final int[] DE = {54, 108, 66, 54};
    private static final int[] EN = {36, 54, 54, 48};
    private static final int DE_TEXTS_RIGHT = 390;
    private static final int EN_TEXTS_RIGHT = 385;

    private static VersionsRowLayout.Layout layout(int[] widths, int textsRight, int screenW) {
        return VersionsRowLayout.layout(screenW, widths, textsRight);
    }

    private static void assertOnScreen(int[] widths, int screenW) {
        int total = VersionsRowLayout.totalWidth(widths);
        int start = VersionsRowLayout.startX(screenW, total);
        assertTrue(start >= VersionsRowLayout.RIGHT_MARGIN, "buttons start off screen at " + screenW);
        assertEquals(screenW - VersionsRowLayout.RIGHT_MARGIN, start + total,
                "last button ends at the right margin at " + screenW);
    }

    private static void assertBeside(int[] widths, int textsRight, int screenW) {
        VersionsRowLayout.Layout layout = layout(widths, textsRight, screenW);
        assertFalse(layout.stacked(), "buttons stay beside the texts at " + screenW);
        assertEquals(VersionsRowLayout.ROW_H, layout.rowHeight());
        assertEquals(VersionsRowLayout.ROW_H + 2, layout.rowStep());
        assertEquals(VersionsRowLayout.BESIDE_BUTTON_Y, layout.buttonY());
        assertOnScreen(widths, screenW);
        int start = VersionsRowLayout.startX(screenW, VersionsRowLayout.totalWidth(widths));
        assertTrue(start >= textsRight + VersionsRowLayout.GAP,
                "buttons at " + start + " cover the texts ending at " + textsRight + " at width " + screenW);
    }

    private static void assertStacked(int[] widths, int textsRight, int screenW) {
        VersionsRowLayout.Layout layout = layout(widths, textsRight, screenW);
        assertTrue(layout.stacked(), "buttons drop below the texts at " + screenW);
        assertEquals(VersionsRowLayout.STACKED_ROW_H, layout.rowHeight());
        assertEquals(VersionsRowLayout.STACKED_ROW_H + 2, layout.rowStep());
        assertEquals(VersionsRowLayout.STACKED_BUTTON_Y, layout.buttonY());
        assertOnScreen(widths, screenW);
        // Below the second text line (top y+16, 9px font) and inside the grown row.
        assertTrue(layout.buttonY() >= 16 + 9, "buttons clear the second text line");
        assertTrue(layout.buttonY() + VersionsRowLayout.BUTTON_H <= layout.rowHeight(),
                "buttons end inside the row");
    }

    @Test
    void germanButtonsStackAt480And640() {
        // The old fixed start at width - 250 (230 at 480, 390 at 640) sat on the changes
        // text at x=240, and the fixed 78px restore button clipped its label.
        assertStacked(DE, DE_TEXTS_RIGHT, 480);
        assertStacked(DE, DE_TEXTS_RIGHT, 640);
    }

    @Test
    void englishButtonsStackAt480AndStayBesideAt640() {
        assertStacked(EN, EN_TEXTS_RIGHT, 480);
        assertBeside(EN, EN_TEXTS_RIGHT, 640);
    }

    @Test
    void wideScreensKeepTheClassicRow() {
        for (int screenW : new int[] {855, 1280}) {
            assertBeside(DE, DE_TEXTS_RIGHT, screenW);
            assertBeside(EN, EN_TEXTS_RIGHT, screenW);
        }
    }

    @Test
    void viewOnlyFitsBesideTheTextsAt480() {
        assertBeside(new int[] {54}, DE_TEXTS_RIGHT, 480);
    }

    @Test
    void theSwitchHappensExactlyWhereTheButtonsWouldTouchTheTexts() {
        int[] widths = {54};
        int textsRight = 390;
        int besideAt = textsRight + VersionsRowLayout.GAP + VersionsRowLayout.RIGHT_MARGIN + 54;
        assertFalse(layout(widths, textsRight, besideAt).stacked(), "starting right after the texts fits");
        assertTrue(layout(widths, textsRight, besideAt - 1).stacked(), "one pixel narrower stacks");
    }

    @Test
    void scrollingStillReachesTheLastRow() {
        for (VersionsRowLayout.Layout layout : new VersionsRowLayout.Layout[] {
                layout(DE, DE_TEXTS_RIGHT, 1280), layout(DE, DE_TEXTS_RIGHT, 480)}) {
            int rows = 7;
            int lastBottom = (rows - 1) * layout.rowStep() + layout.rowHeight();
            assertTrue(VersionsRowLayout.contentHeight(rows, layout) >= lastBottom,
                    "last row bottom stays inside the scrollable content");
        }
        assertEquals(36, VersionsRowLayout.contentHeight(1, layout(DE, DE_TEXTS_RIGHT, 1280)),
                "one classic row keeps the old content height");
        assertEquals(0, VersionsRowLayout.contentHeight(0, layout(DE, DE_TEXTS_RIGHT, 480)));
    }

    @Test
    void totalWidthCountsOneGapBetweenNeighbours() {
        assertEquals(0, VersionsRowLayout.totalWidth(new int[0]));
        assertEquals(54, VersionsRowLayout.totalWidth(new int[] {54}));
        assertEquals(DE[0] + DE[1] + DE[2] + DE[3] + 3 * VersionsRowLayout.GAP,
                VersionsRowLayout.totalWidth(DE));
    }
}
