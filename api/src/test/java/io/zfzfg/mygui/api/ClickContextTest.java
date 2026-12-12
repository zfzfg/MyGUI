package io.zfzfg.mygui.api;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The javadoc promises unmodifiable, never-null maps, so construction has to enforce it. */
class ClickContextTest {

    private static final UUID PLAYER = UUID.randomUUID();

    private static ClickContext context(Map<String, String> params, Map<String, String> row,
                                        Map<String, String> inputs, Map<String, String> args) {
        return new ClickContext(PLAYER, "g", "e", params, row, inputs, args);
    }

    @Test
    void clickContextRejectsNullMaps() {
        Map<String, String> empty = Map.of();
        assertThrows(NullPointerException.class, () -> context(null, empty, empty, empty));
        assertThrows(NullPointerException.class, () -> context(empty, null, empty, empty));
        assertThrows(NullPointerException.class, () -> context(empty, empty, null, empty));
        assertThrows(NullPointerException.class, () -> context(empty, empty, empty, null));
    }

    @Test
    void valueContextRejectsNullParams() {
        assertThrows(NullPointerException.class, () -> new ValueContext(PLAYER, null));
    }

    @Test
    void clickContextCopiesMapsAndLocksThem() {
        Map<String, String> params = new HashMap<>(Map.of("p", "1"));
        Map<String, String> row = new HashMap<>(Map.of("r", "2"));
        Map<String, String> inputs = new HashMap<>(Map.of("i", "3"));
        Map<String, String> args = new HashMap<>(Map.of("a", "4"));

        ClickContext click = context(params, row, inputs, args);
        params.put("p", "changed");
        row.clear();
        inputs.put("extra", "x");
        args.put("a", "changed");

        assertEquals(Map.of("p", "1"), click.params());
        assertEquals(Map.of("r", "2"), click.row());
        assertEquals(Map.of("i", "3"), click.inputs());
        assertEquals(Map.of("a", "4"), click.args());
        assertEquals("4", click.arg("a"));

        assertThrows(UnsupportedOperationException.class, () -> click.params().put("x", "y"));
        assertThrows(UnsupportedOperationException.class, () -> click.row().put("x", "y"));
        assertThrows(UnsupportedOperationException.class, () -> click.inputs().put("x", "y"));
        assertThrows(UnsupportedOperationException.class, () -> click.args().put("x", "y"));
    }

    @Test
    void valueContextCopiesParamsAndLocksThem() {
        Map<String, String> params = new HashMap<>(Map.of("p", "1"));

        ValueContext value = new ValueContext(PLAYER, params);
        params.put("p", "changed");

        assertEquals(Map.of("p", "1"), value.params());
        assertThrows(UnsupportedOperationException.class, () -> value.params().put("x", "y"));
    }
}
