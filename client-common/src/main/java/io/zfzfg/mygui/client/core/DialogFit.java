package io.zfzfg.mygui.client.core;

/**
 * Size of a confirmation dialog. The layout is a title block above the body and a button row
 * below it, 56px in total around the body. A long body must never push the buttons off screen,
 * so the dialog is capped to the screen height instead of growing past it.
 *
 * <p>The width follows the two button labels, measured by the caller:</p>
 * <ul>
 *   <li>Short labels keep the classic 240px dialog with two equal buttons side by side.</li>
 *   <li>Longer labels widen the dialog (both buttons stay equal) as far as the screen allows.</li>
 *   <li>When even the widest dialog cannot hold the longest label side by side — the German
 *       save-conflict label needs 426px, but a scaled screen 320 wide allows only 300px — the
 *       buttons stack in two rows, each as wide as the dialog minus its side padding.</li>
 * </ul>
 * <p>Stacking adds one button row to the height overhead.</p>
 */
public final class DialogFit {
    /** Title block, gap and button row around the body, as drawn by the confirm dialog. */
    public static final int OVERHEAD = 56;
    /** Total margin kept to the top and bottom screen edges when a dialog is capped. */
    public static final int MARGIN = 8;
    /** Classic dialog width for short labels. */
    public static final int CLASSIC_WIDTH = 240;
    /** Margin kept to the left and right screen edges; the dialog is at most this much narrower than the screen. */
    public static final int EDGE_MARGIN = 10;
    /** Padding added to the longest label to get a button width, like the other screens' buttonWidth helper. */
    public static final int BUTTON_PADDING = 12;
    /** Horizontal space around and between the side-by-side buttons: 8px left, 8px gap, 8px right. */
    public static final int HORIZONTAL_CHROME = 24;
    /** Side padding of a stacked button, on each side. */
    public static final int STACKED_SIDE_PADDING = 8;
    /** Height of one button row. */
    public static final int BUTTON_H = 16;
    /** Gap between the two stacked button rows. */
    public static final int BUTTON_GAP = 4;
    /** Distance of the two stacked button rows: button height plus gap. */
    public static final int BUTTON_STEP = BUTTON_H + BUTTON_GAP;
    /** Height overhead with stacked buttons: one extra button row. */
    public static final int STACKED_OVERHEAD = OVERHEAD + BUTTON_STEP;

    /**
     * Dialog width and button arrangement for two labels on a screen of {@code screenW} px.
     * Both buttons are equal: side by side at {@code (width - 24) / 2}, stacked at {@code width - 16}.
     * {@code Ui.button} clips at button width minus 6px, so a button sized from the longest label
     * plus {@link #BUTTON_PADDING} never truncates it.
     */
    public record Layout(int width, boolean stacked) {
        /** Width of each of the two equal buttons. */
        public int buttonWidth() {
            int w = stacked ? width - 2 * STACKED_SIDE_PADDING : (width - HORIZONTAL_CHROME) / 2;
            return Math.max(0, w);
        }

        /** Text width left inside a button; a label fits when it is not wider than this. */
        public int textWidth() {
            return Math.max(0, buttonWidth() - 6);
        }
    }

    private DialogFit() {}

    /**
     * Layout for labels of {@code confirmLabelW} and {@code cancelLabelW} px on a screen of
     * {@code screenW} px. The needed side-by-side width (classic, or widened so the longest
     * label fits) is capped to the screen minus {@link #EDGE_MARGIN} on each side; when the
     * needed width exceeds that cap the buttons stack instead.
     */
    public static Layout layout(int confirmLabelW, int cancelLabelW, int screenW) {
        int available = Math.max(1, screenW - 2 * EDGE_MARGIN);
        int longest = Math.max(0, Math.max(confirmLabelW, cancelLabelW));
        int needed = HORIZONTAL_CHROME + 2 * (longest + BUTTON_PADDING);
        int width = Math.min(Math.max(CLASSIC_WIDTH, needed), available);
        return new Layout(width, needed > available);
    }

    /** Natural height for a body of {@code bodyH} px, capped so the dialog fits {@code screenH}. */
    public static int height(int bodyH, int screenH) {
        return height(bodyH, screenH, false);
    }

    /** Natural height for a body of {@code bodyH} px with side-by-side or stacked buttons, capped to {@code screenH}. */
    public static int height(int bodyH, int screenH, boolean stacked) {
        int overhead = stacked ? STACKED_OVERHEAD : OVERHEAD;
        int natural = overhead + Math.max(0, bodyH);
        int max = Math.max(1, screenH - MARGIN);
        return Math.min(natural, max);
    }

    /** How much of the body fits inside the capped dialog; 0 when even the frame has no room. */
    public static int visibleBodyHeight(int bodyH, int screenH) {
        return visibleBodyHeight(bodyH, screenH, false);
    }

    /** How much of the body fits inside the capped dialog with stacked buttons; 0 when even the frame has no room. */
    public static int visibleBodyHeight(int bodyH, int screenH, boolean stacked) {
        return Math.max(0, height(bodyH, screenH, stacked) - (stacked ? STACKED_OVERHEAD : OVERHEAD));
    }
}
