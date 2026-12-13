package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The F1 help popup at scaled heights 180 and 192 (for example 1366x768 at
 * GUI scale 4 and smaller): the capped height cannot hold all 19 shortcut
 * rows in one column, so the rows must spread over two columns instead of
 * the last ones (aspect, free, grid, preview) silently disappearing. At
 * height 254 and above the classic one-column layout is kept exactly:
 * 320px wide (or the screen minus its 8px margin), 246px high, keys 2/5 of
 * the width.
 */
class HelpLayoutTest {
    private static final int ROWS = 19;

    /** Every row lands inside the popup, and every row lands exactly once. */
    private static void assertAllRowsFit(HelpLayout.Layout layout, int screenW, int screenH) {
        assertTrue(layout.x() >= 0 && layout.y() >= 0, "popup starts on screen");
        assertTrue(layout.x() + layout.w() <= screenW, "popup ends within the width at " + screenW);
        assertTrue(layout.y() + layout.h() <= screenH, "popup ends within the height at " + screenH);
        boolean[] seen = new boolean[ROWS];
        for (int i = 0; i < ROWS; i++) {
            int col = i / layout.rowsPerColumn();
            int row = i % layout.rowsPerColumn();
            int rowX = layout.x() + col * layout.columnW();
            int rowY = layout.y() + HelpLayout.ROWS_TOP + row * HelpLayout.ROW;
            assertTrue(col < layout.columns(), "row " + i + " is in a drawn column");
            assertTrue(rowX + layout.columnW() <= layout.x() + layout.w(), "row " + i + " ends within the popup");
            assertTrue(rowY + HelpLayout.ROW <= layout.y() + layout.h(), "row " + i + " ends within the popup");
            assertTrue(!seen[i], "row " + i + " drawn once");
            seen[i] = true;
        }
        assertEquals(layout.w(), layout.columns() * layout.columnW(), "columns fill the popup width");
        assertEquals(layout.columnW() * 2 / 5, layout.keyW(), "keys take 2/5 of their column");
    }

    @Test
    void allRowsFitInTwoColumnsAt192() {
        HelpLayout.Layout layout = HelpLayout.layout(341, 192, ROWS);
        assertEquals(2, layout.columns());
        assertEquals(10, layout.rowsPerColumn());
        assertAllRowsFit(layout, 341, 192);
    }

    @Test
    void allRowsFitInTwoColumnsAt180() {
        HelpLayout.Layout layout = HelpLayout.layout(341, 180, ROWS);
        assertEquals(2, layout.columns());
        assertEquals(10, layout.rowsPerColumn());
        assertAllRowsFit(layout, 341, 180);
        assertEquals(HelpLayout.layout(341, 192, ROWS).h(), layout.h(), "both short heights use the same two-column rows");
    }

    @Test
    void aClassicHeightKeepsTheOldOneColumnLayoutExactly() {
        HelpLayout.Layout at254 = HelpLayout.layout(480, 254, ROWS);
        assertEquals(1, at254.columns());
        assertEquals(19, at254.rowsPerColumn());
        assertEquals(320, at254.w());
        assertEquals(246, at254.h());
        assertEquals(80, at254.x());
        assertEquals(4, at254.y());
        assertEquals(128, at254.keyW());
        assertAllRowsFit(at254, 480, 254);

        HelpLayout.Layout at480 = HelpLayout.layout(480, 480, ROWS);
        assertEquals(1, at480.columns());
        assertEquals(320, at480.w());
        assertEquals(246, at480.h());
        assertEquals(80, at480.x());
        assertEquals(117, at480.y());
    }

    @Test
    void thePopupKeepsTheClassicWidthWhenTheScreenIsNarrowerThan320() {
        HelpLayout.Layout layout = HelpLayout.layout(300, 254, ROWS);
        assertEquals(1, layout.columns());
        assertEquals(292, layout.w(), "classic width is the screen width minus 8");
        assertEquals(4, layout.x());
    }

    @Test
    void height253AlreadyUsesTwoColumns() {
        // One column needs 246px plus the 8px margin; at 253 only 245px are available.
        HelpLayout.Layout layout = HelpLayout.layout(480, 253, ROWS);
        assertEquals(2, layout.columns());
        assertAllRowsFit(layout, 480, 253);
    }

    @Test
    void aWideShortScreenGivesEachColumnTheClassicWidth() {
        HelpLayout.Layout layout = HelpLayout.layout(1000, 180, ROWS);
        assertEquals(2, layout.columns());
        assertEquals(640, layout.w());
        assertEquals(320, layout.columnW());
        assertEquals(128, layout.keyW());
        assertEquals(180, layout.x());
        assertAllRowsFit(layout, 1000, 180);
    }

    @Test
    void evenShorterHeightsStillShowEveryRow() {
        HelpLayout.Layout layout = HelpLayout.layout(341, 120, ROWS);
        assertAllRowsFit(layout, 341, 120);
        assertTrue(layout.columns() >= 3, "more rows per column do not fit at height 120, so more columns do");
    }
}
