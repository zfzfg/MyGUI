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
 *
 * <p>At scaled widths 320 and 341 (1366x768 at GUI scale 4 and smaller) the
 * DE/EN subtitle and id hint texts overflowed the right side unclipped. Their
 * clip widths now end {@link StartLayout#RIGHT_MARGIN} before that edge, so
 * {@code Ui.clip} ends them with an ellipsis there; at width 480 and above
 * both clip widths exceed every DE/EN wording of those texts, so they stay
 * exactly as they were. The no-creator warning at the bottom left (440px in
 * English, 419px in German) was unclipped the same way and clips the same
 * way now; at width 480 its clip exceeds both wordings.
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
    void narrowWidths320And341ClipSubtitleIdHintAndNoCreatorBeforeTheRightMargin() {
        // Block: 420px wide where it fits, 20px of margins in total below that.
        assertEquals(300, StartLayout.blockWidth(320));
        assertEquals(10, StartLayout.blockX(320));
        assertEquals(321, StartLayout.blockWidth(341));
        assertEquals(10, StartLayout.blockX(341));
        // Subtitle clip: block left edge to 8px before the right edge.
        assertEquals(302, StartLayout.subtitleWidth(320));
        assertEquals(323, StartLayout.subtitleWidth(341));
        // Id field and hint: left edge 70px left of centre, same right margin.
        assertEquals(90, StartLayout.idFieldX(320));
        assertEquals(222, StartLayout.idHintWidth(320));
        assertEquals(100, StartLayout.idFieldX(341));
        assertEquals(233, StartLayout.idHintWidth(341));
        // No-creator warning: left edge 16px, same right margin. Its DE/EN
        // wordings measure 419px/440px in the game font, so both clip there.
        assertEquals(16, StartLayout.NO_CREATOR_X);
        assertEquals(296, StartLayout.noCreatorWidth(320));
        assertEquals(317, StartLayout.noCreatorWidth(341));
        assertTrue(StartLayout.noCreatorWidth(320) < 419, "German warning clips at 320");
        assertTrue(StartLayout.noCreatorWidth(341) < 440, "English warning clips at 341");
    }

    @Test
    void width480KeepsSubtitleIdHintAndNoCreatorUnclipped() {
        // Measured in the game font, the longest DE/EN subtitle is about 325px
        // and the longest id hint (DE "already exists") about 278px, so at 480
        // Ui.clip returns both texts unchanged. The no-creator warning is
        // 419px in German and 440px in English, below its 456px clip there.
        assertEquals(420, StartLayout.blockWidth(480));
        assertEquals(30, StartLayout.blockX(480));
        assertEquals(442, StartLayout.subtitleWidth(480));
        assertEquals(170, StartLayout.idFieldX(480));
        assertEquals(302, StartLayout.idHintWidth(480));
        assertEquals(456, StartLayout.noCreatorWidth(480));
        assertTrue(StartLayout.noCreatorWidth(480) >= 440, "English warning fits at 480");
    }

    @Test
    void subtitleIdHintAndNoCreatorEndBeforeTheRightMarginAtEveryWidthFrom320Up() {
        for (int width = 320; width <= 1280; width++) {
            assertEquals(width - StartLayout.RIGHT_MARGIN,
                    StartLayout.blockX(width) + StartLayout.subtitleWidth(width),
                    "subtitle end at width " + width);
            assertEquals(width - StartLayout.RIGHT_MARGIN,
                    StartLayout.idFieldX(width) + StartLayout.idHintWidth(width),
                    "id hint end at width " + width);
            assertEquals(width - StartLayout.RIGHT_MARGIN,
                    StartLayout.NO_CREATOR_X + StartLayout.noCreatorWidth(width),
                    "no-creator warning end at width " + width);
            assertTrue(StartLayout.subtitleWidth(width) >= 1, "subtitle stays usable at width " + width);
            assertTrue(StartLayout.idHintWidth(width) >= 1, "id hint stays usable at width " + width);
            assertTrue(StartLayout.noCreatorWidth(width) >= 1, "no-creator warning stays usable at width " + width);
        }
    }

    @Test
    void evenShorterHeightsKeepTheButtonOnScreen() {
        StartLayout.Layout at170 = StartLayout.layout(170);
        assertTrue(buttonBottom(at170) <= 170 - StartLayout.BOTTOM_MARGIN,
                "button ends at " + buttonBottom(at170) + " at height 170");
        assertTrue(at170.topY() < StartLayout.layout(180).topY(), "the top shrinks further when even less room is left");
    }
}
