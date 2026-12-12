package io.zfzfg.mygui.client.core;

/**
 * Height of a confirmation dialog. The layout is a title block above the body and a button row
 * below it, 56px in total around the body. A long body must never push the buttons off screen,
 * so the dialog is capped to the screen height instead of growing past it.
 */
public final class DialogFit {
    /** Title block, gap and button row around the body, as drawn by the confirm dialog. */
    public static final int OVERHEAD = 56;
    /** Total margin kept to the top and bottom screen edges when a dialog is capped. */
    public static final int MARGIN = 8;

    private DialogFit() {}

    /** Natural height for a body of {@code bodyH} px, capped so the dialog fits {@code screenH}. */
    public static int height(int bodyH, int screenH) {
        int natural = OVERHEAD + Math.max(0, bodyH);
        int max = Math.max(1, screenH - MARGIN);
        return Math.min(natural, max);
    }

    /** How much of the body fits inside the capped dialog; 0 when even the frame has no room. */
    public static int visibleBodyHeight(int bodyH, int screenH) {
        return Math.max(0, height(bodyH, screenH) - OVERHEAD);
    }
}
