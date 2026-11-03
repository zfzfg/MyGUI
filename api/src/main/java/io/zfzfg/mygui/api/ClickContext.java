package io.zfzfg.mygui.api;

import java.util.Map;
import java.util.UUID;

/**
 * One click, all maps unmodifiable and never null.
 *
 * @param params set by the server when the GUI opened, a client can't change them
 * @param row    the clicked list row from the server's snapshot, empty outside lists
 * @param inputs values of the fields the action reads, checked against their rules. Free text is possible, treat it as untrusted.
 * @param args   the button's {@code args} with {@code {row.x}}, {@code {param.x}} and {@code {input.x}} filled in
 */
public record ClickContext(UUID player, String guiId, String elementId, Map<String, String> params,
                           Map<String, String> row, Map<String, String> inputs, Map<String, String> args) {}
