package io.zfzfg.mygui.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Rows for a list scroll, for example online players, top statistics or a plugin's own objects. */
public interface DataSource {
    /** Matches {@code Ids.isValid}. A plugin's source starts with {@code <namespace>-}. */
    String name();

    /**
     * Rows for this player. Each row maps column to value. Returning {@code null} shows an empty list
     * (the list's {@code emptyText}, if set). Throwing instead also shows an empty list and logs a
     * warning naming this source, so a failing source does not break the GUI.
     */
    List<Map<String, String>> fetch(UUID player, int limit);

    /** Override this when rows depend on the open GUI's parameters. The same empty-list handling applies to its result. */
    default List<Map<String, String>> fetch(ValueContext context, int limit) {
        return fetch(context.player(), limit);
    }

    /**
     * Row keys this source fills. The editor offers them as {@code {row.<key>}}. The default is
     * {@code rank}, {@code name} and {@code value}. Returning {@code null} or throwing a
     * {@code RuntimeException} (or failing with a {@code LinkageError}) offers no row keys for this
     * source and logs a warning; other sources are unaffected. Invalid column names are dropped.
     */
    default List<String> columns() {
        return List.of("rank", "name", "value");
    }
}
