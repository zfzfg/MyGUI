package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.BottomBarLayout;
import io.zfzfg.mygui.client.core.GuiSkinChoice;
import io.zfzfg.mygui.client.core.LookHeadingLayout;
import io.zfzfg.mygui.client.core.Skin;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.client.ui.ListPopup;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Picks a pixel design without opening the editor. Players only change their own look, one GUI at a time.
 * Creators can also set the server default, an alias and groups.
 */
public final class LookScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private static final int ROW = 40;
    private static final int HEAD = 16;

    private final Screen parent;
    /** When set, only this GUI is shown. That is the button on an open GUI. */
    private final String focus;
    private final Ui ui = new Ui();
    private final List<JsonObject> rows = new ArrayList<>();
    private final Map<String, String> groupTitles = new LinkedHashMap<>();
    private EditBox search;
    private EditBox extra;
    private Popup popup;

    /** A field or a popup is using the keyboard. A menu key waits. */
    public boolean menuKeyBlocked() {
        return popup != null || getFocused() instanceof EditBox;
    }
    private int scroll;
    private int contentHeight;
    private boolean creator;
    /** alias, create or rename. */
    private String bar;
    private String barId;

    public LookScreen(Screen parent, String focus) {
        super(Tr.c("mygui.look.title"));
        this.parent = parent;
        this.focus = focus;
    }

    /** The open GUI this picker returns to, or null when it came from a command or a list. */
    public PlayerGuiScreen guiBehind() {
        return parent instanceof PlayerGuiScreen gui ? gui : null;
    }

    @Override
    protected void init() {
        EditorLook.enter(this);
        // A resize rebuilds the widgets and re-runs init, so carry the typed texts over
        // or the filter and the open bar's field would vanish at the old height.
        String searchText = search == null ? "" : search.getValue();
        String extraText = extra == null ? null : extra.getValue();
        if (focus == null) {
            search = new EditBox(font, 8, 22, 160, 14, Tr.c("mygui.look.search"));
            search.setMaxLength(48);
            search.setHint(Tr.c("mygui.look.search"));
            if (!searchText.isEmpty()) search.setValue(searchText);
            search.setResponder(v -> scroll = 0);
            addRenderableWidget(search);
        }
        if (bar != null) {
            var field = BottomBarLayout.look(width, height).field();
            createExtraField(field.x(), field.y(), field.w(), Component.literal(bar),
                    "alias".equals(bar) ? 32 : Limits.MAX_GROUP_TITLE, extraText);
        }
        if (rows.isEmpty()) ClientSession.request(Protocol.LOOK_LIST, new JsonObject());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onEnvelope(Envelope env) {
        if (!Protocol.LOOK_LIST_RESULT.equals(env.type())) return;
        creator = env.bool("creator");
        rows.clear();
        groupTitles.clear();
        JsonArray groups = env.arr("groups");
        for (JsonElement item : groups) {
            if (!item.isJsonObject()) continue;
            JsonObject group = item.getAsJsonObject();
            if (group.has("id")) groupTitles.put(group.get("id").getAsString(), group.has("title") ? group.get("title").getAsString() : group.get("id").getAsString());
        }
        for (JsonElement item : env.arr("guis")) if (item.isJsonObject()) rows.add(item.getAsJsonObject());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG);
        ui.begin(g, mouseX, mouseY);
        ui.text(title, 8, 6, Theme.TEXT);
        ui.button(width - 70, 4, 62, 14, Tr.c("mygui.look.back"), Ui.Kind.GHOST, true, null, this::onClose);
        int top = focus == null ? 42 : 24;
        int bottom = bar == null ? 8 : BottomBarLayout.lookReserve(width);
        int view = Math.max(0, height - top - bottom);
        // A shorter list (filter text, larger window) must not stay scrolled past its end.
        // contentHeight is from the previous frame; typing already reset scroll in the search responder.
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - view)));
        g.enableScissor(0, top, width, top + view);
        int y = top - scroll;
        contentHeight = drawBody(y, top, top + view);
        g.disableScissor();
        if (bar != null) drawBar();
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        super.extractRenderState(g, mouseX, mouseY, partial);
        Toasts.render(g);
    }

    /** @return height of everything drawn, for the scrollbar */
    private int drawBody(int y, int top, int limit) {
        int start = y;
        Map<String, List<JsonObject>> byGroup = grouped();
        if (byGroup.isEmpty()) ui.text(Tr.c("mygui.look.empty"), 8, y, Theme.TEXT_DISABLED);
        for (var entry : byGroup.entrySet()) {
            if (focus == null) y = heading(y, entry.getKey(), top, limit);
            for (JsonObject row : entry.getValue()) {
                int rowHeight = rowHeight(row);
                if (y + rowHeight > top && y < limit) drawRow(row, y, y >= top && y + rowHeight <= limit);
                y += rowHeight + 2;
            }
        }
        if (focus == null) y = packs(y, top, limit);
        if (focus == null && creator) {
            if (y >= top && y + 14 <= limit) ui.button(8, y, 140, 14, Tr.c("mygui.look.group.create"), Ui.Kind.NORMAL,
                    groupTitles.size() < Limits.MAX_GROUPS, null, () -> startBar("create", null, ""));
            y += 18;
        }
        return y - start;
    }

    /** Scrolled-off controls are not drawn: the scissor hides them, but a click would still land. */
    private int heading(int y, String group, int top, int limit) {
        boolean buttons = creator && !group.isEmpty();
        var layout = LookHeadingLayout.heading(width, buttons);
        if (y >= top && y + layout.height() <= limit) {
            String title = group.isEmpty() ? Tr.s("mygui.look.group.none") : groupTitles.getOrDefault(group, group);
            ui.text(ui.clip(title, layout.titleW()), 8, y + LookHeadingLayout.TITLE_Y, Theme.TEXT_MUTED);
            if (buttons) {
                var placed = layout.buttons();
                ui.button(placed[0].x(), y + placed[0].y(), placed[0].w(), 14, Tr.c("mygui.look.for_me"), Ui.Kind.NORMAL, true, null, () -> chooseSkin("group", group, "self", null));
                ui.button(placed[1].x(), y + placed[1].y(), placed[1].w(), 14, Tr.c("mygui.look.for_all"), Ui.Kind.PRIMARY, true, null, () -> chooseSkin("group", group, "all", null));
                ui.button(placed[2].x(), y + placed[2].y(), placed[2].w(), 14, Tr.c("mygui.look.group.rename"), Ui.Kind.GHOST, true, null, () -> startBar("rename", group, title));
                ui.button(placed[3].x(), y + placed[3].y(), placed[3].w(), 14, Tr.c("mygui.look.group.delete"), Ui.Kind.DANGER, true, null, () -> confirmDelete(group, title));
            }
        }
        return y + layout.height() + 2;
    }

    private void drawRow(JsonObject row, int y, boolean active) {
        String id = row.get("id").getAsString();
        String title = row.has("title") ? row.get("title").getAsString() : "";
        String skin = row.has("skin") ? row.get("skin").getAsString() : "";
        String from = row.has("skinFrom") ? row.get("skinFrom").getAsString() : "file";
        boolean stacked = buttonsStacked();
        int height = rowHeight(row, stacked);
        ui.g.fill(6, y, width - 6, y + height, Theme.SURFACE);
        ui.g.outline(6, y, width - 12, height, Theme.LINE);
        String mine = "personal".equals(from) ? skin : null;
        int forMeW = forMeWidth();
        int useServerW = mine != null ? useServerWidth() : forMeW;
        // Beside the texts the single player column ends at the right margin, so a wider
        // "use server" label moves its left edge left instead of running off screen;
        // the row texts are clipped to the space before it, as before.
        int x = creator ? Math.max(220, width - 8 - creatorButtonsSpan()) : Math.max(20, width - 12 - Math.max(forMeW, useServerW));
        // The server can't know the mod-menu choice, and the row should say what the player really sees
        String global = EditorLook.settings().guiSkin;
        if (GuiSkinChoice.applyGlobal(from, global)) {
            skin = global;
            from = "global";
        }
        int textWidth = stacked ? width - 20 : x - 20;
        ui.text(ui.clip(title.isEmpty() ? id : title, textWidth), 12, y + 4, Theme.TEXT);
        String meta = id + (row.has("alias") ? " · " + row.get("alias").getAsString() : "");
        ui.text(ui.clip(meta, textWidth), 12, y + 16, Theme.TEXT_MUTED);
        ui.text(ui.clip(Tr.s("mygui.look.current", Tr.s(skinKey(skin)), Tr.s("mygui.look.from." + from)), textWidth), 12, y + 28, Theme.TEXT_MUTED);
        if (!active) return;
        if (stacked) {
            drawStackedButtons(row, id, y, mine);
            return;
        }
        ui.button(x, y + 4, forMeW, 14, Tr.c(creator ? "mygui.look.for_me" : "mygui.look.for_me_only"), Ui.Kind.NORMAL, true, null,
                () -> chooseSkin("gui", id, "self", mine));
        if (mine != null) {
            ui.button(x, y + 22, useServerW, 14, Tr.c("mygui.look.use_server"), Ui.Kind.GHOST, true, Tr.c("mygui.look.use_server.tip"),
                    () -> sendSkin("gui", id, "self", null));
        }
        if (!creator) return;
        int forAllW = forAllWidth();
        int aliasW = aliasWidth();
        int atX = x + forMeW + 4;
        ui.button(atX, y + 4, forAllW, 14, Tr.c("mygui.look.for_all"), Ui.Kind.PRIMARY, true, Tr.c("mygui.look.for_all.tip"),
                () -> chooseSkin("gui", id, "all", row.has("serverSkin") ? row.get("serverSkin").getAsString() : null));
        atX += forAllW + 4;
        ui.button(atX, y + 4, aliasW, 14, Tr.c("mygui.look.alias"), Ui.Kind.GHOST, true, null,
                () -> startBar("alias", id, row.has("alias") ? row.get("alias").getAsString() : ""));
        ui.button(atX + aliasW + 4, y + 4, groupWidth(), 14, Tr.c("mygui.look.group.add"), Ui.Kind.GHOST, true, null, () -> chooseGroup(id));
    }

    /**
     * The four creator buttons span their label widths plus gaps from x. Beside the text
     * they only fit once that clamped start leaves them 8px from the right edge (so 640
     * keeps the wide row); narrower widths such as 480 would push the last ones off screen.
     */
    private boolean buttonsStacked() {
        if (!creator) return false;
        int span = creatorButtonsSpan();
        return Math.max(220, width - 8 - span) + span > width - 8;
    }

    /** Total width of the four creator row buttons with their 4px gaps, at their label widths. */
    private int creatorButtonsSpan() {
        return forMeWidth() + 4 + forAllWidth() + 4 + aliasWidth() + 4 + groupWidth();
    }

    private int rowHeight(JsonObject row) {
        return rowHeight(row, buttonsStacked());
    }

    private int rowHeight(JsonObject row, boolean stacked) {
        if (!stacked) return ROW;
        int lines = stackedLines(row);
        // Below the three text lines (y+28), then 14px button lines with 4px gaps and padding.
        return 38 + lines * 14 + (lines - 1) * 4 + 4;
    }

    /** Label width plus padding, like the GUI list and versions, so DE and EN texts are never clipped. */
    private int buttonWidth(Component label) {
        return font.width(label) + 12;
    }

    /** Classic 86px, or the label's own width when that is wider (German "Server-Design verwenden"). */
    private int useServerWidth() {
        return Math.max(86, buttonWidth(Tr.c("mygui.look.use_server")));
    }

    /** Classic 86px, or the label's own width when that is wider. */
    private int forMeWidth() {
        return Math.max(86, buttonWidth(Tr.c("mygui.look.for_me")));
    }

    /** Classic 86px, or the label's own width when that is wider (English "Set for everyone"). */
    private int forAllWidth() {
        return Math.max(86, buttonWidth(Tr.c("mygui.look.for_all")));
    }

    /** Classic 70px, or the label's own width when that is wider. */
    private int aliasWidth() {
        return Math.max(70, buttonWidth(Tr.c("mygui.look.alias")));
    }

    /** Classic 76px, or the label's own width when that is wider (German "Gruppe setzen"). */
    private int groupWidth() {
        return Math.max(76, buttonWidth(Tr.c("mygui.look.group.add")));
    }

    /** Classic 90px pack button, or the label's own width when that is wider. */
    private int packForMeWidth() {
        return Math.max(90, buttonWidth(Tr.c("mygui.look.for_me")));
    }

    /** Classic 90px pack button, or the label's own width when that is wider (English "Set for everyone"). */
    private int packForAllWidth() {
        return Math.max(90, buttonWidth(Tr.c("mygui.look.for_all")));
    }

    /** Button widths in stacked order; "use server" only joins in when a personal design is set. */
    private int[] stackedWidths(JsonObject row) {
        String from = row.has("skinFrom") ? row.get("skinFrom").getAsString() : "file";
        return "personal".equals(from)
                ? new int[] {forMeWidth(), useServerWidth(), forAllWidth(), aliasWidth(), groupWidth()}
                : new int[] {forMeWidth(), forAllWidth(), aliasWidth(), groupWidth()};
    }

    private int stackedLines(JsonObject row) {
        int[] pos = {8, 0};
        for (int w : stackedWidths(row)) nextButton(pos, w);
        return pos[1] / 18 + 1;
    }

    /** Next free spot for a w-wide stacked button in pos {x, y}, wrapping to a new line at the right edge. */
    private int[] nextButton(int[] pos, int w) {
        if (pos[0] > 8 && pos[0] + w > width - 8) {
            pos[0] = 8;
            pos[1] += 18;
        }
        int[] at = {pos[0], pos[1]};
        pos[0] += w + 4;
        return at;
    }

    private void drawStackedButtons(JsonObject row, String id, int y, String mine) {
        int[] pos = {8, y + 38};
        int forMeW = forMeWidth();
        int[] at = nextButton(pos, forMeW);
        ui.button(at[0], at[1], forMeW, 14, Tr.c("mygui.look.for_me"), Ui.Kind.NORMAL, true, null,
                () -> chooseSkin("gui", id, "self", mine));
        if (mine != null) {
            int useServerW = useServerWidth();
            at = nextButton(pos, useServerW);
            ui.button(at[0], at[1], useServerW, 14, Tr.c("mygui.look.use_server"), Ui.Kind.GHOST, true, Tr.c("mygui.look.use_server.tip"),
                    () -> sendSkin("gui", id, "self", null));
        }
        int forAllW = forAllWidth();
        at = nextButton(pos, forAllW);
        ui.button(at[0], at[1], forAllW, 14, Tr.c("mygui.look.for_all"), Ui.Kind.PRIMARY, true, Tr.c("mygui.look.for_all.tip"),
                () -> chooseSkin("gui", id, "all", row.has("serverSkin") ? row.get("serverSkin").getAsString() : null));
        int aliasW = aliasWidth();
        at = nextButton(pos, aliasW);
        ui.button(at[0], at[1], aliasW, 14, Tr.c("mygui.look.alias"), Ui.Kind.GHOST, true, null,
                () -> startBar("alias", id, row.has("alias") ? row.get("alias").getAsString() : ""));
        int groupW = groupWidth();
        at = nextButton(pos, groupW);
        ui.button(at[0], at[1], groupW, 14, Tr.c("mygui.look.group.add"), Ui.Kind.GHOST, true, null, () -> chooseGroup(id));
    }

    /** Players only get the line as a heading. Acting on a whole plugin is for creators. */
    private int packs(int y, int top, int limit) {
        LinkedHashSet<String> packs = new LinkedHashSet<>();
        for (JsonObject row : rows) if (row.has("provider") && !"?".equals(row.get("provider").getAsString())) packs.add(row.get("provider").getAsString());
        if (packs.isEmpty()) return y;
        if (y >= top && y + HEAD <= limit) ui.text(Tr.c("mygui.look.packs"), 8, y + 4, Theme.TEXT_MUTED);
        y += HEAD + 2;
        for (String pack : packs) {
            if (y >= top && y + HEAD <= limit) {
                int forMeW = packForMeWidth();
                int forAllW = packForAllWidth();
                int forAllX = width - 16 - forAllW;
                int forMeX = creator ? forAllX - 4 - forMeW : width - 200;
                int titleW = creator ? Math.max(1, forMeX - 4 - 8) : width - 220;
                ui.text(ui.clip(Tr.s("mygui.look.pack", pack), titleW), 8, y + 3, Theme.TEXT);
                if (creator) {
                    ui.button(forMeX, y, forMeW, 14, Tr.c("mygui.look.for_me"), Ui.Kind.NORMAL, true, null, () -> chooseSkin("pack", pack, "self", null));
                    ui.button(forAllX, y, forAllW, 14, Tr.c("mygui.look.for_all"), Ui.Kind.PRIMARY, true, null, () -> chooseSkin("pack", pack, "all", null));
                }
            }
            y += HEAD + 2;
        }
        return y;
    }

    private Map<String, List<JsonObject>> grouped() {
        Map<String, List<JsonObject>> out = new LinkedHashMap<>();
        List<JsonObject> shown = filtered();
        if (focus != null) {
            out.put("", shown);
            return out;
        }
        for (String id : groupTitles.keySet()) out.put(id, new ArrayList<>());
        List<JsonObject> loose = new ArrayList<>();
        for (JsonObject row : shown) {
            String group = row.has("group") ? row.get("group").getAsString() : "";
            if (group.isEmpty()) loose.add(row);
            else out.computeIfAbsent(group, k -> new ArrayList<>()).add(row);
        }
        out.entrySet().removeIf(e -> e.getValue().isEmpty() && (!creator || !groupTitles.containsKey(e.getKey())));
        if (!loose.isEmpty() || out.isEmpty()) out.put("", loose);
        return out;
    }

    private List<JsonObject> filtered() {
        String query = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT);
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject row : rows) {
            String id = row.get("id").getAsString();
            if (focus != null && !focus.equals(id)) continue;
            String title = row.has("title") ? row.get("title").getAsString() : "";
            String alias = row.has("alias") ? row.get("alias").getAsString() : "";
            if (!query.isEmpty() && !id.contains(query) && !title.toLowerCase(Locale.ROOT).contains(query) && !alias.contains(query)) continue;
            out.add(row);
        }
        return out;
    }

    private void drawBar() {
        var layout = BottomBarLayout.look(width, height);
        int y = layout.top();
        ui.g.fill(0, y - 6, width, height, Theme.SURFACE);
        String label = switch (bar) {
            case "alias" -> Tr.s("mygui.look.alias.prompt", barId);
            case "rename" -> Tr.s("mygui.look.group.rename.prompt", barId);
            default -> Tr.s("mygui.look.group.create.prompt");
        };
        ui.text(ui.clip(label, 200), 8, y, Theme.TEXT);
        var save = layout.save();
        var cancel = layout.cancel();
        var clear = layout.clear();
        ui.button(save.x(), save.y(), save.w(), save.h(), Tr.c("mygui.look.save"), Ui.Kind.PRIMARY, true, null, this::commitBar);
        ui.button(cancel.x(), cancel.y(), cancel.w(), cancel.h(), Tr.c("mygui.look.cancel"), Ui.Kind.GHOST, true, null, this::clearBar);
        if ("alias".equals(bar)) ui.button(clear.x(), clear.y(), clear.w(), clear.h(), Tr.c("mygui.look.alias.clear"), Ui.Kind.DANGER, true, null, () -> {
            sendAlias(barId, null);
            clearBar();
        });
    }

    /** @param current what this scope has set now, marked in the menu */
    private void chooseSkin(String kind, String id, String scope, String current) {
        List<ListPopup.Option> options = new ArrayList<>();
        options.add(new ListPopup.Option(Tr.c("all".equals(scope) ? "mygui.look.clear_all" : "mygui.look.clear_self"), () -> sendSkin(kind, id, scope, null)));
        options.add(ListPopup.Option.swatch(Tr.c("mygui.design.flat"), () -> sendSkin(kind, id, scope, Skins.FLAT), Skins.FLAT.equals(current), 0xFFC6C6C6));
        for (int i = 0; i < Skin.MENU.size(); i++) {
            options.add(ListPopup.Option.header(Tr.c("mygui.design.group." + Skin.MENU_GROUPS.get(i))));
            for (String skinId : Skin.MENU.get(i)) {
                Skin skin = Skin.of(skinId);
                options.add(ListPopup.Option.swatch(Tr.c("mygui.design." + skinId), () -> sendSkin(kind, id, scope, skinId), skinId.equals(current), skin.panel()));
            }
        }
        popup = new ListPopup(width / 2 - 80, 40, 160, width, height, options, null, () -> popup = null, ui);
    }

    private void chooseGroup(String gui) {
        List<ListPopup.Option> options = new ArrayList<>();
        options.add(new ListPopup.Option(Tr.c("mygui.look.group.remove"), () -> {
            JsonObject body = new JsonObject();
            body.addProperty("op", "remove");
            body.addProperty("gui", gui);
            ClientSession.request(Protocol.LOOK_GROUP, body);
        }));
        for (var entry : groupTitles.entrySet()) {
            String id = entry.getKey();
            options.add(new ListPopup.Option(Component.literal(entry.getValue()), () -> {
                JsonObject body = new JsonObject();
                body.addProperty("op", "add");
                body.addProperty("id", id);
                body.addProperty("gui", gui);
                ClientSession.request(Protocol.LOOK_GROUP, body);
            }));
        }
        popup = new ListPopup(width / 2 - 80, 40, 160, width, height, options, Tr.c("mygui.look.group.empty"), () -> popup = null, ui);
    }

    private void sendSkin(String kind, String id, String scope, String skin) {
        JsonObject body = new JsonObject();
        body.addProperty(kind, id);
        body.addProperty("scope", scope);
        if (skin != null) body.addProperty("skin", skin);
        else body.add("skin", JsonNull.INSTANCE);
        ClientSession.request(Protocol.LOOK_SET, body);
    }

    private void confirmDelete(String id, String title) {
        popup = new ConfirmDialog(Tr.c("mygui.look.group.delete.title"), Tr.c("mygui.look.group.delete.body", title),
                Tr.c("mygui.look.group.delete.yes"), Tr.c("mygui.look.group.delete.no"), true, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("op", "delete");
            body.addProperty("id", id);
            ClientSession.request(Protocol.LOOK_GROUP, body);
            popup = null;
        }, () -> popup = null);
    }

    private void startBar(String kind, String id, String value) {
        bar = kind;
        barId = id;
        var field = BottomBarLayout.look(width, height).field();
        createExtraField(field.x(), field.y(), field.w(), Component.literal(kind),
                "alias".equals(kind) ? 32 : Limits.MAX_GROUP_TITLE, value == null ? "" : value);
        setFocused(extra);
    }

    /** The bar field is a widget at the window bottom, so init recreates it after a resize rebuild. */
    private void createExtraField(int x, int y, int w, Component label, int maxLength, String value) {
        if (extra != null) removeWidget(extra);
        extra = new EditBox(font, x, y, w, 14, label);
        extra.setMaxLength(maxLength);
        if (value != null) extra.setValue(value);
        addRenderableWidget(extra);
    }

    private void commitBar() {
        if (extra == null || bar == null) return;
        String value = extra.getValue().strip();
        switch (bar) {
            case "alias" -> {
                if (!value.isEmpty() && !Ids.isValid(value.toLowerCase(Locale.ROOT))) {
                    Toasts.error(Tr.c("mygui.start.id.invalid"));
                    return;
                }
                sendAlias(barId, value.isEmpty() ? null : value.toLowerCase(Locale.ROOT));
            }
            case "create", "rename" -> {
                if (!validTitle(value)) {
                    Toasts.error(Tr.c("mygui.look.group.bad_title"));
                    return;
                }
                JsonObject body = new JsonObject();
                body.addProperty("op", bar);
                if ("rename".equals(bar)) body.addProperty("id", barId);
                else body.addProperty("id", newGroupId(value));
                body.addProperty("title", value);
                ClientSession.request(Protocol.LOOK_GROUP, body);
            }
            default -> { }
        }
        clearBar();
    }

    /** The id comes from the title, so two titles that read the same in ASCII must not collide. */
    private String newGroupId(String title) {
        String base = Ids.sanitize(title);
        String id = base;
        for (int i = 2; groupTitles.containsKey(id); i++) id = base.substring(0, Math.min(base.length(), 28)) + "_" + i;
        return id;
    }

    private void sendAlias(String gui, String alias) {
        JsonObject body = new JsonObject();
        body.addProperty("gui", gui);
        if (alias != null) body.addProperty("alias", alias);
        else body.add("alias", JsonNull.INSTANCE);
        ClientSession.request(Protocol.LOOK_ALIAS, body);
    }

    private void clearBar() {
        bar = null;
        barId = null;
        if (extra != null) removeWidget(extra);
        extra = null;
    }

    private static boolean validTitle(String title) {
        return title != null && !title.isBlank() && title.length() <= Limits.MAX_GROUP_TITLE && !CommandText.hasControl(title);
    }

    private static String skinKey(String id) {
        if (id == null || id.isEmpty()) return "mygui.design.inherit";
        return Skins.FLAT.equals(id) ? "mygui.design.flat" : "mygui.design." + id;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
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
        int view = Math.max(0, height - (focus == null ? 42 : 24) - (bar == null ? 8 : BottomBarLayout.lookReserve(width)));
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
            if (bar != null) clearBar();
            else onClose();
            return true;
        }
        // Back the way Esc goes: to the open GUI behind, which keeps its session, or out. Typing wins.
        if (!(getFocused() instanceof EditBox) && MenuKeyClient.pressed(event, MenuKey.BUILTIN, MenuKey.LOOK)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (popup != null) return popup.charTyped(event) || true;
        return super.charTyped(event);
    }
}
