package io.zfzfg.mygui.client.core;

/**
 * Design tokens of the editor. Colours are ARGB and set at runtime through {@link #apply}; spacing sits on a
 * 4 px grid. The font is Minecraft's (9 px line height, integer scaling only).
 */
public final class Theme {
    // Surfaces
    public static int BG, SURFACE, SURFACE_RAISED, SURFACE_SUNKEN, LINE, LINE_STRONG;

    // Text
    public static int TEXT, TEXT_MUTED;
    /** Also used for hints, so it must stay readable at about 4.5:1 on SURFACE. */
    public static int TEXT_DISABLED;

    // Accent and status
    public static int ACCENT, ACCENT_BG, ACCENT_BG_HOVER, ACCENT_LINE, SELECTION, GUIDE, ERROR, ERROR_BG, WARNING, WARNING_BG;
    public static int POPUP_BG, TOOLTIP_BG, TOAST_BG, FOCUS;
    public static int BUTTON_HOVER, DANGER_HOVER, DANGER_LINE, DROP_HOVER, HOVER_OUTLINE;
    public static final int LIST_ROW_H = 16;

    // Canvas
    public static int CANVAS_BG, GRID, GRID_MAJOR;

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
    public static int LEFT_W = 112;
    public static int RIGHT_W = 140;
    public static final int HANDLE = 4;

    // Bewegung (ms) – nur für Toasts und Dialoge, nie für Tastatur-Aktionen
    public static final int TOAST_IN_MS = 150;
    public static final int TOAST_SHOW_MS = 3500;
    public static final int PRESS_MS = 120;

    private static final int[][] GRID_ALPHA = {{0x10, 0x1C}, {0x22, 0x3A}, {0x3C, 0x60}};

    static {
        reset();
    }

    private Theme() {}

    /** Back to the look used outside the editor, for example by the player view. */
    public static void reset() {
        apply(new EditorSettings());
    }

    public static void apply(EditorSettings settings) {
        ThemePalette p = settings.palette();
        BG = p.bg();
        SURFACE = p.surface();
        SURFACE_RAISED = p.surfaceRaised();
        SURFACE_SUNKEN = p.surfaceSunken();
        LINE = p.line();
        LINE_STRONG = p.lineStrong();
        TEXT = p.text();
        TEXT_MUTED = p.textMuted();
        TEXT_DISABLED = p.textDisabled();
        ACCENT = p.accent();
        ACCENT_BG = p.accentBg();
        ACCENT_BG_HOVER = p.accentBgHover();
        ACCENT_LINE = p.accentLine();
        SELECTION = p.accent();
        GUIDE = p.guide();
        ERROR = p.error();
        ERROR_BG = p.errorBg();
        WARNING = p.warning();
        WARNING_BG = p.warningBg();
        POPUP_BG = p.popupBg();
        TOOLTIP_BG = p.tooltipBg();
        TOAST_BG = p.toastBg();
        FOCUS = p.focus();
        BUTTON_HOVER = p.buttonHover();
        DANGER_HOVER = p.dangerHover();
        DANGER_LINE = p.dangerLine();
        DROP_HOVER = p.dropHover();
        HOVER_OUTLINE = p.hoverOutline();
        CANVAS_BG = settings.canvasColor != null ? settings.canvasColor : p.canvasBg();
        int[] alpha = GRID_ALPHA[settings.gridStrength];
        GRID = alpha[0] << 24 | p.gridRgb();
        GRID_MAJOR = alpha[1] << 24 | p.gridRgb();
        LEFT_W = settings.wideSidebars ? 140 : 112;
        RIGHT_W = settings.wideSidebars ? 180 : 140;
    }

    /** Strong ease-out (cubic-bezier(0.23, 1, 0.32, 1) angenähert): schnelle Rückmeldung, weiches Ende. */
    public static float easeOut(float t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (float) Math.pow(1 - t, 4);
    }
}
