package io.zfzfg.mygui.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import io.zfzfg.mygui.client.core.SkinPattern;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.EnumMap;
import java.util.Map;

/** Draws pixel design shapes: notched corners and hard bevels like vanilla containers and slots. */
final class SkinPainter {
    private static final Map<SkinPattern, Identifier> TILES = new EnumMap<>(SkinPattern.class);

    private SkinPainter() {}

    /** A raised block with notched outline. {@code depth} is the bevel width in pixels. */
    static void raised(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int outline, int depth) {
        block(g, x, y, w, h, fill, outline, depth, Colors.shade(fill, 0.45f), Colors.shade(fill, -0.45f));
    }

    /** A sunken block with light from the bottom right, like an inventory slot. */
    static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int outline) {
        block(g, x, y, w, h, fill, outline, 1, Colors.shade(fill, -0.55f), Colors.shade(fill, 0.55f));
    }

    private static void block(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int outline, int depth, int topLeft, int bottomRight) {
        if (w < 4 + 2 * depth || h < 4 + 2 * depth) {
            if ((fill >>> 24) != 0) g.fill(x, y, x + w, y + h, fill);
            return;
        }
        int r = x + w, b = y + h;
        if ((outline >>> 24) != 0) {
            g.fill(x + 1, y, r - 1, y + 1, outline);
            g.fill(x + 1, b - 1, r - 1, b, outline);
            g.fill(x, y + 1, x + 1, b - 1, outline);
            g.fill(r - 1, y + 1, r, b - 1, outline);
        }
        if ((fill >>> 24) == 0) return;
        int in = 1 + depth;
        g.fill(x + 1, y + 1, r - 1, y + in, topLeft);
        g.fill(x + 1, y + in, x + in, b - in, topLeft);
        g.fill(x + 1, b - in, r - 1, b - 1, bottomRight);
        g.fill(r - in, y + in, r - 1, b - in, bottomRight);
        g.fill(x + in, y + in, r - in, b - in, fill);
    }

    /** Repeats the design's tile over an area. {@code tint} only carries the opacity of the current fade. */
    static void pattern(GuiGraphicsExtractor g, SkinPattern pattern, int x, int y, int w, int h, int tint) {
        if (pattern == SkinPattern.NONE) return;
        Identifier tile = tile(pattern);
        int size = SkinPattern.TILE;
        for (int ty = 0; ty < h; ty += size) {
            for (int tx = 0; tx < w; tx += size) {
                g.blit(RenderPipelines.GUI_TEXTURED, tile, x + tx, y + ty, 0, 0, Math.min(size, w - tx), Math.min(size, h - ty), size, size, tint);
            }
        }
    }

    /** A pixel-stepped check mark that fits the box. */
    static void check(GuiGraphicsExtractor g, int x, int y, int s, int color) {
        int unit = Math.max(1, (s - 2) / 7), left = x + (s - 7 * unit) / 2, top = y + (s - 5 * unit) / 2;
        int[][] steps = {{0, 2}, {1, 3}, {2, 4}, {3, 3}, {4, 2}, {5, 1}, {6, 0}};
        for (int[] p : steps) {
            int px = left + p[0] * unit, py = top + p[1] * unit;
            g.fill(px, py, px + unit, py + unit, color);
        }
    }

    private static Identifier tile(SkinPattern pattern) {
        return TILES.computeIfAbsent(pattern, p -> {
            int size = SkinPattern.TILE;
            int[] pixels = p.tile();
            NativeImage img = new NativeImage(size, size, false);
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) img.setPixel(x, y, pixels[y * size + x]);
            Identifier id = Identifier.fromNamespaceAndPath(Protocol.NAMESPACE, "skin/" + p.name().toLowerCase(java.util.Locale.ROOT));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "mygui skin " + p, img));
            return id;
        });
    }
}
