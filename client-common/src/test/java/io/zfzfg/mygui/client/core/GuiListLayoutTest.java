package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Header and row text columns of the GUI list. At scaled width 480 (1920x1080 at GUI scale 4)
 * the warnings-only checkbox at x=340 with width 160 ended at 500, so its label and part of
 * its click rect were off screen; the status text clipped to 180px at x=370 reached 550 and
 * was cut by the screen edge, and the warning mark at width-18 overprinted it. At scaled
 * widths 320 and 341 (1366x768 at GUI scale 4) the classic spots themselves were off screen:
 * the first checkbox ended at x=330, the second sat at x=340 with width 1, and the status,
 * by and provider texts were drawn at x=370. Below 480 both checkboxes share the space beside
 * the search field and the three row columns share the row width instead. Wide widths keep
 * the classic spots.
 *
 * <p>The row buttons below the texts are the same story at scaled widths 320 and 341
 * (1366x768 at GUI scale 4): the widest German row (design, released fields, duplicate,
 * reset, access, versions) needs about 375px with padding and gaps, so on its one
 * stacked line the last buttons ended past the right edge. They now wrap at the right
 * margin and the row grows by a button line; beside the texts, and on a stacked line
 * that fits, the classic right-aligned spot and the x=516 threshold are unchanged.
 */
class GuiListLayoutTest {
    /** Widest row per language, in display order, at font width plus 12px padding. */
    private static final int[] DE_WIDEST = {40, 92, 61, 73, 42, 57};
    private static final int[] EN_WIDEST = {40, 78, 54, 39, 43, 51};

    private static void assertButtonsOnScreen(GuiListLayout.Buttons buttons, int[] widths, int width) {
        assertEquals(widths.length, buttons.rects().length, "button count at width " + width);
        for (int i = 0; i < widths.length; i++) {
            GuiListLayout.Rect button = buttons.rects()[i];
            assertEquals(widths[i], button.w(), "button " + i + " keeps its width at width " + width);
            assertEquals(GuiListLayout.BUTTON_H, button.h(), "button " + i + " height at width " + width);
            assertTrue(button.x() >= 0, "button " + i + " starts off screen at width " + width + ": x=" + button.x());
            assertTrue(button.right() <= width - GuiListLayout.MARGIN,
                    "button " + i + " ends past the margin at width " + width + ": right=" + button.right());
            assertTrue(button.y() >= 0 && button.bottom() <= buttons.rowHeight(),
                    "button " + i + " drawn outside the reserved row at width " + width);
        }
        for (int i = 0; i < widths.length; i++) {
            for (int j = i + 1; j < widths.length; j++) {
                GuiListLayout.Rect a = buttons.rects()[i];
                GuiListLayout.Rect b = buttons.rects()[j];
                assertTrue(a.y() != b.y() || a.right() <= b.x() || b.right() <= a.x(),
                        "buttons " + i + " and " + j + " overlap at width " + width);
            }
        }
    }
    @Test
    void aWideScreenKeepsTheClassicHeaderAndThirdColumn() {
        for (int width : new int[] {640, 683, 855, 1280}) {
            GuiListLayout.Header h = GuiListLayout.header(width);
            assertEquals(180, h.firstX(), "width " + width);
            assertEquals(150, h.firstW(), "width " + width);
            assertEquals(340, h.secondX(), "width " + width);
            assertEquals(160, h.secondW(), "width " + width);
            GuiListLayout.Columns c = GuiListLayout.columns(width);
            assertEquals(180, c.titleW(), "width " + width);
            assertEquals(200, c.secondX(), "width " + width);
            assertEquals(160, c.secondW(), "width " + width);
            assertEquals(370, c.thirdX(), "width " + width);
            for (boolean warn : new boolean[] {false, true}) {
                GuiListLayout.Third t = GuiListLayout.third(width, warn);
                assertEquals(370, t.x(), "width " + width + " warn=" + warn);
                assertEquals(180, t.statusW(), "width " + width + " warn=" + warn);
                assertEquals(140, t.subW(), "width " + width + " warn=" + warn);
                assertEquals(width - 18, t.warnX(), "width " + width);
                assertTrue(t.x() + t.statusW() <= t.warnX() - 4 || !warn,
                        "warning mark clear of the status text at width " + width);
            }
        }
    }

    @Test
    void bothFilterCheckboxesFitAt480() {
        GuiListLayout.Header h = GuiListLayout.header(480);
        assertEquals(180, h.firstX());
        assertEquals(150, h.firstW(), "the first checkbox keeps its full width; only the second overflows");
        assertEquals(340, h.secondX());
        assertEquals(132, h.secondW(), "ends 8px before the right edge instead of at 500, off screen");
        assertTrue(h.secondX() + h.secondW() <= 480 - GuiListLayout.MARGIN,
                "second checkbox fully on screen at 480");
        assertTrue(h.firstX() + h.firstW() < h.secondX(), "no overlap between the checkboxes");
    }

    @Test
    void theSecondCheckboxShrinksOnlyWhenItWouldLeaveTheMargin() {
        assertEquals(160, GuiListLayout.header(508).secondW(), "500 ends 8px before the right edge at 508");
        assertEquals(159, GuiListLayout.header(507).secondW(), "one pixel narrower already shrinks it");
    }

    @Test
    void theThirdColumnEndsBeforeTheRightEdgeAt480() {
        GuiListLayout.Third calm = GuiListLayout.third(480, false);
        assertEquals(370, calm.x());
        assertEquals(102, calm.statusW());
        assertEquals(102, calm.subW());
        assertTrue(calm.x() + calm.statusW() <= 480 - GuiListLayout.MARGIN,
                "status ends before the edge at 480, so Ui.clip adds an ellipsis instead of the edge cutting it");
        assertTrue(calm.x() + calm.subW() <= 480 - GuiListLayout.MARGIN,
                "by/provider ends before the edge at 480");
        GuiListLayout.Header h = GuiListLayout.header(480);
        assertTrue(h.secondW() >= 1 && calm.subW() >= 1 && calm.statusW() >= 1, "usable widths at 480");
    }

    @Test
    void theWarningMarkNeverOverprintsTheStatusText() {
        GuiListLayout.Third t = GuiListLayout.third(480, true);
        assertEquals(462, t.warnX(), "the classic mark spot, width - 18");
        assertEquals(88, t.statusW(), "status gives way so the mark keeps its gap");
        assertTrue(t.x() + t.statusW() <= t.warnX() - 4,
                "status ends at least 4px before the mark at 480");
        assertTrue(t.warnX() < 480, "the mark itself stays on screen at 480");
    }

    @Test
    void theThirdColumnShrinksOnlyWhenItWouldLeaveTheMarginOrTheMark() {
        assertEquals(140, GuiListLayout.third(518, false).subW(), "510 ends 8px before the right edge at 518");
        assertEquals(139, GuiListLayout.third(517, false).subW(), "one pixel narrower already shrinks it");
        assertEquals(180, GuiListLayout.third(558, false).statusW(), "550 ends 8px before the right edge at 558");
        assertEquals(179, GuiListLayout.third(557, false).statusW());
        assertEquals(180, GuiListLayout.third(572, true).statusW(), "550 ends 4px before the mark at 572");
        assertEquals(179, GuiListLayout.third(571, true).statusW(), "one pixel narrower already shrinks it");
    }

    @Test
    void narrowWidths320And341KeepHeaderAndRowTextsOnScreen() {
        // 320: the space beside the search field (x=180 to the margin) is 132px, split
        // between both checkboxes; the row is split into three 94px segments.
        GuiListLayout.Header h320 = GuiListLayout.header(320);
        assertEquals(new GuiListLayout.Header(180, 61, 251, 61), h320,
                "at 320 the first checkbox no longer ends off screen at 330 and the second no longer sits at 340");
        GuiListLayout.Columns c320 = GuiListLayout.columns(320);
        assertEquals(new GuiListLayout.Columns(94, 114, 94, 216), c320,
                "at 320 the status column moves left from x=370 into its own segment");
        GuiListLayout.Third calm320 = GuiListLayout.third(320, false);
        assertEquals(216, calm320.x());
        assertEquals(94, calm320.statusW());
        assertEquals(94, calm320.subW(), "by/provider gets its segment instead of width 1 at x=370");
        GuiListLayout.Third warn320 = GuiListLayout.third(320, true);
        assertEquals(302, warn320.warnX());
        assertEquals(82, warn320.statusW(), "status ends 4px before the warning mark at 320");

        // 341: 153px beside the search field, three 101px row segments.
        GuiListLayout.Header h341 = GuiListLayout.header(341);
        assertEquals(new GuiListLayout.Header(180, 71, 261, 72), h341,
                "at 341 the second checkbox no longer sits at x=340 with width 1");
        GuiListLayout.Columns c341 = GuiListLayout.columns(341);
        assertEquals(new GuiListLayout.Columns(101, 121, 101, 230), c341);
        GuiListLayout.Third calm341 = GuiListLayout.third(341, false);
        assertEquals(230, calm341.x());
        assertEquals(101, calm341.statusW());
        assertEquals(101, calm341.subW());
        GuiListLayout.Third warn341 = GuiListLayout.third(341, true);
        assertEquals(323, warn341.warnX());
        assertEquals(89, warn341.statusW(), "status ends 4px before the warning mark at 341");

        for (int width : new int[] {320, 341}) {
            GuiListLayout.Header h = GuiListLayout.header(width);
            GuiListLayout.Columns c = GuiListLayout.columns(width);
            assertTrue(h.firstX() > 168, "first checkbox starts after the search field (ends at 168) at width " + width);
            assertTrue(h.firstX() + h.firstW() <= h.secondX(), "checkboxes overlap at width " + width);
            assertTrue(h.secondX() + h.secondW() <= width - GuiListLayout.MARGIN,
                    "second checkbox reaches past the margin at width " + width);
            assertTrue(h.firstW() >= 13 && h.secondW() >= 13,
                    "both checkboxes keep room for their box and a clipped label at width " + width);
            assertTrue(GuiListLayout.ROW_X + c.titleW() <= c.secondX(), "row columns overlap at width " + width);
            assertTrue(c.secondX() + c.secondW() <= c.thirdX(), "row columns overlap at width " + width);
            for (boolean warn : new boolean[] {false, true}) {
                GuiListLayout.Third t = GuiListLayout.third(width, warn);
                assertEquals(c.thirdX(), t.x(), "third column edge agrees at width " + width);
                assertTrue(t.x() >= 0 && t.statusW() >= 1 && t.subW() >= 1,
                        "status/by/provider texts are moved or clipped, not dropped, at width " + width);
                assertTrue(t.x() + t.subW() <= width - GuiListLayout.MARGIN,
                        "by/provider reaches past the margin at width " + width);
                if (warn) {
                    assertTrue(t.x() + t.statusW() <= t.warnX() - GuiListLayout.WARN_GAP,
                            "status overprints the mark at width " + width);
                } else {
                    assertTrue(t.x() + t.statusW() <= width - GuiListLayout.MARGIN,
                            "status reaches past the margin at width " + width);
                }
            }
        }
    }

    @Test
    void theClassicPlacementsReturnExactlyAt480() {
        assertEquals(new GuiListLayout.Header(180, 150, 340, 132), GuiListLayout.header(480));
        assertEquals(new GuiListLayout.Columns(180, 200, 160, 370), GuiListLayout.columns(480));
        assertEquals(370, GuiListLayout.third(480, false).x());
        assertEquals(370, GuiListLayout.third(480, true).x());
        // One pixel below, the narrow sharing takes over on both sides of the boundary.
        GuiListLayout.Header h479 = GuiListLayout.header(479);
        assertTrue(h479.firstX() + h479.firstW() <= h479.secondX(), "checkboxes overlap at 479");
        assertTrue(h479.secondX() + h479.secondW() <= 479 - GuiListLayout.MARGIN,
                "second checkbox reaches past the margin at 479");
        GuiListLayout.Third t479 = GuiListLayout.third(479, false);
        assertTrue(t479.x() + t479.statusW() <= 479 - GuiListLayout.MARGIN,
                "status reaches past the margin at 479");
    }

    @Test
    void headerAndRowTextsStayOnScreenAtEveryWidthFrom320Up() {
        for (int width = 320; width <= 1280; width += 7) {
            GuiListLayout.Header h = GuiListLayout.header(width);
            assertTrue(h.firstX() >= 0 && h.firstW() >= 1 && h.secondX() >= 0 && h.secondW() >= 1,
                    "unusable checkbox at width " + width);
            assertTrue(h.firstX() + h.firstW() <= h.secondX(), "checkboxes overlap at width " + width);
            assertTrue(h.secondX() + h.secondW() <= width - GuiListLayout.MARGIN,
                    "second checkbox ends at " + (h.secondX() + h.secondW()) + " at width " + width);
            assertTrue(h.firstX() + h.firstW() <= width - GuiListLayout.MARGIN,
                    "first checkbox ends at " + (h.firstX() + h.firstW()) + " at width " + width);
            GuiListLayout.Columns c = GuiListLayout.columns(width);
            assertTrue(c.titleW() >= 1 && c.secondW() >= 1, "unusable row segment at width " + width);
            assertTrue(GuiListLayout.ROW_X + c.titleW() <= c.secondX(), "row columns overlap at width " + width);
            assertTrue(c.secondX() + c.secondW() <= c.thirdX(), "row columns overlap at width " + width);
            for (boolean warn : new boolean[] {false, true}) {
                GuiListLayout.Third t = GuiListLayout.third(width, warn);
                assertEquals(c.thirdX(), t.x(), "third column edge disagrees at width " + width);
                if (width >= GuiListLayout.WIDE_MIN) {
                    assertEquals(GuiListLayout.THIRD_X, t.x(), "classic third spot moved at width " + width);
                }
                assertTrue(t.statusW() >= 1 && t.subW() >= 1, "usable widths at width " + width);
                assertTrue(t.x() + t.subW() <= width - GuiListLayout.MARGIN,
                        "sub text reaches the edge at width " + width);
                assertTrue(t.warnX() < width, "warning mark off screen at width " + width);
                if (warn) {
                    assertTrue(t.x() + t.statusW() <= t.warnX() - GuiListLayout.WARN_GAP,
                            "status overprints the mark at width " + width);
                } else {
                    assertTrue(t.x() + t.statusW() <= width - GuiListLayout.MARGIN,
                            "status reaches the edge at width " + width);
                }
            }
        }
    }

    @Test
    void germanRowButtonsWrapAt320And341InsteadOfRunningOffScreen() {
        assertEquals(385, GuiListLayout.totalWidth(DE_WIDEST),
                "the widest German buttons need about 375px with padding and gaps");
        // At 320 the buttons started at max(6, width-total-10)=6 on one line and the
        // last one ended near x=391, past the edge. Now access wraps to a second line.
        GuiListLayout.Buttons at320 = GuiListLayout.rowButtons(320, DE_WIDEST);
        assertTrue(at320.stacked(), "buttons drop below the texts at 320");
        assertEquals(2, at320.lines(), "the widest German row wraps at 320");
        assertEquals(GuiListLayout.STACKED_ROW_H + GuiListLayout.BUTTON_LINE_STEP, at320.rowHeight(),
                "the row grows by one button line at 320 instead of leaving the screen");
        assertEquals(70, at320.rowStep());
        assertButtonsOnScreen(at320, DE_WIDEST, 320);
        assertEquals(new GuiListLayout.Rect(8, 32, 40, 14), at320.rects()[0], "first line starts at the margin at 320");
        assertEquals(new GuiListLayout.Rect(213, 32, 73, 14), at320.rects()[3], "reset still fits the first line at 320");
        assertEquals(new GuiListLayout.Rect(8, 50, 42, 14), at320.rects()[4], "access wraps to the second line at 320");
        assertEquals(new GuiListLayout.Rect(54, 50, 57, 14), at320.rects()[5], "versions follows on the second line at 320");

        // At 341 access still fits the first line (ends 9px before the edge) and
        // versions wraps alone; before, the row ended near x=391 again.
        GuiListLayout.Buttons at341 = GuiListLayout.rowButtons(341, DE_WIDEST);
        assertTrue(at341.stacked(), "buttons drop below the texts at 341");
        assertEquals(2, at341.lines(), "the widest German row wraps at 341");
        assertEquals(68, at341.rowHeight(), "the row grows by one button line at 341");
        assertButtonsOnScreen(at341, DE_WIDEST, 341);
        assertEquals(new GuiListLayout.Rect(290, 32, 42, 14), at341.rects()[4], "access ends before the margin at 341");
        assertEquals(new GuiListLayout.Rect(8, 50, 57, 14), at341.rects()[5], "versions wraps to the second line at 341");

        for (GuiListLayout.Buttons buttons : new GuiListLayout.Buttons[] {at320, at341}) {
            for (GuiListLayout.Rect button : buttons.rects()) {
                assertTrue(button.y() >= GuiListLayout.STACKED_BUTTON_Y,
                        "buttons stay below the two text lines");
            }
        }
    }

    @Test
    void aPlainRowStaysInsideTheWidestRowsHeightAt320() {
        // A plain row shows the short open and delete labels instead of released
        // fields and reset; placed with the widest row's stacked decision, its
        // buttons still end inside the height the widest row reserves.
        GuiListLayout.Buttons widest = GuiListLayout.rowButtons(320, DE_WIDEST);
        GuiListLayout.Buttons plain = GuiListLayout.rowButtons(320,
                new int[] {40, 43, 61, 50, 42, 57}, widest.stacked());
        assertButtonsOnScreen(plain, new int[] {40, 43, 61, 50, 42, 57}, 320);
        for (GuiListLayout.Rect button : plain.rects()) {
            assertTrue(button.bottom() <= widest.rowHeight(),
                    "a plain row drawn past the reserved height at 320");
        }
    }

    @Test
    void stackedButtonsThatFitKeepTheirClassicRightAlignedLine() {
        for (int width : new int[] {480, 640, 683}) {
            GuiListLayout.Buttons buttons = GuiListLayout.rowButtons(width, DE_WIDEST);
            assertTrue(buttons.stacked(), "buttons drop below the texts at " + width);
            assertEquals(1, buttons.lines(), "one button line at " + width);
            assertEquals(GuiListLayout.STACKED_ROW_H, buttons.rowHeight(), "classic stacked height at " + width);
            assertEquals(52, buttons.rowStep(), "classic stacked step at " + width);
            assertButtonsOnScreen(buttons, DE_WIDEST, width);
            assertEquals(width - GuiListLayout.totalWidth(DE_WIDEST) - GuiListLayout.BUTTONS_RIGHT_INSET,
                    buttons.rects()[0].x(), "classic right-aligned start at " + width);
            assertEquals(width - GuiListLayout.BUTTONS_RIGHT_INSET,
                    buttons.rects()[buttons.rects().length - 1].right(), "classic right end at " + width);
            for (GuiListLayout.Rect button : buttons.rects()) {
                assertEquals(GuiListLayout.STACKED_BUTTON_Y, button.y(), "on the stacked line at " + width);
            }
        }
        GuiListLayout.Buttons at480 = GuiListLayout.rowButtons(480, DE_WIDEST);
        assertEquals(85, at480.rects()[0].x(), "at 480 the line starts where it always did");
        assertEquals(470, at480.rects()[5].right(), "at 480 the last button ends at width-10 as before");
    }

    @Test
    void wideWidthsKeepTheClassicBesideLineAndTheStackedThreshold() {
        int total = GuiListLayout.totalWidth(DE_WIDEST);
        int besideAt = GuiListLayout.BESIDE_MIN_X + total + GuiListLayout.BUTTONS_RIGHT_INSET;
        assertTrue(GuiListLayout.stacked(besideAt - 1, DE_WIDEST), "one pixel narrower than besideAt stacks");
        assertFalse(GuiListLayout.stacked(besideAt, DE_WIDEST), "at besideAt the buttons fit after x=516");

        for (int width : new int[] {besideAt, 1280}) {
            GuiListLayout.Buttons buttons = GuiListLayout.rowButtons(width, DE_WIDEST);
            assertFalse(buttons.stacked(), "buttons stay beside the texts at " + width);
            assertEquals(1, buttons.lines(), "one button line at " + width);
            assertEquals(GuiListLayout.BESIDE_ROW_H, buttons.rowHeight(), "classic row height at " + width);
            assertEquals(36, buttons.rowStep(), "classic row step at " + width);
            assertButtonsOnScreen(buttons, DE_WIDEST, width);
            assertEquals(Math.max(GuiListLayout.BESIDE_MIN_X, width - total - GuiListLayout.BUTTONS_RIGHT_INSET),
                    buttons.rects()[0].x(), "classic beside start at " + width);
            assertEquals(width - GuiListLayout.BUTTONS_RIGHT_INSET,
                    buttons.rects()[buttons.rects().length - 1].right(), "classic beside end at " + width);
            for (GuiListLayout.Rect button : buttons.rects()) {
                assertEquals(GuiListLayout.BESIDE_BUTTON_Y, button.y(), "on the second text line at " + width);
                assertTrue(button.x() >= GuiListLayout.BESIDE_MIN_X, "beside buttons start at x=516 at " + width);
            }
        }
        assertEquals(516, GuiListLayout.rowButtons(besideAt, DE_WIDEST).rects()[0].x(),
                "at the threshold the buttons start exactly at the classic x=516");
        assertFalse(GuiListLayout.stacked(320, new int[0]), "without buttons nothing stacks");
        assertEquals(0, GuiListLayout.rowButtons(320, new int[0]).lines(), "no buttons, no button lines");
        assertEquals(GuiListLayout.BESIDE_ROW_H, GuiListLayout.rowButtons(320, new int[0]).rowHeight(),
                "without buttons the row keeps the classic beside height");
    }

    @Test
    void rowButtonsStayOnScreenAtEveryWidthFrom320Up() {
        for (int width = 320; width <= 1280; width += 7) {
            for (int[] widths : new int[][] {DE_WIDEST, EN_WIDEST}) {
                GuiListLayout.Buttons buttons = GuiListLayout.rowButtons(width, widths);
                assertEquals(GuiListLayout.stacked(width, widths), buttons.stacked(),
                        "stacked decision disagrees at width " + width);
                assertButtonsOnScreen(buttons, widths, width);
                assertTrue(buttons.rowHeight() >= GuiListLayout.BESIDE_ROW_H,
                        "row shorter than the classic beside row at width " + width);
                assertEquals(buttons.rowHeight() + GuiListLayout.ROW_GAP, buttons.rowStep(),
                        "row step is height plus the classic gap at width " + width);
                if (!buttons.stacked()) {
                    assertEquals(1, buttons.lines(), "beside buttons on one line at width " + width);
                    assertEquals(GuiListLayout.BESIDE_ROW_H, buttons.rowHeight(),
                            "classic height beside the texts at width " + width);
                } else if (GuiListLayout.totalWidth(widths) <= width - 2 * GuiListLayout.MARGIN) {
                    assertEquals(1, buttons.lines(), "fitting stacked buttons on one line at width " + width);
                    assertEquals(GuiListLayout.STACKED_ROW_H, buttons.rowHeight(),
                            "classic stacked height at width " + width);
                } else {
                    assertTrue(buttons.lines() >= 2, "overflowing stacked buttons wrap at width " + width);
                    assertEquals(GuiListLayout.STACKED_ROW_H + (buttons.lines() - 1) * GuiListLayout.BUTTON_LINE_STEP,
                            buttons.rowHeight(), "wrapped row grows per line at width " + width);
                    assertEquals(8, buttons.rects()[0].x(), "wrapped line starts at the margin at width " + width);
                    assertEquals(GuiListLayout.STACKED_BUTTON_Y, buttons.rects()[0].y(),
                            "first wrapped line below the texts at width " + width);
                }
            }
        }
    }

    @Test
    void scrollingStillCoversTheLastRow() {
        for (int width : new int[] {320, 341, 480, 911, 1280}) {
            GuiListLayout.Buttons buttons = GuiListLayout.rowButtons(width, DE_WIDEST);
            for (int rows : new int[] {1, 7}) {
                int lastBottom = (rows - 1) * buttons.rowStep() + buttons.rowHeight();
                assertTrue(GuiListLayout.contentHeight(rows, buttons) >= lastBottom,
                        "last row bottom stays inside the scrollable content at width " + width);
                assertEquals(rows * buttons.rowStep(), GuiListLayout.contentHeight(rows, buttons),
                        "content height reserves every row step at width " + width);
            }
        }
        assertEquals(0, GuiListLayout.contentHeight(0, GuiListLayout.rowButtons(320, DE_WIDEST)));
        assertEquals(70, GuiListLayout.contentHeight(1, GuiListLayout.rowButtons(320, DE_WIDEST)),
                "one wrapped row reserves its grown height at 320");
        assertEquals(52, GuiListLayout.contentHeight(1, GuiListLayout.rowButtons(480, DE_WIDEST)),
                "one classic stacked row keeps the old content height at 480");
        assertEquals(36, GuiListLayout.contentHeight(1, GuiListLayout.rowButtons(1280, DE_WIDEST)),
                "one classic beside row keeps the old content height at 1280");
    }

    @Test
    void totalWidthCountsOneGapBetweenNeighbours() {
        assertEquals(0, GuiListLayout.totalWidth(new int[0]));
        assertEquals(54, GuiListLayout.totalWidth(new int[] {54}));
        assertEquals(DE_WIDEST[0] + DE_WIDEST[1] + DE_WIDEST[2] + DE_WIDEST[3] + DE_WIDEST[4] + DE_WIDEST[5]
                        + 5 * GuiListLayout.BUTTON_GAP,
                GuiListLayout.totalWidth(DE_WIDEST));
    }
}
