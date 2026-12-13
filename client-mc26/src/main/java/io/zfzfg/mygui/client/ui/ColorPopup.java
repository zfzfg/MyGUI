package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.ColorPopupLayout;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.common.Colors;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Farbwahl als Popup: Minecraft-Farbpalette in drei Helligkeiten, Transparent und „Standard“.
 * Wird im Editor und bei der Spieleranpassung genutzt.
 */
public final class ColorPopup implements Popup {
    /** Die 16 Farbstoff-Farben – vertraut für Minecraft-Spieler. */
    private static final int[] BASE = {
            0xF9FFFE, 0x9D9D97, 0x474F52, 0x1D1D21, 0xB02E26, 0xF9801D, 0xFED83D, 0x80C71F,
            0x5E7C16, 0x169C9C, 0x3AB3DA, 0x3C44AA, 0x8932B8, 0xC74EBD, 0xF38BAA, 0x835432};
    private static final int CELL = ColorPopupLayout.CELL;
    private static final int COLS = ColorPopupLayout.COLS;

    private final int x, y, w, h;
    private final List<String> paths;
    private String path;
    private int current;
    private final BiConsumer<String, Integer> onPick;
    private final Runnable onClose;
    private final boolean allowTransparent;
    /** Only in the editor. A player's palette stays the plain dye colours. */
    private final List<Integer> recent;

    public ColorPopup(int ax, int ay, int screenW, int screenH, List<String> paths, String path, int current,
                      BiConsumer<String, Integer> onPick, Runnable onClose) {
        this(ax, ay, screenW, screenH, paths, path, current, onPick, onClose, false);
    }

    public ColorPopup(int ax, int ay, int screenW, int screenH, List<String> paths, String path, int current,
                      BiConsumer<String, Integer> onPick, Runnable onClose, boolean allowTransparent) {
        this.paths = paths;
        this.path = path;
        this.current = current;
        this.onPick = onPick;
        this.onClose = onClose;
        this.allowTransparent = allowTransparent;
        this.w = ColorPopupLayout.WIDTH;
        this.recent = allowTransparent ? List.copyOf(EditorLook.settings().recentColors) : List.of();
        this.h = ColorPopupLayout.height(paths.size(), !recent.isEmpty(), allowTransparent);
        this.x = Math.max(2, Math.min(screenW - w - 2, ax));
        this.y = Math.max(2, Math.min(screenH - h - 2, ay));
    }

    @Override
    public void render(Ui ui) {
        var g = ui.g;
        g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {}); // Klicks im Popup nicht durchreichen
        int cy = y + 5;
        if (paths.size() > 1) {
            for (String p : paths) {
                boolean sel = p.equals(path);
                ui.button(x + 4, cy, w - 8, 11, Tr.c("mygui.prop." + p.substring(p.indexOf('.') + 1)), sel ? Ui.Kind.SELECTED : Ui.Kind.GHOST, true, null, () -> path = p);
                cy += 12;
            }
            cy += 2;
        } else {
            ui.text(Tr.c("mygui.prop." + path.substring(path.indexOf('.') + 1)), x + 5, cy, Theme.TEXT_MUTED);
            cy += 11;
        }
        // drei Helligkeitsstufen pro Grundfarbe
        float[] shades = {0f, 0.45f, -0.45f};
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < COLS; col++) {
                int base = BASE[(row % 2) * COLS + col];
                int argb = Colors.shade(0xFF000000 | base, shades[row / 2]);
                int cx = x + 5 + col * (CELL + 2), yy = cy + row * (CELL + 2);
                boolean hov = ui.hover(cx, yy, CELL, CELL);
                g.fill(cx, yy, cx + CELL, yy + CELL, argb);
                g.outline(cx - 1, yy - 1, CELL + 2, CELL + 2, argb == current ? Theme.FOCUS : hov ? Theme.ACCENT : 0x40000000);
                if (hov) ui.tooltip(net.minecraft.network.chat.Component.literal(Colors.format(argb)));
                ui.region(cx, yy, CELL, CELL, e -> pick(argb));
            }
        }
        int by = cy + 6 * (CELL + 2) + 3;
        if (!recent.isEmpty()) {
            for (int i = 0; i < recent.size(); i++) {
                int color = recent.get(i), cx = x + 5 + i * (CELL + 2);
                ui.swatch(cx, by, CELL, CELL, color);
                if (ui.hover(cx, by, CELL, CELL)) ui.tooltip(Tr.c("mygui.color.recent", Colors.format(color)));
                ui.region(cx, by, CELL, CELL, e -> pick(color));
            }
            by += CELL + 4;
        }
        // Stacked at full width when both buttons show, so neither label clips (ColorPopupLayout)
        if (allowTransparent) {
            var tp = ColorPopupLayout.transparentButton();
            ui.button(x + tp.x(), by + tp.y(), tp.w(), tp.h(), Tr.c("mygui.color.transparent"), Ui.Kind.NORMAL, true, null, () -> pick(0x00000000));
        } else {
            ui.swatch(x + ColorPopupLayout.SIDE, by + 1, ColorPopupLayout.SWATCH, ColorPopupLayout.SWATCH, current);
        }
        var dp = ColorPopupLayout.defaultButton(allowTransparent);
        ui.button(x + dp.x(), by + dp.y(), dp.w(), dp.h(), Tr.c("mygui.color.default"), Ui.Kind.NORMAL, true, Tr.c("mygui.color.default.tip"), () -> {
            onPick.accept(path, null);
            onClose.run();
        });
    }

    private void pick(int argb) {
        current = argb;
        if (allowTransparent) {
            EditorLook.settings().addRecentColor(argb);
            EditorLook.save();
        }
        onPick.accept(path, argb);
    }
}
