package io.zfzfg.mygui.api;

import java.util.List;

/** Answers {@code {ext:<namespace>.<key>}}. Called on the main thread while a view is built, so it must be fast. */
public interface ValueSource {
    /** The value, or null to keep the placeholder visible. Must not reveal anything this player may not see. */
    String value(String key, ValueContext context);

    /**
     * What the editor offers to insert. Each key is the bare key or the full form for this namespace,
     * {@code ext:<namespace>.<key>}; null entries, null keys, foreign namespaces and bad syntax are
     * silently left out. A null label falls back to the full key, and a null sample is omitted. Returning
     * {@code null} or throwing a {@code RuntimeException} (or failing with a {@code LinkageError}) offers
     * no values for this namespace and logs a warning; other namespaces are unaffected.
     */
    default List<ValueInfo> catalog() {
        return List.of();
    }
}
