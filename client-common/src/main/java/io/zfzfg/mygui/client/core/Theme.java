package io.zfzfg.mygui.client.core;

/**
 * Design-Tokens des Editors. Alle Farben ARGB. Abstände auf einem 4-px-Raster,
 * Schrift ist die MC-Schrift (9 px Zeilenhöhe, nur ganzzahlig skalierbar).
 * Farbwelt angelehnt an das Item Texture Studio, damit beide Werkzeuge zusammenpassen.
 */
public final class Theme {
    // Flächen
    public static final int BG = 0xF010151C;
    public static final int SURFACE = 0xFF1A222D;
    public static final int SURFACE_RAISED = 0xFF273446;
    public static final int SURFACE_SUNKEN = 0xFF111B26;
    public static final int LINE = 0xFF334254;
    public static final int LINE_STRONG = 0xFF486077;

    // Text
    public static final int TEXT = 0xFFEDF4FF;
    public static final int TEXT_MUTED = 0xFFAEBED1;
    /** Für Hinweise genutzt, daher hell genug für ~4,5:1 auf SURFACE */
    public static final int TEXT_DISABLED = 0xFF8394A8;

    // Akzent und Status
    public static final int ACCENT = 0xFF7BE0A3;
    public static final int ACCENT_BG = 0xFF28523D;
    public static final int ACCENT_BG_HOVER = 0xFF35704F;
    public static final int ACCENT_LINE = 0xFF437858;
    public static final int SELECTION = 0xFF7BE0A3;
    public static final int GUIDE = 0xFFFF5FD2;
    public static final int ERROR = 0xFFFF6B6B;
    public static final int ERROR_BG = 0xFF4A1F24;
    public static final int WARNING = 0xFFFFC857;
    /** Popup and menu fill. Same colour the menus used before it was a token. */
    public static final int POPUP_BG = 0xF8111B26;
    public static final int LIST_ROW_H = 16;
    public static final int FOCUS = 0xFFFFFFFF;

    // Arbeitsfläche
    public static final int CANVAS_BG = 0xFF0B1017;
    public static final int GRID = 0x22FFFFFF;
    public static final int GRID_MAJOR = 0x3AFFFFFF;

    // Abstände (4-px-Raster)
    public static final int S1 = 4;
    public static final int S2 = 8;
    public static final int S3 = 12;
    public static final int S4 = 16;

    // Maße
    public static final int LINE_HEIGHT = 9;
    public static final int TOOLBAR_H = 22;
    public static final int ROW_H = 14;
    public static final int FIELD_H = 14;
    public static final int LEFT_W = 112;
    public static final int RIGHT_W = 140;
    public static final int HANDLE = 4;

    // Bewegung (ms) – nur für Toasts und Dialoge, nie für Tastatur-Aktionen
    public static final int TOAST_IN_MS = 150;
    public static final int TOAST_SHOW_MS = 3500;
    public static final int PRESS_MS = 120;

    private Theme() {}

    /** Strong ease-out (cubic-bezier(0.23, 1, 0.32, 1) angenähert): schnelle Rückmeldung, weiches Ende. */
    public static float easeOut(float t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (float) Math.pow(1 - t, 4);
    }
}
