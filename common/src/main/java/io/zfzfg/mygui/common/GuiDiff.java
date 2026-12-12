package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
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
                if (tuple(after, entry.getValue()) != null) commands++;
            } else if (!same(prev, entry.getValue())) {
                changed++;
                if (commandChanged(before, prev, after, entry.getValue())) commands++;
            } else if (commandChanged(before, prev, after, entry.getValue())) {
                // The button looks the same, but a field it reads got other rules
                commands++;
            }
        }
        for (String id : older.keySet()) if (!newer.containsKey(id)) removed++;
        return new Changes(added, removed, changed, commands);
    }

    /**
     * Identity of a runnable action: type, command text, template name, permission and the rules of the fields it reads.
     * Widening a field widens what the command can do, so that has to count as new and pass the rights check again.
     */
    public static String tuple(GuiDefinition gui, Element element) {
        if (element == null) return null;
        Action a = element.action;
        if (a == null || a.type == null) return null;
        if (a.type.isCall()) return callTuple(gui, a);
        if (!a.type.isRun()) return null;
        String command = blank(a.command);
        String ref = blank(a.ref);
        if (command == null && ref == null) return null;
        // Includes the chained commands: a changed chain must count as new, or it would skip the rights check
        return a.type.name() + "\0" + n(command) + "\0" + n(ref) + "\0" + n(blank(a.permission))
                + (a.more == null || a.more.isEmpty() ? "" : "\0" + String.join("\0", a.commands()))
                + inputRules(gui, a);
    }

    /** Same idea for a plugin call. Sorted, because the order of the values says nothing. */
    private static String callTuple(GuiDefinition gui, Action a) {
        if (blank(a.ref) == null) return null;
        StringBuilder out = new StringBuilder(a.type.name()).append('\0').append(blank(a.ref)).append('\0').append(n(blank(a.permission)));
        if (a.args != null) {
            // Lengths first: a value holding NUL or '=' must not read as the next key=value pair
            List<Map.Entry<String, String>> args = new ArrayList<>(a.args.entrySet());
            args.sort(Comparator.comparing((Map.Entry<String, String> arg) -> arg.getKey(), Comparator.nullsFirst(Comparator.naturalOrder())));
            for (var arg : args) appendArg(out, arg.getKey(), arg.getValue());
        }
        return out.append(inputRules(gui, a)).toString();
    }

    private static void appendArg(StringBuilder out, String key, String value) {
        out.append('\0').append(key == null ? -1 : key.length()).append(':');
        if (key != null) out.append(key);
        out.append('=').append(value == null ? -1 : value.length()).append(':');
        if (value != null) out.append(value);
    }

    /** Empty without inputs, so tuples of older GUIs stay what they were. */
    private static String inputRules(GuiDefinition gui, Action a) {
        StringBuilder out = new StringBuilder();
        for (String id : a.inputIds()) {
            Element input = gui == null ? null : gui.find(id).orElse(null);
            out.append('\0').append(id).append('=');
            if (input == null) out.append('?');
            else out.append(input.type).append(' ').append(InputRules.inputType(input)).append(' ')
                    .append(InputRules.min(input)).append(' ').append(InputRules.max(input)).append(' ').append(InputRules.step(input));
            // Only a call can read free text, so only there its length is part of what the button can do
            if (input != null && a.type.isCall()) out.append(' ').append(InputRules.maxLength(input));
        }
        return out.toString();
    }

    private static boolean commandChanged(GuiDefinition beforeGui, Element before, GuiDefinition afterGui, Element after) {
        String next = tuple(afterGui, after);
        return next != null && !next.equals(tuple(beforeGui, before));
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
