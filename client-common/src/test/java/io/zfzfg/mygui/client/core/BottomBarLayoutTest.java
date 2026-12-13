package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bottom bars of the GUI list (access and duplicate) and of the look screen.
 * Their buttons sat at fixed x positions that assumed at least 468px: at scaled
 * width 341 (1366x768 at GUI scale 4) the look alias-clear button at x=388 was
 * fully off screen and the permission button at x=268 with width 140 ran past
 * the right edge. Below the classic fit the overflowing buttons drop to a new
 * row and the bar grows upward; at width 480 and above every classic spot and
 * width stays. Button widths are sized to their DE/EN labels (Minecraft font
 * width plus 12px padding, like the screens' buttonWidth helper), so a label
 * that fits beside the field on a wide screen still fits on the new row and
 * Ui.button, which clips at width minus 6px, never truncates the mode buttons.
 */
class BottomBarLayoutTest {
    private static final int HEIGHT = 480;

    private static BottomBarLayout.Rect rect(int x, int y, int w) {
        return new BottomBarLayout.Rect(x, y, w, BottomBarLayout.BUTTON_H);
    }

    private static void assertOnScreen(BottomBarLayout.Rect r, int width, String what) {
        assertTrue(r.x() >= BottomBarLayout.MARGIN, what + " starts at " + r.x() + " at width " + width);
        assertTrue(r.right() <= width - BottomBarLayout.MARGIN,
                what + " ends at " + r.right() + " at width " + width);
        assertTrue(r.w() >= 1 && r.h() == BottomBarLayout.BUTTON_H, what + " has a usable size at width " + width);
    }

    private static void assertNoOverlap(java.util.List<BottomBarLayout.Rect> rects, int width, String what) {
        for (int i = 0; i < rects.size(); i++) {
            for (int j = i + 1; j < rects.size(); j++) {
                BottomBarLayout.Rect a = rects.get(i), b = rects.get(j);
                boolean overlap = a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
                assertTrue(!overlap, what + " rects " + i + " and " + j + " overlap at width " + width);
            }
        }
    }

    @Test
    void wideScreensKeepEveryClassicSpot() {
        for (int width : new int[] {480, 640, 683, 1280}) {
            BottomBarLayout.Access a = BottomBarLayout.access(width, HEIGHT);
            assertEquals(HEIGHT - 64, a.top(), "access top at width " + width);
            assertEquals(70, a.reserve(), "access reserve at width " + width);
            assertEquals(rect(8, HEIGHT - 50, 90), a.all(), "access all at width " + width);
            assertEquals(rect(102, HEIGHT - 50, 162), a.admin(), "access admin at width " + width);
            assertEquals(rect(268, HEIGHT - 50, 140), a.permission(), "access permission at width " + width);
            assertEquals(rect(width - 180, HEIGHT - 32, 80), a.save(), "access save stays width-relative at width " + width);
            assertEquals(rect(width - 96, HEIGHT - 32, 80), a.cancel(), "access cancel stays width-relative at width " + width);

            BottomBarLayout.Duplicate d = BottomBarLayout.duplicate(width, HEIGHT);
            assertEquals(HEIGHT - 48, d.top(), "duplicate top at width " + width);
            assertEquals(rect(8, HEIGHT - 36, 160), d.field(), "duplicate field at width " + width);
            assertEquals(rect(220, HEIGHT - 36, 80), d.duplicate(), "duplicate button at width " + width);
            assertEquals(rect(304, HEIGHT - 36, 80), d.cancel(), "duplicate cancel at width " + width);

            BottomBarLayout.Look l = BottomBarLayout.look(width, HEIGHT);
            assertEquals(HEIGHT - 44, l.top(), "look top at width " + width);
            assertEquals(52, l.reserve(), "look reserve at width " + width);
            assertEquals(rect(8, HEIGHT - 30, 200), l.field(), "look field at width " + width);
            assertEquals(rect(220, HEIGHT - 30, 80), l.save(), "look save at width " + width);
            assertEquals(rect(304, HEIGHT - 30, 80), l.cancel(), "look cancel at width " + width);
            assertEquals(rect(388, HEIGHT - 30, 80), l.clear(), "look alias clear at width " + width);
        }
    }

    @Test
    void narrowWidths320And341KeepEveryButtonOnScreen() {
        for (int width : new int[] {320, 341}) {
            BottomBarLayout.Access a = BottomBarLayout.access(width, HEIGHT);
            assertEquals(HEIGHT - 82, a.top(), "access bar grows up at width " + width);
            assertEquals(rect(8, HEIGHT - 68, 90), a.all(), "access all at width " + width);
            assertEquals(rect(102, HEIGHT - 68, 162), a.admin(), "access admin at width " + width);
            assertEquals(rect(8, HEIGHT - 50, 140), a.permission(), "permission wraps below at width " + width);
            assertEquals(rect(width - 180, HEIGHT - 32, 80), a.save(), "save keeps its row at width " + width);
            assertEquals(rect(width - 96, HEIGHT - 32, 80), a.cancel(), "cancel keeps its row at width " + width);
            assertEquals(88, a.reserve(), "the list gives way to the taller bar at width " + width);

            BottomBarLayout.Duplicate d = BottomBarLayout.duplicate(width, HEIGHT);
            assertEquals(HEIGHT - 66, d.top(), "duplicate bar grows up at width " + width);
            assertEquals(rect(8, HEIGHT - 54, 160), d.field(), "duplicate field keeps its row at width " + width);
            assertEquals(rect(8, HEIGHT - 36, 80), d.duplicate(), "duplicate wraps below the field at width " + width);
            assertEquals(rect(92, HEIGHT - 36, 80), d.cancel(), "duplicate cancel wraps at width " + width);

            BottomBarLayout.Look l = BottomBarLayout.look(width, HEIGHT);
            assertEquals(HEIGHT - 62, l.top(), "look bar grows up at width " + width);
            assertEquals(rect(8, HEIGHT - 48, 200), l.field(), "look field keeps its row at width " + width);
            assertEquals(rect(8, HEIGHT - 30, 80), l.save(), "look save wraps below the field at width " + width);
            assertEquals(rect(92, HEIGHT - 30, 80), l.cancel(), "look cancel wraps at width " + width);
            assertEquals(rect(176, HEIGHT - 30, 80), l.clear(), "alias clear was fully off screen here at width " + width);
            assertEquals(70, l.reserve(), "the list gives way to the taller bar at width " + width);
        }
    }

    @Test
    void eachBarWrapsExactlyOnePixelBelowItsClassicFit() {
        // 408 ends 8px before the right edge at 416; 384 at 392; 468 at 476.
        assertEquals(268, BottomBarLayout.access(416, HEIGHT).permission().x(), "permission fits at 416");
        assertEquals(8, BottomBarLayout.access(415, HEIGHT).permission().x(), "permission wraps at 415");
        assertEquals(220, BottomBarLayout.duplicate(392, HEIGHT).duplicate().x(), "duplicate fits at 392");
        assertEquals(8, BottomBarLayout.duplicate(391, HEIGHT).duplicate().x(), "duplicate wraps at 391");
        assertEquals(220, BottomBarLayout.look(476, HEIGHT).save().x(), "look save fits at 476");
        assertEquals(8, BottomBarLayout.look(475, HEIGHT).save().x(), "look save wraps at 475");
        assertEquals(70, BottomBarLayout.accessReserve(416), "classic access reserve at its fit");
        assertEquals(88, BottomBarLayout.accessReserve(415), "taller access reserve below its fit");
        assertEquals(52, BottomBarLayout.lookReserve(476), "classic look reserve at its fit");
        assertEquals(70, BottomBarLayout.lookReserve(475), "taller look reserve below its fit");
    }

    @Test
    void accessModeButtonsFitTheirDeEnLabelsUnclipped() {
        // Minecraft font widths of the labels (advance = ink width + 1, space = 4),
        // measured from the vanilla ascii sheet; Ui.button clips at width - 6 and
        // the screens size buttons at font width + 12, so require at least that.
        // Regression: the admin button was 120px, clipping both labels (150/143px).
        // DE all, EN all, DE admin, EN admin, DE permission, EN permission
        int[] labels = {57, 67, 150, 143, 122, 109};
        for (int width : new int[] {320, 341, 416, 640}) {
            BottomBarLayout.Access a = BottomBarLayout.access(width, HEIGHT);
            assertTrue(a.all().w() >= Math.max(labels[0], labels[1]) + 12,
                    "all button fits DE/EN at width " + width + ": " + a.all().w());
            assertTrue(a.admin().w() >= Math.max(labels[2], labels[3]) + 12,
                    "admin button fits DE/EN at width " + width + ": " + a.admin().w());
            assertTrue(a.permission().w() >= Math.max(labels[4], labels[5]) + 12,
                    "permission button fits DE/EN at width " + width + ": " + a.permission().w());
            assertTrue(a.admin().w() > 114, "admin text space is more than the old clipped 114px at width " + width);
        }
    }

    @Test
    void everyButtonAndFieldStaysOnScreenAndClearAtEveryWidthFrom320Up() {
        for (int width = 320; width <= 1280; width++) {
            BottomBarLayout.Access a = BottomBarLayout.access(width, HEIGHT);
            var accessRects = new java.util.ArrayList<>(java.util.List.of(a.all(), a.admin(), a.permission(), a.save(), a.cancel()));
            AccessBarLayout.Field f = AccessBarLayout.field(width, HEIGHT);
            var field = rect(f.x(), f.y(), f.w());
            accessRects.add(field);
            for (var r : accessRects) assertOnScreen(r, width, "access bar");
            assertNoOverlap(accessRects, width, "access bar");
            assertEquals(BottomBarLayout.accessReserve(width), a.reserve(), "access reserve agrees at width " + width);

            BottomBarLayout.Duplicate d = BottomBarLayout.duplicate(width, HEIGHT);
            var dupRects = java.util.List.of(d.field(), d.duplicate(), d.cancel());
            for (var r : dupRects) assertOnScreen(r, width, "duplicate bar");
            assertNoOverlap(dupRects, width, "duplicate bar");

            BottomBarLayout.Look l = BottomBarLayout.look(width, HEIGHT);
            var lookRects = java.util.List.of(l.field(), l.save(), l.cancel(), l.clear());
            for (var r : lookRects) assertOnScreen(r, width, "look bar");
            assertNoOverlap(lookRects, width, "look bar");
            assertEquals(BottomBarLayout.lookReserve(width), l.reserve(), "look reserve agrees at width " + width);
        }
    }
}
