package io.zfzfg.mygui.client.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.validation.GuiValidator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which values a creator can insert. Built-in ones are known here and translated in the client. The server's
 * {@code catalog} adds what only it knows: list columns and released PlaceholderAPI entries. It only offers,
 * saving is still checked on the server.
 */
public final class ValueCatalog {
    public static final ValueCatalog EMPTY = new ValueCatalog(Map.of(), List.of(), false, List.of(), Map.of());

    /** A plugin function. Labels are literal text from the plugin, not translation keys. */
    public record ActionEntry(String ref, String label, String description, boolean hasPermission) {}

    /** A plugin value. {@code key} is whole, {@code ext:<namespace>.<key>}. {@code sample} may be null. */
    public record ValueEntry(String key, String label, String sample) {}

    /** Ordered for reading, {@code Placeholders} only has unordered sets. */
    static final List<String> BUILT_IN = List.of("player", "online", "max_players", "world", "ping", "tps", "gui.id",
            "stat:deaths", "stat:mob_kills", "stat:player_kills", "stat:play_time", "stat:jump");
    private static final List<String> DEFAULT_COLUMNS = List.of("rank", "name", "value");

    private final Map<String, List<String>> columns;
    private final List<String> papi;
    private final boolean papiEnabled;
    private final List<ActionEntry> actions;
    private final Map<String, ValueEntry> values;

    private ValueCatalog(Map<String, List<String>> columns, List<String> papi, boolean papiEnabled, List<ActionEntry> actions, Map<String, ValueEntry> values) {
        this.columns = columns;
        this.papi = papi;
        this.papiEnabled = papiEnabled;
        this.actions = actions;
        this.values = values;
    }

    /** Tolerant: anything unusable is left out, a missing catalog means only the built-in values. */
    public static ValueCatalog of(JsonObject catalog) {
        if (catalog == null) return EMPTY;
        Map<String, List<String>> columns = new LinkedHashMap<>();
        if (catalog.get("sources") instanceof JsonObject sources)
            for (var source : sources.entrySet()) columns.put(source.getKey(), strings(source.getValue()));
        boolean enabled = catalog.get("papiEnabled") instanceof JsonElement e && e.isJsonPrimitive() && e.getAsBoolean();
        List<ActionEntry> actions = new ArrayList<>();
        if (catalog.get("actions") instanceof JsonArray rows) {
            for (JsonElement raw : rows) {
                if (!(raw instanceof JsonObject row) || !Ids.isCallRef(string(row, "ref"))) continue;
                String ref = string(row, "ref"), label = string(row, "label");
                boolean allowed = row.get("hasPermission") instanceof JsonElement p && p.isJsonPrimitive() && p.getAsBoolean();
                actions.add(new ActionEntry(ref, label == null ? ref : label, string(row, "description"), allowed));
            }
        }
        Map<String, ValueEntry> values = new LinkedHashMap<>();
        if (catalog.get("values") instanceof JsonArray rows) {
            for (JsonElement raw : rows) {
                if (!(raw instanceof JsonObject row) || !Placeholders.isExt(string(row, "key"))) continue;
                String key = string(row, "key"), label = string(row, "label");
                values.put(key, new ValueEntry(key, label == null ? key : label, string(row, "sample")));
            }
        }
        return new ValueCatalog(columns, strings(catalog.get("papi")), enabled, actions, values);
    }

    private static String string(JsonObject row, String field) {
        return row.get(field) instanceof JsonElement e && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    public List<ActionEntry> actions() {
        return actions;
    }

    /** Null for an action the server doesn't know, for example because its plugin is gone. */
    public ActionEntry action(String ref) {
        for (ActionEntry action : actions) if (action.ref().equals(ref)) return action;
        return null;
    }

    /** The plugin's name for a value, null for anything else. */
    public String valueLabel(String key) {
        ValueEntry entry = values.get(key);
        return entry == null ? null : entry.label();
    }

    /** What the preview shows for plugin values. */
    public Map<String, String> samples() {
        Map<String, String> out = new HashMap<>();
        for (ValueEntry entry : values.values()) if (entry.sample() != null) out.put(entry.key(), entry.sample());
        return out;
    }

    private static List<String> strings(JsonElement raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof JsonArray array)
            for (JsonElement e : array) if (e.isJsonPrimitive() && Placeholders.isValidSyntax(e.getAsString())) out.add(e.getAsString());
        return out;
    }

    public boolean isPapiEnabled() {
        return papiEnabled;
    }

    /** Columns of a source. An unknown source gets the common ones, which every built-in source has. */
    public List<String> columns(String source) {
        List<String> known = columns.get(source);
        return known == null || known.isEmpty() ? DEFAULT_COLUMNS : known;
    }

    /** Everything a text of this element can show, without braces, row values first because they matter most inside a list. */
    public List<String> keysFor(GuiDefinition gui, Element e) {
        Set<String> keys = new LinkedHashSet<>();
        Element parent = e == null || e.parent == null ? null : gui.find(e.parent).orElse(null);
        if (ListExpander.isList(parent)) for (String column : columns(parent.list.source)) keys.add("row." + column);
        keys.addAll(BUILT_IN);
        keys.addAll(values.keySet());
        if (papiEnabled) for (String id : papi) if (!"*".equals(id)) keys.add("papi:" + id);
        keys.addAll(paramKeys(gui));
        // A field's start value is set once, so it can't follow another field
        if (e == null || e.type != ElementType.TEXT_INPUT) {
            for (Element o : gui.elements)
                if (InputRules.isInput(o) && !GuiValidator.inList(o, gui)) keys.add("input." + o.id);
        }
        return new ArrayList<>(keys);
    }

    /**
     * Parameters this GUI already reads. The server sets them when it opens the GUI, so nobody can list them all,
     * but offering the ones in use keeps a second use from being misspelled.
     */
    static List<String> paramKeys(GuiDefinition gui) {
        Set<String> keys = new LinkedHashSet<>();
        for (Element o : gui.elements) {
            collectParams(keys, o.text);
            collectParams(keys, o.tooltip);
            collectParams(keys, o.placeholder);
            if (o.action != null && o.action.args != null) o.action.args.values().forEach(v -> collectParams(keys, v));
            if (o.bind != null)
                // Every resolved bind field; selectedValue is literal comparison text, not a key.
                for (String key : List.of(BindFields.VALUE, BindFields.MIN, BindFields.MAX, BindFields.VISIBLE, BindFields.ITEM, BindFields.ICON,
                        BindFields.SELECTED, BindFields.ENABLED, BindFields.VARIANT, BindFields.COUNT)) {
                    String bound = BindFields.get(o, key);
                    if (Placeholders.isParam(bound)) keys.add(bound);
                }
        }
        return new ArrayList<>(keys);
    }

    private static void collectParams(Set<String> keys, String text) {
        for (String key : Placeholders.extract(text)) if (Placeholders.isParam(key)) keys.add(key);
    }

    /** What a plugin action's value can read: row values inside a list, parameters and fields. */
    public List<String> callArgKeys(GuiDefinition gui, Element e) {
        Set<String> keys = new LinkedHashSet<>();
        Element parent = e == null || e.parent == null ? null : gui.find(e.parent).orElse(null);
        if (ListExpander.isList(parent)) for (String column : columns(parent.list.source)) keys.add("row." + column);
        keys.addAll(paramKeys(gui));
        for (Element o : gui.elements)
            if (InputRules.isInput(o) && !GuiValidator.inList(o, gui)) keys.add("input." + o.id);
        return new ArrayList<>(keys);
    }

    /** What a command can read: only fields with a fixed format. */
    public static List<String> commandKeys(GuiDefinition gui) {
        List<String> keys = new ArrayList<>();
        for (Element o : gui.elements)
            if (InputRules.usableInCommand(o) && !GuiValidator.inList(o, gui)) keys.add("input." + o.id);
        return keys;
    }

    /**
     * A placeholder being typed at the cursor.
     *
     * @param start   index of its opening brace
     * @param partial what was typed after the brace
     */
    public record Typing(int start, String partial) {
        /** Keys that fit what was typed so far. */
        public List<String> matches(List<String> keys) {
            return keys.stream().filter(key -> CommandSearch.matches(partial, key)).toList();
        }

        /** For fields that can read parameters. Any name can be one, so what was typed is an answer too. */
        public List<String> matchesOrParam(List<String> keys) {
            List<String> found = new ArrayList<>(matches(keys));
            if (Placeholders.isParam(partial) && !found.contains(partial)) found.add(partial);
            return found;
        }

        /**
         * The text with the typed part replaced. When the cursor sits inside an already-closed placeholder,
         * the rest of it up to its closing brace is replaced too, so that rest is not kept as literal text.
         */
        public String apply(String text, int cursor, String key) {
            int end = cursor;
            int scan = cursor;
            while (scan < text.length() && isKeyChar(text.charAt(scan))) scan++;
            if (scan < text.length() && text.charAt(scan) == '}') end = scan + 1;
            return text.substring(0, start) + "{" + key + "}" + text.substring(end);
        }
    }

    /** @return null when the cursor is not inside an open placeholder */
    public static Typing typingAt(String text, int cursor) {
        if (text == null || cursor < 0 || cursor > text.length()) return null;
        int open = text.lastIndexOf('{', cursor - 1);
        if (cursor == 0 || open < 0) return null;
        String partial = text.substring(open + 1, cursor);
        return partial.isEmpty() || Placeholders.isValidSyntax(partial) ? new Typing(open, partial) : null;
    }

    /** One character of a placeholder key, as in {@link Placeholders#isValidSyntax(String)}. */
    private static boolean isKeyChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == ':' || c == '.' || c == '-';
    }
}
