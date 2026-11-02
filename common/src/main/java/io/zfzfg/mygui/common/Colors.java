package io.zfzfg.mygui.common;

import java.util.regex.Pattern;

/** Farben werden als {@code #AARRGGBB} gespeichert; {@code #RRGGBB} wird als deckend gelesen. */
public final class Colors {
    private static final Pattern HEX = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

    private Colors() {}

    public static boolean isValid(String s) {
        return s != null && HEX.matcher(s).matches();
    }

    public static int parse(String s, int fallback) {
        if (!isValid(s)) return fallback;
        long v = Long.parseLong(s.substring(1), 16);
        return s.length() == 7 ? (int) (0xFF000000L | v) : (int) v;
    }

    public static String format(int argb) {
        return String.format("#%08X", argb);
    }

    /** Hellt (amount > 0) oder dunkelt (amount < 0) eine Farbe ab, Alpha bleibt. */
    public static int shade(int argb, float amount) {
        int a = argb >>> 24, r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        if (amount >= 0) {
            r += (int) ((255 - r) * amount);
            g += (int) ((255 - g) * amount);
            b += (int) ((255 - b) * amount);
        } else {
            r = (int) (r * (1 + amount));
            g = (int) (g * (1 + amount));
            b = (int) (b * (1 + amount));
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
