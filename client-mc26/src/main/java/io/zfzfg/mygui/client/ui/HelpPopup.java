package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.HelpLayout;
import io.zfzfg.mygui.client.core.Theme;

import java.util.List;

/**
 * Keyboard shortcuts of the editor. Closes on Esc or a click outside. At
 * scaled heights where one column does not fit under the height cap, the
 * rows spread over several columns (see {@link HelpLayout}) so that no
 * shortcut is cut off at the bottom.
 */
public final class HelpPopup implements Popup {
    private static final List<String> ROWS = List.of("palette", "save", "undo", "copy", "style", "duplicate", "delete", "move",
            "cycle", "group", "selectall", "bundle", "zoom", "wheelzoom", "pan", "aspect", "free", "grid", "preview");

    private final HelpLayout.Layout layout;

    public HelpPopup(int screenW, int screenH) {
        layout = HelpLayout.layout(screenW, screenH, ROWS.size());
    }

    @Override
    public void render(Ui ui) {
        int x = layout.x(), y = layout.y(), w = layout.w(), h = layout.h();
        ui.g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        ui.g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {});
        ui.text(Tr.c("mygui.help.title"), x + 6, y + 5, Theme.TEXT);
        if (layout.columns() == 1) {
            int keyW = layout.keyW();
            for (int i = 0; i < ROWS.size(); i++) {
                int ry = y + HelpLayout.ROWS_TOP + i * HelpLayout.ROW;
                if (ry + HelpLayout.ROW > y + h) break;
                ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i) + ".keys"), keyW - 8), x + 6, ry, Theme.ACCENT);
                ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i)), w - keyW - 10), x + keyW, ry, Theme.TEXT_MUTED);
            }
            return;
        }
        for (int col = 0; col < layout.columns(); col++) {
            int colX = x + col * layout.columnW();
            for (int row = 0; row < layout.rowsPerColumn(); row++) {
                int i = col * layout.rowsPerColumn() + row;
                if (i >= ROWS.size()) break;
                int ry = y + HelpLayout.ROWS_TOP + row * HelpLayout.ROW;
                if (ry + HelpLayout.ROW > y + h) continue;
                ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i) + ".keys"), layout.keyW() - 10), colX + 6, ry, Theme.ACCENT);
                ui.text(ui.clip(Tr.s("mygui.help." + ROWS.get(i)), layout.columnW() - layout.keyW() - 10), colX + layout.keyW(), ry, Theme.TEXT_MUTED);
            }
        }
    }
}
