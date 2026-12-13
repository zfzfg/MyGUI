package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 */
class GuiListLayoutTest {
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
}
