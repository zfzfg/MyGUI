package io.zfzfg.mygui.common;

import java.util.List;

/** Pixel design ids stored in a GUI. Lives in common so the server can validate them; the palettes are client-side. */
public final class Skins {
    /** Opts one element out of the GUI's design. */
    public static final String FLAT = "flat";
    public static final List<String> IDS = List.of(
            "vanilla", "deepslate", "stone", "oak", "parchment", "nether", "end", "prismarine",
            "blossom", "dusk", "lantern", "honey", "overgrown", "tide", "frost", "ink", "royal");

    private Skins() {}

    public static boolean isValid(String id) {
        return id != null && (FLAT.equals(id) || IDS.contains(id));
    }
}
