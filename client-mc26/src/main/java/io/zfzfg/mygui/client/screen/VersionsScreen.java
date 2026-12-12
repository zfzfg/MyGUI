package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;

/** History of one GUI. Viewing a version never runs its commands. */
public final class VersionsScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private final EditorScreen editor;
    private final String guiId;
    private final Ui ui = new Ui();
    private final List<JsonObject> rows = new ArrayList<>();
    private int latest;
    private int scroll;
    private int contentHeight;
    private Popup popup;

    public VersionsScreen(EditorScreen editor, String guiId) {
        super(Tr.c("mygui.versions.title", guiId));
        this.editor = editor;
        this.guiId = guiId;
    }

    @Override
    protected void init() {
        EditorLook.enter(this);
        JsonObject body = new JsonObject();
        body.addProperty("gui", guiId);
        ClientSession.request(Protocol.EDITOR_VERSIONS, body);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG);
        ui.begin(g, mouseX, mouseY);
        ui.text(Tr.c("mygui.versions.title", guiId), 8, 8, Theme.TEXT);
        ui.button(width - 70, 4, 62, 14, Tr.c("mygui.versions.back"), Ui.Kind.GHOST, true, null, this::back);
        if (ClientSession.isCreator() || ClientSession.canManage()) {
            int old = countOld();
            ui.button(8, 24, 150, 14, Tr.c("mygui.versions.delete_old"), Ui.Kind.DANGER, old > 0, null, () -> confirmOld(old));
        }
        if (rows.isEmpty()) ui.text(Tr.c("mygui.versions.none"), 8, 48, Theme.TEXT_DISABLED);
        contentHeight = rows.isEmpty() ? 0 : rows.size() * 34 + 2;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - Math.max(0, height - 44))));
        int y = 48 - scroll;
        g.enableScissor(0, 44, width, height);
        for (JsonObject row : rows) {
            if (y + 32 > 44 && y < height) drawRow(row, y);
            y += 34;
        }
        g.disableScissor();
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        super.extractRenderState(g, mouseX, mouseY, partial);
        Toasts.render(g);
    }

    private void drawRow(JsonObject row, int y) {
        int version = row.get("v").getAsInt();
        boolean live = row.has("released") && row.get("released").getAsBoolean();
        String message = row.has("message") ? row.get("message").getAsString() : Tr.s("mygui.versions.none");
        String who = row.has("byName") ? row.get("byName").getAsString() : "";
        String when = row.has("at") ? row.get("at").getAsString() : "";
        JsonObject changes = row.has("changes") && row.get("changes").isJsonObject() ? row.getAsJsonObject("changes") : new JsonObject();
        int changed = changes.has("changed") ? changes.get("changed").getAsInt() : 0;
        int commands = changes.has("commands") ? changes.get("commands").getAsInt() : 0;
        ui.g.fill(6, y, width - 6, y + 32, Theme.SURFACE);
        ui.g.outline(6, y, width - 12, 32, live ? Theme.ACCENT : Theme.LINE);
        ui.text("v" + version + "  " + ui.clip(message, 220), 12, y + 4, Theme.TEXT);
        if (live) ui.text(Tr.s("mygui.versions.released"), 240, y + 4, Theme.ACCENT);
        ui.text(ui.clip(who + "  " + when, 220), 12, y + 16, Theme.TEXT_MUTED);
        ui.text(Tr.c("mygui.versions.changes", changed, commands), 240, y + 16, Theme.TEXT_DISABLED);
        int x = width - 250;
        ui.button(x, y + 14, 52, 14, Tr.c("mygui.versions.view"), Ui.Kind.NORMAL, true, null, () -> view(version));
        if (ClientSession.isCreator()) {
            ui.button(x + 56, y + 14, 78, 14, Tr.c("mygui.versions.restore"), Ui.Kind.GHOST, true, null, () -> restore(version));
            boolean oldBase = row.has("oldBase") && row.get("oldBase").getAsBoolean();
            ui.button(x + 138, y + 14, 56, 14, Tr.c("mygui.versions.release"), Ui.Kind.PRIMARY, !live && !oldBase,
                    oldBase ? Tr.c("mygui.versions.old_base") : null, () -> confirmRelease(version));
        }
        if (!live && (ClientSession.isCreator() || ClientSession.canManage()))
            ui.button(x + 198, y + 14, 44, 14, Tr.c("mygui.versions.delete"), Ui.Kind.DANGER, true, null, () -> confirmDelete(version));
    }

    private int countOld() {
        int n = 0;
        for (JsonObject row : rows) {
            int version = row.get("v").getAsInt();
            boolean live = row.has("released") && row.get("released").getAsBoolean();
            if (!live && version != latest) n++;
        }
        return n;
    }

    private void view(int version) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", guiId);
        body.addProperty("version", version);
        ClientSession.request(Protocol.GUI_VIEW, body);
    }

    private void restore(int version) {
        editor.loadVersion(guiId, version);
        minecraft.gui.setScreen(editor);
    }

    private void confirmRelease(int version) {
        popup = new ConfirmDialog(Tr.c("mygui.versions.release.title"), Tr.c("mygui.versions.release.body"),
                Tr.c("mygui.versions.release.yes"), Tr.c("mygui.versions.release.no"), false, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("gui", guiId);
            body.addProperty("version", version);
            ClientSession.request(Protocol.EDITOR_RELEASE, body);
            popup = null;
        }, () -> popup = null);
    }

    private void confirmDelete(int version) {
        popup = new ConfirmDialog(Tr.c("mygui.versions.delete.title"), Tr.c("mygui.versions.delete.body", version),
                Tr.c("mygui.versions.delete.yes"), Tr.c("mygui.versions.delete.no"), true, () -> delete(List.of(version), false), () -> popup = null);
    }

    private void confirmOld(int count) {
        popup = new ConfirmDialog(Tr.c("mygui.versions.delete_old.title"), Tr.c("mygui.versions.delete_old.body", count),
                Tr.c("mygui.versions.delete_old.yes"), Tr.c("mygui.versions.delete.no"), true, () -> delete(List.of(), true), () -> popup = null);
    }

    private void delete(List<Integer> versions, boolean old) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", guiId);
        body.addProperty("old", old);
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        versions.forEach(list::add);
        body.add("versions", list);
        ClientSession.request(Protocol.EDITOR_VERSION_DELETE, body);
        popup = null;
    }

    @Override
    public void onEnvelope(Envelope env) {
        switch (env.type()) {
            case Protocol.EDITOR_VERSIONS_RESULT -> {
                if (!guiId.equals(env.str("gui"))) return;
                rows.clear();
                latest = env.integer("latest", 0);
                for (JsonElement item : env.arr("versions")) if (item.isJsonObject()) rows.add(item.getAsJsonObject());
            }
            case Protocol.EDITOR_SAVED -> init();
            case Protocol.EDITOR_REJECTED -> Toasts.error(Tr.fromServer(env.str("key"), env.arr("args")));
            default -> {}
        }
    }

    private void back() {
        minecraft.gui.setScreen(editor);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (popup != null) {
            if (!ui.click(event) && !popup.modal()) popup = null;
            return true;
        }
        if (ui.click(event)) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        int max = Math.max(0, contentHeight - Math.max(0, height - 44));
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.round(scrollY * 16)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) popup = null;
            return true;
        }
        if (event.isEscape()) {
            back();
            return true;
        }
        return super.keyPressed(event);
    }
}
