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
 *
 * <p>The released/changes texts themselves at the very narrow widths 320 and 341
 * (1366x768 at GUI scale 4): at x=240 the German changes text (about 150px) would end
 * near x=380 and be cut by the screen edge, so {@link VersionsRowLayout#rightTextWidth}
 * limits them to the right margin and the caller clips with an ellipsis; at 480 they
 * fit in full and at 640 and above nothing changes.
 *
 * <p>The title and the version message clip before their neighbours on the same line:
 * the back button at width-70 and the released column at x=240. The widths are measured
 * in the game font: the German title with a valid 32-character id of wide letters is
 * 268px, and the {@code v12} prefix with two spaces is 26px. At 320 and 341 the title
 * limit cuts the 268px title (the caller then draws it with an ellipsis); at 480 it
 * fits in full. A long message ends {@link VersionsRowLayout#GAP} before the released
 * column at every width; at 480 a message within the limit is unclipped as before.
 */
class VersionsRowLayoutTest {
    private static final int[] DE = {54, 108, 66, 54};
    private static final int[] EN = {36, 54, 54, 48};
    private static final int DE_TEXTS_RIGHT = 390;
    private static final int EN_TEXTS_RIGHT = 385;
    /** Widths of the changes and released texts at x=240, mirrored like the buttons above. */
    private static final int DE_CHANGES_W = DE_TEXTS_RIGHT - VersionsRowLayout.TEXT_X;
    private static final int EN_CHANGES_W = EN_TEXTS_RIGHT - VersionsRowLayout.TEXT_X;
    private static final int DE_RELEASED_W = 11 * 6;
    private static final int EN_RELEASED_W = 8 * 6;
    /** Widest valid title (DE, 32 wide letters) and the "v12  " prefix, measured in the game font. */
    private static final int WIDE_TITLE_W = 268;
    private static final int PREFIX_V12_W = 26;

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
    void rightTextWidthEndsAtTheRightMargin() {
        assertEquals(72, VersionsRowLayout.rightTextWidth(320));
        assertEquals(93, VersionsRowLayout.rightTextWidth(341));
        assertEquals(232, VersionsRowLayout.rightTextWidth(480));
        assertEquals(392, VersionsRowLayout.rightTextWidth(640));
        for (int screenW : new int[] {320, 341, 480, 640}) {
            int limit = VersionsRowLayout.rightTextWidth(screenW);
            assertEquals(screenW - VersionsRowLayout.RIGHT_MARGIN, VersionsRowLayout.TEXT_X + limit,
                    "the limit ends at the right margin at " + screenW);
            // The caller clips each text to the limit, so no drawn text ends past it.
            for (int textW : new int[] {DE_CHANGES_W, EN_CHANGES_W, DE_RELEASED_W, EN_RELEASED_W}) {
                int drawnEnd = VersionsRowLayout.TEXT_X + Math.min(textW, limit);
                assertTrue(drawnEnd <= screenW - VersionsRowLayout.RIGHT_MARGIN,
                        "a " + textW + "px text ends at " + drawnEnd + " at width " + screenW);
            }
        }
    }

    @Test
    void rightTextsFitInFullAt480AndStayUnchangedAt640() {
        for (int screenW : new int[] {480, 640}) {
            int limit = VersionsRowLayout.rightTextWidth(screenW);
            assertTrue(limit >= DE_CHANGES_W && limit >= EN_CHANGES_W,
                    "the changes text fits unclipped at " + screenW);
            assertTrue(limit >= DE_RELEASED_W && limit >= EN_RELEASED_W,
                    "the released text fits unclipped at " + screenW);
        }
        // At 640 and above the clipped texts end exactly where they always did.
        assertEquals(DE_TEXTS_RIGHT,
                VersionsRowLayout.TEXT_X + Math.min(DE_CHANGES_W, VersionsRowLayout.rightTextWidth(640)));
        assertEquals(EN_TEXTS_RIGHT,
                VersionsRowLayout.TEXT_X + Math.min(EN_CHANGES_W, VersionsRowLayout.rightTextWidth(640)));
    }

    @Test
    void buttonsStackAt320And341WhenTheTextsReachTheMargin() {
        // The caller passes the unclipped text ends; the layout caps them at the right
        // margin, where the clipped texts end, so even a view-only row stacks instead
        // of covering the changes text beside it.
        assertStacked(DE, DE_TEXTS_RIGHT, 320);
        assertStacked(DE, DE_TEXTS_RIGHT, 341);
        assertStacked(EN, EN_TEXTS_RIGHT, 320);
        assertStacked(EN, EN_TEXTS_RIGHT, 341);
        assertStacked(new int[] {54}, DE_TEXTS_RIGHT, 320);
        assertStacked(new int[] {54}, DE_TEXTS_RIGHT, 341);
    }

    @Test
    void titleEndsBeforeTheBackButtonAt320And341() {
        assertEquals(250, VersionsRowLayout.backButtonX(320), "the back button keeps its old place");
        assertEquals(271, VersionsRowLayout.backButtonX(341));
        for (int screenW : new int[] {320, 341}) {
            int limit = VersionsRowLayout.titleWidth(screenW);
            assertEquals(VersionsRowLayout.backButtonX(screenW) - VersionsRowLayout.GAP,
                    VersionsRowLayout.TITLE_X + limit,
                    "the title limit ends a gap before the back button at " + screenW);
            // The caller clips the title to the limit, so it ends with an ellipsis
            // (a cut title) before the button instead of running under it.
            assertTrue(limit < WIDE_TITLE_W, "the widest title is cut at " + screenW);
            int drawnEnd = VersionsRowLayout.TITLE_X + Math.min(WIDE_TITLE_W, limit);
            assertTrue(drawnEnd <= VersionsRowLayout.backButtonX(screenW) - VersionsRowLayout.GAP,
                    "a clipped 268px title ends at " + drawnEnd + " at width " + screenW);
            assertTrue(VersionsRowLayout.TITLE_X + WIDE_TITLE_W > VersionsRowLayout.backButtonX(screenW),
                    "unclipped, the title would run under the button at " + screenW);
        }
        assertEquals(238, VersionsRowLayout.titleWidth(320));
        assertEquals(259, VersionsRowLayout.titleWidth(341));
    }

    @Test
    void titleFitsInFullAt480() {
        int limit = VersionsRowLayout.titleWidth(480);
        assertEquals(398, limit);
        assertTrue(limit >= WIDE_TITLE_W, "the widest valid title stays unclipped at 480");
        assertEquals(VersionsRowLayout.TITLE_X + WIDE_TITLE_W,
                VersionsRowLayout.TITLE_X + Math.min(WIDE_TITLE_W, limit),
                "the widest title ends exactly where it always did at 480");
    }

    @Test
    void longMessageEndsBeforeTheReleasedColumn() {
        // The old fixed 220px clip after the 26px "v12  " prefix ended at x=258,
        // 18px under the released column at x=240, at any width.
        assertEquals(198, VersionsRowLayout.messageWidth(PREFIX_V12_W));
        for (int prefixW : new int[] {14, PREFIX_V12_W, 32, 40}) {
            int limit = VersionsRowLayout.messageWidth(prefixW);
            int drawnEnd = VersionsRowLayout.ROW_TEXT_X + prefixW + limit;
            assertTrue(drawnEnd <= VersionsRowLayout.TEXT_X - VersionsRowLayout.GAP,
                    "a long message after a " + prefixW + "px prefix ends at " + drawnEnd);
            assertTrue(drawnEnd < VersionsRowLayout.TEXT_X,
                    "a long message stays clear of the released column at " + prefixW + "px prefix");
            assertTrue(limit >= 1, "the message clip never vanishes at " + prefixW + "px prefix");
        }
        // A wider version number leaves the message less room, never negative room.
        assertEquals(1, VersionsRowLayout.messageWidth(1000));
    }

    @Test
    void fittingMessageStaysUnclippedAt480() {
        int limit = VersionsRowLayout.messageWidth(PREFIX_V12_W);
        // A message within the limit draws in full, exactly as under the old clip.
        for (int messageW : new int[] {0, 80, limit}) {
            int drawnEnd = VersionsRowLayout.ROW_TEXT_X + PREFIX_V12_W + Math.min(messageW, limit);
            assertEquals(VersionsRowLayout.ROW_TEXT_X + PREFIX_V12_W + messageW, drawnEnd,
                    "a " + messageW + "px message is unclipped at 480");
        }
        // The limit is tighter than the old 220px only where the old clip ran under
        // the released column; short rows at 480 therefore look exactly as before.
        assertTrue(limit < 220, "the limit cuts the old overlap");
        assertEquals(VersionsRowLayout.TEXT_X - VersionsRowLayout.GAP,
                VersionsRowLayout.ROW_TEXT_X + PREFIX_V12_W + limit,
                "a clipped message ends a gap before the released column");
    }

    @Test
    void messagelessRowIsNotTheEmptyList() {
        // The server omits {@code message} when a version was saved without one (the
        // common case), so the row must show the no-message placeholder, not the
        // empty-list text "No versions yet." that an empty history shows.
        for (String message : new String[] {null, "", "   ", "\t"}) {
            assertTrue(VersionsRowLayout.isMessageless(message),
                    "a missing or blank message counts as no message");
        }
        for (String message : new String[] {"Sprecher", "  padded  ", "v1"}) {
            assertFalse(VersionsRowLayout.isMessageless(message),
                    "'" + message + "' is a real message");
        }
    }

    @Test
    void totalWidthCountsOneGapBetweenNeighbours() {
        assertEquals(0, VersionsRowLayout.totalWidth(new int[0]));
        assertEquals(54, VersionsRowLayout.totalWidth(new int[] {54}));
        assertEquals(DE[0] + DE[1] + DE[2] + DE[3] + 3 * VersionsRowLayout.GAP,
                VersionsRowLayout.totalWidth(DE));
    }
}
