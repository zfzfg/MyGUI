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
            int cursor = (row ? container.rect.x : container.rect.y) + padding;
            for (Element member : elements) {
                if (!isMember(member, container)) continue;
                Rect r = member.rect;
                if ((row ? r.x : r.y) != cursor) member.rect = row ? new Rect(cursor, r.y, r.w, r.h) : new Rect(r.x, cursor, r.w, r.h);
                cursor += (row ? r.w : r.h) + gap;
            }
        }
    }

    /** Length along the stack's direction with every member shown, the most it can ever need. */
    public static int extent(Element container, List<Element> elements) {
        boolean row = ROW.equals(container.stack.dir);
        int gap = spacing(container.stack.gap), total = 2 * spacing(container.stack.padding), count = 0;
        for (Element member : elements) {
            if (!isMember(member, container)) continue;
            total += row ? member.rect.w : member.rect.h;
            count++;
        }
        return total + Math.max(0, count - 1) * gap;
    }

    /** No stacks inside stacks: a moved container would have to take its members along. */
    private static boolean isMember(Element member, Element container) {
        return member != null && member.rect != null && member.stack == null && container.id.equals(member.stackIn);
    }

    private static int spacing(Integer value) {
        return value == null ? 0 : Math.clamp(value, 0, MAX_SPACING);
    }
}
