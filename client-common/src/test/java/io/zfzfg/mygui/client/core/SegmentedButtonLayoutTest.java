package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Segmented rows in the inspector sidebar: 128px wide normally, 168px with wide sidebars.
 * The equal split leaves 34px (normal) or 48px (wide) for a label in a three-button row
 * and 56px or 76px in a two-button row, because {@code Ui.button} clips at width minus 6.
 * The German fit, distribute and chain labels and the English distribute labels below are
 * measured at Minecraft font width and exceed their equal share, so they used to clip.
 */
class SegmentedButtonLayoutTest {
    private static final int NORMAL = 128;
    private static final int WIDE = 168;

    private static void assertFullLabelsWithinSidebar(int sidebarW, int[] labelWidths, SegmentedButtonLayout.Place[] places) {
        assertEquals(labelWidths.length, places.length);
        for (int i = 0; i < places.length; i++) {
            SegmentedButtonLayout.Place p = places[i];
            assertTrue(p.x() >= 0 && p.x() + p.width() <= sidebarW,
                    "button " + i + " ends at " + (p.x() + p.width()) + ", past the sidebar width " + sidebarW);
            assertTrue(p.width() - SegmentedButtonLayout.TEXT_CHROME >= labelWidths[i],
                    "button " + i + " clips its " + labelWidths[i] + "px label at width " + p.width());
            if (i > 0 && places[i - 1].y() == p.y()) {
                assertTrue(p.x() >= places[i - 1].x() + places[i - 1].width() + SegmentedButtonLayout.GAP,
                        "buttons " + (i - 1) + " and " + i + " overlap");
            }
        }
    }

    @Test
    void aRowWhoseLabelsFitKeepsTheEqualSplit() {
        int[] labels = {27, 29, 33};
        SegmentedButtonLayout.Place[] normal = SegmentedButtonLayout.place(NORMAL, labels);
        assertEquals(new SegmentedButtonLayout.Place(0, 0, 40), normal[0]);
        assertEquals(new SegmentedButtonLayout.Place(43, 0, 40), normal[1]);
        assertEquals(new SegmentedButtonLayout.Place(86, 0, 40), normal[2]);
        assertEquals(1, SegmentedButtonLayout.rows(normal));
        assertEquals(18, SegmentedButtonLayout.height(SegmentedButtonLayout.rows(normal)));

        SegmentedButtonLayout.Place[] wide = SegmentedButtonLayout.place(WIDE, labels);
        assertEquals(new SegmentedButtonLayout.Place(0, 0, 54), wide[0]);
        assertEquals(new SegmentedButtonLayout.Place(57, 0, 54), wide[1]);
        assertEquals(new SegmentedButtonLayout.Place(114, 0, 54), wide[2]);
        assertEquals(1, SegmentedButtonLayout.rows(wide));
    }

    @Test
    void theGermanFitRowWrapsToASecondLineAtTheNormalSidebar() {
        // "Strecken" (45) and "Einpassen" (50) against 34px of equal share, plus a short third label.
        int[] labels = {45, 50, 30};
        SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(NORMAL, labels);
        assertEquals(new SegmentedButtonLayout.Place(0, 0, 57), places[0]);
        assertEquals(new SegmentedButtonLayout.Place(60, 0, 62), places[1]);
        assertEquals(new SegmentedButtonLayout.Place(0, SegmentedButtonLayout.ROW_STEP, 42), places[2]);
        assertEquals(2, SegmentedButtonLayout.rows(places));
        assertEquals(36, SegmentedButtonLayout.height(SegmentedButtonLayout.rows(places)));
        assertFullLabelsWithinSidebar(NORMAL, labels, places);
    }

    @Test
    void theGermanFitRowPacksOnOneLineAtTheWideSidebar() {
        // 50px still exceeds the 48px equal share at 168px, but the label-sized buttons fit side by side.
        int[] labels = {45, 50, 30};
        SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(WIDE, labels);
        assertEquals(new SegmentedButtonLayout.Place(0, 0, 57), places[0]);
        assertEquals(new SegmentedButtonLayout.Place(60, 0, 62), places[1]);
        assertEquals(new SegmentedButtonLayout.Place(125, 0, 42), places[2]);
        assertEquals(1, SegmentedButtonLayout.rows(places));
        assertEquals(18, SegmentedButtonLayout.height(SegmentedButtonLayout.rows(places)));
        assertFullLabelsWithinSidebar(WIDE, labels, places);
    }

    @Test
    void distributeLabelsWrapAtBothSidebarWidths() {
        int[][] rows = {{100, 87}, {112, 100}};
        for (int sidebarW : new int[] {NORMAL, WIDE}) {
            for (int[] labels : rows) {
                SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(sidebarW, labels);
                assertEquals(new SegmentedButtonLayout.Place(0, 0, labels[0] + 12), places[0]);
                assertEquals(new SegmentedButtonLayout.Place(0, SegmentedButtonLayout.ROW_STEP, labels[1] + 12), places[1]);
                assertEquals(2, SegmentedButtonLayout.rows(places));
                assertEquals(36, SegmentedButtonLayout.height(SegmentedButtonLayout.rows(places)));
                assertFullLabelsWithinSidebar(sidebarW, labels, places);
            }
        }
    }

    @Test
    void theGermanChainLabelsWrapAtBothSidebarWidths() {
        int[] labels = {91, 93};
        for (int sidebarW : new int[] {NORMAL, WIDE}) {
            SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(sidebarW, labels);
            assertEquals(new SegmentedButtonLayout.Place(0, 0, 103), places[0]);
            assertEquals(new SegmentedButtonLayout.Place(0, SegmentedButtonLayout.ROW_STEP, 105), places[1]);
            assertEquals(2, SegmentedButtonLayout.rows(places));
            assertFullLabelsWithinSidebar(sidebarW, labels, places);
        }
    }

    @Test
    void aSingleButtonKeepsTheFullWidthAndAnOversizedLabelIsCappedAtIt() {
        assertEquals(new SegmentedButtonLayout.Place(0, 0, NORMAL),
                SegmentedButtonLayout.place(NORMAL, new int[] {90})[0]);
        SegmentedButtonLayout.Place[] oversized = SegmentedButtonLayout.place(NORMAL, new int[] {200});
        assertEquals(new SegmentedButtonLayout.Place(0, 0, NORMAL), oversized[0]);
        assertEquals(1, SegmentedButtonLayout.rows(oversized));
    }

    @Test
    void heightsGrowByOneRowStepAndNeverBelowOneRow() {
        assertEquals(18, SegmentedButtonLayout.height(0));
        assertEquals(18, SegmentedButtonLayout.height(1));
        assertEquals(36, SegmentedButtonLayout.height(2));
        assertEquals(54, SegmentedButtonLayout.height(3));
        assertEquals(1, SegmentedButtonLayout.rows(new SegmentedButtonLayout.Place[0]));
        assertEquals(0, SegmentedButtonLayout.place(NORMAL, new int[0]).length);
    }
}
