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
 *
 * <p>The subtitle and the id hint below the field were drawn unclipped: at
 * scaled widths 320 and 341 their DE/EN texts overflowed the right side,
 * partly past the edge itself. They now clip at {@link #RIGHT_MARGIN} before that edge; at width 480 and above
 * the clip widths exceed every DE/EN wording, so both texts stay unchanged.
 *
 * <p>The no-creator warning at the bottom left was drawn unclipped too: at
 * 440px in English and 419px in German it ran past the right edge at scaled
 * widths 320 and 341. It now clips at {@link #RIGHT_MARGIN} before that edge;
 * at width 480 the 456px clip exceeds both wordings, so it stays unchanged.
 */
public final class StartLayout {
    /** Height of the GUI-list button below the heading. */
    public static final int BUTTON_H = 16;
    /** Margin kept below the GUI-list button. */
    public static final int BOTTOM_MARGIN = 4;
    /** Margin kept to the right screen edge by the clipped start texts. */
    public static final int RIGHT_MARGIN = 8;
    /** Width of the centred start block: title, subtitle and template cards. */
    public static final int BLOCK_MAX_W = 420;
    /** Horizontal margin the block keeps on both sides where it is narrower than {@link #BLOCK_MAX_W}. */
    public static final int BLOCK_MARGIN = 20;
    /** Distance from the screen centre to the left edge of the new-id field and its texts. */
    public static final int ID_FIELD_CENTER_OFFSET = 70;
    /** Left edge of the no-creator warning at the bottom of the start screen. */
    public static final int NO_CREATOR_X = 16;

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

    /** Width of the centred start block at a scaled screen width. */
    public static int blockWidth(int screenW) {
        return Math.max(1, Math.min(BLOCK_MAX_W, screenW - BLOCK_MARGIN));
    }

    /** Left edge of the centred start block at a scaled screen width. */
    public static int blockX(int screenW) {
        return (screenW - blockWidth(screenW)) / 2;
    }

    /** Left edge of the new-id field, its label and its hint at a scaled screen width. */
    public static int idFieldX(int screenW) {
        return screenW / 2 - ID_FIELD_CENTER_OFFSET;
    }

    /** Clip width of the subtitle: from the block's left edge to {@link #RIGHT_MARGIN} before the right edge. */
    public static int subtitleWidth(int screenW) {
        return Math.max(1, screenW - RIGHT_MARGIN - blockX(screenW));
    }

    /** Clip width of the id hint: from the field's left edge to {@link #RIGHT_MARGIN} before the right edge. */
    public static int idHintWidth(int screenW) {
        return Math.max(1, screenW - RIGHT_MARGIN - idFieldX(screenW));
    }

    /** Clip width of the no-creator warning: from {@link #NO_CREATOR_X} to {@link #RIGHT_MARGIN} before the right edge. */
    public static int noCreatorWidth(int screenW) {
        return Math.max(1, screenW - RIGHT_MARGIN - NO_CREATOR_X);
    }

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
