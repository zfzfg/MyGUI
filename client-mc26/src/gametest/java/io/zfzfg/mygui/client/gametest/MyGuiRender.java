package io.zfzfg.mygui.client.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.client.screen.PlayerGuiScreen;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.GuiFragments;
import io.zfzfg.mygui.common.PreviewView;
import io.zfzfg.mygui.common.model.GuiDefinition;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/**
 * Takes a picture of a GUI file with the real painter, for {@code .\test-env\run.ps1 render}. Does nothing in other runs.
 * A fragment the file includes is read from {@code <name>.json} next to it.
 */
public class MyGuiRender implements FabricClientGameTest {
    static final String FILE = "mygui.render.file";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String file = System.getProperty(FILE);
        if (file == null) return;
        GuiDefinition gui = preview(Path.of(file), System.getProperty("mygui.render.values"));
        // Items only have their components inside a world, drawing one on the title screen crashes the game
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            ctx.runOnClient(mc -> mc.gui.setScreen(new PlayerGuiScreen(gui, new JsonObject(), false, new TitleScreen())));
            ctx.waitTicks(20);
            Path shot = ctx.takeScreenshot("render");
            Path out = Path.of(System.getProperty("mygui.render.out"));
            Files.createDirectories(out.getParent());
            Files.copy(shot, out, StandardCopyOption.REPLACE_EXISTING);
            ctx.runOnClient(mc -> mc.gui.setScreen(null));
        } catch (IOException e) {
            throw new AssertionError("Could not store the picture", e);
        }
    }

    /**
     * The run inherits --quickPlayMultiplayer, and usually no server answers. Its error screen would replace the picture,
     * and every game test has to end on the title screen. A server that does answer is left again.
     */
    static void leaveQuickPlay(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> mc.gui.screen() instanceof DisconnectedScreen || mc.player != null, 1200);
        ctx.runOnClient(mc -> {
            if (mc.player != null) mc.disconnect(new TitleScreen(), false);
            else mc.gui.setScreen(new TitleScreen());
        });
        ctx.waitTicks(5);
    }

    private static GuiDefinition preview(Path file, String valuesFile) {
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, String> fragments = new HashMap<>();
            if (JsonParser.parseString(raw).getAsJsonObject().get("include") instanceof com.google.gson.JsonArray includes) {
                for (JsonElement include : includes) {
                    String name = include.getAsJsonObject().get("fragment").getAsString();
                    fragments.put(name, Files.readString(file.resolveSibling(name + ".json"), StandardCharsets.UTF_8));
                }
            }
            Map<String, String> values = new HashMap<>();
            if (valuesFile != null) {
                JsonObject all = JsonParser.parseString(Files.readString(Path.of(valuesFile), StandardCharsets.UTF_8)).getAsJsonObject();
                for (var entry : all.entrySet()) values.put(entry.getKey(), entry.getValue().getAsString());
            }
            return PreviewView.sample(GuiCodec.fromJson(GuiFragments.resolve(raw, fragments)), values);
        } catch (IOException | GuiCodec.CodecException | GuiFragments.Problem e) {
            throw new AssertionError("Could not read " + file + ": " + e.getMessage(), e);
        }
    }
}
