package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.FieldEdits;
import io.zfzfg.mygui.client.core.GuiFit;
import io.zfzfg.mygui.client.core.GuiSkinChoice;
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
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.SkinOverride;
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
 * The GUI as the server sends it. A click says which element was hit, plus the field values its button reads.
 * Rechtsklick auf ein freigegebenes Element öffnet die eigene Farbanpassung.
 */
public final class PlayerGuiScreen extends Screen {
    private final GuiDefinition gui;
    private JsonObject overrides;
    private final boolean mayCustomize;
    private final GuiPainter.State state = new GuiPainter.State();
    private final FieldEdits edits = new FieldEdits();
    private final Ui ui = new Ui();
    private int ox, oy;
    private float scale = 1;
    private boolean opened;
    private boolean keepSession;
    private boolean closedByServer;
    private Popup popup;
    private String draggingSlider;
    /** Flip of the toggle whose click has not gone out yet: restored when that click is refused or its confirmation is cancelled. */
    private String pendingToggleId;
    private boolean pendingToggleBefore;
    private boolean pendingToggleHadEntry;
    /** Editor preview: clicks are described, not sent. */
    private final Screen previewParent;
    /** Old server version: banner, and no clicks at all. */
    private final boolean versionPreview;
    private final int previewVersion;
    /** Mod-menu design applied on top of a file or server skin. Null when the server choice stays. */
    private String globalSkin;
    /** "G closes", shown once when a menu key opened this GUI. No animation: it is there, then it is gone. */
    private static final long KEY_HINT_MS = 4_000;
    private String keyHint;
    private long keyHintSince;

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize) {
        this(gui, overrides, mayCustomize, null, false, 0, null);
    }

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize, Screen previewParent) {
        this(gui, overrides, mayCustomize, previewParent, false, 0, null);
    }

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize, Screen previewParent,
                           boolean versionPreview, int previewVersion) {
        this(gui, overrides, mayCustomize, previewParent, versionPreview, previewVersion, null);
    }

    public PlayerGuiScreen(GuiDefinition gui, JsonObject overrides, boolean mayCustomize, Screen previewParent,
                           boolean versionPreview, int previewVersion, String skinFrom) {
        super(Component.literal(gui.title == null || gui.title.isEmpty() ? gui.id : gui.title));
        this.gui = gui;
        this.overrides = overrides;
        this.mayCustomize = mayCustomize;
        this.previewParent = previewParent;
        this.versionPreview = versionPreview;
        this.previewVersion = previewVersion;
        if (!versionPreview && GuiSkinChoice.applyGlobal(skinFrom, EditorLook.settings().guiSkin)) {
            SkinOverride.applyInPlace(gui, EditorLook.settings().guiSkin);
            globalSkin = EditorLook.settings().guiSkin;
        }
        state.hasUnsaved = this::readsUnsaved;
        fillFields();
    }

    /** Start values, then what the server kept for this player. A kept value from before a GUI change is fitted to the new range. */
    private void fillFields() {
        for (Element e : gui.elements) {
            if (e.type == ElementType.TEXT_INPUT && e.text != null) state.inputs.putIfAbsent(e.id, e.text);
            if (!Boolean.TRUE.equals(e.persist) || overrides == null || !overrides.has(e.id) || !overrides.get(e.id).isJsonObject()) continue;
            JsonObject kept = overrides.getAsJsonObject(e.id);
            if (!(kept.get("value") instanceof JsonPrimitive saved) || !saved.isString()) continue;
            String value = saved.getAsString();
            switch (e.type) {
                case SLIDER -> {
                    try {
                        state.sliders.put(e.id, (double) InputRules.snap(e, Double.parseDouble(value)));
                    } catch (NumberFormatException ignored) {
                        // Hand-edited player file: the start value stays
                    }
                }
                case TOGGLE -> state.toggles.put(e.id, "true".equals(value));
                case TEXT_INPUT -> {
                    if (InputRules.check(e, saved).isOk()) state.inputs.put(e.id, value);
                }
                default -> { }
            }
        }
        rememberFields();
    }

    private boolean readsUnsaved(Element button) {
        if (button.action == null || button.action.inputs == null) return false;
        for (String id : button.action.inputs) {
            Element input = gui.find(id).orElse(null);
            if (input != null && edits.isUnsaved(id, state.value(input))) return true;
        }
        return false;
    }

    /** The server refused a click because of this field: it stays as typed, marked, and counts as unsaved again. */
    public void markRefused(String field) {
        Element input = gui.find(field).orElse(null);
        if (input == null) return;
        edits.refused(field);
        state.invalidInput = field;
        if (input.type == ElementType.TEXT_INPUT) state.focusedInput = field;
    }

    /** What a field starts with is what the server knows, a value it kept for this player included. */
    private void rememberFields() {
        for (Element e : gui.elements)
            if (InputRules.isInput(e)) edits.remember(e.id, state.value(e));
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

    public String guiId() {
        return gui.id;
    }

    /**
     * A text field or a popup is using the keyboard, or this is an editor or version preview, which goes back where
     * it came from with Esc. A menu key waits: its GUI has the same id, so it would close or replace the preview.
     */
    public boolean menuKeyBlocked() {
        return popup != null || state.focusedInput != null || previewParent != null || versionPreview;
    }

    /** The menu key that opened this GUI also closes it. Shown in a corner for a few seconds. */
    public void showKeyHint(String text) {
        if (text == null || text.isBlank()) return;
        keyHint = text;
        keyHintSince = System.currentTimeMillis();
    }

    private static String alsoKey(Element element) {
        if (element == null || element.action == null || element.action.type != io.zfzfg.mygui.common.model.ActionType.OPEN_GUI) return null;
        return MenuKeyClient.also(element.action.ref);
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
        String also = alsoKey(tip != null ? tip : hov);
        if (tip != null) {
            String text = GuiPainter.resolveInputs(gui, state, tip.tooltip);
            if (also != null) text = text == null || text.isBlank() ? also : text + "\n" + also;
            ui.tooltip(Component.literal(text));
        } else if (also != null) {
            ui.tooltip(Component.literal(also));
        }
        if (versionPreview) {
            ui.text(Tr.c("mygui.preview.version", previewVersion), 6, 6, Theme.WARNING);
        } else if (previewParent != null) {
            ui.text(Tr.c("mygui.preview.banner"), 6, 6, Theme.WARNING);
        } else if (also == null && tip == null && mayCustomize && hov != null && hov.playerEditable != null && !hov.playerEditable.isEmpty()) {
            ui.tooltip(Tr.c("mygui.player.customize_hint"));
        } else if (also == null && tip == null && hov != null && hov.type == ElementType.SLIDER) {
            ui.tooltip(Component.literal(state.value(hov)));
        }
        if (keyHint != null) {
            long elapsed = System.currentTimeMillis() - keyHintSince;
            // A backwards clock step makes the elapsed time negative; expire the hint at once instead of sticking.
            if (elapsed >= 0 && elapsed < KEY_HINT_MS) {
                int w = ui.font.width(keyHint);
                g.fill(4, height - 18, 12 + w, height - 4, Theme.TOAST_BG);
                ui.text(keyHint, 8, height - 15, Theme.TEXT);
            } else {
                keyHint = null;
            }
        }
        if (mayCustomize && previewParent == null && !versionPreview && (hov == null || !overDesignButton(mouseX, mouseY))) {
            ui.button(designButtonX(), DESIGN_BUTTON_Y, designButtonWidth(), DESIGN_BUTTON_H, Tr.c("mygui.look.design"), Ui.Kind.NORMAL, true, Tr.c("mygui.look.design.tip"),
                    () -> {
                        // Comes back here, and the server's open GUI stays valid so a new design arrives right away
                        keepSessionOnce();
                        minecraft.gui.setScreen(new LookScreen(this, gui.id));
                    });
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

    /** Design button in the top-right corner: y, height and distance to the right edge. */
    private static final int DESIGN_BUTTON_Y = 4, DESIGN_BUTTON_H = 14, DESIGN_BUTTON_MARGIN = 8;
    /** Classic width, or the label's own width plus padding when that is wider, so DE and EN texts are never clipped. */
    private static final int DESIGN_BUTTON_MIN_W = 66;

    private int designButtonWidth(Component label) {
        return Math.max(DESIGN_BUTTON_MIN_W, font.width(label) + 12);
    }

    private int designButtonWidth() {
        return designButtonWidth(Tr.c("mygui.look.design"));
    }

    private int designButtonX() {
        return width - DESIGN_BUTTON_MARGIN - designButtonWidth();
    }

    /** The Design button in the top-right corner. An interactive GUI element under it keeps clicks and its tooltip. */
    private boolean overDesignButton(double x, double y) {
        int bx = designButtonX(), bw = designButtonWidth();
        return x >= bx && x < bx + bw && y >= DESIGN_BUTTON_Y && y < DESIGN_BUTTON_Y + DESIGN_BUTTON_H;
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
            if (!ui.click(event)) cancelPopup();
            return true;
        }
        double gx = (event.x() - ox) / scale, gy = (event.y() - oy) / scale;
        Element e = interactiveAt(gx, gy);
        // An interactive element under the Design button keeps the click, also for right-clicks.
        if ((e == null || !overDesignButton(event.x(), event.y())) && ui.click(event)) return true;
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
                pendingToggleHadEntry = state.toggles.containsKey(e.id);
                pendingToggleBefore = pendingToggleHadEntry ? Boolean.TRUE.equals(state.toggles.get(e.id)) : Boolean.TRUE.equals(e.checked);
                pendingToggleId = e.id;
                state.toggles.put(e.id, !pendingToggleBefore);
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
        double min = InputRules.min(e), max = InputRules.max(e);
        double t = Math.max(0, Math.min(1, (gx - e.rect.x - 2) / Math.max(1, e.rect.w - 4)));
        state.sliders.put(e.id, (double) InputRules.snap(e, min + t * (max - min)));
    }

    private void click(Element e) {
        if (versionPreview || Boolean.TRUE.equals(e.disabled)) return;
        if (e.clickSound != null) Sounds.play(e.clickSound);
        else if (e.action != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        if (e.action == null) {
            // A toggle without an action only changes the value other buttons read.
            forgetPendingToggle();
            return;
        }
        if (!inputsValid(e)) {
            revertPendingToggle();
            return;
        }
        if (previewParent != null) {
            String detail = e.action.url != null ? e.action.url : e.action.command != null ? String.join(" ; ", e.action.commands()) : (e.action.ref == null ? "" : e.action.ref);
            String typeName = e.action.type == null ? "close" : e.action.type.name().toLowerCase(java.util.Locale.ROOT);
            Toasts.info(Tr.c("mygui.preview.action", Tr.c("mygui.action." + typeName), detail));
            forgetPendingToggle();
            return;
        }
        if (e.action.confirm != null && !e.action.confirm.isBlank()) {
            String yesText = e.action.confirmYes != null && !e.action.confirmYes.isBlank() ? e.action.confirmYes : e.text;
            Component yes = yesText == null || yesText.isBlank() ? Tr.c("mygui.action.confirm.title") : Component.literal(GuiPainter.resolveInputs(gui, state, yesText));
            Component no = e.action.confirmNo == null || e.action.confirmNo.isBlank() ? Tr.c("mygui.action.confirm.no") : Component.literal(GuiPainter.resolveInputs(gui, state, e.action.confirmNo));
            // The dialog shows the flipped value, so cancelling must flip back; confirming clears the popup itself and sends.
            popup = new ConfirmDialog(Tr.c("mygui.action.confirm.title"), Component.literal(GuiPainter.resolveInputs(gui, state, e.action.confirm)), yes,
                    no, Boolean.TRUE.equals(e.action.confirmDanger), () -> {
                        popup = null;
                        sendClick(e);
                    }, this::cancelPopup, false);
            return;
        }
        sendClick(e);
    }

    /** The flip stands: no action to send, only described in the preview, or already on its way to the server. */
    private void forgetPendingToggle() {
        pendingToggleId = null;
    }

    /**
     * The click did not go out, so the flip is undone. The toggle shows its old value again and counts as
     * unchanged, so the next server update reaches it instead of being kept out as unsaved input.
     */
    private void revertPendingToggle() {
        if (pendingToggleId == null) return;
        if (pendingToggleHadEntry) state.toggles.put(pendingToggleId, pendingToggleBefore);
        else state.toggles.remove(pendingToggleId);
        pendingToggleId = null;
    }

    /** A popup dismissed without confirming: a toggle waiting on its confirmation flips back. */
    private void cancelPopup() {
        popup = null;
        revertPendingToggle();
    }

    /** Saves a round trip and points at the field. The server checks again, this is only help. */
    private boolean inputsValid(Element e) {
        state.invalidInput = null;
        if (e.action.inputs == null) return true;
        for (String id : e.action.inputs) {
            Element input = gui.find(id).orElse(null);
            if (input == null) continue;
            InputRules.Result result = InputRules.check(input, new JsonPrimitive(state.value(input)));
            if (result.isOk()) continue;
            state.invalidInput = id;
            if (input.type == ElementType.TEXT_INPUT) state.focusedInput = id;
            Toasts.info(Tr.c(result.error(), result.args()));
            return false;
        }
        return true;
    }

    private void sendClick(Element e) {
        // The flip is on its way now: a later refusal restores the sent value, not the pre-click one.
        if (e.id.equals(pendingToggleId)) pendingToggleId = null;
        JsonObject b = new JsonObject();
        b.addProperty("gui", gui.id);
        b.addProperty("element", e.id);
        if (e.action.inputs != null) {
            JsonObject values = new JsonObject();
            for (String id : e.action.inputs) gui.find(id).ifPresent(input -> {
                values.addProperty(id, state.value(input));
                edits.sent(id, state.value(input));
            });
            b.add("values", values);
        }
        // The click decides about the state it just flipped. A refusal sends the true state back.
        if (e.type == ElementType.TOGGLE) edits.sent(e.id, state.value(e));
        addPersisted(b);
        ClientSession.send(Envelope.of(Protocol.GUI_CLICK, b));
    }

    /** With every click and every close: a close button makes the server close the GUI, and then no {@code gui.closed} follows. */
    private void addPersisted(JsonObject body) {
        JsonObject kept = new JsonObject();
        for (Element e : gui.elements)
            if (Boolean.TRUE.equals(e.persist) && e.rowIndex == null) {
                kept.addProperty(e.id, state.value(e));
                edits.sent(e.id, state.value(e));
            }
        if (!kept.isEmpty()) body.add("persist", kept);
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
        // The list first: an element that just came back gets its live values too
        if (newElements != null) {
            java.util.List<Element> list = new java.util.ArrayList<>();
            for (com.google.gson.JsonElement je : newElements) {
                list.add(io.zfzfg.mygui.common.GuiCodec.GSON.fromJson(je, Element.class));
            }
            gui.elements = list;
            fillNewFields();
            forgetMissing();
        }
        if (values != null) {
            for (String elId : values.keySet()) {
                if (values.get(elId).isJsonObject()) {
                    JsonObject obj = values.getAsJsonObject(elId);
                    gui.find(elId).ifPresent(e -> applyValues(e, obj));
                }
            }
        }
        if (globalSkin != null) SkinOverride.applyInPlace(gui, globalSkin);
    }

    /** A live update can name a new source. Personal choices are already in the elements the server sent. */
    public void noteSkin(String skinFrom) {
        if (skinFrom == null) return;
        globalSkin = GuiSkinChoice.applyGlobal(skinFrom, EditorLook.settings().guiSkin) ? EditorLook.settings().guiSkin : null;
    }

    /**
     * Bound fields follow the server, except while a slider is dragged or a field holds unsaved
     * input in it. Focusing a text field alone holds nothing back: untouched it takes the new
     * value, typed in it counts as unsaved and keeps its text.
     */
    private void applyValues(Element e, JsonObject obj) {
        // Before anything changes: a field the player never touched reports its authored value
        String local = InputRules.isInput(e) ? state.value(e) : null;
        if (obj.has("text")) e.text = obj.get("text").getAsString();
        if (obj.has("tooltip")) e.tooltip = obj.get("tooltip").getAsString();
        if (obj.has("disabled")) e.disabled = obj.get("disabled").getAsBoolean();
        if (obj.has("item")) {
            String item = obj.get("item").getAsString();
            e.item = item.isEmpty() ? null : item;
        }
        if (obj.has("icon")) {
            String icon = obj.get("icon").getAsString();
            e.style().icon = icon.isEmpty() ? null : icon;
        }
        if (obj.has("count")) {
            String count = obj.get("count").getAsString();
            e.count = count.isEmpty() ? null : count;
        }
        if (obj.has("selected")) e.selected = obj.get("selected").getAsBoolean() ? true : null;
        if (obj.has("variant")) {
            String variant = obj.get("variant").getAsString();
            e.style().variant = variant.isEmpty() ? null : variant;
        }
        if (obj.has("min")) e.min = obj.get("min").getAsDouble();
        if (obj.has("max")) e.max = obj.get("max").getAsDouble();
        boolean dragging = e.id.equals(draggingSlider);
        if (obj.has("value")) e.value = obj.get("value").getAsDouble();
        if (e.type == ElementType.SLIDER) {
            long snapped = obj.has("value") ? InputRules.snap(e, e.value) : 0;
            boolean takes = obj.has("value") && edits.incoming(e.id, String.valueOf(snapped), local);
            if (!dragging && takes) state.sliders.put(e.id, (double) snapped);
            else if (!dragging && (obj.has("min") || obj.has("max")) && state.sliders.containsKey(e.id)) state.sliders.put(e.id, (double) InputRules.snap(e, state.sliders.get(e.id)));
        }
        if (obj.has("checked")) {
            e.checked = obj.get("checked").getAsBoolean();
            if (edits.incoming(e.id, String.valueOf(e.checked), local)) state.toggles.put(e.id, e.checked);
        }
        if (obj.has("input")) {
            String input = obj.get("input").getAsString();
            if (edits.incoming(e.id, input, local)) state.inputs.put(e.id, input);
        }
    }

    /** What the player typed stays for an element that comes back, but nothing keeps pointing at one that left. */
    private void forgetMissing() {
        if (draggingSlider != null && gui.find(draggingSlider).isEmpty()) draggingSlider = null;
        if (state.focusedInput != null && gui.find(state.focusedInput).isEmpty()) state.focusedInput = null;
        if (state.invalidInput != null && gui.find(state.invalidInput).isEmpty()) state.invalidInput = null;
    }

    /** New rows from a live update. What the player typed so far stays. */
    private void fillNewFields() {
        for (Element e : gui.elements)
            if (e.type == ElementType.TEXT_INPUT && e.text != null) state.inputs.putIfAbsent(e.id, e.text);
        rememberFields();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (state.focusedInput != null) {
            if (event.key() == InputConstants.KEY_BACKSPACE) {
                String v = state.inputs.getOrDefault(state.focusedInput, "");
                if (!v.isEmpty()) state.inputs.put(state.focusedInput, v.substring(0, v.offsetByCodePoints(v.length(), -1)));
                state.invalidInput = null;
                return true;
            }
            if (event.isEscape() || event.isConfirmation()) {
                state.focusedInput = null;
                return true;
            }
        }
        if (popup != null) {
            if (popup.keyPressed(event)) return true;
            if (event.isEscape()) cancelPopup();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (state.focusedInput != null && event.isAllowedChatCharacter()) {
            Element field = gui.find(state.focusedInput).orElse(null);
            if (!InputRules.accepts(field, event.codepoint())) return true;
            String v = state.inputs.getOrDefault(state.focusedInput, "");
            String typed = event.codepointAsString();
            if (v.length() + typed.length() <= InputRules.maxLength(field)) state.inputs.put(state.focusedInput, v + typed);
            state.invalidInput = null;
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
            addPersisted(b);
            ClientSession.send(Envelope.of(Protocol.GUI_CLOSED, b));
        }
    }
}
