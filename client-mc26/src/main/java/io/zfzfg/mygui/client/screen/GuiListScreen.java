package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.AccessBarLayout;
import io.zfzfg.mygui.client.core.BottomBarLayout;
import io.zfzfg.mygui.client.core.EditLocks;
import io.zfzfg.mygui.client.core.GuiListLayout;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Scrollable GUI list: search, access, duplicate, delete, versions. */
public final class GuiListScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private final EditorScreen editor;
    private final Ui ui = new Ui();
    private final List<JsonObject> rows = new ArrayList<>();
    private final Map<String, String> groupTitles = new LinkedHashMap<>();
    private EditBox search;
    private EditBox extra;
    private boolean consoleOnly;
    private boolean warningsOnly;
    private int scroll;
    private int contentHeight;
    private boolean stackedButtons;
    private Popup popup;

    /** A field or a popup is using the keyboard. A menu key waits. */
    public boolean menuKeyBlocked() {
        return popup != null || getFocused() instanceof EditBox;
    }
    private String accessGui;
    private String accessMode = "all";
    private String duplicateFrom;
    private String duplicateRequest;

    public GuiListScreen(EditorScreen editor) {
        super(Tr.c("mygui.list.title"));
        this.editor = editor;
    }

    @Override
    protected void init() {
        EditorLook.enter(this);
        // A resize rebuilds the widgets and re-runs init, so carry the typed texts over
        // or the filter and the open bar's field would vanish at the old height.
        String searchText = search == null ? "" : search.getValue();
        String extraText = extra == null ? null : extra.getValue();
        search = new EditBox(font, 8, 22, 160, 14, Tr.c("mygui.list.search"));
        search.setMaxLength(48);
        search.setHint(Tr.c("mygui.list.search"));
        if (!searchText.isEmpty()) search.setValue(searchText);
        search.setResponder(v -> scroll = 0);
        addRenderableWidget(search);
        if (accessGui != null) createAccessField(extraText);
        else if (duplicateFrom != null) {
            var field = BottomBarLayout.duplicate(width, height).field();
            createExtraField(field.x(), field.y(), field.w(), Tr.c("mygui.prop.gui_id"), 32, extraText);
        }
        if (rows.isEmpty()) ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG);
        ui.begin(g, mouseX, mouseY);
        ui.text(Tr.c("mygui.list.title"), 8, 6, Theme.TEXT);
        ui.button(width - 70, 4, 62, 14, Tr.c("mygui.list.back"), Ui.Kind.GHOST, true, null, this::back);
        int y = 42;
        var header = GuiListLayout.header(width);
        ui.checkbox(header.firstX(), 22, header.firstW(), Tr.c("mygui.list.console_only"), consoleOnly, () -> { consoleOnly = !consoleOnly; scroll = 0; });
        ui.checkbox(header.secondX(), 22, header.secondW(), Tr.c("mygui.list.warnings_only"), warningsOnly, () -> { warningsOnly = !warningsOnly; scroll = 0; });
        List<JsonObject> shown = filtered();
        if (shown.isEmpty()) ui.text(Tr.c("mygui.list.empty"), 8, y, Theme.TEXT_DISABLED);
        int view = height - y - (accessGui != null ? BottomBarLayout.accessReserve(width)
                : duplicateFrom != null ? BottomBarLayout.duplicateReserve() : 8);
        stackedButtons = buttonsStacked();
        int rowStep = stackedButtons ? 52 : 36;
        int rowHeight = stackedButtons ? 50 : 34;
        Map<String, List<JsonObject>> byGroup = grouped(shown);
        boolean headings = byGroup.size() > 1 || (!byGroup.isEmpty() && !byGroup.containsKey(""));
        contentHeight = 0;
        for (var entry : byGroup.entrySet()) contentHeight += (headings ? 14 : 0) + entry.getValue().size() * rowStep;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - Math.max(0, view))));
        g.enableScissor(0, y, width, y + Math.max(0, view));
        int rowY = y - scroll;
        for (var entry : byGroup.entrySet()) {
            if (headings) {
                String heading = entry.getKey().isEmpty() ? Tr.s("mygui.look.group.none") : groupTitles.getOrDefault(entry.getKey(), entry.getKey());
                if (rowY + 12 > y && rowY < y + view) ui.text(ui.clip(heading, width - 16), 8, rowY + 2, Theme.TEXT_MUTED);
                rowY += 14;
            }
            for (JsonObject row : entry.getValue()) {
                if (rowY + rowHeight > y && rowY < y + view) drawRow(row, rowY, rowY >= y && rowY + rowHeight <= y + view);
                rowY += rowStep;
            }
        }
        g.disableScissor();
        if (accessGui != null) drawAccess();
        if (duplicateFrom != null) drawDuplicate();
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        super.extractRenderState(g, mouseX, mouseY, partial);
        Toasts.render(g);
    }

    /** Named groups in server order, then whatever has none. A group only organises, so filters still apply per row. */
    private Map<String, List<JsonObject>> grouped(List<JsonObject> shown) {
        Map<String, List<JsonObject>> out = new LinkedHashMap<>();
        for (String id : groupTitles.keySet()) out.put(id, new ArrayList<>());
        List<JsonObject> loose = new ArrayList<>();
        for (JsonObject row : shown) {
            if (row.has("group")) out.computeIfAbsent(row.get("group").getAsString(), k -> new ArrayList<>()).add(row);
            else loose.add(row);
        }
        out.values().removeIf(List::isEmpty);
        if (!loose.isEmpty()) out.put("", loose);
        return out;
    }

    private void drawRow(JsonObject row, int y, boolean active) {
        String id = row.get("id").getAsString();
        String title = row.has("title") ? row.get("title").getAsString() : "";
        int console = row.has("consoleCount") ? row.get("consoleCount").getAsInt() : 0;
        int commands = row.has("commandCount") ? row.get("commandCount").getAsInt() : 0;
        boolean warn = row.has("warnings") && row.getAsJsonArray("warnings").size() > 0;
        int rowHeight = stackedButtons ? 50 : 34;
        ui.g.fill(6, y, width - 6, y + rowHeight, Theme.SURFACE);
        ui.g.outline(6, y, width - 12, rowHeight, Theme.LINE);
        var columns = GuiListLayout.columns(width);
        ui.text(ui.clip(title.isEmpty() ? id : title, columns.titleW()), GuiListLayout.ROW_X, y + 4, Theme.TEXT);
        ui.text(ui.clip(id, columns.titleW()), GuiListLayout.ROW_X, y + 16, Theme.TEXT_MUTED);
        ui.text(ui.clip(Tr.c("mygui.list.commands", commands, console).getString(), columns.secondW()), columns.secondX(), y + 4, console > 0 ? Theme.WARNING : Theme.TEXT_MUTED);
        ui.text(ui.clip(accessText(row), columns.secondW()), columns.secondX(), y + 16, Theme.TEXT_MUTED);
        var third = GuiListLayout.third(width, warn);
        ui.text(ui.clip(statusText(row), third.statusW()), third.x(), y + 4, Theme.TEXT);
        String by = row.has("updatedBy") ? row.get("updatedBy").getAsString() : "";
        String provider = row.has("provider") ? row.get("provider").getAsString() : null;
        boolean providerActive = row.has("providerActive") && row.get("providerActive").getAsBoolean();
        if (provider != null) {
            String badge = Tr.s(providerActive ? "mygui.list.provider" : "mygui.list.provider_inactive", provider);
            ui.text(ui.clip(badge, third.subW()), third.x(), y + 16, providerActive ? Theme.ACCENT : Theme.WARNING);
            if (active && ui.hover(third.x(), y + 16, third.subW(), 10)) ui.tooltip(Tr.c(providerActive ? "mygui.list.provider.tip" : "mygui.plugin.inactive", provider));
        } else if (!by.isEmpty()) {
            ui.text(ui.clip(Tr.s("mygui.list.by", by), third.subW()), third.x(), y + 16, Theme.TEXT_DISABLED);
        }
        if (warn) {
            ui.text("!", third.warnX(), y + 4, Theme.WARNING);
            if (active && ui.hover(width - 22, y, 16, 16)) ui.tooltip(warningTip(row));
        }
        // The scissor only hides a partial row; its buttons would still take clicks below the view or under the bar.
        if (!active) return;
        boolean editorOpen = !row.has("editorOpen") || row.get("editorOpen").getAsBoolean();
        // A plugin GUI only opens for what its policy releases, and the label says so
        boolean reset = provider != null && providerActive;
        Component design = Tr.c("mygui.list.design");
        Component openLabel = Tr.c(provider != null ? "mygui.list.released_fields" : "mygui.list.open");
        Component duplicate = Tr.c("mygui.list.duplicate");
        Component remove = Tr.c(reset ? "mygui.list.reset" : "mygui.list.delete");
        Component access = Tr.c("mygui.list.access");
        Component versions = Tr.c("mygui.editor.versions");
        int designW = ClientSession.isCreator() ? buttonWidth(design) : 0;
        int openW = ClientSession.isCreator() && editorOpen ? buttonWidth(openLabel) : 0;
        int duplicateW = ClientSession.isCreator() ? buttonWidth(duplicate) : 0;
        int removeW = ClientSession.isCreator() || ClientSession.canManage() ? buttonWidth(remove) : 0;
        int accessW = ClientSession.canManage() ? buttonWidth(access) : 0;
        int versionsW = ClientSession.canVersions() ? buttonWidth(versions) : 0;
        int count = 0;
        int total = 0;
        if (ClientSession.isCreator()) {
            total += designW + duplicateW;
            count += 2;
            if (editorOpen) {
                total += openW;
                count++;
            }
        }
        if (removeW > 0) {
            total += removeW;
            count++;
        }
        if (accessW > 0) {
            total += accessW;
            count++;
        }
        if (versionsW > 0) {
            total += versionsW;
            count++;
        }
        if (count > 1) total += 4 * (count - 1);
        int buttonY = y + (stackedButtons ? 32 : 16);
        int cursor = stackedButtons ? Math.max(6, width - total - 10) : Math.max(516, width - total - 10);
        if (ClientSession.isCreator()) {
            ui.button(cursor, buttonY, designW, 14, design, Ui.Kind.NORMAL, true, Tr.c("mygui.look.design.tip.creator"),
                    () -> minecraft.gui.setScreen(new LookScreen(this, id)));
            cursor += designW + 4;
            if (editorOpen) {
                ui.button(cursor, buttonY, openW, 14, openLabel, Ui.Kind.NORMAL, true, null, () -> open(id));
                cursor += openW + 4;
            }
            ui.button(cursor, buttonY, duplicateW, 14, duplicate, Ui.Kind.GHOST, true, null, () -> startDuplicate(id));
            cursor += duplicateW + 4;
        }
        if (ClientSession.isCreator() || ClientSession.canManage()) {
            // An active plugin would only bring its GUI back, so it can be reset instead
            if (reset) ui.button(cursor, buttonY, removeW, 14, remove, Ui.Kind.DANGER, true, Tr.c("mygui.list.reset.tip"), () -> confirmReset(id));
            else ui.button(cursor, buttonY, removeW, 14, remove, Ui.Kind.DANGER, true, null, () -> confirmDelete(row));
            cursor += removeW + 4;
        }
        if (ClientSession.canManage()) {
            ui.button(cursor, buttonY, accessW, 14, access, Ui.Kind.NORMAL, true, null, () -> startAccess(row));
            cursor += accessW + 4;
        }
        if (ClientSession.canVersions())
            ui.button(cursor, buttonY, versionsW, 14, versions, Ui.Kind.GHOST, true, null,
                    () -> minecraft.gui.setScreen(new VersionsScreen(editor, id)));
    }

    /** Label width plus padding, like the editor toolbar, so DE and EN texts are never clipped. */
    private int buttonWidth(Component label) {
        return font.width(label) + 12;
    }

    /**
     * Buttons sit beside the row info only when they fit after x=516. The widest row for the
     * current rights decides, so all rows keep one height. Otherwise they get their own line
     * and stay on screen at narrow widths such as 640 or 683.
     */
    private boolean buttonsStacked() {
        int count = 0;
        int total = 0;
        if (ClientSession.isCreator()) {
            total += buttonWidth(Tr.c("mygui.list.design"))
                    + Math.max(buttonWidth(Tr.c("mygui.list.open")), buttonWidth(Tr.c("mygui.list.released_fields")))
                    + buttonWidth(Tr.c("mygui.list.duplicate"));
            count += 3;
        }
        if (ClientSession.isCreator() || ClientSession.canManage()) {
            total += Math.max(buttonWidth(Tr.c("mygui.list.delete")), buttonWidth(Tr.c("mygui.list.reset")));
            count++;
        }
        if (ClientSession.canManage()) {
            total += buttonWidth(Tr.c("mygui.list.access"));
            count++;
        }
        if (ClientSession.canVersions()) {
            total += buttonWidth(Tr.c("mygui.editor.versions"));
            count++;
        }
        if (count == 0) return false;
        total += 4 * (count - 1);
        return 516 + total > width - 10;
    }

    private void drawAccess() {
        var bar = BottomBarLayout.access(width, height);
        int y = bar.top();
        ui.g.fill(0, y - 4, width, height, Theme.SURFACE);
        ui.text(ui.clip(Tr.c("mygui.access.title", accessGui).getString(), width - 16), 8, y, Theme.TEXT);
        var all = bar.all();
        var admin = bar.admin();
        var permission = bar.permission();
        var save = bar.save();
        var cancel = bar.cancel();
        ui.button(all.x(), all.y(), all.w(), all.h(), Tr.c("mygui.access.all"), "all".equals(accessMode) ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, true, null, () -> accessMode = "all");
        ui.button(admin.x(), admin.y(), admin.w(), admin.h(), Tr.c("mygui.access.admin"), "admin".equals(accessMode) ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, true, null, () -> accessMode = "admin");
        ui.button(permission.x(), permission.y(), permission.w(), permission.h(), Tr.c("mygui.prop.click_permission"), "permission".equals(accessMode) ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, true, null, () -> accessMode = "permission");
        ui.button(save.x(), save.y(), save.w(), save.h(), Tr.c("mygui.access.save"), Ui.Kind.PRIMARY, true, null, this::saveAccess);
        ui.button(cancel.x(), cancel.y(), cancel.w(), cancel.h(), Tr.c("mygui.access.cancel"), Ui.Kind.GHOST, true, null, this::cancelAccess);
    }

    private void drawDuplicate() {
        var bar = BottomBarLayout.duplicate(width, height);
        int y = bar.top();
        ui.g.fill(0, y - 4, width, height, Theme.SURFACE);
        ui.text(Tr.c("mygui.list.duplicate.title"), 8, y, Theme.TEXT);
        var duplicate = bar.duplicate();
        var cancel = bar.cancel();
        ui.button(duplicate.x(), duplicate.y(), duplicate.w(), duplicate.h(), Tr.c("mygui.list.duplicate.yes"), Ui.Kind.PRIMARY, true, null, this::sendDuplicate);
        ui.button(cancel.x(), cancel.y(), cancel.w(), cancel.h(), Tr.c("mygui.access.cancel"), Ui.Kind.GHOST, true, null, this::cancelDuplicate);
    }

    private void open(String id) {
        editor.openFromList(id);
        minecraft.gui.setScreen(editor);
    }

    private void confirmDelete(JsonObject row) {
        String id = row.get("id").getAsString();
        int versions = row.has("versionCount") ? row.get("versionCount").getAsInt() : 0;
        popup = new ConfirmDialog(Tr.c("mygui.list.delete.title"), Tr.c("mygui.list.delete.body", id, versions),
                Tr.c("mygui.list.delete.yes"), Tr.c("mygui.list.delete.no"), true, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("gui", id);
            ClientSession.request(Protocol.EDITOR_DELETE, body);
            popup = null;
        }, () -> popup = null);
    }

    private void confirmReset(String id) {
        popup = new ConfirmDialog(Tr.c("mygui.list.reset.title"), Tr.c("mygui.list.reset.body", id),
                Tr.c("mygui.list.reset.yes"), Tr.c("mygui.list.reset.no"), true, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("gui", id);
            ClientSession.request(Protocol.EDITOR_RESET, body);
            popup = null;
        }, () -> popup = null);
    }

    private void startAccess(JsonObject row) {
        accessGui = row.get("id").getAsString();
        duplicateFrom = null;
        JsonObject access = row.has("access") && row.get("access").isJsonObject() ? row.getAsJsonObject("access") : new JsonObject();
        accessMode = access.has("mode") ? access.get("mode").getAsString() : "all";
        createAccessField(access.has("permission") ? access.get("permission").getAsString() : null);
    }

    private void saveAccess() {
        if (accessGui == null) return;
        JsonObject body = new JsonObject();
        body.addProperty("gui", accessGui);
        body.addProperty("mode", accessMode);
        if ("permission".equals(accessMode) && extra != null) body.addProperty("permission", extra.getValue().strip().toLowerCase(Locale.ROOT));
        ClientSession.request(Protocol.EDITOR_ACCESS, body);
        accessGui = null;
        if (extra != null) removeWidget(extra);
        extra = null;
    }

    private void cancelAccess() {
        accessGui = null;
        if (extra != null) removeWidget(extra);
        extra = null;
    }

    private void startDuplicate(String id) {
        duplicateFrom = id;
        accessGui = null;
        var field = BottomBarLayout.duplicate(width, height).field();
        createExtraField(field.x(), field.y(), field.w(), Tr.c("mygui.prop.gui_id"), 32, id + "_copy");
    }

    /** At narrow widths the field drops beside Save instead of running off screen (see AccessBarLayout). */
    private void createAccessField(String value) {
        var field = AccessBarLayout.field(width, height);
        createExtraField(field.x(), field.y(), field.w(), Tr.c("mygui.prop.permission"), Limits.MAX_PERMISSION_LENGTH, value);
    }

    /** The bar field is a widget at the window bottom, so init recreates it after a resize rebuild. */
    private void createExtraField(int x, int y, int w, Component label, int maxLength, String value) {
        if (extra != null) removeWidget(extra);
        extra = new EditBox(font, x, y, w, 14, label);
        extra.setMaxLength(maxLength);
        if (value != null) extra.setValue(value);
        addRenderableWidget(extra);
    }

    private void cancelDuplicate() {
        duplicateFrom = null;
        if (extra != null) removeWidget(extra);
        extra = null;
    }

    private void sendDuplicate() {
        if (duplicateFrom == null || extra == null || !Ids.isValid(extra.getValue())) {
            Toasts.error(Tr.c("mygui.start.id.invalid"));
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("gui", duplicateFrom);
        body.addProperty("copy", true);
        duplicateRequest = ClientSession.request(Protocol.EDITOR_LOAD, body);
    }

    private List<JsonObject> filtered() {
        String q = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT);
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject row : rows) {
            String id = row.get("id").getAsString();
            String title = row.has("title") ? row.get("title").getAsString() : "";
            if (!q.isEmpty() && !id.contains(q) && !title.toLowerCase(Locale.ROOT).contains(q)) continue;
            int console = row.has("consoleCount") ? row.get("consoleCount").getAsInt() : 0;
            if (consoleOnly && console == 0) continue;
            boolean warn = row.has("warnings") && row.getAsJsonArray("warnings").size() > 0;
            if (warningsOnly && !warn) continue;
            out.add(row);
        }
        return out;
    }

    private static String accessText(JsonObject row) {
        if (!row.has("access") || !row.get("access").isJsonObject()) return Tr.s("mygui.access.all");
        JsonObject access = row.getAsJsonObject("access");
        String mode = access.has("mode") ? access.get("mode").getAsString() : "all";
        return switch (mode) {
            case "admin" -> Tr.s("mygui.access.admin");
            case "permission" -> Tr.s("mygui.access.permission", access.has("permission") ? access.get("permission").getAsString() : "");
            default -> Tr.s("mygui.access.all");
        };
    }

    private static String statusText(JsonObject row) {
        int latest = row.has("latest") ? row.get("latest").getAsInt() : 0;
        int released = row.has("released") ? row.get("released").getAsInt() : 0;
        if (latest <= 0) return "";
        if (released <= 0) return Tr.s("mygui.list.status_draft", latest);
        if (released == latest) return Tr.s("mygui.list.status_live", released);
        return Tr.s("mygui.list.status_both", released, latest);
    }

    private static Component warningTip(JsonObject row) {
        StringBuilder text = new StringBuilder();
        for (JsonElement item : row.getAsJsonArray("warnings")) {
            if (!item.isJsonObject()) continue;
            JsonObject warning = item.getAsJsonObject();
            JsonArray args = warning.has("args") ? warning.getAsJsonArray("args") : new JsonArray();
            Object[] values = new Object[args.size()];
            for (int i = 0; i < values.length; i++) values[i] = args.get(i).getAsString();
            if (!text.isEmpty()) text.append('\n');
            text.append(Tr.s(warning.get("key").getAsString(), values));
        }
        return Component.literal(text.toString());
    }

    @Override
    public void onEnvelope(Envelope env) {
        switch (env.type()) {
            case Protocol.EDITOR_LIST_RESULT -> {
                ClientSession.applyRights(env);
                rows.clear();
                groupTitles.clear();
                for (JsonElement item : env.arr("groups")) {
                    if (item.isJsonObject() && item.getAsJsonObject().has("id")) {
                        JsonObject group = item.getAsJsonObject();
                        groupTitles.put(group.get("id").getAsString(), group.has("title") ? group.get("title").getAsString() : group.get("id").getAsString());
                    }
                }
                for (JsonElement item : env.arr("guis")) if (item.isJsonObject()) rows.add(item.getAsJsonObject());
            }
            case Protocol.EDITOR_SAVED -> {
                if (Protocol.KIND_RESET.equals(env.str("kind"))) {
                    Toasts.success(Tr.c("mygui.list.reset.done", env.str("gui")));
                    editor.onGuiReset(env.str("gui"));
                }
                ClientSession.request(Protocol.EDITOR_LIST, new JsonObject());
            }
            case Protocol.EDITOR_LOAD_RESULT -> {
                if (duplicateRequest == null || !duplicateRequest.equals(env.id()) || extra == null) {
                    // The editor reloading a GUI that was just reset. It isn't the screen showing, so it gets this from here.
                    editor.onEnvelope(env);
                    return;
                }
                duplicateRequest = null;
                try {
                    GuiDefinition gui = GuiCodec.fromTree(env.obj("gui"));
                    gui.id = extra.getValue().strip();
                    EditLocks.detach(gui);
                    byte[] json = GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8);
                    JsonObject commit = new JsonObject();
                    commit.addProperty("release", false);
                    commit.addProperty("baseVersion", 0);
                    if (ClientSession.upload(Protocol.KIND_GUI, json, commit) == null) Toasts.error(Tr.c("mygui.error.upload_failed"));
                    cancelDuplicate();
                } catch (GuiCodec.CodecException e) {
                    Toasts.error(Tr.c(e.key));
                }
            }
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
        int view = Math.max(0, height - 42 - (accessGui != null ? BottomBarLayout.accessReserve(width)
                : duplicateFrom != null ? BottomBarLayout.duplicateReserve() : 8));
        int max = Math.max(0, contentHeight - view);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.round(scrollY * 18)));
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
            if (accessGui != null) cancelAccess();
            else if (duplicateFrom != null) cancelDuplicate();
            else back();
            return true;
        }
        // The editor's key closes the editor this list belongs to, asking first if it has unsaved changes. Typing wins.
        if (!(getFocused() instanceof EditBox) && MenuKeyClient.pressed(event, MenuKey.BUILTIN, MenuKey.EDITOR)) {
            back();
            editor.onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
