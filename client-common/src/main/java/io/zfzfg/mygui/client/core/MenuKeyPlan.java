package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Which key a menu uses on this server. The server publishes the menu. A personal row wins,
 * "off" wins over that, and no row means the server key. A vanilla key the player has not forced does not fire.
 * When the server allows it, a personal row for a GUI without a server key is the player's own menu.
 */
public final class MenuKeyPlan {
    /** How long after a key press an opening GUI counts as opened by that key. */
    public static final long KEY_OPEN_WINDOW_MS = 5_000;

    /** One menu from {@code keys.sync}. {@code server} is the operator's key. */
    public record Published(String kind, String id, String title, MenuKey.Chord server) {
        public String ref() {
            return MenuKey.ref(kind, id);
        }
    }

    /**
     * The row the screen and the tick listener share. {@code personal} is null when the file has no row.
     * {@code own} rows were added by the player: {@code server} is null and {@code personal} is the key.
     */
    public record Row(String ref, String kind, String id, String title, MenuKey.Chord server, MenuKey.Chord personal,
                      MenuKey.Chord effective, boolean fires, String conflict, boolean own) {
        public boolean replaced() {
            return personal != null;
        }
    }

    /** A released GUI the player may open that has no server key, from the answer to {@code keys.list}. */
    public record Addable(String id, String title) {
        public String ref() {
            return MenuKey.ref(MenuKey.GUI, id);
        }
    }

    /**
     * What to tell the player once. {@code fresh} is the first hint for this set; otherwise only menus that were not
     * in the previous hash count. {@code shown} are rows that fire, with the key the player will really use, at most
     * three, then a count. {@code blocked}: there was something to tell, but none of those keys fires here.
     */
    public record Hint(boolean fresh, List<Row> shown, int more, String hash, boolean blocked) {}

    /** One tick's outcome: the held refs after it, and the row to fire now, if any. */
    public record Tick(Set<String> held, Row fire) {}

    private MenuKeyPlan() {}

    public static List<Row> merge(List<Published> published, Map<String, MenuKey.Chord> overrides, Map<String, String> protectedKeys) {
        return merge(published, overrides, protectedKeys, false, Map.of());
    }

    /**
     * @param ownAllowed the server allows menus the player adds ({@code playerBinds})
     * @param ownTitles  GUI id to title for those, as far as the client knows them. A missing title is empty.
     */
    public static List<Row> merge(List<Published> published, Map<String, MenuKey.Chord> overrides, Map<String, String> protectedKeys,
                                  boolean ownAllowed, Map<String, String> ownTitles) {
        List<Row> rows = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        if (published != null) {
            for (Published menu : published) {
                if (menu == null || menu.ref() == null || menu.server == null || menu.server.off()) continue;
                MenuKey.Chord personal = overrides == null ? null : overrides.get(menu.ref());
                MenuKey.Chord effective = personal != null ? personal : menu.server;
                String conflict = effective.force() ? null : vanilla(effective, protectedKeys);
                boolean fires = !effective.off() && conflict == null;
                rows.add(new Row(menu.ref(), menu.kind, menu.id, menu.title == null ? "" : menu.title, menu.server, personal, effective,
                        fires, conflict, false));
                listed.add(menu.ref());
            }
        }
        if (!ownAllowed || overrides == null) return rows;
        for (String ref : new TreeSet<>(nonNull(overrides.keySet()))) {
            MenuKey.Chord personal = overrides.get(ref);
            // Only a GUI can be added. An "off" row is a published menu's leftover, not a menu of the player's
            if (listed.contains(ref) || !MenuKey.GUI.equals(MenuKey.kindOf(ref)) || personal == null || personal.off()) continue;
            String id = MenuKey.idOf(ref);
            String conflict = personal.force() ? null : vanilla(personal, protectedKeys);
            String title = ownTitles == null ? null : ownTitles.get(id);
            rows.add(new Row(ref, MenuKey.GUI, id, title == null ? "" : title, null, personal, personal, conflict == null, conflict, true));
        }
        return rows;
    }

    /** The vanilla binding a chord would clash with, or null. Modifiers don't help: vanilla reads the key alone. */
    public static String vanilla(MenuKey.Chord chord, Map<String, String> protectedKeys) {
        if (chord == null || chord.off() || protectedKeys == null) return null;
        return protectedKeys.get(chord.key());
    }

    /** The other menu that already uses this chord, or null. A row that is off uses no key. */
    public static Row taken(List<Row> rows, String ref, MenuKey.Chord chord) {
        if (rows == null || chord == null || chord.off()) return null;
        for (Row row : rows) {
            if (row == null || row.ref().equals(ref)) continue;
            if (row.effective() != null && row.effective().sameBinding(chord)) return row;
        }
        return null;
    }

    /** GUIs the player could add: everything addable that has no row yet, by title and then id. */
    public static List<Addable> choices(List<Addable> addable, List<Row> rows) {
        Set<String> used = new HashSet<>();
        if (rows != null) for (Row row : rows) if (row != null) used.add(row.ref());
        List<Addable> out = new ArrayList<>();
        if (addable != null) {
            for (Addable gui : addable) if (gui != null && gui.ref() != null && !used.contains(gui.ref())) out.add(gui);
        }
        out.sort(Comparator.comparing((Addable gui) -> label(gui).toLowerCase(Locale.ROOT)).thenComparing(Addable::id));
        return out;
    }

    /** The title, or the id when the GUI has none. */
    public static String label(Addable gui) {
        return gui.title() == null || gui.title().isBlank() ? gui.id() : gui.title();
    }

    /**
     * Rows to keep first when the file is pruned: published menus, and while the server allows them,
     * the player's own menus. Everything else is a leftover of a menu that is gone.
     */
    public static Set<String> live(List<Published> published, Map<String, MenuKey.Chord> overrides, boolean ownAllowed) {
        Set<String> out = new LinkedHashSet<>();
        if (published != null) for (Published menu : published) if (menu != null && menu.ref() != null) out.add(menu.ref());
        if (ownAllowed && overrides != null) {
            for (var entry : overrides.entrySet()) {
                MenuKey.Chord chord = entry.getValue();
                if (MenuKey.GUI.equals(MenuKey.kindOf(entry.getKey())) && chord != null && !chord.off()) out.add(entry.getKey());
            }
        }
        return out;
    }

    /**
     * Whether a GUI that just opened gets the short "G closes" line: a key asked for exactly this menu
     * a moment ago, and this player has not seen the line for it on this server.
     */
    public static boolean closeHint(String pending, long pendingAt, long now, String openedRef, Collection<String> seen) {
        if (pending == null || openedRef == null || !pending.equals(openedRef)) return false;
        if (now < pendingAt || now - pendingAt > KEY_OPEN_WINDOW_MS) return false;
        return seen == null || !seen.contains(openedRef);
    }

    /** The seen list with {@code ref} last, without repeats and invalid refs, at most {@link Limits#MAX_SEEN_KEY_HINTS}; the oldest go first. */
    public static List<String> seen(Collection<String> seen, String ref) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (seen != null) for (String old : seen) if (MenuKey.kindOf(old) != null) out.add(old);
        if (MenuKey.kindOf(ref) != null) {
            out.remove(ref);
            out.add(ref);
        }
        List<String> list = new ArrayList<>(out);
        return List.copyOf(list.subList(Math.max(0, list.size() - Limits.MAX_SEEN_KEY_HINTS), list.size()));
    }

    /**
     * One menu-key tick over {@code rows}. A row stays held while its main key is down, whatever the
     * modifiers are now: tapping Shift while holding the menu key must not forget it, or releasing
     * Shift would fire it again. Only releasing the main key re-arms it. Firing needs the exact
     * modifiers, the main key down, and the row not already held; at most the first such row fires.
     * Rows bound to the fired chord count as held too, so one press fires only the first of them and
     * the others re-arm only when the main key is released. A row on a different chord still fires on a following tick.
     * With {@code firing} false (editor, GUI list, Designs) nothing fires, and held is only pruned:
     * the key that opened the screen stays held there, so its repeat does not count as a new press.
     * {@code held} is not changed; the caller takes {@link Tick#held} over.
     */
    public static Tick tick(List<Row> rows, Set<String> held, Predicate<String> mainKeyDown,
                            boolean shift, boolean ctrl, boolean alt, boolean firing) {
        Set<String> still = new LinkedHashSet<>();
        List<Row> down = new ArrayList<>();
        Row fire = null;
        if (rows != null) for (Row row : rows) {
            if (row == null || !row.fires() || row.effective() == null || row.effective().off()) continue;
            MenuKey.Chord chord = row.effective();
            if (mainKeyDown == null || !mainKeyDown.test(chord.key())) continue;
            still.add(row.ref());
            down.add(row);
            if (fire != null || !firing || (held != null && held.contains(row.ref()))) continue;
            if (chord.modifiers().contains("shift") != shift || chord.modifiers().contains("ctrl") != ctrl
                    || chord.modifiers().contains("alt") != alt) continue;
            fire = row;
        }
        Set<String> next = new LinkedHashSet<>();
        if (held != null) for (String ref : held) if (still.contains(ref)) next.add(ref);
        if (fire != null) {
            next.add(fire.ref());
            for (Row row : down) if (row.effective().sameBinding(fire.effective())) next.add(row.ref());
        }
        return new Tick(Collections.unmodifiableSet(next), fire);
    }

    /** Sorted {@code kind:id} values, joined by {@code |}. An empty list is an empty string. */
    public static String hash(List<Published> published) {
        TreeSet<String> ids = new TreeSet<>();
        if (published != null) for (Published menu : published) if (menu != null && menu.ref() != null) ids.add(menu.ref());
        return String.join("|", ids);
    }

    /**
     * Null when the list is empty or unchanged. The caller stores {@link Hint#hash} so the next join stays quiet.
     * {@code rows} is the merge for this player, so a personal key is named and a key that clashes is not.
     * {@code previous} comes from a file a person can edit, so repeats in it are fine.
     */
    public static Hint hint(String previous, List<Published> published, List<Row> rows) {
        if (published == null || published.isEmpty()) return null;
        String hash = hash(published);
        if (hash.isEmpty() || hash.equals(previous)) return null;
        boolean fresh = previous == null || previous.isBlank();
        Set<String> seen = fresh ? Set.of() : new HashSet<>(List.of(previous.split("\\|", -1)));
        Map<String, Row> byRef = new LinkedHashMap<>();
        if (rows != null) for (Row row : rows) if (row != null && !row.own()) byRef.put(row.ref(), row);
        List<Row> firing = new ArrayList<>();
        boolean any = false;
        for (Published menu : published) {
            if (menu == null || menu.ref() == null) continue;
            if (!fresh && seen.contains(menu.ref())) continue;
            any = true;
            Row row = byRef.get(menu.ref());
            if (row != null && row.fires()) firing.add(row);
        }
        if (!any) return null;
        int shown = Math.min(3, firing.size());
        return new Hint(fresh, List.copyOf(firing.subList(0, shown)), firing.size() - shown, hash, firing.isEmpty());
    }

    /**
     * At most {@link Limits#MAX_PERSONAL_KEY_ROWS}. Live rows stay first, in the order given: {@link #live} lists
     * published menus before the player's own. Rows for anything else are dropped first, sorted leftovers past the cap.
     */
    public static Map<String, MenuKey.Chord> prune(Map<String, MenuKey.Chord> overrides, Set<String> live) {
        Map<String, MenuKey.Chord> kept = new LinkedHashMap<>();
        if (overrides == null) return kept;
        if (live != null) {
            for (String ref : live) {
                if (kept.size() >= Limits.MAX_PERSONAL_KEY_ROWS) break;
                MenuKey.Chord chord = ref == null || MenuKey.kindOf(ref) == null ? null : overrides.get(ref);
                if (chord != null) kept.put(ref, chord);
            }
        }
        List<String> rest = new ArrayList<>();
        for (String ref : overrides.keySet()) if (ref != null && !kept.containsKey(ref)) rest.add(ref);
        rest.sort(String::compareTo);
        for (String ref : rest) {
            if (kept.size() >= Limits.MAX_PERSONAL_KEY_ROWS) break;
            MenuKey.Chord chord = overrides.get(ref);
            if (MenuKey.kindOf(ref) != null && chord != null) kept.put(ref, chord);
        }
        return kept;
    }

    /**
     * Whether a new personal row would push a live row out of the file. {@code ref} null asks for a menu not chosen yet.
     * A row that exists is only replaced, so it always fits.
     */
    public static boolean full(Map<String, MenuKey.Chord> overrides, Set<String> live, String ref) {
        if (overrides == null || live == null || (ref != null && overrides.containsKey(ref))) return false;
        int count = 0;
        for (String row : live) if (row != null && overrides.containsKey(row)) count++;
        return count >= Limits.MAX_PERSONAL_KEY_ROWS;
    }

    private static List<String> nonNull(Collection<String> refs) {
        List<String> out = new ArrayList<>();
        for (String ref : refs) if (ref != null) out.add(ref);
        return out;
    }
}
