package io.zfzfg.mygui.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Who a value or list is for. {@code params} are the open GUI's parameters, never null; a null {@code params} map throws {@link NullPointerException}; keys are the bare parameter names, without the {@code param.} prefix. {@code params} is an unmodifiable copy of the map passed in, so {@code put} on it throws {@link UnsupportedOperationException}. {@code player} may be null when the server resolves a GUI title without a viewer, for example in the console menu-key summary, so sources must tolerate a null player.
 */
public record ValueContext(UUID player, Map<String, String> params) {
    public ValueContext {
        params = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(params, "params")));
    }
}
