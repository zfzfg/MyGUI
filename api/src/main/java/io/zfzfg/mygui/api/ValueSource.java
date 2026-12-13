package io.zfzfg.mygui.api;

import java.util.List;

/** Answers {@code {ext:<namespace>.<key>}}. Called on the main thread while a view is built, so it must be fast. */
public interface ValueSource {
    /**
     * The value for the bare {@code key}, or null to keep the placeholder visible. The key is the bare key
     * without the {@code ext:<namespace>.} prefix, so the full placeholder is {@code {ext:<namespace>.<key>}}.
     * {@code context.player()} may be null when the server resolves a GUI title without a viewer, for example
     * in the console menu-key summary, so the source must tolerate a null player.
     * Must not reveal anything this player may not see.
     * Throwing a {@code RuntimeException}, failing with a {@code LinkageError} or throwing a
     * {@code StackOverflowError} keeps the placeholder visible and is logged at most once a minute.
     * Other {@code Error}s, such as an {@code AssertionError}, are not caught and propagate.
     */
    String value(String key, ValueContext context);

    /**
     * What the editor offers to insert. Each key is the bare key or the full form for this namespace,
     * {@code ext:<namespace>.<key>}; null entries, null keys, foreign namespaces and bad syntax are
     * silently left out. A null label falls back to the full key, and a null sample is omitted. Returning
     * {@code null} or throwing a {@code RuntimeException}, failing with a {@code LinkageError} or throwing
     * a {@code StackOverflowError} offers no values for this namespace and logs a warning; other
     * namespaces are unaffected.
     */
    default List<ValueInfo> catalog() {
        return List.of();
    }
}
