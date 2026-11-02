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

    /** slider: Bereich und Startwert */
    public Double min, max, value;
    /** toggle: Startzustand */
    public Boolean checked;
    /** text_input: Hinweistext im leeren Feld */
    public String placeholder;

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
}
