package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.LinkedHashMap;
import java.util.Map;

/** What changed between two GUI versions, compared by element id. */
public final class GuiDiff {
    /**
     * @param added    elements that exist only in the newer GUI
     * @param removed  elements that exist only in the older GUI
     * @param changed  elements present in both whose content differs
     * @param commands elements in the newer GUI whose command tuple is new or different
     */
    public record Changes(int added, int removed, int changed, int commands) {}

    private GuiDiff() {}

    public static Changes between(GuiDefinition before, GuiDefinition after) {
        Map<String, Element> older = index(before);
        Map<String, Element> newer = index(after);
        int added = 0, removed = 0, changed = 0, commands = 0;
        for (var entry : newer.entrySet()) {
            Element prev = older.get(entry.getKey());
            if (prev == null) {
                added++;
                if (tuple(entry.getValue()) != null) commands++;
            } else if (!same(prev, entry.getValue())) {
                changed++;
                if (commandChanged(prev, entry.getValue())) commands++;
            }
        }
        for (String id : older.keySet()) if (!newer.containsKey(id)) removed++;
        return new Changes(added, removed, changed, commands);
    }

    /** Identity of a runnable action: type, command text, template name, permission. */
    public static String tuple(Element element) {
        if (element == null) return null;
        Action a = element.action;
        if (a == null || a.type == null || !a.type.isRun()) return null;
        String command = blank(a.command);
        String ref = blank(a.ref);
        if (command == null && ref == null) return null;
        // Includes the chained commands: a changed chain must count as new, or it would skip the rights check
        return a.type.name() + "\0" + n(command) + "\0" + n(ref) + "\0" + n(blank(a.permission))
                + (a.more == null || a.more.isEmpty() ? "" : "\0" + String.join("\0", a.commands()));
    }

    private static boolean commandChanged(Element before, Element after) {
        String next = tuple(after);
        return next != null && !next.equals(tuple(before));
    }

    private static boolean same(Element a, Element b) {
        return GuiCodec.GSON.toJson(a).equals(GuiCodec.GSON.toJson(b));
    }

    private static Map<String, Element> index(GuiDefinition gui) {
        Map<String, Element> out = new LinkedHashMap<>();
        if (gui == null || gui.elements == null) return out;
        for (Element e : gui.elements) if (e != null && e.id != null) out.putIfAbsent(e.id, e);
        return out;
    }

    private static String blank(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }

    private static String n(String s) {
        return s == null ? "" : s;
    }
}
