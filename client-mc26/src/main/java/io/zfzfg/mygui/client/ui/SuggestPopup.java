package io.zfzfg.mygui.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Command suggestions. Arrows move, Enter or Tab inserts, Esc closes. */
public final class SuggestPopup implements Popup {
    private static final int ROW = 13;
    private static final int MAX_ROWS = 8;

    private final int x, y, w;
    private final Runnable close;
    private final Consumer<String> pick;
    private List<String> options = List.of();
    private int cursor;
    private int scroll;

    public SuggestPopup(int x, int y, int w, Runnable close, Consumer<String> pick) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.close = close;
        this.pick = pick;
    }

    public void setOptions(List<String> options) {
        this.options = options == null ? List.of() : new ArrayList<>(options);
        cursor = 0;
        scroll = 0;
    }

    public boolean isEmpty() {
        return options.isEmpty();
    }

    @Override
    public void render(Ui ui) {
        int rows = Math.max(1, Math.min(MAX_ROWS, options.size()));
        int h = rows * ROW + 4;
        var g = ui.g;
        g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {});
        if (options.isEmpty()) {
            ui.text(Tr.s("mygui.editor.commands.empty"), x + 4, y + 4, Theme.TEXT_DISABLED);
            return;
        }
        for (int i = 0; i < rows; i++) {
            int idx = i + scroll;
            if (idx >= options.size()) break;
            int ry = y + 2 + i * ROW;
            if (idx == cursor || ui.hover(x + 1, ry, w - 2, ROW)) g.fill(x + 1, ry, x + w - 1, ry + ROW, Theme.SURFACE_RAISED);
            ui.text(ui.clip(options.get(idx), w - 10), x + 4, ry + 2, Theme.TEXT);
            int chosen = idx;
            ui.region(x + 1, ry, w - 2, ROW, e -> choose(chosen));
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

    @Override
    public boolean scrolled(double amount) {
        scroll = Math.max(0, Math.min(Math.max(0, options.size() - MAX_ROWS), scroll - (int) Math.signum(amount)));
        return true;
    }

    private void choose(int index) {
        if (index < 0 || index >= options.size()) return;
        String value = options.get(index);
        close.run();
        pick.accept(value);
    }

    private void reveal() {
        if (cursor < scroll) scroll = cursor;
        if (cursor >= scroll + MAX_ROWS) scroll = cursor - MAX_ROWS + 1;
    }
}
