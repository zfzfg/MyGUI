package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.DialogFit;
import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Confirmation with clearly named buttons ("Delete element" / "Keep" instead of OK/Cancel).
 * Modal: Esc or the second button cancels. A long body is capped to the screen height, so the
 * buttons always stay on screen and clickable; the body shows an ellipsis where it is cut.
 * The dialog widens for long button labels and stacks the buttons when even the widest dialog
 * on a narrow screen cannot hold them side by side, so no label is clipped (see DialogFit).
 */
public final class ConfirmDialog implements Popup {
    private final Component title, body, confirm, cancel;
    private final boolean danger;
    private final Runnable onConfirm, close;
    private final boolean closeBeforeConfirm;

    public ConfirmDialog(Component title, Component body, Component confirm, Component cancel, boolean danger, Runnable onConfirm, Runnable close) {
        this(title, body, confirm, cancel, danger, onConfirm, close, true);
    }

    /**
     * @param closeBeforeConfirm whether confirming runs the cancel action first (the usual case:
     *                           {@code close} only clears the popup and {@code onConfirm} relies on it).
     *                           Pass false when the cancel action must not run on confirm and
     *                           {@code onConfirm} clears the popup itself before its action, so an
     *                           action that opens a follow-up dialog is not undone by the close step.
     */
    public ConfirmDialog(Component title, Component body, Component confirm, Component cancel, boolean danger, Runnable onConfirm, Runnable close, boolean closeBeforeConfirm) {
        this.title = title;
        this.body = body;
        this.confirm = confirm;
        this.cancel = cancel;
        this.danger = danger;
        this.onConfirm = onConfirm;
        this.close = close;
        this.closeBeforeConfirm = closeBeforeConfirm;
    }

    /** Runs the confirm path: the cancel action first only where the dialog asks for it. */
    private void confirmNow() {
        if (closeBeforeConfirm) close.run();
        onConfirm.run();
    }

    @Override
    public void render(Ui ui) {
        var g = ui.g;
        int sw = g.guiWidth(), sh = g.guiHeight();
        g.fill(0, 0, sw, sh, 0x90000000);
        ui.region(0, 0, sw, sh, e -> {});
        DialogFit.Layout layout = DialogFit.layout(ui.font.width(confirm), ui.font.width(cancel), sw);
        int w = layout.width();
        int bodyH = ui.wrappedHeight(body, w - 16);
        int h = DialogFit.height(bodyH, sh, layout.stacked());
        int x = (sw - w) / 2, y = (sh - h) / 2;
        g.fill(x, y, x + w, y + h, Theme.SURFACE);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
        ui.text(title, x + 8, y + 8, Theme.TEXT);
        List<FormattedCharSequence> lines = ui.font.split(body, w - 16);
        int maxLines = DialogFit.visibleBodyHeight(bodyH, sh, layout.stacked()) / 10;
        boolean clipped = lines.size() > maxLines;
        for (int i = 0; i < Math.min(lines.size(), maxLines); i++) {
            if (clipped && i == maxLines - 1) ui.text("…", x + 8, y + 22 + i * 10, Theme.TEXT_MUTED);
            else g.text(ui.font, lines.get(i), x + 8, y + 22 + i * 10, Theme.TEXT_MUTED, false);
        }
        int bw = layout.buttonWidth(), by = y + h - 22;
        if (layout.stacked()) {
            ui.button(x + 8, by - DialogFit.BUTTON_STEP, bw, 16, cancel, Ui.Kind.NORMAL, true, null, close);
            ui.button(x + 8, by, bw, 16, confirm, danger ? Ui.Kind.DANGER : Ui.Kind.PRIMARY, true, null, this::confirmNow);
        } else {
            ui.button(x + 8, by, bw, 16, cancel, Ui.Kind.NORMAL, true, null, close);
            ui.button(x + 16 + bw, by, bw, 16, confirm, danger ? Ui.Kind.DANGER : Ui.Kind.PRIMARY, true, null, this::confirmNow);
        }
    }

    // The screens swallow every key while a popup is open, so without this the buttons stay mouse-only.
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation()) {
            confirmNow();
            return true;
        }
        return false;
    }

    @Override
    public boolean modal() {
        return true;
    }
}
