package io.zfzfg.mygui.paper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Only an integral JSON number in long range is a statistic value; anything else is skipped. */
class StatsCacheTest {

    private static final String KEY = "minecraft:deaths";

    private static Long value(String jsonValue) {
        JsonObject custom = JsonParser.parseString("{\"" + KEY + "\":" + jsonValue + "}").getAsJsonObject();
        return StatsCache.statValue(custom, KEY);
    }

    @Test
    void plainIntegersCount() {
        assertEquals(0L, value("0"));
        assertEquals(42L, value("42"));
        assertEquals(Long.MAX_VALUE, value("9223372036854775807"));
    }

    @Test
    void integralValuesKeepLoading() {
        // 2.0 has no fractional part, so it is integral and counts as before.
        assertEquals(2L, value("2.0"));
        assertEquals(1000L, value("1e3"));
    }

    @Test
    void stringsDoNotCount() {
        // getAsLong coerced "123" to 123 and threw for "abc"; neither is a JSON number.
        assertNull(value("\"123\""));
        assertNull(value("\"abc\""));
    }

    @Test
    void fractionalValuesDoNotCount() {
        // getAsLong truncated 1.9 to 1.
        assertNull(value("1.9"));
        assertNull(value("-1.9"));
    }

    @Test
    void booleansNullArraysAndObjectsDoNotCount() {
        assertNull(value("true"));
        assertNull(value("false"));
        assertNull(value("null"));
        assertNull(value("[]"));
        assertNull(value("{}"));
    }

    @Test
    void overflowingValuesDoNotCount() {
        // getAsLong wrapped these to a different long.
        assertNull(value("9223372036854775808"));
        assertNull(value("-9223372036854775809"));
        assertNull(value("99999999999999999999999999"));
    }

    @Test
    void missingValueDoesNotCount() {
        JsonObject custom = JsonParser.parseString("{}").getAsJsonObject();
        assertNull(StatsCache.statValue(custom, KEY));
    }
}
