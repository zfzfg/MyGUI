package io.zfzfg.mygui.common;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parsing and replacement for live data placeholders in GUI texts.
 * Syntax: {key}, e.g. {online}, {max_players}, {player}, {world}, {tps}, {ping},
 * {stat:deaths}, {row.rank}, {row.name}, {row.value}, {papi:vault_eco_balance}.
 */
public final class Placeholders {
    private static final Pattern PATTERN = Pattern.compile("\\{([a-zA-Z0-9_:.-]+)\\}");
    private static final Pattern KEY_SYNTAX = Pattern.compile("^[a-zA-Z0-9_:.-]{1,64}$");

    public static final Set<String> BUILT_IN_SCALARS = Set.of(
            "online", "max_players", "player", "world", "tps", "ping"
    );

    /** Vanilla statistics the server can read. Anything else would silently show 0. */
    public static final Set<String> SUPPORTED_STATS = Set.of(
            "deaths", "mob_kills", "player_kills", "play_time", "jump"
    );

    private Placeholders() {}

    /** True if the string contains at least one placeholder syntax {key}. */
    public static boolean hasPlaceholders(String text) {
        return text != null && text.indexOf('{') >= 0 && text.indexOf('}') > text.indexOf('{');
    }

    /** Extracts all placeholder keys found in the given text, in order. */
    public static List<String> extract(String text) {
        if (!hasPlaceholders(text)) return List.of();
        List<String> keys = new ArrayList<>();
        Matcher m = PATTERN.matcher(text);
        while (m.find()) {
            keys.add(m.group(1));
        }
        return keys;
    }

    public static boolean isValidSyntax(String key) {
        return key != null && KEY_SYNTAX.matcher(key).matches();
    }

    public static boolean isBuiltIn(String key) {
        return key != null && BUILT_IN_SCALARS.contains(key);
    }

    public static boolean isStat(String key) {
        return key != null && key.startsWith("stat:") && key.length() > 5;
    }

    public static boolean isSupportedStat(String key) {
        return isStat(key) && SUPPORTED_STATS.contains(key.substring(5));
    }

    public static boolean isRow(String key) {
        return key != null && key.startsWith("row.") && key.length() > 4;
    }

    public static boolean isPapi(String key) {
        return key != null && key.startsWith("papi:") && key.length() > 5;
    }

    /** Cleans dynamic text against formatting codes, control characters and line breaks. */
    public static String clean(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[§&][0-9a-fk-orA-FK-OR]", "")
                .replace("§", "")
                .replaceAll("\\p{Cntrl}", " ")
                .trim();
    }

    /**
     * Replaces placeholders {key} using the provided resolver.
     * A {@code null} result keeps the original {key} text, so typos stay visible instead of vanishing.
     */
    public static String replace(String text, Function<String, String> resolver) {
        if (!hasPlaceholders(text)) return text;
        Matcher m = PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String val = resolver.apply(m.group(1));
            String out = val == null ? m.group() : clean(val);
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Friendly sample values for editor preview. */
    public static String previewValue(String key) {
        if (key == null) return "";
        if ("online".equals(key)) return "12";
        if ("max_players".equals(key)) return "50";
        if ("player".equals(key)) return "Steve";
        if ("world".equals(key)) return "world";
        if ("tps".equals(key)) return "20.0";
        if ("ping".equals(key)) return "15ms";
        if (key.startsWith("stat:")) {
            String stat = key.substring(5);
            return switch (stat) {
                case "deaths" -> "0";
                case "mob_kills" -> "42";
                case "play_time" -> "10h";
                case "jump" -> "250";
                default -> "100";
            };
        }
        if (key.startsWith("row.")) {
            String field = key.substring(4);
            return switch (field) {
                case "rank" -> "1";
                case "name" -> "Alex";
                case "value" -> "1,000";
                case "ping" -> "20ms";
                default -> "Sample";
            };
        }
        if (key.startsWith("papi:")) {
            String id = key.substring(5);
            if (id.contains("balance") || id.contains("eco") || id.contains("money")) return "1,250.00";
            if (id.contains("rank") || id.contains("group")) return "VIP";
            return "100";
        }
        return "{" + key + "}";
    }

    /** Replaces all placeholders with sample preview values for the editor preview. */
    public static String preview(String text) {
        if (!hasPlaceholders(text)) return text;
        return replace(text, Placeholders::previewValue);
    }
}
