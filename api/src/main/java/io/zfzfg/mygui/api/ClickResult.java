package io.zfzfg.mygui.api;

import java.util.Map;

/** What happens after a handler ran. Null counts as {@link Ok}. */
public sealed interface ClickResult {
    record Ok() implements ClickResult {}

    /** Shows the text as a toast. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows nothing. */
    record Toast(String text) implements ClickResult {}

    /** The action did not happen and the text says why. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows as empty. */
    record Error(String text) implements ClickResult {}

    /** Like {@link Error}, and it also marks a field the action read, so the player sees what to fix. The text is handled like {@link Error}'s. */
    record FieldError(String elementId, String text) implements ClickResult {}

    record Close() implements ClickResult {}

    record Open(String guiId, Map<String, String> params) implements ClickResult {}

    static ClickResult ok() {
        return new Ok();
    }

    /** Shows {@code text} as a toast. The text is shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows nothing. */
    static ClickResult toast(String text) {
        return new Toast(text);
    }

    /** The action did not happen and {@code text} says why. Shown untranslated, with formatting codes and control characters removed and cut at 256 characters; a null text shows as empty. */
    static ClickResult error(String text) {
        return new Error(text);
    }

    /** Like {@link #error(String)}, and it also marks {@code elementId} when the action read it. The text is handled like {@link #error(String)}'s. */
    static ClickResult fieldError(String elementId, String text) {
        return new FieldError(elementId, text);
    }

    static ClickResult close() {
        return new Close();
    }

    static ClickResult open(String guiId, Map<String, String> params) {
        return new Open(guiId, params);
    }
}
