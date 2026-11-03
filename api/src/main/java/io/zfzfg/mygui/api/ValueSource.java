package io.zfzfg.mygui.api;

import java.util.List;

/** Answers {@code {ext:<namespace>.<key>}}. Called on the main thread while a view is built, so it must be fast. */
public interface ValueSource {
    /** The value, or null to keep the placeholder visible. Must not reveal anything this player may not see. */
    String value(String key, ValueContext context);

    /** What the editor offers to insert. */
    default List<ValueInfo> catalog() {
        return List.of();
    }
}
