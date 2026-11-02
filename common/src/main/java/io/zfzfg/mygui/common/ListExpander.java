package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Expands dynamic list scrolls into one copy of the row template per data row.
 * Used by the server player view and the editor preview, so both lay out rows the same way.
 */
public final class ListExpander {
    /** Stored ids cannot contain this character, so a generated row id never matches a real element. */
    public static final char ROW_SEPARATOR = '~';

    private ListExpander() {}

    public static boolean isList(Element e) {
        return e != null && e.type == ElementType.SCROLL && e.list != null;
    }

    public static String rowId(String templateId, int rowIndex) {
        String suffix = ROW_SEPARATOR + String.valueOf(rowIndex);
        String base = templateId == null || templateId.isEmpty() ? "r" : templateId;
        int maxBase = 32 - suffix.length();
        if (base.length() > maxBase) base = base.substring(0, maxBase);
        return base + suffix;
    }

    /**
     * @param rowsOf data rows for a list scroll; the caller decides the source and may return an empty list
     * @param scalar resolves non-row placeholders for each row copy
     * @return the list scrolls, their row copies and every element that is not a template child
     */
    public static List<Element> expand(List<Element> elements, Function<Element, List<Map<String, String>>> rowsOf,
                                       Function<String, String> scalar) {
        Set<String> listIds = new HashSet<>();
        for (Element e : elements) {
            if (isList(e)) listIds.add(e.id);
        }

        List<Element> out = new ArrayList<>();
        for (Element s : elements) {
            if (s == null) continue;
            if (!isList(s)) {
                // Template children are replaced by their row copies below
                if (s.parent == null || !listIds.contains(s.parent)) out.add(s);
                continue;
            }
            if (s.id == null) continue;

            out.add(s);
            List<Element> template = new ArrayList<>();
            for (Element child : elements) {
                if (child != null && child.rect != null && s.id.equals(child.parent)) template.add(child);
            }

            int rowHeight = s.list.rowHeight != null ? s.list.rowHeight : 16;
            int limit = s.list.limit != null ? Math.clamp(s.list.limit, 1, Limits.MAX_LIST_LIMIT) : 10;
            List<Map<String, String>> rows = rowsOf.apply(s);
            int count = Math.min(rows.size(), limit);
            for (int i = 0; i < count; i++) {
                Map<String, String> row = rows.get(i);
                Function<String, String> resolver = key -> Placeholders.isRow(key)
                        ? row.getOrDefault(key.substring(4), "")
                        : scalar.apply(key);
                for (Element tChild : template) {
                    // Stop adding rows at the cap, but keep processing the other elements
                    if (out.size() >= Limits.MAX_VIEW_ELEMENTS) break;
                    Element clone = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(tChild), Element.class);
                    clone.id = rowId(tChild.id, i);
                    clone.parent = s.id;
                    clone.rowIndex = i;
                    clone.rowTemplate = tChild.id;
                    clone.rect = new Rect(tChild.rect.x, tChild.rect.y + i * rowHeight, tChild.rect.w, tChild.rect.h);
                    if (clone.text != null) clone.text = Placeholders.replace(clone.text, resolver);
                    if (clone.tooltip != null) clone.tooltip = Placeholders.replace(clone.tooltip, resolver);
                    if (clone.placeholder != null) clone.placeholder = Placeholders.replace(clone.placeholder, resolver);
                    out.add(clone);
                }
            }
        }
        return out;
    }
}
