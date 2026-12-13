package io.zfzfg.mygui.client.core.image;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Java-Port des Item Texture Studio: macht aus beliebigen Bildern quadratische,
 * Minecraft-taugliche Pixel-Texturen. Reihenfolge der Schritte wie im Original:
 * Farb-Key → Einpassen (contain/crop/stretch) mit Rand → Alpha-Schwelle → Farbstufen → Kontur.
 */
public final class ImageConverter {
    /** Sehr große Bilder werden beim Laden auf diese Kantenlänge verkleinert (wie im Original). */
    public static final int MAX_SOURCE = 4096;
    /** Refuse images with more pixels than a MAX_SOURCE square before decoding them. */
    public static final long MAX_SOURCE_PIXELS = (long) MAX_SOURCE * MAX_SOURCE;
    public static final int ALPHA_THRESHOLD = 100;
    public static final int[] SIZES = {16, 32, 64, 128, 256};
    public static final int[] COLOR_LEVELS = {0, 8, 6, 4, 3};

    public enum Mode { CONTAIN, CROP, STRETCH }

    public enum Outline { NONE, DARK, BLACK }

    /** Ein Bild als ARGB-Pixel. */
    public record Pixels(int w, int h, int[] argb) {
        public int get(int x, int y) {
            return argb[y * w + x];
        }
    }

    /** Alle Einstellungen eines Bildes; Standardwerte wie im Texture Studio. */
    public static final class Settings {
        public int size = 32;
        public Mode mode = Mode.CONTAIN;
        public double zoom = 1, cx = .5, cy = .5;
        public int padding = 6;
        public boolean smooth = true;
        public int colors = 8;
        public Outline outline = Outline.NONE;
        public boolean key = false;
        public int keyColor = 0xFFFFFF;
        public int tolerance = 35;

        public Settings copy() {
            Settings s = new Settings();
            s.size = size; s.mode = mode; s.zoom = zoom; s.cx = cx; s.cy = cy; s.padding = padding;
            s.smooth = smooth; s.colors = colors; s.outline = outline; s.key = key; s.keyColor = keyColor; s.tolerance = tolerance;
            return s;
        }
    }

    /** Ausschnitt im Quellbild (für Modus crop): Quadrat mit Kantenlänge s. */
    public record Crop(double x, double y, double s) {}

    private ImageConverter() {}

    // ── Laden und Speichern ─────────────────────────────────────────────────────

    public static Pixels load(Path file) throws IOException {
        // Read the size from the header first: a small compressed file can declare
        // huge dimensions, and decoding it would run out of memory before scaling.
        try (var stream = ImageIO.createImageInputStream(file.toFile())) {
            if (stream == null) throw new IOException("unsupported format");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("unsupported format");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                // BMP can report a negative height for top-down images.
                long pixelsW = Math.abs((long) w), pixelsH = Math.abs((long) h);
                if (pixelsW < 1 || pixelsH < 1) throw new IOException("unsupported format");
                if (pixelsW * pixelsH > MAX_SOURCE_PIXELS)
                    throw new IOException("image too large: " + w + "x" + h);
                BufferedImage img = reader.read(0);
                if (img == null || img.getWidth() < 1 || img.getHeight() < 1)
                    throw new IOException("unsupported format");
                return fromImage(img);
            } finally {
                reader.dispose();
            }
        }
    }

    public static Pixels fromImage(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        double scale = Math.min(1, MAX_SOURCE / (double) Math.max(w, h));
        if (scale < 1) {
            int nw = Math.max(1, (int) Math.round(w * scale)), nh = Math.max(1, (int) Math.round(h * scale));
            BufferedImage small = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            var g = small.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, 0, 0, nw, nh, null);
            g.dispose();
            img = small;
            w = nw;
            h = nh;
        }
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        return new Pixels(w, h, px);
    }

    public static byte[] toPng(int[] argb, int size) throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, size, size, argb, 0, size);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    // ── Umwandlung ──────────────────────────────────────────────────────────────

    public static Crop cropRect(Pixels src, Settings s) {
        double side = Math.min(src.w(), src.h()) / s.zoom;
        double x = s.cx * src.w() - side / 2, y = s.cy * src.h() - side / 2;
        x = Math.max(0, Math.min(src.w() - side, x));
        y = Math.max(0, Math.min(src.h() - side, y));
        return new Crop(x, y, side);
    }

    /** @return {@code size × size} ARGB-Pixel */
    public static int[] render(Pixels source, Settings s) {
        int n = s.size;
        int p = Math.min((int) Math.floor(n * .3), (int) Math.round(n * s.padding / 100.0));
        int inner = n - 2 * p;
        Pixels img = s.key ? colorKey(source, s.keyColor, s.tolerance) : source;
        int[] out = new int[n * n];

        switch (s.mode) {
            case CROP -> {
                Crop r = cropRect(img, s);
                draw(img, r.x(), r.y(), r.s(), r.s(), out, n, p, p, inner, inner, s.smooth);
            }
            case STRETCH -> draw(img, 0, 0, img.w(), img.h(), out, n, p, p, inner, inner, s.smooth);
            case CONTAIN -> {
                double scale = Math.min(inner / (double) img.w(), inner / (double) img.h());
                double w = img.w() * scale, h = img.h() * scale;
                draw(img, 0, 0, img.w(), img.h(), out, n, (n - w) / 2, (n - h) / 2, w, h, s.smooth);
            }
        }

        // Alpha hart schneiden und Farbstufen reduzieren
        double step = s.colors > 1 ? 255.0 / (s.colors - 1) : 0;
        for (int i = 0; i < out.length; i++) {
            int c = out[i], a = c >>> 24;
            if (a < ALPHA_THRESHOLD) {
                out[i] = 0;
                continue;
            }
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            if (step > 0) {
                r = (int) Math.round(Math.round(r / step) * step);
                g = (int) Math.round(Math.round(g / step) * step);
                b = (int) Math.round(Math.round(b / step) * step);
            }
            out[i] = 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }

        if (s.outline != Outline.NONE) {
            int v = s.outline == Outline.BLACK ? 0 : 28;
            int[] old = out.clone();
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    if ((old[y * n + x] >>> 24) != 0) continue;
                    if (opaque(old, n, x - 1, y) || opaque(old, n, x + 1, y) || opaque(old, n, x, y - 1) || opaque(old, n, x, y + 1))
                        out[y * n + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
                }
            }
        }
        return out;
    }

    /** Farbe oben links – für „Farbe oben links verwenden“. */
    public static int topLeftColor(Pixels src) {
        return src.argb()[0] & 0xFFFFFF;
    }

    private static Pixels colorKey(Pixels src, int rgb, int tolerance) {
        int kr = (rgb >> 16) & 255, kg = (rgb >> 8) & 255, kb = rgb & 255;
        int[] px = src.argb().clone();
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            double dist = Math.sqrt(sq(((c >> 16) & 255) - kr) + sq(((c >> 8) & 255) - kg) + sq((c & 255) - kb));
            if (dist <= tolerance) px[i] = c & 0x00FFFFFF;
        }
        return new Pixels(src.w(), src.h(), px);
    }

    /**
     * Zeichnet den Quellbereich (sx, sy, sw, sh) in den Zielbereich (dx, dy, dw, dh).
     * smooth = Flächenmittel mit vormultipliziertem Alpha (verkleinern) bzw. bilinear (vergrößern);
     * sonst nächster Nachbar. Zielpixel zählen, wenn ihre Mitte im Zielbereich liegt.
     */
    private static void draw(Pixels src, double sx, double sy, double sw, double sh,
                             int[] out, int n, double dx, double dy, double dw, double dh, boolean smooth) {
        if (dw <= 0 || dh <= 0 || sw <= 0 || sh <= 0) return;
        double fx = sw / dw, fy = sh / dh;
        int x0 = Math.max(0, (int) Math.floor(dx)), x1 = Math.min(n, (int) Math.ceil(dx + dw));
        int y0 = Math.max(0, (int) Math.floor(dy)), y1 = Math.min(n, (int) Math.ceil(dy + dh));
        for (int y = y0; y < y1; y++) {
            double cyd = y + .5;
            if (cyd < dy || cyd >= dy + dh) continue;
            for (int x = x0; x < x1; x++) {
                double cxd = x + .5;
                if (cxd < dx || cxd >= dx + dw) continue;
                // Footprint dieses Zielpixels im Quellbild
                double a0 = sx + (x - dx) * fx, a1 = a0 + fx;
                double b0 = sy + (y - dy) * fy, b1 = b0 + fy;
                out[y * n + x] = !smooth ? nearest(src, (a0 + a1) / 2, (b0 + b1) / 2)
                        : (fx > 1 || fy > 1) ? area(src, a0, b0, a1, b1) : bilinear(src, (a0 + a1) / 2 - .5, (b0 + b1) / 2 - .5);
            }
        }
    }

    private static int nearest(Pixels src, double x, double y) {
        int ix = Math.max(0, Math.min(src.w() - 1, (int) Math.floor(x)));
        int iy = Math.max(0, Math.min(src.h() - 1, (int) Math.floor(y)));
        return src.get(ix, iy);
    }

    private static int area(Pixels src, double a0, double b0, double a1, double b1) {
        int xs = Math.max(0, (int) Math.floor(a0)), xe = Math.min(src.w(), (int) Math.ceil(a1));
        int ys = Math.max(0, (int) Math.floor(b0)), ye = Math.min(src.h(), (int) Math.ceil(b1));
        double ta = 0, tr = 0, tg = 0, tb = 0, tw = 0;
        for (int y = ys; y < ye; y++) {
            double wy = Math.min(y + 1, b1) - Math.max(y, b0);
            if (wy <= 0) continue;
            for (int x = xs; x < xe; x++) {
                double wx = Math.min(x + 1, a1) - Math.max(x, a0);
                if (wx <= 0) continue;
                double w = wx * wy;
                int c = src.get(x, y);
                double a = (c >>> 24) / 255.0;
                ta += a * w;
                tr += ((c >> 16) & 255) * a * w;
                tg += ((c >> 8) & 255) * a * w;
                tb += (c & 255) * a * w;
                tw += w;
            }
        }
        if (tw == 0 || ta == 0) return 0;
        return pack(ta / tw * 255, tr / ta, tg / ta, tb / ta);
    }

    private static int bilinear(Pixels src, double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double tx = x - x0, ty = y - y0;
        double ta = 0, tr = 0, tg = 0, tb = 0;
        for (int j = 0; j < 2; j++) {
            for (int i = 0; i < 2; i++) {
                double w = (i == 0 ? 1 - tx : tx) * (j == 0 ? 1 - ty : ty);
                int c = src.get(Math.max(0, Math.min(src.w() - 1, x0 + i)), Math.max(0, Math.min(src.h() - 1, y0 + j)));
                double a = (c >>> 24) / 255.0;
                ta += a * w;
                tr += ((c >> 16) & 255) * a * w;
                tg += ((c >> 8) & 255) * a * w;
                tb += (c & 255) * a * w;
            }
        }
        if (ta == 0) return 0;
        return pack(ta * 255, tr / ta, tg / ta, tb / ta);
    }

    private static int pack(double a, double r, double g, double b) {
        return (clamp((int) Math.round(a)) << 24) | (clamp((int) Math.round(r)) << 16) | (clamp((int) Math.round(g)) << 8) | clamp((int) Math.round(b));
    }

    private static boolean opaque(int[] px, int n, int x, int y) {
        return x >= 0 && y >= 0 && x < n && y < n && (px[y * n + x] >>> 24) != 0;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static double sq(double v) {
        return v * v;
    }
}
