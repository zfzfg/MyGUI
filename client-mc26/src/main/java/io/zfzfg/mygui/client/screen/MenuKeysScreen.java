package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.MenuKeyPlan;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;

/**
 * Personal keys, and a second page for operators. Not the editor: a player without creator rights can open it.
 * PauseScreen builds its buttons in a private grid, so this screen is reached from the controls menu and /mygui keys.
 */
public final class MenuKeysScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private static final int ROW = 46;
    private final Ui ui = new Ui();
    private final List<Released> released = new ArrayList<>();
    private boolean serverPage;
    private int scroll;
    private String captureRef;
    private String captureKind;
    private String captureId;

    public MenuKeysScreen() {
        super(Tr.c("mygui.keys.title"));
    }

    @Override
    protected void init() {
        EditorLook.enter(this);
        ClientSession.request(Protocol.KEYS_LIST, new JsonObject());
        if (ClientSession.canManage()) ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onEnvelope(Envelope env) {
        if (!Protocol.EDITOR_LIST_RESULT.equals(env.type())) return;
        released.clear();
        JsonArray guis = env.arr("guis");
        for (JsonElement item : guis) {
            if (!item.isJsonObject()) continue;
            JsonObject row = item.getAsJsonObject();
            if (!row.has("released")) continue;
            String id = row.has("id") && row.get("id").isJsonPrimitive() ? row.get("id").getAsString() : "";
            if (MenuKey.ref(MenuKey.GUI, id) == null) continue;
            String title = row.has("title") && row.get("title").isJsonPrimitive() ? row.get("title").getAsString() : id;
            released.add(new Released(id, title.isBlank() ? id : title));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        ui.begin(g, mouseX, mouseY);
        int x = Math.max(8, width / 2 - 170);
        int w = Math.min(340, width - 16);
        ui.text(Tr.c("mygui.keys.title"), x, 8, io.zfzfg.mygui.client.core.Theme.TEXT);
        if (ClientSession.canManage()) {
            ui.button(x, 22, w / 2 - 2, 14, Tr.c("mygui.keys.your_page"), serverPage ? Ui.Kind.GHOST : Ui.Kind.SELECTED, true, null,
                    () -> serverPage = false);
            ui.button(x + w / 2 + 2, 22, w / 2 - 2, 14, Tr.c("mygui.keys.server_page"), serverPage ? Ui.Kind.SELECTED : Ui.Kind.GHOST, true, null,
                    () -> serverPage = true);
        }
        int top = ClientSession.canManage() ? 42 : 24;
        if (captureRef != null) ui.text(Tr.c("mygui.keys.press"), x, top, io.zfzfg.mygui.client.core.Theme.ACCENT);
        int y = top + (captureRef == null ? 0 : 14) - scroll;
        int content = serverPage ? serverRows(x, y, w) : playerRows(x, y, w);
        if (content == 0) ui.text(Tr.c("mygui.keys.empty"), x, top + 16, io.zfzfg.mygui.client.core.Theme.TEXT_MUTED);
        ui.end();
        Toasts.render(g);
    }

    private int playerRows(int x, int y, int w) {
        List<MenuKeyPlan.Row> rows = MenuKeyClient.rows();
        for (MenuKeyPlan.Row row : rows) {
            if (y + ROW < 36 || y > height) {
                y += ROW;
                continue;
            }
            drawRow(x, y, w, name(row), row.server().label(), yours(row), row);
            y += ROW;
        }
        return rows.size();
    }

    private int serverRows(int x, int y, int w) {
        List<Target> targets = targets();
        for (Target target : targets) {
            if (y + ROW >= 36 && y <= height) {
                String key = serverKey(target.kind, target.id);
                ui.text(ui.clip(target.name, w), x, y, io.zfzfg.mygui.client.core.Theme.TEXT);
                ui.text(Tr.c("mygui.keys.server", key == null ? Tr.s("mygui.keys.unset") : key), x, y + 12, io.zfzfg.mygui.client.core.Theme.TEXT_MUTED);
                int by = y + 26;
                ui.button(x, by, 100, 14, Tr.c("mygui.keys.set"), () -> capture(target.kind, target.id));
                if (key != null) ui.button(x + 104, by, 110, 14, Tr.c("mygui.keys.clear"), () -> clearServer(target.kind, target.id));
            }
            y += ROW;
        }
        return targets.size();
    }

    private void drawRow(int x, int y, int w, String name, String server, String yours, MenuKeyPlan.Row row) {
        ui.text(ui.clip(name, w), x, y, io.zfzfg.mygui.client.core.Theme.TEXT);
        String line = Tr.s("mygui.keys.server", server);
        if (yours != null) line = line + "  " + yours;
        ui.text(ui.clip(line, w), x, y + 11, io.zfzfg.mygui.client.core.Theme.TEXT_MUTED);
        if (row.conflict() != null) ui.text(ui.clip(Tr.s("mygui.keys.conflict", row.conflict()), w), x, y + 22, io.zfzfg.mygui.client.core.Theme.WARNING);
        int by = y + 30;
        boolean clash = row.conflict() != null && !row.replaced();
        ui.button(x, by, 90, 14, Tr.c("mygui.keys.change"), () -> capture(row.kind(), row.id()));
        if (clash) ui.button(x + 94, by, 140, 14, Tr.c("mygui.keys.force"), () -> force(row));
        else {
            if (row.personal() != null) ui.button(x + 94, by, 110, 14, Tr.c("mygui.keys.use_server"), () -> drop(row.ref()));
            ui.button(x + (row.personal() == null ? 94 : 208), by, 90, 14, Tr.c("mygui.keys.turn_off"), () -> off(row.ref()));
        }
    }

    private List<Target> targets() {
        List<Target> out = new ArrayList<>();
        if (released.isEmpty()) {
            for (MenuKeyPlan.Row row : MenuKeyClient.rows()) if (MenuKey.GUI.equals(row.kind())) out.add(new Target(MenuKey.GUI, row.id(), name(row)));
        } else {
            for (Released gui : released) out.add(new Target(MenuKey.GUI, gui.id, gui.title));
        }
        out.add(new Target(MenuKey.BUILTIN, MenuKey.EDITOR, Tr.s("mygui.keys.editor")));
        out.add(new Target(MenuKey.BUILTIN, MenuKey.LOOK, Tr.s("mygui.keys.look")));
        return out;
    }

    private String serverKey(String kind, String id) {
        for (MenuKeyPlan.Row row : MenuKeyClient.rows()) {
            if (kind.equals(row.kind()) && id.equals(row.id())) return row.server().label();
        }
        return null;
    }

    private static String name(MenuKeyPlan.Row row) {
        if (MenuKey.GUI.equals(row.kind()) && row.title() != null && !row.title().isBlank()) return row.title();
        return Tr.s(MenuKey.EDITOR.equals(row.id()) ? "mygui.keys.editor" : "mygui.keys.look");
    }

    private static String yours(MenuKeyPlan.Row row) {
        if (row.personal() == null) return null;
        if (row.personal().off()) return Tr.s("mygui.keys.yours_off");
        return Tr.s("mygui.keys.yours", row.personal().label());
    }

    private void capture(String kind, String id) {
        captureKind = kind;
        captureId = id;
        captureRef = MenuKey.ref(kind, id);
        MenuKeyClient.capturing = captureRef != null;
    }

    private void finishCapture() {
        MenuKeyClient.suppress(captureRef);
        captureRef = null;
        captureKind = null;
        captureId = null;
        MenuKeyClient.capturing = false;
    }

    private void saved() {
        if (MenuKeyClient.save(captureRef, pending)) Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        else Toasts.show(Tr.c("mygui.error.storage"), Toasts.Level.ERROR);
        finishCapture();
    }

    private MenuKey.Chord pending;

    private void remember(MenuKey.Chord chord) {
        pending = chord;
        if (serverPage) sendSet(chord);
        else saved();
    }

    private void sendSet(MenuKey.Chord chord) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", captureKind);
        body.addProperty("id", captureId);
        body.addProperty("key", chord.key());
        JsonArray modifiers = new JsonArray();
        chord.modifiers().forEach(modifiers::add);
        body.add("modifiers", modifiers);
        ClientSession.send(Envelope.of(Protocol.KEYS_SET, body));
        Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        finishCapture();
    }

    private void clearServer(String kind, String id) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind);
        body.addProperty("id", id);
        ClientSession.send(Envelope.of(Protocol.KEYS_CLEAR, body));
    }

    private void drop(String ref) {
        if (MenuKeyClient.useServer(ref)) Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        else Toasts.show(Tr.c("mygui.error.storage"), Toasts.Level.ERROR);
    }

    private void off(String ref) {
        MenuKey.Chord off = MenuKey.chord(null, List.of(), false);
        if (MenuKeyClient.save(ref, off)) Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        else Toasts.show(Tr.c("mygui.error.storage"), Toasts.Level.ERROR);
    }

    private void force(MenuKeyPlan.Row row) {
        MenuKey.Chord forced = MenuKey.chord(row.server().key(), row.server().modifiers(), true);
        if (forced != null && MenuKeyClient.save(row.ref(), forced))
            Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        else Toasts.show(Tr.c("mygui.error.storage"), Toasts.Level.ERROR);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (captureRef != null) {
            if (event.isEscape()) {
                finishCapture();
                return true;
            }
            if (event.key() == InputConstants.KEY_BACKSPACE) {
                if (serverPage) clearServer(captureKind, captureId);
                else off(captureRef);
                finishCapture();
                return true;
            }
            var key = InputConstants.getKey(event);
            List<String> modifiers = new ArrayList<>();
            if (event.hasShiftDown()) modifiers.add("shift");
            if (event.hasControlDown()) modifiers.add("ctrl");
            if (event.hasAltDown()) modifiers.add("alt");
            MenuKey.Chord chord = MenuKey.chord(key.getName(), modifiers, false);
            if (chord == null || chord.off()) {
                Toasts.show(Tr.c("mygui.key.bad_key", key.getName()), Toasts.Level.ERROR);
                return true;
            }
            remember(chord);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (captureRef != null) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT || event.button() == InputConstants.MOUSE_BUTTON_RIGHT) return true;
            String name = switch (event.button()) {
                case InputConstants.MOUSE_BUTTON_MIDDLE -> "key.mouse.middle";
                default -> "key.mouse." + event.button();
            };
            List<String> modifiers = new ArrayList<>();
            if (event.hasShiftDown()) modifiers.add("shift");
            if (event.hasControlDown()) modifiers.add("ctrl");
            if (event.hasAltDown()) modifiers.add("alt");
            MenuKey.Chord chord = MenuKey.chord(name, modifiers, false);
            if (chord == null) Toasts.show(Tr.c("mygui.key.bad_key", name), Toasts.Level.ERROR);
            else remember(chord);
            return true;
        }
        if (ui.click(event)) return true;
        return super.mouseClicked(event, doubled);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        scroll = Math.max(0, scroll - (int) Math.round(scrollY * 12));
        return true;
    }

    @Override
    public void removed() {
        MenuKeyClient.capturing = false;
        super.removed();
    }

    private record Released(String id, String title) {}

    private record Target(String kind, String id, String name) {}
}
