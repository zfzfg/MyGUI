package io.zfzfg.mygui.client.core;

/**
 * Vertical layout of the editor start screen: title, new-id field, template
 * cards, then the existing-GUIs heading and its GUI-list button. The classic
 * layout floors the top at 20px, so at scaled heights below 198px (180px and
 * 192px, for example 1366x768 at GUI scale 4 and smaller) the button below
 * the cards ran off the bottom of the screen and only a sliver of it stayed
 * clickable. Those heights get a compact layout instead: the top moves up,
 * the cards start closer under the id field, are a little shorter, and sit
 * closer to the heading. A screen where the classic button fits with the
 * bottom margin keeps every classic position exactly.
 */
public final class StartLayout {
    /** Height of the GUI-list button below the heading. */
    public static final int BUTTON_H = 16;
    /** Margin kept below the GUI-list button. */
    public static final int BOTTOM_MARGIN = 4;

    private static final int CLASSIC_TOP_MIN = 20;
    private static final int CLASSIC_CARDS_OFFSET = 62;
    private static final int CLASSIC_CARD_H = 70;
    /** Cards-to-heading gap in the classic layout. */
    private static final int CLASSIC_CARD_GAP = 14;
    /** Heading-to-button gap, the same in both layouts. */
    private static final int HEADING_GAP = 12;

    private static final int COMPACT_TOP_MAX = 10;
    private static final int COMPACT_CARDS_OFFSET = 60;
    private static final int COMPACT_CARD_H = 62;
    private static final int COMPACT_CARD_GAP = 8;
    /** Compact top to button bottom: cards offset, cards, gap, heading gap and button. */
    private static final int COMPACT_TOTAL = COMPACT_CARDS_OFFSET + COMPACT_CARD_H + COMPACT_CARD_GAP + HEADING_GAP + BUTTON_H;

    /** Rows of the start screen: top of the title block, template cards and the list button. */
    public record Layout(int topY, int cardsY, int cardH, int headingY, int listY) {}

    private StartLayout() {}

    /** Layout for a scaled screen height; the classic layout wherever its button fits. */
    public static Layout layout(int screenH) {
        int topY = Math.max(CLASSIC_TOP_MIN, screenH / 2 - 120);
        int cardsY = topY + CLASSIC_CARDS_OFFSET;
        int headingY = cardsY + CLASSIC_CARD_H + CLASSIC_CARD_GAP;
        int listY = headingY + HEADING_GAP;
        if (listY + BUTTON_H <= screenH - BOTTOM_MARGIN) {
            return new Layout(topY, cardsY, CLASSIC_CARD_H, headingY, listY);
        }
        int compactTop = Math.clamp(screenH - BOTTOM_MARGIN - COMPACT_TOTAL, 4, COMPACT_TOP_MAX);
        int compactCardsY = compactTop + COMPACT_CARDS_OFFSET;
        int compactHeadingY = compactCardsY + COMPACT_CARD_H + COMPACT_CARD_GAP;
        return new Layout(compactTop, compactCardsY, COMPACT_CARD_H, compactHeadingY, compactHeadingY + HEADING_GAP);
    }
}
