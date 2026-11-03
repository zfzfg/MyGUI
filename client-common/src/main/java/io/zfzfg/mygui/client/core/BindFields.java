package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;

import java.util.ArrayList;
import java.util.List;

/** The {@code bind} fields as the inspector shows them. Which fit a type mirrors {@code GuiValidator.bindings}. */
public final class BindFields {
    public static final String VALUE = "value", MIN = "min", MAX = "max", VISIBLE = "visible", ITEM = "item", ICON = "icon";

    private BindFields() {}

    public static List<String> fieldsFor(Element e) {
        List<String> out = new ArrayList<>();
        if (e.type == ElementType.SLIDER || e.type == ElementType.TOGGLE || e.type == ElementType.TEXT_INPUT) out.add(VALUE);
        if (e.type == ElementType.SLIDER || (e.type == ElementType.TEXT_INPUT && InputRules.INTEGER.equals(e.inputType))) {
            out.add(MIN);
            out.add(MAX);
        }
        if (e.type == ElementType.ITEM) out.add(ITEM);
        if (e.type == ElementType.BUTTON || e.type == ElementType.IMAGE) out.add(ICON);
        out.add(VISIBLE);
        return out;
    }

    public static String get(Element e, String field) {
        if (e.bind == null) return null;
        return switch (field) {
            case VALUE -> e.bind.value;
            case MIN -> e.bind.min;
            case MAX -> e.bind.max;
            case VISIBLE -> e.bind.visible;
            case ITEM -> e.bind.item;
            case ICON -> e.bind.icon;
            default -> null;
        };
    }

    /** A bind field holds a bare key. Someone used to texts types the braces too, so they are taken off. An empty field clears the binding. */
    public static void set(Element e, String field, String raw) {
        String key = raw == null ? "" : raw.strip();
        if (key.startsWith("{") && key.endsWith("}")) key = key.substring(1, key.length() - 1).strip();
        String stored = key.isEmpty() ? null : key;
        if (e.bind == null) {
            if (stored == null) return;
            e.bind = new Element.Bindings();
        }
        switch (field) {
            case VALUE -> e.bind.value = stored;
            case MIN -> e.bind.min = stored;
            case MAX -> e.bind.max = stored;
            case VISIBLE -> e.bind.visible = stored;
            case ITEM -> e.bind.item = stored;
            case ICON -> e.bind.icon = stored;
            default -> { }
        }
        Element.Bindings b = e.bind;
        if (b.value == null && b.min == null && b.max == null && b.visible == null && b.item == null && b.icon == null) e.bind = null;
    }
}
