package io.zfzfg.mygui.api;

import java.util.Map;

/** What happens after a handler ran. Null counts as {@link Ok}. */
public sealed interface ClickResult {
    record Ok() implements ClickResult {}

    record Toast(String text) implements ClickResult {}

    /** The action did not happen and the text says why. */
    record Error(String text) implements ClickResult {}

    /** Like {@link Error}, and it also marks a field the action read, so the player sees what to fix. */
    record FieldError(String elementId, String text) implements ClickResult {}

    record Close() implements ClickResult {}

    record Open(String guiId, Map<String, String> params) implements ClickResult {}

    static ClickResult ok() {
        return new Ok();
    }

    static ClickResult toast(String text) {
        return new Toast(text);
    }

    static ClickResult error(String text) {
        return new Error(text);
    }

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
