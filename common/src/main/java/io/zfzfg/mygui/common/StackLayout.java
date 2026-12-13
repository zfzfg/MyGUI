package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.Rect;

import java.util.List;

/**
 * Places the members of a stack one after the other, in element order. Run on the elements a player actually gets, so a
 * member left out by {@code bind.visible} leaves no gap. Clients only ever see the finished rectangles.
 */
public final class StackLayout {
    public static final String COLUMN = "column", ROW = "row";
    public static final int MAX_SPACING = 64;

    private StackLayout() {}

    /** Hand-edited files can hold anything here: what doesn't fit is left where it is. */
    public static void apply(List<Element> elements) {
        if (elements == null) return;
        for (Element container : elements) {
            if (container == null || container.stack == null || container.id == null || container.rect == null) continue;
            boolean row = ROW.equals(container.stack.dir);
            int gap = spacing(container.stack.gap), padding = spacing(container.stack.padding);
            long cursor = (long) (row ? container.rect.x : container.rect.y) + padding;
            for (Element member : elements) {
                if (!isMember(member, container)) continue;
                Rect r = member.rect;
                int placed = (int) Math.clamp(cursor, Integer.MIN_VALUE, Integer.MAX_VALUE);
                if ((row ? r.x : r.y) != placed) member.rect = row ? new Rect(placed, r.y, r.w, r.h) : new Rect(r.x, placed, r.w, r.h);
                cursor += (long) (row ? r.w : r.h) + gap;
            }
        }
    }

    /** Length along the stack's direction with every member shown, the most it can ever need. Long, because member sizes can overflow int. */
    public static long extent(Element container, List<Element> elements) {
        // Hand-edited files reach the validator with nulls here; an unusable stack needs no space, the id problem is reported on its own
        if (container == null || container.stack == null || container.id == null || elements == null) return 0;
        boolean row = ROW.equals(container.stack.dir);
        long gap = spacing(container.stack.gap), total = 2L * spacing(container.stack.padding);
        int count = 0;
        for (Element member : elements) {
            if (!isMember(member, container)) continue;
            total += row ? member.rect.w : member.rect.h;
            count++;
        }
        return total + Math.max(0, count - 1) * gap;
    }

    /** No stacks inside stacks: a moved container would have to take its members along. */
    private static boolean isMember(Element member, Element container) {
        return container != null && container.id != null && member != null && member.rect != null && member.stack == null && container.id.equals(member.stackIn);
    }

    private static int spacing(Integer value) {
        return value == null ? 0 : Math.clamp(value, 0, MAX_SPACING);
    }
}
