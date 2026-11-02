package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.GuiFit;
import io.zfzfg.mygui.client.core.Skin;
import io.zfzfg.mygui.client.core.StyleResolver;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.render.GuiPainter;
import io.zfzfg.mygui.client.render.Sounds;
import io.zfzfg.mygui.client.ui.ColorPopup;
import io.zfzfg.mygui.client.ui.ConfirmDialog;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Die GUI, wie der Server sie dem Spieler schickt. Klicks gehen nur als „Element X angeklickt“ an den Server.
 * Rechtsklick auf ein freigegebenes Element öffnet die eigene Farbanpassung.
 */
public final class PlayerGuiScreen extends Screen {
    private final GuiDefinition gui;
    private JsonObject overrides;
    private final boolean mayCustomize;
    private final GuiPainter.State state = new GuiPainter.State();
    private final Ui ui = new Ui();
    private int ox, oy;
    private float scale = 1;
    private boolean opened;
    private boolean keepSession;
    private boolean closedByServer;
    private Popup popup;
    private String draggingSlider;
    /** Editor preview: clicks are described, not sent. */
    private final Screen previewParent;
    /** Old server version: banner, and no clicks at all. */
    private final boolean versionPreview;
    private final int previewVersion;

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize) {
        this(gui, overrides, mayCustomize, null, false, 0);
    }

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize, Screen previewParent) {
        this(gui, overrides, mayCustomize, previewParent, false, 0);
    }

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize, Screen previewParent,
                           boolean versionPreview, int previewVersion) {
        super(Component.literal(gui.title == null || gui.title.isEmpty() ? gui.id : gui.title));
        this.gui = gui;
        this.overrides = overrides;
        this.mayCustomize = mayCustomize;
        this.previewParent = previewParent;
        this.versionPreview = versionPreview;
        this.previewVersion = previewVersion;
    }

    @Override
    protected void init() {
        EditorLook.leave(this);
        scale = GuiFit.scale(gui.size.w, gui.size.h, width, height);
        ox = Math.round((width - gui.size.w * scale) / 2);
        oy = Math.round((height - gui.size.h * scale) / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        if (!opened) {
            // Counted from the first frame: opening can take longer than a short effect
            opened = true;
            if (!EditorLook.settings().reduceMotion) state.openedAt = System.currentTimeMillis();
        }
        ui.begin(g, mouseX, mouseY);
        double gx = (mouseX - ox) / scale, gy = (mouseY - oy) / scale;
        Element hov = popup == null ? interactiveAt(gx, gy) : null;
        String hovered = hov == null ? null : hov.id;
        if (hovered != null && !hovered.equals(state.hovered) && !Boolean.TRUE.equals(hov.disabled)) Sounds.play(hov.hoverSound);
        state.hovered = hovered;

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(ox, oy);
        pose.scale(scale, scale);
        GuiPainter.paint(g, gui, overrides, state);
        pose.popMatrix();

        Element tip = popup == null ? tooltipAt(gx, gy) : null;
        if (tip != null) ui.tooltip(Component.literal(tip.tooltip));
        if (versionPreview) {
            ui.text(Tr.c("mygui.preview.version", previewVersion), 6, 6, Theme.WARNING);
        } else if (previewParent != null) {
            ui.text(Tr.c("mygui.preview.banner"), 6, 6, Theme.WARNING);
        } else if (tip == null && mayCustomize && hov != null && hov.playerEditable != null && !hov.playerEditable.isEmpty()) {
            ui.tooltip(Tr.c("mygui.player.customize_hint"));
        }
        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        Toasts.render(g);
    }

    /** A child of a scroll element is shifted by the scroll position and only reachable inside its parent. */
    private boolean hits(Element e, double x, double y) {
        if (e.parent == null) return e.rect.contains(x, y);
        Element parent = gui.find(e.parent).orElse(null);
        return parent != null && parent.rect.contains(x, y) && e.rect.contains(x, y + scrollOf(parent));
    }

    private int scrollOf(Element scroll) {
        return Math.clamp(state.scrolls.getOrDefault(scroll.id, 0), 0, gui.scrollMax(scroll));
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        double gx = (x - ox) / scale, gy = (y - oy) / scale;
        for (int i = gui.elements.size() - 1; i >= 0; i--) {
            Element e = gui.elements.get(i);
            if (e.type != ElementType.SCROLL || !e.rect.contains(gx, gy)) continue;
            state.scrolls.put(e.id, Math.clamp(scrollOf(e) - Math.round(scrollY * 12), 0, gui.scrollMax(e)));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    /** The next screen is the link confirmation, which returns here. The server's open GUI must stay valid. */
    public void keepSessionOnce() {
        keepSession = true;
    }

    private Element tooltipAt(double x, double y) {
        for (int i = gui.elements.size() - 1; i >= 0; i--) {
            Element e = gui.elements.get(i);
            if (e.tooltip != null && !e.tooltip.isBlank() && hits(e, x, y)) return e;
        }
        return null;
    }

    private Element interactiveAt(double x, double y) {
        for (int i = gui.elements.size() - 1; i >= 0; i--) {
            Element e = gui.elements.get(i);
            if (hits(e, x, y) && (e.type.isClickable() || e.type == ElementType.SLIDER || e.type == ElementType.TEXT_INPUT
                    || (e.playerEditable != null && !e.playerEditable.isEmpty()))) return e;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (popup != null) {
            if (!ui.click(event)) popup = null;
            return true;
        }
        double gx = (event.x() - ox) / scale, gy = (event.y() - oy) / scale;
        Element e = interactiveAt(gx, gy);
        state.focusedInput = null;
        if (e == null) return super.mouseClicked(event, doubleClick);
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            openCustomize(e, (int) event.x(), (int) event.y());
            return true;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (versionPreview || Boolean.TRUE.equals(e.disabled)) return true;
        switch (e.type) {
            case TEXT_INPUT -> state.focusedInput = e.id;
            case SLIDER -> {
                draggingSlider = e.id;
                updateSlider(e, gx);
            }
            case TOGGLE -> {
                boolean on = state.toggles.containsKey(e.id) ? state.toggles.get(e.id) : Boolean.TRUE.equals(e.checked);
                state.toggles.put(e.id, !on);
                click(e);
            }
            default -> {
                state.pressed = e.id;
                click(e);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        state.pressed = null;
        draggingSlider = null;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingSlider != null) {
            gui.find(draggingSlider).ifPresent(e -> updateSlider(e, (event.x() - ox) / scale));
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    private void updateSlider(Element e, double gx) {
        double min = e.min == null ? 0 : e.min, max = e.max == null ? 100 : e.max;
        double t = Math.max(0, Math.min(1, (gx - e.rect.x - 2) / Math.max(1, e.rect.w - 4)));
        state.sliders.put(e.id, Math.round(min + t * (max - min)) * 1.0);
    }

    private void click(Element e) {
        if (versionPreview || Boolean.TRUE.equals(e.disabled)) return;
        if (e.clickSound != null) Sounds.play(e.clickSound);
        else if (e.action != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        if (e.action == null) return;
        if (previewParent != null) {
            String detail = e.action.url != null ? e.action.url : e.action.command != null ? String.join(" ; ", e.action.commands()) : (e.action.ref == null ? "" : e.action.ref);
            Toasts.info(Tr.c("mygui.preview.action", Tr.c("mygui.action." + e.action.type.name().toLowerCase(java.util.Locale.ROOT)), detail));
            return;
        }
        if (e.action.confirm != null && !e.action.confirm.isBlank()) {
            Component yes = e.text == null || e.text.isBlank() ? Tr.c("mygui.action.confirm.title") : Component.literal(e.text);
            popup = new ConfirmDialog(Tr.c("mygui.action.confirm.title"), Component.literal(e.action.confirm), yes,
                    Tr.c("mygui.action.confirm.no"), false, () -> sendClick(e), () -> popup = null);
            return;
        }
        sendClick(e);
    }

    private void sendClick(Element e) {
        JsonObject b = new JsonObject();
        b.addProperty("gui", gui.id);
        b.addProperty("element", e.id);
        ClientSession.send(Envelope.of(Protocol.GUI_CLICK, b));
    }

    private void openCustomize(Element e, int x, int y) {
        if (e.playerEditable == null || e.playerEditable.isEmpty()) return;
        if (!mayCustomize || previewParent != null) {
            if (previewParent == null) Toasts.info(Tr.c("mygui.player.customize_denied"));
            return;
        }
        JsonObject ov = overrides.has(e.id) && overrides.get(e.id).isJsonObject() ? overrides.getAsJsonObject(e.id) : new JsonObject();
        String path = e.playerEditable.get(0);
        Skin skin = Skin.of(Skin.of(gui), e);
        int current = switch (path) {
            case "style.hoverColor" -> StyleResolver.hoverColor(e, ov, skin);
            case "style.textColor" -> StyleResolver.textColor(e, ov, skin);
            case "style.border" -> StyleResolver.border(e, ov, skin);
            default -> StyleResolver.color(e, ov, skin);
        };
        popup = new ColorPopup(x, y, width, height, e.playerEditable, path, current, (p, color) -> {
            JsonObject b = new JsonObject();
            b.addProperty("gui", gui.id);
            b.addProperty("element", e.id);
            b.addProperty("path", p);
            if (color != null) b.addProperty("value", Colors.format(color));
            ClientSession.send(Envelope.of(Protocol.GUI_CUSTOM, b));
        }, () -> popup = null);
    }

    public void updateOverrides(String guiId, JsonObject newOverrides) {
        if (gui.id.equals(guiId) && newOverrides != null) overrides = newOverrides;
    }

    /**
     * Applies live updates from the server without resetting input focus, scrolls or animations.
     */
    public void applyUpdate(String guiId, String title, JsonObject values, com.google.gson.JsonArray newElements) {
        if (!gui.id.equals(guiId)) return;
        if (title != null) gui.title = title;
        if (values != null) {
            for (String elId : values.keySet()) {
                if (values.get(elId).isJsonObject()) {
                    JsonObject obj = values.getAsJsonObject(elId);
                    gui.find(elId).ifPresent(e -> {
                        if (obj.has("text")) e.text = obj.get("text").getAsString();
                        if (obj.has("tooltip")) e.tooltip = obj.get("tooltip").getAsString();
                        if (obj.has("disabled")) e.disabled = obj.get("disabled").getAsBoolean();
                    });
                }
            }
        }
        if (newElements != null) {
            java.util.List<Element> list = new java.util.ArrayList<>();
            for (com.google.gson.JsonElement je : newElements) {
                list.add(io.zfzfg.mygui.common.GuiCodec.GSON.fromJson(je, Element.class));
            }
            gui.elements = list;
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (state.focusedInput != null) {
            if (event.key() == InputConstants.KEY_BACKSPACE) {
                String v = state.inputs.getOrDefault(state.focusedInput, "");
                if (!v.isEmpty()) state.inputs.put(state.focusedInput, v.substring(0, v.length() - 1));
                return true;
            }
            if (event.isEscape() || event.isConfirmation()) {
                state.focusedInput = null;
                return true;
            }
        }
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) popup = null;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (state.focusedInput != null && event.isAllowedChatCharacter()) {
            String v = state.inputs.getOrDefault(state.focusedInput, "");
            if (v.length() < Limits.MAX_TEXT_LENGTH) state.inputs.put(state.focusedInput, v + event.codepointAsString());
            return true;
        }
        return super.charTyped(event);
    }

    /** Eine neue GUI vom Server ersetzt diese – dann kein gui.closed senden. */
    public void markReplaced() {
        closedByServer = true;
    }

    public void closeFromServer() {
        closedByServer = true;
        onClose();
    }

    @Override
    public void onClose() {
        if (previewParent != null) {
            minecraft.gui.setScreen(previewParent);
            return;
        }
        super.onClose();
    }

    @Override
    public void removed() {
        if (keepSession) {
            keepSession = false;
            return;
        }
        if (previewParent == null && !closedByServer) {
            JsonObject b = new JsonObject();
            b.addProperty("gui", gui.id);
            ClientSession.send(Envelope.of(Protocol.GUI_CLOSED, b));
        }
    }
}
