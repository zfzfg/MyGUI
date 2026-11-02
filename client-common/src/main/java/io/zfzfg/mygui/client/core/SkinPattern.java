package io.zfzfg.mygui.client.core;

/** Surface of a design as a seamless overlay tile: light and dark pixels that work on any fill colour. */
public enum SkinPattern {
    NONE, SPECKLE, PLANKS, BRICK, PAPER;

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
        };
    }

    /** Fixed value from 0 to 99, so a design looks the same for every player and every frame. */
    private static int noise(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0x7FFFFFFF) % 100;
    }
}
