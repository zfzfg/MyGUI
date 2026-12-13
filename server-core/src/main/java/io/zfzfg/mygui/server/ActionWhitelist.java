package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Optional command templates from {@code actions.yml}. A button may also store its own command.
 * The client learns the template name, mode and description, never the command text.
 */
public final class ActionWhitelist {
    private static final Pattern PLAYER = Pattern.compile("%player%", Pattern.LITERAL);

    /**
     * @param command     command without a leading slash; the only placeholder is {@code %player%}
     * @param asConsole   true = console, false = player. For a template this wins over the button type.
     * @param permission  extra permission, or null. {@code mygui.public} means every player on purpose.
     * @param description shown in the editor. Never the command text.
     */
    public record Entry(String command, boolean asConsole, String permission, String description) {
        public Entry(String command, boolean asConsole, String permission) {
            this(command, asConsole, permission, null);
        }
    }

    private volatile Map<String, Entry> entries = Map.of();

    /**
     * Builds one entry. Empty when {@code as} is missing or neither {@code player} nor {@code console}.
     * A missing value used to mean console; that fail-open path is gone.
     */
    public static Optional<Entry> build(String command, String as, String permission, String description) {
        if (as == null) return Optional.empty();
        boolean console;
        if ("player".equalsIgnoreCase(as.strip())) console = false;
        else if ("console".equalsIgnoreCase(as.strip())) console = true;
        else return Optional.empty();
        return Optional.of(new Entry(command, console, permission, description));
    }

    /** Replaces every entry. Invalid names, commands or permissions are skipped and returned. */
    public Set<String> replace(Map<String, Entry> raw) {
        Map<String, Entry> ok = new LinkedHashMap<>();
        Set<String> skipped = new java.util.TreeSet<>();
        if (raw != null) {
            for (var item : raw.entrySet()) {
                if (ok.size() >= Limits.MAX_ACTIONS) {
                    skipped.add(item.getKey() == null ? "?" : item.getKey());
                    continue;
                }
                Entry clean = sanitize(item.getKey(), item.getValue());
                if (clean == null) skipped.add(item.getKey() == null ? "?" : item.getKey());
                else ok.put(item.getKey(), clean);
            }
        }
        entries = Collections.unmodifiableMap(ok);
        return skipped;
    }

    /** Console templates with no permission. {@code mygui.public} is explicit and not warned. */
    public List<String> consolePermissionWarnings() {
        List<String> out = new ArrayList<>();
        entries.forEach((name, entry) -> {
            if (entry.asConsole() && entry.permission() == null) out.add("warn: " + name);
        });
        return out;
    }

    private static Entry sanitize(String name, Entry entry) {
        if (!Ids.isValid(name) || entry == null || entry.command() == null) return null;
        String command = CommandText.normalize(entry.command());
        if (CommandText.validate(command) != null) return null;
        // A template has no field rules of its own, and any creator could attach a field with any range.
        // At click time only %player% fills in a template, so row, param, plugin, papi, stat and
        // built-in values would run as literal text.
        if (Placeholders.hasInputToken(command) || Placeholders.hasContextToken(command) || command.contains("{row.")
                || hasPapiStatOrBuiltIn(command)) return null;
        String permission = CommandText.permission(entry.permission());
        if (permission != null && !CommandText.isPermission(permission)) return null;
        String description = entry.description();
        if (description != null) {
            description = description.strip();
            if (description.isEmpty() || description.length() > 128 || CommandText.hasControl(description)) description = null;
        }
        return new Entry(command, entry.asConsole(), permission, description);
    }

    /** Papi, stat and built-in keys, closed or unclosed like the other families. A longer key such as {@code {onlineFoo}} is not built-in. */
    private static boolean hasPapiStatOrBuiltIn(String command) {
        for (String key : Placeholders.extract(command)) {
            if (Placeholders.isPapi(key) || Placeholders.isStat(key) || Placeholders.isBuiltIn(key)) return true;
        }
        if (command.contains("{papi:") || command.contains("{stat:")) return true;
        for (String key : Placeholders.BUILT_IN_SCALARS) {
            String token = "{" + key;
            for (int at = command.indexOf(token); at >= 0; at = command.indexOf(token, at + 1)) {
                int after = at + token.length();
                if (after >= command.length() || !isKeyChar(command.charAt(after))) return true;
            }
        }
        return false;
    }

    private static boolean isKeyChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == ':' || c == '.' || c == '-';
    }

    public Optional<Entry> get(String name) {
        if (name == null) return Optional.empty();
        return Optional.ofNullable(entries.get(name));
    }

    public boolean has(String name) {
        return name != null && entries.containsKey(name);
    }

    public Set<String> names() {
        return entries.keySet();
    }

    /** Mojang names are [A-Za-z0-9_]. Anything else is stripped so it cannot break out of the command. */
    public static String expand(String command, String playerName) {
        String safe = playerName == null ? "" : playerName.replaceAll("[^A-Za-z0-9_]", "");
        return PLAYER.matcher(command).replaceAll(java.util.regex.Matcher.quoteReplacement(safe));
    }

    /** Lower-case compare helper for tests and logs. */
}
