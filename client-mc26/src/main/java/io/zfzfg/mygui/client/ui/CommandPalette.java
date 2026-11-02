package io.zfzfg.mygui.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.CommandSearch;
import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Search over all editor commands (Ctrl+K). Typing filters, arrows move, Enter runs. */
public final class CommandPalette implements Popup {
    public record Entry(Component label, Runnable action) {}

    private static final int ROW = 13, MAX_ROWS = 10, MAX_QUERY = 40;

    private final List<Entry> all;
    private final Runnable close;
    private final int x, y, w;
    private List<Entry> shown;
    private String query = "";
    private int cursor, scroll;

    public CommandPalette(int screenW, int screenH, List<Entry> entries, Runnable close) {
        this.all = entries;
        this.shown = entries;
        this.close = close;
        this.w = Math.min(260, screenW - 8);
        this.x = (screenW - w) / 2;
        this.y = Math.max(4, screenH / 6);
    }

    @Override
    public void render(Ui ui) {
        var g = ui.g;
        int rows = Math.max(1, Math.min(MAX_ROWS, shown.size()));
        int h = 18 + rows * ROW + 2;
        g.fill(x, y, x + w, y + h, Theme.POPUP_BG);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.region(x, y, w, h, e -> {});
        boolean empty = query.isEmpty();
        ui.text(empty ? Tr.s("mygui.palette.hint") : ui.clip(query, w - 12) + "_", x + 5, y + 5, empty ? Theme.TEXT_DISABLED : Theme.TEXT);
        ui.separator(x + 1, y + 16, w - 2);
        if (shown.isEmpty()) {
            ui.text(Tr.c("mygui.palette.empty"), x + 5, y + 21, Theme.TEXT_MUTED);
            return;
        }
        for (int i = 0; i < MAX_ROWS && i + scroll < shown.size(); i++) {
            int index = i + scroll, ry = y + 18 + i * ROW;
            if (ui.hover(x + 1, ry, w - 2, ROW) || index == cursor) g.fill(x + 1, ry, x + w - 1, ry + ROW, Theme.SURFACE_RAISED);
            ui.text(ui.clip(shown.get(index).label().getString(), w - 12), x + 5, ry + 3, Theme.TEXT);
            ui.region(x + 1, ry, w - 2, ROW, e -> run(index));
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            close.run();
        } else if (event.isUp()) {
            cursor = Math.max(0, cursor - 1);
            reveal();
        } else if (event.isDown()) {
            cursor = Math.min(Math.max(0, shown.size() - 1), cursor + 1);
            reveal();
        } else if (event.isConfirmation()) {
            run(cursor);
        } else if (event.key() == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
            setQuery(query.substring(0, query.length() - 1));
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (event.isAllowedChatCharacter() && query.length() < MAX_QUERY) setQuery(query + event.codepointAsString());
        return true;
    }

    @Override
    public boolean scrolled(double amount) {
        scroll = Math.max(0, Math.min(Math.max(0, shown.size() - MAX_ROWS), scroll - (int) Math.signum(amount)));
        return true;
    }

    private void setQuery(String value) {
        query = value;
        cursor = scroll = 0;
        List<Entry> found = new ArrayList<>();
        for (Entry entry : all) if (CommandSearch.matches(query, entry.label().getString())) found.add(entry);
        shown = found;
    }

    private void reveal() {
        if (cursor < scroll) scroll = cursor;
        if (cursor >= scroll + MAX_ROWS) scroll = cursor - MAX_ROWS + 1;
    }

    private void run(int index) {
        if (index < 0 || index >= shown.size()) return;
        close.run();
        shown.get(index).action().run();
    }
}
