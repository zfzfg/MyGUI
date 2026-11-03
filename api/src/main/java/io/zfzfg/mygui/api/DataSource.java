package io.zfzfg.mygui.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Rows for a list scroll, for example online players, top statistics or a plugin's own objects. */
public interface DataSource {
    /** Matches {@code Ids.isValid}. A plugin's source starts with {@code <namespace>-}. */
    String name();

    /** Rows for this player. Each row maps column to value. */
    List<Map<String, String>> fetch(UUID player, int limit);

    /** Override this when rows depend on the open GUI's parameters. */
    default List<Map<String, String>> fetch(ValueContext context, int limit) {
        return fetch(context.player(), limit);
    }

    /** Row keys this source fills. The editor offers them as {@code {row.<key>}}. */
    default List<String> columns() {
        return List.of("rank", "name", "value");
    }
}
