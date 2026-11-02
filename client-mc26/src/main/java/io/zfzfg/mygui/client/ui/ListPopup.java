package io.zfzfg.mygui.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Auswahlliste bzw. Kontextmenü. Schließt nach der Auswahl. */
public final class ListPopup implements Popup {
    public record Option(Component label, Runnable action, boolean selected, boolean danger, boolean enabled, Component tip) {
        public Option(Component label, Runnable action) {
            this(label, action, false, false, true, null);
        }

        public Option(Component label, Runnable action, boolean selected, boolean danger) {
            this(label, action, selected, danger, true, null);
        }
    }

    private static final int ROW = 13;
    private static final int MAX_ROWS = 10;
    private final List<Option> options;
    private final Component emptyText;
    private final Runnable close;
    private final int x, y, w, h;
    private int scroll;
    private int cursor;

    public ListPopup(int ax, int ay, int minW, int screenW, int screenH, List<Option> options, Component emptyText, Runnable close, Ui ui) {
        this.options = options;
        this.emptyText = emptyText;
        this.close = close;
        int width = minW;
        for (Option o : options) width = Math.max(width, ui.font.width(o.label) + 16);
        if (options.isEmpty() && emptyText != null) width = Math.max(width, Math.min(200, ui.font.width(emptyText) + 12));
        this.w = Math.min(width, 220);
        int rows = Math.max(1, Math.min(MAX_ROWS, options.size()));
        int emptyH = options.isEmpty() && emptyText != null ? ui.wrappedHeight(emptyText, w - 10) + 6 : rows * ROW + 4;
        this.h = emptyH;
        this.x = Math.max(2, Math.min(screenW - w - 2, ax));
        this.y = ay + h > screenH - 2 ? Math.max(2, ay - h - 14) : ay;
    }

    @Override
    public void render(Ui ui) {
        var g = ui.g;
        g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {});
        if (options.isEmpty()) {
            if (emptyText != null) ui.wrapped(emptyText, x + 5, y + 4, w - 10, Theme.TEXT_MUTED);
            return;
        }
        int visible = Math.min(MAX_ROWS, options.size());
        for (int i = 0; i < visible; i++) {
            int idx = i + scroll;
            if (idx >= options.size()) break;
            Option o = options.get(idx);
            int ry = y + 2 + i * ROW;
            boolean hov = ui.hover(x + 1, ry, w - 2, ROW);
            if (hov || idx == cursor) g.fill(x + 1, ry, x + w - 1, ry + ROW, Theme.SURFACE_RAISED);
            if (o.selected) g.fill(x + 1, ry, x + 3, ry + ROW, Theme.ACCENT);
            ui.text(ui.clip(o.label.getString(), w - 12), x + 7, ry + 3, !o.enabled ? Theme.TEXT_DISABLED : o.danger ? Theme.ERROR : Theme.TEXT);
            if (hov && o.tip != null) ui.tooltip(o.tip);
            if (o.enabled) ui.region(x + 1, ry, w - 2, ROW, e -> choose(idx));
        }
        if (options.size() > MAX_ROWS) {
            int barH = Math.max(8, h * MAX_ROWS / options.size());
            int barY = y + (h - barH) * scroll / Math.max(1, options.size() - MAX_ROWS);
            g.fill(x + w - 3, barY, x + w - 1, barY + barH, Theme.LINE_STRONG);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            close.run();
            return true;
        }
        if (options.isEmpty()) return false;
        if (event.isUp()) {
            cursor = Math.max(0, cursor - 1);
            reveal();
            return true;
        }
        if (event.isDown()) {
            cursor = Math.min(options.size() - 1, cursor + 1);
            reveal();
            return true;
        }
        if (event.isConfirmation() || event.key() == InputConstants.KEY_TAB) {
            choose(cursor);
            return true;
        }
        return false;
    }

    private void choose(int index) {
        if (index < 0 || index >= options.size()) return;
        Option option = options.get(index);
        if (!option.enabled) return;
        close.run();
        option.action.run();
    }

    private void reveal() {
        if (cursor < scroll) scroll = cursor;
        if (cursor >= scroll + MAX_ROWS) scroll = cursor - MAX_ROWS + 1;
    }

    @Override
    public boolean scrolled(double amount) {
        scroll = Math.max(0, Math.min(Math.max(0, options.size() - MAX_ROWS), scroll - (int) Math.signum(amount)));
        return true;
    }
}
