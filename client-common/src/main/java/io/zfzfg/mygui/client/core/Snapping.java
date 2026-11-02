package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayList;
import java.util.List;

/** Einrasten am Raster und an Kanten/Mitten anderer Elemente (Hilfslinien). */
public final class Snapping {
    public static final int THRESHOLD = 3;

    /** Eine Hilfslinie zum Zeichnen: vertikal bei x = pos oder horizontal bei y = pos. */
    public record Guide(boolean vertical, int pos) {}

    public record Result(int x, int y, List<Guide> guides) {}

    private Snapping() {}

    public static int toGrid(int v, int grid) {
        return grid <= 1 ? v : Math.round(v / (float) grid) * grid;
    }

    /**
     * Verschiebt {@code moving} so, dass linke/rechte/obere/untere Kante oder Mitte an einem anderen Rechteck
     * (oder der GUI-Fläche) ausgerichtet sind. Fällt nichts in die Nähe, greift das Raster.
     */
    public static Result snap(Rect moving, List<Rect> others, int guiW, int guiH, int grid) {
        List<Rect> targets = new ArrayList<>(others);
        targets.add(new Rect(0, 0, guiW, guiH));
        int[] xs = {moving.x, moving.x + moving.w / 2, moving.right()};
        int[] ys = {moving.y, moving.y + moving.h / 2, moving.bottom()};
        Best bx = new Best(), by = new Best();
        for (Rect t : targets) {
            int[] txs = {t.x, t.x + t.w / 2, t.right()};
            int[] tys = {t.y, t.y + t.h / 2, t.bottom()};
            for (int a : xs) for (int b : txs) bx.offer(b - a, b);
            for (int a : ys) for (int b : tys) by.offer(b - a, b);
        }
        List<Guide> guides = new ArrayList<>();
        int x, y;
        if (bx.found()) {
            x = moving.x + bx.delta;
            guides.add(new Guide(true, bx.pos));
        } else {
            x = toGrid(moving.x, grid);
        }
        if (by.found()) {
            y = moving.y + by.delta;
            guides.add(new Guide(false, by.pos));
        } else {
            y = toGrid(moving.y, grid);
        }
        return new Result(x, y, guides);
    }

    /** Snaps one moving edge to edges and centers of other rects or the GUI, else to the grid. {@code guide} is null without a match. */
    public static Edge snapEdge(int value, List<Rect> others, boolean vertical, int guiSize, int grid) {
        Best best = new Best();
        best.offer(-value, 0);
        best.offer(guiSize / 2 - value, guiSize / 2);
        best.offer(guiSize - value, guiSize);
        for (Rect t : others) {
            int[] edges = vertical ? new int[]{t.x, t.x + t.w / 2, t.right()} : new int[]{t.y, t.y + t.h / 2, t.bottom()};
            for (int b : edges) best.offer(b - value, b);
        }
        return best.found() ? new Edge(value + best.delta, new Guide(vertical, best.pos)) : new Edge(toGrid(value, grid), null);
    }

    public record Edge(int pos, Guide guide) {}

    /**
     * Keeps the aspect ratio of {@code origin} for a corner drag: the dragged corner follows the
     * larger change and the opposite corner stays put. Handles: 0 nw, 2 ne, 4 se, 6 sw.
     */
    public static Rect keepAspect(Rect origin, int handle, int x0, int y0, int x1, int y1) {
        double sx = (x1 - x0) / (double) Math.max(1, origin.w), sy = (y1 - y0) / (double) Math.max(1, origin.h), s = Math.max(sx, sy);
        int w = Math.max(2, (int) Math.round(origin.w * s)), h = Math.max(2, (int) Math.round(origin.h * s));
        int x = handle == 0 || handle == 6 ? origin.right() - w : origin.x;
        int y = handle == 0 || handle == 2 ? origin.bottom() - h : origin.y;
        return new Rect(x, y, w, h);
    }

    private static final class Best {
        int delta = Integer.MAX_VALUE, pos;

        void offer(int d, int p) {
            if (Math.abs(d) <= THRESHOLD && Math.abs(d) < Math.abs(delta)) {
                delta = d;
                pos = p;
            }
        }

        boolean found() {
            return delta != Integer.MAX_VALUE;
        }
    }
}
