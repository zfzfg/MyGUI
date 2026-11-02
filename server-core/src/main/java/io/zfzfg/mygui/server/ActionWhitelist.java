package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.Ids;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Die einzigen Befehle, die eine GUI auslösen kann. Der Client nennt nur den Namen eines Eintrags.
 * Die Plattform liest die Datei (z. B. actions.yml) und übergibt die Einträge.
 */
public final class ActionWhitelist {
    private static final Pattern PLAYER = Pattern.compile("%player%", Pattern.LITERAL);

    /**
     * @param command    Befehl ohne führenden Slash; einziger Platzhalter ist {@code %player%}
     * @param asConsole  true = als Konsole, false = als Spieler
     * @param permission zusätzlich nötige Permission oder {@code null}
     */
    public record Entry(String command, boolean asConsole, String permission) {}

    private volatile Map<String, Entry> entries = Map.of();

    /** Ersetzt alle Einträge. Ungültige Namen oder leere Befehle werden übersprungen und zurückgegeben. */
    public Set<String> replace(Map<String, Entry> raw) {
        Map<String, Entry> ok = new LinkedHashMap<>();
        Set<String> skipped = new java.util.TreeSet<>();
        raw.forEach((name, e) -> {
            if (Ids.isValid(name) && e != null && e.command() != null && !e.command().isBlank()) {
                String cmd = e.command().strip();
                if (cmd.startsWith("/")) cmd = cmd.substring(1);
                ok.put(name, new Entry(cmd, e.asConsole(), e.permission()));
            } else {
                skipped.add(name);
            }
        });
        entries = Collections.unmodifiableMap(ok);
        return skipped;
    }

    public Optional<Entry> get(String name) {
        return Optional.ofNullable(entries.get(name));
    }

    public boolean has(String name) {
        return entries.containsKey(name);
    }

    public Set<String> names() {
        return entries.keySet();
    }

    /** Spielernamen sind von Mojang auf [A-Za-z0-9_] beschränkt; zur Sicherheit wird trotzdem gefiltert. */
    public static String expand(String command, String playerName) {
        String safe = playerName == null ? "" : playerName.replaceAll("[^A-Za-z0-9_]", "");
        return PLAYER.matcher(command).replaceAll(java.util.regex.Matcher.quoteReplacement(safe));
    }
}
