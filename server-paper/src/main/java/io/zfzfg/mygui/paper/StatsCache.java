package io.zfzfg.mygui.paper;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.FileReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * In-memory cache for vanilla player statistics (top kills, deaths, playtime, etc.).
 * Offline player stats are read asynchronously from disk once every minute to prevent main-thread lag.
 * Live values for online players are merged on read.
 */
public final class StatsCache {
    private final Logger logger;
    private final Map<String, List<Entry>> topByStat = new ConcurrentHashMap<>();

    public record Entry(UUID uuid, String name, long value) {}

    public StatsCache(Logger logger) {
        this.logger = logger;
    }

    /**
     * Returns the formatted top rows for the given statistic (e.g. "mob_kills", "deaths", "play_time", "jump").
     */
    public List<Map<String, String>> top(String stat, int limit) {
        String key = normalizeStatKey(stat);
        List<Entry> entries = new ArrayList<>(topByStat.getOrDefault(key, List.of()));

        // Merge/update live values for currently online players
        Statistic bukkitStat = toBukkitStatistic(key);
        if (bukkitStat != null) {
            Map<UUID, Long> onlineValues = new HashMap<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                try {
                    onlineValues.put(p.getUniqueId(), (long) p.getStatistic(bukkitStat));
                } catch (IllegalArgumentException ignored) {}
            }
            if (!onlineValues.isEmpty()) {
                Map<UUID, Entry> merged = new HashMap<>();
                for (Entry e : entries) merged.put(e.uuid(), e);
                for (var kv : onlineValues.entrySet()) {
                    Player p = Bukkit.getPlayer(kv.getKey());
                    String name = p != null ? p.getName() : kv.getKey().toString();
                    merged.put(kv.getKey(), new Entry(kv.getKey(), name, kv.getValue()));
                }
                entries = new ArrayList<>(merged.values());
            }
        }

        entries.sort((a, b) -> Long.compare(b.value(), a.value()));
        int count = Math.min(limit, entries.size());
        List<Map<String, String>> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Entry e = entries.get(i);
            Map<String, String> row = new HashMap<>();
            row.put("rank", String.valueOf(i + 1));
            row.put("name", e.name() != null ? e.name() : "Player");
            row.put("value", formatStatValue(key, e.value()));
            row.put("uuid", e.uuid().toString());
            rows.add(row);
        }
        return rows;
    }

    /**
     * Scans the world stats directory in the background.
     */
    public void refreshAsync() {
        File statsDir = findStatsDir();
        if (statsDir == null || !statsDir.isDirectory()) return;

        Map<String, List<Entry>> newTops = new HashMap<>();
        String[] monitored = {"mob_kills", "deaths", "play_time", "jump"};
        Map<String, List<Entry>> collectors = new HashMap<>();
        for (String m : monitored) collectors.put(m, new ArrayList<>());

        File[] files = statsDir.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) return;

        for (File f : files) {
            String fname = f.getName();
            String uuidStr = fname.substring(0, fname.length() - 5);
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException e) {
                continue;
            }

            try (var reader = new FileReader(f, StandardCharsets.UTF_8)) {
                JsonElement json = JsonParser.parseReader(reader);
                if (!json.isJsonObject()) continue;
                JsonObject stats = json.getAsJsonObject().getAsJsonObject("stats");
                if (stats == null) continue;
                JsonObject custom = stats.getAsJsonObject("minecraft:custom");
                if (custom == null) continue;

                OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                String name = op.getName() != null ? op.getName() : uuidStr.substring(0, 8);

                for (String stat : monitored) {
                    Long val = statValue(custom, "minecraft:" + stat);
                    if (val != null) collectors.get(stat).add(new Entry(uuid, name, val));
                }
            } catch (Exception e) {
                // One broken stats file must not hide the rest of the ranking
                logger.fine("Skipped stats file " + fname + ": " + e);
            }
        }

        for (String m : monitored) {
            List<Entry> list = collectors.get(m);
            list.sort((a, b) -> Long.compare(b.value(), a.value()));
            if (list.size() > 100) list = new ArrayList<>(list.subList(0, 100));
            newTops.put(m, Collections.unmodifiableList(list));
        }

        topByStat.putAll(newTops);
    }

    /**
     * Returns one statistic value, or null when that statistic must be skipped:
     * missing, not a JSON number, fractional, or outside the long range.
     * {@code getAsLong} would throw for strings, booleans and null, truncate
     * fractions, and wrap overflowing numbers, and its exception would abort
     * the remaining statistics of the same file.
     */
    static Long statValue(JsonObject custom, String fullKey) {
        if (!(custom.get(fullKey) instanceof JsonPrimitive p) || !p.isNumber()) return null;
        try {
            var number = new BigDecimal(p.getAsNumber().toString());
            if (number.stripTrailingZeros().scale() > 0) return null;
            return number.longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    private static String normalizeStatKey(String stat) {
        if (stat == null) return "";
        return stat.toLowerCase(java.util.Locale.ROOT).replace("minecraft:", "").trim();
    }

    private static Statistic toBukkitStatistic(String key) {
        return switch (key) {
            case "mob_kills" -> Statistic.MOB_KILLS;
            case "deaths" -> Statistic.DEATHS;
            case "play_time", "play_one_minute" -> Statistic.PLAY_ONE_MINUTE;
            case "jump" -> Statistic.JUMP;
            default -> null;
        };
    }

    private static String formatStatValue(String key, long value) {
        if ("play_time".equals(key) || "play_one_minute".equals(key)) {
            // Value is in ticks (20 ticks = 1 second)
            long hours = value / (20L * 3600L);
            return hours + "h";
        }
        return String.format(java.util.Locale.ROOT, "%,d", value);
    }

    private static File findStatsDir() {
        if (Bukkit.getWorlds().isEmpty()) return null;
        File worldFolder = Bukkit.getWorlds().get(0).getWorldFolder().getAbsoluteFile();
        // Since 26.1 stats live in <world>/players/stats, and the world folder may point to a dimension inside the world
        File dir = worldFolder;
        // world/dimensions/minecraft/overworld is the deepest known layout
        for (int up = 0; up <= 3 && dir != null; up++, dir = dir.getParentFile()) {
            File current = new File(dir, "players/stats");
            if (current.isDirectory()) return current;
            File legacy = new File(dir, "stats");
            if (legacy.isDirectory()) return legacy;
        }
        return null;
    }
}
