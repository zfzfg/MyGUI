package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The colour picker popup is 106px wide, so its two bottom buttons used to get 47px each
 * and {@code Ui.button} clipped them at 41px. The labels measure 64px ("Transparent", the
 * same in German and English) and 46px (German "Standard", the widest "Default" label) at
 * game font width, so both clipped. The buttons now stack at full width, or "Default"
 * takes the width beside the swatch, and the popup grows by the stacked row.
 */
class ColorPopupLayoutTest {
    private static final int TRANSPARENT_LABEL = 64;
    private static final int DEFAULT_LABEL = 46;

    /** Top of the bottom button row inside the popup, as the popup draws it from its top. */
    private static int buttonRowTop(int paths, boolean hasRecent) {
        int cy = paths > 1 ? 5 + paths * 12 + 2 : 16;
        int by = cy + 6 * (ColorPopupLayout.CELL + 2) + 3;
        return hasRecent ? by + ColorPopupLayout.CELL + 4 : by;
    }

    @Test
    void stackedButtonsFitTheirLabelsAtFullWidth() {
        var transparent = ColorPopupLayout.transparentButton();
        var def = ColorPopupLayout.defaultButton(true);
        assertEquals(new ColorPopupLayout.Place(ColorPopupLayout.SIDE, 0,
                ColorPopupLayout.WIDTH - 2 * ColorPopupLayout.SIDE, ColorPopupLayout.BUTTON_H), transparent);
        assertEquals(new ColorPopupLayout.Place(ColorPopupLayout.SIDE, ColorPopupLayout.BUTTON_STEP,
                ColorPopupLayout.WIDTH - 2 * ColorPopupLayout.SIDE, ColorPopupLayout.BUTTON_H), def);
        assertTrue(transparent.textWidth() >= TRANSPARENT_LABEL,
                "Transparent clips at " + transparent.textWidth() + "px");
        assertTrue(def.textWidth() >= DEFAULT_LABEL,
                "Default clips at " + def.textWidth() + "px");
        assertTrue(transparent.x() >= 0 && transparent.x() + transparent.w() <= ColorPopupLayout.WIDTH,
                "Transparent leaves the popup");
        assertTrue(def.x() >= 0 && def.x() + def.w() <= ColorPopupLayout.WIDTH,
                "Default leaves the popup");
        assertTrue(def.y() >= transparent.y() + transparent.h() + ColorPopupLayout.BUTTON_GAP,
                "stacked buttons overlap");
    }

    @Test
    void defaultButtonBesideTheSwatchFitsItsLabel() {
        var def = ColorPopupLayout.defaultButton(false);
        assertTrue(def.textWidth() >= DEFAULT_LABEL,
                "Default clips at " + def.textWidth() + "px");
        assertTrue(def.x() >= ColorPopupLayout.SIDE + ColorPopupLayout.SWATCH + ColorPopupLayout.SWATCH_GAP,
                "Default overlaps the swatch");
        assertTrue(def.x() + def.w() <= ColorPopupLayout.WIDTH - ColorPopupLayout.SIDE,
                "Default leaves the popup");
        assertEquals(0, def.y());
    }

    @Test
    void heightGrowsByOneButtonRowAndEveryButtonStaysInside() {
        for (int paths : new int[] {1, 2, 5}) {
            for (boolean hasRecent : new boolean[] {false, true}) {
                int plain = ColorPopupLayout.height(paths, hasRecent, false);
                int stacked = ColorPopupLayout.height(paths, hasRecent, true);
                assertEquals(ColorPopupLayout.BUTTON_STEP, stacked - plain,
                        "stacked popup must grow by one button row at paths=" + paths);

                int by = buttonRowTop(paths, hasRecent);
                var def = ColorPopupLayout.defaultButton(true);
                int bottom = by + def.y() + def.h();
                assertTrue(bottom <= stacked,
                        "stacked Default ends at " + bottom + ", past the popup height " + stacked
                                + " at paths=" + paths + " recent=" + hasRecent);
                assertEquals(plain - (by + ColorPopupLayout.defaultButton(false).h()), stacked - bottom,
                        "bottom margin changed at paths=" + paths + " recent=" + hasRecent);
                assertTrue(stacked - bottom >= 6,
                        "bottom margin shrank at paths=" + paths + " recent=" + hasRecent);
            }
        }
    }

    @Test
    void thePopupKeepsTheWidthOfItsColourGrid() {
        assertEquals(106, ColorPopupLayout.WIDTH);
        assertEquals(8 * (ColorPopupLayout.CELL + 2) + 10, ColorPopupLayout.WIDTH);
    }
}
