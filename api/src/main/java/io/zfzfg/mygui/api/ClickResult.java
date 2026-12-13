package io.zfzfg.mygui.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What happens after a handler ran. Null counts as {@link Ok}.
 * <p>
 * {@link Ok} or null, {@link Toast}, {@link Close} and a successful {@link Open} count as done, so the clicked button's {@code feedback} and {@code cooldown} also apply. {@code closeAfter} applies as well, except after a successful {@link Open} (it must not close the GUI just opened) and after {@link Close} (the GUI is already closed, so it adds nothing). An {@link Error}, a {@link FieldError}, bad {@link Open} params and a failed {@link Open} start neither feedback nor cooldown.
 */
public sealed interface ClickResult {
    record Ok() implements ClickResult {}

    /** Shows the text as a toast. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows nothing. The button's {@code feedback} and {@code cooldown} also apply. */
    record Toast(String text) implements ClickResult {}

    /** The action did not happen and the text says why. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows as empty. Starts neither feedback nor cooldown. */
    record Error(String text) implements ClickResult {}

    /** Like {@link Error}, and it also marks a field the action read, so the player sees what to fix. The text is handled like {@link Error}'s, and it starts neither feedback nor cooldown. The {@code elementId} must not be null or blank: a null id throws {@link NullPointerException} and a blank id throws {@link IllegalArgumentException} at construction. */
    record FieldError(String elementId, String text) implements ClickResult {
        public FieldError {
            Objects.requireNonNull(elementId, "elementId must not be null");
            if (elementId.isBlank()) {
                throw new IllegalArgumentException("elementId must not be blank");
            }
        }
    }

    /** Closes the GUI. The button's {@code feedback} and {@code cooldown} also apply; {@code closeAfter} adds nothing, because the GUI is already closed. */
    record Close() implements ClickResult {}

    /** Opens the GUI after its normal access check. On success the button's {@code feedback} and {@code cooldown} also apply, but {@code closeAfter} does not close the GUI just opened. Bad params and a failed open start neither. A null {@code params} map counts as empty. The map is copied and made unmodifiable at construction, so changing the caller's map afterwards does not change what opens. The {@code guiId} must not be null or blank: a null id throws {@link NullPointerException} and a blank id throws {@link IllegalArgumentException} at construction. */
    record Open(String guiId, Map<String, String> params) implements ClickResult {
        public Open {
            Objects.requireNonNull(guiId, "guiId must not be null");
            if (guiId.isBlank()) {
                throw new IllegalArgumentException("guiId must not be blank");
            }
            // LinkedHashMap, not Map.copyOf: null keys or values inside the map must reach the server, which rejects them as bad params.
            params = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
        }
    }

    static ClickResult ok() {
        return new Ok();
    }

    /** Shows {@code text} as a toast. The text is shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows nothing. The button's {@code feedback} and {@code cooldown} also apply. */
    static ClickResult toast(String text) {
        return new Toast(text);
    }

    /** The action did not happen and {@code text} says why. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows as empty. Starts neither feedback nor cooldown. */
    static ClickResult error(String text) {
        return new Error(text);
    }

    /** Like {@link #error(String)}, and it also marks {@code elementId} when the action read it. The text is handled like {@link #error(String)}'s, and it starts neither feedback nor cooldown. The {@code elementId} must not be null or blank: a null id throws {@link NullPointerException} and a blank id throws {@link IllegalArgumentException} at construction. */
    static ClickResult fieldError(String elementId, String text) {
        return new FieldError(elementId, text);
    }

    /** Closes the GUI. The button's {@code feedback} and {@code cooldown} also apply; {@code closeAfter} adds nothing, because the GUI is already closed. */
    static ClickResult close() {
        return new Close();
    }

    /** Opens the GUI after its normal access check. On success the button's {@code feedback} and {@code cooldown} also apply, but {@code closeAfter} does not close the GUI just opened. Bad params and a failed open start neither. A null {@code params} map counts as empty. The {@code guiId} must not be null or blank: a null id throws {@link NullPointerException} and a blank id throws {@link IllegalArgumentException} at construction. */
    static ClickResult open(String guiId, Map<String, String> params) {
        return new Open(guiId, params);
    }
}
