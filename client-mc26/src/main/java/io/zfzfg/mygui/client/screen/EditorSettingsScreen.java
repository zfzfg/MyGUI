package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.core.EditorSettings;
import io.zfzfg.mygui.client.core.SettingsScroll;
import io.zfzfg.mygui.client.core.Skin;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.core.ThemePalette;
import io.zfzfg.mygui.client.ui.ColorPopup;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.client.ui.ListPopup;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.Skins;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/** Personal editor settings. Opened from Mod Menu or from the editor toolbar; every change is saved at once. */
public final class EditorSettingsScreen extends Screen implements EditorLook.SettingsScreen {
    private static final int LABEL_W = 92, ROW = 17, TILE_H = 30, PREVIEW_MIN_W = 500;

    private final Screen parent;
    private final Ui ui = new Ui();
    private Popup popup;
    private EditBox canvasBox;
    /** Invalid in-progress canvas text, kept across rebuilds; null while the field follows the saved colour. */
    private String canvasText;
    private int formX, formW, canvasRowY;
    /** Offset of the rows below the preset tiles; 0 while everything fits (229px and up). */
    private int scroll;

    public EditorSettingsScreen(Screen parent) {
        super(Tr.c("mygui.settings.title"));
        this.parent = parent;
    }

    private EditorSettings s() {
        return EditorLook.settings();
    }

    @Override
    protected void init() {
        EditorLook.enterSettings(this);
        boolean preview = width >= PREVIEW_MIN_W;
        formW = preview ? Math.min(300, width - 196) : Math.min(300, width - 16);
        formX = (width - formW - (preview ? 172 : 0)) / 2;
        canvasRowY = SettingsScroll.VIEW_TOP;
        // A shorter window pulls the scroll back to what still fits; the field below follows the row.
        scroll = SettingsScroll.clamp(scroll, height);

        int fieldX = formX + LABEL_W + 16;
        canvasBox = new EditBox(font, fieldX, canvasRowY - scroll, formW - LABEL_W - 16 - 44, Theme.FIELD_H, Tr.c("mygui.settings.canvas"));
        canvasBox.setMaxLength(9);
        canvasBox.setHint(Component.literal(Colors.format(s().palette().canvasBg())).withColor(0x6B7C90));
        // A resize or rebuild recreates this widget, so restore invalid typed text instead of the saved colour.
        if (canvasText != null) {
            canvasBox.setValue(canvasText);
            canvasBox.setTextColor(0xFFFF6B6B);
        } else if (s().canvasColor != null) {
            canvasBox.setValue(Colors.format(s().canvasColor));
        }
        canvasBox.setResponder(this::canvasTyped);
        // Scrolled partly out of the scrolling area, the field must not show or take typing over the header.
        canvasBox.setVisible(SettingsScroll.fullyVisible(canvasRowY - scroll, Theme.FIELD_H, height));
        addRenderableWidget(canvasBox);
    }

    private void canvasTyped(String value) {
        boolean ok = value.isEmpty() || Colors.isValid(value);
        canvasBox.setTextColor(ok ? 0xFFE0E0E0 : 0xFFFF6B6B);
        canvasText = ok ? null : value;
        if (!ok) return;
        Integer color = value.isEmpty() ? null : Integer.valueOf(0xFF000000 | Colors.parse(value, 0));
        if (Objects.equals(color, s().canvasColor)) return;
        s().canvasColor = color;
        changed();
    }

    private void changed() {
        EditorLook.save();
        EditorLook.applyTheme();
    }

    private void change(Runnable edit) {
        edit.run();
        changed();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG | 0xFF000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        ui.begin(g, mouseX, mouseY);
        ui.text(title, formX, 8, Theme.TEXT);
        ui.text(Tr.c("mygui.settings.preset"), formX, 22, Theme.TEXT_MUTED);
        presets(33);
        // Below the tiles the rows scroll as one area. At 229px and up the scroll stays 0 and
        // every row sits at its classic spot; the scissor then covers the whole screen anyway.
        scroll = SettingsScroll.clamp(scroll, height);
        g.enableScissor(0, SettingsScroll.VIEW_TOP, width, SettingsScroll.viewBottom(height));
        int y = canvasRowY - scroll;
        canvasRow(y, SettingsScroll.fullyVisible(y, Theme.FIELD_H, height));
        y += ROW + 2;

        List<Component> scales = new ArrayList<>();
        scales.add(Tr.c("mygui.settings.scale.game"));
        int max = EditorLook.maxScale();
        for (int i = 1; i <= max; i++) scales.add(Component.literal(i + "×"));
        y = segments(y, Tr.c("mygui.settings.scale"), Tr.c("mygui.settings.scale.tip"), scales, Math.min(s().scale, max), v -> s().scale = v);
        y = segments(y, Tr.c("mygui.settings.sidebars"), null,
                List.of(Tr.c("mygui.settings.sidebars.normal"), Tr.c("mygui.settings.sidebars.wide")),
                s().wideSidebars ? 1 : 0, v -> s().wideSidebars = v == 1);
        y = segments(y, Tr.c("mygui.settings.grid_strength"), null,
                List.of(Tr.c("mygui.settings.grid_strength.weak"), Tr.c("mygui.settings.grid_strength.medium"), Tr.c("mygui.settings.grid_strength.strong")),
                s().gridStrength, v -> s().gridStrength = v);
        List<Component> sizes = new ArrayList<>();
        for (int size : EditorSettings.GRID_SIZES) sizes.add(Component.literal(String.valueOf(size)));
        y = segments(y, Tr.c("mygui.settings.grid_size"), null, sizes, s().gridIndex(), v -> s().gridSize = EditorSettings.GRID_SIZES[v]);
        if (SettingsScroll.fullyVisible(y + 1, 11, height))
            ui.checkbox(formX, y + 1, formW, Tr.c("mygui.settings.show_grid"), s().showGrid, () -> change(() -> s().showGrid = !s().showGrid));
        y += ROW + 2;
        if (SettingsScroll.fullyVisible(y + 1, 11, height))
            ui.checkbox(formX, y + 1, formW, Tr.c("mygui.settings.reduce_motion"), s().reduceMotion, () -> change(() -> s().reduceMotion = !s().reduceMotion));
        y += ROW + 2;
        y = guiSkinRow(y);

        int bw = (formW - 4) / 2;
        // The scissor only hides a partly visible row; its buttons would still take clicks outside the area.
        if (SettingsScroll.fullyVisible(y, 16, height)) {
            ui.button(formX, y, bw, 16, Tr.c("mygui.settings.reset"), Ui.Kind.NORMAL, true, null, () -> {
                EditorLook.reset();
                canvasText = null;
                EditorLook.applyTheme();
                rebuildWidgets();
            });
            ui.button(formX + bw + 4, y, bw, 16, Tr.c("mygui.settings.done"), Ui.Kind.PRIMARY, true, null, this::onClose);
        }
        g.disableScissor();
        scrollBar();

        if (width >= PREVIEW_MIN_W) preview(formX + formW + 12, 33, 160, 110);
        super.extractRenderState(g, mouseX, mouseY, partial);
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
    }

    /** Thumb of the scrolling rows, only while they do not all fit. */
    private void scrollBar() {
        int max = SettingsScroll.maxScroll(height);
        if (max == 0) return;
        int viewH = SettingsScroll.viewHeight(height);
        int barH = Math.max(10, viewH * viewH / SettingsScroll.CONTENT_H);
        int barY = SettingsScroll.VIEW_TOP + (viewH - barH) * scroll / max;
        int x = formX + formW + 3;
        ui.g.fill(x, barY, x + 2, barY + barH, Theme.LINE_STRONG);
    }

    private void presets(int y) {
        int count = ThemePalette.PRESETS.size();
        int tw = (formW - (count - 1) * 3) / count;
        for (int i = 0; i < count; i++) {
            ThemePalette p = ThemePalette.PRESETS.get(i);
            int x = formX + i * (tw + 3);
            boolean selected = p.id().equals(s().preset);
            boolean hov = ui.hover(x, y, tw, TILE_H) && popup == null;
            ui.g.fill(x, y, x + tw, y + TILE_H, p.surface());
            ui.g.fill(x + 3, y + 3, x + tw - 3, y + 11, p.canvasBg());
            ui.g.fill(x + 5, y + 5, x + 13, y + 9, p.accent());
            String shown = ui.clip(Tr.s("mygui.settings.preset." + p.id()), tw - 4);
            ui.g.text(ui.font, shown, x + (tw - ui.font.width(shown)) / 2, y + 14, p.text(), false);
            // Outline plus marker bar: the selection doesn't rely on colour alone
            ui.g.outline(x, y, tw, TILE_H, selected ? Theme.FOCUS : hov ? Theme.ACCENT : Theme.LINE_STRONG);
            if (selected) ui.g.fill(x + tw / 2 - 5, y + TILE_H - 5, x + tw / 2 + 5, y + TILE_H - 3, p.accent());
            if (hov) ui.tooltip(Tr.c("mygui.settings.preset." + p.id() + ".tip"));
            ui.region(x, y, tw, TILE_H, e -> change(() -> {
                s().preset = p.id();
                rebuildWidgets();
            }));
        }
    }

    /** The design players see on every server. Separate from the editor's own colour scheme above. */
    private int guiSkinRow(int y) {
        String label = ui.clip(Tr.s("mygui.settings.gui_skin"), LABEL_W - 2);
        ui.text(label, formX, y + 3, Theme.TEXT_MUTED);
        boolean active = SettingsScroll.fullyVisible(y, Theme.FIELD_H, height);
        if (active && ui.hover(formX, y, LABEL_W, Theme.FIELD_H) && popup == null) ui.tooltip(Tr.c("mygui.settings.gui_skin.tip"));
        if (active) {
            String current = s().guiSkin == null ? Tr.s("mygui.settings.gui_skin.server") : Tr.s(skinKey(s().guiSkin));
            ui.button(formX + LABEL_W, y, formW - LABEL_W, Theme.FIELD_H, net.minecraft.network.chat.Component.literal(current),
                    Ui.Kind.NORMAL, true, Tr.c("mygui.settings.gui_skin.tip"), () -> popup = skinMenu(y + Theme.FIELD_H));
        }
        return y + ROW + 2;
    }

    private Popup skinMenu(int y) {
        List<ListPopup.Option> options = new ArrayList<>();
        options.add(new ListPopup.Option(Tr.c("mygui.settings.gui_skin.server"), () -> pickSkin(null), s().guiSkin == null, false));
        options.add(ListPopup.Option.swatch(Tr.c("mygui.design.flat"), () -> pickSkin(Skins.FLAT), Skins.FLAT.equals(s().guiSkin), 0xFFC6C6C6));
        for (int i = 0; i < Skin.MENU.size(); i++) {
            options.add(ListPopup.Option.header(Tr.c("mygui.design.group." + Skin.MENU_GROUPS.get(i))));
            for (String id : Skin.MENU.get(i)) {
                Skin skin = Skin.of(id);
                options.add(ListPopup.Option.swatch(Tr.c("mygui.design." + id), () -> pickSkin(id), id.equals(s().guiSkin), skin.panel()));
            }
        }
        return new ListPopup(formX + LABEL_W, y, 140, width, height, options, null, () -> popup = null, ui);
    }

    private void pickSkin(String id) {
        s().guiSkin = id;
        changed();
        popup = null;
        rebuildWidgets();
    }

    private static String skinKey(String id) {
        return Skins.FLAT.equals(id) ? "mygui.design.flat" : "mygui.design." + id;
    }

    private void canvasRow(int y, boolean active) {
        ui.text(ui.clip(Tr.s("mygui.settings.canvas"), LABEL_W - 2), formX, y + 3, Theme.TEXT_MUTED);
        int current = s().canvasColor != null ? s().canvasColor : s().palette().canvasBg();
        int sx = formX + LABEL_W;
        ui.swatch(sx, y, 14, Theme.FIELD_H, current);
        // A partly visible row shows its colour, but takes no clicks; the text field hides with it (see init).
        if (!active) return;
        ui.region(sx, y, 14, Theme.FIELD_H, e -> popup = new ColorPopup(sx, y + 16, width, height,
                List.of("settings.canvasColor"), "settings.canvasColor", current, (path, argb) -> {
            s().canvasColor = argb == null ? null : Integer.valueOf(argb | 0xFF000000);
            canvasText = null;
            changed();
            rebuildWidgets();
        }, () -> popup = null));
        ui.button(formX + formW - 42, y, 42, Theme.FIELD_H, Tr.c("mygui.settings.canvas.scheme"), Ui.Kind.NORMAL, s().canvasColor != null,
                Tr.c("mygui.settings.canvas.scheme.tip"), () -> change(() -> {
                    s().canvasColor = null;
                    canvasText = null;
                    rebuildWidgets();
                }));
    }

    private int segments(int y, Component label, Component tip, List<Component> options, int selected, IntConsumer onPick) {
        String shown = ui.clip(label.getString(), LABEL_W - 2);
        ui.text(shown, formX, y + 3, Theme.TEXT_MUTED);
        boolean active = SettingsScroll.fullyVisible(y, Theme.FIELD_H, height);
        if (active && ui.hover(formX, y, LABEL_W, Theme.FIELD_H) && popup == null) {
            if (tip != null) ui.tooltip(tip);
            else if (!shown.equals(label.getString())) ui.tooltip(label);
        }
        if (!active) return y + ROW;
        int x = formX + LABEL_W, w = formW - LABEL_W;
        for (int i = 0; i < options.size(); i++) {
            int from = x + w * i / options.size(), to = x + w * (i + 1) / options.size();
            int value = i;
            ui.button(from, y, to - from - 1, Theme.FIELD_H, options.get(i), i == selected ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, true, tip,
                    () -> change(() -> onPick.accept(value)));
        }
        return y + ROW;
    }

    /** A small sketch of the editor that shows the current colours and grid at a glance. */
    private void preview(int x, int y, int w, int h) {
        var g = ui.g;
        ui.text(Tr.c("mygui.settings.preview"), x, y - 11, Theme.TEXT_MUTED);
        int left = s().wideSidebars ? 34 : 28, right = s().wideSidebars ? 42 : 34;
        g.fill(x, y, x + w, y + h, Theme.SURFACE);
        g.fill(x, y, x + w, y + 12, Theme.SURFACE_RAISED);
        g.fill(x + 3, y + 3, x + 21, y + 9, Theme.ACCENT_BG);
        g.outline(x + 3, y + 3, 18, 6, Theme.ACCENT_LINE);
        int cx = x + left, cy = y + 12, cw = w - left - right, ch = h - 12;
        g.fill(cx, cy, cx + cw, cy + ch, Theme.CANVAS_BG);
        for (int i = 0; i < 4; i++) g.fill(x + 4, y + 17 + i * 8, x + left - 4, y + 21 + i * 8, i == 1 ? Theme.ACCENT : Theme.TEXT_DISABLED);
        for (int i = 0; i < 3; i++) g.fill(cx + cw + 4, y + 17 + i * 12, x + w - 4, y + 25 + i * 12, Theme.SURFACE_SUNKEN);
        int gx = cx + 8, gy = cy + 14, gw = cw - 16, gh = ch - 28;
        if (s().showGrid) {
            int step = Math.max(4, s().gridSize * 2);
            for (int i = step; i < gw; i += step) g.fill(gx + i, gy, gx + i + 1, gy + gh, Theme.GRID);
            for (int i = step; i < gh; i += step) g.fill(gx, gy + i, gx + gw, gy + i + 1, Theme.GRID);
        }
        g.outline(gx, gy, gw, gh, Theme.SELECTION);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (popup != null) {
            if (!ui.click(event)) popup = null;
            return true;
        }
        if (ui.click(event)) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        int next = SettingsScroll.scrollBy(scroll, height, -(int) Math.round(scrollY * 18));
        if (next != scroll) {
            // Rebuilding places the canvas field on its scrolled row and restores the typed
            // text (invalid text stays red, see init); keep the focus while the field stays visible.
            boolean focusCanvas = canvasBox != null && canvasBox.isFocused();
            scroll = next;
            rebuildWidgets();
            if (focusCanvas && canvasBox != null && canvasBox.isVisible()) setFocused(canvasBox);
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) popup = null;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (popup != null) return popup.charTyped(event) || true;
        return super.charTyped(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
