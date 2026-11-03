package io.zfzfg.mygui.client.core;

import java.util.function.ToIntFunction;

/** Text that has to end inside a width. The font's width comes from outside, so this needs no game. */
public final class TextFit {
    private static final String ELLIPSIS = "…";

    private TextFit() {}

    /** The line with an ellipsis behind as much of it as fits, for a text that goes on after this line. */
    public static String ellipsize(String line, ToIntFunction<String> width, int max) {
        String cut = line.stripTrailing();
        while (!cut.isEmpty() && width.applyAsInt(cut + ELLIPSIS) > max) cut = cut.substring(0, cut.offsetByCodePoints(cut.length(), -1)).stripTrailing();
        return cut + ELLIPSIS;
    }
}
