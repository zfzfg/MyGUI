package io.zfzfg.mygui.common.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Eine vollständige GUI. Reihenfolge in {@link #elements}: erstes Element liegt ganz hinten. */
public class GuiDefinition {
    public static final int SCHEMA = 9;

    public int schema = SCHEMA;
    public String id;
    public String title = "";
    public Size size = new Size(176, 120);
    public Background background = Background.plain();
    /** Optional live refresh interval in seconds (null or 0 = disabled). */
    public Integer refresh;
    public List<Element> elements = new ArrayList<>();
    /** Only on GUIs a plugin ships, see {@link EditPolicy}. Stripped from the player view. */
    public EditPolicy editPolicy;

    public Optional<Element> find(String elementId) {
        if (elementId == null || elements == null) return Optional.empty();
        for (Element e : elements) if (e != null && elementId.equals(e.id)) return Optional.of(e);
        return Optional.empty();
    }

    /** How far a scroll element can scroll: from its own bottom to the lowest child. */
    public int scrollMax(Element scroll) {
        if (scroll == null || scroll.rect == null) return 0;
        // Long arithmetic: hand-edited rects near Integer.MAX_VALUE wrap int bottoms negative,
        // which would break the client's Math.clamp(value, 0, scrollMax).
        long scrollBottom = (long) scroll.rect.y + scroll.rect.h;
        long bottom = scrollBottom;
        if (elements != null) for (Element e : elements)
            if (e != null && e.rect != null && scroll.id != null && scroll.id.equals(e.parent))
                bottom = Math.max(bottom, (long) e.rect.y + e.rect.h);
        long result = bottom - scrollBottom;
        if (result <= 0) return 0;
        return result > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) result;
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
        public static final String DEFAULT_COLOR = "#F01A222D", DEFAULT_BORDER = "#FF334254";

        /** {@code null} is no colour, or the palette's under a design. No field defaults: JSON leaves out null, so Gson would bring them back. */
        public String color;
        /** Optional bottom colour of a vertical gradient. */
        public String color2;
        public String border;
        /** optional: SHA-256 einer Textur, gestreckt auf die GUI-Größe */
        public String texture;
        /** Pixel design of the GUI and its elements, see {@code Skins}. {@code null} is the plain look. */
        public String skin;

        /** Background of a new GUI without a design. */
        public static Background plain() {
            Background bg = new Background();
            bg.color = DEFAULT_COLOR;
            bg.border = DEFAULT_BORDER;
            return bg;
        }
    }
}
