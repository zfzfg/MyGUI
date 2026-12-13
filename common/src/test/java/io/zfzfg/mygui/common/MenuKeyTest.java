package io.zfzfg.mygui.common;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tokens become Minecraft key ids. The layout's character is not consulted. */
class MenuKeyTest {
    @Test
    void lettersFunctionKeysAndMouseButtonsParse() {
        MenuKey.Chord r = MenuKey.parse("r").chord();
        assertEquals("key.keyboard.r", r.key());
        assertEquals(List.of(), r.modifiers());
        assertEquals("R", r.label());

        MenuKey.Chord shifted = MenuKey.parse("shift+r").chord();
        assertEquals("key.keyboard.r", shifted.key());
        assertEquals(List.of("shift"), shifted.modifiers());
        assertEquals("Shift+R", shifted.label());

        MenuKey.Chord both = MenuKey.parse("alt+ctrl+g").chord();
        assertEquals(List.of("ctrl", "alt"), both.modifiers());
        assertEquals("Ctrl+Alt+G", both.label());

        assertEquals("key.keyboard.f6", MenuKey.parse("f6").chord().key());
        assertEquals("F6", MenuKey.parse("F6").chord().label());
        assertEquals("key.mouse.4", MenuKey.parse("mouse4").chord().key());
        assertEquals("Mouse4", MenuKey.parse("mouse.4").chord().label());
        assertEquals("key.mouse.middle", MenuKey.parse("middle").chord().key());
    }

    @Test
    void modifiersAloneReservedMouseAndUnknownTokensAreRejected() {
        assertEquals(MenuKey.Fault.MODIFIER_ONLY, MenuKey.parse("shift").fault());
        assertEquals(MenuKey.Fault.MODIFIER_ONLY, MenuKey.parse("ctrl+alt").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouse.left").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouse.right").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouse1").fault());
        assertEquals(MenuKey.Fault.NOT_A_KEY, MenuKey.parse("scroll").fault());
        assertEquals(MenuKey.Fault.NOT_A_KEY, MenuKey.parse("wheel").fault());
        assertEquals(MenuKey.Fault.DUPLICATE_MODIFIER, MenuKey.parse("shift+shift+r").fault());
        assertEquals(MenuKey.Fault.BAD_MODIFIER, MenuKey.parse("shift+ctrl+alt+super+r").fault());
        assertEquals(MenuKey.Fault.UNKNOWN, MenuKey.parse("ü").fault());
        assertEquals(MenuKey.Fault.UNKNOWN, MenuKey.parse("ä").fault());
        assertEquals(MenuKey.Fault.UNKNOWN, MenuKey.parse("ß").fault());
        assertEquals(MenuKey.Fault.UNKNOWN, MenuKey.parse("qq").fault());
        assertEquals(MenuKey.Fault.BLANK, MenuKey.parse(" ").fault());
        assertNull(MenuKey.chord("key.mouse.left", List.of(), false));
        assertNull(MenuKey.chord("key.keyboard.r", List.of("shift", "shift"), false));
        assertNull(MenuKey.chord("key.keyboard.escape", List.of(), false));
        assertNull(MenuKey.chord("key.keyboard.backspace", List.of(), false));
    }

    @Test
    void theSameChordIgnoresForceAndModifierOrder() {
        MenuKey.Chord a = MenuKey.parse("ctrl+shift+r").chord();
        MenuKey.Chord b = MenuKey.chord("key.keyboard.r", List.of("shift", "ctrl"), true);
        assertTrue(a.sameBinding(b));
        assertFalse(a.sameBinding(MenuKey.parse("r").chord()));
        assertEquals("gui:editor", MenuKey.ref("gui", "editor"));
        assertEquals("builtin:editor", MenuKey.ref("builtin", "editor"));
        assertNull(MenuKey.ref("builtin", "shop"));
        assertNull(MenuKey.ref("gui", "Editor"));
        assertEquals("gui", MenuKey.kindOf("gui:shop"));
        assertEquals("shop", MenuKey.idOf("gui:shop"));
    }

    @Test
    void storedJsonKeepsOffAndForce() {
        MenuKey.Chord off = MenuKey.fromJson(MenuKey.toJson(MenuKey.chord(null, List.of(), true)));
        assertTrue(off.off());
        assertFalse(off.force());
        MenuKey.Chord forced = MenuKey.fromJson(MenuKey.toJson(MenuKey.chord("key.keyboard.e", List.of(), true)));
        assertTrue(forced.force());
        assertEquals("key.keyboard.e", forced.key());
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.mouse.left\",\"modifiers\":[]}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[\"shift\",\"shift\"]}").getAsJsonObject()));
    }

    @Test
    void rejectedShapesAndTheFullKeyId() {
        assertFalse(MenuKey.parse(null).ok());
        assertEquals(MenuKey.Fault.BLANK, MenuKey.parse("shift+").fault());
        assertEquals(MenuKey.Fault.BAD_MODIFIER, MenuKey.parse("win+r").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouseleft").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouseright").fault());
        assertEquals(MenuKey.Fault.RESERVED_MOUSE, MenuKey.parse("mouse2").fault());
        assertEquals(MenuKey.Fault.NOT_A_KEY, MenuKey.parse("mouse.scroll").fault());
        assertEquals(MenuKey.Fault.NOT_A_KEY, MenuKey.parse("mousewheel").fault());
        assertEquals("key.keyboard.r", MenuKey.parse("key.keyboard.r").chord().key());
        assertEquals("Page Up", MenuKey.parse("page.up").chord().label());
        assertEquals("Middle", MenuKey.parse("mousemiddle").chord().label());
        assertEquals("Keypad 0", MenuKey.parse("keypad.0").chord().label());
        assertEquals("", MenuKey.chord(null, List.of(), false).label());
        assertFalse(MenuKey.parse("r").chord().off());
        assertFalse(MenuKey.parse("r").chord().sameBinding(null));
        assertFalse(MenuKey.chord(null, List.of(), false).sameBinding(MenuKey.parse("r").chord()));
        assertTrue(new MenuKey.Chord("key.keyboard.r", null, false).modifiers().isEmpty());

        assertNull(MenuKey.ref(null, "shop"));
        assertNull(MenuKey.ref("other", "shop"));
        assertEquals("builtin:look", MenuKey.ref("builtin", "look"));
        assertNull(MenuKey.kindOf(null));
        assertNull(MenuKey.kindOf("shop"));
        assertNull(MenuKey.kindOf(":shop"));
        assertNull(MenuKey.kindOf("builtin:nope"));
        assertNull(MenuKey.idOf("nope"));
        assertEquals("look", MenuKey.idOf("builtin:look"));
        assertFalse(MenuKey.allowedKey(null));
        assertFalse(MenuKey.allowedKey("key.keyboard.nope"));

        assertNull(MenuKey.chord(null, List.of("shift"), false));
        assertEquals(List.of(), MenuKey.chord("key.keyboard.r", null, false).modifiers());
        assertNull(MenuKey.chord("key.keyboard.r", List.of("shift", "ctrl", "alt", "shift"), false));
        assertNull(MenuKey.chord("key.keyboard.r", List.of("win"), false));
        assertFalse(MenuKey.chord("key.keyboard.r", List.of(), false).force());

        assertNull(MenuKey.fromJson(null));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":{\"a\":1}}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":{\"a\":1}}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[{\"a\":1}]}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[null]}").getAsJsonObject()));
        MenuKey.Chord plain = MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":null,\"force\":null}").getAsJsonObject());
        assertEquals(List.of(), plain.modifiers());
        assertFalse(plain.force());
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":{\"a\":true}}").getAsJsonObject()));
        assertFalse(MenuKey.toJson(MenuKey.parse("r").chord()).has("force"));
        assertTrue(MenuKey.toJson(MenuKey.chord(null, null, true)).get("key").isJsonNull());
    }

    @Test
    void wrongTypedForceKeyAndModifierValuesAreRejected() {
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":\"true\"}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":\"junk\"}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":1}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":0}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":[true]}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":null,\"force\":\"true\"}").getAsJsonObject()));
        assertTrue(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":true}").getAsJsonObject()).force());
        assertFalse(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"force\":false}").getAsJsonObject()).force());
        assertFalse(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\"}").getAsJsonObject()).force());
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":1}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":true}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[1]}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[true]}").getAsJsonObject()));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.r\",\"modifiers\":[\"shift\",1]}").getAsJsonObject()));
    }

    /** A name Minecraft doesn't know made {@code InputConstants.getKey} throw on every client tick. */
    @Test
    void onlyKeysMinecraftNamesAreAllowed() {
        assertTrue(MenuKey.parse("f24").ok());
        assertEquals(MenuKey.Fault.UNKNOWN, MenuKey.parse("f25").fault());
        assertFalse(MenuKey.allowedKey("key.keyboard.f25"));
        assertNull(MenuKey.fromJson(JsonParser.parseString("{\"key\":\"key.keyboard.f25\",\"modifiers\":[]}").getAsJsonObject()));
    }

    @Test
    void theClientNamesTheMainKeyAsItsLayoutShowsIt() {
        MenuKey.Chord z = MenuKey.parse("ctrl+z").chord();
        assertEquals("Ctrl+Y", z.label(key -> "key.keyboard.z".equals(key) ? "Y" : null), "the German key at the US Z position");
        assertEquals("Ctrl+Z", z.label(key -> null));
        assertEquals("Ctrl+Z", z.label(key -> " "));
        assertEquals("Ctrl+Z", z.label(null));
        assertEquals("", MenuKey.chord(null, List.of(), false).label(key -> "X"));
    }
}
