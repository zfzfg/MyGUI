package io.zfzfg.mygui.client.core;

import java.util.Locale;

/** Search for the command palette and the layer filter: every word of the query must appear in the text. */
public final class CommandSearch {
    private CommandSearch() {}

    public static boolean matches(String query, String text) {
        if (query == null || query.isBlank()) return true;
        String haystack = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String word : query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
            if (!haystack.contains(word)) return false;
        return true;
    }
}
