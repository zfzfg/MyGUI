package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.Theme;

import java.util.List;

/** Keyboard shortcuts of the editor. Closes on Esc or a click outside. */
public final class HelpPopup implements Popup {
    private static final List<String> ROWS = List.of("palette", "save", "undo", "copy", "style", "duplicate", "delete", "move",
            "cycle", "group", "bundle", "zoom", "pan", "aspect", "free", "grid", "preview");
    private static final int ROW = 12;

    private final int x, y, w, h;

    public HelpPopup(int screenW, int screenH) {
        w = Math.min(320, screenW - 8);
        h = Math.min(screenH - 8, 18 + ROWS.size() * ROW);
        x = (screenW - w) / 2;
        y = (screenH - h) / 2;
    }

    @Override
    public void render(Ui ui) {
        ui.g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        ui.g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {});
        ui.text(Tr.c("mygui.help.title"), x + 6, y + 5, Theme.TEXT);
        int keyW = w * 2 / 5;
        for (int i = 0; i < ROWS.size(); i++) {
            int ry = y + 17 + i * ROW;
            if (ry + ROW > y + h) break;
            ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i) + ".keys"), keyW - 8), x + 6, ry, Theme.ACCENT);
            ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i)), w - keyW - 10), x + keyW, ry, Theme.TEXT_MUTED);
        }
    }
}
