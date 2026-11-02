package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.EditorState;
import io.zfzfg.mygui.client.core.Snapping;
import io.zfzfg.mygui.client.core.StyleResolver;
import io.zfzfg.mygui.client.core.Templates;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.render.GuiPainter;
import io.zfzfg.mygui.client.ui.ColorPopup;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.ListPopup;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Der Creator. Aufbau: Werkzeugleiste oben, links Palette und Ebenen, Mitte Arbeitsfläche, rechts Eigenschaften.
 * Ohne geladene GUI zeigt er den Startbildschirm mit Vorlagen und vorhandenen GUIs.
 * Alle Änderungen laufen über {@link EditorState} (Undo/Redo); gespeichert wird nur auf dem Server.
 */
public final class EditorScreen extends Screen implements ClientSession.Listener {
    private static EditorScreen active;

    private static final ElementType[] PALETTE = ElementType.values();
    private static final int[] GRIDS = {1, 2, 4, 8};
    private static final float[] ZOOMS = {0.5f, 1f, 2f, 3f};
    private static final Set<String> COLLAPSED = new HashSet<>();

    private final Ui ui = new Ui();
    private final String initialGui;
    private EditorState doc;
    private boolean loading;

    // Server-Listen (für Auswahl von Ziel-GUI und Aktion)
    private final Map<String, String> serverGuis = new LinkedHashMap<>();
    private final List<String> actionNames = new ArrayList<>();
    private String loadRequest, saveRequest;
    private boolean saving;

    // Layout
    private int canvasX, canvasY, canvasW, canvasH;
    private float zoom = 1;
    private int gridIndex = 2;
    private boolean showGrid = true;
    private int layerScroll, inspectorScroll, inspectorContentH;

    // Ziehen
    private enum Drag { NONE, MOVE, RESIZE, MARQUEE, PALETTE }
    private Drag drag = Drag.NONE;
    private double dragStartX, dragStartY;
    private final Map<String, Rect> dragOrigins = new HashMap<>();
    private int dragHandle;
    private ElementType dragType;
    private int marqueeX, marqueeY, marqueeW, marqueeH;
    private List<Snapping.Guide> guides = List.of();
    private long lastNudge;

    private Popup popup;
    private boolean inspectorDirty = true;
    private boolean syncing;
    private String editingField;
    private final Map<String, EditBox> fields = new HashMap<>();
    private EditBox newIdField;
    private Draft draft;

    private record Draft(Path file, GuiDefinition gui) {}

    public EditorScreen(String guiId) {
        super(Tr.c("mygui.editor.title"));
        this.initialGui = guiId != null && Ids.isValid(guiId) ? guiId : null;
    }

    public static EditorScreen active() {
        return active;
    }

    // ── Lebenszyklus ────────────────────────────────────────────────────────────

    @Override
    protected void init() {
        active = this;
        canvasX = Theme.LEFT_W;
        canvasY = Theme.TOOLBAR_H;
        canvasW = width - Theme.LEFT_W - Theme.RIGHT_W;
        canvasH = height - Theme.TOOLBAR_H - 12;
        if (serverGuis.isEmpty() && actionNames.isEmpty()) ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
        if (doc == null && initialGui != null && loadRequest == null && !loading) load(initialGui);
        if (doc != null) fitZoom();
        inspectorDirty = true;
    }

    @Override
    public void removed() {
        // active bleibt gesetzt: Vorschau und Konverter kehren hierher zurück
        if (doc != null && doc.isDirty()) writeDraft();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (doc != null && doc.isDirty()) {
            popup = new ConfirmDialog(Tr.c("mygui.editor.confirm.discard.title"), Tr.c("mygui.editor.confirm.discard.body"),
                    Tr.c("mygui.editor.confirm.discard.yes"), Tr.c("mygui.editor.confirm.discard.no"), true, () -> {
                doc.markSaved();
                deleteDraft(doc.gui().id);
                super.onClose();
            }, () -> popup = null);
            return;
        }
        super.onClose();
    }

    private void fitZoom() {
        GuiDefinition g = doc.gui();
        zoom = 0.5f;
        for (float z : ZOOMS) if (g.size.w * z <= canvasW - 24 && g.size.h * z <= canvasH - 24) zoom = z;
    }

    private void load(String id) {
        loading = true;
        JsonObject b = new JsonObject();
        b.addProperty("gui", id);
        loadRequest = ClientSession.request(Protocol.EDITOR_LOAD, b);
    }

    private void openDocument(GuiDefinition gui) {
        doc = new EditorState(gui);
        loading = false;
        popup = null;
        fitZoom();
        inspectorScroll = layerScroll = 0;
        inspectorDirty = true;
        draft = readDraft(gui.id);
    }

    // ── Netzwerk ────────────────────────────────────────────────────────────────

    @Override
    public void onEnvelope(Envelope env) {
        switch (env.type()) {
            case Protocol.EDITOR_LIST_RESULT -> {
                serverGuis.clear();
                for (JsonElement e : env.arr("guis")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject o = e.getAsJsonObject();
                    serverGuis.put(o.get("id").getAsString(), o.has("title") ? o.get("title").getAsString() : "");
                }
                actionNames.clear();
                for (JsonElement e : env.arr("actions")) if (e.isJsonPrimitive()) actionNames.add(e.getAsString());
            }
            case Protocol.EDITOR_LOAD_RESULT -> {
                if (!env.id().equals(loadRequest)) return;
                loadRequest = null;
                try {
                    openDocument(GuiCodec.fromTree(env.obj("gui")));
                } catch (GuiCodec.CodecException e) {
                    loading = false;
                    Toasts.error(Tr.c(e.key, e.detail == null ? "" : e.detail));
                }
            }
            case Protocol.EDITOR_SAVED -> {
                String kind = env.str("kind");
                if (Protocol.KIND_GUI.equals(kind) && env.id() != null && env.id().equals(saveRequest)) {
                    saving = false;
                    saveRequest = null;
                    if (doc != null) {
                        doc.markSaved();
                        doc.revalidate();
                        deleteDraft(doc.gui().id);
                    }
                    Toasts.success(Tr.c(env.bool("created") ? "mygui.editor.save.created" : "mygui.editor.save.done", env.str("gui"), env.str("gui")));
                    ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
                } else if ("delete".equals(kind)) {
                    Toasts.success(Tr.c("mygui.editor.delete.done", env.str("gui")));
                    ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
                }
            }
            case Protocol.EDITOR_REJECTED -> {
                if (env.id() != null && env.id().equals(loadRequest)) {
                    loadRequest = null;
                    loading = false;
                }
                if (env.id() != null && env.id().equals(saveRequest)) {
                    saving = false;
                    saveRequest = null;
                    List<ValidationIssue> issues = new ArrayList<>();
                    for (JsonElement e : env.arr("issues")) {
                        JsonObject o = e.getAsJsonObject();
                        JsonArray a = o.has("args") ? o.getAsJsonArray("args") : new JsonArray();
                        Object[] args = new Object[a.size()];
                        for (int i = 0; i < args.length; i++) args[i] = a.get(i).getAsString();
                        issues.add(new ValidationIssue(o.has("element") ? o.get("element").getAsString() : null, o.get("key").getAsString(), args));
                    }
                    if (doc != null) doc.addServerIssues(issues);
                    inspectorDirty = true;
                }
                Toasts.error(Tr.fromServer(env.str("key"), env.arr("args")));
            }
            default -> {}
        }
    }

    private void save() {
        if (doc == null || saving) return;
        doc.revalidate();
        int n = doc.issueCount();
        if (n > 0) {
            Toasts.error(Tr.c("mygui.editor.save.has_issues", n));
            return;
        }
        byte[] json = GuiCodec.toJson(doc.gui()).getBytes(StandardCharsets.UTF_8);
        if (json.length > Limits.MAX_GUI_JSON_BYTES) {
            Toasts.error(Tr.c("mygui.error.upload_too_large", Limits.MAX_GUI_JSON_BYTES / 1024));
            return;
        }
        saveRequest = ClientSession.upload(Protocol.KIND_GUI, json);
        saving = saveRequest != null;
        if (!saving) Toasts.error(Tr.c("mygui.error.upload_failed"));
    }

    // ── Entwürfe (lokal, falls der Editor mit ungespeicherten Änderungen geschlossen wird) ──

    private Path draftFile(String id) {
        return minecraft.gameDirectory.toPath().resolve("mygui-drafts").resolve(id + ".json");
    }

    private void writeDraft() {
        if (!Ids.isValid(doc.gui().id)) return;
        try {
            Path f = draftFile(doc.gui().id);
            Files.createDirectories(f.getParent());
            Files.writeString(f, GuiCodec.toPrettyJson(doc.gui()), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // Entwurf ist nur eine Absicherung
        }
    }

    private Draft readDraft(String id) {
        if (!Ids.isValid(id)) return null;
        Path f = draftFile(id);
        try {
            if (!Files.isRegularFile(f)) return null;
            GuiDefinition g = GuiCodec.fromJson(Files.readString(f, StandardCharsets.UTF_8));
            if (GuiCodec.toJson(g).equals(GuiCodec.toJson(doc.gui()))) {
                Files.deleteIfExists(f);
                return null;
            }
            return new Draft(f, g);
        } catch (IOException | GuiCodec.CodecException e) {
            return null;
        }
    }

    private void deleteDraft(String id) {
        if (!Ids.isValid(id)) return;
        try {
            Files.deleteIfExists(draftFile(id));
        } catch (IOException ignored) {
            // egal
        }
        draft = null;
    }

    // ── Zeichnen ────────────────────────────────────────────────────────────────

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (inspectorDirty) rebuildWidgets();
        ui.begin(g, mouseX, mouseY);
        if (doc == null) {
            renderStart(g);
        } else {
            renderCanvas(g);
            renderLeft(g);
            renderRight(g);
            renderToolbar(g);
            renderStatus(g);
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
        if (drag == Drag.PALETTE && dragType != null) {
            ui.overlay();
            int w = Math.max(8, Math.round(dragType.defaultWidth * zoom)), h = Math.max(6, Math.round(dragType.defaultHeight * zoom));
            g.fill(mouseX - w / 2, mouseY - h / 2, mouseX + w / 2, mouseY + h / 2, 0x6028523D);
            g.outline(mouseX - w / 2, mouseY - h / 2, w, h, Theme.ACCENT);
        }
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        Toasts.render(g);
    }

    @Override
    protected void rebuildWidgets() {
        clearWidgets();
        fields.clear();
        newIdField = null;
        inspectorDirty = false;
        if (doc == null) {
            newIdField = new EditBox(font, width / 2 - 70, startCardY() + 30, 140, 16, Tr.c("mygui.start.id"));
            newIdField.setMaxLength(32);
            newIdField.setValue(suggestNewId());
            newIdField.setHint(Tr.c("mygui.start.id.hint"));
            addRenderableWidget(newIdField);
            return;
        }
        inspector(true);
    }

    // ── Startbildschirm ─────────────────────────────────────────────────────────

    private int startCardY() {
        return Math.max(20, height / 2 - 120);
    }

    private String suggestNewId() {
        String base = Ids.sanitize(Tr.s("mygui.start.default_id"));
        String id = base;
        for (int n = 2; serverGuis.containsKey(id); n++) id = base + "_" + n;
        return id;
    }

    private void renderStart(GuiGraphicsExtractor g) {
        int w = Math.min(420, width - 20), x = (width - w) / 2, y = startCardY();
        ui.text(Tr.c("mygui.start.title"), x, y, Theme.TEXT);
        ui.text(Tr.c("mygui.start.subtitle"), x, y + 11, Theme.TEXT_MUTED);
        ui.text(Tr.c("mygui.start.id"), width / 2 - 70, y + 21, Theme.TEXT_MUTED);
        String id = newIdField == null ? "" : newIdField.getValue();
        boolean validId = Ids.isValid(id);
        boolean exists = serverGuis.containsKey(id);
        if (newIdField != null) newIdField.setTextColor(validId ? 0xFFE0E0E0 : Theme.ERROR);
        Component idHint = !validId ? Tr.c("mygui.start.id.invalid") : exists ? Tr.c("mygui.start.id.exists") : null;
        if (idHint != null) ui.text(idHint, width / 2 - 70, y + 49, !validId ? Theme.ERROR : Theme.WARNING);

        int cardsY = y + 62, cw = (w - 3 * 6) / 4, ch = 70;
        for (int i = 0; i < Templates.IDS.size(); i++) {
            String t = Templates.IDS.get(i);
            int cx = x + i * (cw + 6);
            boolean hov = ui.hover(cx, cardsY, cw, ch) && popup == null;
            g.fill(cx, cardsY, cx + cw, cardsY + ch, hov ? Theme.SURFACE_RAISED : Theme.SURFACE);
            g.outline(cx, cardsY, cw, ch, hov ? Theme.ACCENT : Theme.LINE);
            GuiDefinition preview = Templates.create(t, "preview", Tr::s);
            float s = Math.min((cw - 10) / (float) preview.size.w, (ch - 22) / (float) preview.size.h);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(cx + (cw - preview.size.w * s) / 2, cardsY + 5);
            pose.scale(s, s);
            GuiPainter.paint(g, preview, null, null);
            pose.popMatrix();
            String label = ui.clip(Tr.s("mygui.template." + t), cw - 6);
            ui.text(label, cx + (cw - font.width(label)) / 2, cardsY + ch - 12, Theme.TEXT);
            if (hov) ui.tooltip(Tr.c("mygui.template." + t + ".tip"));
            ui.region(cx, cardsY, cw, ch, e -> {
                if (!Ids.isValid(id)) {
                    Toasts.error(Tr.c("mygui.start.id.invalid"));
                    return;
                }
                if (exists) {
                    popup = new ConfirmDialog(Tr.c("mygui.start.overwrite.title"), Tr.c("mygui.start.overwrite.body", id),
                            Tr.c("mygui.start.overwrite.yes"), Tr.c("mygui.start.overwrite.no"), true,
                            () -> {
                                openDocument(Templates.create(t, id, Tr::s));
                                doc.markUnsaved();
                            }, () -> popup = null);
                    return;
                }
                openDocument(Templates.create(t, id, Tr::s));
                doc.markUnsaved();
            });
        }

        int listY = cardsY + ch + 14;
        ui.text(Tr.c("mygui.start.existing", serverGuis.size()), x, listY, Theme.TEXT_MUTED);
        listY += 12;
        if (loading) {
            ui.text(Tr.c("mygui.start.loading"), x, listY, Theme.TEXT_MUTED);
        } else if (serverGuis.isEmpty()) {
            ui.wrapped(Tr.c("mygui.start.existing.empty"), x, listY, w, Theme.TEXT_DISABLED);
        } else {
            int maxRows = Math.max(1, (height - listY - 30) / 15);
            int row = 0;
            for (var entry : serverGuis.entrySet()) {
                if (row++ >= maxRows) {
                    ui.text(Tr.c("mygui.start.more", serverGuis.size() - maxRows), x, listY, Theme.TEXT_DISABLED);
                    break;
                }
                String gid = entry.getKey();
                boolean hov = ui.hover(x, listY, w, 14);
                if (hov) g.fill(x, listY, x + w, listY + 14, Theme.SURFACE_RAISED);
                ui.text(gid, x + 4, listY + 3, Theme.TEXT);
                ui.text(ui.clip(entry.getValue(), w - 160), x + 90, listY + 3, Theme.TEXT_MUTED);
                ui.region(x, listY, w - 120, 14, e -> load(gid));
                ui.button(x + w - 116, listY, 56, 14, Tr.c("mygui.start.open"), Ui.Kind.NORMAL, true, null, () -> load(gid));
                ui.button(x + w - 58, listY, 56, 14, Tr.c("mygui.start.delete"), Ui.Kind.GHOST, true, null, () -> confirmDelete(gid));
                listY += 15;
            }
        }
        ui.button(width - 64, 4, 60, 14, Tr.c("mygui.editor.close"), Ui.Kind.GHOST, true, null, this::onClose);
        if (!ClientSession.isCreator()) ui.text(Tr.c("mygui.editor.no_creator"), 6, height - 12, Theme.WARNING);
    }

    private void confirmDelete(String gid) {
        popup = new ConfirmDialog(Tr.c("mygui.start.delete.title", gid), Tr.c("mygui.start.delete.body"),
                Tr.c("mygui.start.delete.yes"), Tr.c("mygui.start.delete.no"), true, () -> {
            JsonObject b = new JsonObject();
            b.addProperty("gui", gid);
            ClientSession.request(Protocol.EDITOR_DELETE, b);
        }, () -> popup = null);
    }

    // ── Werkzeugleiste ──────────────────────────────────────────────────────────

    private int tb(int x, Component label, Ui.Kind kind, boolean enabled, Component tip, Runnable action) {
        int w = font.width(label) + 12;
        ui.button(x, 4, w, 14, label, kind, enabled, tip, action);
        return x + w + 3;
    }

    private void renderToolbar(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, Theme.TOOLBAR_H, Theme.SURFACE);
        g.fill(0, Theme.TOOLBAR_H - 1, width, Theme.TOOLBAR_H, Theme.LINE);
        int x = 4;
        x = tb(x, Tr.c("mygui.editor.new"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.new.tip"), this::newDocument);
        x = tb(x, Tr.c(saving ? "mygui.editor.saving" : "mygui.editor.save"), Ui.Kind.PRIMARY, !saving, Tr.c("mygui.editor.save.tip"), this::save);
        x += 4;
        x = tb(x, Component.literal("↶"), Ui.Kind.NORMAL, doc.canUndo(), Tr.c("mygui.editor.undo"), this::undo);
        x = tb(x, Component.literal("↷"), Ui.Kind.NORMAL, doc.canRedo(), Tr.c("mygui.editor.redo"), this::redo);
        x += 4;
        x = tb(x, Tr.c("mygui.editor.grid", GRIDS[gridIndex]), showGrid ? Ui.Kind.NORMAL : Ui.Kind.GHOST, true, Tr.c("mygui.editor.grid.tip"),
                () -> gridIndex = (gridIndex + 1) % GRIDS.length);
        x = tb(x, Component.literal("−"), Ui.Kind.NORMAL, zoom > ZOOMS[0], Tr.c("mygui.editor.zoom_out"), () -> stepZoom(-1));
        x = tb(x, Component.literal(Math.round(zoom * 100) + "%"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.zoom_fit"), this::fitZoom);
        x = tb(x, Component.literal("+"), Ui.Kind.NORMAL, zoom < ZOOMS[ZOOMS.length - 1], Tr.c("mygui.editor.zoom_in"), () -> stepZoom(1));
        x += 4;
        tb(x, Tr.c("mygui.editor.preview"), Ui.Kind.NORMAL, true, Tr.c("mygui.editor.preview.tip"), this::preview);

        Component close = Tr.c("mygui.editor.close");
        int cw = font.width(close) + 12;
        ui.button(width - cw - 4, 4, cw, 14, close, Ui.Kind.GHOST, true, null, this::onClose);
        String name = doc.gui().id + (doc.isDirty() ? " •" : "");
        int nw = font.width(name);
        int nx = width - cw - 12 - nw;
        if (nx > x + 60) {
            ui.text(name, nx, 7, doc.isDirty() ? Theme.WARNING : Theme.TEXT_MUTED);
            if (doc.isDirty() && ui.hover(nx, 4, nw, 14)) ui.tooltip(Tr.c("mygui.editor.unsaved"));
        }
    }

    private void stepZoom(int dir) {
        for (int i = 0; i < ZOOMS.length; i++) {
            if (Math.abs(ZOOMS[i] - zoom) < 0.01f) {
                zoom = ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, i + dir))];
                return;
            }
        }
        zoom = 1;
    }

    private void newDocument() {
        Runnable go = () -> {
            doc = null;
            draft = null;
            inspectorDirty = true;
        };
        if (doc != null && doc.isDirty()) {
            popup = new ConfirmDialog(Tr.c("mygui.editor.confirm.discard.title"), Tr.c("mygui.editor.confirm.discard.body"),
                    Tr.c("mygui.editor.confirm.discard.yes"), Tr.c("mygui.editor.confirm.discard.no"), true, go, () -> popup = null);
        } else {
            go.run();
        }
    }

    private void preview() {
        minecraft.gui.setScreen(new PlayerGuiScreen(GuiCodec.copy(doc.gui()), new JsonObject(), false, this));
    }

    private void undo() {
        doc.undo();
        editingField = null;
        inspectorDirty = true;
    }

    private void redo() {
        doc.redo();
        editingField = null;
        inspectorDirty = true;
    }

    // ── Arbeitsfläche ───────────────────────────────────────────────────────────

    private int guiScreenX() {
        return canvasX + Math.round((canvasW - doc.gui().size.w * zoom) / 2);
    }

    private int guiScreenY() {
        return canvasY + Math.max(10, Math.round((canvasH - doc.gui().size.h * zoom) / 2));
    }

    private double toGuiX(double sx) {
        return (sx - guiScreenX()) / zoom;
    }

    private double toGuiY(double sy) {
        return (sy - guiScreenY()) / zoom;
    }

    private int toScreenX(double gx) {
        return guiScreenX() + (int) Math.round(gx * zoom);
    }

    private int toScreenY(double gy) {
        return guiScreenY() + (int) Math.round(gy * zoom);
    }

    private boolean inCanvas(double x, double y) {
        return x >= canvasX && y >= canvasY && x < canvasX + canvasW && y < canvasY + canvasH;
    }

    private void renderCanvas(GuiGraphicsExtractor g) {
        GuiDefinition gui = doc.gui();
        g.fill(canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, Theme.CANVAS_BG);
        g.enableScissor(canvasX, canvasY, canvasX + canvasW, canvasY + canvasH);
        int ox = guiScreenX(), oy = guiScreenY();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(ox, oy);
        pose.scale(zoom, zoom);
        GuiPainter.paint(g, gui, null, null);
        pose.popMatrix();

        // Raster über der GUI, damit es auch auf Flächen sichtbar bleibt
        int grid = GRIDS[gridIndex];
        if (showGrid && grid * zoom >= 4) {
            int gw = Math.round(gui.size.w * zoom), gh = Math.round(gui.size.h * zoom);
            for (int gx = grid, i = 1; gx < gui.size.w; gx += grid, i++) {
                int sx = ox + Math.round(gx * zoom);
                g.fill(sx, oy, sx + 1, oy + gh, (i * grid) % (grid * 4) == 0 ? Theme.GRID_MAJOR : Theme.GRID);
            }
            for (int gy = grid, i = 1; gy < gui.size.h; gy += grid, i++) {
                int sy = oy + Math.round(gy * zoom);
                g.fill(ox, sy, ox + gw, sy + 1, (i * grid) % (grid * 4) == 0 ? Theme.GRID_MAJOR : Theme.GRID);
            }
        }

        // Hover, Probleme, Auswahl – in Bildschirmpixeln, damit Linien bei jedem Zoom 1 px bleiben
        Element hover = popup == null && drag == Drag.NONE && inCanvas(ui.mx, ui.my) ? doc.elementAt(toGuiX(ui.mx), toGuiY(ui.my)) : null;
        for (Element e : gui.elements) {
            Rect r = e.rect;
            int sx = toScreenX(r.x), sy = toScreenY(r.y), sw = Math.max(1, Math.round(r.w * zoom)), sh = Math.max(1, Math.round(r.h * zoom));
            if (!doc.issuesOf(e.id).isEmpty()) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, Theme.ERROR);
            if (doc.selection().contains(e.id)) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, Theme.SELECTION);
            else if (e == hover) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, 0x80FFFFFF);
        }
        Element primary = doc.selection().size() == 1 ? doc.primary() : null;
        if (primary != null) {
            for (int[] h : handles(primary.rect)) {
                g.fill(h[0] - 2, h[1] - 2, h[0] + 2, h[1] + 2, Theme.SELECTION);
                g.outline(h[0] - 2, h[1] - 2, 4, 4, 0xFF0B1017);
            }
        }
        for (Snapping.Guide gd : guides) {
            if (gd.vertical()) {
                int sx = toScreenX(gd.pos());
                g.fill(sx, canvasY, sx + 1, canvasY + canvasH, Theme.GUIDE);
            } else {
                int sy = toScreenY(gd.pos());
                g.fill(canvasX, sy, canvasX + canvasW, sy + 1, Theme.GUIDE);
            }
        }
        if (drag == Drag.MARQUEE) {
            g.fill(marqueeX, marqueeY, marqueeX + marqueeW, marqueeY + marqueeH, 0x207BE0A3);
            g.outline(marqueeX, marqueeY, marqueeW, marqueeH, Theme.ACCENT);
        }
        if (gui.elements.isEmpty()) {
            Component hint = Tr.c("mygui.editor.canvas.empty");
            int hw = Math.min(canvasW - 20, 220);
            ui.wrapped(hint, canvasX + (canvasW - hw) / 2, oy + Math.round(gui.size.h * zoom) + 8, hw, Theme.TEXT_MUTED);
        }
        g.disableScissor();

        if (draft != null) renderDraftBanner(g);
    }

    private void renderDraftBanner(GuiGraphicsExtractor g) {
        int x = canvasX + 6, y = canvasY + 6, w = canvasW - 12, h = 20;
        g.fill(x, y, x + w, y + h, 0xF02E2A1A);
        g.outline(x, y, w, h, Theme.WARNING);
        ui.text(ui.clip(Tr.s("mygui.editor.draft.found"), w - 150), x + 6, y + 6, Theme.WARNING);
        ui.button(x + w - 140, y + 3, 70, 14, Tr.c("mygui.editor.draft.restore"), Ui.Kind.PRIMARY, true, null, () -> {
            doc.checkpoint();
            GuiDefinition restored = draft.gui();
            restored.id = doc.gui().id;
            doc.gui().title = restored.title;
            doc.gui().size = restored.size;
            doc.gui().background = restored.background;
            doc.gui().elements = restored.elements;
            doc.selection().clear();
            doc.revalidate();
            draft = null;
            inspectorDirty = true;
        });
        ui.button(x + w - 66, y + 3, 62, 14, Tr.c("mygui.editor.draft.discard"), Ui.Kind.GHOST, true, null, () -> deleteDraft(doc.gui().id));
    }

    /** Die 8 Ziehpunkte (Bildschirmkoordinaten): nw, n, ne, e, se, s, sw, w. */
    private int[][] handles(Rect r) {
        int x0 = toScreenX(r.x) - 1, y0 = toScreenY(r.y) - 1;
        int x1 = toScreenX(r.right()), y1 = toScreenY(r.bottom());
        int xm = (x0 + x1) / 2, ym = (y0 + y1) / 2;
        return new int[][]{{x0, y0}, {xm, y0}, {x1, y0}, {x1, ym}, {x1, y1}, {xm, y1}, {x0, y1}, {x0, ym}};
    }

    private void renderStatus(GuiGraphicsExtractor g) {
        int y = canvasY + canvasH;
        g.fill(canvasX, y, canvasX + canvasW, height, Theme.SURFACE);
        g.fill(canvasX, y, canvasX + canvasW, y + 1, Theme.LINE);
        String pos = "";
        if (inCanvas(ui.mx, ui.my)) pos = (int) Math.floor(toGuiX(ui.mx)) + ", " + (int) Math.floor(toGuiY(ui.my));
        Element p = doc.primary();
        if (p != null) pos = p.rect.x + ", " + p.rect.y + "  " + p.rect.w + "×" + p.rect.h;
        ui.text(pos, canvasX + 4, y + 2, Theme.TEXT_MUTED);
        int n = doc.issueCount();
        Component issues = n == 0 ? Tr.c("mygui.editor.status.ok") : Tr.c("mygui.editor.status.issues", n);
        int iw = font.width(issues);
        ui.text(issues, canvasX + canvasW - iw - 4, y + 2, n == 0 ? Theme.ACCENT : Theme.ERROR);
        String hint = ui.clip(Tr.s("mygui.editor.status.keys"), canvasW - iw - font.width(pos) - 24);
        ui.text(hint, canvasX + 12 + font.width(pos), y + 2, Theme.TEXT_DISABLED);
    }

    // ── Linke Seite: Palette und Ebenen ─────────────────────────────────────────

    private static String glyph(ElementType t) {
        return switch (t) {
            case PANEL -> "▭";
            case LABEL -> "T";
            case BUTTON -> "▣";
            case IMAGE -> "▨";
            case TOGGLE -> "☑";
            case SLIDER -> "⊷";
            case TEXT_INPUT -> "⌨";
        };
    }

    private void renderLeft(GuiGraphicsExtractor g) {
        int x = 0, y = Theme.TOOLBAR_H, w = Theme.LEFT_W;
        g.fill(x, y, x + w, height, Theme.SURFACE);
        g.fill(x + w - 1, y, x + w, height, Theme.LINE);
        ui.header(6, y + 6, w, Tr.c("mygui.editor.palette"));
        int ty = y + 18, tw = (w - 15) / 2;
        for (int i = 0; i < PALETTE.length; i++) {
            ElementType t = PALETTE[i];
            int tx = 5 + (i % 2) * (tw + 4), tyy = ty + (i / 2) * 20;
            boolean hov = ui.hover(tx, tyy, tw, 18) && popup == null;
            boolean can = doc.canAdd();
            g.fill(tx, tyy, tx + tw, tyy + 18, hov && can ? Theme.SURFACE_RAISED : Theme.SURFACE_SUNKEN);
            g.outline(tx, tyy, tw, 18, hov && can ? Theme.ACCENT : Theme.LINE);
            ui.text(glyph(t), tx + 4, tyy + 5, can ? Theme.ACCENT : Theme.TEXT_DISABLED);
            ui.text(ui.clip(Tr.s("mygui.element." + t.id()), tw - 18), tx + 14, tyy + 5, can ? Theme.TEXT : Theme.TEXT_DISABLED);
            if (hov) ui.tooltip(can ? Tr.c("mygui.element." + t.id() + ".tip") : Tr.c("mygui.editor.limit", Limits.MAX_ELEMENTS));
            if (can) ui.region(tx, tyy, tw, 18, e -> {
                drag = Drag.PALETTE;
                dragType = t;
                dragStartX = e.x();
                dragStartY = e.y();
            });
        }

        int ly = ty + ((PALETTE.length + 1) / 2) * 20 + 8;
        ui.separator(5, ly - 4, w - 10);
        ui.header(6, ly, w, Tr.c("mygui.editor.layers"));
        boolean any = !doc.selection().isEmpty();
        ui.button(w - 36, ly - 2, 14, 12, Component.literal("▲"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.forward"), () -> reorder(1));
        ui.button(w - 20, ly - 2, 14, 12, Component.literal("▼"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.backward"), () -> reorder(-1));
        int listY = ly + 13, listH = height - listY - 4;
        List<Element> els = doc.gui().elements;
        int rows = Math.max(1, listH / Theme.ROW_H);
        layerScroll = Math.max(0, Math.min(Math.max(0, els.size() - rows), layerScroll));
        if (els.isEmpty()) ui.wrapped(Tr.c("mygui.editor.layers.empty"), 6, listY + 2, w - 12, Theme.TEXT_DISABLED);
        g.enableScissor(0, listY, w, listY + listH);
        for (int i = 0; i < rows && i + layerScroll < els.size(); i++) {
            Element e = els.get(els.size() - 1 - (i + layerScroll)); // oberstes zuerst
            int ry = listY + i * Theme.ROW_H;
            boolean sel = doc.selection().contains(e.id);
            boolean hov = ui.hover(2, ry, w - 4, Theme.ROW_H) && popup == null;
            if (sel) g.fill(2, ry, w - 2, ry + Theme.ROW_H, Theme.ACCENT_BG);
            else if (hov) g.fill(2, ry, w - 2, ry + Theme.ROW_H, Theme.SURFACE_RAISED);
            ui.text(glyph(e.type), 6, ry + 3, sel ? Theme.ACCENT : Theme.TEXT_MUTED);
            ui.text(ui.clip(e.id, w - 30), 16, ry + 3, Theme.TEXT);
            if (!doc.issuesOf(e.id).isEmpty()) {
                g.fill(w - 10, ry + 5, w - 6, ry + 9, Theme.ERROR);
                if (hov) ui.tooltip(issueText(doc.issuesOf(e.id).get(0)));
            }
            ui.region(2, ry, w - 4, Theme.ROW_H, ev -> {
                doc.select(e.id, ev.hasShiftDown() || ev.hasControlDown());
                inspectorDirty = true;
            });
        }
        g.disableScissor();
    }

    private void reorder(int dir) {
        doc.checkpoint();
        doc.reorderSelected(dir);
        doc.dropCheckpointIfUnchanged();
    }

    // ── Rechte Seite: Eigenschaften ─────────────────────────────────────────────

    private void renderRight(GuiGraphicsExtractor g) {
        int x = width - Theme.RIGHT_W, y = Theme.TOOLBAR_H;
        g.fill(x, y, width, height, Theme.SURFACE);
        g.fill(x, y, x + 1, height, Theme.LINE);
        g.enableScissor(x, y, width, height);
        inspector(false);
        g.disableScissor();
        int viewH = height - y;
        if (inspectorContentH > viewH) {
            int barH = Math.max(10, viewH * viewH / inspectorContentH);
            int barY = y + (viewH - barH) * inspectorScroll / Math.max(1, inspectorContentH - viewH);
            g.fill(width - 3, barY, width - 1, barY + barH, Theme.LINE_STRONG);
        }
    }

    /**
     * Baut (build=true) oder zeichnet (build=false) den Eigenschaften-Bereich. Beide Durchläufe nutzen
     * dasselbe Layout, damit Textfelder und gezeichnete Beschriftungen exakt übereinander liegen.
     */
    private void inspector(boolean build) {
        Insp in = new Insp(build);
        Element e = doc.primary();
        int selCount = doc.selection().size();
        if (selCount > 1) {
            in.title(Tr.c("mygui.inspector.multi", selCount));
            in.group("align", Tr.c("mygui.inspector.group.align"));
            if (in.open("align")) {
                in.buttons(List.of(Tr.c("mygui.inspector.align.left"), Tr.c("mygui.inspector.align.hcenter"), Tr.c("mygui.inspector.align.right")),
                        List.of(() -> align(0), () -> align(1), () -> align(2)), -1);
                in.buttons(List.of(Tr.c("mygui.inspector.align.top"), Tr.c("mygui.inspector.align.vcenter"), Tr.c("mygui.inspector.align.bottom")),
                        List.of(() -> align(3), () -> align(4), () -> align(5)), -1);
            }
            in.gap();
            in.actionRow();
        } else if (e != null) {
            elementInspector(in, e);
        } else {
            guiInspector(in);
        }
        inspectorContentH = in.y + inspectorScroll - Theme.TOOLBAR_H + 8;
    }

    private void guiInspector(Insp in) {
        GuiDefinition gui = doc.gui();
        in.title(Tr.c("mygui.inspector.gui"));
        for (ValidationIssue i : doc.guiIssues()) in.issue(i);
        in.group("gui", Tr.c("mygui.inspector.group.gui"));
        if (in.open("gui")) {
            in.text("gui.id", Tr.c("mygui.prop.gui_id"), gui.id, 32, v -> {
                if (Ids.isValid(v)) {
                    gui.id = v;
                    return true;
                }
                return false;
            }, Tr.c("mygui.prop.gui_id.tip"));
            in.text("gui.title", Tr.c("mygui.prop.title"), gui.title, Limits.MAX_TITLE_LENGTH, v -> {
                gui.title = v;
                return true;
            }, null);
            in.pair("gui.w", Tr.c("mygui.prop.width"), gui.size.w, v -> resizeGui(v, gui.size.h),
                    "gui.h", Tr.c("mygui.prop.height"), gui.size.h, v -> resizeGui(gui.size.w, v));
        }
        in.group("bg", Tr.c("mygui.inspector.group.background"));
        if (in.open("bg")) {
            if (gui.background == null) gui.background = new GuiDefinition.Background();
            GuiDefinition.Background bg = gui.background;
            in.color("bg.color", Tr.c("mygui.prop.color"), bg.color, 0, v -> bg.color = v);
            in.color("bg.border", Tr.c("mygui.prop.border"), bg.border, 0, v -> bg.border = v);
            in.texture(Tr.c("mygui.prop.background_image"), bg.texture, h -> bg.texture = h);
        }
        in.gap();
        in.hint(Tr.c("mygui.inspector.gui.hint"));
    }

    private boolean resizeGui(int w, int h) {
        if (w < Limits.MIN_GUI_SIZE || h < Limits.MIN_GUI_SIZE || w > Limits.MAX_GUI_WIDTH || h > Limits.MAX_GUI_HEIGHT) return false;
        doc.resizeGui(w, h);
        return true;
    }

    private void elementInspector(Insp in, Element e) {
        ElementType t = e.type;
        in.title(Tr.c("mygui.element." + t.id()));
        for (ValidationIssue i : doc.issuesOf(e.id)) in.issue(i);

        in.group("layout", Tr.c("mygui.inspector.group.layout"));
        if (in.open("layout")) {
            in.text("el.id", Tr.c("mygui.prop.id"), e.id, 32, v -> doc.rename(e, v), Tr.c("mygui.prop.id.tip"));
            in.pair("el.x", Component.literal("X"), e.rect.x, v -> setRect(e, v, e.rect.y, e.rect.w, e.rect.h),
                    "el.y", Component.literal("Y"), e.rect.y, v -> setRect(e, e.rect.x, v, e.rect.w, e.rect.h));
            in.pair("el.w", Tr.c("mygui.prop.width"), e.rect.w, v -> setRect(e, e.rect.x, e.rect.y, v, e.rect.h),
                    "el.h", Tr.c("mygui.prop.height"), e.rect.h, v -> setRect(e, e.rect.x, e.rect.y, e.rect.w, v));
        }

        if (t.hasText()) {
            in.group("text", Tr.c("mygui.inspector.group.text"));
            if (in.open("text")) {
                in.text("el.text", Tr.c("mygui.prop.text"), e.text, Limits.MAX_TEXT_LENGTH, v -> {
                    e.text = v;
                    return true;
                }, null);
                if (t == ElementType.TEXT_INPUT) {
                    in.text("el.placeholder", Tr.c("mygui.prop.placeholder"), e.placeholder, Limits.MAX_TEXT_LENGTH, v -> {
                        e.placeholder = v.isEmpty() ? null : v;
                        return true;
                    }, null);
                }
                String align = StyleResolver.align(e);
                in.label(Tr.c("mygui.prop.align"));
                in.buttons(List.of(Tr.c("mygui.inspector.align.left"), Tr.c("mygui.inspector.align.hcenter"), Tr.c("mygui.inspector.align.right")),
                        List.of(() -> setStyle(s -> s.align = "left"), () -> setStyle(s -> s.align = "center"), () -> setStyle(s -> s.align = "right")),
                        switch (align) { case "center" -> 1; case "right" -> 2; default -> 0; });
                in.label(Tr.c("mygui.prop.scale"));
                in.buttons(List.of(Component.literal("1×"), Component.literal("2×")),
                        List.of(() -> setStyle(s -> s.scale = null), () -> setStyle(s -> s.scale = 2)), StyleResolver.scale(e) - 1);
                in.check(Tr.c("mygui.prop.shadow"), StyleResolver.shadow(e), () -> setStyle(s -> s.shadow = !StyleResolver.shadow(e) ? null : false));
            }
        }

        in.group("look", Tr.c("mygui.inspector.group.look"));
        if (in.open("look")) {
            Style s = e.style();
            if (t != ElementType.IMAGE) in.color("el.color", Tr.c("mygui.prop.color"), s.color, StyleResolver.defaultColor(t), v -> s.color = v);
            if (t == ElementType.BUTTON || t == ElementType.TOGGLE || t == ElementType.SLIDER)
                in.color("el.hoverColor", Tr.c("mygui.prop.hoverColor"), s.hoverColor, StyleResolver.hoverColor(e, null), v -> s.hoverColor = v);
            if (t.hasText()) in.color("el.textColor", Tr.c("mygui.prop.textColor"), s.textColor, 0xFFFFFFFF, v -> s.textColor = v);
            in.color("el.border", Tr.c("mygui.prop.border"), s.border, StyleResolver.defaultBorder(t), v -> s.border = v);
            if (t == ElementType.IMAGE || t == ElementType.BUTTON)
                in.texture(Tr.c(t == ElementType.IMAGE ? "mygui.prop.image" : "mygui.prop.icon"), s.icon, h -> s.icon = h);
        }

        if (t == ElementType.SLIDER || t == ElementType.TOGGLE) {
            in.group("widget", Tr.c("mygui.inspector.group.widget"));
            if (in.open("widget")) {
                if (t == ElementType.SLIDER) {
                    in.pair("el.min", Tr.c("mygui.prop.min"), e.min == null ? 0 : e.min.intValue(), v -> {
                        e.min = (double) v;
                        return true;
                    }, "el.max", Tr.c("mygui.prop.max"), e.max == null ? 100 : e.max.intValue(), v -> {
                        e.max = (double) v;
                        return true;
                    });
                    in.number("el.value", Tr.c("mygui.prop.value"), e.value == null ? 0 : e.value.intValue(), v -> {
                        e.value = (double) v;
                        return true;
                    });
                } else {
                    in.check(Tr.c("mygui.prop.checked"), Boolean.TRUE.equals(e.checked), () -> mutate(() -> e.checked = !Boolean.TRUE.equals(e.checked)));
                }
                in.hint(Tr.c("mygui.inspector.widget.hint"));
            }
        }

        if (t.isClickable()) {
            in.group("action", Tr.c("mygui.inspector.group.action"));
            if (in.open("action")) actionInspector(in, e);
        }

        in.group("player", Tr.c("mygui.inspector.group.player"));
        if (in.open("player")) {
            in.hint(Tr.c("mygui.inspector.player.hint"));
            for (String path : Style.PLAYER_EDITABLE) {
                if (path.equals("style.textColor") && !t.hasText()) continue;
                if (path.equals("style.hoverColor") && t != ElementType.BUTTON && t != ElementType.TOGGLE && t != ElementType.SLIDER) continue;
                if (path.equals("style.color") && t == ElementType.IMAGE) continue;
                boolean on = e.playerEditable.contains(path);
                in.check(Tr.c("mygui.prop." + path.substring(6)), on, () -> mutate(() -> {
                    if (on) e.playerEditable.remove(path);
                    else e.playerEditable.add(path);
                }));
            }
        }
        in.gap();
        in.actionRow();
    }

    private void actionInspector(Insp in, Element e) {
        ActionType type = e.action == null ? null : e.action.type;
        Component current = type == null ? Tr.c("mygui.action.none") : Tr.c("mygui.action." + type.name().toLowerCase(java.util.Locale.ROOT));
        in.label(Tr.c("mygui.prop.action_type"));
        in.dropdown(current, () -> {
            List<ListPopup.Option> opts = new ArrayList<>();
            opts.add(new ListPopup.Option(Tr.c("mygui.action.none"), () -> mutate(() -> e.action = null), type == null, false));
            for (ActionType at : ActionType.values()) {
                opts.add(new ListPopup.Option(Tr.c("mygui.action." + at.name().toLowerCase(java.util.Locale.ROOT)), () -> mutate(() -> {
                    String keep = e.action != null && e.action.type == at ? e.action.ref : null;
                    e.action = new Action(at, keep);
                }), type == at, false));
            }
            return opts;
        });
        if (type != null && type.needsRef()) {
            boolean gui = type == ActionType.OPEN_GUI;
            in.label(Tr.c(gui ? "mygui.prop.target_gui" : "mygui.prop.command"));
            Component refLabel = e.action.ref == null ? Tr.c("mygui.inspector.choose") : Component.literal(e.action.ref);
            in.dropdown(refLabel, () -> {
                List<ListPopup.Option> opts = new ArrayList<>();
                List<String> names = gui ? new ArrayList<>(serverGuis.keySet()) : actionNames;
                if (gui && !names.contains(doc.gui().id)) names.add(doc.gui().id);
                for (String n : names) {
                    String title = gui ? serverGuis.getOrDefault(n, "") : "";
                    Component label = title.isEmpty() ? Component.literal(n) : Component.literal(n + "  ").append(Component.literal(title).withColor(0xAEBED1));
                    opts.add(new ListPopup.Option(label, () -> mutate(() -> e.action.ref = n), n.equals(e.action.ref), false));
                }
                return opts;
            }, Tr.c(gui ? "mygui.inspector.no_guis" : "mygui.inspector.no_actions"));
            if (!gui) in.hint(Tr.c("mygui.inspector.command.hint"));
        }
    }

    private void align(int mode) {
        List<Element> sel = doc.selected();
        if (sel.size() < 2) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (Element e : sel) {
            minX = Math.min(minX, e.rect.x);
            minY = Math.min(minY, e.rect.y);
            maxX = Math.max(maxX, e.rect.right());
            maxY = Math.max(maxY, e.rect.bottom());
        }
        doc.checkpoint();
        for (Element e : sel) {
            Rect r = e.rect;
            switch (mode) {
                case 0 -> r.x = minX;
                case 1 -> r.x = (minX + maxX) / 2 - r.w / 2;
                case 2 -> r.x = maxX - r.w;
                case 3 -> r.y = minY;
                case 4 -> r.y = (minY + maxY) / 2 - r.h / 2;
                default -> r.y = maxY - r.h;
            }
        }
        doc.dropCheckpointIfUnchanged();
        doc.revalidate();
    }

    private boolean setRect(Element e, int x, int y, int w, int h) {
        if (w < 1 || h < 1) return false;
        e.rect.x = x;
        e.rect.y = y;
        e.rect.w = w;
        e.rect.h = h;
        doc.clamp(e.rect);
        return true;
    }

    private void setStyle(Consumer<Style> change) {
        Element e = doc.primary();
        if (e == null) return;
        mutate(() -> change.accept(e.style()));
    }

    /** Eine Änderung aus einem Knopf: Checkpoint, ändern, neu prüfen, Eigenschaften neu aufbauen. */
    private void mutate(Runnable change) {
        doc.checkpoint();
        editingField = null;
        change.run();
        doc.dropCheckpointIfUnchanged();
        doc.revalidate();
        inspectorDirty = true;
    }

    private void deleteSelected() {
        if (doc.selection().isEmpty()) return;
        mutate(doc::deleteSelected);
    }

    private void duplicateSelected() {
        if (doc.selection().isEmpty()) return;
        mutate(doc::duplicateSelected);
    }

    private Component issueText(ValidationIssue i) {
        return Tr.c(i.key(), i.args());
    }

    /** Layout-Helfer für den Eigenschaften-Bereich (siehe {@link #inspector(boolean)}). */
    private final class Insp {
        final boolean build;
        final int x = width - Theme.RIGHT_W + 6, w = Theme.RIGHT_W - 12;
        final int top = Theme.TOOLBAR_H, bottom = height;
        int y = Theme.TOOLBAR_H + 6 - inspectorScroll;

        Insp(boolean build) {
            this.build = build;
        }

        boolean visible(int h) {
            return y + h > top && y < bottom;
        }

        void title(Component c) {
            if (!build) ui.text(ui.clip(c.getString(), w), x, y, Theme.TEXT);
            y += 13;
        }

        void group(String id, Component c) {
            if (!build) {
                boolean hov = ui.hover(x - 2, y - 1, w + 4, 12) && popup == null;
                if (hov) ui.g.fill(x - 2, y - 1, x + w + 2, y + 11, Theme.SURFACE_RAISED);
                ui.text((COLLAPSED.contains(id) ? "▸ " : "▾ ") + c.getString(), x, y + 1, Theme.ACCENT);
                ui.region(x - 2, y - 1, w + 4, 12, e -> {
                    if (!COLLAPSED.remove(id)) COLLAPSED.add(id);
                    inspectorDirty = true;
                });
            }
            y += 14;
        }

        boolean open(String id) {
            return !COLLAPSED.contains(id);
        }

        void gap() {
            y += 6;
        }

        void label(Component c) {
            if (!build) ui.text(ui.clip(c.getString(), w), x, y, Theme.TEXT_MUTED);
            y += 10;
        }

        void hint(Component c) {
            int h = ui.wrappedHeight(c, w);
            if (!build && visible(h)) ui.wrapped(c, x, y, w, Theme.TEXT_DISABLED);
            y += h + 2;
        }

        void issue(ValidationIssue i) {
            Component c = Component.literal("⚠ ").append(issueText(i));
            int h = ui.wrappedHeight(c, w - 6) + 4;
            if (!build && visible(h)) {
                ui.g.fill(x - 2, y - 1, x + w + 2, y + h - 1, Theme.ERROR_BG);
                ui.wrapped(c, x + 1, y + 1, w - 6, Theme.ERROR);
            }
            y += h + 2;
        }

        /** Textfeld; {@code apply} gibt false zurück, wenn der Wert ungültig ist (Feld wird rot). */
        void text(String key, Component label, String value, int maxLen, Function<String, Boolean> apply, Component tip) {
            label(label);
            if (build) {
                EditBox box = box(key, x, y, w, value == null ? "" : value, maxLen, label);
                box.setResponder(v -> edit(key, box, () -> apply.apply(v)));
            } else if (tip != null && ui.hover(x, y - 10, w, 10)) {
                ui.tooltip(tip);
            }
            y += Theme.FIELD_H + 4;
        }

        void number(String key, Component label, int value, Function<Integer, Boolean> apply) {
            label(label);
            if (build) numberBox(key, x, w, value, label, apply);
            y += Theme.FIELD_H + 4;
        }

        void pair(String k1, Component l1, int v1, Function<Integer, Boolean> a1, String k2, Component l2, int v2, Function<Integer, Boolean> a2) {
            int half = (w - 6) / 2;
            if (!build) {
                ui.text(l1, x, y, Theme.TEXT_MUTED);
                ui.text(l2, x + half + 6, y, Theme.TEXT_MUTED);
            }
            y += 10;
            if (build) {
                numberBox(k1, x, half, v1, l1, a1);
                numberBox(k2, x + half + 6, half, v2, l2, a2);
            }
            y += Theme.FIELD_H + 4;
        }

        private void numberBox(String key, int bx, int bw, int value, Component label, Function<Integer, Boolean> apply) {
            EditBox box = box(key, bx, y, bw, String.valueOf(value), 6, label);
            box.setResponder(v -> edit(key, box, () -> {
                try {
                    return apply.apply(Integer.parseInt(v.trim()));
                } catch (NumberFormatException ex) {
                    return false;
                }
            }));
        }

        /** Farbe: Farbfeld (öffnet Palette) + Hex-Eingabe. Leer = Standard. */
        void color(String key, Component label, String value, int fallback, Consumer<String> set) {
            label(label);
            int sw = 14;
            if (build) {
                EditBox box = box(key, x + sw + 4, y, w - sw - 4, value == null ? "" : value, 9, label);
                box.setHint(Component.literal(Colors.format(fallback)).withColor(0x6B7C90));
                box.setResponder(v -> edit(key, box, () -> {
                    if (v.isBlank()) {
                        set.accept(null);
                        return true;
                    }
                    String hex = v.startsWith("#") ? v : "#" + v;
                    if (!Colors.isValid(hex)) return false;
                    set.accept(hex.toUpperCase(java.util.Locale.ROOT));
                    return true;
                }));
            } else if (visible(sw)) {
                int shown = Colors.isValid(value) ? Colors.parse(value, fallback) : fallback;
                ui.swatch(x, y, sw, Theme.FIELD_H, shown);
                if (ui.hover(x, y, sw, Theme.FIELD_H)) ui.tooltip(Tr.c("mygui.color.pick"));
                int sy = y;
                ui.region(x, y, sw, Theme.FIELD_H, e -> popup = new ColorPopup(x - 100, sy + 16, width, height, List.of(key.startsWith("bg.") ? "style.color" : "style." + key.substring(3)),
                        key.startsWith("bg.") ? "style.color" : "style." + key.substring(3), shown, (p, c) -> {
                    mutate(() -> set.accept(c == null ? null : Colors.format(c)));
                }, () -> popup = null, true));
            }
            y += Theme.FIELD_H + 4;
        }

        void texture(Component label, String hash, Consumer<String> set) {
            label(label);
            if (!build && visible(16)) {
                int bw = w - 20;
                ui.button(x, y, bw, 14, Tr.c(hash == null ? "mygui.prop.image.choose" : "mygui.prop.image.change"), Ui.Kind.NORMAL, true,
                        Tr.c("mygui.prop.image.tip"), () -> minecraft.gui.setScreen(new ImageConverterScreen(EditorScreen.this, h -> mutate(() -> set.accept(h)))));
                ui.button(x + bw + 4, y, 16, 14, Component.literal("✕"), Ui.Kind.GHOST, hash != null, Tr.c("mygui.prop.image.remove"), () -> mutate(() -> set.accept(null)));
            }
            y += 18;
        }

        void check(Component label, boolean value, Runnable toggle) {
            if (!build && visible(11)) ui.checkbox(x, y, w, label, value, toggle);
            y += 13;
        }

        void buttons(List<Component> labels, List<Runnable> actions, int selected) {
            int n = labels.size(), bw = (w - (n - 1) * 3) / n;
            if (!build && visible(14)) {
                for (int i = 0; i < n; i++)
                    ui.button(x + i * (bw + 3), y, bw, 14, labels.get(i), i == selected ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, true, null, actions.get(i));
            }
            y += 18;
        }

        void dropdown(Component current, java.util.function.Supplier<List<ListPopup.Option>> options) {
            dropdown(current, options, null);
        }

        void dropdown(Component current, java.util.function.Supplier<List<ListPopup.Option>> options, Component empty) {
            if (!build && visible(14)) {
                int dy = y;
                boolean hov = ui.hover(x, y, w, 14) && popup == null;
                ui.g.fill(x, y, x + w, y + 14, hov ? Theme.SURFACE_RAISED : Theme.SURFACE_SUNKEN);
                ui.g.outline(x, y, w, 14, hov ? Theme.ACCENT : Theme.LINE);
                ui.text(ui.clip(current.getString(), w - 16), x + 4, y + 3, Theme.TEXT);
                ui.text("▾", x + w - 9, y + 3, Theme.TEXT_MUTED);
                ui.region(x, y, w, 14, e -> popup = new ListPopup(x, dy + 15, w, width, height, options.get(), empty, () -> popup = null, ui));
            }
            y += 18;
        }

        void actionRow() {
            int bw = (w - 3) / 2;
            if (!build && visible(14)) {
                ui.button(x, y, bw, 14, Tr.c("mygui.editor.duplicate"), Ui.Kind.NORMAL, true, Tr.c("mygui.editor.duplicate.tip"), EditorScreen.this::duplicateSelected);
                ui.button(x + bw + 3, y, bw, 14, Tr.c("mygui.editor.delete"), Ui.Kind.DANGER, true, Tr.c("mygui.editor.delete.tip"), EditorScreen.this::deleteSelected);
            }
            y += 18;
        }

        private EditBox box(String key, int bx, int by, int bw, String value, int maxLen, Component narration) {
            EditBox box = new EditBox(font, bx, by, bw, Theme.FIELD_H, narration);
            box.setMaxLength(maxLen);
            box.setValue(value);
            box.setVisible(by >= top && by + Theme.FIELD_H <= bottom);
            fields.put(key, box);
            addRenderableWidget(box);
            return box;
        }
    }

    /** Eingabe in einem Feld: ein Undo-Schritt pro Feld-Bearbeitung, ungültige Werte rot. */
    private void edit(String key, EditBox box, java.util.function.Supplier<Boolean> apply) {
        if (syncing || doc == null) return;
        if (!key.equals(editingField)) {
            doc.checkpoint();
            editingField = key;
        }
        boolean ok = apply.get();
        box.setTextColor(ok ? 0xFFE0E0E0 : Theme.ERROR);
        doc.revalidate();
    }

    /** Werte nach Ziehen auf der Fläche in die Felder übernehmen, ohne Undo-Schritte auszulösen. */
    private void syncFields() {
        Element e = doc == null ? null : doc.primary();
        if (e == null || doc.selection().size() != 1) return;
        syncing = true;
        set("el.x", e.rect.x);
        set("el.y", e.rect.y);
        set("el.w", e.rect.w);
        set("el.h", e.rect.h);
        syncing = false;
    }

    private void set(String key, int v) {
        EditBox b = fields.get(key);
        if (b != null && !b.isFocused()) b.setValue(String.valueOf(v));
    }

    // ── Eingabe ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (popup != null) {
            boolean modal = popup.modal();
            if (!ui.click(event) && !modal) popup = null;
            return true;
        }
        if (ui.click(event)) {
            if (getFocused() instanceof EditBox b && !(ui.topLayerAt(event.x(), event.y()) >= 0 && inRight(event.x()))) b.setFocused(false);
            return true;
        }
        if (doc == null) return super.mouseClicked(event, doubleClick);
        if (inRight(event.x())) return super.mouseClicked(event, doubleClick);
        if (!inCanvas(event.x(), event.y())) return super.mouseClicked(event, doubleClick);
        setFocused(null);
        editingField = null;
        canvasClick(event, doubleClick);
        return true;
    }

    private boolean inRight(double x) {
        return doc != null && x >= width - Theme.RIGHT_W;
    }

    private void canvasClick(MouseButtonEvent event, boolean doubleClick) {
        double gx = toGuiX(event.x()), gy = toGuiY(event.y());
        boolean additive = event.hasShiftDown() || event.hasControlDown();
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            Element e = doc.elementAt(gx, gy);
            if (e != null && !doc.selection().contains(e.id)) {
                doc.select(e.id, false);
                inspectorDirty = true;
            }
            openContextMenu((int) event.x(), (int) event.y(), e != null);
            return;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return;
        dragStartX = event.x();
        dragStartY = event.y();

        // Ziehpunkte der Einzelauswahl haben Vorrang
        Element primary = doc.selection().size() == 1 ? doc.primary() : null;
        if (primary != null) {
            int[][] hs = handles(primary.rect);
            for (int i = 0; i < hs.length; i++) {
                if (Math.abs(event.x() - hs[i][0]) <= 3 && Math.abs(event.y() - hs[i][1]) <= 3) {
                    startDrag(Drag.RESIZE);
                    dragHandle = i;
                    return;
                }
            }
        }
        Element e = doc.elementAt(gx, gy);
        if (e != null) {
            if (additive) doc.select(e.id, true);
            else if (!doc.selection().contains(e.id)) doc.select(e.id, false);
            inspectorDirty = true;
            if (doubleClick && e.type.hasText()) {
                COLLAPSED.remove("text");
                pendingFocus = "el.text";
            }
            if (doc.selection().contains(e.id)) startDrag(Drag.MOVE);
        } else {
            if (!additive) doc.select(null, false);
            inspectorDirty = true;
            drag = Drag.MARQUEE;
            marqueeX = (int) event.x();
            marqueeY = (int) event.y();
            marqueeW = marqueeH = 0;
        }
    }

    private String pendingFocus;

    private void startDrag(Drag kind) {
        doc.checkpoint();
        drag = kind;
        dragOrigins.clear();
        for (Element e : doc.selected()) dragOrigins.put(e.id, new Rect(e.rect.x, e.rect.y, e.rect.w, e.rect.h));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (doc == null || drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
        int grid = event.hasAltDown() ? 1 : GRIDS[gridIndex];
        double ddx = (event.x() - dragStartX) / zoom, ddy = (event.y() - dragStartY) / zoom;
        switch (drag) {
            case MOVE -> {
                Element p = doc.primary();
                Rect o = p == null ? null : dragOrigins.get(p.id);
                if (o == null) return true;
                Rect moved = new Rect(o.x + (int) Math.round(ddx), o.y + (int) Math.round(ddy), o.w, o.h);
                List<Rect> others = new ArrayList<>();
                for (Element e : doc.gui().elements) if (!doc.selection().contains(e.id)) others.add(e.rect);
                int mx, my;
                if (event.hasAltDown()) {
                    mx = moved.x;
                    my = moved.y;
                    guides = List.of();
                } else {
                    Snapping.Result r = Snapping.snap(moved, others, doc.gui().size.w, doc.gui().size.h, grid);
                    mx = r.x();
                    my = r.y();
                    guides = r.guides();
                }
                int offX = mx - o.x, offY = my - o.y;
                for (Element e : doc.selected()) {
                    Rect orig = dragOrigins.get(e.id);
                    if (orig == null) continue;
                    e.rect.x = orig.x + offX;
                    e.rect.y = orig.y + offY;
                    doc.clamp(e.rect);
                }
            }
            case RESIZE -> {
                Element p = doc.primary();
                Rect o = p == null ? null : dragOrigins.get(p.id);
                if (o == null) return true;
                int x0 = o.x, y0 = o.y, x1 = o.right(), y1 = o.bottom();
                int h = dragHandle;
                if (h == 0 || h == 6 || h == 7) x0 = Snapping.toGrid(o.x + (int) Math.round(ddx), grid);
                if (h == 2 || h == 3 || h == 4) x1 = Snapping.toGrid(o.right() + (int) Math.round(ddx), grid);
                if (h == 0 || h == 1 || h == 2) y0 = Snapping.toGrid(o.y + (int) Math.round(ddy), grid);
                if (h == 4 || h == 5 || h == 6) y1 = Snapping.toGrid(o.bottom() + (int) Math.round(ddy), grid);
                x0 = Math.max(0, Math.min(x0, x1 - 2));
                y0 = Math.max(0, Math.min(y0, y1 - 2));
                x1 = Math.min(doc.gui().size.w, Math.max(x1, x0 + 2));
                y1 = Math.min(doc.gui().size.h, Math.max(y1, y0 + 2));
                p.rect.x = x0;
                p.rect.y = y0;
                p.rect.w = x1 - x0;
                p.rect.h = y1 - y0;
            }
            case MARQUEE -> {
                int ax = (int) dragStartX, ay = (int) dragStartY, bx = (int) event.x(), by = (int) event.y();
                marqueeX = Math.min(ax, bx);
                marqueeY = Math.min(ay, by);
                marqueeW = Math.abs(bx - ax);
                marqueeH = Math.abs(by - ay);
                Set<String> keep = event.hasShiftDown() ? new HashSet<>(doc.selection()) : Set.of();
                doc.selection().clear();
                doc.selection().addAll(keep);
                double gx0 = toGuiX(marqueeX), gy0 = toGuiY(marqueeY), gx1 = toGuiX(marqueeX + marqueeW), gy1 = toGuiY(marqueeY + marqueeH);
                for (Element e : doc.gui().elements) {
                    Rect r = e.rect;
                    if (r.x < gx1 && r.right() > gx0 && r.y < gy1 && r.bottom() > gy0) doc.selection().add(e.id);
                }
                inspectorDirty = true;
            }
            default -> {}
        }
        syncFields();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (doc != null) {
            switch (drag) {
                case MOVE, RESIZE -> {
                    doc.dropCheckpointIfUnchanged();
                    doc.revalidate();
                    syncFields();
                }
                case PALETTE -> {
                    boolean moved = Math.abs(event.x() - dragStartX) > 3 || Math.abs(event.y() - dragStartY) > 3;
                    if (dragType != null && doc.canAdd()) {
                        int gx, gy;
                        if (moved && inCanvas(event.x(), event.y())) {
                            gx = Snapping.toGrid((int) Math.round(toGuiX(event.x())), GRIDS[gridIndex]);
                            gy = Snapping.toGrid((int) Math.round(toGuiY(event.y())), GRIDS[gridIndex]);
                        } else if (!moved) {
                            gx = doc.gui().size.w / 2;
                            gy = doc.gui().size.h / 2;
                        } else {
                            gx = gy = -1;
                        }
                        if (gx >= 0) {
                            ElementType t = dragType;
                            mutate(() -> doc.add(t, gx, gy, t.hasText() ? Tr.s("mygui.element." + t.id() + ".default") : null));
                        }
                    }
                }
                default -> {}
            }
        }
        drag = Drag.NONE;
        dragType = null;
        guides = List.of();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        if (doc == null) return super.mouseScrolled(x, y, scrollX, scrollY);
        if (inCanvas(x, y)) {
            stepZoom(scrollY > 0 ? 1 : -1);
            return true;
        }
        if (x < Theme.LEFT_W) {
            layerScroll -= (int) Math.signum(scrollY);
            return true;
        }
        if (inRight(x)) {
            int viewH = height - Theme.TOOLBAR_H;
            int max = Math.max(0, inspectorContentH - viewH);
            int next = Math.max(0, Math.min(max, inspectorScroll - (int) Math.round(scrollY * 18)));
            if (next != inspectorScroll) {
                inspectorScroll = next;
                inspectorDirty = true;
            }
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    private void openContextMenu(int x, int y, boolean onElement) {
        List<ListPopup.Option> opts = new ArrayList<>();
        if (onElement) {
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.duplicate"), this::duplicateSelected));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.copy"), doc::copy));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.forward"), () -> reorder(1)));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.backward"), () -> reorder(-1)));
        }
        if (doc.hasClipboard()) opts.add(new ListPopup.Option(Tr.c("mygui.editor.paste"), () -> mutate(doc::paste)));
        if (onElement) opts.add(new ListPopup.Option(Tr.c("mygui.editor.delete"), this::deleteSelected, false, true));
        if (opts.isEmpty()) return;
        popup = new ListPopup(x, y, 90, width, height, opts, null, () -> popup = null, ui);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null) {
            if (event.isEscape()) popup = null;
            return true;
        }
        boolean ctrl = event.hasControlDown();
        int k = event.shortcutKey();
        if (doc == null) {
            if (event.isEscape()) {
                onClose();
                return true;
            }
            return super.keyPressed(event);
        }
        if (ctrl && k == 's') {
            save();
            return true;
        }
        // Tippen in einem Feld hat Vorrang; Esc verlässt das Feld
        if (getFocused() instanceof EditBox box && box.isFocused()) {
            if (event.isEscape() || event.isConfirmation()) {
                setFocused(null);
                box.setFocused(false);
                editingField = null;
                return true;
            }
            return super.keyPressed(event);
        }
        if (ctrl && (k == 'y' || (k == 'z' && event.hasShiftDown()))) {
            redo();
            return true;
        }
        if (ctrl && k == 'z') {
            undo();
            return true;
        }
        if (ctrl && k == 'd') {
            duplicateSelected();
            return true;
        }
        if (event.isCopy()) {
            doc.copy();
            return true;
        }
        if (event.isPaste()) {
            mutate(doc::paste);
            return true;
        }
        if (event.isSelectAll()) {
            doc.selectAll();
            inspectorDirty = true;
            return true;
        }
        if (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE) {
            deleteSelected();
            return true;
        }
        if (k == 'p') {
            preview();
            return true;
        }
        if (k == 'g') {
            showGrid = !showGrid;
            return true;
        }
        int step = event.hasShiftDown() ? 10 : 1;
        int dx = event.isLeft() ? -step : event.isRight() ? step : 0;
        int dy = event.isUp() ? -step : event.isDown() ? step : 0;
        if ((dx != 0 || dy != 0) && !doc.selection().isEmpty()) {
            // Schnelle Pfeil-Folgen ergeben einen Undo-Schritt
            long now = System.currentTimeMillis();
            if (now - lastNudge > 800) doc.checkpoint();
            lastNudge = now;
            doc.moveSelected(dx, dy);
            syncFields();
            return true;
        }
        if (event.isEscape()) {
            if (!doc.selection().isEmpty()) {
                doc.select(null, false);
                inspectorDirty = true;
                return true;
            }
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        if (pendingFocus != null && !inspectorDirty) {
            EditBox b = fields.get(pendingFocus);
            if (b != null && b.isVisible()) {
                setFocused(b);
                b.setFocused(true);
                b.moveCursorToEnd(false);
            }
            pendingFocus = null;
        }
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        // Bild direkt auf den Editor ziehen: öffnet den Konverter für das gewählte Element bzw. den Hintergrund
        if (doc == null || files.isEmpty()) return;
        Element e = doc.primary();
        Consumer<String> target;
        if (e != null && (e.type == ElementType.IMAGE || e.type == ElementType.BUTTON)) target = h -> e.style().icon = h;
        else if (e == null) target = h -> {
            if (doc.gui().background == null) doc.gui().background = new GuiDefinition.Background();
            doc.gui().background.texture = h;
        };
        else {
            Toasts.info(Tr.c("mygui.editor.drop.hint"));
            return;
        }
        ImageConverterScreen conv = new ImageConverterScreen(this, h -> mutate(() -> target.accept(h)));
        minecraft.gui.setScreen(conv);
        conv.onFilesDrop(files);
    }
}
