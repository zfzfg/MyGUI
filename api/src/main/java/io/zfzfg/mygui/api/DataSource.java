package io.zfzfg.mygui.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rows for a list scroll, for example online players, top statistics or a plugin's own objects.
 *
 * <p>{@link #fetch(UUID, int)}, {@link #fetch(ValueContext, int)} and {@link #columns()} are called on the
 * server main thread, so they must be fast and must not block it.
 */
public interface DataSource {
    /** Matches {@code Ids.isValid}. A plugin's source starts with {@code <namespace>-}. */
    String name();

    /**
     * Rows for this player. Each row maps column to value. Returning {@code null} shows an empty list
     * (the list's {@code emptyText}, if set). Throwing a {@code RuntimeException}, failing with a
     * {@code LinkageError} or throwing a {@code StackOverflowError} instead also shows an empty list and
     * logs a warning naming this source, so a failing source does not break the GUI. Other {@code Error}s,
     * such as an {@code AssertionError}, are not caught and propagate. A {@code null} row is
     * skipped and the remaining rows shift up; entries with a {@code null} key or value are dropped
     * and the rest of the row is kept. Either way the GUI stays whole.
     */
    List<Map<String, String>> fetch(UUID player, int limit);

    /** Override this when rows depend on the open GUI's parameters. The same handling for a {@code null} result, a failure and bad rows applies to its result. */
    default List<Map<String, String>> fetch(ValueContext context, int limit) {
        return fetch(context.player(), limit);
    }

    /**
     * Row keys this source fills. The editor offers them as {@code {row.<key>}}. The default is
     * {@code rank}, {@code name} and {@code value}. Returning {@code null} or throwing a
     * {@code RuntimeException}, failing with a {@code LinkageError} or throwing a
     * {@code StackOverflowError} offers no row keys for this source and logs a warning; other sources
     * are unaffected. Invalid column names are dropped, and a
     * {@code null} entry is filtered out individually, like an invalid name, without a warning; the
     * remaining columns are still offered.
     */
    default List<String> columns() {
        return List.of("rank", "name", "value");
    }
}
