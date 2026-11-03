package io.zfzfg.mygui.client.core;

/** Surface of a design as a seamless overlay tile: light and dark pixels that work on any fill colour. */
public enum SkinPattern {
    NONE, SPECKLE, PLANKS, BRICK, PAPER, PETALS, RIPPLE;

    public static final int TILE = 16;
    private static final int LIGHT = 0x22FFFFFF, DARK = 0x26000000, LINE = 0x4D000000;

    /** @return {@link #TILE}² ARGB pixels, row by row */
    public int[] tile() {
        int[] out = new int[TILE * TILE];
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) out[y * TILE + x] = pixel(x, y);
        }
        return out;
    }

    private int pixel(int x, int y) {
        int n = noise(x, y);
        return switch (this) {
            case NONE -> 0;
            case SPECKLE -> n < 18 ? DARK : n < 34 ? LIGHT : 0;
            case PAPER -> n < 8 ? DARK : n < 16 ? LIGHT : 0;
            case PLANKS -> {
                if (y % 4 == 3) yield LINE;
                // Staggered seams, each plank row has its own grain
                if (x == (y / 4 % 2 == 0 ? 5 : 13)) yield LINE;
                yield noise(x / 3, y) < 20 ? DARK : 0;
            }
            case BRICK -> {
                if (y % 4 == 3) yield LINE;
                if (x % 8 == (y / 4 % 2 == 0 ? 0 : 4)) yield LINE;
                yield n < 12 ? DARK : n < 20 ? LIGHT : 0;
            }
            case PETALS -> petal(x, y);
            case RIPPLE -> {
                // Two shallow bands per tile. The step repeats every eight pixels, so the next tile continues it.
                int along = (y + (x / 4) % 2) % 8;
                if (along == 2) yield LINE;
                if (along == 3) yield DARK;
                yield 0;
            }
        };
    }

    /** Small diamonds and a short stroke, kept off the tile edge so the repeat stays a gap. */
    private static int petal(int x, int y) {
        if (diamond(x, y, 3, 4) || diamond(x, y, 12, 11)) return LIGHT;
        if (diamond(x, y, 4, 5) || diamond(x, y, 11, 10)) return DARK;
        if (y == 7 && x >= 6 && x <= 8) return LINE;
        if (x == 8 && y == 8) return DARK;
        return 0;
    }

    private static boolean diamond(int x, int y, int cx, int cy) {
        return Math.abs(x - cx) + Math.abs(y - cy) <= 1;
    }

    static boolean overlay(int argb) {
        return argb == 0 || argb == LIGHT || argb == DARK || argb == LINE;
    }

    /** Fixed value from 0 to 99, so a design looks the same for every player and every frame. */
    private static int noise(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0x7FFFFFFF) % 100;
    }
}
