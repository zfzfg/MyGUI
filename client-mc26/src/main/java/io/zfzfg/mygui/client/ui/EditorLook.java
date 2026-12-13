package io.zfzfg.mygui.client.ui;

import com.google.gson.GsonBuilder;
import io.zfzfg.mygui.client.MyGuiClient;
import io.zfzfg.mygui.client.core.EditorSettings;
import io.zfzfg.mygui.client.core.Theme;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Applies the editor settings while editor screens are open and undoes them afterwards, so the
 * player view always looks the same. Uses the window's integer GUI scale, which keeps text sharp
 * and mouse coordinates correct without any conversion.
 */
public final class EditorLook {
    /** Marks a screen that shows the editor's colours and scale. */
    public interface Styled {}

    /** Marks the settings screen, which shows the editor's colours at the game's scale. */
    public interface SettingsScreen {}

    /** Smallest GUI size at which the toolbar still fits. */
    private static final int MIN_W = 640, MIN_H = 360;

    private static EditorSettings settings = new EditorSettings();
    private static boolean themed;

    private EditorLook() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("mygui-editor.json");
    }

    public static void load() {
        try {
            if (Files.exists(file())) settings = EditorSettings.parse(Files.readString(file()));
        } catch (IOException e) {
            MyGuiClient.LOG.warn("Could not read editor settings", e);
        }
        syncToastMotion();
    }

    public static void save() {
        try {
            Path target = file();
            Path tmp = target.resolveSibling("mygui-editor.json.tmp");
            Files.createDirectories(target.getParent());
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(settings.toJson()), StandardCharsets.UTF_8);
            try {
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
        } catch (IOException e) {
            MyGuiClient.LOG.warn("Could not save editor settings", e);
        }
    }

    public static EditorSettings settings() {
        return settings;
    }

    public static void reset() {
        settings = new EditorSettings();
        save();
        syncToastMotion();
    }

    /** Toasts keep their own flag because they also render outside editor screens, where no theme is applied. */
    private static void syncToastMotion() {
        Toasts.reducedMotion = settings.reduceMotion;
    }

    /** The largest scale at which the editor still fits into the window. */
    public static int maxScale() {
        var window = Minecraft.getInstance().getWindow();
        return Math.clamp(Math.min(window.getWidth() / MIN_W, window.getHeight() / MIN_H), 1, EditorSettings.MAX_SCALE);
    }

    /** Call first in init() of a {@link Styled} screen: init() already received sizes for the old scale. */
    public static void enter(Screen screen) {
        applyTheme();
        setScale(screen, settings.scale == EditorSettings.SCALE_GAME ? gameScale() : Math.min(settings.scale, maxScale()));
    }

    /** For the settings screen: live colours, but the scale stays put so controls don't jump under the mouse. */
    public static void enterSettings(Screen screen) {
        applyTheme();
        setScale(screen, gameScale());
    }

    public static void applyTheme() {
        Theme.apply(settings);
        themed = true;
        syncToastMotion();
    }

    /** Call first in init() of a screen that shows a GUI the way players see it. */
    public static void leave(Screen screen) {
        clearTheme();
        setScale(screen, gameScale());
    }

    /** Safety net for every other way out of the editor (closing it, screens of other mods). */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.gui.screen();
        if (screen instanceof Styled || screen instanceof SettingsScreen) return;
        clearTheme();
        var window = mc.getWindow();
        if (window.getGuiScale() != gameScale()) {
            window.setGuiScale(gameScale());
            if (screen != null) screen.resize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
        }
    }

    private static void clearTheme() {
        if (themed) Theme.reset();
        themed = false;
    }

    private static int gameScale() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
    }

    private static void setScale(Screen screen, int scale) {
        var window = Minecraft.getInstance().getWindow();
        if (window.getGuiScale() != scale) window.setGuiScale(scale);
        screen.width = window.getGuiScaledWidth();
        screen.height = window.getGuiScaledHeight();
    }
}
