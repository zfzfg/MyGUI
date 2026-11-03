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

    /** slider, number field and progress bar: range. slider: start value. progress bar: how full it is. */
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
    /** Set by the server on the player view from {@link Bindings#selected}. Not authored. */
    public Boolean selected;
    /** Set by the server on the player view from {@link Bindings#count}. Not authored. */
    public String count;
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
    /** Live state from placeholder keys. Stripped from the player view. */
    public Bindings bind;
    /** An admin hid this element of a plugin's GUI. The player view leaves it out. */
    public Boolean hidden;
    /** panel or plain scroll: its members follow one another, see {@code StackLayout}. Players never receive it. */
    public StackConfig stack;
    /** Id of the stack this element is a member of. Its position along the stack comes from there. */
    public String stackIn;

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

    /** Each field is a placeholder key such as {@code ext:companion.health} or {@code param.bot}. Null fields stay as authored. */
    public static class Bindings {
        /** slider and progress bar: value. toggle: checked ({@code true} or {@code false}). text_input: start text. Wins over {@link Element#persist}. */
        public String value;
        /** slider and number field: range, for display. The stored GUI's range stays what the server checks. */
        public String min, max;
        /** Fails closed: only exactly {@code true} (any case) shows the element; anything else, also empty, leaves it out, and it can't be clicked. */
        public String visible;
        /** item: id such as {@code minecraft:diamond}. */
        public String item;
        /** Texture hash for {@code style.icon}. */
        public String icon;
        /** Marks the element as the chosen one: button, panel, image, item. Compared with {@link #selectedValue}. */
        public String selected;
        /** Literal text {@link #selected} has to equal, so one mode value serves every mode button. Without it the value has to be {@code true}. */
        public String selectedValue;
        /** Clickable elements. Fails closed like {@link #visible}: anything but {@code true} greys it out, and a click is refused. */
        public String enabled;
        /** One of {@link Style#VARIANTS} over {@code style.variant}, anything else removes the variant. */
        public String variant;
        /** item: how many, shown like in an inventory. */
        public String count;

        /** Null means no answer, which never selects. */
        public boolean selects(String answer) {
            if (answer == null) return false;
            return selectedValue == null ? "true".equalsIgnoreCase(answer) : selectedValue.equals(answer);
        }

        /** What an item slot shows: nothing for one or none, like an inventory, and only a number that fits the slot. */
        public static String shownCount(String answer) {
            if (answer == null || answer.length() > 4 || !answer.chars().allMatch(c -> c >= '0' && c <= '9')) return null;
            return answer.isEmpty() || Integer.parseInt(answer) <= 1 ? null : String.valueOf(Integer.parseInt(answer));
        }
    }

    public static class StackConfig {
        /** {@code column} (default) or {@code row}. */
        public String dir;
        public Integer gap, padding;
    }

    public static class ListConfig {
        public String source;
        public Integer limit = 10;
        public Integer rowHeight = 16;
        /** Rows per line, {@code null} or 1 is a plain list. */
        public Integer columns;
        /** Distance between columns. Needed when {@link #columns} is above 1. */
        public Integer columnWidth;
        /** Shown in place of the rows while the list has none. */
        public String emptyText;
        /** A fixed grid: this many rows always, placed by the column {@value io.zfzfg.mygui.common.ListExpander#SLOT_COLUMN} of each data row. */
        public Integer slots;

        public ListConfig() {}

        public ListConfig(String source, Integer limit, Integer rowHeight) {
            this.source = source;
            this.limit = limit;
            this.rowHeight = rowHeight;
        }
    }
}
