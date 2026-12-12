package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The editor toolbar at scaled widths 480 and 640 (1920x1080 at GUI scale 4 and 3):
 * every button must stay on screen, and the first row must end before the close button.
 * The widths mirror the DE/EN labels at font width plus 12px padding, in toolbar order:
 * new, save, save+release, undo, redo, grid, zoom out, zoom %, zoom in, preview,
 * versions, commands, settings gear. Extra group space sits before undo, grid and preview.
 */
class ToolbarLayoutTest {
    private static final int[] GROUP_GAPS = {0, 0, 0, 4, 0, 4, 0, 0, 0, 4, 0, 0, 0};
    private static final int[] DE = {30, 66, 150, 18, 18, 62, 18, 42, 18, 60, 66, 54, 18};
    private static final int[] EN = {30, 36, 108, 18, 18, 54, 18, 42, 18, 54, 60, 54, 18};
    private static final int DE_CLOSE = 66;
    private static final int EN_CLOSE = 42;

    private static ToolbarLayout.Place[] place(int[] widths, int screenW, int closeW) {
        return ToolbarLayout.place(widths, GROUP_GAPS, screenW - closeW - 8, screenW - 4);
    }

    private static void assertAllOnScreen(int[] widths, ToolbarLayout.Place[] places, int firstLimit, int restLimit) {
        assertEquals(widths.length, places.length);
        for (int i = 0; i < places.length; i++) {
            ToolbarLayout.Place p = places[i];
            int limit = p.y() == ToolbarLayout.TOP_Y ? firstLimit : restLimit;
            assertTrue(p.x() >= ToolbarLayout.START_X, "button " + i + " starts before the left margin");
            assertTrue(p.x() + widths[i] <= limit,
                    "button " + i + " ends at " + (p.x() + widths[i]) + ", past its row limit " + limit);
            if (i > 0 && places[i - 1].y() == p.y()) {
                assertTrue(p.x() >= places[i - 1].x() + widths[i - 1] + ToolbarLayout.GAP,
                        "buttons " + (i - 1) + " and " + i + " overlap");
            }
        }
    }

    @Test
    void aWideScreenKeepsTheSingleRowWithTheOldSpacing() {
        int[] widths = {30, 66, 150, 18, 18};
        int[] gaps = {0, 0, 0, 4, 0};
        ToolbarLayout.Place[] places = ToolbarLayout.place(widths, gaps, 1280, 1280);
        assertEquals(new ToolbarLayout.Place(4, 4), places[0]);
        assertEquals(new ToolbarLayout.Place(37, 4), places[1]);
        assertEquals(new ToolbarLayout.Place(106, 4), places[2]);
        assertEquals(new ToolbarLayout.Place(263, 4), places[3], "group gap before undo");
        assertEquals(new ToolbarLayout.Place(284, 4), places[4]);
        assertEquals(1, ToolbarLayout.rows(places));
        assertEquals(Theme.TOOLBAR_H, ToolbarLayout.height(1), "one row keeps the classic toolbar height");
        assertEquals(places[4].x() + widths[4] + ToolbarLayout.GAP, ToolbarLayout.firstRowEnd(widths, places));
    }

    @Test
    void germanLabelsWrapAt480InsteadOfRunningUnderTheCloseButton() {
        ToolbarLayout.Place[] places = place(DE, 480, DE_CLOSE);
        assertAllOnScreen(DE, places, 480 - DE_CLOSE - 8, 480 - 4);
        assertEquals(2, ToolbarLayout.rows(places));
        assertEquals(Theme.TOOLBAR_H + ToolbarLayout.ROW_STEP, ToolbarLayout.height(ToolbarLayout.rows(places)));
        // Versions, Commands and the gear are the last three and must survive the wrap.
        for (int i = 10; i < DE.length; i++) {
            assertTrue(places[i].x() + DE[i] <= 480 - 4, "button " + i + " is off screen at 480");
        }
    }

    @Test
    void germanLabelsWrapAt640() {
        ToolbarLayout.Place[] places = place(DE, 640, DE_CLOSE);
        assertAllOnScreen(DE, places, 640 - DE_CLOSE - 8, 640 - 4);
        assertEquals(2, ToolbarLayout.rows(places));
    }

    @Test
    void englishLabelsWrapAt480AndFitOnOneRowAt640() {
        ToolbarLayout.Place[] narrow = place(EN, 480, EN_CLOSE);
        assertAllOnScreen(EN, narrow, 480 - EN_CLOSE - 8, 480 - 4);
        assertEquals(2, ToolbarLayout.rows(narrow));

        ToolbarLayout.Place[] wide = place(EN, 640, EN_CLOSE);
        assertAllOnScreen(EN, wide, 640 - EN_CLOSE - 8, 640 - 4);
        assertEquals(1, ToolbarLayout.rows(wide), "English fits one row at 640, so the layout there is unchanged");
    }

    @Test
    void aButtonWiderThanItsRowStillGetsPlacedAtTheRowStart() {
        ToolbarLayout.Place[] places = ToolbarLayout.place(new int[] {500, 20}, new int[] {0, 4}, 406, 476);
        assertEquals(new ToolbarLayout.Place(4, 4), places[0]);
        assertEquals(new ToolbarLayout.Place(4, 4 + ToolbarLayout.ROW_STEP), places[1], "group gap drops at a row start");
        assertEquals(2, ToolbarLayout.rows(places));
    }

    @Test
    void heightsGrowByOneRowStepAndNeverBelowOneRow() {
        assertEquals(Theme.TOOLBAR_H, ToolbarLayout.height(0));
        assertEquals(Theme.TOOLBAR_H, ToolbarLayout.height(1));
        assertEquals(Theme.TOOLBAR_H + ToolbarLayout.ROW_STEP, ToolbarLayout.height(2));
        assertEquals(Theme.TOOLBAR_H + 2 * ToolbarLayout.ROW_STEP, ToolbarLayout.height(3));
        assertEquals(1, ToolbarLayout.rows(new ToolbarLayout.Place[0]));
    }
}
