package io.zfzfg.mygui.common.model;

import java.util.ArrayList;
import java.util.List;

public class Element {
    public String id;
    public ElementType type = ElementType.BUTTON;
    public Rect rect = new Rect();
    public String text;
    public Style style = new Style();
    public Action action;
    /** Vom Creator freigegebene Eigenschaften, siehe {@link Style#PLAYER_EDITABLE} */
    public List<String> playerEditable = new ArrayList<>();

    /** slider and number field: range. slider: start value. */
    public Double min, max, value;
    /** slider and number field: allowed values are {@code min + n * step}. */
    public Integer step;
    /** toggle: Startzustand */
    public Boolean checked;
    /** text_input: hint shown in an empty field */
    public String placeholder;
    /** text_input: format of the value, see {@code InputRules}. {@link #text} is the start value. */
    public String inputType;
    /** text_input of type text: longest value. */
    public Integer maxLength;
    /** slider, toggle and number field: the server keeps each player's last value for this GUI. */
    public Boolean persist;
    /** Set by the server on the player view when {@link Action#whenDenied} is {@code disabled}. Not authored. */
    public Boolean disabled;
    /** item: id such as {@code minecraft:diamond}. Never carries item data. */
    public String item;
    /** Shown while hovering. */
    public String tooltip;
    /** Vanilla sound ids, played on the player's client only. */
    public String hoverSound, clickSound;
    /** Elements with the same value select together in the editor. Players never receive it. */
    public String group;
    /** Id of the scroll element this one scrolls inside. Rect stays in GUI coordinates and may reach below the GUI. */
    public String parent;
    /** Scroll element: dynamic list configuration. Null for normal scroll elements. */
    public ListConfig list;
    /** In generated player view: 0-based index of this list row. Null on regular elements. */
    public Integer rowIndex;
    /** In generated player view: element ID of the row template child. Null on regular elements. */
    public String rowTemplate;
    /** Optional appear effect. */
    public Anim anim;

    public Element() {}

    public Element(String id, ElementType type, Rect rect) {
        this.id = id;
        this.type = type;
        this.rect = rect;
    }

    public Style style() {
        if (style == null) style = new Style();
        return style;
    }

    public static class ListConfig {
        public String source;
        public Integer limit = 10;
        public Integer rowHeight = 16;

        public ListConfig() {}

        public ListConfig(String source, Integer limit, Integer rowHeight) {
            this.source = source;
            this.limit = limit;
            this.rowHeight = rowHeight;
        }
    }
}
