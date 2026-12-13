package io.zfzfg.mygui.client.gametest;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.DraftStore;
import io.zfzfg.mygui.client.core.EditorSettings;
import io.zfzfg.mygui.client.core.EditorState;
import io.zfzfg.mygui.client.core.MenuKeyFile;
import io.zfzfg.mygui.client.render.TextureLoader;
import io.zfzfg.mygui.client.screen.MenuKeyClient;
import io.zfzfg.mygui.common.MenuKey;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.net.MainPayload;
import io.zfzfg.mygui.client.screen.EditorScreen;
import io.zfzfg.mygui.client.screen.EditorSettingsScreen;
import io.zfzfg.mygui.client.screen.LookScreen;
import io.zfzfg.mygui.client.screen.PlayerGuiScreen;
import io.zfzfg.mygui.client.screen.VersionsScreen;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.client.ui.ListPopup;
import io.zfzfg.mygui.client.ui.SuggestPopup;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonAlgorithm;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import io.zfzfg.mygui.client.core.GuiFit;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Scripted run against the server from test-env: upload, player view, appear effects, editor look, the whole release flow and the rights. */
public class MyGuiE2E implements FabricClientGameTest {
    private static final String GUI = "e2e_all";
    private static final String FLOW = "e2e_flow";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty(MyGuiRender.FILE) != null) {
            MyGuiRender.leaveQuickPlay(ctx);
            return;
        }
        // The run inherits --quickPlayMultiplayer from the client config, so the game is already connecting
        ctx.waitFor(mc -> mc.player != null && ClientSession.isCreator(), 1200);

        ctx.runOnClient(mc -> {
            JsonObject extra = new JsonObject();
            extra.addProperty("release", true);
            extra.addProperty("force", true);
            if (ClientSession.upload(Protocol.KIND_GUI, GuiCodec.toJson(gui()).getBytes(StandardCharsets.UTF_8), extra) == null)
                throw new AssertionError("upload refused");
        });
        ctx.waitTicks(40);

        // Real server path: the slow fade makes every stage visible
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open " + GUI));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        for (int i = 0; i < 5; i++) {
            ctx.takeScreenshot("fade_server_" + i);
            ctx.waitTicks(8);
        }
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);

        actions(ctx);
        inputReachesTheCommand(ctx);
        toggleRevertsWhenItsClickDoesNotGoOut(ctx);
        focusedTextFieldTakesLiveValues(ctx);
        fadingImage(ctx);
        brokenTexture(ctx);
        lookSurvivesPreview(ctx);
        lookUseServerButtonFitsItsLabel(ctx);
        lookForAllAndGroupButtonsFitTheirLabels(ctx);
        playerDesignButtonFitsItsLabel(ctx);
        shortcuts(ctx);
        rightClickDoesNotPressUiButtons(ctx);
        clickDoesNotFallThroughOpenPopup(ctx);
        lockedCheckboxShowsClippedLabel(ctx);
        listPopupStartsOnTheSelectedOption(ctx);
        listPopupShowsClippedLabelOnHover(ctx);
        suggestPopupShowsClippedLabelOnHover(ctx);
        suggestPopupStaysOnScreen(ctx);
        fieldEditsUndoApart(ctx);
        undoRedoWhileFieldFocused(ctx);
        invalidFieldEditLeavesNoUndoStep(ctx);
        edgeNudgeLeavesNoUndoStep(ctx);
        stackDragAlongAxisLeavesNoUndoStep(ctx);
        invalidFieldEditSurvivesRebuild(ctx);
        spacePanDoesNotSurviveLeavingTheEditor(ctx);
        pendingDraftSurvivesLeavingTheEditor(ctx);
        shiftMarqueeFollowsFinalRectangle(ctx);
        paintedElementsLookTheSame(ctx);
        saveReleaseOpenClick(ctx);
        conflictOverwriteKeepsConsoleConfirm(ctx);
        versionDeleteNamesTheVersion(ctx);
        pluginGui(ctx);
        menuKeyKeepsOldKeyWhenWriteFails(ctx);
        editorSettingsKeepOldFileWhenWriteFails(ctx);
        settingsSkinPopupUsesKeyboardAndWheel(ctx);
        toastSlideFollowsReduceMotionSetting(ctx);
        guiExportKeepsOldFileWhenTempBlocked(ctx);
        rightsAreCheckedOnTheServer(ctx);
        ctx.runOnClient(mc -> mc.disconnect(new TitleScreen(), false));
        ctx.waitTicks(20);
    }

    private void upload(ClientGameTestContext ctx, GuiDefinition gui) {
        ctx.runOnClient(mc -> {
            JsonObject extra = new JsonObject();
            extra.addProperty("release", true);
            extra.addProperty("force", true);
            if (ClientSession.upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), extra) == null)
                throw new AssertionError("upload refused");
        });
        ctx.waitTicks(40);
    }

    /** Link and return, then a chain, then scrolling. The server log shows whether the chain ran. */
    private void actions(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_act";
        g.size = new GuiDefinition.Size(220, 150);
        Element link = new Element("link", ElementType.BUTTON, new Rect(4, 4, 100, 20));
        link.text = "Link";
        link.action = new Action(ActionType.OPEN_URL, null);
        link.action.url = "https://example.com/";
        g.elements.add(link);
        Element chain = new Element("chain", ElementType.BUTTON, new Rect(110, 4, 100, 20));
        chain.text = "Chain";
        chain.action = new Action(ActionType.RUN_PLAYER, null);
        chain.action.command = "say chain-one";
        chain.action.more = new ArrayList<>(List.of("say chain-two"));
        g.elements.add(chain);
        g.elements.add(new Element("list", ElementType.SCROLL, new Rect(4, 30, 100, 60)));
        for (int i = 0; i < 8; i++) {
            Element row = new Element("row" + i, ElementType.LABEL, new Rect(8, 34 + i * 40, 80, 10));
            row.text = "Row " + i;
            row.parent = "list";
            g.elements.add(row);
        }
        upload(ctx, g);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open e2e_act"));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);

        click(ctx, g, "link");
        ctx.waitFor(mc -> mc.gui.screen() instanceof ConfirmLinkScreen, 100);
        ctx.takeScreenshot("link_confirm");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 100);

        ctx.waitTicks(10);
        click(ctx, g, "chain");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            Screen s = mc.gui.screen();
            double x = s.width / 2.0 - 110 + 50, y = s.height / 2.0 - 75 + 60;
            s.mouseScrolled(x, y, 0, -10);
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("scrolled");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);
    }

    /** Drags a slider to its middle and clicks a button that reads it. The server log shows the value that arrived. */
    private void inputReachesTheCommand(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_input";
        g.size = new GuiDefinition.Size(200, 80);
        Element slider = new Element("amount", ElementType.SLIDER, new Rect(4, 4, 100, 12));
        slider.min = 0.0;
        slider.max = 10.0;
        slider.value = 1.0;
        g.elements.add(slider);
        Element label = new Element("shown", ElementType.LABEL, new Rect(110, 4, 80, 10));
        label.text = "Amount: {input.amount}";
        g.elements.add(label);
        Element send = new Element("send", ElementType.BUTTON, new Rect(4, 24, 100, 20));
        send.text = "Send {input.amount}";
        send.action = new Action(ActionType.RUN_PLAYER, null);
        send.action.command = "say e2e-input-{input.amount}";
        g.elements.add(send);
        upload(ctx, g);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open e2e_input"));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        mouseClick(ctx, g, 54, 10);
        ctx.waitTicks(5);
        ctx.takeScreenshot("input_value_shown");
        mouseClick(ctx, g, 54, 34);
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);
    }

    /**
     * A toggle whose own click does not go out flips back. Regression: the flip happened before the input
     * check and before the confirmation, and neither a refused click nor a cancelled dialog undid it, so the
     * toggle stayed flipped (and counted as unsaved input) although nothing was ever sent, and the next click
     * sent a spurious click at the old value. Checked for Esc, for the dialog's cancel button and for an
     * invalid field; confirming must still send the flipped value.
     */
    private void toggleRevertsWhenItsClickDoesNotGoOut(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_toggle";
        g.size = new GuiDefinition.Size(200, 80);
        Element toggle = new Element("switch", ElementType.TOGGLE, new Rect(4, 4, 80, 16));
        toggle.text = "Switch";
        toggle.checked = false;
        toggle.action = new Action(ActionType.RUN_PLAYER, null);
        toggle.action.command = "say e2e-toggle-{input.amount}";
        toggle.action.confirm = "Really switch? Amount {input.amount}";
        g.elements.add(toggle);
        Element amount = new Element("amount", ElementType.TEXT_INPUT, new Rect(4, 28, 100, 16));
        amount.inputType = "integer";
        amount.min = 0.0;
        amount.max = 10.0;
        amount.text = "5";
        g.elements.add(amount);
        upload(ctx, g);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open e2e_toggle"));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        assertToggle(ctx, "false", false);

        // Esc on the confirmation flips back.
        mouseClick(ctx, g, 44, 12);
        ctx.waitTicks(5);
        assertConfirmDialog(ctx, true);
        if (!"true".equals(fieldValue(ctx, "switch"))) throw new AssertionError("the confirmation did not see the flipped toggle");
        key(ctx, InputConstants.KEY_ESCAPE, 27, 0);
        assertConfirmDialog(ctx, false);
        assertToggle(ctx, "false", false);

        // The cancel button does the same.
        mouseClick(ctx, g, 44, 12);
        ctx.waitTicks(5);
        assertConfirmDialog(ctx, true);
        ctx.runOnClient(mc -> ((Runnable) readField(readPlayerField(mc.gui.screen(), "popup"), "close")).run());
        ctx.waitTicks(3);
        assertConfirmDialog(ctx, false);
        assertToggle(ctx, "false", false);

        // An invalid field refuses the click before any dialog: the flip is undone at once.
        setInputValue(ctx, "amount", "");
        mouseClick(ctx, g, 44, 12);
        ctx.waitTicks(5);
        assertConfirmDialog(ctx, false);
        assertToggle(ctx, "false", false);
        setInputValue(ctx, "amount", "5");

        // Confirming sends the flipped value: it stands and is no longer unsaved.
        mouseClick(ctx, g, 44, 12);
        ctx.waitTicks(5);
        assertConfirmDialog(ctx, true);
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        ctx.waitTicks(10);
        assertConfirmDialog(ctx, false);
        assertToggle(ctx, "true", false);

        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);
    }

    /**
     * A focused text field that the player only clicked into takes a live value instead of freezing with
     * phantom unsaved input. Regression: {@code applyValues} advanced the known server value through
     * {@code FieldEdits.incoming} but then blocked the put because the field was focused, so the shown
     * text stayed stale and differed from the known value. Once the player types, the field holds
     * unsaved input and keeps its text through further updates.
     */
    private void focusedTextFieldTakesLiveValues(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_focus_input";
        g.size = new GuiDefinition.Size(200, 80);
        Element name = new Element("name", ElementType.TEXT_INPUT, new Rect(4, 4, 100, 16));
        name.text = "old";
        g.elements.add(name);
        ctx.runOnClient(mc -> mc.gui.setScreen(new PlayerGuiScreen(g, new JsonObject(), false, new TitleScreen())));
        ctx.waitTicks(10);
        assertInput(ctx, "name", "old", false);

        // Click into the field without typing, then a live update arrives.
        mouseClick(ctx, g, 54, 12);
        ctx.waitTicks(3);
        String focused = ctx.computeOnClient(mc -> {
            io.zfzfg.mygui.client.render.GuiPainter.State state =
                    (io.zfzfg.mygui.client.render.GuiPainter.State) readPlayerField(mc.gui.screen(), "state");
            return state.focusedInput;
        });
        if (!"name".equals(focused)) throw new AssertionError("the click did not focus the text field: " + focused);
        applyLiveInput(ctx, "new");
        assertInput(ctx, "name", "new", false);

        // Typing makes the field unsaved; the next live update must not throw the typed text away.
        ctx.runOnClient(mc -> mc.gui.screen().charTyped(new CharacterEvent('!')));
        ctx.waitTicks(3);
        assertInput(ctx, "name", "new!", true);
        applyLiveInput(ctx, "later");
        assertInput(ctx, "name", "new!", true);

        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);
    }

    /** One live bound-field value, in the shape the server sends it with a gui.update. */
    private void applyLiveInput(ClientGameTestContext ctx, String value) {
        ctx.runOnClient(mc -> {
            JsonObject obj = new JsonObject();
            obj.addProperty("input", value);
            JsonObject values = new JsonObject();
            values.add("name", obj);
            ((PlayerGuiScreen) mc.gui.screen()).applyUpdate("e2e_focus_input", null, values, null);
        });
        ctx.waitTicks(3);
    }

    private void assertInput(ClientGameTestContext ctx, String id, String value, boolean unsaved) {
        String actual = fieldValue(ctx, id);
        if (!value.equals(actual)) throw new AssertionError("field " + id + " shows " + actual + ", expected " + value);
        boolean unsavedActual = fieldUnsaved(ctx, id);
        if (unsavedActual != unsaved) throw new AssertionError("field " + id + " unsaved=" + unsavedActual + ", expected " + unsaved + " at value " + actual);
    }

    /**
     * The one check for what {@code GuiPainter} draws. The reference is templates/painted_elements.png, compared with a
     * tolerance. After an intended change, look at the new picture in the screenshots folder and replace the reference.
     */
    private void paintedElementsLookTheSame(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_paint";
        g.size = new GuiDefinition.Size(200, 120);
        g.elements.add(new Element("panel", ElementType.PANEL, new Rect(4, 4, 60, 40)));
        Element label = new Element("label", ElementType.LABEL, new Rect(70, 6, 100, 10));
        label.text = "Label";
        g.elements.add(label);
        Element button = new Element("button", ElementType.BUTTON, new Rect(70, 20, 100, 20));
        button.text = "Button";
        button.action = new Action(ActionType.CLOSE, null);
        g.elements.add(button);
        Element colored = new Element("colored", ElementType.BUTTON, new Rect(4, 50, 60, 20));
        colored.text = "Color";
        colored.style.color = "#FF803030";
        colored.style.color2 = "#FF301010";
        colored.style.border = "#FFFFFF00";
        g.elements.add(colored);
        Element toggle = new Element("toggle", ElementType.TOGGLE, new Rect(70, 46, 60, 12));
        toggle.checked = true;
        g.elements.add(toggle);
        Element slider = new Element("slider", ElementType.SLIDER, new Rect(70, 62, 100, 12));
        slider.min = 0.0;
        slider.max = 10.0;
        slider.value = 7.0;
        g.elements.add(slider);
        Element input = new Element("input", ElementType.TEXT_INPUT, new Rect(70, 78, 100, 16));
        input.placeholder = "Name";
        g.elements.add(input);
        Element item = new Element("item", ElementType.ITEM, new Rect(4, 76, 32, 32));
        item.item = "minecraft:diamond";
        g.elements.add(item);

        int[] region = ctx.computeOnClient(mc -> {
            mc.gui.setScreen(new PlayerGuiScreen(g, new JsonObject(), false, new TitleScreen()));
            int scale = mc.getWindow().getGuiScale(), w = g.size.w * scale, h = g.size.h * scale;
            return new int[]{(mc.getWindow().getWidth() - w) / 2, (mc.getWindow().getHeight() - h) / 2, w, h};
        });
        ctx.waitTicks(10);
        ctx.assertScreenshotEquals(TestScreenshotComparisonOptions.of("painted_elements")
                .withRegion(region[0], region[1], region[2], region[3])
                .withAlgorithm(TestScreenshotComparisonAlgorithm.meanSquaredDifference(0.002f))
                .saveWithFileName("painted_elements"));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** Collects the answers the server sends to the open screen, so the steps below can wait for one. */
    private static final class Recorder extends Screen implements ClientSession.Listener {
        final List<Envelope> received = new ArrayList<>();

        Recorder() {
            super(Component.literal("E2E"));
        }

        @Override
        public void onEnvelope(Envelope env) {
            received.add(env);
        }
    }

    /** Draws one checkbox at a synthetic mouse position and captures the tooltip it sets that frame. */
    private static final class CheckboxProbeScreen extends Screen {
        final Ui ui = new Ui();
        Component label = Component.literal("");
        boolean locked = true;
        int boxW = 60;
        int probeMx = 15;
        int probeMy = 15;
        Component tooltip;

        CheckboxProbeScreen() {
            super(Component.literal("E2E checkbox"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            ui.begin(g, probeMx, probeMy);
            if (locked) ui.checkboxLocked(10, 10, boxW, label, true);
            else ui.checkbox(10, 10, boxW, label, true, () -> {});
            tooltip = (Component) readField(ui, "tooltip");
            ui.end();
        }
    }

    /** Draws one ListPopup at a synthetic mouse position and captures the tooltip it sets that frame. */
    private static final class ListPopupProbeScreen extends Screen {
        final Ui ui = new Ui();
        ListPopup popup;
        int probeMx = 15;
        int probeMy = 15;
        Component tooltip;

        ListPopupProbeScreen() {
            super(Component.literal("E2E list popup"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            ui.begin(g, probeMx, probeMy);
            if (popup != null) popup.render(ui);
            tooltip = (Component) readField(ui, "tooltip");
            ui.end();
        }
    }

    /** Draws one SuggestPopup at a synthetic mouse position and captures the tooltip it sets that frame. */
    private static final class SuggestPopupProbeScreen extends Screen {
        final Ui ui = new Ui();
        SuggestPopup popup;
        int probeMx = 15;
        int probeMy = 15;
        Component tooltip;

        SuggestPopupProbeScreen() {
            super(Component.literal("E2E suggest popup"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            ui.begin(g, probeMx, probeMy);
            if (popup != null) popup.render(ui);
            tooltip = (Component) readField(ui, "tooltip");
            ui.end();
        }
    }

    /** Draws a button at 10,10 and optionally an overlay region beside it, for the popup fall-through check. */
    private static final class PopupBlockProbeScreen extends Screen {
        final Ui ui = new Ui();
        final int[] underlying = {0};
        final int[] popupPresses = {0};
        boolean popupOpen;
        boolean popupFullScreen;
        boolean ghostOnly;

        PopupBlockProbeScreen() {
            super(Component.literal("E2E popup block"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            ui.begin(g, mouseX, mouseY);
            ui.region(10, 10, 100, 20, e -> underlying[0]++);
            if (ghostOnly) {
                // The palette-drag ghost: an overlay call that registers no hits.
                ui.overlay();
            } else if (popupOpen) {
                ui.overlay();
                if (popupFullScreen) ui.region(0, 0, 2000, 2000, e -> {});
                else ui.region(120, 10, 100, 20, e -> popupPresses[0]++);
            }
            ui.end();
        }
    }

    private Envelope await(ClientGameTestContext ctx, Recorder recorder, String requestId) {
        ctx.waitFor(mc -> recorder.received.stream().anyMatch(e -> requestId.equals(e.id())), 200);
        return ctx.computeOnClient(mc -> recorder.received.stream().filter(e -> requestId.equals(e.id())).findFirst().orElseThrow());
    }

    private String commitGui(ClientGameTestContext ctx, GuiDefinition gui, boolean release) {
        return ctx.computeOnClient(mc -> {
            JsonObject extra = new JsonObject();
            extra.addProperty("release", release);
            extra.addProperty("force", true);
            String id = ClientSession.upload(Protocol.KIND_GUI, GuiCodec.toJson(gui).getBytes(StandardCharsets.UTF_8), extra);
            if (id == null) throw new AssertionError("upload refused");
            return id;
        });
    }

    private Recorder listen(ClientGameTestContext ctx) {
        Recorder recorder = ctx.computeOnClient(mc -> {
            Recorder created = new Recorder();
            mc.gui.setScreen(created);
            return created;
        });
        ctx.waitTicks(2);
        return recorder;
    }

    private static void assertType(String expected, Envelope env, String step) {
        if (!expected.equals(env.type())) throw new AssertionError(step + ": expected " + expected + ", got " + env.type() + " " + env.body());
    }

    private static GuiDefinition flowGui() {
        GuiDefinition g = new GuiDefinition();
        g.id = FLOW;
        g.title = "Flow";
        Element run = new Element("run", ElementType.BUTTON, new Rect(4, 4, 100, 20));
        run.text = "Run";
        run.action = new Action(ActionType.RUN_PLAYER, null);
        run.action.command = "say e2e-flow-clicked";
        g.elements.add(run);
        return g;
    }

    /** The whole way of a GUI: a draft players cannot see, the release, the view without the command, a click that runs. */
    private void saveReleaseOpenClick(ClientGameTestContext ctx) {
        Recorder recorder = listen(ctx);

        GuiDefinition broken = flowGui();
        broken.elements.getFirst().rect.x = 5000;
        assertType(Protocol.EDITOR_REJECTED, await(ctx, recorder, commitGui(ctx, broken, false)), "invalid GUI");

        Envelope saved = await(ctx, recorder, commitGui(ctx, flowGui(), false));
        assertType(Protocol.EDITOR_SAVED, saved, "draft");
        int version = saved.integer("version", -1);
        if (version < 1) throw new AssertionError("the draft got no version: " + saved.body());

        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open " + FLOW));
        ctx.waitTicks(40);
        if (ctx.computeOnClient(mc -> mc.gui.screen() instanceof PlayerGuiScreen)) throw new AssertionError("a draft opened for players");

        JsonObject release = new JsonObject();
        release.addProperty("gui", FLOW);
        release.addProperty("version", version);
        String releaseId = ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_RELEASE, release));
        assertType(Protocol.EDITOR_SAVED, await(ctx, recorder, releaseId), "release");

        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open " + FLOW));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        GuiDefinition seen = shownGui(ctx);
        Action action = seen.find("run").orElseThrow().action;
        if (action.type != ActionType.RUN_PLAYER || action.command != null || action.permission != null)
            throw new AssertionError("the player view keeps server-side fields: " + GuiCodec.toJson(seen));
        ctx.takeScreenshot("flow_open");

        // run.ps1 e2e-full finds this in the server log
        click(ctx, seen, "run");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    private static GuiDefinition conflictGui(String command) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_conflict";
        g.title = "Conflict";
        g.size = new GuiDefinition.Size(220, 150);
        Element run = new Element("run", ElementType.BUTTON, new Rect(4, 4, 120, 20));
        run.text = "Run";
        run.action = new Action(ActionType.RUN_PLAYER, null);
        run.action.command = command;
        g.elements.add(run);
        return g;
    }

    /**
     * Overwriting after a gui_changed conflict with a fresh console command must leave the
     * console-command confirmation standing. Regression: the conflict "yes" cleared the popup after
     * save(), which had just opened that confirmation, so the save silently died; the cancel side
     * also ran before "yes", reloading the server version over the editor copy. Cancelling the
     * console confirmation must drop the pending force overwrite, so the next save asks about the
     * conflict again instead of forcing through. Checked twice: Esc and the "no" button's action.
     */
    private void conflictOverwriteKeepsConsoleConfirm(ClientGameTestContext ctx) {
        upload(ctx, conflictGui("say e2e-conflict-before"));

        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen("e2e_conflict")));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        // The editor copy gets a fresh console command the loaded baseline does not have.
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element run = doc.gui().find("run").orElseThrow();
            run.action.type = ActionType.RUN_CONSOLE;
            run.action.command = "say e2e-conflict-console";
        });
        // Someone else saves meanwhile, so the editor's base version goes stale.
        upload(ctx, conflictGui("say e2e-conflict-other"));

        // First save: the console confirmation, then the server answers with the conflict dialog.
        saveInEditor(ctx);
        waitForPopupTitle(ctx, "mygui.editor.save.console_title");
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        waitForPopupTitle(ctx, "mygui.editor.conflict.title");

        // Overwrite: the console confirmation must still stand once every round trip has landed.
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        ctx.waitTicks(20);
        assertPopupTitle(ctx, "mygui.editor.save.console_title");
        assertPendingForce(ctx, true);
        ctx.takeScreenshot("conflict_console_confirm");

        // Esc cancels it and drops the pending force; the next save asks about the conflict again.
        key(ctx, InputConstants.KEY_ESCAPE, 27, 0);
        assertPendingForce(ctx, false);
        saveInEditor(ctx);
        waitForPopupTitle(ctx, "mygui.editor.save.console_title");
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        waitForPopupTitle(ctx, "mygui.editor.conflict.title");

        // Same through the "no" button's own action.
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        ctx.waitTicks(20);
        assertPopupTitle(ctx, "mygui.editor.save.console_title");
        assertPendingForce(ctx, true);
        ctx.runOnClient(mc -> ((Runnable) readField(read(mc.gui.screen(), "popup"), "close")).run());
        ctx.waitTicks(3);
        assertPendingForce(ctx, false);
        saveInEditor(ctx);
        waitForPopupTitle(ctx, "mygui.editor.save.console_title");
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        waitForPopupTitle(ctx, "mygui.editor.conflict.title");

        // Leave it unresolved: Esc closes the dialog, then the editor itself closes.
        key(ctx, InputConstants.KEY_ESCAPE, 27, 0);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * The single-version delete dialog must name the version in its body. Regression: the body used to
     * repeat the title text (which has no placeholder), so the player never saw which version goes away.
     */
    private void versionDeleteNamesTheVersion(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            VersionsScreen versions = new VersionsScreen(new EditorScreen(GUI), GUI);
            mc.gui.setScreen(versions);
            try {
                Method confirm = VersionsScreen.class.getDeclaredMethod("confirmDelete", int.class);
                confirm.setAccessible(true);
                confirm.invoke(versions, 7);
                Field popupField = VersionsScreen.class.getDeclaredField("popup");
                popupField.setAccessible(true);
                Object popup = popupField.get(versions);
                if (popup == null || !popup.getClass().getSimpleName().equals("ConfirmDialog"))
                    throw new AssertionError("version delete opened no ConfirmDialog: " + popup);
                String title = ((Component) readField(popup, "title")).getString();
                String body = ((Component) readField(popup, "body")).getString();
                if (body.equals(title))
                    throw new AssertionError("version delete body repeats the title: " + body);
                if (!body.contains("7"))
                    throw new AssertionError("version delete body does not name the version: " + body);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("version_delete");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * A dropdown opens with the keyboard cursor on the current value, scrolled into view, so Enter
     * without moving keeps it. Regression: the cursor used to start on the first selectable row,
     * so Enter silently picked that entry instead of the selected one below it.
     */
    private void listPopupStartsOnTheSelectedOption(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Ui ui = new Ui();
            KeyEvent enter = new KeyEvent(InputConstants.KEY_RETURN, 13, 0);

            // Selected below the first screenful (MAX_ROWS is 10): cursor there, in view, Enter keeps it.
            List<String> picked = new ArrayList<>();
            boolean[] closed = {false};
            List<ListPopup.Option> belowFold = new ArrayList<>();
            for (int i = 0; i < 15; i++) {
                int idx = i;
                belowFold.add(new ListPopup.Option(Component.literal("Option " + i), () -> picked.add("" + idx), i == 12, false));
            }
            ListPopup popup = new ListPopup(10, 10, 100, 400, 300, belowFold, null, () -> closed[0] = true, ui);
            int cursor = ((Number) readField(popup, "cursor")).intValue();
            int scroll = ((Number) readField(popup, "scroll")).intValue();
            if (cursor != 12) throw new AssertionError("cursor not on the selected option: " + cursor);
            if (cursor < scroll || cursor >= scroll + 10) throw new AssertionError("selected option not scrolled into view: scroll=" + scroll + ", cursor=" + cursor);
            popup.keyPressed(enter);
            if (!closed[0] || !picked.equals(List.of("12"))) throw new AssertionError("Enter did not keep the selected option: " + picked);

            // A header before the selected row: Up/Down move from there as before.
            List<String> picked2 = new ArrayList<>();
            List<ListPopup.Option> withHeader = List.of(
                    ListPopup.Option.header(Component.literal("Section")),
                    new ListPopup.Option(Component.literal("A"), () -> picked2.add("a")),
                    new ListPopup.Option(Component.literal("B"), () -> picked2.add("b"), true, false),
                    new ListPopup.Option(Component.literal("C"), () -> picked2.add("c")));
            ListPopup popup2 = new ListPopup(10, 10, 100, 400, 300, withHeader, null, () -> {}, ui);
            if (((Number) readField(popup2, "cursor")).intValue() != 2) throw new AssertionError("cursor skipped the selected row after a header");
            popup2.keyPressed(new KeyEvent(InputConstants.KEY_DOWN, InputConstants.KEY_DOWN, 0));
            popup2.keyPressed(new KeyEvent(InputConstants.KEY_UP, InputConstants.KEY_UP, 0));
            popup2.keyPressed(enter);
            if (!picked2.equals(List.of("b"))) throw new AssertionError("Up/Down from the selected row changed the choice: " + picked2);

            // No selected option: the cursor stays on the first selectable row.
            List<String> picked3 = new ArrayList<>();
            List<ListPopup.Option> noneSelected = List.of(
                    ListPopup.Option.header(Component.literal("Section")),
                    new ListPopup.Option(Component.literal("Off"), () -> picked3.add("off"), false, false, false, null),
                    new ListPopup.Option(Component.literal("A"), () -> picked3.add("a")),
                    new ListPopup.Option(Component.literal("B"), () -> picked3.add("b")));
            ListPopup popup3 = new ListPopup(10, 10, 100, 400, 300, noneSelected, null, () -> {}, ui);
            if (((Number) readField(popup3, "cursor")).intValue() != 2) throw new AssertionError("no-selection cursor left the first selectable row");
            popup3.keyPressed(enter);
            if (!picked3.equals(List.of("a"))) throw new AssertionError("Enter without a selection picked: " + picked3);

            // A selected row that cannot be chosen (disabled) must not trap the cursor.
            List<String> picked4 = new ArrayList<>();
            List<ListPopup.Option> disabledSelected = List.of(
                    new ListPopup.Option(Component.literal("Off"), () -> picked4.add("off"), true, false, false, null),
                    new ListPopup.Option(Component.literal("A"), () -> picked4.add("a")));
            ListPopup popup4 = new ListPopup(10, 10, 100, 400, 300, disabledSelected, null, () -> {}, ui);
            if (((Number) readField(popup4, "cursor")).intValue() != 1) throw new AssertionError("cursor stuck on a disabled selected row");
            popup4.keyPressed(enter);
            if (!picked4.equals(List.of("a"))) throw new AssertionError("Enter from a disabled selection picked: " + picked4);
        });
        ctx.waitTicks(3);
    }

    /**
     * A clipped dropdown option without its own tip shows its full label on hover, like Ui.button.
     * Regression: ListPopup caps its width at 220px and clips labels, but only tipped options showed
     * a tooltip, so two similar long labels (an open-target 'id plus title', a template's 'name plus
     * description') were indistinguishable. An option with a tip keeps the tip, and an unclipped or
     * unhovered option sets no tooltip, as before. The probe captures the tooltip a drawn frame sets;
     * drawing and hovering in the editor are checked by hand.
     */
    private void listPopupShowsClippedLabelOnHover(ClientGameTestContext ctx) {
        String longLabel = "e2e_shop_a_very_long_gui_id plus a long descriptive title that keeps going past the cap";
        String tipText = "Option tip";
        ctx.runOnClient(mc -> {
            ListPopupProbeScreen probe = new ListPopupProbeScreen();
            probe.popup = new ListPopup(10, 10, 100, 400, 300,
                    List.of(new ListPopup.Option(Component.literal(longLabel), () -> {})),
                    null, () -> {}, probe.ui);
            int w = ((Number) readField(probe.popup, "w")).intValue();
            if (mc.font.width(longLabel) <= w - 12)
                throw new AssertionError("the long label is not clipped at popup w=" + w + ": font=" + mc.font.width(longLabel));
            mc.gui.setScreen(probe);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((ListPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip == null || !longLabel.equals(tip.getString()))
                throw new AssertionError("hovering a clipped option without a tip did not set the full label tooltip: " + tip);
        });

        // An option with its own tip keeps the tip, even when clipped.
        ctx.runOnClient(mc -> {
            ListPopupProbeScreen probe = (ListPopupProbeScreen) mc.gui.screen();
            probe.popup = new ListPopup(10, 10, 100, 400, 300,
                    List.of(new ListPopup.Option(Component.literal(longLabel), () -> {}, false, false, true, Component.literal(tipText))),
                    null, () -> {}, probe.ui);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((ListPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip == null || !tipText.equals(tip.getString()))
                throw new AssertionError("hovering a clipped option with a tip did not keep the tip: " + tip);
        });

        // An unclipped option without a tip sets no tooltip.
        ctx.runOnClient(mc -> {
            ListPopupProbeScreen probe = (ListPopupProbeScreen) mc.gui.screen();
            probe.popup = new ListPopup(10, 10, 100, 400, 300,
                    List.of(new ListPopup.Option(Component.literal("Short"), () -> {})),
                    null, () -> {}, probe.ui);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((ListPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("an unclipped option without a tip set a tooltip: " + tip.getString());
        });

        // A clipped option away from the mouse sets no tooltip.
        ctx.runOnClient(mc -> {
            ListPopupProbeScreen probe = (ListPopupProbeScreen) mc.gui.screen();
            probe.popup = new ListPopup(10, 10, 100, 400, 300,
                    List.of(new ListPopup.Option(Component.literal(longLabel), () -> {})),
                    null, () -> {}, probe.ui);
            probe.probeMx = 500;
            probe.probeMy = 500;
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((ListPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("an unhovered clipped option set a tooltip: " + tip.getString());
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * A clipped suggestion row shows its full text on hover, like Ui.button.
     * Regression: SuggestPopup clips every option to its (inspector-field-wide) width but never
     * set a tooltip, so two long placeholder keys or command suggestions differing only at the
     * end (an {@code ext:} or {@code papi:} key, a long command name) were indistinguishable.
     * A fully visible or unhovered row sets no tooltip, as before. The probe captures the
     * tooltip a drawn frame sets; drawing and hovering in the editor are checked by hand.
     */
    private void suggestPopupShowsClippedLabelOnHover(ClientGameTestContext ctx) {
        String longLabel = "{ext:shop.a_very_long_reward_key_that_keeps_going_past_the_field}";
        List<String> picked = new ArrayList<>();
        boolean[] closed = {false};
        ctx.runOnClient(mc -> {
            SuggestPopupProbeScreen probe = new SuggestPopupProbeScreen();
            probe.popup = new SuggestPopup(10, 10, 100, () -> closed[0] = true, picked::add);
            probe.popup.setOptions(List.of(longLabel));
            if (mc.font.width(longLabel) <= 90)
                throw new AssertionError("the long suggestion is not clipped at popup w=100: font=" + mc.font.width(longLabel));
            mc.gui.setScreen(probe);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((SuggestPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip == null || !longLabel.equals(tip.getString()))
                throw new AssertionError("hovering a clipped suggestion did not set the full-text tooltip: " + tip);
        });

        // A fully visible suggestion sets no tooltip.
        ctx.runOnClient(mc -> ((SuggestPopupProbeScreen) mc.gui.screen()).popup.setOptions(List.of("Short")));
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((SuggestPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("a fully visible suggestion set a tooltip: " + tip.getString());
        });

        // A clipped suggestion away from the mouse sets no tooltip.
        ctx.runOnClient(mc -> {
            SuggestPopupProbeScreen probe = (SuggestPopupProbeScreen) mc.gui.screen();
            probe.popup.setOptions(List.of(longLabel));
            probe.probeMx = 500;
            probe.probeMy = 500;
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((SuggestPopupProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("an unhovered clipped suggestion set a tooltip: " + tip.getString());
        });

        // Keyboard selection is unchanged: Down then Enter picks the second suggestion and closes.
        ctx.runOnClient(mc -> {
            SuggestPopupProbeScreen probe = (SuggestPopupProbeScreen) mc.gui.screen();
            probe.popup.setOptions(List.of(longLabel, "Short"));
            probe.popup.keyPressed(new KeyEvent(InputConstants.KEY_DOWN, InputConstants.KEY_DOWN, 0));
            probe.popup.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 13, 0));
            if (!closed[0] || !picked.equals(List.of("Short")))
                throw new AssertionError("Down + Enter did not pick the second suggestion: " + picked);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * Value suggestions flip above a bottom inspector field instead of running off the screen
     * bottom. Regression: the popup always opened below the field, so typing "{" in the lowest
     * field left rows (up to 8 rows, 108px) offscreen and unclickable.
     */
    private void suggestPopupStaysOnScreen(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            int screenH = 300;
            // Height as drawn: 13px per row plus 4px, at least one row, at most eight.
            if (SuggestPopup.popupHeight(0) != 17 || SuggestPopup.popupHeight(1) != 17
                    || SuggestPopup.popupHeight(3) != 43 || SuggestPopup.popupHeight(8) != 108
                    || SuggestPopup.popupHeight(20) != 108)
                throw new AssertionError("unexpected popup heights: " + SuggestPopup.popupHeight(0) + ", "
                        + SuggestPopup.popupHeight(1) + ", " + SuggestPopup.popupHeight(3) + ", "
                        + SuggestPopup.popupHeight(8) + ", " + SuggestPopup.popupHeight(20));

            // A field high enough up keeps the popup below it, for every row count.
            for (int count : new int[]{1, 3, 8, 20}) {
                int top = SuggestPopup.topFor(40, 61, screenH, count);
                if (top != 61)
                    throw new AssertionError("high field popup moved: count=" + count + ", top=" + top);
            }

            // Bottom exactly at screenH - 2 still fits below; one pixel more flips above.
            if (SuggestPopup.topFor(234, 255, screenH, 3) != 255)
                throw new AssertionError("popup ending at screenH-2 must stay below the field");
            int flipped = SuggestPopup.topFor(235, 256, screenH, 3);
            if (flipped + SuggestPopup.popupHeight(3) > screenH - 2 || flipped + SuggestPopup.popupHeight(3) + 1 != 235)
                throw new AssertionError("popup one pixel past screenH-2 did not flip just above the field: top=" + flipped);

            // The lowest field: every row count sits just above the field, fully on screen.
            for (int count = 1; count <= 8; count++) {
                int top = SuggestPopup.topFor(270, 291, screenH, count);
                int h = SuggestPopup.popupHeight(count);
                if (top < 2 || top + h > screenH - 2 || top + h + 1 != 270)
                    throw new AssertionError("lowest field popup not fully on screen above the field: count=" + count
                            + ", top=" + top + ", h=" + h);
            }
            int eight = SuggestPopup.topFor(270, 291, screenH, 20);
            if (eight + SuggestPopup.popupHeight(20) + 1 != 270)
                throw new AssertionError("8-row popup above the lowest field is not fully on screen: top=" + eight);

            // A screen too small for the flipped popup clamps to the 2px top margin, never above it.
            if (SuggestPopup.topFor(20, 41, 100, 8) != 2)
                throw new AssertionError("flipped popup on a tiny screen must clamp to 2");
        });
        ctx.waitTicks(3);
    }

    private static Object readField(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** What the open player screen holds right now, live updates included. */
    private GuiDefinition shownGui(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var field = PlayerGuiScreen.class.getDeclaredField("gui");
                field.setAccessible(true);
                return (GuiDefinition) field.get(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void waitForShown(ClientGameTestContext ctx, java.util.function.Predicate<GuiDefinition> wanted, String what) {
        for (int i = 0; i < 100; i++) {
            if (wanted.test(shownGui(ctx))) return;
            ctx.waitTicks(2);
        }
        throw new AssertionError(what + ": " + GuiCodec.toJson(shownGui(ctx)));
    }

    private static boolean showsText(GuiDefinition gui, String text) {
        return gui.elements.stream().anyMatch(e -> text.equals(e.text));
    }

    /**
     * A GUI from another plugin's jar (test-env/sample-plugin): parameter, list that reads it, call action, live value,
     * bound state. Then the plugin is disabled with the GUI open. Runs before the rights go away, disabling needs them.
     */
    private void pluginGui(ClientGameTestContext ctx) {
        Recorder recorder = listen(ctx);
        Envelope list = await(ctx, recorder, ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_LIST, new JsonObject())));
        if (!list.body().toString().contains("demo:bump")) throw new AssertionError("the catalog lacks the plugin's action: " + list.body());
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);

        ctx.runOnClient(mc -> mc.player.connection.sendCommand("demo open alpha"));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        GuiDefinition opened = shownGui(ctx);
        if (!"demo-panel".equals(opened.id)) throw new AssertionError("wrong GUI: " + opened.id);
        if (!"Crate alpha".equals(opened.title) || !showsText(opened, "Crate: alpha")) throw new AssertionError("{param.crate} did not show: " + GuiCodec.toJson(opened));
        if (!showsText(opened, "Clicks: 0")) throw new AssertionError("{ext:demo.clicks} did not show: " + GuiCodec.toJson(opened));
        if (!showsText(opened, "alpha-1") || !showsText(opened, "alpha-2") || showsText(opened, "beta-1")) throw new AssertionError("the list ignored the parameter: " + GuiCodec.toJson(opened));
        if (Boolean.TRUE.equals(opened.find("on").orElseThrow().checked)) throw new AssertionError("the bound toggle starts wrong");
        if (opened.find("on_note").isPresent()) throw new AssertionError("visible:false reached the player");
        if (opened.find("bump").orElseThrow().action.ref != null || opened.editPolicy != null) throw new AssertionError("the player view keeps server-side fields: " + GuiCodec.toJson(opened));
        ctx.takeScreenshot("plugin_gui_open");
        statesOnOpen(ctx, opened);

        // A greyed button refuses a click, however it gets sent. A count of 1 below would be the first sign it ran.
        click(ctx, opened, "locked");
        ctx.waitTicks(10);
        if (!showsText(shownGui(ctx), "Clicks: 0")) throw new AssertionError("a click on a greyed button ran");

        // The player moves a bound slider without saving. What the server sends next must not take it back.
        mouseClick(ctx, opened, 180, 168);
        ctx.waitTicks(2);
        String moved = fieldValue(ctx, "kept");

        // run.ps1 e2e-full finds this click in the server log
        click(ctx, opened, "bump");
        waitForShown(ctx, gui -> showsText(gui, "Clicks: 1"), "the value did not change with the GUI open");
        waitForShown(ctx, gui -> Boolean.TRUE.equals(gui.find("on").map(e -> e.checked).orElse(null)), "the bound toggle did not follow");
        waitForShown(ctx, gui -> gui.find("on_note").isPresent(), "the bound element did not appear");
        ctx.takeScreenshot("plugin_gui_after_click");
        if (!moved.equals(fieldValue(ctx, "kept"))) throw new AssertionError("an update reset unsaved input: " + moved + " became " + fieldValue(ctx, "kept"));
        waitForShown(ctx, gui -> !Boolean.TRUE.equals(gui.find("locked").orElseThrow().disabled), "the button did not become active");
        waitForShown(ctx, gui -> gui.find("only_on").map(e -> e.rect.y).orElse(0) == 205 && gui.find("always").orElseThrow().rect.y == 216, "the stack did not open up");
        if (!"success".equals(shownGui(ctx).find("bar").orElseThrow().style.variant)) throw new AssertionError("the bound variant did not change");

        // Answers from another thread: the button goes grey, comes back, and the value went out
        GuiDefinition slowGui = shownGui(ctx);
        click(ctx, slowGui, "save");
        waitForShown(ctx, gui -> Boolean.TRUE.equals(gui.find("save").orElseThrow().disabled), "the running action did not grey its button");
        ctx.takeScreenshot("plugin_gui_running");
        waitForShown(ctx, gui -> !Boolean.TRUE.equals(gui.find("save").orElseThrow().disabled), "the button stayed grey after the answer");

        // The GUI stays, but what the plugin answered is gone: its value shows as a placeholder and its button does nothing
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("demo disable"));
        waitForShown(ctx, gui -> showsText(gui, "Clicks: {ext:demo.clicks}"), "the plugin's value outlived the plugin");
        GuiDefinition after = shownGui(ctx);
        ctx.waitTicks(10);
        click(ctx, after, "bump");
        ctx.waitTicks(20);
        if (!ctx.computeOnClient(mc -> mc.gui.screen() instanceof PlayerGuiScreen)) throw new AssertionError("a click on a missing action closed the GUI");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);

        Recorder second = listen(ctx);
        Envelope afterList = await(ctx, second, ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_LIST, new JsonObject())));
        if (!afterList.body().toString().contains("\"providerActive\":false")) throw new AssertionError("the list still shows the plugin as running: " + afterList.body());
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** Runs last, it takes the operator rights away. The client still believes it is a creator until the server answers. */
    private void rightsAreCheckedOnTheServer(ClientGameTestContext ctx) {
        Recorder recorder = listen(ctx);

        // Garbage on the channel may not cost the connection or the session
        ctx.runOnClient(mc -> ClientPlayNetworking.send(new MainPayload(new byte[]{0, 123, 1, 2, 3})));
        ctx.runOnClient(mc -> ClientPlayNetworking.send(new MainPayload(new byte[]{1, 31, 44})));
        ctx.waitTicks(10);
        String list = ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_LIST, new JsonObject()));
        assertType(Protocol.EDITOR_LIST_RESULT, await(ctx, recorder, list), "after garbage packets");

        ctx.runOnClient(mc -> mc.player.connection.sendCommand("deop " + mc.getUser().getName()));
        ctx.waitTicks(40);

        String denied = ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_LIST, new JsonObject()));
        assertNoPermission(await(ctx, recorder, denied), "list");
        assertNoPermission(await(ctx, recorder, commitGui(ctx, flowGui(), true)), "commit");
        JsonObject delete = new JsonObject();
        delete.addProperty("gui", FLOW);
        assertNoPermission(await(ctx, recorder, ctx.computeOnClient(mc -> ClientSession.request(Protocol.EDITOR_DELETE, delete))), "delete");

        // A normal player may still open the released GUI
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("mygui open " + FLOW));
        ctx.waitFor(mc -> mc.gui.screen() instanceof PlayerGuiScreen, 200);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    private static void assertNoPermission(Envelope env, String step) {
        assertType(Protocol.EDITOR_REJECTED, env, step);
        if (!"mygui.error.no_permission".equals(env.str("key"))) throw new AssertionError(step + ": " + env.body());
    }

    /** A real press at GUI coordinates, through the same code path as the mouse. */
    private void mouseClick(ClientGameTestContext ctx, GuiDefinition g, int gx, int gy) {
        ctx.runOnClient(mc -> {
            Screen s = mc.gui.screen();
            float scale = GuiFit.scale(g.size.w, g.size.h, s.width, s.height);
            double x = Math.round((s.width - g.size.w * scale) / 2) + gx * scale, y = Math.round((s.height - g.size.h * scale) / 2) + gy * scale;
            MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            s.mouseClicked(event, false);
            s.mouseReleased(event);
        });
    }

    /** What the first view of the sample's GUI has to hold, for each thing a plugin can ask for. */
    private void statesOnOpen(ClientGameTestContext ctx, GuiDefinition opened) {
        if (!Boolean.TRUE.equals(opened.find("tab").orElseThrow().selected)) throw new AssertionError("the fragment's tab doesn't know its page: " + GuiCodec.toJson(opened));
        if (!Boolean.TRUE.equals(opened.find("locked").orElseThrow().disabled)) throw new AssertionError("bind.enabled did not grey the button");
        if (!"warning".equals(opened.find("bar").orElseThrow().style.variant)) throw new AssertionError("bind.variant did not reach the bar");
        if (!showsText(opened, "Nothing here")) throw new AssertionError("the empty list shows no text");
        if (opened.find("slot~0").orElseThrow().item != null || opened.find("slot~0").orElseThrow().action != null) throw new AssertionError("a free slot is not empty");
        if (!"minecraft:diamond".equals(opened.find("slot~1").orElseThrow().item) || !"32".equals(opened.find("slot~1").orElseThrow().count)) throw new AssertionError("the slot lost its row");
        if (opened.find("slot~3").orElseThrow().count != null) throw new AssertionError("a count of one shows a number");
        if (opened.find("only_on").isPresent() || opened.find("always").orElseThrow().rect.y != 205) throw new AssertionError("the stack left a gap");
        if (opened.find("stack").orElseThrow().stack != null) throw new AssertionError("the stack settings reached the player");
    }

    private String fieldValue(ClientGameTestContext ctx, String id) {
        return ctx.computeOnClient(mc -> {
            try {
                var field = PlayerGuiScreen.class.getDeclaredField("state");
                field.setAccessible(true);
                io.zfzfg.mygui.client.render.GuiPainter.State state = (io.zfzfg.mygui.client.render.GuiPainter.State) field.get(mc.gui.screen());
                return state.value(shownGui0(mc).find(id).orElseThrow());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static GuiDefinition shownGui0(net.minecraft.client.Minecraft mc) throws ReflectiveOperationException {
        var field = PlayerGuiScreen.class.getDeclaredField("gui");
        field.setAccessible(true);
        return (GuiDefinition) field.get(mc.gui.screen());
    }

    private void click(ClientGameTestContext ctx, GuiDefinition g, String id) {
        ctx.runOnClient(mc -> {
            try {
                Method send = PlayerGuiScreen.class.getDeclaredMethod("sendClick", Element.class);
                send.setAccessible(true);
                send.invoke(mc.gui.screen(), g.find(id).orElseThrow());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void assertToggle(ClientGameTestContext ctx, String value, boolean unsaved) {
        String actual = fieldValue(ctx, "switch");
        if (!value.equals(actual)) throw new AssertionError("toggle shows " + actual + ", expected " + value);
        boolean unsavedActual = fieldUnsaved(ctx, "switch");
        if (unsavedActual != unsaved) throw new AssertionError("toggle unsaved=" + unsavedActual + ", expected " + unsaved + " at value " + actual);
    }

    private boolean fieldUnsaved(ClientGameTestContext ctx, String id) {
        return ctx.computeOnClient(mc -> {
            try {
                io.zfzfg.mygui.client.core.FieldEdits edits =
                        (io.zfzfg.mygui.client.core.FieldEdits) readPlayerField(mc.gui.screen(), "edits");
                io.zfzfg.mygui.client.render.GuiPainter.State state =
                        (io.zfzfg.mygui.client.render.GuiPainter.State) readPlayerField(mc.gui.screen(), "state");
                return edits.isUnsaved(id, state.value(shownGui0(mc).find(id).orElseThrow()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void setInputValue(ClientGameTestContext ctx, String id, String value) {
        ctx.runOnClient(mc -> {
            io.zfzfg.mygui.client.render.GuiPainter.State state =
                    (io.zfzfg.mygui.client.render.GuiPainter.State) readPlayerField(mc.gui.screen(), "state");
            state.inputs.put(id, value);
        });
    }

    private void assertConfirmDialog(ClientGameTestContext ctx, boolean open) {
        boolean actual = ctx.computeOnClient(mc -> {
            Object popup = readPlayerField(mc.gui.screen(), "popup");
            return popup != null && popup.getClass().getSimpleName().equals("ConfirmDialog");
        });
        if (actual != open) throw new AssertionError("confirm dialog open=" + actual + ", expected " + open);
    }

    private static Object readPlayerField(Screen screen, String name) {
        try {
            var f = PlayerGuiScreen.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(screen);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The tinted blit is the one path of the fade that only a picture can check. */
    private void fadingImage(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) image.setRGB(x, y, (x < 16) == (y < 16) ? 0xFFFF2020 : 0xFFFFFFFF);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                ImageIO.write(image, "png", out);
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(out.toByteArray()));
                TextureLoader.putLocal(hash, out.toByteArray());
                GuiDefinition g = new GuiDefinition();
                g.id = "e2e_img";
                g.size = new GuiDefinition.Size(120, 80);
                Element solid = new Element("solid", ElementType.IMAGE, new Rect(4, 4, 50, 50));
                solid.style.icon = hash;
                g.elements.add(solid);
                Element faded = fade(new Element("faded", ElementType.IMAGE, new Rect(60, 4, 50, 50)), "fade");
                faded.anim.duration = 2000;
                faded.anim.delay = 0;
                faded.style.icon = hash;
                g.elements.add(faded);
                mc.gui.setScreen(new PlayerGuiScreen(g, new JsonObject(), false, new TitleScreen()));
            } catch (IOException | NoSuchAlgorithmException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(16);
        ctx.takeScreenshot("fade_image");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** A hash-matching file that is no PNG is tried once, then remembered as broken until the disconnect clears it. */
    private void brokenTexture(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                byte[] garbage = "not a png".getBytes(StandardCharsets.UTF_8);
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(garbage));
                TextureLoader.putLocal(hash, garbage); // the cache accepts it (hash matches), decoding fails
                assertTextureState("BROKEN", hash, true);
                for (int i = 0; i < 3; i++) {
                    if (TextureLoader.get(hash) != null) throw new AssertionError("broken texture must stay a placeholder");
                }
                assertTextureState("BROKEN", hash, true);
                assertTextureState("PENDING", hash, false);
                assertTextureState("REQUESTED", hash, false);
                TextureLoader.reset(); // disconnect: one new try is allowed
                assertTextureState("BROKEN", hash, false);
                if (TextureLoader.get(hash) != null) throw new AssertionError("broken texture must stay a placeholder");
                assertTextureState("BROKEN", hash, true);
                assertTextureState("PENDING", hash, false);
            } catch (NoSuchAlgorithmException | IllegalAccessException | NoSuchFieldException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
    }

    private static void assertTextureState(String field, String hash, boolean expected) throws IllegalAccessException, NoSuchFieldException {
        Field f = TextureLoader.class.getDeclaredField(field);
        f.setAccessible(true);
        boolean actual = ((Collection<?>) f.get(null)).contains(hash);
        if (actual != expected) throw new AssertionError(field + " contains " + hash + ": expected " + expected + " but was " + actual);
    }

    private void shortcuts(ClientGameTestContext ctx) {
        int ctrl = InputConstants.MOD_CONTROL;
        key(ctx, InputConstants.KEY_K, 'k', ctrl);
        ctx.takeScreenshot("palette");
        assertPopup(ctx, "CommandPalette");
        key(ctx, InputConstants.KEY_ESCAPE, 27, 0);
        key(ctx, InputConstants.KEY_F1, 0, 0);
        ctx.takeScreenshot("help");
        assertPopup(ctx, "HelpPopup");
        key(ctx, InputConstants.KEY_ESCAPE, 27, 0);
        key(ctx, InputConstants.KEY_TAB, 9, 0);
        key(ctx, InputConstants.KEY_0, '0', ctrl);
        float zoomed = field(ctx, "zoom");
        if (zoomed != 1f) throw new AssertionError("Ctrl+0 left zoom at " + zoomed);
        key(ctx, InputConstants.KEY_2, '2', ctrl);
        ctx.takeScreenshot("zoom_selection");
        if ((float) field(ctx, "zoom") == 1f) throw new AssertionError("Ctrl+2 did not zoom to the selection");
        key(ctx, InputConstants.KEY_C, 'c', ctrl | InputConstants.MOD_ALT);
        boolean copied = this.<EditorState>field(ctx, "doc").hasStyleClipboard();
        if (!copied) throw new AssertionError("Ctrl+Alt+C did not copy the style");
        valueSuggestFollowsTyping(ctx);
        // Enter confirms the discard dialog: with a popup open the screens swallow every key,
        // so keyboard-only users could not press the dialog's mouse-only buttons at all.
        this.<EditorState>field(ctx, "doc").markUnsaved();
        ctx.runOnClient(mc -> mc.gui.screen().onClose());
        ctx.waitTicks(3);
        assertPopup(ctx, "ConfirmDialog");
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        if (ctx.computeOnClient(mc -> mc.gui.screen() instanceof EditorScreen))
            throw new AssertionError("Enter did not confirm the discard dialog");
    }

    /**
     * Right- and middle-clicks must not press Ui buttons or regions: every button (toolbar,
     * inspector Duplicate/Delete, layer hide/lock, ConfirmDialog confirm) registers through
     * Ui.click, and the right button is the canvas context-menu gesture, so an exploratory
     * right-click must never run an action. Regression: Ui.click accepted any mouse button.
     */
    private void rightClickDoesNotPressUiButtons(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Ui ui = new Ui();
            int[] presses = {0};
            ui.begin(null, 0, 0);
            ui.region(10, 10, 100, 20, e -> presses[0]++);
            ui.end();
            for (int button : new int[]{InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOUSE_BUTTON_MIDDLE}) {
                if (ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(button, 0))))
                    throw new AssertionError("Ui.click consumed a non-left click on a region");
                if (presses[0] != 0)
                    throw new AssertionError("Ui.click ran a region on a non-left click");
            }
            if (!ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click no longer accepts a left click on a region");
            if (presses[0] != 1)
                throw new AssertionError("left click did not run the region: " + presses[0]);
        });
        // Through a real screen: a right-click on a drawn button must not open its popup,
        // the left click still does (same button the skin popup test presses).
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorSettingsScreen(new TitleScreen())));
        ctx.waitTicks(5);
        try {
            ctx.runOnClient(mc -> {
                Screen s = mc.gui.screen();
                int formX = ((Number) readField(s, "formX")).intValue();
                int formW = ((Number) readField(s, "formW")).intValue();
                int canvasRowY = ((Number) readField(s, "canvasRowY")).intValue();
                int y = canvasRowY + 125 + 7;
                int x = formX + 92 + (formW - 92) / 2;
                for (int button : new int[]{InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOUSE_BUTTON_MIDDLE}) {
                    s.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0)), false);
                    if (readField(s, "popup") != null)
                        throw new AssertionError("a non-left click pressed the skin button");
                }
                s.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                Object popup = readField(s, "popup");
                if (popup == null || !popup.getClass().getSimpleName().equals("ListPopup"))
                    throw new AssertionError("a left click no longer presses the skin button: " + popup);
            });
        } finally {
            ctx.runOnClient(mc -> mc.gui.setScreen(null));
            ctx.waitTicks(3);
        }
    }

    /**
     * A click outside an open popup must not fall through to a button underneath: the screens
     * close a non-modal popup when {@code Ui.click} returns false, and keep it when it returns
     * true. Regression: Ui.click picked the top hit at the click point only, so a click on an
     * underlying button (e.g. inspector Delete while a dropdown is open) fired that button and
     * left the popup open. Clicks inside the popup, a full-screen modal region, no popup at
     * all and the hitless palette-drag ghost overlay behave as before.
     */
    private void clickDoesNotFallThroughOpenPopup(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new PopupBlockProbeScreen()));
        ctx.waitTicks(3);
        // No popup: the underlying region fires as before.
        ctx.runOnClient(mc -> {
            PopupBlockProbeScreen probe = (PopupBlockProbeScreen) mc.gui.screen();
            if (!probe.ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click no longer accepts a click with no popup open");
            if (probe.underlying[0] != 1)
                throw new AssertionError("a click with no popup open did not run the region: " + probe.underlying[0]);
        });
        // Popup open beside the region: a click on the region is refused (the screen then
        // closes the popup), a click inside the popup still runs the popup region.
        ctx.runOnClient(mc -> ((PopupBlockProbeScreen) mc.gui.screen()).popupOpen = true);
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            PopupBlockProbeScreen probe = (PopupBlockProbeScreen) mc.gui.screen();
            if (probe.ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click consumed a click on a button under an open popup");
            if (probe.underlying[0] != 1)
                throw new AssertionError("a click under an open popup fired the button underneath: " + probe.underlying[0]);
            if (!probe.ui.click(new MouseButtonEvent(150, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click no longer accepts a click inside the popup");
            if (probe.popupPresses[0] != 1 || probe.underlying[0] != 1)
                throw new AssertionError("a click inside the popup did not run only the popup region: popup="
                        + probe.popupPresses[0] + ", underlying=" + probe.underlying[0]);
        });
        // A full-screen overlay region (a modal dialog) consumes the click without firing underneath.
        ctx.runOnClient(mc -> ((PopupBlockProbeScreen) mc.gui.screen()).popupFullScreen = true);
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            PopupBlockProbeScreen probe = (PopupBlockProbeScreen) mc.gui.screen();
            if (!probe.ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click refused a click on a full-screen modal region");
            if (probe.underlying[0] != 1)
                throw new AssertionError("a click on a full-screen modal region fired the button underneath: " + probe.underlying[0]);
        });
        // The palette-drag ghost calls overlay() but registers no hits: clicks pass as before.
        ctx.runOnClient(mc -> {
            PopupBlockProbeScreen probe = (PopupBlockProbeScreen) mc.gui.screen();
            probe.popupOpen = false;
            probe.popupFullScreen = false;
            probe.ghostOnly = true;
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            PopupBlockProbeScreen probe = (PopupBlockProbeScreen) mc.gui.screen();
            if (!probe.ui.click(new MouseButtonEvent(20, 15, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))))
                throw new AssertionError("Ui.click refused a click under the hitless ghost overlay");
            if (probe.underlying[0] != 2)
                throw new AssertionError("a click under the hitless ghost overlay did not run the region: " + probe.underlying[0]);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * A clipped locked checkbox shows its full label as a tooltip on hover, like the editable one.
     * Regression: checkboxLocked clipped silently, so long plugin-locked inspector labels (the German
     * {@code mygui.prop.highlight_dirty}) were unreadable at normal sidebar width. A short label and
     * a clipped label away from the mouse set no tooltip, as before. The probe captures the tooltip
     * a drawn frame sets; drawing and hovering in the editor are checked by hand.
     */
    private void lockedCheckboxShowsClippedLabel(ClientGameTestContext ctx) {
        String longLabel = "Hervorheben, solange Eingaben ungespeichert sind";
        ctx.runOnClient(mc -> {
            CheckboxProbeScreen probe = new CheckboxProbeScreen();
            probe.label = Component.literal(longLabel);
            probe.locked = true;
            probe.boxW = 60;
            probe.probeMx = 15;
            probe.probeMy = 15;
            mc.gui.setScreen(probe);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            CheckboxProbeScreen probe = (CheckboxProbeScreen) mc.gui.screen();
            if (mc.font.width(longLabel) <= probe.boxW - 13)
                throw new AssertionError("the long label is not clipped at boxW=" + probe.boxW + ": font=" + mc.font.width(longLabel));
            if (probe.tooltip == null || !longLabel.equals(probe.tooltip.getString()))
                throw new AssertionError("hovering a clipped locked checkbox did not set the full label tooltip: " + probe.tooltip);
        });

        // A short label that fits shows no tooltip.
        ctx.runOnClient(mc -> ((CheckboxProbeScreen) mc.gui.screen()).label = Component.literal("On"));
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((CheckboxProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("a short locked label set a tooltip: " + tip.getString());
        });

        // A clipped label away from the mouse shows no tooltip.
        ctx.runOnClient(mc -> {
            CheckboxProbeScreen probe = (CheckboxProbeScreen) mc.gui.screen();
            probe.label = Component.literal(longLabel);
            probe.probeMx = 500;
            probe.probeMy = 500;
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((CheckboxProbeScreen) mc.gui.screen()).tooltip;
            if (tip != null) throw new AssertionError("an unhovered clipped locked checkbox set a tooltip: " + tip.getString());
        });

        // The editable checkbox sets the same tooltip on the same hover, for parity.
        ctx.runOnClient(mc -> {
            CheckboxProbeScreen probe = (CheckboxProbeScreen) mc.gui.screen();
            probe.locked = false;
            probe.probeMx = 15;
            probe.probeMy = 15;
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            Component tip = ((CheckboxProbeScreen) mc.gui.screen()).tooltip;
            if (tip == null || !longLabel.equals(tip.getString()))
                throw new AssertionError("hovering a clipped editable checkbox did not set the full label tooltip: " + tip);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * Editing the same field on a newly selected element is its own undo step. Regression: selecting
     * the second element through the layers list kept the field-edit run of the first, so one undo
     * took both texts back together.
     */
    @SuppressWarnings("unchecked")
    private void fieldEditsUndoApart(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo";
            g.title = "Undo";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
            first.text = "A";
            Element second = new Element("second", ElementType.LABEL, new Rect(4, 20, 100, 12));
            second.text = "B";
            g.elements.add(first);
            g.elements.add(second);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"A".equals(box.getValue()))
                throw new AssertionError("no text field for the first element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("1");
        });
        ctx.runOnClient(mc -> {
            try {
                EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
                if (!"A1".equals(doc.gui().find("first").orElseThrow().text))
                    throw new AssertionError("editing the first text did not apply: " + doc.gui().find("first").orElseThrow().text);
                Method clickLayer = EditorScreen.class.getDeclaredMethod("clickLayer", Element.class, MouseButtonEvent.class);
                clickLayer.setAccessible(true);
                clickLayer.invoke(mc.gui.screen(), doc.gui().find("second").orElseThrow(),
                        new MouseButtonEvent(0, 0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"B".equals(box.getValue()))
                throw new AssertionError("the layers click did not rebuild the inspector for the second element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("2");
        });
        ctx.takeScreenshot("undo_field_edits");
        ctx.runOnClient(mc -> {
            try {
                Method undo = EditorScreen.class.getDeclaredMethod("undo");
                undo.setAccessible(true);
                undo.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            String first = doc.gui().find("first").orElseThrow().text;
            String second = doc.gui().find("second").orElseThrow().text;
            if (!"A1".equals(first)) throw new AssertionError("one undo took the first edit back too: first=" + first + ", second=" + second);
            if (!"B".equals(second)) throw new AssertionError("one undo did not take the second edit back: first=" + first + ", second=" + second);
        });
        ctx.runOnClient(mc -> {
            try {
                Method redo = EditorScreen.class.getDeclaredMethod("redo");
                redo.setAccessible(true);
                redo.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            String first = doc.gui().find("first").orElseThrow().text;
            String second = doc.gui().find("second").orElseThrow().text;
            if (!"A1".equals(first) || !"B2".equals(second))
                throw new AssertionError("redo did not restore only the second edit: first=" + first + ", second=" + second);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * Ctrl+Z/Y and Ctrl+Shift+Z undo and redo while an inspector field has focus. Regression: the
     * focused-field gate handed every key except Esc, Enter and Ctrl+S to the EditBox, and EditBox
     * has no undo of its own, so the editor shortcuts did nothing while typing although the help
     * lists them unconditionally. The neighbouring field keys keep their field behaviour over that
     * gate: arrows move the cursor instead of the element, Ctrl+A selects the field text instead of
     * all elements, Backspace deletes in the field and Tab does not cycle the element selection.
     */
    @SuppressWarnings("unchecked")
    private void undoRedoWhileFieldFocused(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo_focused";
            g.title = "Undo focused";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
            first.text = "A";
            g.elements.add(first);
            Element second = new Element("second", ElementType.LABEL, new Rect(4, 20, 100, 12));
            second.text = "B";
            g.elements.add(second);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        focusTextField(ctx, "A");
        ctx.runOnClient(mc -> ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text").insertText("1"));
        assertFirstText(ctx, "A1");
        // Ctrl+Z with the field focused undoes the edit, Ctrl+Shift+Z redoes it.
        focusedKey(ctx, "Ctrl+Z", InputConstants.KEY_Z, 'z', InputConstants.MOD_CONTROL);
        assertFirstText(ctx, "A");
        focusTextField(ctx, "A");
        focusedKey(ctx, "Ctrl+Shift+Z", InputConstants.KEY_Z, 'z', InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT);
        assertFirstText(ctx, "A1");
        // Ctrl+Z once more, then Ctrl+Y redoes it.
        focusTextField(ctx, "A1");
        focusedKey(ctx, "Ctrl+Z", InputConstants.KEY_Z, 'z', InputConstants.MOD_CONTROL);
        assertFirstText(ctx, "A");
        focusTextField(ctx, "A");
        focusedKey(ctx, "Ctrl+Y", InputConstants.KEY_Y, 'y', InputConstants.MOD_CONTROL);
        assertFirstText(ctx, "A1");
        ctx.takeScreenshot("undo_redo_focused_field");
        // Arrows move the field cursor, not the element.
        focusTextField(ctx, "A1");
        focusedKey(ctx, "Left", InputConstants.KEY_LEFT, InputConstants.KEYCODE_LEFT, 0);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (box == null || box.getCursorPosition() != 1 || e.rect.x != 4 || !"A1".equals(e.text))
                throw new AssertionError("Left in the field did not just move the cursor: cursor=" + (box == null ? null : box.getCursorPosition()) + ", x=" + e.rect.x + ", text=" + e.text);
        });
        focusedKey(ctx, "Right", InputConstants.KEY_RIGHT, InputConstants.KEYCODE_RIGHT, 0);
        // Ctrl+A selects the field text, not all elements.
        focusedKey(ctx, "Ctrl+A", InputConstants.KEY_A, 'a', InputConstants.MOD_CONTROL);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            if (box == null || !"A1".equals(box.getHighlighted()))
                throw new AssertionError("Ctrl+A in the field did not select the field text: highlighted=" + (box == null ? null : box.getHighlighted()));
            if (doc.selection().size() != 1 || !doc.selection().contains("first"))
                throw new AssertionError("Ctrl+A in the field changed the element selection: " + doc.selection());
        });
        // Backspace deletes in the field, not the selected element.
        focusedKey(ctx, "Right", InputConstants.KEY_RIGHT, InputConstants.KEYCODE_RIGHT, 0);
        focusedKey(ctx, "Backspace", InputConstants.KEY_BACKSPACE, InputConstants.KEYCODE_BACKSPACE, 0);
        assertFirstText(ctx, "A");
        // Tab stays with the field and does not cycle the element selection.
        focusedKey(ctx, "Tab", InputConstants.KEY_TAB, 9, 0);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            if (doc.selection().size() != 1 || !doc.selection().contains("first"))
                throw new AssertionError("Tab in the field cycled the element selection: " + doc.selection());
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** Focuses the text field of the selected label and checks the value it shows. */
    @SuppressWarnings("unchecked")
    private void focusTextField(ClientGameTestContext ctx, String expected) {
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !expected.equals(box.getValue()))
                throw new AssertionError("no text field showing \"" + expected + "\": " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
        });
    }

    /** Sends one key event through the screen and demands a focused EditBox at that moment. */
    private void focusedKey(ClientGameTestContext ctx, String what, int scancode, int keycode, int modifiers) {
        ctx.runOnClient(mc -> {
            if (!(mc.gui.screen().getFocused() instanceof EditBox box && box.isFocused()))
                throw new AssertionError(what + " was pressed without a focused field: " + mc.gui.screen().getFocused());
            mc.gui.screen().keyPressed(new KeyEvent(scancode, keycode, modifiers));
        });
        ctx.waitTicks(5);
    }

    private void assertFirstText(ClientGameTestContext ctx, String expected) {
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            String text = doc.gui().find("first").orElseThrow().text;
            if (!expected.equals(text))
                throw new AssertionError("expected the first text at \"" + expected + "\" but was \"" + text + "\"");
        });
    }

    /**
     * An invalid value in a fresh number field leaves no undo step of its own. Regression: the checkpoint
     * from the first keystroke stayed on the stack although nothing had changed, so the next undo visibly
     * did nothing. An invalid value followed by a valid one in the same field is still undone in a single
     * step back to the value before the field was edited. The color field goes through the same edit path.
     * The animation duration field checks its range before writing, too; an out-of-range value there
     * must leave the model untouched instead of storing it and only then turning the field red.
     */
    @SuppressWarnings("unchecked")
    private void invalidFieldEditLeavesNoUndoStep(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo_invalid";
            g.title = "Undo invalid";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
            first.text = "A";
            g.elements.add(first);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        // The previous real edit, which a later invalid-only edit must not push out of reach.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"A".equals(box.getValue()))
                throw new AssertionError("no text field for the element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("1");
        });
        // Fresh number field: "-" does not parse, "9" then applies.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"4".equals(box.getValue()))
                throw new AssertionError("no x field with the starting value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("-");
            box.setValue("9");
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 9 || !"A1".equals(e.text))
                throw new AssertionError("the valid value after the invalid one did not apply: x=" + e.rect.x + ", text=" + e.text);
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 4 || !"A1".equals(e.text))
                throw new AssertionError("one undo did not just restore the x value from before the edit: x=" + e.rect.x + ", text=" + e.text);
        });
        ctx.waitTicks(5);
        // Fresh number field again, this time with an invalid value only.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null) throw new AssertionError("no x field after the undo");
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("-");
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 4) throw new AssertionError("the invalid value changed the document: x=" + e.rect.x);
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!"A".equals(e.text))
                throw new AssertionError("undo after an invalid-only edit did not undo the previous edit: text=" + e.text);
        });
        // Same invariant for a ranged number field (animation duration): an out-of-range value
        // leaves the model untouched, and a following valid value undoes in one step.
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo_invalid_anim";
            g.title = "Undo invalid anim";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
            first.text = "A";
            first.anim = new Anim();
            first.anim.preset = "fade";
            first.anim.duration = 500;
            g.elements.add(first);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
                Field collapsed = EditorScreen.class.getDeclaredField("COLLAPSED");
                collapsed.setAccessible(true);
                ((java.util.Set<String>) collapsed.get(null)).remove("extra");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"A".equals(box.getValue()))
                throw new AssertionError("no text field for the anim element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("1");
        });
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.anim.duration");
            if (box == null || !"500".equals(box.getValue()))
                throw new AssertionError("no duration field with the starting value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("20000");
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!Integer.valueOf(500).equals(e.anim.duration))
                throw new AssertionError("the out-of-range duration changed the document: duration=" + e.anim.duration);
        });
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.anim.duration");
            if (box == null) throw new AssertionError("no duration field for the valid value");
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("750");
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!Integer.valueOf(750).equals(e.anim.duration) || !"A1".equals(e.text))
                throw new AssertionError("the valid duration after the invalid one did not apply: duration=" + e.anim.duration + ", text=" + e.text);
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!Integer.valueOf(500).equals(e.anim.duration) || !"A1".equals(e.text))
                throw new AssertionError("one undo did not just restore the duration from before the edit: duration=" + e.anim.duration + ", text=" + e.text);
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.anim.duration");
            if (box == null) throw new AssertionError("no duration field after the undo");
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("20000");
        });
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!Integer.valueOf(500).equals(e.anim.duration))
                throw new AssertionError("the invalid-only duration changed the document: duration=" + e.anim.duration);
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (!"A".equals(e.text))
                throw new AssertionError("undo after an invalid-only duration edit did not undo the previous edit: text=" + e.text);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * An arrow-key nudge that moves nothing (element at the canvas edge) leaves no undo step of its
     * own. Regression: the nudge checkpoint stayed on the stack although nothing had changed, so the
     * next undo visibly did nothing and the redo branch was already discarded. The next press inside
     * the 800 ms grouping window checkpoints again, so a moving nudge right after a dead one is still
     * undone on its own; a burst that moves keeps exactly one undo step.
     */
    @SuppressWarnings("unchecked")
    private void edgeNudgeLeavesNoUndoStep(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo_nudge";
            g.title = "Undo nudge";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(0, 4, 100, 12));
            first.text = "A";
            g.elements.add(first);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        // Two real edits: the text edit is the previous edit a dead nudge must not push out of
        // reach, and undoing the x edit opens the redo branch the dead nudge must not discard.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"A".equals(box.getValue()))
                throw new AssertionError("no text field for the element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("1");
        });
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"0".equals(box.getValue()))
                throw new AssertionError("no x field with the starting value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("9");
        });
        undoEditor(ctx);
        // Arrow keys go to the canvas, not to a focused field.
        ctx.runOnClient(mc -> {
            mc.gui.screen().setFocused(null);
            for (EditBox box : ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).values()) box.setFocused(false);
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 0 || !"A1".equals(e.text) || !doc.canRedo())
                throw new AssertionError("the undo did not open the expected redo branch: x=" + e.rect.x + ", text=" + e.text + ", canRedo=" + doc.canRedo());
        });
        // At the left edge a Left nudge moves nothing.
        key(ctx, InputConstants.KEY_LEFT, InputConstants.KEY_LEFT, 0);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 0) throw new AssertionError("the edge nudge moved the element: x=" + e.rect.x);
            if (!doc.canRedo()) throw new AssertionError("the dead nudge discarded the redo branch");
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 0 || !"A".equals(e.text))
                throw new AssertionError("undo after a dead nudge did not undo the previous edit: x=" + e.rect.x + ", text=" + e.text);
        });
        redoEditor(ctx);
        redoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 9 || !"A1".equals(e.text))
                throw new AssertionError("redo did not restore both edits after the dead nudge: x=" + e.rect.x + ", text=" + e.text);
        });
        // Back to the edge with the x edit undone; a dead Left and two moving Rights in one burst:
        // the first Right checkpoints again (the dead press ended the nudge run) and the burst as a
        // whole is one undo step, so one undo takes only the Rights back, not the text edit with it.
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            mc.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_LEFT, InputConstants.KEY_LEFT, 0));
            mc.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, InputConstants.KEY_RIGHT, 0));
            mc.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, InputConstants.KEY_RIGHT, 0));
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 2 || !"A1".equals(e.text))
                throw new AssertionError("the moving nudges after the dead one did not apply: x=" + e.rect.x + ", text=" + e.text);
        });
        ctx.takeScreenshot("undo_edge_nudge");
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            if (e.rect.x != 0 || !"A1".equals(e.text))
                throw new AssertionError("one undo did not just take the moving burst back: x=" + e.rect.x + ", text=" + e.text);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * Dragging a stack member purely along the stack axis springs back on release and leaves no undo
     * step of its own. Regression: mouseReleased dropped the drag-start checkpoint before revalidate
     * ran StackLayout, so at drop-check time the dragged rect still differed from the checkpoint and
     * the checkpoint was kept although the document was unchanged again after the snap-back: one undo
     * visibly did nothing, and the redo branch saved at checkpoint time was already discarded. A
     * diagonal drag keeps its perpendicular component and is exactly one undo step.
     */
    @SuppressWarnings("unchecked")
    private void stackDragAlongAxisLeavesNoUndoStep(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_undo_stackdrag";
            g.title = "Undo stack drag";
            g.size = new GuiDefinition.Size(220, 150);
            Element box = new Element("box", ElementType.PANEL, new Rect(10, 10, 120, 80));
            box.stack = new Element.StackConfig();
            Element first = new Element("first", ElementType.LABEL, new Rect(10, 10, 100, 12));
            first.text = "A";
            first.stackIn = "box";
            Element second = new Element("second", ElementType.LABEL, new Rect(10, 22, 100, 12));
            second.text = "B";
            second.stackIn = "box";
            g.elements.add(box);
            g.elements.add(first);
            g.elements.add(second);
            doc.load(g);
            doc.select("second", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
                // Grid 1, so the drag offsets below reach the element unrounded.
                Field grid = EditorScreen.class.getDeclaredField("gridIndex");
                grid.setAccessible(true);
                grid.setInt(mc.gui.screen(), 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        // Two real edits: the text edit is the previous edit a dead drag must not push out of
        // reach, and undoing the x edit opens the redo branch the dead drag must not discard.
        // The x edit moves the member across the column axis, so the stack leaves it alone.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null || !"B".equals(box.getValue()))
                throw new AssertionError("no text field for the second element: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.moveCursorToEnd(false);
            box.insertText("1");
        });
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"10".equals(box.getValue()))
                throw new AssertionError("no x field with the starting value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("20");
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            mc.gui.screen().setFocused(null);
            for (EditBox box : ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).values()) box.setFocused(false);
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.x != 10 || e.rect.y != 22 || !"B1".equals(e.text) || !doc.canRedo())
                throw new AssertionError("the undo did not open the expected redo branch: x=" + e.rect.x + ", y=" + e.rect.y + ", text=" + e.text + ", canRedo=" + doc.canRedo());
        });
        // Purely along the column axis: the member follows the drag, then springs back to y=22.
        dragSecondMember(ctx, 0, 15);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.y != 22 || e.rect.x != 10)
                throw new AssertionError("the member did not spring back to its stack position: x=" + e.rect.x + ", y=" + e.rect.y);
            if (!doc.canRedo()) throw new AssertionError("the dead drag discarded the redo branch");
        });
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.x != 10 || e.rect.y != 22 || !"B".equals(e.text))
                throw new AssertionError("undo after a dead drag did not undo the previous edit: x=" + e.rect.x + ", y=" + e.rect.y + ", text=" + e.text);
        });
        redoEditor(ctx);
        redoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.x != 20 || e.rect.y != 22 || !"B1".equals(e.text))
                throw new AssertionError("redo did not restore both edits after the dead drag: x=" + e.rect.x + ", y=" + e.rect.y + ", text=" + e.text);
        });
        // Diagonal: the y part springs back, the x part persists, and the drag is one undo step.
        dragSecondMember(ctx, 13, 14);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.y != 22 || e.rect.x <= 20)
                throw new AssertionError("the diagonal drag did not keep its perpendicular part: x=" + e.rect.x + ", y=" + e.rect.y);
        });
        ctx.takeScreenshot("undo_stack_drag");
        undoEditor(ctx);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("second").orElseThrow();
            if (e.rect.x != 20 || e.rect.y != 22 || !"B1".equals(e.text))
                throw new AssertionError("one undo did not just take the diagonal drag back: x=" + e.rect.x + ", y=" + e.rect.y + ", text=" + e.text);
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** Drags the selected stack member "second" by the given GUI-space offset, mouse down to up. */
    private void dragSecondMember(ClientGameTestContext ctx, int dxGui, int dyGui) {
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                EditorState doc = (EditorState) read(screen, "doc");
                Element member = doc.gui().find("second").orElseThrow();
                Method toScreenX = EditorScreen.class.getDeclaredMethod("toScreenX", double.class);
                Method toScreenY = EditorScreen.class.getDeclaredMethod("toScreenY", double.class);
                toScreenX.setAccessible(true);
                toScreenY.setAccessible(true);
                int startX = (Integer) toScreenX.invoke(screen, (double) (member.rect.x + member.rect.w / 2));
                int startY = (Integer) toScreenY.invoke(screen, (double) (member.rect.y + member.rect.h / 2));
                int targetX = (Integer) toScreenX.invoke(screen, (double) (member.rect.x + member.rect.w / 2 + dxGui));
                int targetY = (Integer) toScreenY.invoke(screen, (double) (member.rect.y + member.rect.h / 2 + dyGui));
                Rect origin = new Rect(member.rect.x, member.rect.y, member.rect.w, member.rect.h);
                screen.mouseClicked(new MouseButtonEvent(startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                screen.mouseDragged(new MouseButtonEvent(targetX, targetY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), 0, 0);
                // The drag must really have moved the member, or the release checks prove nothing.
                Rect dragged = member.rect;
                if (dragged.x == origin.x && dragged.y == origin.y)
                    throw new AssertionError("the drag did not move the member: x=" + dragged.x + ", y=" + dragged.y);
                screen.mouseReleased(new MouseButtonEvent(targetX, targetY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /**
     * Invalid inspector text survives a widget rebuild. Regression: a resize, and returning from the
     * preview, the settings or the converter, recreate every EditBox from the model, and text that
     * never reached the model (a lone "-" in a number field) vanished with its red marking while the
     * user was mid-correction. The same field on another selection, and after undo, shows the model.
     */
    @SuppressWarnings("unchecked")
    private void invalidFieldEditSurvivesRebuild(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_invalid_rebuild";
            g.title = "Invalid rebuild";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
            first.text = "A";
            Element second = new Element("second", ElementType.LABEL, new Rect(20, 20, 100, 12));
            second.text = "B";
            g.elements.add(first);
            g.elements.add(second);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"4".equals(box.getValue()))
                throw new AssertionError("no x field with the starting value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("-");
            if (textColor(box) != Theme.ERROR)
                throw new AssertionError("the invalid value was not marked red: " + Integer.toHexString(textColor(box)));
        });
        // The resize and return-from-another-screen path: repositionElements marks the widgets dirty.
        ctx.runOnClient(mc -> {
            try {
                Method reposition = EditorScreen.class.getDeclaredMethod("repositionElements");
                reposition.setAccessible(true);
                reposition.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"-".equals(box.getValue()))
                throw new AssertionError("the invalid value did not survive the rebuild: " + (box == null ? null : box.getValue()));
            if (textColor(box) != Theme.ERROR)
                throw new AssertionError("the invalid value lost its red marking on rebuild: " + Integer.toHexString(textColor(box)));
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            if (doc.gui().find("first").orElseThrow().rect.x != 4)
                throw new AssertionError("the rebuild wrote the invalid value into the document");
            // Still editable after the rebuild: a valid value applies and clears the marking.
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("9");
            if (doc.gui().find("first").orElseThrow().rect.x != 9)
                throw new AssertionError("the valid value after the rebuild did not apply");
            if (textColor(box) == Theme.ERROR)
                throw new AssertionError("the valid value stayed marked red");
        });
        // Same field, another selection: the model value shows, also when the first element comes back.
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            box.setValue("-");
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            doc.select("second", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"20".equals(box.getValue()) || textColor(box) == Theme.ERROR)
                throw new AssertionError("the selection change did not replace the invalid value: " + (box == null ? null : box.getValue()));
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (box == null || !"9".equals(box.getValue()))
                throw new AssertionError("returning to the element revived the invalid value: " + (box == null ? null : box.getValue()));
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.setValue("-");
        });
        // Undo replaces the field from the model; the invalid text does not come back.
        undoEditor(ctx);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            Element e = doc.gui().find("first").orElseThrow();
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.x");
            if (e.rect.x != 4 || box == null || !"4".equals(box.getValue()))
                throw new AssertionError("undo did not replace the field from the model: x=" + e.rect.x
                        + ", field=" + (box == null ? null : box.getValue()));
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * Holding Space pans the canvas, but the held state must not survive leaving the editor.
     * Regression: spaceHeld was cleared only in keyReleased, and after a screen switch (preview,
     * settings, versions, GUI list) the release goes to the other screen while the return path
     * (repositionElements) resets nothing, so every left-click on the canvas started a PAN drag
     * instead of selecting or moving elements until Space was pressed and released again. Inside
     * the editor, held Space still pans.
     */
    @SuppressWarnings("unchecked")
    private void spacePanDoesNotSurviveLeavingTheEditor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_space_pan";
            g.title = "Space pan";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(20, 20, 100, 12));
            first.text = "A";
            Element second = new Element("second", ElementType.LABEL, new Rect(20, 60, 100, 12));
            second.text = "B";
            g.elements.add(first);
            g.elements.add(second);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
                // Grid 1, so the drag below reaches the element unrounded.
                Field grid = EditorScreen.class.getDeclaredField("gridIndex");
                grid.setAccessible(true);
                grid.setInt(mc.gui.screen(), 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        // Inside the editor, held Space still pans: a left-drag moves the view, not the element,
        // and the release inside the editor clears the state again.
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                screen.setFocused(null);
                for (EditBox box : ((Map<String, EditBox>) read(screen, "fields")).values()) box.setFocused(false);
                EditorState doc = (EditorState) read(screen, "doc");
                Element first = doc.gui().find("first").orElseThrow();
                Method toScreenX = EditorScreen.class.getDeclaredMethod("toScreenX", double.class);
                Method toScreenY = EditorScreen.class.getDeclaredMethod("toScreenY", double.class);
                toScreenX.setAccessible(true);
                toScreenY.setAccessible(true);
                int startX = (Integer) toScreenX.invoke(screen, (double) (first.rect.x + first.rect.w / 2));
                int startY = (Integer) toScreenY.invoke(screen, (double) (first.rect.y + first.rect.h / 2));
                int panBeforeX = ((Number) read(screen, "panX")).intValue();
                int panBeforeY = ((Number) read(screen, "panY")).intValue();
                screen.keyPressed(new KeyEvent(InputConstants.KEY_SPACE, InputConstants.KEY_SPACE, 0));
                if (!((Boolean) read(screen, "spaceHeld")))
                    throw new AssertionError("Space keyPressed did not hold the pan state");
                screen.mouseClicked(new MouseButtonEvent(startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                if (!"PAN".equals(String.valueOf(read(screen, "drag"))))
                    throw new AssertionError("a held-Space click did not start a PAN drag: " + read(screen, "drag"));
                screen.mouseDragged(new MouseButtonEvent(startX + 15, startY + 10, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), 0, 0);
                int panAfterX = ((Number) read(screen, "panX")).intValue();
                int panAfterY = ((Number) read(screen, "panY")).intValue();
                screen.mouseReleased(new MouseButtonEvent(startX + 15, startY + 10, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
                screen.keyReleased(new KeyEvent(InputConstants.KEY_SPACE, InputConstants.KEY_SPACE, 0));
                if (panAfterX == panBeforeX && panAfterY == panBeforeY)
                    throw new AssertionError("a held-Space drag did not pan the canvas");
                if (((Boolean) read(screen, "spaceHeld")))
                    throw new AssertionError("the Space release inside the editor did not clear the pan state");
                if (!doc.selection().contains("first"))
                    throw new AssertionError("the held-Space drag changed the selection");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        // Hold Space again, leave to the settings with Space still down, release it there and return.
        ctx.runOnClient(mc -> {
            EditorScreen screen = (EditorScreen) mc.gui.screen();
            screen.setFocused(null);
            for (EditBox box : ((Map<String, EditBox>) read(screen, "fields")).values()) box.setFocused(false);
            screen.keyPressed(new KeyEvent(InputConstants.KEY_SPACE, InputConstants.KEY_SPACE, 0));
            if (!((Boolean) read(screen, "spaceHeld")))
                throw new AssertionError("Space keyPressed did not hold the pan state before leaving");
            mc.gui.setScreen(new EditorSettingsScreen(screen));
            // The release is delivered to the settings screen, never back to the editor.
            mc.gui.screen().keyReleased(new KeyEvent(InputConstants.KEY_SPACE, InputConstants.KEY_SPACE, 0));
            mc.gui.screen().onClose();
        });
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen, 200);
        ctx.waitTicks(5);
        // Back in the editor a canvas click selects and drags the element again instead of panning.
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                if (((Boolean) read(screen, "spaceHeld")))
                    throw new AssertionError("spaceHeld survived leaving the editor while Space was held");
                EditorState doc = (EditorState) read(screen, "doc");
                doc.select(null, false);
                Element second = doc.gui().find("second").orElseThrow();
                Rect origin = new Rect(second.rect.x, second.rect.y, second.rect.w, second.rect.h);
                Method toScreenX = EditorScreen.class.getDeclaredMethod("toScreenX", double.class);
                Method toScreenY = EditorScreen.class.getDeclaredMethod("toScreenY", double.class);
                toScreenX.setAccessible(true);
                toScreenY.setAccessible(true);
                int startX = (Integer) toScreenX.invoke(screen, (double) (second.rect.x + second.rect.w / 2));
                int startY = (Integer) toScreenY.invoke(screen, (double) (second.rect.y + second.rect.h / 2));
                int targetX = (Integer) toScreenX.invoke(screen, (double) (second.rect.x + second.rect.w / 2 + 13));
                int targetY = startY;
                int panBeforeX = ((Number) read(screen, "panX")).intValue();
                int panBeforeY = ((Number) read(screen, "panY")).intValue();
                screen.mouseClicked(new MouseButtonEvent(startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                if (!doc.selection().contains("second"))
                    throw new AssertionError("a canvas click after returning did not select the element: " + doc.selection());
                if (!"MOVE".equals(String.valueOf(read(screen, "drag"))))
                    throw new AssertionError("a canvas click after returning started " + read(screen, "drag") + " instead of MOVE");
                screen.mouseDragged(new MouseButtonEvent(targetX, targetY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), 0, 0);
                if (second.rect.x == origin.x && second.rect.y == origin.y)
                    throw new AssertionError("the drag after returning did not move the element: x=" + second.rect.x + ", y=" + second.rect.y);
                screen.mouseReleased(new MouseButtonEvent(targetX, targetY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
                int panAfterX = ((Number) read(screen, "panX")).intValue();
                int panAfterY = ((Number) read(screen, "panY")).intValue();
                if (panAfterX != panBeforeX || panAfterY != panBeforeY)
                    throw new AssertionError("selecting and dragging after returning panned the canvas instead");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /**
     * A draft still waiting on the banner survives leaving the editor. Regression: the periodic
     * autosave already refused to overwrite a pending draft, but removed() on a screen switch
     * (preview, settings, converter) wrote the current document over the draft file anyway, so
     * a crash in the other screen lost the only copy of the pending draft. Restoring the draft
     * clears the pending state, and writes go through again from then on.
     */
    private void pendingDraftSurvivesLeavingTheEditor(ClientGameTestContext ctx) {
        String id = "e2e_draftkeep";
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                EditorState doc = (EditorState) read(screen, "doc");
                Path draftsDir = mc.gameDirectory.toPath().resolve("mygui-drafts");
                Path draftFile = draftsDir.resolve(id + ".json");
                Files.deleteIfExists(draftFile);
                GuiDefinition base = new GuiDefinition();
                base.id = id;
                base.title = "Base";
                base.size = new GuiDefinition.Size(220, 150);
                Element first = new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12));
                first.text = "A";
                base.elements.add(first);
                doc.load(base);
                GuiDefinition pending = GuiCodec.copy(base);
                pending.title = "Pending draft";
                new DraftStore(draftsDir).write(pending);
                String pendingJson = Files.readString(draftFile);
                if (!pendingJson.contains("Pending draft"))
                    throw new AssertionError("the pending draft was not written: " + pendingJson);
                Field draft = EditorScreen.class.getDeclaredField("draft");
                draft.setAccessible(true);
                draft.set(screen, pending);
                // New edits on top of the document the banner is still asking about.
                doc.gui().title = "New edits";
                if (!doc.isDirty()) throw new AssertionError("the new edits did not dirty the document");
                // Leaving to the settings runs removed(): the pending draft file must not change,
                // or a crash in the settings would lose the only copy of it.
                mc.gui.setScreen(new EditorSettingsScreen(screen));
                if (!pendingJson.equals(Files.readString(draftFile)))
                    throw new AssertionError("leaving the editor overwrote the pending draft: " + Files.readString(draftFile));
                if (draft.get(screen) == null)
                    throw new AssertionError("leaving the editor dropped the pending draft");
                mc.gui.screen().onClose();
            } catch (java.io.IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen, 200);
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                Path draftsDir = mc.gameDirectory.toPath().resolve("mygui-drafts");
                GuiDefinition base = new GuiDefinition();
                base.id = id;
                base.title = "Base";
                base.size = new GuiDefinition.Size(220, 150);
                GuiDefinition offered = new DraftStore(draftsDir).read(id, base);
                if (offered == null || !"Pending draft".equals(offered.title))
                    throw new AssertionError("the pending draft is not offered again: " + offered);
                // After a restore the pending state is gone, so the next write goes through again.
                EditorState doc = (EditorState) read(screen, "doc");
                GuiDefinition pending = (GuiDefinition) read(screen, "draft");
                if (pending == null) throw new AssertionError("the pending draft vanished before the restore");
                doc.restoreDraft(pending);
                Field draft = EditorScreen.class.getDeclaredField("draft");
                draft.setAccessible(true);
                draft.set(screen, null);
                doc.gui().title = "Restored edits";
                screen.removed();
                String written = Files.readString(draftsDir.resolve(id + ".json"));
                if (!written.contains("Restored edits"))
                    throw new AssertionError("after a restore, leaving did not write the draft again: " + written);
            } catch (java.io.IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
        // The test's own draft file goes away again; leaving wrote it one last time above.
        ctx.runOnClient(mc -> {
            try {
                Files.deleteIfExists(mc.gameDirectory.toPath().resolve("mygui-drafts").resolve(id + ".json"));
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    /**
     * A Shift+marquee drag follows the final rectangle. Regression: the keep set was rebuilt
     * from the current selection on every drag event, so with Shift it already held the elements
     * an earlier event had added and the selection only grew; shrinking the rectangle off an
     * element left it selected instead of returning to the pre-drag selection plus the final hit.
     */
    private void shiftMarqueeFollowsFinalRectangle(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_shift_marquee";
            g.title = "Shift marquee";
            g.size = new GuiDefinition.Size(220, 150);
            Element first = new Element("first", ElementType.LABEL, new Rect(20, 20, 100, 12));
            first.text = "A";
            Element second = new Element("second", ElementType.LABEL, new Rect(20, 60, 100, 12));
            second.text = "B";
            g.elements.add(first);
            g.elements.add(second);
            doc.load(g);
            doc.select("first", false);
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            try {
                EditorScreen screen = (EditorScreen) mc.gui.screen();
                EditorState doc = (EditorState) read(screen, "doc");
                Method toScreenX = EditorScreen.class.getDeclaredMethod("toScreenX", double.class);
                Method toScreenY = EditorScreen.class.getDeclaredMethod("toScreenY", double.class);
                toScreenX.setAccessible(true);
                toScreenY.setAccessible(true);
                // Empty canvas between the two elements; both drag targets stay clear of their edges.
                int startX = (Integer) toScreenX.invoke(screen, 10.0);
                int startY = (Integer) toScreenY.invoke(screen, 45.0);
                int overX = (Integer) toScreenX.invoke(screen, 130.0);
                int overY = (Integer) toScreenY.invoke(screen, 85.0);
                int offY = (Integer) toScreenY.invoke(screen, 52.0);
                MouseButtonInfo shiftLeft = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT);
                screen.mouseClicked(new MouseButtonEvent(startX, startY, shiftLeft), false);
                if (!"MARQUEE".equals(String.valueOf(read(screen, "drag"))))
                    throw new AssertionError("a Shift click on empty canvas started " + read(screen, "drag") + " instead of MARQUEE");
                if (!doc.selection().contains("first") || doc.selection().contains("second"))
                    throw new AssertionError("the Shift click changed the pre-drag selection: " + doc.selection());
                // First drag event: the rectangle covers "second", so Shift adds it to the kept "first".
                screen.mouseDragged(new MouseButtonEvent(overX, overY, shiftLeft), 0, 0);
                if (!doc.selection().contains("first") || !doc.selection().contains("second"))
                    throw new AssertionError("the Shift drag over the second element did not select it: " + doc.selection());
                // Shrinking the rectangle off "second" must drop it again and keep only the pre-drag selection.
                screen.mouseDragged(new MouseButtonEvent(overX, offY, shiftLeft), 0, 0);
                if (doc.selection().size() != 1 || !doc.selection().contains("first"))
                    throw new AssertionError("shrinking the Shift marquee off the second element kept it selected: " + doc.selection());
                screen.mouseReleased(new MouseButtonEvent(overX, offY, shiftLeft));
                if (doc.selection().size() != 1 || !doc.selection().contains("first"))
                    throw new AssertionError("the selection changed on release: " + doc.selection());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.takeScreenshot("shift_marquee_shrunk");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    private static int textColor(EditBox box) {
        try {
            Field color = EditBox.class.getDeclaredField("textColor");
            color.setAccessible(true);
            return color.getInt(box);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void undoEditor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Method undo = EditorScreen.class.getDeclaredMethod("undo");
                undo.setAccessible(true);
                undo.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void redoEditor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Method redo = EditorScreen.class.getDeclaredMethod("redo");
                redo.setAccessible(true);
                redo.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /**
     * A personal key whose file cannot be written keeps the old key in memory. Regression: {@code save()} and
     * {@code useServer()} changed the in-memory rows before the write, so a refused write still fired the new
     * key for the rest of the session and the next good write stored it. The {@code .tmp} path as a directory
     * is the blocked write; reading the file back is what a restart would load.
     */
    private void menuKeyKeepsOldKeyWhenWriteFails(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> MenuKeyClient.synced(), 200);
        ctx.runOnClient(mc -> {
            String ref = "builtin:editor";
            try {
                Field idField = MenuKeyClient.class.getDeclaredField("serverId");
                idField.setAccessible(true);
                String serverId = (String) idField.get(null);
                if (!MenuKeyFile.validServerId(serverId)) throw new AssertionError("no server id for the key file: " + serverId);
                Path dir = FabricLoader.getInstance().getConfigDir().resolve("mygui-keys");
                Path tmp = dir.resolve(serverId + ".json.tmp");
                MenuKey.Chord oldKey = MenuKey.parse("h").chord();
                MenuKey.Chord newKey = MenuKey.parse("j").chord();
                if (oldKey == null || newKey == null) throw new AssertionError("no chord for the test keys");
                // A leftover blocker from an interrupted run must not fail the baseline.
                deleteTree(tmp);
                Files.createDirectories(dir);
                boolean hadOriginal = menuKeyOverrides().containsKey(ref);
                MenuKey.Chord original = menuKeyOverrides().get(ref);
                try {
                    if (!MenuKeyClient.save(ref, oldKey))
                        throw new AssertionError("the baseline key save was refused, is the key file broken? " + MenuKeyFile.read(MenuKeyFile.file(dir, serverId)));
                    if (!oldKey.equals(menuKeyOverrides().get(ref)) || !oldKey.equals(persistedKey(dir, serverId, ref)))
                        throw new AssertionError("the baseline key is not in memory and file alike");

                    Files.createDirectories(tmp);
                    if (MenuKeyClient.save(ref, newKey)) throw new AssertionError("a save with a blocked write reported success");
                    if (!oldKey.equals(menuKeyOverrides().get(ref)))
                        throw new AssertionError("a failed save changed the key in memory to " + menuKeyOverrides().get(ref));
                    if (!oldKey.equals(persistedKey(dir, serverId, ref))) throw new AssertionError("a failed save changed the key file");
                    if (MenuKeyClient.useServer(ref)) throw new AssertionError("a drop with a blocked write reported success");
                    if (!MenuKeyClient.hasRow(ref) || !oldKey.equals(menuKeyOverrides().get(ref)))
                        throw new AssertionError("a failed drop changed the key in memory");

                    deleteTree(tmp);
                    if (!MenuKeyClient.save(ref, newKey)) throw new AssertionError("the retry after unblocking was refused");
                    if (!newKey.equals(menuKeyOverrides().get(ref)) || !newKey.equals(persistedKey(dir, serverId, ref)))
                        throw new AssertionError("the retried save is not in memory and file alike");

                    Files.createDirectories(tmp);
                    if (MenuKeyClient.useServer(ref)) throw new AssertionError("a drop with a blocked write reported success");
                    if (!newKey.equals(menuKeyOverrides().get(ref)) || !newKey.equals(persistedKey(dir, serverId, ref)))
                        throw new AssertionError("a failed drop changed the key in memory or file");

                    deleteTree(tmp);
                    if (!MenuKeyClient.useServer(ref)) throw new AssertionError("the retried drop after unblocking was refused");
                    if (MenuKeyClient.hasRow(ref) || menuKeyOverrides().containsKey(ref) || persistedKey(dir, serverId, ref) != null)
                        throw new AssertionError("the retried drop left the key in memory or file");
                } finally {
                    try {
                        deleteTree(tmp);
                        if (hadOriginal) MenuKeyClient.save(ref, original);
                        else MenuKeyClient.useServer(ref);
                    } catch (IOException | RuntimeException e) {
                        // The next run clears a leftover blocker before its baseline.
                    }
                }
            } catch (IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
    }

    /**
     * Editor settings whose temp file cannot be written keep the old settings file. Regression:
     * {@code save()} wrote {@code mygui-editor.json} in place, so a crash mid-write left truncated
     * JSON and the next start fell back to the defaults. The {@code .tmp} path as a directory is
     * the blocked write; reading the file back is what a restart would load.
     */
    private void editorSettingsKeepOldFileWhenWriteFails(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            int originalScale = EditorLook.settings().scale;
            try {
                Path target = FabricLoader.getInstance().getConfigDir().resolve("mygui-editor.json");
                Path tmp = FabricLoader.getInstance().getConfigDir().resolve("mygui-editor.json.tmp");
                // A leftover blocker from an interrupted run must not fail the baseline.
                deleteTree(tmp);
                Files.createDirectories(target.getParent());
                int baseline = originalScale == 1 ? 2 : 1;
                int blocked = baseline == 3 ? 4 : 3;
                try {
                    EditorLook.settings().scale = baseline;
                    EditorLook.save();
                    if (EditorSettings.parse(Files.readString(target, StandardCharsets.UTF_8)).scale != baseline)
                        throw new AssertionError("the baseline settings are not in the file");
                    String intact = Files.readString(target, StandardCharsets.UTF_8);

                    Files.createDirectories(tmp);
                    EditorLook.settings().scale = blocked;
                    EditorLook.save();
                    if (!intact.equals(Files.readString(target, StandardCharsets.UTF_8)))
                        throw new AssertionError("a failed save changed mygui-editor.json");
                    if (EditorSettings.parse(Files.readString(target, StandardCharsets.UTF_8)).scale != baseline)
                        throw new AssertionError("a failed save changed the settings in the file");

                    deleteTree(tmp);
                    EditorLook.save();
                    if (EditorSettings.parse(Files.readString(target, StandardCharsets.UTF_8)).scale != blocked)
                        throw new AssertionError("the retried save after unblocking was not persisted");
                } finally {
                    try {
                        deleteTree(tmp);
                        EditorLook.settings().scale = originalScale;
                        EditorLook.save();
                    } catch (IOException | RuntimeException e) {
                        // The next run clears a leftover blocker before its baseline.
                    }
                }
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
    }

    /**
     * The GUI-skin popup in the editor settings takes the wheel and the arrow keys, and Enter picks.
     * Regression: the settings screen forwarded only Escape to its popup and had no scroll handling,
     * so Down/Enter/wheel did nothing and the skins below the first ten rows were unreachable.
     * The baseline skin is the server default (the first row), so one Down lands on "flat".
     */
    private void settingsSkinPopupUsesKeyboardAndWheel(ClientGameTestContext ctx) {
        String original = ctx.computeOnClient(mc -> EditorLook.settings().guiSkin);
        try {
            ctx.runOnClient(mc -> {
                EditorLook.settings().guiSkin = null;
                EditorLook.save();
                mc.gui.setScreen(new EditorSettingsScreen(new TitleScreen()));
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                Screen s = mc.gui.screen();
                int formX = ((Number) readField(s, "formX")).intValue();
                int formW = ((Number) readField(s, "formW")).intValue();
                int canvasRowY = ((Number) readField(s, "canvasRowY")).intValue();
                // The skin row sits 125px below the canvas row: canvas row, four segment rows, two checkboxes.
                int y = canvasRowY + 125 + 7;
                int x = formX + 92 + (formW - 92) / 2;
                s.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
                Object popup = readField(s, "popup");
                if (popup == null || !popup.getClass().getSimpleName().equals("ListPopup"))
                    throw new AssertionError("the skin button opened no ListPopup: " + popup);
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("settings_skin_popup");
            ctx.runOnClient(mc -> {
                Screen s = mc.gui.screen();
                s.mouseScrolled(s.width / 2.0, 100, 0, -1);
                int scroll = ((Number) readField(readField(s, "popup"), "scroll")).intValue();
                if (scroll != 1) throw new AssertionError("the wheel did not scroll the skin list: scroll=" + scroll);
            });
            ctx.runOnClient(mc -> {
                Screen s = mc.gui.screen();
                s.keyPressed(new KeyEvent(InputConstants.KEY_DOWN, InputConstants.KEY_DOWN, 0));
                s.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 13, 0));
            });
            ctx.waitTicks(3);
            String picked = ctx.computeOnClient(mc -> EditorLook.settings().guiSkin);
            if (!Skins.FLAT.equals(picked))
                throw new AssertionError("Down+Enter in the skin popup did not change guiSkin: " + picked);
            Object popup = ctx.computeOnClient(mc -> readField(mc.gui.screen(), "popup"));
            if (popup != null) throw new AssertionError("the skin popup stayed open after Enter: " + popup);
        } finally {
            ctx.runOnClient(mc -> {
                EditorLook.settings().guiSkin = original;
                EditorLook.save();
                mc.gui.setScreen(null);
            });
            ctx.waitTicks(3);
        }
    }

    /**
     * The toast slide follows the "reduce motion" setting: loading a settings file with it on
     * sets {@code Toasts.reducedMotion}, and toggling it at runtime (the settings checkbox goes
     * through {@code applyTheme}) moves the flag both ways. Regression: nothing ever assigned
     * the flag, so toasts kept sliding 12px over 150ms despite the setting being on.
     */
    private void toastSlideFollowsReduceMotionSetting(ClientGameTestContext ctx) {
        boolean original = ctx.computeOnClient(mc -> EditorLook.settings().reduceMotion);
        try {
            ctx.runOnClient(mc -> {
                EditorLook.settings().reduceMotion = true;
                EditorLook.save();
                // Simulate the startup state, then load: the flag must follow the file.
                Toasts.reducedMotion = false;
                EditorLook.load();
                if (!EditorLook.settings().reduceMotion)
                    throw new AssertionError("loading did not restore reduceMotion=true");
                if (!Toasts.reducedMotion)
                    throw new AssertionError("loading reduceMotion=true did not stop the toast slide");
                // Runtime toggle, as the settings checkbox does it: mutate, save, apply the theme.
                EditorLook.settings().reduceMotion = false;
                EditorLook.save();
                EditorLook.applyTheme();
                if (Toasts.reducedMotion)
                    throw new AssertionError("turning reduceMotion off did not bring the toast slide back");
                EditorLook.settings().reduceMotion = true;
                EditorLook.save();
                EditorLook.applyTheme();
                if (!Toasts.reducedMotion)
                    throw new AssertionError("turning reduceMotion on at runtime did not stop the toast slide");
            });
            ctx.waitTicks(3);
        } finally {
            ctx.runOnClient(mc -> {
                EditorLook.settings().reduceMotion = original;
                EditorLook.save();
                EditorLook.applyTheme();
            });
            ctx.waitTicks(3);
        }
    }

    /**
     * A GUI export whose temp file cannot be written keeps the previous export. Regression:
     * {@code exportGui()} wrote {@code mygui-exports/<id>.json} in place, so a crash or power
     * loss mid-write truncated the last good export. The {@code .json.tmp} path as a directory
     * is the blocked write; without the temp-file detour the second export would succeed and
     * overwrite the first file, failing the intact check below.
     */
    private void guiExportKeepsOldFileWhenTempBlocked(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(new EditorScreen(GUI)));
        ctx.waitFor(mc -> mc.gui.screen() instanceof EditorScreen && read(mc.gui.screen(), "doc") != null, 200);
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            GuiDefinition g = new GuiDefinition();
            g.id = "e2e_export";
            g.title = "Export one";
            g.size = new GuiDefinition.Size(220, 150);
            g.elements.add(new Element("first", ElementType.LABEL, new Rect(4, 4, 100, 12)));
            doc.load(g);
            Method export;
            try {
                export = EditorScreen.class.getDeclaredMethod("exportGui");
                export.setAccessible(true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            Path dir = mc.gameDirectory.toPath().resolve("mygui-exports");
            Path file = dir.resolve("e2e_export.json");
            Path tmp = dir.resolve("e2e_export.json.tmp");
            try {
                // A leftover blocker or export from an interrupted run must not fail the baseline.
                deleteTree(tmp);
                Files.deleteIfExists(file);
                Files.createDirectories(dir);
                export.invoke(mc.gui.screen());
                if (!Files.exists(file)) throw new AssertionError("the baseline export did not create the file");
                String intact = Files.readString(file, StandardCharsets.UTF_8);
                if (!intact.contains("Export one")) throw new AssertionError("the baseline export is not in the file");

                doc.gui().title = "Export two";
                Files.createDirectories(tmp);
                export.invoke(mc.gui.screen());
                if (!intact.equals(Files.readString(file, StandardCharsets.UTF_8)))
                    throw new AssertionError("a failed export changed mygui-exports/e2e_export.json");

                deleteTree(tmp);
                export.invoke(mc.gui.screen());
                String replaced = Files.readString(file, StandardCharsets.UTF_8);
                if (intact.equals(replaced) || !replaced.contains("Export two"))
                    throw new AssertionError("the retried export after unblocking did not replace the file");
            } catch (IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            } finally {
                try {
                    deleteTree(tmp);
                    Files.deleteIfExists(file);
                } catch (IOException | RuntimeException e) {
                    // The next run clears a leftover blocker and export before its baseline.
                }
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, MenuKey.Chord> menuKeyOverrides() {
        try {
            Field field = MenuKeyClient.class.getDeclaredField("overrides");
            field.setAccessible(true);
            return (Map<String, MenuKey.Chord>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static MenuKey.Chord persistedKey(Path dir, String serverId, String ref) {
        return MenuKeyFile.read(MenuKeyFile.file(dir, serverId)).overrides().get(ref);
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    /** Typing a brace in a text field offers values, the field keeps the keys, and Enter takes the first one. */
    @SuppressWarnings("unchecked")
    private void valueSuggestFollowsTyping(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            EditorState doc = (EditorState) read(mc.gui.screen(), "doc");
            doc.add(ElementType.LABEL, 20, 20, "");
            try {
                Field dirty = EditorScreen.class.getDeclaredField("inspectorDirty");
                dirty.setAccessible(true);
                dirty.setBoolean(mc.gui.screen(), true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            EditBox box = ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text");
            if (box == null) throw new AssertionError("no text field for a selected label");
            mc.gui.screen().setFocused(box);
            box.setFocused(true);
            box.insertText("{onl");
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("value_suggest");
        if (field(ctx, "valueSuggest") == null) throw new AssertionError("typing a brace offered no values");
        key(ctx, InputConstants.KEY_RETURN, 13, 0);
        String text = ctx.computeOnClient(mc -> ((Map<String, EditBox>) read(mc.gui.screen(), "fields")).get("el.text").getValue());
        if (!"{online}".equals(text)) throw new AssertionError("Enter left the text at " + text);
        if (field(ctx, "valueSuggest") != null) throw new AssertionError("the list stayed open after choosing");
    }

    /** The event the window delivers: scancode, layout keycode, modifiers. TestInput can't set the keycode. */
    private void key(ClientGameTestContext ctx, int scancode, int keycode, int modifiers) {
        ctx.runOnClient(mc -> mc.gui.screen().keyPressed(new KeyEvent(scancode, keycode, modifiers)));
        ctx.waitTicks(3);
    }

    private void assertPopup(ClientGameTestContext ctx, String name) {
        Object popup = field(ctx, "popup");
        if (popup == null || !popup.getClass().getSimpleName().equals(name)) throw new AssertionError("Expected " + name + ", got " + popup);
    }

    private static String popupTitle(Screen screen) {
        Object popup = read(screen, "popup");
        return popup == null ? null : ((Component) readField(popup, "title")).getString();
    }

    private void waitForPopupTitle(ClientGameTestContext ctx, String key) {
        ctx.waitFor(mc -> key.equals(popupKey(mc.gui.screen())), 200);
    }

    private static String popupKey(Screen screen) {
        Object popup = read(screen, "popup");
        if (popup == null) return "";
        String title = ((Component) readField(popup, "title")).getString();
        for (String key : new String[]{"mygui.editor.save.console_title", "mygui.editor.conflict.title"})
            if (Tr.c(key).getString().equals(title)) return key;
        return "";
    }

    private void assertPopupTitle(ClientGameTestContext ctx, String key) {
        String expected = ctx.computeOnClient(mc -> Tr.c(key).getString());
        String title = ctx.computeOnClient(mc -> popupTitle(mc.gui.screen()));
        if (!expected.equals(title)) throw new AssertionError("Expected popup " + key + " (" + expected + "), got " + title);
    }

    private void assertPendingForce(ClientGameTestContext ctx, boolean expected) {
        boolean actual = field(ctx, "pendingForce");
        if (actual != expected) throw new AssertionError("pendingForce=" + actual + ", expected " + expected);
    }

    private void saveInEditor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Method save = EditorScreen.class.getDeclaredMethod("save");
                save.setAccessible(true);
                save.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(5);
    }

    @SuppressWarnings("unchecked")
    private <T> T field(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> (T) read(mc.gui.screen(), name));
    }

    private static Object read(Screen screen, String name) {
        try {
            var f = EditorScreen.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(screen);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void lookSurvivesPreview(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            EditorLook.settings().preset = "nether";
            EditorLook.settings().scale = 3;
            EditorLook.save();
            mc.gui.setScreen(new EditorScreen(GUI));
        });
        ctx.waitTicks(60);
        ctx.takeScreenshot("editor_before_preview");
        int[] before = ctx.computeOnClient(mc -> new int[]{Theme.SURFACE, mc.getWindow().getGuiScale()});
        ctx.runOnClient(mc -> {
            try {
                Method preview = EditorScreen.class.getDeclaredMethod("preview");
                preview.setAccessible(true);
                preview.invoke(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(30);
        ctx.takeScreenshot("fade_preview");
        ctx.runOnClient(mc -> mc.gui.screen().onClose());
        ctx.waitTicks(10);
        ctx.takeScreenshot("editor_after_preview");
        int[] after = ctx.computeOnClient(mc -> new int[]{Theme.SURFACE, mc.getWindow().getGuiScale()});
        if (before[0] != after[0] || before[1] != after[1])
            throw new AssertionError("Editor look changed after preview: surface " + Integer.toHexString(before[0]) + " -> " + Integer.toHexString(after[0]) + ", scale " + before[1] + " -> " + after[1]);
    }

    /**
     * The look screen's "use server" button must fit its whole label in DE and EN.
     * Regression: it was a fixed 86px in both the beside and stacked layouts, so
     * Ui.button clipped "Server-Design verwenden" (and barely held "Use server
     * design"), and because the button carries a tip the tooltip showed the tip
     * instead of the full label. The drawn hit of the last frame is measured
     * against the font width of the current label at every width; both language
     * literals are measured through the same buttonWidth helper the drawn button
     * uses, since the test client runs in one language.
     */
    private void lookUseServerButtonFitsItsLabel(ClientGameTestContext ctx) {
        for (int width : new int[] {320, 341, 480, 640}) {
            for (boolean creator : new boolean[] {true, false}) {
                int w = width;
                boolean isCreator = creator;
                ctx.runOnClient(mc -> {
                    try {
                        LookScreen screen = new LookScreen(null, null);
                        JsonObject row = new JsonObject();
                        row.addProperty("id", "e2e_look");
                        row.addProperty("title", "Look row");
                        row.addProperty("skin", Skins.FLAT);
                        row.addProperty("skinFrom", "personal");
                        @SuppressWarnings("unchecked")
                        List<JsonObject> lookRows = (List<JsonObject>) readField(screen, "rows");
                        lookRows.add(row);
                        Field creatorField = LookScreen.class.getDeclaredField("creator");
                        creatorField.setAccessible(true);
                        creatorField.setBoolean(screen, isCreator);
                        // Rows are preset, so init sends no look.list the server could answer over them.
                        mc.gui.setScreen(screen);
                        screen.width = w;
                        screen.height = 300;
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> {
                    try {
                        Screen current = mc.gui.screen();
                        if (!(current instanceof LookScreen screen))
                            throw new AssertionError("look screen not open at width=" + w + " creator=" + isCreator + ": " + current);
                        Object ui = readField(screen, "ui");
                        @SuppressWarnings("unchecked")
                        List<Object> hits = (List<Object>) readField(ui, "hits");
                        int expected = isCreator ? 7 : 3;
                        if (hits.size() != expected)
                            throw new AssertionError("unexpected look hits at width=" + w + " creator=" + isCreator + ": " + hits.size() + " in " + hits);
                        // Hit order: back, for-me, use-server, then the creator buttons and the group-create button.
                        Object useServer = hits.get(2);
                        int x = ((Number) readField(useServer, "x")).intValue();
                        int y = ((Number) readField(useServer, "y")).intValue();
                        int drawnW = ((Number) readField(useServer, "w")).intValue();
                        int drawnH = ((Number) readField(useServer, "h")).intValue();
                        Component label = Tr.c("mygui.look.use_server");
                        int need = mc.font.width(label) + 12;
                        if (drawnW < need)
                            throw new AssertionError("use-server button clips its label at width=" + w + " creator=" + isCreator
                                    + ": drawn=" + drawnW + " need=" + need + " label=" + label.getString());
                        Method useServerWidth = LookScreen.class.getDeclaredMethod("useServerWidth");
                        useServerWidth.setAccessible(true);
                        if (drawnW != (Integer) useServerWidth.invoke(screen))
                            throw new AssertionError("drawn use-server button is not sized to its label at width=" + w + " creator=" + isCreator + ": drawn=" + drawnW);
                        Method buttonWidth = LookScreen.class.getDeclaredMethod("buttonWidth", Component.class);
                        buttonWidth.setAccessible(true);
                        for (String literal : new String[] {"Server-Design verwenden", "Use server design"}) {
                            int sized = (Integer) buttonWidth.invoke(screen, Component.literal(literal));
                            if (sized != mc.font.width(literal) + 12)
                                throw new AssertionError("buttonWidth does not fit '" + literal + "': sized=" + sized + " font=" + mc.font.width(literal));
                        }
                        if (x < 8 || x + drawnW > w - 8)
                            throw new AssertionError("use-server button off screen at width=" + w + " creator=" + isCreator + ": x=" + x + " w=" + drawnW);
                        for (int i = 0; i < hits.size(); i++) {
                            for (int j = i + 1; j < hits.size(); j++) {
                                int ax = ((Number) readField(hits.get(i), "x")).intValue(), ay = ((Number) readField(hits.get(i), "y")).intValue();
                                int aw = ((Number) readField(hits.get(i), "w")).intValue(), ah = ((Number) readField(hits.get(i), "h")).intValue();
                                int bx = ((Number) readField(hits.get(j), "x")).intValue(), by = ((Number) readField(hits.get(j), "y")).intValue();
                                int bw = ((Number) readField(hits.get(j), "w")).intValue(), bh = ((Number) readField(hits.get(j), "h")).intValue();
                                if (ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah)
                                    throw new AssertionError("look buttons overlap at width=" + w + " creator=" + isCreator
                                            + ": hit " + i + " (" + ax + "," + ay + "," + aw + "," + ah + ") and hit " + j + " (" + bx + "," + by + "," + bw + "," + bh + ")");
                            }
                        }
                        int contentHeight = ((Number) readField(screen, "contentHeight")).intValue();
                        // The list starts at y=42 without a focus GUI; the reserved height must cover the button.
                        if (y + drawnH > 42 + contentHeight)
                            throw new AssertionError("use-server button past the reserved row at width=" + w + " creator=" + isCreator
                                    + ": bottom=" + (y + drawnH) + " reserved=" + (42 + contentHeight));
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                ctx.waitTicks(1);
            }
        }
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /**
     * The look screen's "set for everyone" and "set group" buttons must fit their
     * whole labels in DE and EN, in the beside row, the stacked rows and the pack
     * header. Regression: they were fixed at 86px (90px in the pack header) and
     * 76px, so Ui.button clipped English "Set for everyone" and German
     * "Gruppe setzen" below the text width, and the row "for all" button showed
     * its tip instead of the full label on hover. The drawn hits of the last
     * frame are measured against the font width of the current labels; both
     * language literals are measured through the same buttonWidth helper the
     * drawn buttons use, since the test client runs in one language.
     */
    private void lookForAllAndGroupButtonsFitTheirLabels(ClientGameTestContext ctx) {
        for (int width : new int[] {320, 341, 480, 640}) {
            int w = width;
            ctx.runOnClient(mc -> {
                try {
                    LookScreen screen = new LookScreen(null, null);
                    JsonObject row = new JsonObject();
                    row.addProperty("id", "e2e_look");
                    row.addProperty("title", "Look row");
                    row.addProperty("skin", Skins.FLAT);
                    row.addProperty("skinFrom", "personal");
                    row.addProperty("provider", "e2e_pack");
                    @SuppressWarnings("unchecked")
                    List<JsonObject> lookRows = (List<JsonObject>) readField(screen, "rows");
                    lookRows.add(row);
                    Field creatorField = LookScreen.class.getDeclaredField("creator");
                    creatorField.setAccessible(true);
                    creatorField.setBoolean(screen, true);
                    // Rows are preset, so init sends no look.list the server could answer over them.
                    mc.gui.setScreen(screen);
                    screen.width = w;
                    screen.height = 300;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                try {
                    Screen current = mc.gui.screen();
                    if (!(current instanceof LookScreen screen))
                        throw new AssertionError("look screen not open at width=" + w + ": " + current);
                    Object ui = readField(screen, "ui");
                    @SuppressWarnings("unchecked")
                    List<Object> hits = (List<Object>) readField(ui, "hits");
                    // Hit order: back, row for-me/use-server/for-all/alias/group, pack for-me/for-all, group-create.
                    if (hits.size() != 9)
                        throw new AssertionError("unexpected look hits at width=" + w + ": " + hits.size() + " in " + hits);
                    Method buttonWidth = LookScreen.class.getDeclaredMethod("buttonWidth", Component.class);
                    buttonWidth.setAccessible(true);
                    Object rowForAll = hits.get(3);
                    Object rowGroup = hits.get(5);
                    Object packForMe = hits.get(6);
                    Object packForAll = hits.get(7);
                    assertSizedToLabel(mc, screen, rowForAll, "forAllWidth", "mygui.look.for_all", 86,
                            new String[] {"Für alle setzen", "Set for everyone"}, w, buttonWidth);
                    assertSizedToLabel(mc, screen, rowGroup, "groupWidth", "mygui.look.group.add", 76,
                            new String[] {"Gruppe setzen", "Set group"}, w, buttonWidth);
                    assertSizedToLabel(mc, screen, packForAll, "packForAllWidth", "mygui.look.for_all", 90,
                            new String[] {"Für alle setzen", "Set for everyone"}, w, buttonWidth);
                    assertSizedToLabel(mc, screen, packForMe, "packForMeWidth", "mygui.look.for_me", 90,
                            new String[] {"Für mich setzen", "Set for me"}, w, buttonWidth);
                    int forMeX = ((Number) readField(hits.get(1), "x")).intValue();
                    int groupRight = ((Number) readField(rowGroup, "x")).intValue()
                            + ((Number) readField(rowGroup, "w")).intValue();
                    if (w == 640 && (forMeX < 220 || groupRight != w - 8))
                        throw new AssertionError("beside row does not end at the right margin at width=" + w
                                + ": x=" + forMeX + " groupRight=" + groupRight);
                    for (int i = 0; i < hits.size(); i++) {
                        int ax = ((Number) readField(hits.get(i), "x")).intValue();
                        int aw = ((Number) readField(hits.get(i), "w")).intValue();
                        if (ax < 8 || ax + aw > w - 8)
                            throw new AssertionError("look button off screen at width=" + w + ": hit " + i + " x=" + ax + " w=" + aw);
                        for (int j = i + 1; j < hits.size(); j++) {
                            int ay = ((Number) readField(hits.get(i), "y")).intValue();
                            int ah = ((Number) readField(hits.get(i), "h")).intValue();
                            int bx = ((Number) readField(hits.get(j), "x")).intValue();
                            int by = ((Number) readField(hits.get(j), "y")).intValue();
                            int bw = ((Number) readField(hits.get(j), "w")).intValue();
                            int bh = ((Number) readField(hits.get(j), "h")).intValue();
                            if (ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah)
                                throw new AssertionError("look buttons overlap at width=" + w
                                        + ": hit " + i + " (" + ax + "," + ay + "," + aw + "," + ah + ") and hit " + j + " (" + bx + "," + by + "," + bw + "," + bh + ")");
                        }
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    /** The drawn hit must be sized by the named helper, fit the current label, and fit both language literals through buttonWidth. */
    private void assertSizedToLabel(net.minecraft.client.Minecraft mc, LookScreen screen, Object hit, String helper,
            String key, int classic, String[] literals, int w, Method buttonWidth) throws ReflectiveOperationException {
        int drawnW = ((Number) readField(hit, "w")).intValue();
        Method sized = LookScreen.class.getDeclaredMethod(helper);
        sized.setAccessible(true);
        if (drawnW != (Integer) sized.invoke(screen))
            throw new AssertionError(helper + " button is not sized to its label at width=" + w + ": drawn=" + drawnW);
        Component label = Tr.c(key);
        int need = mc.font.width(label) + 12;
        if (drawnW < need)
            throw new AssertionError(helper + " button clips its label at width=" + w
                    + ": drawn=" + drawnW + " need=" + need + " label=" + label.getString());
        for (String literal : literals) {
            int fit = Math.max(classic, (Integer) buttonWidth.invoke(screen, Component.literal(literal)));
            if (fit < mc.font.width(literal) + 12)
                throw new AssertionError(helper + " does not fit '" + literal + "': sized=" + fit + " font=" + mc.font.width(literal));
        }
    }

    /**
     * The player GUI's design button must fit its whole label in DE and EN.
     * Regression: it was a fixed 66px, so Ui.button clipped "Design wählen" and
     * "Choose design" at 60px, and because the button carries a tip the tooltip
     * showed the tip instead of the full label. The drawn hit of the last frame
     * is measured against the font width of the current label; both language
     * literals are measured through the same designButtonWidth helper the drawn
     * button uses, since the test client runs in one language. The hit test
     * (overDesignButton) must cover exactly the drawn rectangle.
     */
    private void playerDesignButtonFitsItsLabel(ClientGameTestContext ctx) {
        GuiDefinition g = new GuiDefinition();
        g.id = "e2e_design_button";
        g.size = new GuiDefinition.Size(200, 120);
        g.elements.add(new Element("panel", ElementType.PANEL, new Rect(4, 4, 60, 40)));
        for (int width : new int[] {320, 640}) {
            int w = width;
            ctx.runOnClient(mc -> {
                PlayerGuiScreen screen = new PlayerGuiScreen(g, new JsonObject(), true);
                mc.gui.setScreen(screen);
                screen.width = w;
                screen.height = 300;
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                try {
                    if (!(mc.gui.screen() instanceof PlayerGuiScreen screen))
                        throw new AssertionError("player GUI not open at width=" + w + ": " + mc.gui.screen());
                    @SuppressWarnings("unchecked")
                    List<Object> hits = (List<Object>) readField(readField(screen, "ui"), "hits");
                    if (hits.size() != 1)
                        throw new AssertionError("unexpected player GUI hits at width=" + w + ": " + hits.size() + " in " + hits);
                    Object hit = hits.get(0);
                    int x = ((Number) readField(hit, "x")).intValue();
                    int y = ((Number) readField(hit, "y")).intValue();
                    int drawnW = ((Number) readField(hit, "w")).intValue();
                    int drawnH = ((Number) readField(hit, "h")).intValue();
                    Method designButtonWidth = PlayerGuiScreen.class.getDeclaredMethod("designButtonWidth", Component.class);
                    designButtonWidth.setAccessible(true);
                    Method designButtonWidthNow = PlayerGuiScreen.class.getDeclaredMethod("designButtonWidth");
                    designButtonWidthNow.setAccessible(true);
                    if (drawnW != (Integer) designButtonWidthNow.invoke(screen))
                        throw new AssertionError("drawn design button is not sized to its label at width=" + w + ": drawn=" + drawnW);
                    Component label = Tr.c("mygui.look.design");
                    int need = mc.font.width(label) + 12;
                    if (drawnW < need)
                        throw new AssertionError("design button clips its label at width=" + w
                                + ": drawn=" + drawnW + " need=" + need + " label=" + label.getString());
                    for (String literal : new String[] {"Design wählen", "Choose design"}) {
                        int sized = (Integer) designButtonWidth.invoke(screen, Component.literal(literal));
                        if (sized != mc.font.width(literal) + 12)
                            throw new AssertionError("designButtonWidth does not fit '" + literal + "': sized=" + sized + " font=" + mc.font.width(literal));
                    }
                    if (x + drawnW != w - 8 || y != 4 || drawnH != 14)
                        throw new AssertionError("design button not in the top-right corner at width=" + w + ": x=" + x + " y=" + y + " w=" + drawnW + " h=" + drawnH);
                    Method over = PlayerGuiScreen.class.getDeclaredMethod("overDesignButton", double.class, double.class);
                    over.setAccessible(true);
                    if (!(Boolean) over.invoke(screen, (double) x, (double) y)
                            || !(Boolean) over.invoke(screen, (double) (x + drawnW - 1), (double) (y + drawnH - 1))
                            || (Boolean) over.invoke(screen, (double) (x - 1), (double) y)
                            || (Boolean) over.invoke(screen, (double) (x + drawnW), (double) y)
                            || (Boolean) over.invoke(screen, (double) x, (double) (y - 1))
                            || (Boolean) over.invoke(screen, (double) x, (double) (y + drawnH)))
                        throw new AssertionError("overDesignButton does not match the drawn design button at width=" + w + ": x=" + x + " y=" + y + " w=" + drawnW + " h=" + drawnH);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(3);
    }

    private static GuiDefinition gui() {
        GuiDefinition g = new GuiDefinition();
        g.id = GUI;
        g.title = "E2E";
        g.size = new GuiDefinition.Size(220, 150);
        g.elements.add(fade(new Element("panel", ElementType.PANEL, new Rect(4, 4, 100, 40)), "fade"));
        Element label = fade(new Element("label", ElementType.LABEL, new Rect(110, 4, 100, 10)), "fade");
        label.text = "Fade label";
        g.elements.add(label);
        Element button = fade(new Element("button", ElementType.BUTTON, new Rect(110, 20, 100, 20)), "fade");
        button.text = "Fade button";
        button.action = new Action(ActionType.CLOSE, null);
        g.elements.add(button);
        Element item = fade(new Element("item", ElementType.ITEM, new Rect(4, 50, 32, 32)), "scale");
        item.item = "minecraft:diamond";
        g.elements.add(item);
        Element slide = fade(new Element("slide", ElementType.BUTTON, new Rect(110, 50, 100, 20)), "slide_up");
        slide.text = "Slide";
        g.elements.add(slide);
        g.elements.add(new Element("scroll", ElementType.SCROLL, new Rect(4, 90, 100, 50)));
        Element child = new Element("child", ElementType.LABEL, new Rect(8, 94, 80, 10));
        child.text = "Scroll child";
        child.parent = "scroll";
        g.elements.add(child);
        return g;
    }

    private static Element fade(Element e, String preset) {
        e.anim = new Anim();
        e.anim.preset = preset;
        e.anim.duration = 2000;
        return e;
    }
}
