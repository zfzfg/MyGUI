package io.zfzfg.mygui.common.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Eine vollständige GUI. Reihenfolge in {@link #elements}: erstes Element liegt ganz hinten. */
public class GuiDefinition {
    public static final int SCHEMA = 5;

    public int schema = SCHEMA;
    public String id;
    public String title = "";
    public Size size = new Size(176, 120);
    public Background background = new Background();
    /** Optional live refresh interval in seconds (null or 0 = disabled). */
    public Integer refresh;
    public List<Element> elements = new ArrayList<>();

    public Optional<Element> find(String elementId) {
        if (elementId == null || elements == null) return Optional.empty();
        for (Element e : elements) if (elementId.equals(e.id)) return Optional.of(e);
        return Optional.empty();
    }

    /** How far a scroll element can scroll: from its own bottom to the lowest child. */
    public int scrollMax(Element scroll) {
        int bottom = scroll.rect.bottom();
        if (elements != null) for (Element e : elements) if (scroll.id.equals(e.parent)) bottom = Math.max(bottom, e.rect.bottom());
        return bottom - scroll.rect.bottom();
    }

    public static class Size {
        public int w, h;

        public Size() {}

        public Size(int w, int h) {
            this.w = w;
            this.h = h;
        }
    }

    public static class Background {
        public String color = "#F01A222D";
        /** Optional bottom colour of a vertical gradient. */
        public String color2;
        public String border = "#FF334254";
        /** optional: SHA-256 einer Textur, gestreckt auf die GUI-Größe */
        public String texture;
        /** Pixel design of the GUI and its elements, see {@code Skins}. {@code null} is the plain look. */
        public String skin;
    }
}
