package io.zfzfg.mygui.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * One click, all maps unmodifiable and never null. A null {@code params}, {@code row}, {@code inputs} or {@code args} map throws {@link NullPointerException}.
 *
 * @param elementId    id of the clicked element: the element's id from the GUI file outside a list, and for a list-row
 *                     click the generated id of the row copy the player saw, not the row template's element id
 * @param params       set by the server when the GUI opened, a client can't change them; keys are the bare parameter names, without the {@code param.} prefix
 * @param row          the clicked list row from the server's snapshot, empty outside lists; keys are the bare column names, without the {@code row.} prefix
 * @param inputs       values of the fields the action reads, checked against their rules; keys are the bare element ids, without the {@code input.} prefix. Free text is possible, treat it as untrusted.
 * @param args         the button's {@code args} with {@code {row.x}}, {@code {param.x}} and {@code {input.x}} filled in; keys are the bare argument names
 */
public record ClickContext(UUID player, String guiId, String elementId, Map<String, String> params,
                           Map<String, String> row, Map<String, String> inputs, Map<String, String> args) {
    public ClickContext {
        params = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(params, "params")));
        row = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(row, "row")));
        inputs = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(inputs, "inputs")));
        args = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(args, "args")));
    }

    /** The button's value, or null. */
    public String arg(String name) {
        return args.get(name);
    }

    /**
     * For a value the GUI file has to set. A missing one is a mistake in the file: the click fails and the log names it.
     *
     * @throws IllegalArgumentException when the value is missing or empty
     */
    public String requireArg(String name) {
        String value = args.get(name);
        if (value == null || value.isEmpty()) throw new IllegalArgumentException("Argument " + name + " is missing on " + guiId + "/" + elementId);
        return value;
    }

    /** Empty when the value is missing or no whole number, values from a list row can be anything. */
    public OptionalInt intArg(String name) {
        String value = args.get(name);
        if (value == null) return OptionalInt.empty();
        try {
            return OptionalInt.of(Integer.parseInt(value.strip()));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }
}
