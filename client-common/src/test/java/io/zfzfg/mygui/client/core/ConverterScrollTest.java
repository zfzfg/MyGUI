package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The image converter settings (size, mode, zoom, padding, sampling, colours, outline, key
 * colour and tolerance). Button rows whose labels do not fit the equal split wrap to a
 * second line instead of clipping ({@code SegmentedButtonLayout}), so the content is
 * taller than the old single-line layout: at the classic 144px column the German mode
 * row wraps ("Strecken" below "Ganz"/"Ausschnitt", 236px content ending at 264px) while
 * the English rows fit in 218px (ending at 246px). At narrow widths (98px settings
 * column at scaled width 320) more rows wrap (German: 326px). The screen measures its
 * actual content height and passes it in; {@code CONTENT_H} is the classic German height.
 * At scaled heights 192 and 180 (for example 1366x768 at GUI scale 4 and below) the
 * column scrolls so every row stays reachable.
 */
class ConverterScrollTest {
    /** English classic layout: every button row fits on one line (218px content). */
    private static final int[] EN_TOPS = {28, 55, 82, 99, 116, 143, 170, 202, 216, 233};
    private static final int[] EN_HEIGHTS = {23, 23, 13, 13, 23, 23, 23, 11, 13, 13};
    private static final int EN_CONTENT_H = 218;
    /** German classic layout: the mode row wraps once (236px content). */
    private static final int[] DE_TOPS = {28, 55, 100, 117, 134, 161, 188, 220, 234, 251};
    private static final int[] DE_HEIGHTS = {23, 41, 13, 13, 23, 23, 23, 11, 13, 13};
    /** German layout at the narrow 98px column (326px content). */
    private static final int[] NARROW_DE_TOPS = {28, 73, 136, 153, 170, 215, 260, 310, 324, 341};
    private static final int[] NARROW_DE_HEIGHTS = {41, 59, 13, 13, 41, 41, 41, 11, 13, 13};
    private static final int NARROW_DE_CONTENT_H = 326;
    private static final int TOLERANCE = 9;

    // Label widths measured with the vanilla game font (button labels per row).
    private static final int[] SIZES = {12, 12, 12, 18, 18};
    private static final int[] MODE_DE = {24, 52, 45};
    private static final int[] MODE_EN = {27, 24, 38};
    private static final int[] SAMPLING_DE = {45, 55};
    private static final int[] SAMPLING_EN = {34, 57};
    private static final int[] COLOURS_DE = {26, 6, 6, 6, 6};
    private static final int[] COLOURS_EN = {24, 6, 6, 6, 6};
    private static final int[] OUTLINE_DE = {26, 32, 42};
    private static final int[] OUTLINE_EN = {24, 23, 26};

    private static void assertFullLabels(int columnW, int[] labelWidths) {
        SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(columnW, labelWidths);
        for (int i = 0; i < places.length; i++) {
            SegmentedButtonLayout.Place p = places[i];
            assertTrue(p.x() >= 0 && p.x() + p.width() <= columnW,
                    "button " + i + " ends past the column width " + columnW);
            assertTrue(p.width() - SegmentedButtonLayout.TEXT_CHROME >= labelWidths[i],
                    "button " + i + " clips its " + labelWidths[i] + "px label at width " + p.width());
        }
    }

    private static int wrappedRows(int columnW, int[]... rows) {
        int wrapped = 0;
        for (int[] labels : rows) wrapped += SegmentedButtonLayout.rows(SegmentedButtonLayout.place(columnW, labels)) - 1;
        return wrapped;
    }

    @Test
    void wrappedRowsShowEveryLabelAndMatchTheContentHeights() {
        for (int[] labels : new int[][] {SIZES, MODE_DE, MODE_EN, SAMPLING_DE, SAMPLING_EN, COLOURS_DE, COLOURS_EN, OUTLINE_DE, OUTLINE_EN})
            assertFullLabels(144, labels);
        for (int[] labels : new int[][] {SIZES, MODE_DE, MODE_EN, SAMPLING_DE, SAMPLING_EN, COLOURS_DE, COLOURS_EN, OUTLINE_DE, OUTLINE_EN})
            assertFullLabels(98, labels);

        // One wrapped line adds one SegmentedButtonLayout row step (18px) to the
        // single-line content (218px, the English classic layout above).
        assertEquals(1, wrappedRows(144, SIZES, MODE_DE, SAMPLING_DE, COLOURS_DE, OUTLINE_DE),
                "only the German mode row wraps at the classic width");
        assertEquals(0, wrappedRows(144, SIZES, MODE_EN, SAMPLING_EN, COLOURS_EN, OUTLINE_EN),
                "every English row fits one line at the classic width");
        assertEquals(ConverterScroll.CONTENT_H, EN_CONTENT_H + 18 * wrappedRows(144, SIZES, MODE_DE, SAMPLING_DE, COLOURS_DE, OUTLINE_DE),
                "CONTENT_H is the classic German wrapped height");
        assertEquals(6, wrappedRows(98, SIZES, MODE_DE, SAMPLING_DE, COLOURS_DE, OUTLINE_DE),
                "size, sampling, colours and outline wrap once and the mode row twice at 98px");
        assertEquals(NARROW_DE_CONTENT_H, EN_CONTENT_H + 18 * wrappedRows(98, SIZES, MODE_DE, SAMPLING_DE, COLOURS_DE, OUTLINE_DE),
                "the narrow German content height");
    }

    @Test
    void aScreenOf264OrMoreKeepsTheGermanClassicLayout() {
        assertEquals(236, ConverterScroll.CONTENT_H);
        for (int h = 264; h <= 400; h++) {
            assertEquals(0, ConverterScroll.maxScroll(h), "height " + h + " must not scroll");
            assertEquals(h, ConverterScroll.viewBottom(h), "height " + h + " keeps the full height");
            assertEquals(0, ConverterScroll.clamp(50, h), "height " + h + " pins the scroll to the top");
            for (int i = 0; i < DE_TOPS.length; i++)
                assertTrue(ConverterScroll.fullyVisible(DE_TOPS[i], DE_HEIGHTS[i], h),
                        "row " + i + " must sit at its classic spot at height " + h);
        }
        assertEquals(28 + 236, ConverterScroll.VIEW_TOP + ConverterScroll.CONTENT_H,
                "the German content ends where its classic layout ends");
        assertEquals(264, DE_TOPS[TOLERANCE] + DE_HEIGHTS[TOLERANCE], "the German tolerance row ends the content");
    }

    @Test
    void theEnglishClassicLayoutFitsFrom246() {
        for (int h = 246; h <= 400; h++) {
            assertEquals(0, ConverterScroll.maxScroll(h, EN_CONTENT_H), "height " + h + " must not scroll");
            for (int i = 0; i < EN_TOPS.length; i++)
                assertTrue(ConverterScroll.fullyVisible(EN_TOPS[i], EN_HEIGHTS[i], h, EN_CONTENT_H),
                        "row " + i + " must sit at its classic spot at height " + h);
        }
        assertEquals(246, ConverterScroll.VIEW_TOP + EN_CONTENT_H, "the English content ends at 246px");
    }

    @Test
    void everyRowIsReachableAt192And180() {
        assertReachable(DE_TOPS, DE_HEIGHTS, ConverterScroll.CONTENT_H);
        assertReachable(EN_TOPS, EN_HEIGHTS, EN_CONTENT_H);
        assertReachable(NARROW_DE_TOPS, NARROW_DE_HEIGHTS, NARROW_DE_CONTENT_H);
    }

    private static void assertReachable(int[] tops, int[] heights, int contentH) {
        for (int h : new int[] {192, 180}) {
            int max = ConverterScroll.maxScroll(h, contentH);
            assertTrue(max > 0, "height " + h + " must be scrollable");
            for (int i = 0; i < tops.length; i++) {
                boolean reachable = false;
                for (int s = 0; s <= max && !reachable; s++)
                    reachable = ConverterScroll.fullyVisible(tops[i] - s, heights[i], h, contentH);
                assertTrue(reachable, "row " + i + " is never fully visible at height " + h + " for content " + contentH);
            }
            assertTrue(ConverterScroll.fullyVisible(tops[TOLERANCE] - max, heights[TOLERANCE], h, contentH),
                    "tolerance is fully visible at the furthest scroll at height " + h + " for content " + contentH);
            assertEquals(ConverterScroll.viewBottom(h, contentH), tops[TOLERANCE] - max + heights[TOLERANCE],
                    "tolerance ends flush with the scrolling area at height " + h + " for content " + contentH);
        }
    }

    @Test
    void theWheelScrollIsClampedAtBothEnds() {
        int max = ConverterScroll.maxScroll(180);
        assertEquals(92, max);
        assertEquals(18, ConverterScroll.scrollBy(0, 180, 18));
        assertEquals(0, ConverterScroll.scrollBy(0, 180, -5), "scrolling up at the top stays at the top");
        assertEquals(0, ConverterScroll.scrollBy(10, 180, -18));
        assertEquals(max, ConverterScroll.scrollBy(max, 180, 18), "scrolling down at the end stays at the end");
        assertEquals(max, ConverterScroll.scrollBy(max - 3, 180, 18));
        assertEquals(0, ConverterScroll.scrollBy(10, 264, 18), "a fitting German screen never scrolls");
        assertEquals(0, ConverterScroll.scrollBy(10, 246, 18, EN_CONTENT_H), "a fitting English screen never scrolls");
        assertEquals(182, ConverterScroll.maxScroll(180, NARROW_DE_CONTENT_H));
        assertEquals(182, ConverterScroll.scrollBy(179, 180, 18, NARROW_DE_CONTENT_H),
                "the narrow content scrolls to its own end");
    }

    @Test
    void aRowCutByTheScrollingAreaIsNotFullyVisible() {
        assertEquals(172, ConverterScroll.viewBottom(180));
        assertEquals(172, ConverterScroll.viewBottom(180, NARROW_DE_CONTENT_H));
        assertTrue(ConverterScroll.fullyVisible(28, 23, 180), "the size row at the top edge");
        assertFalse(ConverterScroll.fullyVisible(27, 23, 180), "one pixel under the toolbar");
        assertTrue(ConverterScroll.fullyVisible(159, 13, 180), "ending exactly at the bottom edge");
        assertFalse(ConverterScroll.fullyVisible(160, 13, 180), "one pixel past the bottom edge");
        assertTrue(ConverterScroll.fullyVisible(55, 41, 180), "the wrapped German mode row fully visible");
        assertFalse(ConverterScroll.fullyVisible(132, 41, 180), "the wrapped mode row one pixel past the bottom edge");
    }

    @Test
    void aTinyScreenStillClampsInsteadOfGoingNegative() {
        for (int h = 0; h <= 264; h++) {
            assertTrue(ConverterScroll.viewHeight(h) >= 0, "view height at " + h);
            assertTrue(ConverterScroll.maxScroll(h) >= 0, "max scroll at " + h);
            assertTrue(ConverterScroll.clamp(-1, h) == 0 && ConverterScroll.clamp(9999, h) == ConverterScroll.maxScroll(h),
                    "clamp at " + h);
        }
        for (int h : new int[] {0, 20, 180, 192, 354}) {
            assertTrue(ConverterScroll.viewHeight(h, NARROW_DE_CONTENT_H) >= 0, "narrow view height at " + h);
            assertTrue(ConverterScroll.clamp(-1, h, NARROW_DE_CONTENT_H) == 0
                            && ConverterScroll.clamp(9999, h, NARROW_DE_CONTENT_H) == ConverterScroll.maxScroll(h, NARROW_DE_CONTENT_H),
                    "narrow clamp at " + h);
        }
        assertEquals(0, ConverterScroll.viewHeight(20));
        assertFalse(ConverterScroll.fullyVisible(28, 23, 20), "no row fits a screen without room for the toolbar");
    }
}
