package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The editor start screen at scaled heights 180 and 192 (for example 1366x768
 * at GUI scale 4 and smaller): the GUI-list button below the template cards
 * must lie fully on screen. At heights where the classic layout fits, every
 * position is exactly the classic one: top floored at 20, cards 62px below
 * the top and 70px high, heading 14px below the cards, button 12px below
 * the heading.
 */
class StartLayoutTest {
    private static int buttonBottom(StartLayout.Layout layout) {
        return layout.listY() + StartLayout.BUTTON_H;
    }

    @Test
    void theGuiListButtonFitsAt180() {
        StartLayout.Layout layout = StartLayout.layout(180);
        assertTrue(buttonBottom(layout) <= 180 - StartLayout.BOTTOM_MARGIN,
                "button ends at " + buttonBottom(layout) + " at height 180");
        assertTrue(layout.topY() >= 4, "title stays on screen");
        assertTrue(layout.topY() + 11 >= 18, "subtitle stays below the close button (y 4, height 14)");
        assertTrue(layout.cardsY() >= layout.topY() + 49 + 9, "cards stay below the id hint text");
        assertTrue(layout.headingY() > layout.cardsY() + layout.cardH(), "heading below the cards");
        assertTrue(layout.listY() > layout.headingY(), "button below the heading");
    }

    @Test
    void theGuiListButtonFitsAt192() {
        StartLayout.Layout layout = StartLayout.layout(192);
        assertTrue(buttonBottom(layout) <= 192 - StartLayout.BOTTOM_MARGIN,
                "button ends at " + buttonBottom(layout) + " at height 192");
        assertEquals(StartLayout.layout(180).listY(), layout.listY(), "both short heights use the same compact rows");
    }

    @Test
    void aClassicHeightKeepsTheOldLayoutExactly() {
        StartLayout.Layout at240 = StartLayout.layout(240);
        assertEquals(20, at240.topY());
        assertEquals(82, at240.cardsY());
        assertEquals(70, at240.cardH());
        assertEquals(166, at240.headingY());
        assertEquals(178, at240.listY());

        StartLayout.Layout at480 = StartLayout.layout(480);
        assertEquals(120, at480.topY());
        assertEquals(182, at480.cardsY());
        assertEquals(70, at480.cardH());
        assertEquals(266, at480.headingY());
        assertEquals(278, at480.listY());
    }

    @Test
    void theBoundaryHeightKeepsTheClassicLayout() {
        // Classic button bottom is 194; with the 4px bottom margin it fits from 198 up.
        StartLayout.Layout at198 = StartLayout.layout(198);
        assertEquals(20, at198.topY());
        assertEquals(70, at198.cardH());
        assertEquals(194, buttonBottom(at198));

        StartLayout.Layout at280 = StartLayout.layout(280);
        assertEquals(20, at280.topY(), "the classic floor at 280 is still 20");
        assertEquals(178, at280.listY());
    }

    @Test
    void evenShorterHeightsKeepTheButtonOnScreen() {
        StartLayout.Layout at170 = StartLayout.layout(170);
        assertTrue(buttonBottom(at170) <= 170 - StartLayout.BOTTOM_MARGIN,
                "button ends at " + buttonBottom(at170) + " at height 170");
        assertTrue(at170.topY() < StartLayout.layout(180).topY(), "the top shrinks further when even less room is left");
    }
}
