package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which key a menu uses on this server. The server publishes the menu. A personal row wins,
 * "off" wins over that, and no row means the server key. A vanilla key the player has not forced does not fire.
 */
public final class MenuKeyPlan {
    /** One menu from {@code keys.sync}. {@code server} is the operator's key. */
    public record Published(String kind, String id, String title, MenuKey.Chord server) {
        public String ref() {
            return MenuKey.ref(kind, id);
        }
    }

    /** The row the screen and the tick listener share. {@code personal} is null when the file has no row. */
    public record Row(String ref, String kind, String id, String title, MenuKey.Chord server, MenuKey.Chord personal,
                      MenuKey.Chord effective, boolean fires, String conflict) {
        public boolean replaced() {
            return personal != null;
        }
    }

    /**
     * What to tell the player once. {@code fresh} is the first hint for this set.
     * Otherwise only menus that were not in the previous hash are listed. At most three, then a count.
     */
    public record Hint(boolean fresh, List<Published> shown, int more, String hash) {}

    private MenuKeyPlan() {}

    public static List<Row> merge(List<Published> published, Map<String, MenuKey.Chord> overrides, Map<String, String> protectedKeys) {
        List<Row> rows = new ArrayList<>();
        if (published == null) return rows;
        Map<String, String> blocked = protectedKeys == null ? Map.of() : protectedKeys;
        for (Published menu : published) {
            if (menu == null || menu.ref() == null || menu.server == null || menu.server.off()) continue;
            MenuKey.Chord personal = overrides == null ? null : overrides.get(menu.ref());
            MenuKey.Chord effective = personal != null ? personal : menu.server;
            String conflict = null;
            boolean fires = effective != null && !effective.off();
            if (fires && blocked.containsKey(effective.key()) && !effective.force()) {
                fires = false;
                conflict = blocked.get(effective.key());
            }
            rows.add(new Row(menu.ref(), menu.kind, menu.id, menu.title == null ? "" : menu.title, menu.server, personal, effective, fires, conflict));
        }
        return rows;
    }

    /** Sorted {@code kind:id} values, joined by {@code |}. An empty list is an empty string. */
    public static String hash(List<Published> published) {
        TreeSet<String> ids = new TreeSet<>();
        if (published != null) for (Published menu : published) if (menu != null && menu.ref() != null) ids.add(menu.ref());
        return String.join("|", ids);
    }

    /** Null when the list is empty or unchanged. The caller stores {@link Hint#hash} so the next join stays quiet. */
    public static Hint hint(String previous, List<Published> published) {
        if (published == null || published.isEmpty()) return null;
        String hash = hash(published);
        if (hash.isEmpty() || hash.equals(previous)) return null;
        Set<String> seen = previous == null || previous.isBlank() ? Set.of() : Set.of(previous.split("\\|", -1));
        boolean fresh = previous == null || previous.isBlank();
        List<Published> picked = new ArrayList<>();
        for (Published menu : published) {
            if (menu == null || menu.ref() == null) continue;
            if (!fresh && seen.contains(menu.ref())) continue;
            picked.add(menu);
        }
        if (!fresh && picked.isEmpty()) return null;
        int shown = Math.min(3, picked.size());
        return new Hint(fresh, List.copyOf(picked.subList(0, shown)), picked.size() - shown, hash);
    }

    /**
     * At most {@link Limits#MAX_PERSONAL_KEY_ROWS}. Rows for menus that are published now are kept.
     * Rows for anything else are dropped first, then the oldest sorted leftovers past the cap.
     */
    public static Map<String, MenuKey.Chord> prune(Map<String, MenuKey.Chord> overrides, Set<String> published) {
        Map<String, MenuKey.Chord> current = new LinkedHashMap<>();
        Map<String, MenuKey.Chord> stale = new LinkedHashMap<>();
        if (overrides != null) {
            List<String> keys = new ArrayList<>();
            for (String ref : overrides.keySet()) if (ref != null) keys.add(ref);
            keys.sort(String::compareTo);
            for (String ref : keys) {
                MenuKey.Chord chord = overrides.get(ref);
                if (MenuKey.kindOf(ref) == null || chord == null) continue;
                if (published != null && published.contains(ref)) current.put(ref, chord);
                else stale.put(ref, chord);
            }
        }
        Map<String, MenuKey.Chord> kept = new LinkedHashMap<>();
        for (var entry : current.entrySet()) {
            if (kept.size() >= Limits.MAX_PERSONAL_KEY_ROWS) break;
            kept.put(entry.getKey(), entry.getValue());
        }
        for (var entry : stale.entrySet()) {
            if (kept.size() >= Limits.MAX_PERSONAL_KEY_ROWS) break;
            kept.put(entry.getKey(), entry.getValue());
        }
        return kept;
    }
}
