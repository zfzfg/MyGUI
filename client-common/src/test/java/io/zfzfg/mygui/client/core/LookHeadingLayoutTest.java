package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Group heading of the look screen (title plus the creator buttons for me, for all,
 * rename and delete). The classic spots clipped the title to width-340 and started
 * the buttons at width-330: at scaled width 341 (1366x768 at GUI scale 4) the title
 * kept 1px and showed only an ellipsis, and at width 320 the first button sat at
 * x=-10. The classic button widths (86/86/62/76px) also ellipsised the widest
 * labels: English "Set for everyone" is 89px, German "Umbenennen" 60px and
 * "Gruppe löschen" 79px, so each button is now at least its widest DE/EN label
 * plus 12px. Below 598 the buttons drop below the title and wrap at the right
 * margin; at 598 and above the heading stays inline with a 218px title.
 */
class LookHeadingLayoutTest {

    private static void assertButtonsOnScreen(LookHeadingLayout.Heading heading, int width) {
        assertEquals(4, heading.buttons().length, "four creator buttons at width " + width);
        int[] widths = LookHeadingLayout.buttonWidths();
        for (int i = 0; i < widths.length; i++) {
            LookHeadingLayout.Rect button = heading.buttons()[i];
            assertEquals(widths[i], button.w(), "button " + i + " keeps its width at width " + width);
            assertEquals(LookHeadingLayout.BUTTON_H, button.h(), "button " + i + " height at width " + width);
            assertTrue(button.x() >= LookHeadingLayout.MARGIN,
                    "button " + i + " starts off screen at width " + width + ": x=" + button.x());
            assertTrue(button.right() <= width - LookHeadingLayout.MARGIN,
                    "button " + i + " ends past the margin at width " + width + ": right=" + button.right());
            assertTrue(button.y() >= 0 && button.bottom() <= heading.height(),
                    "button " + i + " drawn outside the reserved heading at width " + width);
        }
        for (int i = 0; i < widths.length; i++) {
            for (int j = i + 1; j < widths.length; j++) {
                LookHeadingLayout.Rect a = heading.buttons()[i];
                LookHeadingLayout.Rect b = heading.buttons()[j];
                boolean sameLine = a.y() == b.y();
                assertTrue(!sameLine || a.right() <= b.x() || b.right() <= a.x(),
                        "buttons " + i + " and " + j + " overlap at width " + width);
            }
        }
    }

    @Test
    void headingButtonsFitTheirWidestLabels() {
        // Vanilla font widths of the widest DE/EN label per button, plus 12px
        // padding: "Set for everyone" 89px, "Umbenennen" 60px, "Gruppe löschen"
        // 79px. For me keeps the classic 86px, which covers both its labels.
        int[] widths = LookHeadingLayout.buttonWidths();
        assertEquals(4, widths.length, "four heading buttons");
        assertEquals(LookHeadingLayout.FOR_ME_W, widths[0], "for me width");
        assertEquals(LookHeadingLayout.FOR_ALL_W, widths[1], "for all width");
        assertEquals(LookHeadingLayout.RENAME_W, widths[2], "rename width");
        assertEquals(LookHeadingLayout.DELETE_W, widths[3], "delete width");
        assertTrue(widths[1] >= 89 + 12,
                "for all fits English 'Set for everyone' (89px) plus 12px: " + widths[1]);
        assertTrue(widths[2] >= 60 + 12,
                "rename fits German 'Umbenennen' (60px) plus 12px: " + widths[2]);
        assertTrue(widths[3] >= 79 + 12,
                "delete fits German 'Gruppe löschen' (79px) plus 12px: " + widths[3]);
        assertEquals(101, widths[1], "for all is the measured 89px plus 12px");
        assertEquals(72, widths[2], "rename is the measured 60px plus 12px");
        assertEquals(91, widths[3], "delete is the measured 79px plus 12px");
    }

    @Test
    void narrowWidths320And341KeepTitleReadableAndButtonsOnScreen() {
        // 341: the title kept 1px before (width-340), the buttons filled the row edge
        // to edge. Now the title keeps the full width below it; the widened buttons
        // span 362px with gaps, so the first three share one line below the title
        // (ending at x=275) and delete wraps to a second line within the margin.
        LookHeadingLayout.Heading at341 = LookHeadingLayout.heading(341, true);
        assertTrue(at341.stacked(), "buttons drop below the title at 341");
        assertEquals(325, at341.titleW(),
                "title at 341 keeps the full width instead of a bare ellipsis (was 1px)");
        assertEquals(46, at341.height(), "two button lines below the title at 341");
        assertEquals(14, at341.buttons()[0].y(), "buttons sit below the title text at 341");
        assertButtonsOnScreen(at341, 341);
        assertEquals(14, at341.buttons()[0].y(), "for me on the first line at 341");
        assertEquals(14, at341.buttons()[1].y(), "for all on the first line at 341");
        assertEquals(14, at341.buttons()[2].y(), "rename on the first line at 341");
        assertEquals(275, at341.buttons()[2].right(), "first button line ends at 341");
        assertEquals(32, at341.buttons()[3].y(), "delete wraps to the second line at 341");
        assertEquals(8, at341.buttons()[3].x(), "wrapped delete starts at the left margin at 341");
        assertEquals(99, at341.buttons()[3].right(), "wrapped delete stays within the margin at 341");

        // 320: the first button sat at x=-10 (width-330) and the title clip was
        // negative. Now the title keeps the full width and the delete button wraps
        // to a second line because four buttons (362px with gaps) do not fit beside it.
        LookHeadingLayout.Heading at320 = LookHeadingLayout.heading(320, true);
        assertTrue(at320.stacked(), "buttons drop below the title at 320");
        assertEquals(304, at320.titleW(),
                "title at 320 keeps the full width instead of a bare ellipsis");
        assertEquals(46, at320.height(), "two button lines below the title at 320");
        assertButtonsOnScreen(at320, 320);
        assertEquals(14, at320.buttons()[0].y(), "first button on the first line at 320");
        assertEquals(14, at320.buttons()[2].y(), "rename still on the first line at 320");
        assertEquals(32, at320.buttons()[3].y(), "delete wraps to the second line at 320");
        assertEquals(8, at320.buttons()[3].x(), "wrapped delete starts at the left margin at 320");

        for (int width : new int[] {320, 341}) {
            LookHeadingLayout.Heading heading = LookHeadingLayout.heading(width, true);
            assertTrue(heading.titleW() > 50,
                    "title at " + width + " must hold readable text, not a bare ellipsis: " + heading.titleW());
            assertTrue(8 + heading.titleW() <= width - LookHeadingLayout.MARGIN,
                    "title reaches past the margin at width " + width);
        }
    }

    @Test
    void wideWidthsKeepTheInlineHeading() {
        for (int width : new int[] {598, 640, 855, 1280}) {
            LookHeadingLayout.Heading heading = LookHeadingLayout.heading(width, true);
            assertFalse(heading.stacked(), "heading stays inline at width " + width);
            assertEquals(LookHeadingLayout.HEAD_H, heading.height(), "classic height at width " + width);
            assertEquals(width - 380, heading.titleW(), "title clip at width " + width);
            int x = width - 370;
            int[] offsets = {0, 90, 195, 271};
            for (int i = 0; i < offsets.length; i++) {
                assertEquals(x + offsets[i], heading.buttons()[i].x(),
                        "button " + i + " inline spot at width " + width);
                assertEquals(0, heading.buttons()[i].y(), "button " + i + " on the title line at width " + width);
            }
            assertButtonsOnScreen(heading, width);
            assertEquals(width - 8, heading.buttons()[3].right(),
                    "last button ends at the right margin at width " + width);
        }
    }

    @Test
    void theSwitchHappensExactlyAt598() {
        assertTrue(LookHeadingLayout.heading(597, true).stacked(),
                "one pixel below 598 the title would lose its 220px beside the buttons");
        assertFalse(LookHeadingLayout.heading(598, true).stacked(),
                "at 598 the buttons start at 228 and the inline heading fits");
        assertEquals(228, LookHeadingLayout.heading(598, true).buttons()[0].x(),
                "at 598 the first button keeps the classic start at x=228");
        assertEquals(218, LookHeadingLayout.heading(598, true).titleW(),
                "at 598 the inline heading keeps its 218px title");
        assertEquals(581, LookHeadingLayout.heading(597, true).titleW(),
                "at 597 the stacked title gains the full width instead of the squeezed clip");
    }

    @Test
    void withoutCreatorButtonsTheHeadingIsOneFullWidthLine() {
        for (int width : new int[] {320, 341, 480, 640}) {
            LookHeadingLayout.Heading heading = LookHeadingLayout.heading(width, false);
            assertFalse(heading.stacked(), "no buttons to stack at width " + width);
            assertEquals(LookHeadingLayout.HEAD_H, heading.height(), "classic height at width " + width);
            assertEquals(width - 16, heading.titleW(), "title keeps the full width at width " + width);
            assertEquals(0, heading.buttons().length, "no buttons without creator rights at width " + width);
        }
    }

    @Test
    void headingStaysOnScreenAtEveryWidthFrom320Up() {
        for (int width = 320; width <= 1280; width += 7) {
            for (boolean creator : new boolean[] {false, true}) {
                LookHeadingLayout.Heading heading = LookHeadingLayout.heading(width, creator);
                assertTrue(heading.titleW() >= 1, "unusable title clip at width " + width);
                assertTrue(8 + heading.titleW() <= width - LookHeadingLayout.MARGIN,
                        "title reaches past the margin at width " + width + " creator=" + creator);
                assertTrue(heading.height() >= LookHeadingLayout.HEAD_H,
                        "heading shorter than the classic line at width " + width);
                if (width >= LookHeadingLayout.WIDE_MIN) {
                    assertFalse(heading.stacked(), "stacked above the classic width at width " + width);
                    assertEquals(LookHeadingLayout.HEAD_H, heading.height(),
                            "classic height above the classic width at width " + width);
                }
                if (creator) {
                    assertButtonsOnScreen(heading, width);
                } else {
                    assertEquals(0, heading.buttons().length, "buttons without creator rights at width " + width);
                }
            }
        }
    }

    @Test
    void scrollingStillCoversTheHeading() {
        // drawBody advances by the heading height plus its 2px gap and the scroll
        // range is that total content height, so every drawn button must end
        // inside the reserved heading height; nothing may spill into the next row.
        for (int width : new int[] {320, 341, 480, 640}) {
            LookHeadingLayout.Heading heading = LookHeadingLayout.heading(width, true);
            int step = heading.height() + 2;
            for (LookHeadingLayout.Rect button : heading.buttons()) {
                assertTrue(button.bottom() <= step,
                        "button bottom stays inside the scrollable heading step at width " + width);
            }
            assertTrue(heading.height() > LookHeadingLayout.HEAD_H || width >= LookHeadingLayout.WIDE_MIN,
                    "stacked heading reserves more than the classic line at width " + width);
        }
        assertEquals(48, LookHeadingLayout.heading(320, true).height() + 2,
                "the 320 heading reserves both button lines in the scrollable content");
    }
}
