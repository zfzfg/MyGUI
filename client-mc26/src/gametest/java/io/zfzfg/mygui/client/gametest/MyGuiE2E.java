package io.zfzfg.mygui.client.gametest;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.EditorState;
import io.zfzfg.mygui.client.render.TextureLoader;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.screen.EditorScreen;
import io.zfzfg.mygui.client.screen.PlayerGuiScreen;
import io.zfzfg.mygui.client.ui.EditorLook;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Scripted run against the server from test-env: upload, player view, appear effects, editor look after a preview. */
public class MyGuiE2E implements FabricClientGameTest {
    private static final String GUI = "e2e_all";

    @Override
    public void runTest(ClientGameTestContext ctx) {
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
        fadingImage(ctx);
        lookSurvivesPreview(ctx);
        shortcuts(ctx);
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
        ctx.runOnClient(mc -> {
            EditorState.class.cast(read(mc.gui.screen(), "doc")).markSaved();
            mc.gui.setScreen(null);
        });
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
