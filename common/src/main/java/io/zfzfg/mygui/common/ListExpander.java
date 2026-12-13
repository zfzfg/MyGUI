package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Expands dynamic list scrolls into one copy of the row template per data row.
 * Used by the server player view and the editor preview, so both lay out rows the same way.
 */
public final class ListExpander {
    /** Stored ids cannot contain this character, so a generated row id never matches a real element. */
    public static final char ROW_SEPARATOR = '~';
    /** Column of a data row that says which slot of a {@code list.slots} grid it fills. */
    public static final String SLOT_COLUMN = "slot";

    private ListExpander() {}

    public static boolean isList(Element e) {
        return e != null && e.type == ElementType.SCROLL && e.list != null;
    }

    /**
     * Hidden elements and everything inside them. Children of a hidden scroll would otherwise float without their
     * parent, and members of a hidden panel have no parent at all, so {@code stackIn} counts the same way.
     */
    public static Set<String> hiddenIds(List<Element> elements) {
        Set<String> hidden = new HashSet<>();
        if (elements == null) return hidden;
        // Index who hangs under which id, then walk down from the hidden seeds.
        // The old rescan added one chain link per pass over the whole list, so a
        // hand-edited GUI with a long reversed chain froze every open and click.
        // Duplicated ids merge by id, as before: any hidden copy marks the id,
        // and a copy under a hidden parent does the same to its id.
        Set<String> known = new HashSet<>();
        for (Element e : elements) if (e != null && e.id != null) known.add(e.id);
        Map<String, List<String>> children = new HashMap<>();
        Deque<String> open = new ArrayDeque<>();
        for (Element e : elements) {
            if (e == null || e.id == null) continue;
            if (Boolean.TRUE.equals(e.hidden)) open.addLast(e.id);
            if (e.parent != null && known.contains(e.parent)) children.computeIfAbsent(e.parent, k -> new ArrayList<>()).add(e.id);
            if (e.stackIn != null && known.contains(e.stackIn)) children.computeIfAbsent(e.stackIn, k -> new ArrayList<>()).add(e.id);
        }
        while (!open.isEmpty()) {
            String id = open.removeFirst();
            if (!hidden.add(id)) continue;
            List<String> under = children.get(id);
            if (under != null) open.addAll(under);
        }
        return hidden;
    }

    /** Run before {@link #expand}: a hidden list has no rows, and its source isn't asked for them. */
    public static List<Element> withoutHidden(List<Element> elements) {
        Set<String> hidden = hiddenIds(elements);
        if (hidden.isEmpty()) return elements;
        List<Element> kept = new ArrayList<>();
        for (Element e : elements) if (e == null || !hidden.contains(e.id)) kept.add(e);
        return kept;
    }

    /**
     * Rows of a slot grid in slot order, with empty rows for free slots. Clicks read rows by index, so this has to happen before anything else sees them.
     * A null row counts as absent: its slot stays free and {@code onBad} is not told.
     *
     * @param onBad told about each row without a free slot in range. It stays out, the others keep their place.
     */
    public static List<Map<String, String>> inSlots(List<Map<String, String>> rows, int slots, Consumer<String> onBad) {
        int size = Math.clamp(slots, 0, Limits.MAX_LIST_LIMIT);
        List<Map<String, String>> out = new ArrayList<>(java.util.Collections.nCopies(size, Map.<String, String>of()));
        if (rows == null) return out;
        for (Map<String, String> row : rows) {
            if (row == null) continue;
            String raw = row.get(SLOT_COLUMN);
            int slot;
            try {
                slot = raw == null ? -1 : Integer.parseInt(raw.strip());
            } catch (NumberFormatException e) {
                slot = -1;
            }
            if (slot < 0 || slot >= size || !out.get(slot).isEmpty()) onBad.accept(String.valueOf(raw));
            else out.set(slot, row);
        }
        return out;
    }

    public static String rowId(String templateId, int rowIndex) {
        return generatedId(templateId, ROW_SEPARATOR + String.valueOf(rowIndex));
    }

    /** Stored-id alphabet, in value order for the shortening hash below. */
    private static final String ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789_-";
    /** Hash characters a shortened id carries for the part it drops. */
    private static final int SHORTENED_HASH_LENGTH = 4;

    private static String generatedId(String source, String suffix) {
        String base = source == null || source.isEmpty() ? "r" : source;
        int maxBase = 32 - suffix.length();
        if (base.length() > maxBase) {
            // Keep both ends, but do not simply drop the middle: templates that differ only
            // there would get the same row id, and a click would resolve to the first copy.
            // A short hash of the whole id sits between the kept ends and changes with any
            // single differing character, wherever it is. Collisions between templates that
            // differ in several dropped characters remain possible in principle.
            int room = Math.max(maxBase, 0);
            int hashLength = Math.min(SHORTENED_HASH_LENGTH, room);
            int keep = room - hashLength;
            int head = keep / 2;
            base = base.substring(0, head) + shortenedHash(base, hashLength)
                    + base.substring(base.length() - (keep - head));
        }
        return base + suffix;
    }

    /** Base-38 rolling hash of the full id; {@code 'a'} has value 0, so a uniform id stays uniform. */
    private static String shortenedHash(String base, int length) {
        if (length == 0) return "";
        int alphabet = ID_ALPHABET.length();
        int modulus = 1;
        for (int i = 0; i < length; i++) modulus *= alphabet;
        int hash = 0;
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            int value = ID_ALPHABET.indexOf(c);
            hash = (hash * 31 + (value >= 0 ? value : c)) % modulus;
        }
        char[] digits = new char[length];
        for (int i = length - 1; i >= 0; i--) {
            digits[i] = ID_ALPHABET.charAt(hash % alphabet);
            hash /= alphabet;
        }
        return new String(digits);
    }

    /** Placeholders stay in the text, the view resolves it like any other label. */
    private static Element emptyLabel(Element scroll, int rowHeight) {
        Rect r = scroll.rect == null ? new Rect() : scroll.rect;
        Element label = new Element(generatedId(scroll.id, ROW_SEPARATOR + "empty"), ElementType.LABEL, new Rect(r.x, r.y, r.w, Math.clamp(rowHeight, 1, Math.max(1, r.h))));
        label.parent = scroll.id;
        label.text = scroll.list.emptyText;
        label.style().align = "center";
        return label;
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

            // A hand-edited 0 would stack every row on the same line. The validator already rejects that on save.
            int rowHeight = s.list.rowHeight == null ? 16 : Math.clamp(s.list.rowHeight, Limits.MIN_ROW_HEIGHT, Limits.MAX_ROW_HEIGHT);
            // A hand-edited grid without a usable width stays a plain list. Columns and width clamp to the
            // validator bounds, so an oversized width cannot wrap the row x coordinate negative.
            boolean grid = s.list.columns != null && s.list.columns > 1 && s.list.columnWidth != null && s.list.columnWidth > 0;
            int columns = grid ? Math.clamp(s.list.columns, 1, Limits.MAX_LIST_COLUMNS) : 1;
            int columnWidth = grid ? Math.clamp(s.list.columnWidth, 1, Limits.MAX_GUI_WIDTH) : 0;
            int limit = s.list.limit != null ? Math.clamp(s.list.limit, 1, Limits.MAX_LIST_LIMIT) : 10;
            // Slot rows are addressed by index. A smaller limit would hide every slot past it, including ones the source filled.
            if (s.list.slots != null) limit = Math.max(limit, Math.clamp(s.list.slots, 1, Limits.MAX_LIST_LIMIT));
            List<Map<String, String>> rows = rowsOf.apply(s);
            int count = rows == null ? 0 : Math.min(rows.size(), limit);
            int present = 0;
            for (int i = 0; i < count; i++) {
                Map<String, String> row = rows.get(i);
                // A data source can hand back null rows. Skip them but keep the index, so later rows keep their place.
                if (row == null) continue;
                present++;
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
                    clone.rect = new Rect(tChild.rect.x + (i % columns) * columnWidth, tChild.rect.y + (i / columns) * rowHeight, tChild.rect.w, tChild.rect.h);
                    if (clone.text != null) clone.text = Placeholders.replace(clone.text, resolver);
                    if (clone.tooltip != null) clone.tooltip = Placeholders.replaceTooltip(clone.tooltip, resolver);
                    if (clone.placeholder != null) clone.placeholder = Placeholders.replace(clone.placeholder, resolver);
                    if (clone.item != null) {
                        String item = Placeholders.isRowToken(clone.item) ? row.get(clone.item.substring(5, clone.item.length() - 1)) : clone.item;
                        // Row data comes from outside. A bad id leaves the row empty, the client draws nothing.
                        clone.item = Ids.isResource(item) ? item : null;
                    }
                    out.add(clone);
                }
            }
            if (present == 0 && s.list.emptyText != null && !s.list.emptyText.isBlank() && out.size() < Limits.MAX_VIEW_ELEMENTS) out.add(emptyLabel(s, rowHeight));
        }
        return out;
    }
}
