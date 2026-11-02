package io.zfzfg.mygui.client.core;

import java.util.List;

/**
 * One editor colour scheme. All colours are ARGB except {@code gridRgb}; {@link Theme} adds the grid alpha.
 * Presets are named after Minecraft materials. {@code ClientCoreTest} checks their text contrast.
 */
public record ThemePalette(
        String id,
        int bg, int surface, int surfaceRaised, int surfaceSunken, int line, int lineStrong,
        int text, int textMuted, int textDisabled,
        int accent, int accentBg, int accentBgHover, int accentLine,
        int guide, int error, int errorBg, int warning, int warningBg,
        int popupBg, int tooltipBg, int toastBg, int focus,
        int canvasBg, int gridRgb, int hoverOutline,
        int buttonHover, int dangerHover, int dangerLine, int dropHover) {

    public static final ThemePalette MIDNIGHT = new ThemePalette("midnight",
            0xF010151C, 0xFF1A222D, 0xFF273446, 0xFF111B26, 0xFF334254, 0xFF486077,
            0xFFEDF4FF, 0xFFAEBED1, 0xFF8394A8,
            0xFF7BE0A3, 0xFF28523D, 0xFF35704F, 0xFF437858,
            0xFFFF5FD2, 0xFFFF6B6B, 0xFF4A1F24, 0xFFFFC857, 0xF02E2A1A,
            0xF8111B26, 0xF0090D12, 0xF0111B26, 0xFFFFFFFF,
            0xFF0B1017, 0xFFFFFF, 0x80FFFFFF,
            0xFF324259, 0xFF6A2A31, 0xFF8A3A42, 0xFF243D34);

    /** Neutral grey, so the colours of the GUI being designed are not tinted by their surroundings. */
    public static final ThemePalette DEEPSLATE = new ThemePalette("deepslate",
            0xF017181A, 0xFF242526, 0xFF333436, 0xFF18191A, 0xFF3F4042, 0xFF5C5E60,
            0xFFF2F2F0, 0xFFBDBEBC, 0xFF98999A,
            0xFF8FD6A8, 0xFF2D5140, 0xFF3A6B53, 0xFF4B7A60,
            0xFFFF6FD8, 0xFFFF7B7B, 0xFF4A2224, 0xFFFFCF70, 0xF02C2A20,
            0xF818191A, 0xF00E0E0F, 0xF018191A, 0xFFFFFFFF,
            0xFF121213, 0xFFFFFF, 0x80FFFFFF,
            0xFF404144, 0xFF6A2C31, 0xFF8A3C42, 0xFF2A3D33);

    /** Warm and dark, with amber instead of green as accent. */
    public static final ThemePalette NETHER = new ThemePalette("nether",
            0xF01A1112, 0xFF2A1C1E, 0xFF3D292B, 0xFF1C1213, 0xFF4D3638, 0xFF70504F,
            0xFFFBEFE8, 0xFFD2BCB2, 0xFFAC968E,
            0xFFFFB866, 0xFF6B4116, 0xFF85531F, 0xFF96652C,
            0xFF6FE3FF, 0xFFFF7D73, 0xFF541F20, 0xFFFFD36B, 0xF0362A16,
            0xF81C1213, 0xF0110A0B, 0xF01C1213, 0xFFFFFFFF,
            0xFF130C0D, 0xFFE8D8, 0x80FFFFFF,
            0xFF4D3537, 0xFF732B2C, 0xFF943C3B, 0xFF4A3220);

    /** Light scheme. Accent fills stay light so the normal dark text remains readable on them. */
    public static final ThemePalette BIRCH = new ThemePalette("birch",
            0xF0D8D2C4, 0xFFEFEBE1, 0xFFFBF9F3, 0xFFE0DACC, 0xFFBDB6A6, 0xFF8C8678,
            0xFF23272C, 0xFF4F5359, 0xFF62666B,
            0xFF1F6E45, 0xFFBFE3CC, 0xFFA6D8B8, 0xFF1F6E45,
            0xFFC2189B, 0xFFB3261E, 0xFFF6D5D2, 0xFF7A4F00, 0xF0F3E8C4,
            0xF8F7F4EC, 0xF0FBF9F3, 0xF0F7F4EC, 0xFF000000,
            0xFFC9C3B4, 0x000000, 0x80000000,
            0xFFFFFFFF, 0xFFEFBFBA, 0xFFB3261E, 0xFFCFE6D6);

    /** Maximum legibility: black surfaces, white text, strong lines. */
    public static final ThemePalette CONTRAST = new ThemePalette("contrast",
            0xFF000000, 0xFF000000, 0xFF1C1C1C, 0xFF000000, 0xFF8A8A8A, 0xFFFFFFFF,
            0xFFFFFFFF, 0xFFE6E6E6, 0xFFBDBDBD,
            0xFF5CFFA0, 0xFF00522A, 0xFF006E38, 0xFF5CFFA0,
            0xFFFF7BE0, 0xFFFF8A8A, 0xFF5A0000, 0xFFFFD84D, 0xFF2E2600,
            0xFF000000, 0xFF000000, 0xFF000000, 0xFFFFFFFF,
            0xFF000000, 0xFFFFFF, 0xC0FFFFFF,
            0xFF333333, 0xFF7A0000, 0xFFFF8A8A, 0xFF004D28);

    public static final List<ThemePalette> PRESETS = List.of(MIDNIGHT, DEEPSLATE, NETHER, BIRCH, CONTRAST);

    public static ThemePalette byId(String id) {
        for (ThemePalette p : PRESETS) if (p.id.equals(id)) return p;
        return MIDNIGHT;
    }
}
