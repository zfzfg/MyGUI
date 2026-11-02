package io.zfzfg.mygui.common.model;

/** Position und Größe in GUI-Pixeln, relativ zur linken oberen Ecke der GUI. */
public class Rect {
    public int x, y, w, h;

    public Rect() {}

    public Rect(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    public boolean contains(double px, double py) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }

    public int right() {
        return x + w;
    }

    public int bottom() {
        return y + h;
    }
}
