package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * A menu key the operator publishes and a player may move.
 * The token is a Minecraft key id ({@code key.keyboard.r}), not a character from the current layout.
 * Mouse left and mouse right are attack and use. The scroll wheel is not a key.
 */
public final class MenuKey {
    public static final String GUI = "gui";
    public static final String BUILTIN = "builtin";
    public static final String EDITOR = "editor";
    public static final String LOOK = "look";

    private static final String KEYBOARD = "key.keyboard.";
    private static final String MOUSE = "key.mouse.";
    private static final List<String> MODIFIER_ORDER = List.of("shift", "ctrl", "alt");

    /** Why a token or a stored chord was rejected. The message that names an example lives with the translations. */
    public enum Fault {
        BLANK, MODIFIER_ONLY, UNKNOWN, RESERVED_MOUSE, NOT_A_KEY, DUPLICATE_MODIFIER, BAD_MODIFIER
    }

    /**
     * {@code key} is null when the player turned the menu off.
     * Modifiers are a sorted unique subset of shift, ctrl and alt. {@code force} is only a personal choice:
     * the player kept a server key that clashes with a vanilla binding.
     */
    public record Chord(String key, List<String> modifiers, boolean force) {
        public Chord {
            modifiers = modifiers == null ? List.of() : List.copyOf(modifiers);
        }

        public boolean off() {
            return key == null;
        }

        /** Same physical chord. {@code force} does not count, and an off row matches nothing. */
        public boolean sameBinding(Chord other) {
            return other != null && key != null && key.equals(other.key) && modifiers.equals(other.modifiers);
        }

        /** Short label such as {@code Shift+R} or {@code Mouse4}, from the US key names. The server uses it; it doesn't know the player's layout. */
        public String label() {
            return label(null);
        }

        /**
         * Like {@link #label()}, with the main key named by {@code names}: the client passes the name the current
         * keyboard layout shows, so a German player sees the key printed on it. A null or blank name falls back.
         */
        public String label(UnaryOperator<String> names) {
            if (key == null) return "";
            StringBuilder out = new StringBuilder();
            if (modifiers.contains("shift")) out.append("Shift+");
            if (modifiers.contains("ctrl")) out.append("Ctrl+");
            if (modifiers.contains("alt")) out.append("Alt+");
            String shown = names == null ? null : names.apply(key);
            out.append(shown == null || shown.isBlank() ? shortName(key) : shown);
            return out.toString();
        }
    }

    /** A parsed token. Exactly one of {@code chord} and {@code fault} is set. */
    public record Parsed(Chord chord, Fault fault) {
        public boolean ok() {
            return chord != null;
        }
    }

    private static final Set<String> KEYS = new HashSet<>();
    private static final Map<String, String> TOKENS = new HashMap<>();

    /** Keyboard names Minecraft saves, without letters, digits, function keys, modifiers, escape or backspace. */
    private static final List<String> SUFFIXES = List.of(
            "space", "tab", "enter", "up", "down", "left", "right",
            "comma", "period", "minus", "equal", "slash", "backslash", "semicolon", "apostrophe", "grave.accent",
            "insert", "delete", "home", "end", "page.up", "page.down", "caps.lock", "pause", "print.screen",
            "num.lock", "scroll.lock", "left.bracket", "right.bracket",
            "keypad.0", "keypad.1", "keypad.2", "keypad.3", "keypad.4", "keypad.5", "keypad.6", "keypad.7", "keypad.8", "keypad.9",
            "keypad.add", "keypad.subtract", "keypad.multiply", "keypad.divide", "keypad.decimal", "keypad.enter", "keypad.equal");

    static {
        for (char c = 'a'; c <= 'z'; c++) addKeyboard(KEYBOARD + c);
        for (char c = '0'; c <= '9'; c++) addKeyboard(KEYBOARD + c);
        // Minecraft 26.3 names F1 to F24. A name it doesn't know makes InputConstants.getKey throw on the client.
        for (int f = 1; f <= 24; f++) addKeyboard(KEYBOARD + "f" + f);
        for (String suffix : SUFFIXES) addKeyboard(KEYBOARD + suffix);
        addMouse("middle");
        for (int button = 4; button <= 8; button++) addMouse(Integer.toString(button));
    }

    private MenuKey() {}

    /** {@code gui:shop}, {@code builtin:editor} or {@code builtin:look}. Null when the kind or the id is not one of those. */
    public static String ref(String kind, String id) {
        if (GUI.equals(kind) && Ids.isValid(id)) return GUI + ":" + id;
        if (BUILTIN.equals(kind) && (EDITOR.equals(id) || LOOK.equals(id))) return BUILTIN + ":" + id;
        return null;
    }

    public static String kindOf(String ref) {
        int colon = ref == null ? -1 : ref.indexOf(':');
        if (colon <= 0) return null;
        String kind = ref.substring(0, colon);
        String id = ref.substring(colon + 1);
        return ref(kind, id) == null ? null : kind;
    }

    public static String idOf(String ref) {
        return kindOf(ref) == null ? null : ref.substring(ref.indexOf(':') + 1);
    }

    public static boolean allowedKey(String key) {
        return key != null && KEYS.contains(key);
    }

    /**
     * A chord from a file or a packet. Null when the key, a modifier or a repeated modifier is not allowed.
     * A null key with no modifiers is the player's "off". {@code force} is kept only on a real key.
     */
    public static Chord chord(String key, List<String> modifiers, boolean force) {
        if (key == null) {
            if (modifiers != null && !modifiers.isEmpty()) return null;
            return new Chord(null, List.of(), false);
        }
        if (!allowedKey(key)) return null;
        List<String> mods = canonical(modifiers);
        if (mods == null) return null;
        return new Chord(key, mods, force);
    }

    /** {@code r}, {@code f6}, {@code mouse4}, {@code shift+r}, {@code ctrl+alt+g}. */
    public static Parsed parse(String token) {
        if (token == null || token.isBlank()) return new Parsed(null, Fault.BLANK);
        String[] parts = token.trim().toLowerCase(Locale.ROOT).split("\\+", -1);
        if (parts.length - 1 > Limits.MAX_KEY_MODIFIERS) return new Parsed(null, Fault.BAD_MODIFIER);
        List<String> mods = new ArrayList<>();
        for (int i = 0; i < parts.length - 1; i++) {
            String mod = parts[i];
            if (!MODIFIER_ORDER.contains(mod)) return new Parsed(null, Fault.BAD_MODIFIER);
            if (mods.contains(mod)) return new Parsed(null, Fault.DUPLICATE_MODIFIER);
            mods.add(mod);
        }
        String main = parts[parts.length - 1];
        if (main.isEmpty()) return new Parsed(null, Fault.BLANK);
        if (MODIFIER_ORDER.contains(main)) return new Parsed(null, Fault.MODIFIER_ONLY);
        Fault reserved = reserved(main);
        if (reserved != null) return new Parsed(null, reserved);
        String key = TOKENS.get(main);
        if (key == null && allowedKey(main)) key = main;
        if (key == null) return new Parsed(null, Fault.UNKNOWN);
        return new Parsed(new Chord(key, canonical(mods), false), null);
    }

    /** Stored chord. A null key is off. Invalid content returns null so the caller can leave the file alone. */
    public static Chord fromJson(JsonObject obj) {
        if (obj == null || !obj.has("key")) return null;
        JsonElement raw = obj.get("key");
        String key = null;
        if (raw != null && !raw.isJsonNull()) {
            if (!(raw instanceof JsonPrimitive p) || !p.isString()) return null;
            key = p.getAsString();
        }
        List<String> mods = new ArrayList<>();
        if (obj.has("modifiers") && !obj.get("modifiers").isJsonNull()) {
            if (!obj.get("modifiers").isJsonArray()) return null;
            for (JsonElement item : obj.getAsJsonArray("modifiers")) {
                if (!(item instanceof JsonPrimitive p) || !p.isString()) return null;
                mods.add(p.getAsString());
            }
        }
        // Gson reads "true" as true and 1 as false, so a wrong-typed force must be rejected, not coerced.
        boolean force = false;
        if (obj.has("force") && !obj.get("force").isJsonNull()) {
            if (!(obj.get("force") instanceof JsonPrimitive p) || !p.isBoolean()) return null;
            force = p.getAsBoolean();
        }
        return chord(key, mods, force);
    }

    public static JsonObject toJson(Chord chord) {
        JsonObject obj = new JsonObject();
        if (chord.key == null) obj.add("key", JsonNull.INSTANCE);
        else obj.addProperty("key", chord.key);
        JsonArray mods = new JsonArray();
        for (String mod : chord.modifiers) mods.add(mod);
        obj.add("modifiers", mods);
        if (chord.force) obj.addProperty("force", true);
        return obj;
    }

    private static Fault reserved(String token) {
        return switch (token) {
            case "mouse.left", "mouseleft", "mouse.right", "mouseright", "mouse1", "mouse2" -> Fault.RESERVED_MOUSE;
            case "scroll", "wheel", "mouse.scroll", "mousewheel" -> Fault.NOT_A_KEY;
            default -> null;
        };
    }

    /** Null when a modifier is unknown or repeated. Order is shift, ctrl, alt. */
    private static List<String> canonical(List<String> modifiers) {
        if (modifiers == null || modifiers.isEmpty()) return List.of();
        if (modifiers.size() > Limits.MAX_KEY_MODIFIERS) return null;
        List<String> out = new ArrayList<>();
        for (String name : MODIFIER_ORDER) {
            int count = 0;
            for (String mod : modifiers) if (name.equals(mod)) count++;
            if (count > 1) return null;
            if (count == 1) out.add(name);
        }
        if (out.size() != modifiers.size()) return null;
        return List.copyOf(out);
    }

    private static void addKeyboard(String id) {
        KEYS.add(id);
        String token = id.substring(KEYBOARD.length());
        TOKENS.put(token, id);
        String flat = token.replace(".", "");
        TOKENS.putIfAbsent(flat, id);
    }

    private static void addMouse(String name) {
        String id = MOUSE + name;
        KEYS.add(id);
        TOKENS.put("mouse" + name, id);
        TOKENS.put("mouse." + name, id);
        if ("middle".equals(name)) TOKENS.put("middle", id);
    }

    private static String shortName(String key) {
        if (key.startsWith(MOUSE)) {
            String rest = key.substring(MOUSE.length());
            if ("middle".equals(rest)) return "Middle";
            return "Mouse" + rest;
        }
        String rest = key.substring(KEYBOARD.length());
        if (rest.length() == 1) return rest.toUpperCase(Locale.ROOT);
        if (rest.startsWith("f") && rest.length() > 1 && rest.substring(1).chars().allMatch(Character::isDigit))
            return rest.toUpperCase(Locale.ROOT);
        String[] words = rest.split("\\.");
        StringBuilder out = new StringBuilder();
        for (String word : words) {
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }
}
