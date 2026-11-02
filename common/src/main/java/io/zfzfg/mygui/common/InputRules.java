package io.zfzfg.mygui.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;

import java.util.regex.Pattern;

/**
 * What a player may enter into a slider, toggle or text field. The client uses this to help while typing,
 * the server decides with the same code. Elements can come from hand-edited files, so nothing here assumes
 * the validator passed.
 */
public final class InputRules {
    public static final String TEXT = "text", INTEGER = "integer", PLAYER = "player";
    public static final int DEFAULT_MIN = 0, DEFAULT_MAX = 100;
    /** Commands parse numbers as int, so a larger bound could only produce failing commands. */
    public static final long MAX_BOUND = Integer.MAX_VALUE;
    public static final int MAX_NAME_LENGTH = 16;

    private static final int MAX_NUMBER_LENGTH = 11;
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]{1,10}");
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_]{1," + MAX_NAME_LENGTH + "}");

    /**
     * @param value the canonical value, built by this class and never the raw text; null on error
     * @param error a {@code mygui.error.*} key, or null when the value is fine
     * @param args  arguments for {@code error}
     */
    public record Result(String value, String error, Object... args) {
        static Result ok(String value) {
            return new Result(value, null);
        }

        static Result fail(String error, Object... args) {
            return new Result(null, error, args);
        }

        public boolean isOk() {
            return error == null;
        }
    }

    private InputRules() {}

    public static boolean isInput(Element e) {
        return e != null && (e.type == ElementType.SLIDER || e.type == ElementType.TOGGLE || e.type == ElementType.TEXT_INPUT);
    }

    /** Free text never reaches a command: only values with a strict format may. */
    public static boolean usableInCommand(Element e) {
        if (!isInput(e)) return false;
        if (e.type != ElementType.TEXT_INPUT) return true;
        String type = inputType(e);
        return INTEGER.equals(type) || PLAYER.equals(type);
    }

    /** Text is free form, so it is not kept per player. */
    public static boolean canPersist(Element e) {
        return isInput(e) && (e.type != ElementType.TEXT_INPUT || INTEGER.equals(inputType(e)));
    }

    public static boolean isKnownType(String type) {
        return type == null || TEXT.equals(type) || INTEGER.equals(type) || PLAYER.equals(type);
    }

    public static String inputType(Element e) {
        return e == null || e.inputType == null ? TEXT : e.inputType;
    }

    public static long min(Element e) {
        return bound(e == null ? null : e.min, DEFAULT_MIN);
    }

    public static long max(Element e) {
        return bound(e == null ? null : e.max, DEFAULT_MAX);
    }

    public static int step(Element e) {
        return e == null || e.step == null || e.step < 1 ? 1 : e.step;
    }

    private static long bound(Double value, long fallback) {
        if (value == null || value.isNaN()) return fallback;
        return Math.clamp(Math.round(value), -MAX_BOUND, MAX_BOUND);
    }

    /** The nearest value a slider can take: inside the range and a whole number of steps above {@code min}. */
    public static long snap(Element e, double raw) {
        long min = min(e), max = max(e);
        if (max <= min) return min;
        double value = Double.isNaN(raw) ? min : Math.clamp(raw, (double) min, (double) max);
        int step = step(e);
        long snapped = min + Math.round((value - min) / step) * step;
        // The last step can lie above max when the range is no multiple of the step
        return snapped > max ? snapped - step : snapped;
    }

    /** What a field holds before the player touched it. */
    public static String startValue(Element e) {
        if (e == null || e.type == null) return "";
        return switch (e.type) {
            case SLIDER -> String.valueOf(snap(e, e.value == null ? min(e) : e.value));
            case TOGGLE -> String.valueOf(Boolean.TRUE.equals(e.checked));
            default -> e.text == null ? "" : e.text;
        };
    }

    public static int maxLength(Element e) {
        return switch (inputType(e)) {
            case INTEGER -> MAX_NUMBER_LENGTH;
            case PLAYER -> MAX_NAME_LENGTH;
            default -> e == null || e.maxLength == null ? Limits.MAX_TEXT_LENGTH : Math.clamp(e.maxLength, 1, Limits.MAX_TEXT_LENGTH);
        };
    }

    /** Typing help only: false for a character the field's format can never contain. */
    public static boolean accepts(Element e, int codepoint) {
        return switch (inputType(e)) {
            case INTEGER -> isAsciiDigit(codepoint) || (codepoint == '-' && min(e) < 0);
            case PLAYER -> isAsciiDigit(codepoint) || codepoint == '_' || (codepoint >= 'a' && codepoint <= 'z') || (codepoint >= 'A' && codepoint <= 'Z');
            default -> true;
        };
    }

    private static boolean isAsciiDigit(int codepoint) {
        return codepoint >= '0' && codepoint <= '9';
    }

    /** Checks a value sent by a client against its element. */
    public static Result check(Element e, JsonElement raw) {
        if (!isInput(e)) return Result.fail("mygui.error.input_invalid");
        if (!(raw instanceof JsonPrimitive p) || !p.isString() || p.getAsString().isEmpty()) return Result.fail("mygui.error.input_missing");
        String value = p.getAsString();
        if (e.type == ElementType.TOGGLE)
            return "true".equals(value) || "false".equals(value) ? Result.ok(value) : Result.fail("mygui.error.input_invalid");
        if (e.type == ElementType.SLIDER) return number(e, value);
        return switch (inputType(e)) {
            case INTEGER -> number(e, value);
            case PLAYER -> NAME.matcher(value).matches() ? Result.ok(value) : Result.fail("mygui.error.input_player");
            case TEXT -> value.length() > maxLength(e) ? Result.fail("mygui.error.input_length", maxLength(e)) : Result.ok(Placeholders.clean(value));
            default -> Result.fail("mygui.error.input_invalid");
        };
    }

    private static Result number(Element e, String value) {
        if (!NUMBER.matcher(value).matches()) return Result.fail("mygui.error.input_number");
        long number = Long.parseLong(value);
        long min = min(e), max = max(e);
        if (number < min || number > max) return Result.fail("mygui.error.input_range", min, max);
        int step = step(e);
        if ((number - min) % step != 0) return Result.fail("mygui.error.input_step", step);
        return Result.ok(Long.toString(number));
    }
}
