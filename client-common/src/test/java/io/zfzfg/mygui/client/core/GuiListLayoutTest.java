package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Header and third column of the GUI list. At scaled width 480 (1920x1080 at GUI scale 4)
 * the warnings-only checkbox at x=340 with width 160 ended at 500, so its label and part of
 * its click rect were off screen; the status text clipped to 180px at x=370 reached 550 and
 * was cut by the screen edge, and the warning mark at width-18 overprinted it. Wide widths
 * keep the classic spots.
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
            for (boolean warn : new boolean[] {false, true}) {
                GuiListLayout.Third t = GuiListLayout.third(width, warn);
                assertEquals(180, t.statusW(), "width " + width + " warn=" + warn);
                assertEquals(140, t.subW(), "width " + width + " warn=" + warn);
                assertEquals(width - 18, t.warnX(), "width " + width);
                assertTrue(GuiListLayout.THIRD_X + t.statusW() <= t.warnX() - 4 || !warn,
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
        assertEquals(102, calm.statusW());
        assertEquals(102, calm.subW());
        assertTrue(GuiListLayout.THIRD_X + calm.statusW() <= 480 - GuiListLayout.MARGIN,
                "status ends before the edge at 480, so Ui.clip adds an ellipsis instead of the edge cutting it");
        assertTrue(GuiListLayout.THIRD_X + calm.subW() <= 480 - GuiListLayout.MARGIN,
                "by/provider ends before the edge at 480");
        GuiListLayout.Header h = GuiListLayout.header(480);
        assertTrue(h.secondW() >= 1 && calm.subW() >= 1 && calm.statusW() >= 1, "usable widths at 480");
    }

    @Test
    void theWarningMarkNeverOverprintsTheStatusText() {
        GuiListLayout.Third t = GuiListLayout.third(480, true);
        assertEquals(462, t.warnX(), "the classic mark spot, width - 18");
        assertEquals(88, t.statusW(), "status gives way so the mark keeps its gap");
        assertTrue(GuiListLayout.THIRD_X + t.statusW() <= t.warnX() - 4,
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
    void headerAndThirdColumnStayOnScreenAtEveryWidthFrom480Up() {
        for (int width = 480; width <= 1280; width += 7) {
            GuiListLayout.Header h = GuiListLayout.header(width);
            assertTrue(h.firstX() + h.firstW() <= h.secondX(), "checkboxes overlap at width " + width);
            assertTrue(h.secondX() + h.secondW() <= width - GuiListLayout.MARGIN,
                    "second checkbox ends at " + (h.secondX() + h.secondW()) + " at width " + width);
            for (boolean warn : new boolean[] {false, true}) {
                GuiListLayout.Third t = GuiListLayout.third(width, warn);
                assertTrue(t.statusW() >= 1 && t.subW() >= 1, "usable widths at width " + width);
                assertTrue(GuiListLayout.THIRD_X + t.subW() <= width - GuiListLayout.MARGIN,
                        "sub text reaches the edge at width " + width);
                if (warn) {
                    assertTrue(GuiListLayout.THIRD_X + t.statusW() <= t.warnX() - 4,
                            "status overprints the mark at width " + width);
                } else {
                    assertTrue(GuiListLayout.THIRD_X + t.statusW() <= width - GuiListLayout.MARGIN,
                            "status reaches the edge at width " + width);
                }
            }
        }
    }
}
