package io.zfzfg.mygui.api;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link ClickResult.Open} copies its params at construction, so a later change to the caller's map cannot change what opens, and rejects a null or blank {@code guiId} at construction. {@link ClickResult.FieldError} likewise rejects a null or blank {@code elementId}, while a well-formed id and a null text stay valid. */
class ClickResultTest {

    @Test
    void openCopiesParamsAndLocksThem() {
        Map<String, String> params = new HashMap<>(Map.of("crate", "alpha"));

        var open = (ClickResult.Open) ClickResult.open("demo-panel", params);
        params.put("crate", "changed");
        params.put("extra", "x");

        assertEquals(Map.of("crate", "alpha"), open.params());
        assertThrows(UnsupportedOperationException.class, () -> open.params().put("x", "y"));
    }

    @Test
    void openTreatsNullParamsAsEmpty() {
        var open = (ClickResult.Open) ClickResult.open("demo-panel", null);

        assertEquals(Map.of(), open.params());
        assertEquals(Map.of(), new ClickResult.Open("demo-panel", null).params());
        assertThrows(UnsupportedOperationException.class, () -> open.params().put("x", "y"));
    }

    @Test
    void openRejectsNullGuiId() {
        assertThrows(NullPointerException.class, () -> ClickResult.open(null, null));
        assertThrows(NullPointerException.class, () -> ClickResult.open(null, Map.of("crate", "alpha")));
        assertThrows(NullPointerException.class, () -> new ClickResult.Open(null, null));
        assertThrows(NullPointerException.class, () -> new ClickResult.Open(null, Map.of("crate", "alpha")));
    }

    @Test
    void openRejectsBlankGuiId() {
        assertThrows(IllegalArgumentException.class, () -> ClickResult.open("", null));
        assertThrows(IllegalArgumentException.class, () -> ClickResult.open("   ", null));
        assertThrows(IllegalArgumentException.class, () -> ClickResult.open("\t", Map.of("crate", "alpha")));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.Open("", null));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.Open("   ", null));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.Open("\t", Map.of("crate", "alpha")));
    }

    @Test
    void fieldErrorRejectsNullElementId() {
        assertThrows(NullPointerException.class, () -> ClickResult.fieldError(null, "Taken"));
        assertThrows(NullPointerException.class, () -> ClickResult.fieldError(null, null));
        assertThrows(NullPointerException.class, () -> new ClickResult.FieldError(null, "Taken"));
        assertThrows(NullPointerException.class, () -> new ClickResult.FieldError(null, null));
    }

    @Test
    void fieldErrorRejectsBlankElementId() {
        assertThrows(IllegalArgumentException.class, () -> ClickResult.fieldError("", "Taken"));
        assertThrows(IllegalArgumentException.class, () -> ClickResult.fieldError("   ", "Taken"));
        assertThrows(IllegalArgumentException.class, () -> ClickResult.fieldError("\t", null));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.FieldError("", "Taken"));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.FieldError("   ", null));
        assertThrows(IllegalArgumentException.class, () -> new ClickResult.FieldError("\t", "Taken"));
    }

    @Test
    void fieldErrorKeepsWellFormedIdAndNullText() {
        var failed = (ClickResult.FieldError) ClickResult.fieldError("name", null);
        assertEquals("name", failed.elementId());
        assertEquals(null, failed.text());

        var direct = new ClickResult.FieldError("elsewhere", "Taken");
        assertEquals("elsewhere", direct.elementId());
        assertEquals("Taken", direct.text());
    }

    @Test
    void openKeepsNullValuesForTheServerToReject() {
        Map<String, String> params = new HashMap<>();
        params.put("crate", null);

        var open = (ClickResult.Open) ClickResult.open("demo-panel", params);

        assertEquals(1, open.params().size());
        assertTrue(open.params().containsKey("crate"));
        assertEquals(null, open.params().get("crate"));
    }
}
