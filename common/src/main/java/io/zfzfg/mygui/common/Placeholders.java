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
 * {stat:deaths}, {row.rank}, {row.name}, {row.value}, {papi:vault_eco_balance}, {input.amount}, {param.bot}, {ext:companion.health}.
 */
public final class Placeholders {
    private static final Pattern PATTERN = Pattern.compile("\\{([a-zA-Z0-9_:.-]+)\\}");
    private static final Pattern KEY_SYNTAX = Pattern.compile("^[a-zA-Z0-9_:.-]{1,64}$");
    /** Wider than {@link #PATTERN}, so a misspelled reference is reported and not silently left in a command. */
    private static final Pattern INPUT = Pattern.compile("\\{input\\.([^{}]*)\\}");
    private static final String INPUT_PREFIX = "input.";
    /** Everything a {@code call} button's values can read, matched at once so an inserted value is never read again. */
    private static final Pattern ROW_TOKEN = Pattern.compile("\\{row\\.[a-zA-Z0-9_:.-]{1,60}\\}");
    private static final Pattern DATA = Pattern.compile("\\{((?:row|param|input)\\.[^{}]*)\\}");
    private static final Pattern EXT = Pattern.compile("ext:[a-z0-9_]{1,16}\\.[a-zA-Z0-9_.:-]+");
    private static final String PARAM_PREFIX = "param.";
    private static final String EXT_PREFIX = "ext:";
    /** Hex colour codes (an x or # prefix with six hex digits, each optionally prefixed). Runs before the single codes so the digits go too. */
    private static final Pattern HEX_CODE = Pattern.compile("[§&][xX](?:[§&]?[0-9a-fA-F]){6}|[§&]#[0-9a-fA-F]{6}");
    private static final Pattern FORMAT_CODE = Pattern.compile("[§&][0-9a-fk-orxA-FK-ORX]");

    /** The open GUI's id, so a tab can tell it leads to the page it is on. */
    public static final String GUI_ID = "gui.id";

    public static final Set<String> BUILT_IN_SCALARS = Set.of(
            "online", "max_players", "player", "world", "tps", "ping", GUI_ID
    );

    /** Vanilla statistics the server can read. Anything else would silently show 0. */
    public static final Set<String> SUPPORTED_STATS = Set.of(
            "deaths", "mob_kills", "player_kills", "play_time", "jump"
    );

    private Placeholders() {}

    /** True if the string contains at least one placeholder syntax {key}. */
    public static boolean hasPlaceholders(String text) {
        if (text == null) return false;
        int open = text.indexOf('{');
        return open >= 0 && text.indexOf('}', open) >= 0;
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

    /** The whole text is one {@code {row.x}}, the only placeholder an item id may hold. */
    public static boolean isRowToken(String text) {
        return text != null && ROW_TOKEN.matcher(text).matches();
    }

    public static boolean isPapi(String key) {
        return key != null && key.startsWith("papi:") && key.length() > 5;
    }

    public static boolean isInput(String key) {
        return key != null && key.startsWith(INPUT_PREFIX) && key.length() > INPUT_PREFIX.length();
    }

    /** {@code param.<key>}: a value set by the server when the GUI opened. */
    public static boolean isParam(String key) {
        return key != null && key.startsWith(PARAM_PREFIX) && key.length() > PARAM_PREFIX.length();
    }

    public static String paramKey(String key) {
        return key.substring(PARAM_PREFIX.length());
    }

    /** Starts like a plugin value, also when the rest is malformed. */
    public static boolean isExtLike(String key) {
        return key != null && key.startsWith(EXT_PREFIX);
    }

    /** A well-formed {@code ext:<namespace>.<key>}. */
    public static boolean isExt(String key) {
        return key != null && EXT.matcher(key).matches();
    }

    public static String extNamespace(String key) {
        return key.substring(EXT_PREFIX.length(), key.indexOf('.'));
    }

    public static String extKey(String key) {
        return key.substring(key.indexOf('.') + 1);
    }

    /** Commands never read parameters or plugin values, also not a malformed reference. */
    public static boolean hasContextToken(String text) {
        return text != null && (text.contains("{" + PARAM_PREFIX) || text.contains("{" + EXT_PREFIX));
    }

    /**
     * Fills {@code {row.x}}, {@code {param.x}} and {@code {input.x}} in one pass, so a value is data and never read again.
     * {@code valueOf} takes the whole key, a null result becomes empty text.
     */
    public static String fillData(String text, Function<String, String> valueOf) {
        if (!hasPlaceholders(text)) return text;
        Matcher m = DATA.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = valueOf.apply(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** The element id inside {@code input.<id>}. */
    public static String inputId(String key) {
        return key.substring(INPUT_PREFIX.length());
    }

    public static String inputToken(String elementId) {
        return "{" + INPUT_PREFIX + elementId + "}";
    }

    /** Element ids referenced through {@code {input.<id>}}, in order. */
    public static List<String> inputIds(String text) {
        if (!hasInputToken(text)) return List.of();
        List<String> ids = new ArrayList<>();
        Matcher m = INPUT.matcher(text);
        while (m.find()) ids.add(m.group(1));
        return ids;
    }

    /** True when the text still holds an input reference, also a broken one such as an unclosed brace. */
    public static boolean hasInputToken(String text) {
        return text != null && text.contains("{" + INPUT_PREFIX);
    }

    /** Fills only input references, in one pass, so an inserted value is never read again. A null value keeps the reference. */
    public static String fillInputs(String text, Function<String, String> valueOf) {
        if (!hasInputToken(text)) return text;
        Matcher m = INPUT.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = valueOf.apply(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value == null ? m.group() : value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** The known key a typo most likely meant, or null when none is close. */
    public static String closestKnown(String key) {
        if (key == null) return null;
        String best = null;
        int bestDistance = Math.max(1, key.length() / 3) + 1;
        for (String known : BUILT_IN_SCALARS) {
            int d = distance(key.toLowerCase(java.util.Locale.ROOT), known);
            if (d < bestDistance) {
                bestDistance = d;
                best = known;
            }
        }
        for (String stat : SUPPORTED_STATS) {
            int d = distance(key.toLowerCase(java.util.Locale.ROOT), "stat:" + stat);
            if (d < bestDistance) {
                bestDistance = d;
                best = "stat:" + stat;
            }
        }
        return best;
    }

    /** Edit distance. Keys are limited to 64 characters by the syntax check, so this stays cheap. */
    private static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] row = new int[b.length() + 1];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int swap = previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                row[j] = Math.min(swap, Math.min(previous[j], row[j - 1]) + 1);
            }
            previous = row;
        }
        return previous[b.length()];
    }

    /**
     * Cuts to at most {@code max} Java chars without ending on a high surrogate.
     * A raw {@code substring} there is not valid UTF-16 and shows up as a broken character.
     */
    public static String clip(String text, int max) {
        if (text == null || text.length() <= max) return text;
        int end = Math.max(0, max);
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

    private static String stripFormatCodes(String raw) {
        return FORMAT_CODE.matcher(HEX_CODE.matcher(raw).replaceAll("")).replaceAll("");
    }

    /** Cleans dynamic text against formatting codes, control characters and line breaks. */
    public static String clean(String raw) {
        if (raw == null) return "";
        return stripFormatCodes(raw)
                .replace("§", "")
                .replaceAll("\\p{Cntrl}", " ")
                .trim();
    }

    /** Like {@link #clean} for a tooltip: line breaks stay, every other control character goes. */
    public static String cleanTooltip(String raw) {
        if (raw == null) return "";
        return stripFormatCodes(raw)
                .replace("§", "")
                .replaceAll("[\\p{Cntrl}&&[^\\n]]", "")
                .trim();
    }

    /** Like {@link #replace} for a tooltip, also limited to {@link Limits#MAX_TOOLTIP_LINES} lines. */
    public static String replaceTooltip(String text, Function<String, String> resolver) {
        if (text == null) return null;
        String filled = text;
        if (hasPlaceholders(text)) {
            Matcher m = PATTERN.matcher(text);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String val = resolver.apply(m.group(1));
                m.appendReplacement(sb, Matcher.quoteReplacement(val == null ? m.group() : cleanTooltip(val)));
            }
            m.appendTail(sb);
            filled = sb.toString();
        }
        String[] lines = filled.split("\n", -1);
        if (lines.length <= Limits.MAX_TOOLTIP_LINES) return filled;
        return String.join("\n", java.util.Arrays.copyOf(lines, Limits.MAX_TOOLTIP_LINES));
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
        if (GUI_ID.equals(key)) return "my-gui";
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
                case "item" -> "minecraft:diamond";
                default -> "Sample";
            };
        }
        if (key.startsWith("papi:")) {
            String id = key.substring(5);
            if (id.contains("balance") || id.contains("eco") || id.contains("money")) return "1,250.00";
            if (id.contains("rank") || id.contains("group")) return "VIP";
            return "100";
        }
        if (isParam(key) || isExt(key)) return "Sample";
        return "{" + key + "}";
    }

    /** Replaces all placeholders with sample preview values for the editor preview. */
    public static String preview(String text) {
        if (!hasPlaceholders(text)) return text;
        return replace(text, Placeholders::previewValue);
    }
}
