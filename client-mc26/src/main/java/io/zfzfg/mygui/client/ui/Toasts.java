package io.zfzfg.mygui.client.ui;

import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Kurze Meldungen unten in der Mitte. Gleiten 150 ms mit ease-out ein, verschwinden ohne Animation
 * (schnelles Ende, langsamer Anfang wäre umgekehrt falsch). Mit „Bewegung reduzieren“ nur Einblenden.
 */
public final class Toasts {
    public enum Level { INFO, SUCCESS, ERROR }

    private record Toast(Component text, Level level, long start) {}

    private static final List<Toast> TOASTS = new ArrayList<>();
    /** Kept in sync with the "reduce motion" setting by {@code EditorLook} on load and on every theme apply. */
    public static boolean reducedMotion = false;

    private Toasts() {}

    public static void show(Component text, Level level) {
        TOASTS.removeIf(t -> t.text.getString().equals(text.getString()));
        TOASTS.add(new Toast(text, level, System.currentTimeMillis()));
        if (TOASTS.size() > 3) TOASTS.remove(0);
    }

    public static void info(Component text) {
        show(text, Level.INFO);
    }

    public static void success(Component text) {
        show(text, Level.SUCCESS);
    }

    public static void error(Component text) {
        show(text, Level.ERROR);
    }

    public static void render(GuiGraphicsExtractor g) {
        long now = System.currentTimeMillis();
        // A backwards clock step would keep the elapsed time negative; expire such toasts at once.
        TOASTS.removeIf(t -> now < t.start || now - t.start > Theme.TOAST_SHOW_MS + (t.level == Level.ERROR ? 2500 : 0));
        if (TOASTS.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        g.nextStratum();
        int y = g.guiHeight() - 8;
        for (int i = TOASTS.size() - 1; i >= 0; i--) {
            Toast t = TOASTS.get(i);
            float p = Theme.easeOut((now - t.start) / (float) Theme.TOAST_IN_MS);
            var lines = font.split(t.text, 260);
            int w = 0;
            for (var l : lines) w = Math.max(w, font.width(l));
            int h = lines.size() * 10 + 8;
            int offset = reducedMotion ? 0 : Math.round((1 - p) * 12);
            int alpha = Math.round(p * 255);
            int x = (g.guiWidth() - w) / 2 - 8;
            int top = y - h + offset;
            int accent = switch (t.level) {
                case SUCCESS -> Theme.ACCENT;
                case ERROR -> Theme.ERROR;
                default -> Theme.LINE_STRONG;
            };
            g.fill(x, top, x + w + 16, top + h, withAlpha(Theme.TOAST_BG, alpha));
            g.fill(x, top, x + 2, top + h, withAlpha(accent, alpha));
            g.outline(x, top, w + 16, h, withAlpha(Theme.LINE, alpha));
            for (int j = 0; j < lines.size(); j++) g.text(font, lines.get(j), x + 9, top + 5 + j * 10, withAlpha(Theme.TEXT, Math.max(alpha, 8)), false);
            y = top - 4;
        }
    }

    private static int withAlpha(int argb, int alpha) {
        int a = (argb >>> 24) * alpha / 255;
        return (a << 24) | (argb & 0xFFFFFF);
    }
}
