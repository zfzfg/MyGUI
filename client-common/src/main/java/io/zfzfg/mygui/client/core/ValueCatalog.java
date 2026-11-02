package io.zfzfg.mygui.client.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.validation.GuiValidator;

import java.util.ArrayList;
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
    public static final ValueCatalog EMPTY = new ValueCatalog(Map.of(), List.of(), false);

    /** Ordered for reading, {@code Placeholders} only has unordered sets. */
    static final List<String> BUILT_IN = List.of("player", "online", "max_players", "world", "ping", "tps",
            "stat:deaths", "stat:mob_kills", "stat:player_kills", "stat:play_time", "stat:jump");
    private static final List<String> DEFAULT_COLUMNS = List.of("rank", "name", "value");

    private final Map<String, List<String>> columns;
    private final List<String> papi;
    private final boolean papiEnabled;

    private ValueCatalog(Map<String, List<String>> columns, List<String> papi, boolean papiEnabled) {
        this.columns = columns;
        this.papi = papi;
        this.papiEnabled = papiEnabled;
    }

    /** Tolerant: anything unusable is left out, a missing catalog means only the built-in values. */
    public static ValueCatalog of(JsonObject catalog) {
        if (catalog == null) return EMPTY;
        Map<String, List<String>> columns = new LinkedHashMap<>();
        if (catalog.get("sources") instanceof JsonObject sources)
            for (var source : sources.entrySet()) columns.put(source.getKey(), strings(source.getValue()));
        boolean enabled = catalog.get("papiEnabled") instanceof JsonElement e && e.isJsonPrimitive() && e.getAsBoolean();
        return new ValueCatalog(columns, strings(catalog.get("papi")), enabled);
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
        if (papiEnabled) for (String id : papi) if (!"*".equals(id)) keys.add("papi:" + id);
        // A field's start value is set once, so it can't follow another field
        if (e == null || e.type != ElementType.TEXT_INPUT) {
            for (Element o : gui.elements)
                if (InputRules.isInput(o) && !GuiValidator.inList(o, gui)) keys.add("input." + o.id);
        }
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

        /** The text with the typed part replaced. */
        public String apply(String text, int cursor, String key) {
            return text.substring(0, start) + "{" + key + "}" + text.substring(cursor);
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
}
