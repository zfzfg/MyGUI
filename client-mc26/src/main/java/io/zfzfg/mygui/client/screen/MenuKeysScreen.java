package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.MenuKeyPlan;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.CommandPalette;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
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
    private int contentHeight;
    private String captureRef;
    private String captureKind;
    private String captureId;
    private Popup popup;
    /**
     * A server key that was sent and is not confirmed yet. The {@code keys.sync} that contains it says it was taken.
     * Another sync can come first (the answer to this screen's own {@code keys.list}), so it waits a few seconds.
     */
    private static final long SENT_WAIT_MS = 5_000;
    private String sentRef;
    private MenuKey.Chord sentChord;
    private long sentAt;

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

    /** A fresh {@code keys.sync} arrived. A server key this screen sent shows as saved only once the server has it. */
    public void synced() {
        if (sentRef == null) return;
        MenuKey.Chord now = MenuKeyClient.serverKey(MenuKey.kindOf(sentRef), MenuKey.idOf(sentRef));
        boolean taken = now != null && now.sameBinding(sentChord);
        if (taken) Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        long elapsed = System.currentTimeMillis() - sentAt;
        // A refusal sends no sync, only its error, so an unrelated sync later ends the wait.
        // A backwards clock step makes the elapsed time negative; expire the wait then instead of
        // sticking until the clock catches up (a taken key still confirms above).
        if (taken || elapsed < 0 || elapsed > SENT_WAIT_MS) {
            sentRef = null;
            sentChord = null;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        ui.begin(g, mouseX, mouseY);
        int x = Math.max(8, width / 2 - 170);
        int w = Math.min(340, width - 16);
        ui.text(Tr.c("mygui.keys.title"), x, 8, Theme.TEXT);
        boolean adding = !serverPage && MenuKeyClient.playerBinds();
        if (adding) ui.button(x + w - 110, 4, 110, 14, Tr.c("mygui.keys.add"), Ui.Kind.PRIMARY, captureRef == null, null, this::addMenu);
        if (ClientSession.canManage()) {
            ui.button(x, 22, w / 2 - 2, 14, Tr.c("mygui.keys.your_page"), serverPage ? Ui.Kind.GHOST : Ui.Kind.SELECTED, true, null,
                    () -> { if (serverPage) { serverPage = false; scroll = 0; } });
            ui.button(x + w / 2 + 2, 22, w / 2 - 2, 14, Tr.c("mygui.keys.server_page"), serverPage ? Ui.Kind.SELECTED : Ui.Kind.GHOST, true, null,
                    () -> { if (!serverPage) { serverPage = true; scroll = 0; } });
        }
        int top = ClientSession.canManage() ? 42 : 24;
        if (captureRef != null) ui.text(Tr.c("mygui.keys.press"), x, top, Theme.ACCENT);
        int start = top + (captureRef == null ? 0 : 14);
        int count = serverPage ? targets().size() : MenuKeyClient.rows().size();
        contentHeight = count * ROW;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - Math.max(0, height - start))));
        int y = start - scroll;
        g.enableScissor(0, start, width, Math.max(start, height));
        int content = serverPage ? serverRows(x, y, w, start) : playerRows(x, y, w, start);
        g.disableScissor();
        if (content == 0) ui.wrapped(Tr.c(adding ? "mygui.keys.empty_own" : "mygui.keys.empty"), x, top + 16, w, Theme.TEXT_MUTED);
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        Toasts.render(g);
    }

    private int playerRows(int x, int y, int w, int top) {
        List<MenuKeyPlan.Row> rows = MenuKeyClient.rows();
        for (MenuKeyPlan.Row row : rows) {
            if (y + ROW > top && y < height) {
                boolean active = y >= top && y + ROW <= height;
                if (row.own()) drawOwnRow(x, y, w, row, active);
                else drawRow(x, y, w, row, active);
            }
            y += ROW;
        }
        return rows.size();
    }

    private int serverRows(int x, int y, int w, int top) {
        List<Target> targets = targets();
        for (Target target : targets) {
            if (y + ROW > top && y < height) {
                MenuKey.Chord key = MenuKeyClient.serverKey(target.kind, target.id);
                ui.text(ui.clip(target.name, w), x, y, Theme.TEXT);
                ui.text(Tr.c("mygui.keys.server", key == null ? Tr.s("mygui.keys.unset") : MenuKeyClient.label(key)), x, y + 12, Theme.TEXT_MUTED);
                // The scissor only hides a partial row; its buttons would still take clicks under the header or below the view.
                if (y >= top && y + ROW <= height) {
                    int by = y + 26;
                    ui.button(x, by, 100, 14, Tr.c("mygui.keys.set"), () -> capture(target.kind, target.id));
                    if (key != null) ui.button(x + 104, by, 110, 14, Tr.c("mygui.keys.clear"), () -> clearServer(target.kind, target.id));
                }
            }
            y += ROW;
        }
        return targets.size();
    }

    private void drawRow(int x, int y, int w, MenuKeyPlan.Row row, boolean active) {
        ui.text(ui.clip(name(row), w), x, y, Theme.TEXT);
        String line = Tr.s("mygui.keys.server", MenuKeyClient.label(row.server()));
        String yours = yours(row);
        if (yours != null) line = line + "  " + yours;
        ui.text(ui.clip(line, w), x, y + 11, Theme.TEXT_MUTED);
        if (row.conflict() != null) ui.text(ui.clip(Tr.s("mygui.keys.conflict", row.conflict()), w), x, y + 22, Theme.WARNING);
        // The scissor only hides a partial row; its buttons would still take clicks under the header or below the view.
        if (!active) return;
        int by = y + 30;
        boolean clash = row.conflict() != null && !row.replaced();
        ui.button(x, by, 90, 14, Tr.c("mygui.keys.change"), () -> capture(row.kind(), row.id()));
        if (clash) ui.button(x + 94, by, 140, 14, Tr.c("mygui.keys.force"), () -> force(row));
        else {
            if (row.personal() != null) ui.button(x + 94, by, 110, 14, Tr.c("mygui.keys.use_server"), () -> drop(row.ref()));
            ui.button(x + (row.personal() == null ? 94 : 208), by, 90, 14, Tr.c("mygui.keys.turn_off"), () -> off(row.ref()));
        }
    }

    /** A menu the player added. It has no server key, so "Remove" takes the place of "Use server key". */
    private void drawOwnRow(int x, int y, int w, MenuKeyPlan.Row row, boolean active) {
        ui.text(ui.clip(name(row), w), x, y, Theme.TEXT);
        ui.text(ui.clip(Tr.s("mygui.keys.yours", MenuKeyClient.label(row.personal())) + "  ·  " + Tr.s("mygui.keys.own"), w), x, y + 11, Theme.TEXT_MUTED);
        if (row.conflict() != null) ui.text(ui.clip(Tr.s("mygui.keys.conflict", row.conflict()), w), x, y + 22, Theme.WARNING);
        else if (unavailable(row)) ui.text(ui.clip(Tr.s("mygui.keys.unavailable"), w), x, y + 22, Theme.WARNING);
        // The scissor only hides a partial row; its buttons would still take clicks under the header or below the view.
        if (!active) return;
        int by = y + 30;
        ui.button(x, by, 90, 14, Tr.c("mygui.keys.change"), () -> capture(row.kind(), row.id()));
        ui.button(x + 94, by, 90, 14, Tr.c("mygui.keys.remove"), () -> drop(row.ref()));
    }

    /** Once the screen has the server's list, an own menu missing from it is deleted, unreleased or closed to this player. */
    private static boolean unavailable(MenuKeyPlan.Row row) {
        if (!MenuKeyClient.addableKnown()) return false;
        for (MenuKeyPlan.Addable gui : MenuKeyClient.addable()) if (gui.id().equals(row.id())) return false;
        return true;
    }

    private void addMenu() {
        if (refusedFull(null)) return;
        List<CommandPalette.Entry> entries = new ArrayList<>();
        for (MenuKeyPlan.Addable gui : MenuKeyPlan.choices(MenuKeyClient.addable(), MenuKeyClient.rows())) {
            String label = MenuKeyPlan.label(gui);
            if (!label.equals(gui.id())) label = label + "  (" + gui.id() + ")";
            entries.add(new CommandPalette.Entry(Component.literal(label), () -> capture(MenuKey.GUI, gui.id())));
        }
        popup = new CommandPalette(width, height, entries, () -> popup = null, Tr.c("mygui.keys.add_search"), Tr.c("mygui.keys.add_empty"));
    }

    private List<Target> targets() {
        List<Target> out = new ArrayList<>();
        if (released.isEmpty()) {
            for (MenuKeyPlan.Row row : MenuKeyClient.rows())
                if (MenuKey.GUI.equals(row.kind()) && !row.own()) out.add(new Target(MenuKey.GUI, row.id(), name(row)));
        } else {
            for (Released gui : released) out.add(new Target(MenuKey.GUI, gui.id, gui.title));
        }
        out.add(new Target(MenuKey.BUILTIN, MenuKey.EDITOR, Tr.s("mygui.keys.editor")));
        out.add(new Target(MenuKey.BUILTIN, MenuKey.LOOK, Tr.s("mygui.keys.look")));
        return out;
    }

    private static String name(MenuKeyPlan.Row row) {
        return MenuKeyClient.name(row);
    }

    /** A new row would push another one out of the file, so the screen says so instead of saving something that won't last. */
    private static boolean refusedFull(String ref) {
        if (!MenuKeyClient.full(ref)) return false;
        Toasts.show(Tr.c("mygui.keys.full", Limits.MAX_PERSONAL_KEY_ROWS), Toasts.Level.ERROR);
        return true;
    }

    private static String yours(MenuKeyPlan.Row row) {
        if (row.personal() == null) return null;
        if (row.personal().off()) return Tr.s("mygui.keys.yours_off");
        return Tr.s("mygui.keys.yours", MenuKeyClient.label(row.personal()));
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

    /**
     * A press while waiting. On the player's page a key that vanilla or another menu already uses is refused,
     * and the screen keeps waiting, so the next press can fix it at once.
     */
    private void remember(MenuKey.Chord chord) {
        if (serverPage) {
            sendSet(chord);
            return;
        }
        String vanilla = MenuKeyClient.vanillaName(chord);
        if (vanilla != null) {
            Toasts.show(Tr.c("mygui.keys.vanilla", MenuKeyClient.label(chord), vanilla), Toasts.Level.ERROR);
            return;
        }
        MenuKeyPlan.Row other = MenuKeyClient.takenBy(captureRef, chord);
        if (other != null) {
            Toasts.show(Tr.c("mygui.keys.taken", MenuKeyClient.label(chord), MenuKeyClient.name(other)), Toasts.Level.ERROR);
            return;
        }
        // Picking the server's own key again means following it, also when the operator changes it later
        MenuKeyPlan.Row row = published(captureRef);
        boolean follow = row != null && row.server().sameBinding(chord);
        if (!follow && refusedFull(captureRef)) {
            finishCapture();
            return;
        }
        savedToast(follow ? MenuKeyClient.useServer(captureRef) : MenuKeyClient.save(captureRef, chord));
        finishCapture();
    }

    /** The row of a menu the server publishes, or null for the player's own menu and one that is only being added. */
    private static MenuKeyPlan.Row published(String ref) {
        for (MenuKeyPlan.Row row : MenuKeyClient.rows()) if (row.ref().equals(ref) && !row.own()) return row;
        return null;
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
        sentRef = captureRef;
        sentChord = chord;
        sentAt = System.currentTimeMillis();
        finishCapture();
    }

    private void clearServer(String kind, String id) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind);
        body.addProperty("id", id);
        ClientSession.send(Envelope.of(Protocol.KEYS_CLEAR, body));
    }

    private void drop(String ref) {
        savedToast(MenuKeyClient.useServer(ref));
    }

    private void off(String ref) {
        if (refusedFull(ref)) return;
        savedToast(MenuKeyClient.save(ref, MenuKey.chord(null, List.of(), false)));
    }

    private void force(MenuKeyPlan.Row row) {
        if (refusedFull(row.ref())) return;
        MenuKey.Chord forced = MenuKey.chord(row.server().key(), row.server().modifiers(), true);
        savedToast(forced != null && MenuKeyClient.save(row.ref(), forced));
    }

    private static void savedToast(boolean ok) {
        if (ok) Toasts.show(Tr.c("mygui.keys.saved", MenuKeyClient.serverName()), Toasts.Level.INFO);
        else Toasts.show(Tr.c("mygui.error.storage"), Toasts.Level.ERROR);
    }

    /** Shift, Ctrl, Alt and the system key only shape a chord. The main key comes next. */
    private static boolean modifierKey(int key) {
        return key == InputConstants.KEY_LSHIFT || key == InputConstants.KEY_RSHIFT || key == InputConstants.KEY_LCONTROL
                || key == InputConstants.KEY_RCONTROL || key == InputConstants.KEY_LALT || key == InputConstants.KEY_RALT
                || key == InputConstants.KEY_LGUI || key == InputConstants.KEY_RGUI;
    }

    private static List<String> modifiers(boolean shift, boolean ctrl, boolean alt) {
        List<String> modifiers = new ArrayList<>();
        if (shift) modifiers.add("shift");
        if (ctrl) modifiers.add("ctrl");
        if (alt) modifiers.add("alt");
        return modifiers;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) popup = null;
            return true;
        }
        if (captureRef != null) {
            if (event.isEscape()) {
                finishCapture();
                return true;
            }
            if (modifierKey(event.key())) return true;
            if (event.key() == InputConstants.KEY_BACKSPACE) {
                if (serverPage) clearServer(captureKind, captureId);
                else if (published(captureRef) != null) off(captureRef);
                // An own menu has nothing to turn off: Backspace removes it, and a menu that is only being added just stops
                else if (MenuKeyClient.hasRow(captureRef)) drop(captureRef);
                finishCapture();
                return true;
            }
            var key = InputConstants.getKey(event);
            MenuKey.Chord chord = MenuKey.chord(key.getName(), modifiers(event.hasShiftDown(), event.hasControlDown(), event.hasAltDown()), false);
            if (chord == null || chord.off()) {
                Toasts.show(Tr.c("mygui.keys.not_allowed", key.getDisplayName()), Toasts.Level.ERROR);
                return true;
            }
            remember(chord);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (popup != null) return popup.charTyped(event);
        return super.charTyped(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (popup != null) {
            if (!ui.click(event) && !popup.modal()) popup = null;
            return true;
        }
        if (captureRef != null) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT || event.button() == InputConstants.MOUSE_BUTTON_RIGHT) return true;
            var key = InputConstants.Type.MOUSE.getOrCreate(event.button());
            MenuKey.Chord chord = MenuKey.chord(key.getName(), modifiers(event.hasShiftDown(), event.hasControlDown(), event.hasAltDown()), false);
            if (chord == null) Toasts.show(Tr.c("mygui.keys.not_allowed", key.getDisplayName()), Toasts.Level.ERROR);
            else remember(chord);
            return true;
        }
        if (ui.click(event)) return true;
        return super.mouseClicked(event, doubled);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        int start = (ClientSession.canManage() ? 42 : 24) + (captureRef == null ? 0 : 14);
        int max = Math.max(0, contentHeight - Math.max(0, height - start));
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.round(scrollY * 12)));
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
