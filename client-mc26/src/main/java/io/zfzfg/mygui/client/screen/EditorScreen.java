package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.MyGuiClient;
import io.zfzfg.mygui.client.core.BindFields;
import io.zfzfg.mygui.client.core.BlockStore;
import io.zfzfg.mygui.client.core.DraftStore;
import io.zfzfg.mygui.client.core.CallArgs;
import io.zfzfg.mygui.client.core.EditLocks;
import io.zfzfg.mygui.client.core.CommandSearch;
import io.zfzfg.mygui.client.core.ValueCatalog;
import io.zfzfg.mygui.client.core.EditorState;
import io.zfzfg.mygui.common.PreviewView;
import io.zfzfg.mygui.client.core.Snapping;
import io.zfzfg.mygui.client.core.SegmentedButtonLayout;
import io.zfzfg.mygui.client.core.Skin;
import io.zfzfg.mygui.client.core.StartLayout;
import io.zfzfg.mygui.client.core.StyleResolver;
import io.zfzfg.mygui.client.core.Templates;
import io.zfzfg.mygui.client.core.EditorSettings;
import io.zfzfg.mygui.client.core.TextureCarry;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.core.ToolbarLayout;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.render.GuiPainter;
import io.zfzfg.mygui.client.render.Sounds;
import io.zfzfg.mygui.client.render.TextureLoader;
import io.zfzfg.mygui.client.ui.ColorPopup;
import io.zfzfg.mygui.client.ui.CommandPalette;
import io.zfzfg.mygui.client.ui.HelpPopup;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.ListPopup;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.SuggestPopup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.StackLayout;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.MenuKey;
import net.minecraft.locale.Language;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
public final class EditorScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private static EditorScreen active;

    private static final ElementType[] PALETTE = ElementType.values();
    private static final int MAX_SHOWN_NOTES = 6;
    private static final java.util.Set<String> seenUpdates = new java.util.HashSet<>();
    private static final int[] GRIDS = EditorSettings.GRID_SIZES;
    private static final float[] ZOOMS = {0.5f, 1f, 1.5f, 2f, 3f};
    private static final Set<String> COLLAPSED = new HashSet<>();
    private static final int DRAFT_INTERVAL_TICKS = 30 * 20;
    private static final int[][] SIZE_PRESETS = {{176, 166}, {256, 166}, {320, 200}, {512, 320}};
    private static final long DOUBLE_CLICK_MS = 350;

    private final Ui ui = new Ui();
    private final String initialGui;
    private EditorState doc;
    private boolean loading;

    // Server-Listen (für Auswahl von Ziel-GUI und Aktion)
    private final Map<String, String> serverGuis = new LinkedHashMap<>();
    private final List<String> actionNames = new ArrayList<>();
    private final List<JsonObject> actionInfo = new ArrayList<>();
    private ValueCatalog catalog = ValueCatalog.EMPTY;
    private String resolveRequest;
    /** Open while a placeholder is being typed. Not {@link #popup}, because the field has to keep receiving keys. */
    private SuggestPopup valueSuggest;
    private EditBox valueSuggestBox;
    private final List<String> commandNames = new ArrayList<>();
    private final List<JsonObject> guiRows = new ArrayList<>();
    private final Set<String> baselineConsole = new HashSet<>();
    private String loadRequest, saveRequest, suggestRequest;
    /** Exact JSON of the save upload in flight. Its acknowledgement marks only this snapshot as saved, so edits made during the flight stay dirty. */
    private String pendingSaveJson;
    private boolean saving;
    /** Images the server lacked on the last save that this client still has cached. They go up one by one, then the save runs again. */
    private final java.util.ArrayDeque<String> carryQueue = new java.util.ArrayDeque<>();
    private String carryHash, carryRequest;
    /** {@link System#nanoTime()} deadline for the next carried image. Monotonic, so a backwards wall-clock step cannot stall the queue. */
    private long carryNextAt;
    /** One carry per save the creator starts, so an image the server keeps refusing can't loop. */
    private boolean carryTried, carryRetry;
    /** What the save that started the carry had settled: a forced overwrite and the console commands confirmed for it. */
    private boolean carryForce;
    private List<String> carryConsole = List.of();
    private int docVersion, latestVersion, releasedVersion, baseVersion;
    private String versionMessage = "";
    private boolean showActionMore;
    private boolean pendingRelease;
    private boolean pendingForce;
    private boolean consoleConfirmed;
    /** The console-command confirmation while it is showing, so Esc (which bypasses its cancel action) can drop a pending force overwrite. */
    private ConfirmDialog consoleConfirm;
    private boolean routedToList;
    /** The plugin behind the open GUI, null on a normal one. */
    private String provider;
    private boolean providerActive, oldBase;
    private long lastLockToast;
    private boolean dragWarned;

    // Layout
    private int canvasX, canvasY, canvasW, canvasH;
    private float zoom = 1;
    private int gridIndex = EditorLook.settings().gridIndex();
    private boolean showGrid = EditorLook.settings().showGrid;
    private int layerScroll, inspectorScroll, inspectorContentH;

    // Ziehen
    private enum Drag { NONE, MOVE, RESIZE, MARQUEE, PALETTE, PAN, LAYER }
    private Drag drag = Drag.NONE;
    private double dragStartX, dragStartY;
    private final Map<String, Rect> dragOrigins = new HashMap<>();
    private int dragHandle;
    private ElementType dragType;
    private int marqueeX, marqueeY, marqueeW, marqueeH;
    /** Selection before a marquee drag; a Shift drag rebuilds from it plus the current rectangle only. */
    private final Set<String> marqueeKeep = new HashSet<>();
    private List<Snapping.Guide> guides = List.of();
    private long lastNudge;
    private int panX, panY, panStartX, panStartY;
    private boolean spaceHeld;
    private String layerFilter = "";
    private String layerDragId, lastLayerClick;
    private long lastLayerClickTime;
    private int layerDropIndex = -1;

    private Popup popup;

    /** A field or a popup is using the keyboard. A menu key waits. */
    public boolean menuKeyBlocked() {
        return popup != null || getFocused() instanceof EditBox;
    }
    private boolean inspectorDirty = true;
    private boolean syncing;
    private String editingField;
    private final Map<String, EditBox> fields = new HashMap<>();
    /** Invalid text per edit scope, kept across rebuilds from a resize or another screen; absent while the field follows the model. */
    private final Map<String, String> invalidFields = new HashMap<>();
    private EditBox newIdField;
    /** Typed start-screen id, null while untouched so the field follows the suggestion on rebuilds. */
    private String newIdText;
    private GuiDefinition draft;
    private int draftTicks;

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
        applyLook();
        active = this;
        if (serverGuis.isEmpty() && actionNames.isEmpty()) ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
        if (doc == null && initialGui != null && loadRequest == null && !loading) load(initialGui);
        if (doc != null) fitZoom();
        inspectorDirty = true;
    }

    /**
     * Screen.init only runs once. When this screen comes back from the preview or the settings, or the window
     * resizes, the game calls this instead, and the preview has switched to the player look in between.
     */
    @Override
    protected void repositionElements() {
        applyLook();
        if (doc != null) clampPan();
        inspectorDirty = true;
    }

    private void applyLook() {
        EditorLook.enter(this);
        syncCanvasTop();
    }

    /** Canvas below the toolbar; the toolbar gets a second row on narrow screens. */
    private void syncCanvasTop() {
        canvasX = Theme.LEFT_W;
        canvasY = toolbarHeightPx();
        canvasW = width - Theme.LEFT_W - Theme.RIGHT_W;
        canvasH = height - toolbarHeightPx() - 12;
    }

    @Override
    public void removed() {
        // active stays set: the preview and the converter return here.
        // The Space release is delivered to the next screen, so a held pan must not survive the return.
        spaceHeld = false;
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
                // Only the current document is discarded here. A draft still waiting on the
                // banner was never restored, so it stays on disk and is offered again next time.
                if (draft == null) deleteDraft(doc.gui().id);
                super.onClose();
            }, () -> popup = null);
            return;
        }
        super.onClose();
    }

    private void fitZoom() {
        GuiDefinition g = doc.gui();
        zoom = 0.5f;
        panX = panY = 0;
        for (float z : ZOOMS) if (g.size.w * z <= canvasW - 24 && g.size.h * z <= canvasH - 24) zoom = z;
    }

    private void load(String id) {
        loadVersion(id, 0);
    }

    /** Opens a GUI from the list. The load reply is handled once this screen is showing again. */
    public void openFromList(String id) {
        load(id);
    }

    /** Loads one version into the editor. Saving stores it as a new version on top. */
    public void loadVersion(String id, int version) {
        loading = true;
        JsonObject b = new JsonObject();
        b.addProperty("gui", id);
        if (version > 0) b.addProperty("version", version);
        loadRequest = ClientSession.request(Protocol.EDITOR_LOAD, b);
    }

    private void openDocument(GuiDefinition gui) {
        doc = new EditorState(gui);
        doc.setValidators(
                () -> !ClientSession.isConnected() || ClientSession.isPapiEnabled(),
                id -> !ClientSession.isConnected() || ClientSession.allowedPapi().isEmpty() || ClientSession.allowedPapi().contains("*") || ClientSession.allowedPapi().contains(id.toLowerCase(java.util.Locale.ROOT)),
                id -> !ClientSession.isConnected() || ClientSession.availableDataSources().contains(id)
        );
        loading = false;
        popup = null;
        consoleConfirm = null;
        invalidFields.clear();
        syncCanvasTop();
        fitZoom();
        inspectorScroll = layerScroll = 0;
        inspectorDirty = true;
        draft = drafts().read(gui.id, doc.gui());
        docVersion = latestVersion = releasedVersion = baseVersion = 0;
        versionMessage = "";
        provider = null;
        providerActive = oldBase = false;
        captureBaseline();
    }

    /** After a reset the open copy is out of date, and the creator confirmed losing it. */
    public void onGuiReset(String id) {
        if (doc == null || !doc.gui().id.equals(id)) return;
        doc.markSaved();
        deleteDraft(id);
        load(id);
    }

    // ── Netzwerk ────────────────────────────────────────────────────────────────

    @Override
    public void onEnvelope(Envelope env) {
        switch (env.type()) {
            case Protocol.EDITOR_LIST_RESULT -> {
                ClientSession.applyRights(env);
                syncCanvasTop();
                serverGuis.clear();
                guiRows.clear();
                for (JsonElement e : env.arr("guis")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject o = e.getAsJsonObject();
                    serverGuis.put(o.get("id").getAsString(), o.has("title") ? o.get("title").getAsString() : "");
                    guiRows.add(o);
                }
                actionNames.clear();
                actionInfo.clear();
                for (JsonElement e : env.arr("actionInfo")) if (e.isJsonObject()) {
                    actionInfo.add(e.getAsJsonObject());
                    actionNames.add(e.getAsJsonObject().get("name").getAsString());
                }
                commandNames.clear();
                for (JsonElement e : env.arr("commands")) if (e.isJsonPrimitive()) commandNames.add(e.getAsString());
                catalog = ValueCatalog.of(env.obj("catalog"));
                // Notes about plugin actions depend on it and change the inspector's layout
                inspectorDirty = true;
                if (!ClientSession.isCreator() && ClientSession.canManage() && doc == null && !routedToList) {
                    routedToList = true;
                    minecraft.gui.setScreen(new GuiListScreen(this));
                }
            }
            case Protocol.EDITOR_RESOLVE_RESULT -> {
                if (!env.id().equals(resolveRequest) || doc == null) return;
                resolveRequest = null;
                Map<String, String> real = new HashMap<>(catalog.samples());
                JsonObject values = env.obj("values");
                if (values != null) for (var entry : values.entrySet()) if (entry.getValue().isJsonPrimitive()) real.put(entry.getKey(), entry.getValue().getAsString());
                minecraft.gui.setScreen(new PlayerGuiScreen(PreviewView.sample(doc.gui(), real), new JsonObject(), false, this));
            }
            case Protocol.EDITOR_LOAD_RESULT -> {
                showUpdateNotes(env);
                if (!env.id().equals(loadRequest)) return;
                loadRequest = null;
                try {
                    openDocument(GuiCodec.fromTree(env.obj("gui")));
                    docVersion = env.integer("version", 0);
                    latestVersion = env.integer("latest", docVersion);
                    releasedVersion = env.integer("released", 0);
                    baseVersion = latestVersion;
                    provider = env.str("provider");
                    providerActive = env.bool("providerActive");
                    oldBase = env.bool("oldBase");
                    captureBaseline();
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
                    String sentJson = pendingSaveJson;
                    pendingSaveJson = null;
                    if (doc != null) {
                        // Only the sent snapshot is saved: an edit made during the flight stays dirty,
                        // and its draft stays on disk until the next save covers it.
                        doc.markSaved(sentJson);
                        doc.revalidate();
                        // A draft still waiting on the banner is not the saved document, so saving stays off it.
                        if (!doc.isDirty() && draft == null) deleteDraft(doc.gui().id);
                    }
                    docVersion = env.integer("version", docVersion);
                    latestVersion = env.integer("latest", docVersion);
                    releasedVersion = env.integer("releasedVersion", releasedVersion);
                    baseVersion = latestVersion;
                    // The baseline comes from what was sent, so a console command added during
                    // the flight still needs its confirmation on the next save.
                    GuiDefinition sentGui = null;
                    if (sentJson != null) {
                        try {
                            sentGui = GuiCodec.fromJson(sentJson);
                        } catch (GuiCodec.CodecException ignored) {
                            sentGui = null;
                        }
                    }
                    if (sentGui != null) captureBaseline(sentGui);
                    else captureBaseline();
                    versionMessage = "";
                    invalidFields.keySet().removeIf(scope -> scope.startsWith("ver.msg"));
                    if (env.bool("unchanged")) Toasts.info(Tr.c("mygui.editor.save.unchanged"));
                    else if (env.bool("released")) Toasts.success(Tr.c("mygui.editor.save.released", env.integer("version", docVersion)));
                    else Toasts.success(Tr.c("mygui.editor.save.draft", env.integer("version", docVersion)));
                    ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
                } else if (Protocol.KIND_TEXTURE.equals(kind) && env.id() != null && env.id().equals(carryRequest)) {
                    carried(env.str("hash"));
                } else if (Protocol.KIND_TEST.equals(kind)) {
                    Toasts.success(Tr.c("mygui.inspector.test.done"));
                } else if ("delete".equals(kind)) {
                    Toasts.success(Tr.c("mygui.editor.delete.done", env.str("gui")));
                    ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
                }
            }
            case Protocol.EDITOR_SUGGEST_RESULT -> {
                if (suggestRequest != null && suggestRequest.equals(env.id()) && popup instanceof SuggestPopup suggest) {
                    List<String> options = new ArrayList<>();
                    for (JsonElement e : env.arr("suggestions")) if (e.isJsonPrimitive()) options.add(e.getAsString());
                    suggest.setOptions(options);
                }
            }
            case Protocol.EDITOR_REJECTED -> {
                if (env.id() != null && env.id().equals(loadRequest)) {
                    loadRequest = null;
                    loading = false;
                }
                // The server's reason follows as a toast. The next save names whatever is still missing.
                if (env.id() != null && env.id().equals(carryRequest)) endCarry();
                if (env.id() != null && env.id().equals(saveRequest)) {
                    saving = false;
                    saveRequest = null;
                    pendingSaveJson = null;
                    if ("mygui.error.gui_changed".equals(env.str("key"))) {
                        String who = env.arr("args").size() > 0 ? env.arr("args").get(0).getAsString() : "?";
                        String version = env.arr("args").size() > 1 ? env.arr("args").get(1).getAsString() : "?";
                        popup = new ConfirmDialog(Tr.c("mygui.editor.conflict.title"), Tr.c("mygui.editor.conflict.body", who, version),
                                Tr.c("mygui.editor.conflict.yes"), Tr.c("mygui.editor.conflict.no"), false, () -> {
                            // Clear first: save() may open the console-command confirmation, which must stay.
                            // No close step on confirm, so the reload below runs only on "no", never before the save.
                            popup = null;
                            pendingForce = true;
                            save(pendingRelease);
                        }, () -> {
                            popup = null;
                            if (doc != null) load(doc.gui().id);
                        }, false);
                        return;
                    }
                    List<ValidationIssue> issues = new ArrayList<>();
                    for (JsonElement e : env.arr("issues")) {
                        JsonObject o = e.getAsJsonObject();
                        JsonArray a = o.has("args") ? o.getAsJsonArray("args") : new JsonArray();
                        Object[] args = new Object[a.size()];
                        for (int i = 0; i < args.length; i++) args[i] = a.get(i).getAsString();
                        issues.add(new ValidationIssue(o.has("element") ? o.get("element").getAsString() : null, o.get("key").getAsString(), args));
                    }
                    if (startCarry(issues)) return;
                    if (doc != null) doc.addServerIssues(issues);
                    inspectorDirty = true;
                }
                Toasts.error(Tr.fromServer(env.str("key"), env.arr("args")));
            }
            default -> {}
        }
    }

    private void save() {
        save(false);
    }

    private void save(boolean release) {
        if (doc == null || saving) return;
        if (!carryRetry) carryTried = false;
        carryRetry = false;
        pendingRelease = release;
        doc.revalidate();
        int n = doc.issueCount();
        if (n > 0) {
            Toasts.error(Tr.c("mygui.editor.save.has_issues", n));
            return;
        }
        List<String> fresh = EditorState.newConsoleCommands(doc.gui(), baselineConsole);
        if (!fresh.isEmpty() && !consoleConfirmed) {
            // An imported GUI can carry many new console commands; show a bounded preview and name how many it leaves out.
            EditorState.ConsolePreview preview = EditorState.previewConsoleCommands(fresh);
            net.minecraft.network.chat.MutableComponent consoleBody = Component.empty()
                    .append(Tr.c("mygui.editor.save.console_body", String.join(", ", preview.shown())));
            if (preview.omitted() > 0) consoleBody.append(" ").append(Tr.c("mygui.editor.save.console_more", preview.omitted()));
            consoleConfirm = new ConfirmDialog(Tr.c("mygui.editor.save.console_title"), consoleBody,
                    Tr.c("mygui.editor.save.console_yes"), Tr.c("mygui.editor.save.console_no"), true, () -> {
                consoleConfirmed = true;
                consoleConfirm = null;
                popup = null;
                save(pendingRelease);
                consoleConfirmed = false;
                // No close step on confirm, so a pending force overwrite survives into this save.
            }, () -> {
                // Cancelling drops a pending force overwrite: the next save asks about the conflict again.
                consoleConfirm = null;
                popup = null;
                pendingForce = false;
            }, false);
            popup = consoleConfirm;
            return;
        }
        String sentJson = GuiCodec.toJson(doc.gui());
        byte[] json = sentJson.getBytes(StandardCharsets.UTF_8);
        if (json.length > Limits.MAX_GUI_JSON_BYTES) {
            Toasts.error(Tr.c("mygui.error.upload_too_large", Limits.MAX_GUI_JSON_BYTES / 1024));
            return;
        }
        JsonObject extra = new JsonObject();
        extra.addProperty("release", release);
        extra.addProperty("baseVersion", baseVersion);
        extra.addProperty("force", pendingForce);
        carryForce = pendingForce;
        carryConsole = fresh;
        pendingForce = false;
        if (versionMessage != null && !versionMessage.isBlank()) extra.addProperty("message", versionMessage.strip());
        saveRequest = ClientSession.upload(Protocol.KIND_GUI, json, extra);
        saving = saveRequest != null;
        if (saving) pendingSaveJson = sentJson;
        else Toasts.error(Tr.c("mygui.error.upload_failed"));
    }

    /**
     * The server refused the save for images it doesn't have, and this client still has them cached, for example
     * after an import or a block from another server. Sends them and saves again. False when there is nothing to send.
     */
    private boolean startCarry(List<ValidationIssue> issues) {
        if (doc == null || carryTried) return false;
        carryQueue.clear();
        for (String hash : TextureCarry.missing(doc.gui(), issues)) if (TextureLoader.cached(hash).isPresent()) carryQueue.add(hash);
        if (carryQueue.isEmpty()) return false;
        carryTried = true;
        carryNextAt = System.nanoTime();
        // Keeps the save buttons busy until the second try is through
        saving = true;
        Toasts.info(Tr.c("mygui.editor.save.carry", carryQueue.size()));
        return true;
    }

    /** At most one image a second: a large one is 16 packets, and the server's budget refills by 20 a second. */
    private void sendCarry() {
        carryHash = carryQueue.poll();
        byte[] png = TextureLoader.cached(carryHash).orElse(null);
        if (png == null) {
            // The cache dropped it meanwhile. The next try names it again.
            afterCarry();
            return;
        }
        carryRequest = ClientSession.upload(Protocol.KIND_TEXTURE, png);
        // Monotonic deadline: a wall-clock step backwards must not delay the remaining images by the step size
        carryNextAt = System.nanoTime() + 1_000_000_000L;
        if (carryRequest == null) {
            endCarry();
            Toasts.error(Tr.c("mygui.error.upload_failed"));
        }
    }

    private void carried(String hash) {
        String from = carryHash;
        carryRequest = null;
        carryHash = null;
        // The server re-encodes every image, so its name for it can differ from the cached file's
        if (doc != null && Ids.isHash(hash) && !hash.equals(from)) mutate(() -> TextureCarry.remap(doc.gui(), from, hash));
        afterCarry();
    }

    /** Waits for the next image, or saves again once all are up. */
    private void afterCarry() {
        if (!carryQueue.isEmpty()) return;
        saving = false;
        carryRetry = true;
        pendingForce = carryForce;
        // The creator confirmed these console commands for this very save a moment ago
        consoleConfirmed = doc != null && carryConsole.containsAll(EditorState.newConsoleCommands(doc.gui(), baselineConsole));
        save(pendingRelease);
        consoleConfirmed = false;
    }

    private void endCarry() {
        carryQueue.clear();
        carryRequest = null;
        carryHash = null;
        saving = false;
    }

    private void captureBaseline() {
        captureBaseline(doc != null ? doc.gui() : null);
    }

    private void captureBaseline(GuiDefinition gui) {
        baselineConsole.clear();
        if (gui != null) baselineConsole.addAll(EditorState.consoleCommands(gui));
    }

    // ── Entwürfe (lokal, falls der Editor mit ungespeicherten Änderungen geschlossen wird) ──

    private void writeDraft() {
        // A draft still waiting on the banner may be the only copy of that work, so it is never
        // overwritten by the document behind it. Restoring or discarding clears `draft` first.
        if (draft != null) return;
        drafts().write(doc.gui());
    }

    private void deleteDraft(String id) {
        drafts().delete(id);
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
            syncCanvasTop();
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
            g.fill(mouseX - w / 2, mouseY - h / 2, mouseX + w / 2, mouseY + h / 2, Theme.ACCENT_BG & 0xFFFFFF | 0x60000000);
            g.outline(mouseX - w / 2, mouseY - h / 2, w, h, Theme.ACCENT);
        }
        if (valueSuggestBox != null && !(getFocused() == valueSuggestBox && valueSuggestBox.isVisible())) closeValueSuggest();
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        } else if (valueSuggest != null) {
            ui.overlay();
            valueSuggest.render(ui);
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
            if (!ClientSession.isCreator()) return;
            newIdField = new EditBox(font, StartLayout.idFieldX(width), startCardY() + 30, 140, 16, Tr.c("mygui.start.id"));
            newIdField.setMaxLength(32);
            newIdField.setValue(newIdText != null ? newIdText : suggestNewId());
            newIdField.setHint(Tr.c("mygui.start.id.hint"));
            newIdField.setResponder(v -> newIdText = v);
            addRenderableWidget(newIdField);
            return;
        }
        EditBox search = new EditBox(font, 5, layerSearchY(), Theme.LEFT_W - 11, Theme.FIELD_H, Tr.c("mygui.editor.layers.search"));
        search.setMaxLength(32);
        search.setValue(layerFilter);
        search.setHint(Tr.c("mygui.editor.layers.search"));
        search.setResponder(v -> {
            layerFilter = v;
            layerScroll = 0;
        });
        addRenderableWidget(search);
        // Invalid text belongs to the selection it was typed on; another selection shows the model instead.
        String suffix = selectionSuffix();
        invalidFields.keySet().removeIf(scope -> !scopeSuffix(scope).equals(suffix));
        inspector(true);
    }

    // ── Startbildschirm ─────────────────────────────────────────────────────────

    private int startCardY() {
        return StartLayout.layout(height).topY();
    }

    private String suggestNewId() {
        String base = Ids.sanitize(Tr.s("mygui.start.default_id"));
        String id = base;
        for (int n = 2; serverGuis.containsKey(id); n++) id = base + "_" + n;
        return id;
    }

    private void renderStart(GuiGraphicsExtractor g) {
        if (!ClientSession.isCreator()) {
            ui.text(Tr.c("mygui.start.title"), 16, 24, Theme.TEXT);
            ui.button(16, 48, 140, 16, Tr.c("mygui.start.list"), Ui.Kind.PRIMARY, true, null,
                    () -> minecraft.gui.setScreen(new GuiListScreen(this)));
            ui.button(width - 64, 4, 60, 14, Tr.c("mygui.editor.close"), Ui.Kind.GHOST, true, null, this::onClose);
            ui.text(ui.clip(Tr.s("mygui.editor.no_creator"), StartLayout.noCreatorWidth(width)), StartLayout.NO_CREATOR_X, height - 16, Theme.WARNING);
            return;
        }
        StartLayout.Layout layout = StartLayout.layout(height);
        int w = StartLayout.blockWidth(width), x = StartLayout.blockX(width), y = layout.topY();
        int idX = StartLayout.idFieldX(width);
        ui.text(Tr.c("mygui.start.title"), x, y, Theme.TEXT);
        ui.text(ui.clip(Tr.s("mygui.start.subtitle"), StartLayout.subtitleWidth(width)), x, y + 11, Theme.TEXT_MUTED);
        ui.text(Tr.c("mygui.start.id"), idX, y + 21, Theme.TEXT_MUTED);
        String id = newIdField == null ? "" : newIdField.getValue();
        boolean validId = Ids.isValid(id);
        boolean exists = serverGuis.containsKey(id);
        if (newIdField != null) newIdField.setTextColor(validId ? 0xFFE0E0E0 : Theme.ERROR);
        Component idHint = !validId ? Tr.c("mygui.start.id.invalid") : exists ? Tr.c("mygui.start.id.exists") : null;
        if (idHint != null) ui.text(ui.clip(idHint.getString(), StartLayout.idHintWidth(width)), idX, y + 49, !validId ? Theme.ERROR : Theme.WARNING);

        int cardsY = layout.cardsY(), cw = (w - 3 * 6) / 4, ch = layout.cardH();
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

        ui.text(Tr.c("mygui.start.existing", serverGuis.size()), x, layout.headingY(), Theme.TEXT_MUTED);
        int listY = layout.listY();
        if (loading) {
            ui.text(Tr.c("mygui.start.loading"), x, listY, Theme.TEXT_MUTED);
        } else if (serverGuis.isEmpty()) {
            ui.wrapped(Tr.c("mygui.start.existing.empty"), x, listY, w, Theme.TEXT_DISABLED);
        } else {
            ui.button(x, listY, 120, 16, Tr.c("mygui.start.list"), Ui.Kind.PRIMARY, true, null,
                    () -> minecraft.gui.setScreen(new GuiListScreen(this)));
        }
        ui.button(width - 64, 4, 60, 14, Tr.c("mygui.editor.close"), Ui.Kind.GHOST, true, null, this::onClose);
        if (!ClientSession.isCreator()) ui.text(ui.clip(Tr.s("mygui.editor.no_creator"), StartLayout.noCreatorWidth(width)), 6, height - 12, Theme.WARNING);
    }

    // ── Werkzeugleiste ──────────────────────────────────────────────────────────

    /** One toolbar button before measuring; {@code groupBefore} is extra space before it. */
    private record ToolbarItem(Component label, Ui.Kind kind, boolean enabled, Component tip, Runnable action, int groupBefore) {}

    private List<ToolbarItem> toolbarItems() {
        List<ToolbarItem> items = new ArrayList<>();
        items.add(new ToolbarItem(Tr.c("mygui.editor.new"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.new.tip"), this::newDocument, 0));
        items.add(new ToolbarItem(Tr.c(saving ? "mygui.editor.saving" : "mygui.editor.save"), Ui.Kind.PRIMARY, !saving, Tr.c("mygui.editor.save.tip"), this::save, 0));
        items.add(new ToolbarItem(Tr.c("mygui.editor.save_release"), Ui.Kind.NORMAL, !saving, Tr.c("mygui.editor.save.tip"), () -> save(true), 0));
        items.add(new ToolbarItem(Component.literal("↶"), Ui.Kind.NORMAL, doc.canUndo(), Tr.c("mygui.editor.undo"), this::undo, ToolbarLayout.GROUP_GAP));
        items.add(new ToolbarItem(Component.literal("↷"), Ui.Kind.NORMAL, doc.canRedo(), Tr.c("mygui.editor.redo"), this::redo, 0));
        items.add(new ToolbarItem(Tr.c("mygui.editor.grid", GRIDS[gridIndex]), showGrid ? Ui.Kind.NORMAL : Ui.Kind.GHOST, true, Tr.c("mygui.editor.grid.tip"),
                () -> gridIndex = (gridIndex + 1) % GRIDS.length, ToolbarLayout.GROUP_GAP));
        items.add(new ToolbarItem(Component.literal("−"), Ui.Kind.NORMAL, zoom > ZOOMS[0], Tr.c("mygui.editor.zoom_out"), () -> stepZoom(-1), 0));
        items.add(new ToolbarItem(Component.literal(Math.round(zoom * 100) + "%"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.zoom_fit"), this::fitZoom, 0));
        items.add(new ToolbarItem(Component.literal("+"), Ui.Kind.NORMAL, zoom < ZOOMS[ZOOMS.length - 1], Tr.c("mygui.editor.zoom_in"), () -> stepZoom(1), 0));
        items.add(new ToolbarItem(Tr.c("mygui.editor.preview"), Ui.Kind.NORMAL, true, Tr.c("mygui.editor.preview.tip"), this::preview, ToolbarLayout.GROUP_GAP));
        if (ClientSession.canVersions()) items.add(new ToolbarItem(Tr.c("mygui.editor.versions"), Ui.Kind.GHOST, doc != null, null,
                () -> minecraft.gui.setScreen(new VersionsScreen(this, doc.gui().id)), 0));
        items.add(new ToolbarItem(Tr.c("mygui.editor.commands"), Ui.Kind.GHOST, true, null, this::showCommands, 0));
        items.add(new ToolbarItem(Component.literal("⚙"), Ui.Kind.GHOST, true, Tr.c("mygui.settings.title"),
                () -> minecraft.gui.setScreen(new EditorSettingsScreen(this)), 0));
        return items;
    }

    private int[] toolbarWidths(List<ToolbarItem> items) {
        return items.stream().mapToInt(item -> font.width(item.label()) + 12).toArray();
    }

    /** Places the buttons; the first row ends before the close button, later rows use the full width. */
    private ToolbarLayout.Place[] toolbarPlaces(List<ToolbarItem> items, int[] widths, int closeW) {
        int[] gaps = items.stream().mapToInt(ToolbarItem::groupBefore).toArray();
        return ToolbarLayout.place(widths, gaps, width - closeW - 8, width - 4);
    }

    /** Height of the toolbar as drawn now: one row normally, a second when the labels do not fit. */
    private int toolbarHeightPx() {
        if (doc == null) return Theme.TOOLBAR_H;
        List<ToolbarItem> items = toolbarItems();
        int closeW = font.width(Tr.c("mygui.editor.close")) + 12;
        ToolbarLayout.Place[] places = toolbarPlaces(items, toolbarWidths(items), closeW);
        return ToolbarLayout.height(ToolbarLayout.rows(places));
    }

    private void renderToolbar(GuiGraphicsExtractor g) {
        List<ToolbarItem> items = toolbarItems();
        int[] widths = toolbarWidths(items);
        Component close = Tr.c("mygui.editor.close");
        int cw = font.width(close) + 12;
        ToolbarLayout.Place[] places = toolbarPlaces(items, widths, cw);
        int toolbarH = ToolbarLayout.height(ToolbarLayout.rows(places));
        g.fill(0, 0, width, toolbarH, Theme.SURFACE);
        g.fill(0, toolbarH - 1, width, toolbarH, Theme.LINE);
        for (int i = 0; i < items.size(); i++) {
            ToolbarItem item = items.get(i);
            ui.button(places[i].x(), places[i].y(), widths[i], ToolbarLayout.BUTTON_H, item.label(), item.kind(), item.enabled(), item.tip(), item.action());
        }
        ui.button(width - cw - 4, 4, cw, 14, close, Ui.Kind.GHOST, true, null, this::onClose);
        String name = versionLabel() + (doc.isDirty() ? " •" : "");
        int nw = font.width(name);
        int nx = width - cw - 12 - nw;
        if (nx > ToolbarLayout.firstRowEnd(widths, places) + 60) {
            ui.text(name, nx, 7, doc.isDirty() ? Theme.WARNING : Theme.TEXT_MUTED);
            if (doc.isDirty() && ui.hover(nx, 4, nw, 14)) ui.tooltip(Tr.c("mygui.editor.unsaved"));
        }
    }

    private void stepZoom(int dir) {
        for (int i = 0; i < ZOOMS.length; i++) {
            if (Math.abs(ZOOMS[i] - zoom) < 0.01f) {
                zoom = ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, i + dir))];
                clampPan();
                return;
            }
        }
        zoom = 1;
    }

    private void clampPan() {
        int limitX = Math.max(0, Math.round(doc.gui().size.w * zoom) - canvasW) / 2 + 40;
        int limitY = Math.max(0, Math.round(doc.contentBottom() * zoom) - canvasH) + 40;
        panX = Math.clamp(panX, -limitX, limitX);
        panY = Math.clamp(panY, -limitY, limitY);
    }

    /** Largest zoom at which the selection fits, centered in the canvas. */
    private void zoomToSelection() {
        List<Element> sel = doc.selected();
        if (sel.isEmpty()) return;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = 0, y1 = 0;
        for (Element e : sel) {
            x0 = Math.min(x0, e.rect.x);
            y0 = Math.min(y0, e.rect.y);
            x1 = Math.max(x1, e.rect.right());
            y1 = Math.max(y1, e.rect.bottom());
        }
        zoom = ZOOMS[0];
        for (float z : ZOOMS) if ((x1 - x0) * z <= canvasW - 24 && (y1 - y0) * z <= canvasH - 24) zoom = z;
        panX = panY = 0;
        panX = canvasX + canvasW / 2 - toScreenX((x0 + x1) / 2.0);
        panY = canvasY + canvasH / 2 - toScreenY((y0 + y1) / 2.0);
        clampPan();
    }

    private void newDocument() {
        Runnable go = () -> {
            doc = null;
            draft = null;
            newIdText = null;
            invalidFields.clear();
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
        minecraft.gui.setScreen(new PlayerGuiScreen(PreviewView.sample(doc.gui(), catalog.samples()), new JsonObject(), false, this));
    }

    /** The same preview with the creator's own numbers. Only the placeholders in use are asked for. */
    private void previewReal() {
        Set<String> keys = new java.util.LinkedHashSet<>(Placeholders.extract(doc.gui().title));
        for (Element e : doc.gui().elements) {
            keys.addAll(Placeholders.extract(e.text));
            keys.addAll(Placeholders.extract(e.tooltip));
            keys.addAll(Placeholders.extract(e.placeholder));
        }
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        keys.stream().filter(key -> !Placeholders.isRow(key) && !Placeholders.isInput(key)).limit(Limits.MAX_RESOLVE_KEYS).forEach(array::add);
        JsonObject body = new JsonObject();
        body.add("keys", array);
        resolveRequest = ClientSession.request(Protocol.EDITOR_RESOLVE, body);
        Toasts.info(Tr.c("mygui.editor.preview_real.note"));
    }

    private void undo() {
        doc.undo();
        editingField = null;
        invalidFields.clear();
        inspectorDirty = true;
    }

    private void redo() {
        doc.redo();
        editingField = null;
        invalidFields.clear();
        inspectorDirty = true;
    }

    // ── Arbeitsfläche ───────────────────────────────────────────────────────────

    private int guiScreenX() {
        return canvasX + panX + Math.round((canvasW - doc.gui().size.w * zoom) / 2);
    }

    private int guiScreenY() {
        return canvasY + panY + Math.max(10, Math.round((canvasH - doc.gui().size.h * zoom) / 2));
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
        GuiPainter.paint(g, gui, null, null, e -> doc.isHidden(e.id));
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

        for (Rect zone : EditLocks.zones(gui)) {
            int sx = toScreenX(zone.x), sy = toScreenY(zone.y), sw = Math.round(zone.w * zoom), sh = Math.round(zone.h * zoom);
            g.fill(sx, sy, sx + sw, sy + sh, Theme.ACCENT & 0xFFFFFF | 0x18000000);
            g.outline(sx, sy, sw, sh, Theme.ACCENT_LINE);
        }
        for (Element e : gui.elements) {
            if (!Boolean.TRUE.equals(e.hidden) || doc.isHidden(e.id)) continue;
            Rect r = e.rect;
            int sx = toScreenX(r.x), sy = toScreenY(r.y);
            g.fill(sx, sy, sx + Math.round(r.w * zoom), sy + Math.round(r.h * zoom), Theme.CANVAS_BG & 0xFFFFFF | 0xB0000000);
        }

        // Hover, Probleme, Auswahl – in Bildschirmpixeln, damit Linien bei jedem Zoom 1 px bleiben
        Element hover = popup == null && drag == Drag.NONE && inCanvas(ui.mx, ui.my) ? doc.elementAt(toGuiX(ui.mx), toGuiY(ui.my)) : null;
        for (Element e : gui.elements) {
            if (doc.isHidden(e.id)) continue;
            Rect r = e.rect;
            int sx = toScreenX(r.x), sy = toScreenY(r.y), sw = Math.max(1, Math.round(r.w * zoom)), sh = Math.max(1, Math.round(r.h * zoom));
            if (!doc.issuesOf(e.id).isEmpty()) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, Theme.ERROR);
            if (doc.selection().contains(e.id)) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, Theme.SELECTION);
            else if (e == hover) g.outline(sx - 1, sy - 1, sw + 2, sh + 2, Theme.HOVER_OUTLINE);
        }
        Element primary = resizable();
        if (primary != null) {
            for (int[] h : handles(primary.rect)) {
                g.fill(h[0] - 2, h[1] - 2, h[0] + 2, h[1] + 2, Theme.SELECTION);
                g.outline(h[0] - 2, h[1] - 2, 4, 4, Theme.SURFACE_SUNKEN);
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
            g.fill(marqueeX, marqueeY, marqueeX + marqueeW, marqueeY + marqueeH, Theme.ACCENT & 0xFFFFFF | 0x20000000);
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
        // Buttons sized from their labels, text wrapped instead of clipped: the old fixed
        // 70/62 px buttons cut the German restore label at every size, and the one-line
        // message shrank to a few characters on small canvases. Narrow banners stack:
        // wrapped text on top, buttons below (vertically if even side by side is too wide).
        int x = canvasX + 6, y = canvasY + 6;
        int w = Math.max(0, canvasW - 12);
        Component found = Tr.c("mygui.editor.draft.found");
        Component restore = Tr.c("mygui.editor.draft.restore");
        Component discard = Tr.c("mygui.editor.draft.discard");
        int restoreW = font.width(restore) + 12;
        int discardW = font.width(discard) + 12;
        int buttonsW = restoreW + 4 + discardW;
        boolean oneRow = font.width(found) + 6 + 4 + buttonsW + 4 <= w;
        boolean buttonsSideBySide = oneRow || buttonsW + 8 <= w;
        int textH = oneRow ? 0 : ui.wrappedHeight(found, Math.max(1, w - 12));
        int h = oneRow ? 20 : 5 + textH + 2 + 14 + 4 + (buttonsSideBySide ? 0 : 14 + 4);
        g.fill(x, y, x + w, y + h, Theme.WARNING_BG);
        g.outline(x, y, w, h, Theme.WARNING);
        Runnable restoreDraft = () -> {
            doc.restoreDraft(draft);
            draft = null;
            invalidFields.clear();
            inspectorDirty = true;
        };
        // Ask first: one misclick on Discard would lose the only copy of the draft. Cancel and Esc keep it.
        Runnable discardDraft = () -> {
            String id = doc.gui().id;
            popup = new ConfirmDialog(Tr.c("mygui.editor.draft.discard.title"), Tr.c("mygui.editor.draft.discard.body"),
                    Tr.c("mygui.editor.draft.discard.yes"), Tr.c("mygui.editor.draft.discard.no"), true,
                    () -> deleteDraft(id), () -> popup = null);
        };
        int discardX = x + w - 4 - discardW;
        int restoreX = discardX - 4 - restoreW;
        if (oneRow) {
            ui.text(found, x + 6, y + 6, Theme.WARNING);
            ui.button(restoreX, y + 3, restoreW, 14, restore, Ui.Kind.PRIMARY, true, null, restoreDraft);
            ui.button(discardX, y + 3, discardW, 14, discard, Ui.Kind.GHOST, true, null, discardDraft);
        } else {
            ui.wrapped(found, x + 6, y + 5, Math.max(1, w - 12), Theme.WARNING);
            int buttonsY = y + 5 + textH + 2;
            if (buttonsSideBySide) {
                ui.button(restoreX, buttonsY, restoreW, 14, restore, Ui.Kind.PRIMARY, true, null, restoreDraft);
                ui.button(discardX, buttonsY, discardW, 14, discard, Ui.Kind.GHOST, true, null, discardDraft);
            } else {
                int rw = Math.min(restoreW, Math.max(0, w - 8));
                int dw = Math.min(discardW, Math.max(0, w - 8));
                ui.button(x + w - 4 - rw, buttonsY, rw, 14, restore, Ui.Kind.PRIMARY, true, null, restoreDraft);
                ui.button(x + w - 4 - dw, buttonsY + 18, dw, 14, discard, Ui.Kind.GHOST, true, null, discardDraft);
            }
        }
    }

    /** The single selected element, when it may change size. */
    private Element resizable() {
        Element p = doc.selection().size() == 1 ? doc.primary() : null;
        return p != null && doc.allows(p, EditPolicy.LAYOUT) ? p : null;
    }

    /** Names what a plugin kept out of a change on several elements. Only every few seconds, a field reports on each key. */
    private void warnLocked(List<Element> blocked) {
        long now = System.currentTimeMillis();
        long elapsed = now - lastLockToast;
        // A backwards clock step must not suppress the warning until the clock catches up.
        if (blocked.isEmpty() || (elapsed >= 0 && elapsed < 2000)) return;
        lastLockToast = now;
        Toasts.info(Tr.c("mygui.lock.skipped", blocked.size()));
    }

    private void addElement(ElementType t, int gx, int gy) {
        mutate(() -> {
            if (doc.add(t, gx, gy, t.hasText() ? Tr.s("mygui.element." + t.id() + ".default") : null) == null) Toasts.info(Tr.c("mygui.lock.outside_zone"));
        });
    }

    private void insertElements(java.util.function.IntSupplier insert) {
        mutate(() -> {
            if (insert.getAsInt() > 0) Toasts.info(Tr.c("mygui.lock.outside_zone"));
        });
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

    /** Once per update and game session: the notes stay on the server until the next update, and this isn't worth asking twice. */
    private void showUpdateNotes(Envelope env) {
        if (!(env.body().get("updateNotes") instanceof com.google.gson.JsonArray notes) || notes.isEmpty()) return;
        String update = env.str("updateId");
        if (update == null || seenUpdates.contains(update)) return;
        net.minecraft.network.chat.MutableComponent body = Component.empty();
        int shown = 0;
        for (com.google.gson.JsonElement row : notes) {
            if (!(row instanceof JsonObject note) || !note.has("key")) continue;
            if (shown == MAX_SHOWN_NOTES) {
                body.append(Tr.c("mygui.update.more", notes.size() - shown));
                break;
            }
            body.append(Tr.fromServer(note.get("key").getAsString(), note.getAsJsonArray("args"))).append("\n");
            shown++;
        }
        popup = new ConfirmDialog(Tr.c("mygui.update.title"), body, Tr.c("mygui.update.ok"), Tr.c("mygui.update.later"), false,
                () -> seenUpdates.add(update), () -> popup = null);
    }

    private static void setStackDir(Element e, String dir) {
        if (e.stack == null) e.stack = new Element.StackConfig();
        e.stack.dir = dir;
    }

    private static String glyph(ElementType t) {
        return switch (t) {
            case PANEL -> "▭";
            case LABEL -> "T";
            case BUTTON -> "▣";
            case IMAGE -> "▨";
            case TOGGLE -> "☑";
            case SLIDER -> "⊷";
            case TEXT_INPUT -> "⌨";
            case ITEM -> "◆";
            case SCROLL -> "≡";
            case PROGRESS -> "▬";
        };
    }

    private int paletteBottom() {
        return toolbarHeightPx() + 18 + ((PALETTE.length + 1) / 2) * 20 + 8;
    }

    private int layerSearchY() {
        return paletteBottom() + 13;
    }

    private int layerListY() {
        return layerSearchY() + Theme.FIELD_H + 3;
    }

    /** Top element first, as the list shows them. */
    private List<Element> visibleLayers() {
        List<Element> out = new ArrayList<>();
        List<Element> all = doc.gui().elements;
        for (int i = all.size() - 1; i >= 0; i--)
            if (CommandSearch.matches(layerFilter, all.get(i).id)) out.add(all.get(i));
        return out;
    }

    private void clickLayer(Element e, MouseButtonEvent ev) {
        long now = System.currentTimeMillis();
        long elapsed = now - lastLayerClickTime;
        // A backwards clock step makes the elapsed time negative; that click is a single one.
        if (e.id.equals(lastLayerClick) && elapsed >= 0 && elapsed < DOUBLE_CLICK_MS) {
            COLLAPSED.remove("layout");
            pendingFocus = "el.id";
            doc.select(e.id, false);
        } else if (doc.isPickable(e.id)) {
            doc.select(e.id, ev.hasShiftDown() || ev.hasControlDown());
            if (layerFilter.isBlank()) {
                drag = Drag.LAYER;
                layerDragId = e.id;
                layerDropIndex = -1;
                dragStartY = ev.y();
            }
        }
        lastLayerClick = e.id;
        lastLayerClickTime = now;
        editingField = null;
        inspectorDirty = true;
    }

    private void renderLeft(GuiGraphicsExtractor g) {
        int x = 0, y = toolbarHeightPx(), w = Theme.LEFT_W;
        g.fill(x, y, x + w, height, Theme.SURFACE);
        g.fill(x + w - 1, y, x + w, height, Theme.LINE);
        ui.header(6, y + 6, w, Tr.c("mygui.editor.palette"));
        int ty = y + 18, tw = (w - 15) / 2;
        for (int i = 0; i < PALETTE.length; i++) {
            ElementType t = PALETTE[i];
            int tx = 5 + (i % 2) * (tw + 4), tyy = ty + (i / 2) * 20;
            boolean hov = ui.hover(tx, tyy, tw, 18) && popup == null;
            boolean noZone = EditLocks.isPluginGui(doc.gui()) && EditLocks.zones(doc.gui()).isEmpty();
            boolean can = doc.canAdd() && !noZone;
            g.fill(tx, tyy, tx + tw, tyy + 18, hov && can ? Theme.SURFACE_RAISED : Theme.SURFACE_SUNKEN);
            g.outline(tx, tyy, tw, 18, hov && can ? Theme.ACCENT : Theme.LINE);
            ui.text(glyph(t), tx + 4, tyy + 5, can ? Theme.ACCENT : Theme.TEXT_DISABLED);
            ui.text(ui.clip(Tr.s("mygui.element." + t.id()), tw - 18), tx + 14, tyy + 5, can ? Theme.TEXT : Theme.TEXT_DISABLED);
            if (hov) ui.tooltip(can ? Tr.c("mygui.element." + t.id() + ".tip") : noZone ? Tr.c("mygui.lock.no_zone") : Tr.c("mygui.editor.limit", Limits.MAX_ELEMENTS));
            if (can) ui.region(tx, tyy, tw, 18, e -> {
                drag = Drag.PALETTE;
                dragType = t;
                dragStartX = e.x();
                dragStartY = e.y();
            });
        }

        int ly = paletteBottom();
        ui.separator(5, ly - 4, w - 10);
        ui.header(6, ly, w, Tr.c("mygui.editor.layers"));
        boolean any = !doc.selection().isEmpty();
        ui.button(w - 66, ly - 2, 14, 12, Component.literal("⇈"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.to_front"), () -> reorderToEdge(true));
        ui.button(w - 51, ly - 2, 14, 12, Component.literal("▲"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.forward"), () -> reorder(1));
        ui.button(w - 36, ly - 2, 14, 12, Component.literal("▼"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.backward"), () -> reorder(-1));
        ui.button(w - 21, ly - 2, 14, 12, Component.literal("⇊"), Ui.Kind.GHOST, any, Tr.c("mygui.editor.to_back"), () -> reorderToEdge(false));
        int listY = layerListY(), listH = height - listY - 4;
        List<Element> els = visibleLayers();
        int rows = Math.max(1, listH / Theme.ROW_H);
        layerScroll = Math.max(0, Math.min(Math.max(0, els.size() - rows), layerScroll));
        if (els.isEmpty()) ui.wrapped(Tr.c("mygui.editor.layers.empty"), 6, listY + 2, w - 12, Theme.TEXT_DISABLED);
        g.enableScissor(0, listY, w, listY + listH);
        for (int i = 0; i < rows && i + layerScroll < els.size(); i++) {
            Element e = els.get(i + layerScroll);
            int ry = listY + i * Theme.ROW_H;
            boolean sel = doc.selection().contains(e.id);
            boolean hov = ui.hover(2, ry, w - 4, Theme.ROW_H) && popup == null;
            if (sel) g.fill(2, ry, w - 2, ry + Theme.ROW_H, Theme.ACCENT_BG);
            else if (hov) g.fill(2, ry, w - 2, ry + Theme.ROW_H, Theme.SURFACE_RAISED);
            ui.text(glyph(e.type), 6, ry + 3, sel ? Theme.ACCENT : Theme.TEXT_MUTED);
            String shownId = ui.clip(e.id, w - 50);
            ui.text(shownId, 16, ry + 3, doc.isPickable(e.id) ? Theme.TEXT : Theme.TEXT_DISABLED);
            if (!doc.issuesOf(e.id).isEmpty()) {
                g.fill(w - 36, ry + 5, w - 32, ry + 9, Theme.ERROR);
                if (hov) ui.tooltip(issueText(doc.issuesOf(e.id).get(0)));
            } else if (hov && !shownId.equals(e.id)) {
                // A clipped id stays distinguishable on hover; the hide and lock buttons below keep their own tips.
                ui.tooltip(Component.literal(e.id));
            }
            ui.region(2, ry, w - 4, Theme.ROW_H, ev -> clickLayer(e, ev));
            ui.button(w - 28, ry, 12, Theme.ROW_H, Component.literal(doc.isHidden(e.id) ? "○" : "◉"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.layer.hide"), () -> {
                doc.toggleHidden(e.id);
                inspectorDirty = true;
            });
            ui.button(w - 15, ry, 12, Theme.ROW_H, Component.literal(doc.isLocked(e.id) ? "■" : "□"), Ui.Kind.GHOST, true, Tr.c("mygui.editor.layer.lock"), () -> {
                doc.toggleLocked(e.id);
                inspectorDirty = true;
            });
        }
        if (drag == Drag.LAYER && layerDropIndex >= 0) {
            int dropY = listY + (layerDropIndex - layerScroll) * Theme.ROW_H;
            g.fill(2, dropY - 1, w - 2, dropY + 1, Theme.ACCENT);
        }
        g.disableScissor();
    }

    private void reorderToEdge(boolean front) {
        warnLocked(doc.blockedStructure());
        mutate(() -> doc.reorderToEdge(front));
    }

    private void reorder(int dir) {
        warnLocked(doc.blockedStructure());
        doc.checkpoint();
        doc.reorderSelected(dir);
        doc.dropCheckpointIfUnchanged();
    }

    // ── Rechte Seite: Eigenschaften ─────────────────────────────────────────────

    private void renderRight(GuiGraphicsExtractor g) {
        int x = width - Theme.RIGHT_W, y = toolbarHeightPx();
        g.fill(x, y, width, height, Theme.SURFACE);
        g.fill(x, y, x + 1, height, Theme.LINE);
        int viewH = height - y;
        // A shorter inspector (new selection, larger window) must not stay scrolled past its end.
        // inspectorContentH is from the build pass just before or the previous frame.
        int clamped = Math.max(0, Math.min(inspectorScroll, Math.max(0, inspectorContentH - viewH)));
        if (clamped != inspectorScroll) {
            inspectorScroll = clamped;
            inspectorDirty = true;
        }
        g.enableScissor(x, y, width, height);
        inspector(false);
        g.disableScissor();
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
                if (selCount >= 3) {
                    in.buttons(List.of(Tr.c("mygui.inspector.distribute.h"), Tr.c("mygui.inspector.distribute.v")),
                            List.of(() -> distribute(true), () -> distribute(false)), -1);
                }
            }
            multiLook(in);
            in.gap();
            in.actionRow();
        } else if (e != null) {
            elementInspector(in, e);
        } else {
            guiInspector(in);
        }
        inspectorContentH = in.y + inspectorScroll - in.top + 8;
    }

    /** Shared look of a multi-selection. Fields start from the primary element and write to all. */
    private void multiLook(Insp in) {
        Element p = doc.primary();
        if (p == null) return;
        in.group("look", Tr.c("mygui.inspector.group.look"));
        if (!in.open("look")) return;
        Style s = p.style();
        Skin look = Skin.of(Skin.of(doc.gui()), p);
        in.color("el.color", Tr.c("mygui.prop.color"), s.color, StyleResolver.color(withoutColors(p), null, look), v -> forSelected(e -> e.type != ElementType.IMAGE, st -> st.color = v));
        in.color("el.textColor", Tr.c("mygui.prop.textColor"), s.textColor, StyleResolver.textColor(withoutColors(p), null, look), v -> forSelected(e -> e.type.hasText(), st -> st.textColor = v));
        in.color("el.border", Tr.c("mygui.prop.border"), s.border, StyleResolver.border(withoutColors(p), null, look), v -> forSelected(e -> true, st -> st.border = v));
        in.label(Tr.c("mygui.prop.align"));
        in.buttons(List.of(Tr.c("mygui.inspector.align.left"), Tr.c("mygui.inspector.align.hcenter"), Tr.c("mygui.inspector.align.right")),
                List.of(() -> mutate(() -> forSelected(e -> e.type.hasText(), st -> st.align = "left")),
                        () -> mutate(() -> forSelected(e -> e.type.hasText(), st -> st.align = "center")),
                        () -> mutate(() -> forSelected(e -> e.type.hasText(), st -> st.align = "right"))), -1);
    }

    private void forSelected(java.util.function.Predicate<Element> filter, Consumer<Style> change) {
        warnLocked(doc.blockedBy(EditPolicy.STYLE));
        for (Element e : doc.selected()) if (filter.test(e) && doc.allows(e, EditPolicy.STYLE)) change.accept(e.style());
    }

    private void distribute(boolean horizontal) {
        warnLocked(doc.blockedBy(EditPolicy.LAYOUT));
        mutate(() -> doc.distribute(horizontal));
    }

    private void pasteStyle() {
        warnLocked(doc.blockedBy(EditPolicy.STYLE));
        mutate(doc::pasteStyle);
    }

    private Component lockFor(Element e, String group) {
        return doc.allows(e, group) ? null : Tr.c("mygui.lock.group");
    }

    private Component functionLock(Element e) {
        return EditLocks.functionEditable(doc.gui(), e) ? null : Tr.c("mygui.lock.function");
    }

    private Component guiLock(String group) {
        return EditLocks.guiAllows(doc.gui(), group) ? null : Tr.c("mygui.lock.group");
    }

    private void guiInspector(Insp in) {
        GuiDefinition gui = doc.gui();
        in.title(Tr.c("mygui.inspector.gui"));
        for (ValidationIssue i : doc.guiIssues()) in.issue(i);
        Component fixed = EditLocks.guiFunctionEditable(gui) ? null : Tr.c("mygui.lock.function");
        if (EditLocks.isPluginGui(gui)) {
            in.note(Tr.c("mygui.plugin.note", provider == null ? "?" : provider), Theme.TEXT_MUTED);
            if (provider != null && !providerActive) in.note(Tr.c("mygui.plugin.inactive", provider), Theme.WARNING);
            if (oldBase) in.note(Tr.c("mygui.plugin.old_base"), Theme.WARNING);
        }
        in.group("gui", Tr.c("mygui.inspector.group.gui"));
        if (in.open("gui")) {
            in.lock = fixed;
            in.text("gui.id", Tr.c("mygui.prop.gui_id"), gui.id, 32, v -> {
                if (Ids.isValid(v)) {
                    gui.id = v;
                    return true;
                }
                return false;
            }, Tr.c("mygui.prop.gui_id.tip"));
            in.lock = guiLock(EditPolicy.TITLE);
            in.text("gui.title", Tr.c("mygui.prop.title"), gui.title, Limits.MAX_TITLE_LENGTH, v -> {
                gui.title = v;
                return true;
            }, null);
            in.lock = fixed;
            in.pair("gui.w", Tr.c("mygui.prop.width"), gui.size.w, v -> resizeGui(v, gui.size.h),
                    "gui.h", Tr.c("mygui.prop.height"), gui.size.h, v -> resizeGui(gui.size.w, v));
            in.number("gui.refresh", Tr.c("mygui.prop.refresh"), gui.refresh == null ? 0 : gui.refresh, v -> {
                gui.refresh = v <= 0 ? null : Math.clamp(v, Limits.MIN_REFRESH_SECONDS, Limits.MAX_REFRESH_SECONDS);
                return true;
            });
            // Two per row: four don't fit their labels in the sidebar
            for (int row = 0; row < SIZE_PRESETS.length; row += 2) {
                int[] a = SIZE_PRESETS[row], b = SIZE_PRESETS[row + 1];
                in.buttons(List.of(Component.literal(a[0] + "×" + a[1]), Component.literal(b[0] + "×" + b[1])),
                        List.of(() -> mutate(() -> resizeGui(a[0], a[1])), () -> mutate(() -> resizeGui(b[0], b[1]))), -1);
            }
            in.lock = null;
        }
        in.group("design", Tr.c("mygui.inspector.group.design"));
        if (in.open("design")) {
            in.lock = guiLock(EditPolicy.BACKGROUND);
            String current = gui.background == null ? null : gui.background.skin;
            in.dropdown(Tr.c("mygui.design." + (current == null ? Skins.FLAT : current)), () ->
                    designOptions(current, false, id -> mutate(() -> applyDesign(gui, id))));
            in.hint(Tr.c("mygui.inspector.design.hint"));
            in.lock = null;
        }
        in.group("bg", Tr.c("mygui.inspector.group.background"));
        if (in.open("bg")) {
            in.lock = guiLock(EditPolicy.BACKGROUND);
            // Drawing must not change a locked GUI, or saving would report a change nobody made
            if (gui.background == null && in.lock == null) gui.background = GuiDefinition.Background.plain();
            GuiDefinition.Background bg = gui.background == null ? GuiDefinition.Background.plain() : gui.background;
            Skin bgSkin = Skin.of(bg.skin);
            in.color("bg.color", Tr.c("mygui.prop.color"), bg.color, bgSkin == null ? 0 : bgSkin.panel(), v -> bg.color = v);
            in.color("bg.color2", Tr.c("mygui.prop.color2"), bg.color2, 0, v -> bg.color2 = v);
            in.color("bg.border", Tr.c("mygui.prop.border"), bg.border, bgSkin == null ? 0 : bgSkin.outline(), v -> bg.border = v);
            in.texture(Tr.c("mygui.prop.background_image"), bg.texture, h -> bg.texture = h);
            in.lock = null;
        }
        in.gap();
        in.hint(Tr.c("mygui.inspector.gui.hint"));
        in.text("ver.msg", Tr.c("mygui.prop.version_message"), versionMessage, Limits.MAX_VERSION_MESSAGE, v -> {
            versionMessage = v;
            return v.length() <= Limits.MAX_VERSION_MESSAGE && !CommandText.hasControl(v);
        }, Tr.c("mygui.prop.version_message.tip"));
    }

    /**
     * Designs for the GUI and for one element. {@code element} adds "same as the GUI" and stores {@code flat}
     * on the element; the GUI itself clears the id for the plain look.
     */
    private static List<ListPopup.Option> designOptions(String current, boolean element, java.util.function.Consumer<String> pick) {
        List<ListPopup.Option> opts = new ArrayList<>();
        if (element) opts.add(new ListPopup.Option(Tr.c("mygui.design.inherit"), () -> pick.accept(null), current == null, false));
        for (int i = 0; i < Skin.MENU.size(); i++) {
            opts.add(ListPopup.Option.header(Tr.c("mygui.design.group." + Skin.MENU_GROUPS.get(i))));
            for (String id : Skin.MENU.get(i))
                opts.add(ListPopup.Option.swatch(Tr.c("mygui.design." + id), () -> pick.accept(id), id.equals(current), Skin.of(id).panel()));
        }
        boolean flat = element ? Skins.FLAT.equals(current) : current == null;
        opts.add(new ListPopup.Option(Tr.c("mygui.design.flat"), () -> pick.accept(element ? Skins.FLAT : null), flat, false));
        return opts;
    }

    /** On a plugin's GUI the elements keep their own look, those styles may be locked. */
    private static void applyDesign(GuiDefinition gui, String id) {
        if (EditLocks.isPluginGui(gui)) Skin.applyToBackground(gui, id);
        else Skin.apply(gui, id);
    }

    private String versionLabel() {
        if (latestVersion <= 0) return Tr.s("mygui.editor.version_new");
        if (releasedVersion <= 0 || releasedVersion != latestVersion)
            return Tr.s("mygui.editor.version_draft", latestVersion, releasedVersion <= 0 ? "—" : releasedVersion);
        return Tr.s("mygui.editor.version_live", releasedVersion);
    }

    /** Same type without own colours, so a colour field can show what clearing it would give. */
    private static Element withoutColors(Element e) {
        return new Element(e.id, e.type, e.rect);
    }

    private boolean resizeGui(int w, int h) {
        if (w < Limits.MIN_GUI_SIZE || h < Limits.MIN_GUI_SIZE || w > Limits.MAX_GUI_WIDTH || h > Limits.MAX_GUI_HEIGHT) return false;
        doc.resizeGui(w, h);
        return true;
    }

    private static Component sourceName(String source) {
        String key = "mygui.source." + source;
        return Language.getInstance().has(key) ? Tr.c(key) : Component.literal(source);
    }

    /** Searchable list of everything this field can show. Inserts at the cursor. */
    private List<CommandPalette.Entry> valueEntries(String field, Element e) {
        List<String> keys = catalog.keysFor(doc.gui(), e);
        List<CommandPalette.Entry> list = new ArrayList<>();
        for (String recent : EditorLook.settings().recentValues) if (keys.contains(recent)) list.add(valueEntry(field, recent, true));
        for (String key : keys) list.add(valueEntry(field, key, false));
        if (catalog.isPapiEnabled()) {
            list.add(new CommandPalette.Entry(Tr.c("mygui.placeholder.papi_custom"), () -> {
                EditBox box = insertAtCursor(field, "{papi:}");
                if (box != null) box.moveCursor(-1, false);
            }));
        }
        return list;
    }

    private CommandPalette.Entry valueEntry(String field, String key, boolean recent) {
        String token = "{" + key + "}";
        Component label = Component.literal((recent ? "★ " : "") + token + "  ").append(valueName(key));
        return new CommandPalette.Entry(label, () -> {
            EditorLook.settings().addRecentValue(key);
            EditorLook.save();
            insertAtCursor(field, token);
        });
    }

    private Component valueName(String key) {
        if (Placeholders.isInput(key)) return Tr.c("mygui.placeholder.input");
        if (Placeholders.isParam(key)) return Tr.c("mygui.placeholder.param");
        String pluginLabel = catalog.valueLabel(key);
        if (pluginLabel != null) return Component.literal(pluginLabel);
        String translation = "mygui.placeholder." + key.replace(':', '.');
        return Language.getInstance().has(translation) ? Tr.c(translation) : Component.empty();
    }

    /** Goes through the field, so it counts as typing there: one undo step, length limit, validation. */
    private EditBox insertAtCursor(String field, String text) {
        EditBox box = fields.get(field);
        if (box == null) return null;
        setFocused(box);
        box.setFocused(true);
        box.insertText(text);
        return box;
    }

    /** Offers values while a placeholder is typed. Fields that can't hold one are not asked about. */
    private void updateValueSuggest(String field, EditBox box) {
        valueSuggest = null;
        valueSuggestBox = null;
        if (doc == null || popup != null) return;
        boolean command = field.equals("el.command") || field.startsWith("el.more.");
        boolean arg = field.startsWith("el.arg.") && field.endsWith(".v");
        boolean bind = field.startsWith("el.bind.");
        if (!command && !arg && !bind && !field.equals("el.text") && !field.equals("el.tooltip")) return;
        ValueCatalog.Typing typing = ValueCatalog.typingAt(box.getValue(), box.getCursorPosition());
        if (typing == null) return;
        List<String> keys = command ? ValueCatalog.commandKeys(doc.gui()) : arg ? catalog.callArgKeys(doc.gui(), doc.primary()) : catalog.keysFor(doc.gui(), doc.primary());
        // Commands never read parameters, everywhere else any name can be one
        List<String> matches = command ? typing.matches(keys) : typing.matchesOrParam(keys);
        if (matches.isEmpty()) return;
        int top = SuggestPopup.topFor(box.getY(), box.getY() + box.getHeight() + 1, height, matches.size());
        SuggestPopup suggest = new SuggestPopup(box.getX(), top, box.getWidth(), this::closeValueSuggest,
                chosen -> applyValueSuggest(box, chosen.substring(1, chosen.length() - 1)));
        suggest.setOptions(matches.stream().map(key -> "{" + key + "}").toList());
        valueSuggest = suggest;
        valueSuggestBox = box;
    }

    private void closeValueSuggest() {
        valueSuggest = null;
        valueSuggestBox = null;
    }

    private void applyValueSuggest(EditBox box, String key) {
        int cursor = box.getCursorPosition();
        ValueCatalog.Typing typing = ValueCatalog.typingAt(box.getValue(), cursor);
        if (typing == null) return;
        box.setValue(typing.apply(box.getValue(), cursor, key));
        box.setCursorPosition(typing.start() + key.length() + 2);
        box.setHighlightPos(box.getCursorPosition());
        closeValueSuggest();
    }

    private BlockStore blocks() {
        return new BlockStore(minecraft.gameDirectory.toPath().resolve("mygui-blocks"));
    }

    private DraftStore drafts() {
        return new DraftStore(minecraft.gameDirectory.toPath().resolve("mygui-drafts"));
    }

    private void saveBlock() {
        List<Element> selected = doc.selectionCopy();
        if (selected.isEmpty()) {
            Toasts.info(Tr.c("mygui.block.nothing_selected"));
            return;
        }
        try {
            Toasts.info(Tr.c("mygui.block.saved", blocks().save(selected.getFirst().id, selected)));
        } catch (java.io.IOException ex) {
            MyGuiClient.LOG.warn("Could not save a block", ex);
            Toasts.error(Tr.c("mygui.block.save_failed"));
        }
    }

    private void blockPicker(boolean delete) {
        List<CommandPalette.Entry> list = new ArrayList<>();
        BlockStore store = blocks();
        for (String name : store.names()) {
            list.add(new CommandPalette.Entry(Component.literal(name), delete ? () -> deleteBlock(store, name) : () -> insertElements(() -> doc.insert(store.load(name)))));
        }
        if (list.isEmpty()) {
            Toasts.info(Tr.c("mygui.block.none"));
            return;
        }
        popup = new CommandPalette(width, height, list, () -> popup = null);
    }

    private void deleteBlock(BlockStore store, String name) {
        popup = new ConfirmDialog(Tr.c("mygui.block.delete.title"), Tr.c("mygui.block.delete.body", name), Tr.c("mygui.block.delete.yes"), Tr.c("mygui.block.delete.no"), true, () -> {
            popup = null;
            try {
                store.delete(name);
            } catch (java.io.IOException ex) {
                MyGuiClient.LOG.warn("Could not delete a block", ex);
                Toasts.error(Tr.c("mygui.block.delete_failed"));
            }
        }, () -> popup = null);
    }

    /** Fields a command can read. Free text is left out, the validator would reject it anyway. */
    private List<ListPopup.Option> commandInputOptions(Action action) {
        List<ListPopup.Option> opts = new ArrayList<>();
        for (Element o : doc.gui().elements) {
            if (!InputRules.usableInCommand(o) || GuiValidator.inList(o, doc.gui())) continue;
            String token = Placeholders.inputToken(o.id);
            opts.add(new ListPopup.Option(Component.literal(token + "  ").append(Tr.c("mygui.element." + o.type.id())), () -> mutate(() -> appendToLastCommand(action, token))));
        }
        return opts;
    }

    private static void appendToLastCommand(Action action, String token) {
        boolean chained = action.more != null && !action.more.isEmpty();
        String last = chained ? action.more.getLast() : action.command;
        String joined = last == null || last.isEmpty() ? token : last + " " + token;
        if (joined.length() > Limits.MAX_COMMAND_LENGTH) return;
        if (chained) action.more.set(action.more.size() - 1, joined);
        else action.command = joined;
    }

    private void elementInspector(Insp in, Element e) {
        ElementType t = e.type;
        in.title(Tr.c("mygui.element." + t.id()));
        for (ValidationIssue i : doc.issuesOf(e.id)) in.issue(i);
        Component function = functionLock(e);
        if (EditLocks.isPluginGui(doc.gui())) {
            in.lock = lockFor(e, EditPolicy.HIDE);
            in.check(Tr.c("mygui.prop.hidden"), Boolean.TRUE.equals(e.hidden), () -> mutate(() -> e.hidden = Boolean.TRUE.equals(e.hidden) ? null : Boolean.TRUE));
            in.lock = null;
        }

        in.group("layout", Tr.c("mygui.inspector.group.layout"));
        if (in.open("layout")) {
            in.lock = lockFor(e, EditPolicy.LAYOUT);
            in.label(Tr.c("mygui.inspector.align.to_gui"));
            in.buttons(List.of(Tr.c("mygui.inspector.align.left"), Tr.c("mygui.inspector.align.hcenter"), Tr.c("mygui.inspector.align.right")),
                    List.of(() -> align(0), () -> align(1), () -> align(2)), -1);
            in.buttons(List.of(Tr.c("mygui.inspector.align.top"), Tr.c("mygui.inspector.align.vcenter"), Tr.c("mygui.inspector.align.bottom")),
                    List.of(() -> align(3), () -> align(4), () -> align(5)), -1);
            in.lock = function;
            in.text("el.id", Tr.c("mygui.prop.id"), e.id, 32, v -> doc.rename(e, v), Tr.c("mygui.prop.id.tip"));
            in.lock = lockFor(e, EditPolicy.LAYOUT);
            in.pair("el.x", Component.literal("X"), e.rect.x, v -> setRect(e, v, e.rect.y, e.rect.w, e.rect.h),
                    "el.y", Component.literal("Y"), e.rect.y, v -> setRect(e, e.rect.x, v, e.rect.w, e.rect.h));
            in.pair("el.w", Tr.c("mygui.prop.width"), e.rect.w, v -> setRect(e, e.rect.x, e.rect.y, v, e.rect.h),
                    "el.h", Tr.c("mygui.prop.height"), e.rect.h, v -> setRect(e, e.rect.x, e.rect.y, e.rect.w, v));
            in.lock = function;
            if (t == ElementType.SCROLL) {
                in.hint(Tr.c("mygui.inspector.scroll.hint"));
            } else if (doc.gui().elements.stream().anyMatch(o -> o.type == ElementType.SCROLL)) {
                in.label(Tr.c("mygui.prop.scroll_parent"));
                in.dropdown(e.parent == null ? Tr.c("mygui.prop.scroll_parent.none") : Component.literal(e.parent), () -> {
                    List<ListPopup.Option> opts = new ArrayList<>();
                    opts.add(new ListPopup.Option(Tr.c("mygui.prop.scroll_parent.none"), () -> mutate(() -> doc.setScrollParent(e, null)), e.parent == null, false));
                    for (Element o : doc.gui().elements) {
                        if (o.type == ElementType.SCROLL && doc.mayParent(o)) opts.add(new ListPopup.Option(Component.literal(o.id), () -> mutate(() -> doc.setScrollParent(e, o.id)), o.id.equals(e.parent), false));
                    }
                    return opts;
                });
            }
        }

        if (t == ElementType.SCROLL) {
            in.group("list", Tr.c("mygui.inspector.group.list"));
            if (in.open("list")) {
                in.lock = function;
                in.label(Tr.c("mygui.prop.list_source"));
                String currentSource = e.list == null ? null : e.list.source;
                in.dropdown(currentSource == null ? Tr.c("mygui.prop.list_source.none") : sourceName(currentSource), () -> {
                    List<ListPopup.Option> opts = new ArrayList<>();
                    opts.add(new ListPopup.Option(Tr.c("mygui.prop.list_source.none"), () -> mutate(() -> e.list = null), e.list == null, false));
                    List<String> sources = ClientSession.availableDataSources();
                    if (sources.isEmpty()) sources = List.of("online_players", "top_kills", "top_deaths", "top_play_time", "top_jumps");
                    for (String src : sources) {
                        opts.add(new ListPopup.Option(sourceName(src), () -> mutate(() -> doc.setListSource(e, src, catalog.columns(src))), src.equals(currentSource), false));
                    }
                    return opts;
                });
                if (e.list != null) {
                    in.pair("el.list.limit", Tr.c("mygui.prop.list_limit"), e.list.limit == null ? 10 : e.list.limit, v -> {
                        e.list.limit = Math.clamp(v, 1, Limits.MAX_LIST_LIMIT);
                        return true;
                    }, "el.list.rowHeight", Tr.c("mygui.prop.list_row_height"), e.list.rowHeight == null ? 16 : e.list.rowHeight, v -> {
                        e.list.rowHeight = Math.clamp(v, Limits.MIN_ROW_HEIGHT, Limits.MAX_ROW_HEIGHT);
                        return true;
                    });
                    in.pair("el.list.columns", Tr.c("mygui.prop.list_columns"), e.list.columns == null ? 1 : e.list.columns, v -> {
                        if (v < 1) return false;
                        e.list.columns = v == 1 ? null : v;
                        return true;
                    }, "el.list.columnWidth", Tr.c("mygui.prop.list_column_width"), e.list.columnWidth == null ? 0 : e.list.columnWidth, v -> {
                        if (v < 0) return false;
                        e.list.columnWidth = v == 0 ? null : v;
                        return true;
                    });
                    in.number("el.list.slots", Tr.c("mygui.prop.list_slots"), e.list.slots == null ? 0 : e.list.slots, v -> {
                        if (v < 0 || v > Limits.MAX_LIST_LIMIT) return false;
                        e.list.slots = v == 0 ? null : v;
                        return true;
                    });
                    in.text("el.list.emptyText", Tr.c("mygui.prop.list_empty_text"), e.list.emptyText, Limits.MAX_TEXT_LENGTH, v -> {
                        e.list.emptyText = v.isBlank() ? null : v;
                        return true;
                    }, null);
                    in.hint(Tr.c("mygui.prop.list.hint"));
                    if (doc.gui().elements.stream().noneMatch(o -> e.id.equals(o.parent))) in.note(Tr.c("mygui.prop.list.no_row"), Theme.WARNING);
                }
            }
        }

        in.lock = null;
        if (t.hasText()) {
            in.group("text", Tr.c("mygui.inspector.group.text"));
            if (in.open("text")) {
                in.lock = lockFor(e, EditPolicy.TEXT);
                in.text("el.text", Tr.c(t == ElementType.TEXT_INPUT ? "mygui.prop.start_value" : "mygui.prop.text"), e.text, Limits.MAX_TEXT_LENGTH, v -> {
                    e.text = v;
                    return true;
                }, null);
                in.valuePicker("el.text", e);
                if (t == ElementType.TEXT_INPUT) {
                    in.text("el.placeholder", Tr.c("mygui.prop.placeholder"), e.placeholder, Limits.MAX_TEXT_LENGTH, v -> {
                        e.placeholder = v.isEmpty() ? null : v;
                        return true;
                    }, null);
                }
                in.lock = lockFor(e, EditPolicy.STYLE);
                String align = StyleResolver.align(e);
                in.label(Tr.c("mygui.prop.align"));
                in.buttons(List.of(Tr.c("mygui.inspector.align.left"), Tr.c("mygui.inspector.align.hcenter"), Tr.c("mygui.inspector.align.right")),
                        List.of(() -> setStyle(s -> s.align = "left"), () -> setStyle(s -> s.align = "center"), () -> setStyle(s -> s.align = "right")),
                        switch (align) { case "center" -> 1; case "right" -> 2; default -> 0; });
                in.label(Tr.c("mygui.prop.scale"));
                in.buttons(List.of(Component.literal("1×"), Component.literal("2×")),
                        List.of(() -> setStyle(s -> s.scale = null), () -> setStyle(s -> s.scale = 2)), StyleResolver.scale(e) - 1);
                in.check(Tr.c("mygui.prop.shadow"), StyleResolver.shadow(e, Skin.of(Skin.of(doc.gui()), e)), () -> {
                    boolean on = StyleResolver.shadow(e, Skin.of(Skin.of(doc.gui()), e));
                    setStyle(s -> s.shadow = !on);
                });
            }
        }

        in.lock = null;
        in.group("look", Tr.c("mygui.inspector.group.look"));
        if (in.open("look")) {
            in.lock = lockFor(e, EditPolicy.STYLE);
            Style s = e.style();
            Skin look = Skin.of(Skin.of(doc.gui()), e);
            Element plain = withoutColors(e);
            in.label(Tr.c("mygui.prop.design"));
            in.dropdown(Tr.c(s.skin == null ? "mygui.design.inherit" : "mygui.design." + s.skin), () ->
                    designOptions(s.skin, true, id -> setStyle(st -> st.skin = id)));
            if (t == ElementType.PROGRESS || t == ElementType.BUTTON || t == ElementType.PANEL || t == ElementType.LABEL) {
                in.label(Tr.c("mygui.prop.variant"));
                in.dropdown(Tr.c("mygui.prop.variant." + (s.variant == null ? "none" : s.variant)), () -> {
                    List<ListPopup.Option> opts = new ArrayList<>();
                    opts.add(new ListPopup.Option(Tr.c("mygui.prop.variant.none"), () -> setStyle(st -> st.variant = null), s.variant == null, false));
                    for (String id : Style.VARIANTS)
                        opts.add(new ListPopup.Option(Tr.c("mygui.prop.variant." + id), () -> setStyle(st -> st.variant = id), id.equals(s.variant), false));
                    return opts;
                });
            }
            if (t != ElementType.IMAGE) in.color("el.color", Tr.c("mygui.prop.color"), s.color, StyleResolver.color(plain, null, look), v -> s.color = v);
            if (t == ElementType.BUTTON || t == ElementType.PANEL) in.color("el.selectedColor", Tr.c("mygui.prop.selectedColor"), s.selectedColor, 0, v -> s.selectedColor = v);
            if (t == ElementType.PROGRESS) in.color("el.barColor", Tr.c("mygui.prop.barColor"), s.barColor, StyleResolver.barColor(e, look), v -> s.barColor = v);
            if (t == ElementType.BUTTON) in.check(Tr.c("mygui.prop.highlight_dirty"), Boolean.TRUE.equals(s.highlightDirty), () -> setStyle(st -> st.highlightDirty = Boolean.TRUE.equals(st.highlightDirty) ? null : Boolean.TRUE));
            if (t == ElementType.BUTTON || t == ElementType.TOGGLE || t == ElementType.SLIDER)
                in.color("el.hoverColor", Tr.c("mygui.prop.hoverColor"), s.hoverColor, StyleResolver.hoverColor(e, null, look), v -> s.hoverColor = v);
            if (t == ElementType.PANEL || t == ElementType.BUTTON) in.color("el.color2", Tr.c("mygui.prop.color2"), s.color2, 0, v -> s.color2 = v);
            if (t.hasText()) in.color("el.textColor", Tr.c("mygui.prop.textColor"), s.textColor, StyleResolver.textColor(plain, null, look), v -> s.textColor = v);
            in.color("el.border", Tr.c("mygui.prop.border"), s.border, StyleResolver.border(plain, null, look), v -> s.border = v);
            if (t == ElementType.IMAGE || t == ElementType.BUTTON)
                in.texture(Tr.c(t == ElementType.IMAGE ? "mygui.prop.image" : "mygui.prop.icon"), s.icon, h -> s.icon = h);
            if (t == ElementType.IMAGE) {
                in.label(Tr.c("mygui.prop.fit"));
                in.buttons(List.of(Tr.c("mygui.prop.fit.stretch"), Tr.c("mygui.prop.fit.contain"), Tr.c("mygui.prop.fit.cover")),
                        List.of(() -> setStyle(st -> st.fit = null), () -> setStyle(st -> st.fit = "contain"), () -> setStyle(st -> st.fit = "cover")),
                        s.fit == null ? 0 : s.fit.equals("contain") ? 1 : 2);
            }
            in.lock = function;
            if (t == ElementType.ITEM) in.picker(Tr.c("mygui.prop.item"), e.item, () -> registryEntries(BuiltInRegistries.ITEM.keySet(), id -> mutate(() -> e.item = id)), null);
        }

        in.lock = null;
        if (t == ElementType.PROGRESS) {
            in.group("widget", Tr.c("mygui.inspector.group.widget"));
            if (in.open("widget")) {
                in.lock = function;
                in.pair("el.min", Tr.c("mygui.prop.min"), e.min == null ? 0 : e.min.intValue(), v -> {
                    e.min = (double) v;
                    return true;
                }, "el.max", Tr.c("mygui.prop.max"), e.max == null ? 100 : e.max.intValue(), v -> {
                    e.max = (double) v;
                    return true;
                });
                in.number("el.value", Tr.c("mygui.prop.progress_value"), e.value == null ? 0 : e.value.intValue(), v -> {
                    e.value = (double) v;
                    return true;
                });
            }
        }
        if (InputRules.isInput(e)) {
            in.group("widget", Tr.c("mygui.inspector.group.widget"));
            if (in.open("widget")) {
                in.lock = function;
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
                    stepField(in, e);
                } else if (t == ElementType.TOGGLE) {
                    in.check(Tr.c("mygui.prop.checked"), Boolean.TRUE.equals(e.checked), () -> mutate(() -> e.checked = !Boolean.TRUE.equals(e.checked)));
                } else {
                    inputFormatFields(in, e);
                }
                if (InputRules.canPersist(e)) {
                    in.check(Tr.c("mygui.prop.persist"), Boolean.TRUE.equals(e.persist), () -> mutate(() -> e.persist = Boolean.TRUE.equals(e.persist) ? null : Boolean.TRUE));
                }
                in.hint(Tr.c(InputRules.usableInCommand(e) ? "mygui.inspector.widget.hint" : "mygui.inspector.widget.hint_text", Placeholders.inputToken(e.id)));
            }
        }

        in.lock = null;
        in.group("extra", Tr.c("mygui.inspector.group.extra"));
        if (in.open("extra")) {
            in.lock = lockFor(e, EditPolicy.TEXT);
            in.text("el.tooltip", Tr.c("mygui.prop.tooltip"), e.tooltip, Limits.MAX_TEXT_LENGTH, v -> {
                e.tooltip = v.isBlank() ? null : v;
                return true;
            }, null);
            in.valuePicker("el.tooltip", e);
            in.lock = lockFor(e, EditPolicy.ANIM);
            in.label(Tr.c("mygui.prop.anim"));
            String preset = e.anim == null ? null : e.anim.preset;
            in.dropdown(Tr.c("mygui.prop.anim." + (preset == null ? "none" : preset)), () -> {
                List<ListPopup.Option> opts = new ArrayList<>();
                opts.add(new ListPopup.Option(Tr.c("mygui.prop.anim.none"), () -> mutate(() -> e.anim = null), preset == null, false));
                for (String id : Anim.PRESETS) {
                    opts.add(new ListPopup.Option(Tr.c("mygui.prop.anim." + id), () -> mutate(() -> {
                        if (e.anim == null) e.anim = new Anim();
                        e.anim.preset = id;
                    }), id.equals(preset), false));
                }
                return opts;
            });
            if (e.anim != null) {
                in.pair("el.anim.duration", Tr.c("mygui.prop.anim.duration"), e.anim.duration == null ? Anim.DEFAULT_DURATION : e.anim.duration, v -> {
                    if (v < 0 || v > Limits.MAX_ANIM_MS) return false;
                    e.anim.duration = v;
                    return true;
                }, "el.anim.delay", Tr.c("mygui.prop.anim.delay"), e.anim.delay == null ? 0 : e.anim.delay, v -> {
                    if (v < 0 || v > Limits.MAX_ANIM_MS) return false;
                    e.anim.delay = v == 0 ? null : v;
                    return true;
                });
            }
            in.lock = lockFor(e, EditPolicy.SOUNDS);
            if (t.isClickable() || t == ElementType.SLIDER) {
                in.picker(Tr.c("mygui.prop.hover_sound"), e.hoverSound, () -> soundEntries(id -> mutate(() -> e.hoverSound = id)), () -> mutate(() -> e.hoverSound = null));
                in.picker(Tr.c("mygui.prop.click_sound"), e.clickSound, () -> soundEntries(id -> mutate(() -> e.clickSound = id)), () -> mutate(() -> e.clickSound = null));
            }
        }

        in.lock = null;
        in.group("stack", Tr.c("mygui.inspector.group.stack"));
        if (in.open("stack")) {
            in.lock = function;
            if (t == ElementType.PANEL || (t == ElementType.SCROLL && e.list == null)) {
                String dir = e.stack == null ? "none" : e.stack.dir == null ? StackLayout.COLUMN : e.stack.dir;
                in.label(Tr.c("mygui.prop.stack"));
                in.dropdown(Tr.c("mygui.prop.stack." + dir), () -> List.of(
                        new ListPopup.Option(Tr.c("mygui.prop.stack.none"), () -> mutate(() -> e.stack = null), e.stack == null, false),
                        new ListPopup.Option(Tr.c("mygui.prop.stack.column"), () -> mutate(() -> setStackDir(e, StackLayout.COLUMN)), "column".equals(dir), false),
                        new ListPopup.Option(Tr.c("mygui.prop.stack.row"), () -> mutate(() -> setStackDir(e, StackLayout.ROW)), "row".equals(dir), false)));
                if (e.stack != null) {
                    in.pair("el.stack.gap", Tr.c("mygui.prop.stack_gap"), e.stack.gap == null ? 0 : e.stack.gap, v -> {
                        e.stack.gap = Math.clamp(v, 0, StackLayout.MAX_SPACING);
                        return true;
                    }, "el.stack.padding", Tr.c("mygui.prop.stack_padding"), e.stack.padding == null ? 0 : e.stack.padding, v -> {
                        e.stack.padding = Math.clamp(v, 0, StackLayout.MAX_SPACING);
                        return true;
                    });
                }
            }
            if (e.stack == null) {
                in.label(Tr.c("mygui.prop.stack_in"));
                in.dropdown(e.stackIn == null ? Tr.c("mygui.prop.stack_in.none") : Component.literal(e.stackIn), () -> {
                    List<ListPopup.Option> opts = new ArrayList<>();
                    opts.add(new ListPopup.Option(Tr.c("mygui.prop.stack_in.none"), () -> mutate(() -> e.stackIn = null), e.stackIn == null, false));
                    for (Element o : doc.gui().elements) {
                        if (o != e && o.stack != null) opts.add(new ListPopup.Option(Component.literal(o.id), () -> mutate(() -> e.stackIn = o.id), o.id.equals(e.stackIn), false));
                    }
                    return opts;
                });
                if (e.stackIn != null) in.hint(Tr.c("mygui.prop.stack_in.hint"));
            }
        }

        in.lock = null;
        in.group("bind", Tr.c("mygui.inspector.group.bind"));
        if (in.open("bind")) {
            in.lock = function;
            for (String field : BindFields.fieldsFor(e)) {
                if (field.equals(BindFields.SELECTED_VALUE)) {
                    in.text("el.bind." + field, Tr.c("mygui.prop.bind." + field), BindFields.get(e, field), Limits.MAX_TEXT_LENGTH, v -> {
                        BindFields.set(e, field, v);
                        return true;
                    }, null);
                    continue;
                }
                in.bindRow("el.bind." + field, Tr.c("mygui.prop.bind." + field), BindFields.get(e, field), v -> {
                    BindFields.set(e, field, v);
                    String stored = BindFields.get(e, field);
                    return stored == null || Placeholders.isValidSyntax(stored);
                }, e);
            }
            in.hint(Tr.c("mygui.prop.bind.hint"));
        }

        in.lock = null;
        if (t.isClickable()) {
            in.group("action", Tr.c("mygui.inspector.group.action"));
            if (in.open("action")) {
                in.lock = function;
                actionInspector(in, e);
            }
        }

        in.lock = null;
        in.group("player", Tr.c("mygui.inspector.group.player"));
        if (in.open("player")) {
            in.lock = function;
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
        in.lock = null;
        in.gap();
        in.actionRow();
    }

    /** Replaces the whole field: a binding holds one key, no text around it. */
    private List<CommandPalette.Entry> bindEntries(String field, Element e) {
        List<CommandPalette.Entry> list = new ArrayList<>();
        for (String key : catalog.keysFor(doc.gui(), e)) {
            if (Placeholders.isInput(key)) continue;
            list.add(new CommandPalette.Entry(Component.literal("{" + key + "}  ").append(valueName(key)), () -> {
                EditBox box = fields.get(field);
                if (box == null) return;
                setFocused(box);
                box.setFocused(true);
                box.setValue(key);
            }));
        }
        return list;
    }

    private List<CommandPalette.Entry> callArgEntries(String field, Element e) {
        List<CommandPalette.Entry> list = new ArrayList<>();
        for (String key : catalog.callArgKeys(doc.gui(), e)) {
            String token = "{" + key + "}";
            list.add(new CommandPalette.Entry(Component.literal(token + "  ").append(valueName(key)), () -> insertAtCursor(field, token)));
        }
        list.add(new CommandPalette.Entry(Tr.c("mygui.placeholder.param_custom"), () -> {
            EditBox box = insertAtCursor(field, "{param.}");
            if (box != null) box.moveCursor(-1, false);
        }));
        return list;
    }

    private void stepField(Insp in, Element e) {
        in.number("el.step", Tr.c("mygui.prop.step"), InputRules.step(e), v -> {
            if (v < 1) return false;
            e.step = v == 1 ? null : Integer.valueOf(v);
            return true;
        });
    }

    private void inputFormatFields(Insp in, Element e) {
        String type = InputRules.inputType(e);
        in.label(Tr.c("mygui.prop.input_type"));
        in.dropdown(Tr.c("mygui.prop.input_type." + type), () -> {
            List<ListPopup.Option> opts = new ArrayList<>();
            for (String option : List.of(InputRules.TEXT, InputRules.INTEGER, InputRules.PLAYER))
                opts.add(new ListPopup.Option(Tr.c("mygui.prop.input_type." + option), () -> mutate(() -> doc.setInputType(e, option)), option.equals(type), false));
            return opts;
        });
        switch (type) {
            case InputRules.INTEGER -> {
                in.pair("el.min", Tr.c("mygui.prop.min"), (int) InputRules.min(e), v -> {
                    e.min = (double) v;
                    return true;
                }, "el.max", Tr.c("mygui.prop.max"), (int) InputRules.max(e), v -> {
                    e.max = (double) v;
                    return true;
                });
                stepField(in, e);
            }
            case InputRules.TEXT -> in.number("el.maxLength", Tr.c("mygui.prop.max_length"), InputRules.maxLength(e), v -> {
                if (v < 1 || v > Limits.MAX_TEXT_LENGTH) return false;
                e.maxLength = v == Limits.MAX_TEXT_LENGTH ? null : Integer.valueOf(v);
                return true;
            });
            default -> { }
        }
    }

    private static List<CommandPalette.Entry> registryEntries(Set<Identifier> keys, Consumer<String> pick) {
        List<CommandPalette.Entry> list = new ArrayList<>();
        keys.stream().map(Identifier::toString).sorted().forEach(id -> list.add(new CommandPalette.Entry(Component.literal(id), () -> pick.accept(id))));
        return list;
    }

    private static List<CommandPalette.Entry> soundEntries(Consumer<String> pick) {
        return registryEntries(BuiltInRegistries.SOUND_EVENT.keySet(), id -> {
            pick.accept(id);
            Sounds.play(id);
        });
    }

    private void actionInspector(Insp in, Element e) {
        ActionType type = e.action == null ? null : e.action.type;
        String kind = type == null ? "none" : type == ActionType.CALL ? "call" : type == ActionType.OPEN_GUI ? "open_gui" : type == ActionType.OPEN_URL ? "open_url" : type == ActionType.CLOSE ? "close" : "run";
        in.label(Tr.c("mygui.prop.action_type"));
        in.dropdown(Tr.c("mygui.action." + kind), () -> List.of(
                new ListPopup.Option(Tr.c("mygui.action.none"), () -> setActionKind(e, null), type == null, false),
                new ListPopup.Option(Tr.c("mygui.action.close"), () -> setActionKind(e, "close"), type == ActionType.CLOSE, false),
                new ListPopup.Option(Tr.c("mygui.action.open_gui"), () -> setActionKind(e, "open"), type == ActionType.OPEN_GUI, false),
                new ListPopup.Option(Tr.c("mygui.action.open_url"), () -> setActionKind(e, "url"), type == ActionType.OPEN_URL, false),
                new ListPopup.Option(Tr.c("mygui.action.run"), () -> setActionKind(e, "run"), type != null && type.isRun(), false),
                new ListPopup.Option(Tr.c("mygui.action.call"), () -> setActionKind(e, "call"), type == ActionType.CALL, false)));
        if (type == ActionType.OPEN_URL) {
            in.text("el.url", Tr.c("mygui.prop.url"), e.action.url, Limits.MAX_URL_LENGTH, value -> {
                e.action.url = value.isBlank() ? null : value.strip();
                return CommandText.isWebUrl(e.action.url);
            }, Tr.c("mygui.prop.url.tip"));
        }
        if (type == ActionType.OPEN_GUI) openGuiFields(in, e);
        else if (type != null && type.isRun()) runFields(in, e);
        else if (type == ActionType.CALL) callFields(in, e);
    }

    private void callFields(Insp in, Element e) {
        Action action = e.action;
        ValueCatalog.ActionEntry known = catalog.action(action.ref);
        in.label(Tr.c("mygui.prop.call_action"));
        in.dropdown(action.ref == null ? Tr.c("mygui.inspector.choose") : Component.literal(known != null ? known.label() : action.ref), () -> {
            List<ListPopup.Option> opts = new ArrayList<>();
            for (ValueCatalog.ActionEntry entry : catalog.actions()) {
                Component tip = !entry.hasPermission() ? Tr.c("mygui.inspector.call.no_permission")
                        : entry.description() == null ? null : Component.literal(entry.description());
                opts.add(new ListPopup.Option(Component.literal(entry.label()), () -> mutate(() -> e.action.ref = entry.ref()),
                        entry.ref().equals(action.ref), false, entry.hasPermission(), tip));
            }
            return opts;
        }, Tr.c("mygui.inspector.call.none"));
        // A GUI whose plugin is gone must stay readable, so the stored name shows with a hint and nothing is cleared
        if (action.ref != null && known == null) in.note(Tr.c("mygui.inspector.call.unknown", action.ref), Theme.WARNING);
        if (known != null && known.description() != null) in.note(Component.literal(known.description()), Theme.TEXT_MUTED);
        if (known != null && !known.hasPermission()) in.note(Tr.c("mygui.inspector.call.no_permission"), Theme.WARNING);
        List<String> names = CallArgs.names(action);
        for (int i = 0; i < names.size(); i++) {
            int row = i;
            String valueField = "el.arg." + i + ".v";
            in.text("el.arg." + i + ".k", Tr.c("mygui.prop.arg_name", i + 1), names.get(i), 32, v -> CallArgs.rename(action, row, v), Tr.c("mygui.prop.arg_name.tip"));
            in.text(valueField, Tr.c("mygui.prop.arg_value"), action.args.get(names.get(i)), Limits.MAX_TEXT_LENGTH, v -> {
                CallArgs.setValue(action, row, v);
                return true;
            }, null);
            in.valuePicker(() -> callArgEntries(valueField, e));
            in.buttons(List.of(Tr.c("mygui.inspector.arg.remove")), List.of(() -> mutate(() -> CallArgs.remove(action, row))), -1);
        }
        in.buttons(List.of(Tr.c("mygui.inspector.arg.add")), List.of(() -> {
            if (names.size() >= Limits.MAX_CALL_ARGS) {
                Toasts.info(Tr.c("mygui.validation.call_args", Limits.MAX_CALL_ARGS, Limits.MAX_TEXT_LENGTH));
                return;
            }
            mutate(() -> CallArgs.add(action));
        }), -1);
        moreToggle(in);
        if (showActionMore) moreActionFields(in, action);
    }

    private void setActionKind(Element e, String kind) {
        mutate(() -> {
            if (kind == null) {
                e.action = null;
                return;
            }
            Action action = e.action == null ? new Action() : e.action;
            // A plugin's name means nothing to the other kinds, and their names nothing here
            if ("call".equals(kind) != (action.type == ActionType.CALL)) {
                action.ref = null;
                action.args = null;
            }
            switch (kind) {
                case "call" -> {
                    action.type = ActionType.CALL;
                    action.command = null;
                    action.more = null;
                    action.url = null;
                    if (CommandText.PUBLIC_PERMISSION.equals(action.permission)) action.permission = null;
                }
                case "close" -> action.type = ActionType.CLOSE;
                case "open" -> action.type = ActionType.OPEN_GUI;
                case "url" -> {
                    action.type = ActionType.OPEN_URL;
                    action.command = null;
                    action.more = null;
                    action.ref = null;
                }
                default -> {
                    if (action.type == null || !action.type.isRun()) action.type = ActionType.RUN_PLAYER;
                    if (action.type == ActionType.RUN_CONSOLE && (action.permission == null || action.permission.isBlank()))
                        action.permission = CommandText.PUBLIC_PERMISSION;
                }
            }
            e.action = action;
        });
    }

    private void openGuiFields(Insp in, Element e) {
        in.label(Tr.c("mygui.prop.target_gui"));
        Component current = e.action.ref == null ? Tr.c("mygui.inspector.choose") : Component.literal(e.action.ref);
        in.dropdown(current, () -> {
            List<ListPopup.Option> opts = new ArrayList<>();
            List<String> names = new ArrayList<>(serverGuis.keySet());
            if (!names.contains(doc.gui().id)) names.add(doc.gui().id);
            for (String name : names) {
                String title = serverGuis.getOrDefault(name, "");
                boolean admin = guiRows.stream().anyMatch(row -> name.equals(row.get("id").getAsString())
                        && row.has("access") && "admin".equals(row.getAsJsonObject("access").has("mode") ? row.getAsJsonObject("access").get("mode").getAsString() : ""));
                Component label = Component.literal(title.isEmpty() ? name : name + "  " + title);
                opts.add(new ListPopup.Option(label, () -> mutate(() -> e.action.ref = name), name.equals(e.action.ref), false));
                if (admin && name.equals(e.action.ref)) { /* warning drawn below */ }
            }
            return opts;
        }, Tr.c("mygui.inspector.no_guis"));
        if (!in.build && in.fullyVisible(14)) {
            String target = e.action.ref;
            ui.button(in.x, in.y, in.w, 14, Tr.c("mygui.inspector.open_target"), Ui.Kind.GHOST, target != null && serverGuis.containsKey(target), null, () -> openTarget(target));
        }
        in.y += 18;
        if (e.action.ref != null && guiRows.stream().anyMatch(row -> e.action.ref.equals(row.get("id").getAsString())
                && row.has("access") && row.get("access").isJsonObject()
                && "admin".equals(row.getAsJsonObject("access").has("mode") ? row.getAsJsonObject("access").get("mode").getAsString() : "")))
            in.note(Tr.c("mygui.validation.admin_gui", e.action.ref), Theme.WARNING);
    }

    private void openTarget(String target) {
        if (!doc.isDirty()) {
            load(target);
            return;
        }
        popup = new ConfirmDialog(Tr.c("mygui.editor.confirm.discard.title"), Tr.c("mygui.editor.confirm.discard.body"),
                Tr.c("mygui.editor.confirm.discard.yes"), Tr.c("mygui.editor.confirm.discard.no"), true, () -> {
            popup = null;
            load(target);
        }, () -> popup = null);
    }

    private void runFields(Insp in, Element e) {
        Action action = e.action;
        boolean template = action.ref != null && (action.command == null || action.command.isBlank());
        in.label(Tr.c("mygui.prop.command_source"));
        in.dropdown(Tr.c(template ? "mygui.prop.command_template" : "mygui.prop.command_own"), () -> List.of(
                new ListPopup.Option(Tr.c("mygui.prop.command_own"), () -> mutate(() -> useOwnCommand(e)), !template, false),
                new ListPopup.Option(Tr.c("mygui.prop.command_template"), () -> mutate(() -> useTemplate(e)), template, false)));
        if (template) {
            in.label(Tr.c("mygui.prop.command_template"));
            Component current = action.ref == null ? Tr.c("mygui.inspector.choose") : Component.literal(templateLabel(action.ref));
            in.dropdown(current, () -> {
                List<ListPopup.Option> opts = new ArrayList<>();
                for (JsonObject info : actionInfo) {
                    String name = info.get("name").getAsString();
                    opts.add(new ListPopup.Option(Component.literal(templateLabel(name)), () -> mutate(() -> {
                        e.action.ref = name;
                        e.action.command = null;
                        e.action.type = "console".equals(info.has("as") ? info.get("as").getAsString() : "player") ? ActionType.RUN_CONSOLE : ActionType.RUN_PLAYER;
                    }), name.equals(e.action.ref), false));
                }
                return opts;
            }, Tr.c("mygui.inspector.no_actions"));
            in.note(Tr.c("mygui.action." + action.type.name().toLowerCase(java.util.Locale.ROOT)), Theme.TEXT_MUTED);
        } else {
            in.text("el.command", Tr.c("mygui.prop.command"), action.command, Limits.MAX_COMMAND_LENGTH, value -> {
                String command = CommandText.normalize(value);
                action.command = command == null || command.isBlank() ? null : command;
                return command == null || command.isBlank() || CommandText.validate(command) == null;
            }, Tr.c("mygui.inspector.command.hint"));
            if (!in.build && in.fullyVisible(14)) {
                ui.button(in.x, in.y, in.w, 14, Tr.c("mygui.inspector.choose"), Ui.Kind.GHOST, !commandNames.isEmpty() && in.lock == null, null,
                        () -> openSuggest(action.command == null ? "" : action.command));
            }
            in.y += 18;
            int chain = action.more == null ? 0 : action.more.size();
            for (int i = 0; i < chain; i++) {
                int index = i;
                in.text("el.more." + i, Tr.c("mygui.prop.command_next", i + 2), action.more.get(i), Limits.MAX_COMMAND_LENGTH, value -> {
                    String next = CommandText.normalize(value);
                    action.more.set(index, next == null ? "" : next);
                    return next != null && !next.isBlank() && CommandText.validate(next) == null;
                }, null);
            }
            in.dropdown(Tr.c("mygui.placeholder.insert_input"), () -> commandInputOptions(action), Tr.c("mygui.placeholder.no_inputs"));
            in.buttons(List.of(Tr.c("mygui.inspector.chain.add"), Tr.c("mygui.inspector.chain.remove")), List.of(() -> {
                if ((action.more == null ? 1 : action.more.size() + 1) >= Limits.MAX_CHAIN_COMMANDS) {
                    Toasts.info(Tr.c("mygui.validation.chain_length", Limits.MAX_CHAIN_COMMANDS));
                    return;
                }
                mutate(() -> {
                    if (action.more == null) action.more = new ArrayList<>();
                    action.more.add("");
                });
            }, () -> {
                if (action.more == null || action.more.isEmpty()) return;
                mutate(() -> {
                    action.more.removeLast();
                    if (action.more.isEmpty()) action.more = null;
                });
            }), -1);
            boolean console = action.type == ActionType.RUN_CONSOLE;
            boolean allowed = ClientSession.canConsole();
            in.label(Tr.c("mygui.prop.run_as"));
            in.dropdown(Tr.c(console ? "mygui.action.run_console" : "mygui.action.run_player"), () -> List.of(
                    new ListPopup.Option(Tr.c("mygui.action.run_player"), () -> mutate(() -> setConsole(e, false)), !console, false),
                    new ListPopup.Option(Tr.c("mygui.action.run_console"), allowed ? () -> mutate(() -> setConsole(e, true)) : () -> {},
                            console, false, allowed, allowed ? null : Tr.c("mygui.inspector.command.console_locked"))));
            in.note(Tr.c(console ? "mygui.inspector.command.console" : "mygui.inspector.command.player"), console ? Theme.WARNING : Theme.TEXT_MUTED);
            if (console && !action.inputIds().isEmpty()) in.note(Tr.c("mygui.inspector.command.console_input"), Theme.WARNING);
        }
        boolean everyone = isEveryone(action);
        in.label(Tr.c("mygui.prop.click_who"));
        in.dropdown(Tr.c(everyone ? "mygui.prop.click_everyone" : "mygui.prop.click_permission"), () -> List.of(
                new ListPopup.Option(Tr.c("mygui.prop.click_everyone"), () -> mutate(() -> setEveryone(e, true)), everyone, false),
                new ListPopup.Option(Tr.c("mygui.prop.click_permission"), () -> mutate(() -> setEveryone(e, false)), !everyone, false)));
        if (!everyone) {
            in.text("el.perm", Tr.c("mygui.prop.permission"), action.permission, Limits.MAX_PERMISSION_LENGTH, value -> {
                String node = CommandText.permission(value);
                action.permission = node;
                return node == null || CommandText.isPermission(node);
            }, null);
        }
        in.check(Tr.c("mygui.prop.close_after"), Boolean.TRUE.equals(action.closeAfter), () -> mutate(() -> action.closeAfter = !Boolean.TRUE.equals(action.closeAfter)));
        moreToggle(in);
        if (showActionMore) {
            moreActionFields(in, action);
            if (!template && action.command != null) {
                if (!in.build && in.fullyVisible(14))
                    ui.button(in.x, in.y, in.w, 14, Tr.c("mygui.inspector.test"), Ui.Kind.NORMAL, in.lock == null, Tr.c("mygui.inspector.test.tip"), () -> testCommand(e));
                in.y += 18;
            }
        }
        in.note(Tr.c("mygui.inspector.command.secrets"), Theme.TEXT_MUTED);
    }

    private void moreToggle(Insp in) {
        if (!in.build && in.fullyVisible(14)) {
            ui.button(in.x, in.y, in.w, 14, Tr.c(showActionMore ? "mygui.action.more.hide" : "mygui.action.more.show"), Ui.Kind.GHOST, true, null, () -> {
                showActionMore = !showActionMore;
                inspectorDirty = true;
            });
        }
        in.y += 18;
    }

    private void moreActionFields(Insp in, Action action) {
        in.text("el.confirm", Tr.c("mygui.prop.confirm"), action.confirm, Limits.MAX_TEXT_LENGTH, value -> {
            action.confirm = value.isBlank() ? null : value;
            return true;
        }, null);
        in.text("el.confirm_yes", Tr.c("mygui.prop.confirm_yes"), action.confirmYes, Limits.MAX_TEXT_LENGTH, value -> {
            action.confirmYes = value.isBlank() ? null : value;
            return true;
        }, null);
        in.text("el.confirm_no", Tr.c("mygui.prop.confirm_no"), action.confirmNo, Limits.MAX_TEXT_LENGTH, value -> {
            action.confirmNo = value.isBlank() ? null : value;
            return true;
        }, null);
        in.check(Tr.c("mygui.prop.confirm_danger"), Boolean.TRUE.equals(action.confirmDanger),
                () -> mutate(() -> action.confirmDanger = Boolean.TRUE.equals(action.confirmDanger) ? null : Boolean.TRUE));
        in.number("el.cooldown", Tr.c("mygui.prop.cooldown"), action.cooldown == null ? 0 : action.cooldown, value -> {
            if (value < 0 || value > Limits.MAX_COOLDOWN_SECONDS) return false;
            action.cooldown = value == 0 ? null : value;
            return true;
        });
        in.note(Tr.c("mygui.inspector.command.cooldown"), Theme.TEXT_MUTED);
        in.text("el.feedback", Tr.c("mygui.prop.feedback"), action.feedback, Limits.MAX_TEXT_LENGTH, value -> {
            action.feedback = value.isBlank() ? null : value;
            return true;
        }, null);
        in.note(Tr.c("mygui.inspector.command.feedback"), Theme.TEXT_MUTED);
        String denied = action.whenDenied == null ? "normal" : action.whenDenied;
        in.label(Tr.c("mygui.prop.when_denied"));
        in.dropdown(Tr.c("mygui.prop.when_denied." + denied), () -> List.of(
                new ListPopup.Option(Tr.c("mygui.prop.when_denied.normal"), () -> mutate(() -> action.whenDenied = null), action.whenDenied == null, false),
                new ListPopup.Option(Tr.c("mygui.prop.when_denied.disabled"), () -> mutate(() -> action.whenDenied = "disabled"), "disabled".equals(action.whenDenied), false),
                new ListPopup.Option(Tr.c("mygui.prop.when_denied.hidden"), () -> mutate(() -> action.whenDenied = "hidden"), "hidden".equals(action.whenDenied), false)));
    }

    private void useOwnCommand(Element e) {
        Action action = e.action;
        if (action.ref != null) action.ref = null;
        action.url = null;
        if (action.command == null) action.command = "";
    }

    private void useTemplate(Element e) {
        Action action = e.action;
        action.command = null;
        action.more = null;
        if (action.ref == null && !actionNames.isEmpty()) action.ref = actionNames.get(0);
    }

    private void setConsole(Element e, boolean console) {
        e.action.type = console ? ActionType.RUN_CONSOLE : ActionType.RUN_PLAYER;
        if (console && (e.action.permission == null || e.action.permission.isBlank())) e.action.permission = CommandText.PUBLIC_PERMISSION;
        if (!console && CommandText.PUBLIC_PERMISSION.equals(e.action.permission)) e.action.permission = null;
    }

    private void setEveryone(Element e, boolean everyone) {
        if (everyone) e.action.permission = e.action.type == ActionType.RUN_CONSOLE ? CommandText.PUBLIC_PERMISSION : null;
        else if (e.action.permission == null || CommandText.PUBLIC_PERMISSION.equals(e.action.permission)) e.action.permission = "";
    }

    private boolean isEveryone(Action action) {
        if (action.type == ActionType.RUN_CONSOLE) return CommandText.PUBLIC_PERMISSION.equals(action.permission);
        return action.permission == null;
    }

    private String templateLabel(String name) {
        for (JsonObject info : actionInfo) {
            if (!name.equals(info.get("name").getAsString())) continue;
            String description = info.has("description") ? info.get("description").getAsString() : "";
            return description.isBlank() ? name : name + " — " + description;
        }
        return name;
    }

    private void openSuggest(String current) {
        SuggestPopup suggest = new SuggestPopup(width - Theme.RIGHT_W, 80, Theme.RIGHT_W - 8, () -> popup = null, this::applySuggestion);
        popup = suggest;
        String text = current == null ? "" : current;
        if (text.contains(" ")) {
            JsonObject body = new JsonObject();
            body.addProperty("partial", text);
            suggestRequest = ClientSession.request(Protocol.EDITOR_SUGGEST, body);
        } else {
            String prefix = text.strip().toLowerCase(java.util.Locale.ROOT);
            List<String> local = new ArrayList<>();
            for (String name : commandNames) if (name.startsWith(prefix)) local.add(name);
            suggest.setOptions(local);
        }
    }

    private void applySuggestion(String suggestion) {
        Element element = doc == null ? null : doc.primary();
        if (element == null || element.action == null || !EditLocks.functionEditable(doc.gui(), element)) return;
        mutate(() -> {
            String current = element.action.command == null ? "" : element.action.command;
            if (!current.contains(" ")) element.action.command = suggestion;
            else if (suggestion.contains(" ")) element.action.command = CommandText.normalize(suggestion);
            else element.action.command = current.substring(0, current.lastIndexOf(' ') + 1) + suggestion;
        });
    }

    /** Runs with the start values. An empty field has none, and a command must not run with the reference in it. */
    private String commandForTest(Element e) {
        return Placeholders.fillInputs(e.action.command, id -> doc.gui().find(id).map(InputRules::startValue).filter(v -> !v.isEmpty())
                .or(() -> doc.gui().find(id).filter(o -> o.min != null).map(o -> String.valueOf(InputRules.min(o)))).orElse(null));
    }

    private void testCommand(Element e) {
        String command = commandForTest(e);
        if (Placeholders.hasInputToken(command)) {
            Toasts.info(Tr.c("mygui.inspector.test.needs_values"));
            return;
        }
        popup = new ConfirmDialog(Tr.c("mygui.inspector.test.title"), Tr.c("mygui.inspector.test.body"),
                Tr.c("mygui.inspector.test.yes"), Tr.c("mygui.inspector.test.no"), true, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("command", command);
            body.addProperty("mode", e.action.type == ActionType.RUN_CONSOLE ? "console" : "player");
            ClientSession.request(Protocol.EDITOR_TEST, body);
            popup = null;
        }, () -> popup = null);
    }

    private void showCommands() {
        if (doc == null) return;
        List<ListPopup.Option> opts = new ArrayList<>();
        for (Element element : doc.gui().elements) {
            if (element.action == null || element.action.type == null || !element.action.type.isRun()) continue;
            String text = element.action.command != null ? String.join(" ; ", element.action.commands()) : element.action.ref;
            if (text == null) continue;
            String id = element.id;
            opts.add(new ListPopup.Option(Component.literal(id + "  " + text), () -> {
                doc.select(id, false);
                inspectorDirty = true;
            }));
        }
        popup = new ListPopup(40, 28, 200, width, height, opts, Tr.c("mygui.editor.commands.empty"), () -> popup = null, ui);
    }

    private void align(int mode) {
        warnLocked(doc.blockedBy(EditPolicy.LAYOUT));
        mutate(() -> doc.align(mode));
    }

    private boolean setRect(Element e, int x, int y, int w, int h) {
        if (w < 1 || h < 1) return false;
        e.rect.x = x;
        e.rect.y = y;
        e.rect.w = w;
        e.rect.h = h;
        doc.clamp(e);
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
        invalidFields.clear();
        change.run();
        doc.dropCheckpointIfUnchanged();
        doc.revalidate();
        inspectorDirty = true;
    }

    private void deleteSelected() {
        if (doc.selection().isEmpty()) return;
        warnLocked(doc.blockedStructure());
        mutate(doc::deleteSelected);
    }

    private void duplicateSelected() {
        if (doc.selection().isEmpty()) return;
        warnLocked(doc.blockedStructure());
        insertElements(doc::duplicateSelected);
    }

    private Component issueText(ValidationIssue i) {
        return Tr.c(i.key(), i.args());
    }

    /** Layout-Helfer für den Eigenschaften-Bereich (siehe {@link #inspector(boolean)}). */
    private final class Insp {
        final boolean build;
        final int x = width - Theme.RIGHT_W + 6, w = Theme.RIGHT_W - 12;
        final int top = toolbarHeightPx(), bottom = height;
        int y = top + 6 - inspectorScroll;
        /** Why the next rows are read-only, null while they are free. Set the same way in both passes, it never changes the layout. */
        Component lock;

        Insp(boolean build) {
            this.build = build;
        }

        boolean visible(int h) {
            return y + h > top && y < bottom;
        }

        /** The scissor only clips a partial row; only a fully visible one may take clicks or show a tooltip. */
        boolean fullyVisible(int h) {
            return fullyVisibleAt(y, h);
        }

        boolean fullyVisibleAt(int rowY, int h) {
            return rowY >= top && rowY + h <= bottom;
        }

        void title(Component c) {
            if (!build) ui.text(ui.clip(c.getString(), w), x, y, Theme.TEXT);
            y += 13;
        }

        void group(String id, Component c) {
            if (!build) {
                boolean active = fullyVisibleAt(y - 1, 12);
                boolean hov = active && ui.hover(x - 2, y - 1, w + 4, 12) && popup == null;
                if (hov) ui.g.fill(x - 2, y - 1, x + w + 2, y + 11, Theme.SURFACE_RAISED);
                ui.text((COLLAPSED.contains(id) ? "▸ " : "▾ ") + c.getString(), x, y + 1, Theme.ACCENT);
                if (active) ui.region(x - 2, y - 1, w + 4, 12, e -> {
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
            if (!build) {
                ui.text(ui.clip(c.getString(), lock == null ? w : w - 10), x, y, Theme.TEXT_MUTED);
                mark(y, 10 + Theme.FIELD_H);
            }
            y += 10;
        }

        /** Lock mark at the end of a row, with the reason while the mouse is over the row. */
        private void mark(int rowY, int rowH) {
            if (lock == null || !visible(rowH)) return;
            ui.lockMark(x + w - 7, rowY, Theme.TEXT_DISABLED);
            if (fullyVisibleAt(rowY, rowH) && ui.hover(x, rowY, w, rowH) && popup == null) ui.tooltip(lock);
        }

        void hint(Component c) {
            note(c, Theme.TEXT_DISABLED);
        }

        void note(Component c, int color) {
            int h = ui.wrappedHeight(c, w);
            if (!build && visible(h)) ui.wrapped(c, x, y, w, color);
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
                box.setResponder(v -> {
                    edit(key, box, () -> apply.apply(v));
                    if (!syncing) updateValueSuggest(key, box);
                });
            } else if (lock == null && tip != null && fullyVisibleAt(y - 10, 10) && ui.hover(x, y - 10, w, 10)) {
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
                mark(y, 10 + Theme.FIELD_H);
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
            } else if (fullyVisible(Theme.FIELD_H)) {
                int shown = Colors.isValid(value) ? Colors.parse(value, fallback) : fallback;
                ui.swatch(x, y, sw, Theme.FIELD_H, shown);
                if (lock == null && ui.hover(x, y, sw, Theme.FIELD_H)) ui.tooltip(Tr.c("mygui.color.pick"));
                int sy = y;
                if (lock == null) ui.region(x, y, sw, Theme.FIELD_H, e -> popup = new ColorPopup(x - 100, sy + 16, width, height, List.of(key.startsWith("bg.") ? "style.color" : "style." + key.substring(3)),
                        key.startsWith("bg.") ? "style.color" : "style." + key.substring(3), shown, (p, c) -> {
                    mutate(() -> set.accept(c == null ? null : Colors.format(c)));
                }, () -> popup = null, true));
            }
            y += Theme.FIELD_H + 4;
        }

        void texture(Component label, String hash, Consumer<String> set) {
            label(label);
            if (!build && fullyVisible(16)) {
                int bw = w - 20;
                ui.button(x, y, bw, 14, Tr.c(hash == null ? "mygui.prop.image.choose" : "mygui.prop.image.change"), Ui.Kind.NORMAL, lock == null,
                        lock != null ? lock : Tr.c("mygui.prop.image.tip"), () -> minecraft.gui.setScreen(new ImageConverterScreen(EditorScreen.this, h -> mutate(() -> set.accept(h)))));
                ui.button(x + bw + 4, y, 16, 14, Component.literal("✕"), Ui.Kind.GHOST, hash != null && lock == null, Tr.c("mygui.prop.image.remove"), () -> mutate(() -> set.accept(null)));
            }
            y += 18;
        }

        /** Search over game ids. {@code clear} may be null when a value is required. */
        void picker(Component label, String value, java.util.function.Supplier<List<CommandPalette.Entry>> entries, Runnable clear) {
            label(label);
            if (!build && fullyVisible(16)) {
                int bw = clear == null ? w : w - 20;
                ui.button(x, y, bw, 14, value == null ? Tr.c("mygui.inspector.choose") : Component.literal(value), Ui.Kind.NORMAL, lock == null, lock,
                        () -> popup = new CommandPalette(width, height, entries.get(), () -> popup = null));
                if (clear != null) ui.button(x + bw + 4, y, 16, 14, Component.literal("✕"), Ui.Kind.GHOST, value != null && lock == null, lock, clear);
            }
            y += 18;
        }

        void valuePicker(String field, Element e) {
            valuePicker(() -> valueEntries(field, e));
        }

        void valuePicker(java.util.function.Supplier<List<CommandPalette.Entry>> entries) {
            if (!build && fullyVisible(14)) {
                ui.button(x, y, w, 14, Tr.c("mygui.placeholder.insert"), Ui.Kind.GHOST, lock == null, lock,
                        () -> popup = new CommandPalette(width, height, entries.get(), () -> popup = null));
            }
            y += 18;
        }

        /** Key field with a small picker beside it, so six bindings stay compact. */
        void bindRow(String key, Component label, String value, Function<String, Boolean> apply, Element e) {
            label(label);
            int fieldW = w - 18;
            if (build) {
                EditBox box = box(key, x, y, fieldW, value == null ? "" : value, 66, label);
                box.setResponder(v -> {
                    edit(key, box, () -> apply.apply(v));
                    if (!syncing) updateValueSuggest(key, box);
                });
            } else if (fullyVisible(Theme.FIELD_H)) {
                ui.button(x + fieldW + 2, y, 16, Theme.FIELD_H, Component.literal("+"), Ui.Kind.GHOST, lock == null, lock != null ? lock : Tr.c("mygui.placeholder.insert"),
                        () -> popup = new CommandPalette(width, height, bindEntries(key, e), () -> popup = null));
            }
            y += Theme.FIELD_H + 4;
        }

        void check(Component label, boolean value, Runnable toggle) {
            if (!build && fullyVisible(11)) {
                if (lock == null) {
                    ui.checkbox(x, y, w, label, value, toggle);
                } else {
                    // Lock tip first: a clipped label's checkbox tip, drawn after it, replaces it
                    // over the checkbox; the lock strip at the right keeps the lock tip, and an
                    // unclipped label sets no tip, so mark's tip stands there as before.
                    mark(y + 1, 11);
                    ui.checkboxLocked(x, y, w - 10, label, value);
                }
            }
            y += 13;
        }

        void buttons(List<Component> labels, List<Runnable> actions, int selected) {
            // Measured in both passes, so the build pass advances by the same height the
            // draw pass uses. A line that is only partly visible draws no button at all,
            // so it can neither be clicked nor show a tooltip; a fully visible wrapped
            // line still can, exactly like a fully visible single row did before.
            int[] labelWidths = labels.stream().mapToInt(c -> font.width(c.getString())).toArray();
            SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(w, labelWidths);
            if (!build) {
                for (int i = 0; i < labels.size(); i++) {
                    SegmentedButtonLayout.Place p = places[i];
                    if (!fullyVisibleAt(y + p.y(), SegmentedButtonLayout.BUTTON_H)) continue;
                    ui.button(x + p.x(), y + p.y(), p.width(), SegmentedButtonLayout.BUTTON_H, labels.get(i),
                            i == selected ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, lock == null, lock, actions.get(i));
                }
            }
            y += SegmentedButtonLayout.height(SegmentedButtonLayout.rows(places));
        }

        void dropdown(Component current, java.util.function.Supplier<List<ListPopup.Option>> options) {
            dropdown(current, options, null);
        }

        void dropdown(Component current, java.util.function.Supplier<List<ListPopup.Option>> options, Component empty) {
            if (!build && fullyVisible(14)) {
                int dy = y;
                boolean hov = lock == null && ui.hover(x, y, w, 14) && popup == null;
                ui.g.fill(x, y, x + w, y + 14, hov ? Theme.SURFACE_RAISED : Theme.SURFACE_SUNKEN);
                ui.g.outline(x, y, w, 14, hov ? Theme.ACCENT : Theme.LINE);
                ui.text(ui.clip(current.getString(), w - 16), x + 4, y + 3, lock == null ? Theme.TEXT : Theme.TEXT_DISABLED);
                if (lock == null) ui.text("▾", x + w - 9, y + 3, Theme.TEXT_MUTED);
                mark(y + 3, 14);
                if (lock == null) ui.region(x, y, w, 14, e -> popup = new ListPopup(x, dy + 15, w, width, height, options.get(), empty, () -> popup = null, ui));
            }
            y += 18;
        }

        void actionRow() {
            int bw = (w - 3) / 2;
            if (!build && fullyVisible(14)) {
                boolean free = doc.blockedStructure().size() < doc.selection().size();
                Component locked = Tr.c("mygui.lock.structure");
                ui.button(x, y, bw, 14, Tr.c("mygui.editor.duplicate"), Ui.Kind.NORMAL, free, free ? Tr.c("mygui.editor.duplicate.tip") : locked, EditorScreen.this::duplicateSelected);
                ui.button(x + bw + 3, y, bw, 14, Tr.c("mygui.editor.delete"), Ui.Kind.DANGER, free, free ? Tr.c("mygui.editor.delete.tip") : locked, EditorScreen.this::deleteSelected);
            }
            y += 18;
        }

        private EditBox box(String key, int bx, int by, int bw, String value, int maxLen, Component narration) {
            EditBox box = new EditBox(font, bx, by, bw, Theme.FIELD_H, narration);
            box.setMaxLength(maxLen);
            box.setValue(value);
            box.setVisible(by >= top && by + Theme.FIELD_H <= bottom);
            if (lock != null) {
                box.setEditable(false);
                box.setTextColorUneditable(Theme.TEXT_DISABLED);
            } else if (doc != null) {
                // A rebuild from a resize or another screen recreates this widget; restore invalid
                // typed text for this field and selection instead of the model value.
                String invalid = invalidFields.get(editScope(key));
                if (invalid != null) {
                    box.setValue(invalid);
                    box.setTextColor(Theme.ERROR);
                }
            }
            fields.put(key, box);
            addRenderableWidget(box);
            return box;
        }
    }

    /** Eingabe in einem Feld: ein Undo-Schritt pro Feld-Bearbeitung, ungültige Werte rot. */
    private void edit(String key, EditBox box, java.util.function.Supplier<Boolean> apply) {
        if (syncing || doc == null) return;
        String scope = editScope(key);
        if ("ver.msg".equals(key)) {
            boolean ok = apply.get();
            box.setTextColor(ok ? 0xFFE0E0E0 : Theme.ERROR);
            rememberInvalid(scope, box, ok);
            return;
        }
        if (!scope.equals(editingField)) {
            doc.checkpoint();
            editingField = scope;
        }
        boolean ok = apply.get();
        box.setTextColor(ok ? 0xFFE0E0E0 : Theme.ERROR);
        rememberInvalid(scope, box, ok);
        // An invalid or unchanged value leaves the document at the checkpoint: drop that dead
        // undo step and end the run, so the next value checkpoints again and one undo still
        // restores the value from before this field was edited.
        if (doc.dropCheckpointIfUnchanged()) editingField = null;
        doc.revalidate();
    }

    /**
     * The field key plus the selected elements, by object identity. The same field on a newly
     * selected element starts its own undo step, however the selection changed. Identity, not
     * the id, so renaming the selected element does not split its edit run.
     */
    private String editScope(String key) {
        return key + selectionSuffix();
    }

    private String selectionSuffix() {
        StringBuilder suffix = new StringBuilder();
        for (Element e : doc.selected()) suffix.append('\0').append(System.identityHashCode(e));
        return suffix.toString();
    }

    private static String scopeSuffix(String scope) {
        int separator = scope.indexOf('\0');
        return separator < 0 ? "" : scope.substring(separator);
    }

    /** Keeps invalid text for a widget rebuild; a valid value follows the model again. */
    private void rememberInvalid(String scope, EditBox box, boolean ok) {
        if (ok) invalidFields.remove(scope);
        else invalidFields.put(scope, box.getValue());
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
        if (b != null && !b.isFocused()) {
            // The synced model value replaces any invalid text typed in this field.
            if (doc != null) invalidFields.remove(editScope(key));
            b.setValue(String.valueOf(v));
        }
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
        if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE || (spaceHeld && event.button() == InputConstants.MOUSE_BUTTON_LEFT)) {
            drag = Drag.PAN;
            dragStartX = event.x();
            dragStartY = event.y();
            panStartX = panX;
            panStartY = panY;
            return;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return;
        dragStartX = event.x();
        dragStartY = event.y();

        // Ziehpunkte der Einzelauswahl haben Vorrang
        Element primary = resizable();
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
            marqueeKeep.clear();
            marqueeKeep.addAll(doc.selection());
            marqueeX = (int) event.x();
            marqueeY = (int) event.y();
            marqueeW = marqueeH = 0;
        }
    }

    private String pendingFocus;

    private void startDrag(Drag kind) {
        doc.checkpoint();
        drag = kind;
        dragWarned = false;
        dragOrigins.clear();
        for (Element e : doc.selected()) dragOrigins.put(e.id, new Rect(e.rect.x, e.rect.y, e.rect.w, e.rect.h));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (doc == null || drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
        int grid = event.hasAltDown() ? 1 : GRIDS[gridIndex];
        double ddx = (event.x() - dragStartX) / zoom, ddy = (event.y() - dragStartY) / zoom;
        switch (drag) {
            case PAN -> {
                panX = panStartX + (int) Math.round(event.x() - dragStartX);
                panY = panStartY + (int) Math.round(event.y() - dragStartY);
                clampPan();
                return true;
            }
            case LAYER -> {
                if (Math.abs(event.y() - dragStartY) < 3) return true;
                int rows = doc.gui().elements.size();
                layerDropIndex = Math.clamp(((int) event.y() - layerListY() + Theme.ROW_H / 2) / Theme.ROW_H + layerScroll, 0, rows);
                return true;
            }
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
                if (!dragWarned && (offX != 0 || offY != 0)) {
                    dragWarned = true;
                    warnLocked(doc.blockedBy(EditPolicy.LAYOUT));
                }
                for (Element e : doc.selected()) {
                    Rect orig = dragOrigins.get(e.id);
                    if (orig == null || !doc.allows(e, EditPolicy.LAYOUT)) continue;
                    e.rect.x = orig.x + offX;
                    e.rect.y = orig.y + offY;
                    doc.clamp(e);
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
                y1 = Math.min(doc.maxBottom(p), Math.max(y1, y0 + 2));
                List<Snapping.Guide> found = new ArrayList<>();
                if (!event.hasAltDown()) {
                    List<Rect> others = new ArrayList<>();
                    for (Element e : doc.gui().elements) if (e != p && !doc.isHidden(e.id)) others.add(e.rect);
                    if (h == 0 || h == 6 || h == 7) x0 = Math.min(edge(x0, others, true, grid, found), x1 - 2);
                    if (h == 2 || h == 3 || h == 4) x1 = Math.max(edge(x1, others, true, grid, found), x0 + 2);
                    if (h == 0 || h == 1 || h == 2) y0 = Math.min(edge(y0, others, false, grid, found), y1 - 2);
                    if (h == 4 || h == 5 || h == 6) y1 = Math.max(edge(y1, others, false, grid, found), y0 + 2);
                }
                guides = found;
                if (event.hasShiftDown() && h % 2 == 0) {
                    Rect kept = Snapping.keepAspect(o, h, x0, y0, x1, y1);
                    guides = List.of();
                    // Past the GUI edge the proportions can't hold, so the element waits there
                    if (kept.x < 0 || kept.y < 0 || kept.right() > doc.gui().size.w || kept.bottom() > doc.maxBottom(p)) return true;
                    x0 = kept.x;
                    y0 = kept.y;
                    x1 = kept.right();
                    y1 = kept.bottom();
                }
                p.rect.x = x0;
                p.rect.y = y0;
                p.rect.w = x1 - x0;
                p.rect.h = y1 - y0;
                if (EditLocks.isPluginGui(doc.gui())) doc.clamp(p);
            }
            case MARQUEE -> {
                int ax = (int) dragStartX, ay = (int) dragStartY, bx = (int) event.x(), by = (int) event.y();
                marqueeX = Math.min(ax, bx);
                marqueeY = Math.min(ay, by);
                marqueeW = Math.abs(bx - ax);
                marqueeH = Math.abs(by - ay);
                Set<String> keep = event.hasShiftDown() ? marqueeKeep : Set.of();
                doc.selection().clear();
                doc.selection().addAll(keep);
                double gx0 = toGuiX(marqueeX), gy0 = toGuiY(marqueeY), gx1 = toGuiX(marqueeX + marqueeW), gy1 = toGuiY(marqueeY + marqueeH);
                for (Element e : doc.gui().elements) {
                    Rect r = e.rect;
                    if (doc.isPickable(e.id) && r.x < gx1 && r.right() > gx0 && r.y < gy1 && r.bottom() > gy0) doc.selection().add(e.id);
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
                    // Revalidate first: a stack member dragged along the stack axis only
                    // differs from the checkpoint until StackLayout snaps it back, so
                    // dropping the checkpoint beforehand would keep a dead undo step
                    // and lose the redo branch saved at drag start.
                    doc.revalidate();
                    doc.dropCheckpointIfUnchanged();
                    syncFields();
                }
                case LAYER -> {
                    if (layerDropIndex >= 0) {
                        // The list shows the top element first, the model stores it last
                        int size = doc.gui().elements.size(), from = doc.gui().elements.indexOf(doc.gui().find(layerDragId).orElse(null));
                        int target = size - layerDropIndex;
                        if (target > from) target--;
                        int index = target;
                        if (from >= 0) mutate(() -> doc.moveToIndex(layerDragId, index));
                    }
                    layerDragId = null;
                    layerDropIndex = -1;
                }
                case PALETTE -> {
                    boolean moved = Math.abs(event.x() - dragStartX) > 3 || Math.abs(event.y() - dragStartY) > 3;
                    if (dragType != null && doc.canAdd()) {
                        int gx, gy;
                        if (moved && inCanvas(event.x(), event.y())) {
                            gx = Snapping.toGrid((int) Math.round(toGuiX(event.x())), GRIDS[gridIndex]);
                            gy = Snapping.toGrid((int) Math.round(toGuiY(event.y())), GRIDS[gridIndex]);
                        } else if (!moved) {
                            int[] center = doc.defaultDropPoint();
                            gx = center[0];
                            gy = center[1];
                        } else {
                            gx = gy = -1;
                        }
                        if (gx >= 0) addElement(dragType, gx, gy);
                    }
                }
                case MARQUEE -> marqueeKeep.clear();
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
        closeValueSuggest();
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
            int viewH = height - toolbarHeightPx();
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

    private int edge(int value, List<Rect> others, boolean vertical, int grid, List<Snapping.Guide> found) {
        Snapping.Edge edge = Snapping.snapEdge(value, others, vertical, vertical ? doc.gui().size.w : doc.gui().size.h, grid);
        if (edge.guide() != null) found.add(edge.guide());
        return edge.pos();
    }

    private void openContextMenu(int x, int y, boolean onElement) {
        List<ListPopup.Option> opts = new ArrayList<>();
        if (onElement) {
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.duplicate"), this::duplicateSelected));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.copy"), doc::copy));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.forward"), () -> reorder(1)));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.backward"), () -> reorder(-1)));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.to_front"), () -> reorderToEdge(true)));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.to_back"), () -> reorderToEdge(false)));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.style.copy"), doc::copyStyle));
            if (doc.hasStyleClipboard()) opts.add(new ListPopup.Option(Tr.c("mygui.editor.style.paste"), this::pasteStyle));
            opts.add(new ListPopup.Option(Tr.c("mygui.editor.zoom_selection"), this::zoomToSelection));
        }
        if (doc.hasClipboard()) opts.add(new ListPopup.Option(Tr.c("mygui.editor.paste"), () -> insertElements(doc::paste)));
        if (onElement) opts.add(new ListPopup.Option(Tr.c("mygui.editor.delete"), this::deleteSelected, false, true));
        if (opts.isEmpty()) return;
        popup = new ListPopup(x, y, 90, width, height, opts, null, () -> popup = null, ui);
    }

    private void openPalette() {
        List<CommandPalette.Entry> list = new ArrayList<>();
        cmd(list, "mygui.editor.save", this::save);
        cmd(list, "mygui.editor.save_release", () -> save(true));
        cmd(list, "mygui.editor.preview", this::preview);
        cmd(list, "mygui.editor.preview_real", this::previewReal);
        for (ElementType t : PALETTE) {
            list.add(new CommandPalette.Entry(Tr.c("mygui.palette.add", Tr.c("mygui.element." + t.id())), () -> {
                if (doc.canAdd()) addElement(t, doc.defaultDropPoint()[0], doc.defaultDropPoint()[1]);
            }));
        }
        cmd(list, "mygui.palette.align.left", () -> align(0));
        cmd(list, "mygui.palette.align.hcenter", () -> align(1));
        cmd(list, "mygui.palette.align.right", () -> align(2));
        cmd(list, "mygui.palette.align.top", () -> align(3));
        cmd(list, "mygui.palette.align.vcenter", () -> align(4));
        cmd(list, "mygui.palette.align.bottom", () -> align(5));
        cmd(list, "mygui.inspector.distribute.h", () -> distribute(true));
        cmd(list, "mygui.inspector.distribute.v", () -> distribute(false));
        cmd(list, "mygui.editor.to_front", () -> reorderToEdge(true));
        cmd(list, "mygui.editor.to_back", () -> reorderToEdge(false));
        cmd(list, "mygui.editor.style.copy", doc::copyStyle);
        cmd(list, "mygui.editor.style.paste", this::pasteStyle);
        cmd(list, "mygui.editor.group", () -> mutate(doc::groupSelected));
        cmd(list, "mygui.editor.ungroup", () -> mutate(doc::ungroupSelected));
        cmd(list, "mygui.editor.duplicate", this::duplicateSelected);
        cmd(list, "mygui.editor.delete", this::deleteSelected);
        cmd(list, "mygui.block.save", this::saveBlock);
        cmd(list, "mygui.block.insert", () -> blockPicker(false));
        cmd(list, "mygui.block.delete", () -> blockPicker(true));
        cmd(list, "mygui.editor.zoom_fit", this::fitZoom);
        cmd(list, "mygui.editor.zoom_selection", this::zoomToSelection);
        cmd(list, "mygui.editor.gui.duplicate", this::duplicateGui);
        cmd(list, "mygui.editor.gui.export", this::exportGui);
        cmd(list, "mygui.settings.title", () -> minecraft.gui.setScreen(new EditorSettingsScreen(this)));
        cmd(list, "mygui.help.title", () -> popup = new HelpPopup(width, height));
        popup = new CommandPalette(width, height, list, () -> popup = null);
    }

    private static void cmd(List<CommandPalette.Entry> list, String key, Runnable action) {
        list.add(new CommandPalette.Entry(Tr.c(key), action));
    }

    /** Continues as a new, unsaved GUI. This one's unsaved changes stay in its draft. */
    private void duplicateGui() {
        if (doc.isDirty()) writeDraft();
        GuiDefinition copy = GuiCodec.copy(doc.gui());
        String base = copy.id.length() > 24 ? copy.id.substring(0, 24) : copy.id;
        String id = base + "_copy";
        for (int n = 2; serverGuis.containsKey(id); n++) id = base + "_copy" + n;
        copy.id = id;
        EditLocks.detach(copy);
        openDocument(copy);
        doc.markUnsaved();
        baselineConsole.clear();
        inspectorDirty = true;
        Toasts.info(Tr.c("mygui.editor.gui.duplicated", id));
    }

    private void exportGui() {
        if (!Ids.isValid(doc.gui().id)) {
            Toasts.error(Tr.c("mygui.validation.gui_id"));
            return;
        }
        try {
            Path file = minecraft.gameDirectory.toPath().resolve("mygui-exports").resolve(doc.gui().id + ".json");
            Files.createDirectories(file.getParent());
            // Through a temporary file, so a crash mid-write leaves the previous export intact.
            Path tmp = file.resolveSibling(doc.gui().id + ".json.tmp");
            Files.writeString(tmp, GuiCodec.toPrettyJson(doc.gui()), StandardCharsets.UTF_8);
            try {
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
            Toasts.success(Tr.c("mygui.editor.gui.exported", "mygui-exports/" + file.getFileName()));
        } catch (IOException e) {
            Toasts.error(Tr.c("mygui.editor.gui.export_failed"));
        }
    }

    /** The file is untrusted: size is checked first, the validator marks problems and the server checks again on save. */
    private void importGui(Path file) {
        GuiDefinition imported;
        try {
            if (Files.size(file) > Limits.MAX_GUI_JSON_BYTES) {
                Toasts.error(Tr.c("mygui.error.upload_too_large", Limits.MAX_GUI_JSON_BYTES / 1024));
                return;
            }
            imported = GuiCodec.fromJson(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | GuiCodec.CodecException e) {
            Toasts.error(Tr.c("mygui.editor.gui.import_failed"));
            return;
        }
        // Only the server's plugin GUIs have a policy. Anywhere else the file's copy would just lock the editor for nothing.
        if (guiRows.stream().noneMatch(row -> row.has("provider") && row.get("id").getAsString().equals(imported.id))) EditLocks.detach(imported);
        Runnable open = () -> {
            openDocument(imported);
            doc.markUnsaved();
            // Empty baseline: every console command in the file must be confirmed on save
            baselineConsole.clear();
            inspectorDirty = true;
        };
        if (doc != null && doc.isDirty()) {
            popup = new ConfirmDialog(Tr.c("mygui.editor.confirm.discard.title"), Tr.c("mygui.editor.confirm.discard.body"),
                    Tr.c("mygui.editor.confirm.discard.yes"), Tr.c("mygui.editor.confirm.discard.no"), true, open, () -> popup = null);
        } else {
            open.run();
        }
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (popup != null) {
            popup.charTyped(event);
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) spaceHeld = false;
        return super.keyReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) {
                // Esc bypasses the dialog's cancel action, so drop the pending force here as the "no" button does.
                if (popup == consoleConfirm) {
                    consoleConfirm = null;
                    pendingForce = false;
                }
                popup = null;
            }
            return true;
        }
        if (valueSuggest != null && valueSuggest.keyPressed(event)) return true;
        boolean ctrl = event.hasControlDown();
        int k = event.shortcutKey();
        if (doc == null) {
            if (event.isEscape() || MenuKeyClient.pressed(event, MenuKey.BUILTIN, MenuKey.EDITOR)) {
                onClose();
                return true;
            }
            return super.keyPressed(event);
        }
        if (ctrl && k == 's') {
            save();
            return true;
        }
        // Undo/redo belong to the editor, also while a field has focus: EditBox has no text undo,
        // and the help promises Ctrl+Z/Y unconditionally. Copy, paste and select-all stay with the
        // field below, because EditBox handles them itself.
        if (ctrl && (k == 'y' || (k == 'z' && event.hasShiftDown()))) {
            redo();
            return true;
        }
        if (ctrl && k == 'z') {
            undo();
            return true;
        }
        // Tippen in einem Feld hat Vorrang; Esc verlässt das Feld
        if (getFocused() instanceof EditBox box && box.isFocused()) {
            if (box == fields.get("el.command") && event.key() == InputConstants.KEY_TAB) {
                openSuggest(box.getValue());
                return true;
            }
            if (event.isEscape() || event.isConfirmation()) {
                setFocused(null);
                box.setFocused(false);
                editingField = null;
                return true;
            }
            return super.keyPressed(event);
        }
        if (event.key() == InputConstants.KEY_SPACE) {
            spaceHeld = true;
            return true;
        }
        if (ctrl && k == 'g') {
            boolean ungroup = event.hasShiftDown();
            mutate(() -> {
                if (ungroup) doc.ungroupSelected();
                else doc.groupSelected();
            });
            return true;
        }
        if (ctrl && k == 'k') {
            openPalette();
            return true;
        }
        if (event.key() == InputConstants.KEY_F1) {
            popup = new HelpPopup(width, height);
            return true;
        }
        if (event.key() == InputConstants.KEY_TAB) {
            doc.cycleSelection(event.hasShiftDown() ? -1 : 1);
            inspectorDirty = true;
            return true;
        }
        if (ctrl && k == '0') {
            zoom = 1;
            panX = panY = 0;
            return true;
        }
        if (ctrl && k == '1') {
            fitZoom();
            return true;
        }
        if (ctrl && k == '2') {
            zoomToSelection();
            return true;
        }
        if (ctrl && event.hasAltDown() && k == 'c') {
            doc.copyStyle();
            return true;
        }
        if (ctrl && event.hasAltDown() && k == 'v') {
            pasteStyle();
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
            insertElements(doc::paste);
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
            long elapsed = now - lastNudge;
            // A backwards clock step makes the elapsed time negative; start a new undo step then.
            boolean checkpointed = elapsed < 0 || elapsed > 800;
            if (checkpointed) doc.checkpoint();
            lastNudge = now;
            warnLocked(doc.blockedBy(EditPolicy.LAYOUT));
            doc.moveSelected(dx, dy);
            // At the canvas edge (or with only locked elements selected) nothing moved: drop the
            // dead checkpoint so redo survives and the next undo reaches the previous real edit,
            // and end the nudge run so the next press checkpoints again instead of moving
            // without a snapshot.
            if (checkpointed && doc.dropCheckpointIfUnchanged()) lastNudge = 0;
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
        // Last, so every shortcut above wins. onClose still asks before unsaved changes go.
        if (MenuKeyClient.pressed(event, MenuKey.BUILTIN, MenuKey.EDITOR)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        if (carryRequest == null && !carryQueue.isEmpty() && System.nanoTime() - carryNextAt >= 0) sendCarry();
        // Crash protection. A draft still waiting on the banner is not overwritten, it may be the only copy.
        if (++draftTicks >= DRAFT_INTERVAL_TICKS) {
            draftTicks = 0;
            if (doc != null && draft == null && drag == Drag.NONE && doc.isDirty()) writeDraft();
        }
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
        if (!files.isEmpty() && files.getFirst().getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
            if (ClientSession.isCreator()) importGui(files.getFirst());
            return;
        }
        // Bild direkt auf den Editor ziehen: öffnet den Konverter für das gewählte Element bzw. den Hintergrund
        if (doc == null || files.isEmpty()) return;
        Element e = doc.primary();
        Consumer<String> target;
        if (e != null && !doc.allows(e, EditPolicy.STYLE) || e == null && !EditLocks.guiAllows(doc.gui(), EditPolicy.BACKGROUND)) {
            Toasts.info(Tr.c("mygui.lock.group"));
            return;
        }
        if (e != null && (e.type == ElementType.IMAGE || e.type == ElementType.BUTTON)) target = h -> e.style().icon = h;
        else if (e == null) target = h -> {
            if (doc.gui().background == null) doc.gui().background = GuiDefinition.Background.plain();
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
