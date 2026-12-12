package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Bestätigung mit klar benannten Knöpfen („Element löschen“ / „Behalten“ statt OK/Abbrechen).
 * Modal: Esc oder der zweite Knopf brechen ab.
 */
public final class ConfirmDialog implements Popup {
    private final Component title, body, confirm, cancel;
    private final boolean danger;
    private final Runnable onConfirm, close;

    public ConfirmDialog(Component title, Component body, Component confirm, Component cancel, boolean danger, Runnable onConfirm, Runnable close) {
        this.title = title;
        this.body = body;
        this.confirm = confirm;
        this.cancel = cancel;
        this.danger = danger;
        this.onConfirm = onConfirm;
        this.close = close;
    }

    @Override
    public void render(Ui ui) {
        var g = ui.g;
        int sw = g.guiWidth(), sh = g.guiHeight();
        g.fill(0, 0, sw, sh, 0x90000000);
        ui.region(0, 0, sw, sh, e -> {});
        int w = Math.min(240, sw - 20);
        int bodyH = ui.wrappedHeight(body, w - 16);
        int h = 14 + 12 + bodyH + 30;
        int x = (sw - w) / 2, y = (sh - h) / 2;
        g.fill(x, y, x + w, y + h, Theme.SURFACE);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.text(title, x + 8, y + 8, Theme.TEXT);
        ui.wrapped(body, x + 8, y + 22, w - 16, Theme.TEXT_MUTED);
        int bw = (w - 24) / 2, by = y + h - 22;
        ui.button(x + 8, by, bw, 16, cancel, Ui.Kind.NORMAL, true, null, close);
        ui.button(x + 16 + bw, by, bw, 16, confirm, danger ? Ui.Kind.DANGER : Ui.Kind.PRIMARY, true, null, () -> {
            close.run();
            onConfirm.run();
        });
    }

    // The screens swallow every key while a popup is open, so without this the buttons stay mouse-only.
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation()) {
            close.run();
            onConfirm.run();
            return true;
        }
        return false;
    }

    @Override
    public boolean modal() {
        return true;
    }
}
