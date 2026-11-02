package io.zfzfg.mygui.server;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dynamic list data source for scroll elements (e.g. online players, top statistics, custom plugin lists).
 * Fully platform-independent and unit-testable.
 */
public interface DataSource {
    /** Identifier matching Ids.isValid, e.g. "online_players", "top_kills". */
    String name();

    /**
     * Returns list rows for the given player.
     * Each row is a map with keys such as "rank", "name", "value", etc.
     */
    List<Map<String, String>> fetch(UUID player, int limit);

    /** Row keys this source fills. The editor offers them as {@code {row.<key>}}. */
    default List<String> columns() {
        return List.of("rank", "name", "value");
    }
}
