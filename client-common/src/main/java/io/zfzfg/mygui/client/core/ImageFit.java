package io.zfzfg.mygui.client.core;

/** Where an image lands in its box and which part of it shows. UVs run from 0 to 1. */
public record ImageFit(int x, int y, int w, int h, float u0, float u1, float v0, float v1) {
    /** @param fit {@code null} or stretch, contain (whole image, may leave bars), cover (fills the box, may crop) */
    public static ImageFit of(String fit, int texW, int texH, int boxX, int boxY, int boxW, int boxH) {
        if (fit == null || texW <= 0 || texH <= 0 || fit.equals("stretch")) return new ImageFit(boxX, boxY, boxW, boxH, 0, 1, 0, 1);
        float boxRatio = boxW / (float) boxH, texRatio = texW / (float) texH;
        if (fit.equals("contain")) {
            int w = texRatio >= boxRatio ? boxW : Math.max(1, Math.round(boxH * texRatio));
            int h = texRatio >= boxRatio ? Math.max(1, Math.round(boxW / texRatio)) : boxH;
            return new ImageFit(boxX + (boxW - w) / 2, boxY + (boxH - h) / 2, w, h, 0, 1, 0, 1);
        }
        float cropU = texRatio > boxRatio ? (1 - boxRatio / texRatio) / 2 : 0;
        float cropV = texRatio < boxRatio ? (1 - texRatio / boxRatio) / 2 : 0;
        return new ImageFit(boxX, boxY, boxW, boxH, cropU, 1 - cropU, cropV, 1 - cropV);
    }
}
