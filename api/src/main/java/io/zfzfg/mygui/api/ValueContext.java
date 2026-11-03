package io.zfzfg.mygui.api;

import java.util.Map;
import java.util.UUID;

/** Who a value or list is for. {@code params} are the open GUI's parameters, never null. */
public record ValueContext(UUID player, Map<String, String> params) {}
