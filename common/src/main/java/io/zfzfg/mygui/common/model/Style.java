package io.zfzfg.mygui.common.model;

import io.zfzfg.mygui.common.Colors;

import java.util.List;

/** Aussehen eines Elements. {@code null} heißt: Standard des Elementtyps verwenden. */
public class Style {
    /** Eigenschaften, die ein Creator für Spieler freigeben kann. */
    public static final List<String> PLAYER_EDITABLE = List.of("style.color", "style.hoverColor", "style.textColor", "style.border");

    public String color;
    public String hoverColor;
    public String textColor;
    public String hoverTextColor;
    public String border;
    /** left | center | right */
    public String align;
    /** Textgröße, nur 1 oder 2 (MC-Schrift skaliert ganzzahlig sauber) */
    public Integer scale;
    public Boolean shadow;
    /** SHA-256 einer Textur; bei image das Bild, sonst ein Icon links */
    public String icon;
    /** Optional bottom colour of a vertical gradient. Panels and buttons only; hovering shows the plain hover colour. */
    public String color2;
    /** image: {@code null} or stretch, contain, cover */
    public String fit;
    /** Own pixel design, see {@code Skins}. {@code null} follows the GUI, {@code flat} is the plain look. */
    public String skin;

    public String get(String path) {
        return switch (path) {
            case "style.color" -> color;
            case "style.hoverColor" -> hoverColor;
            case "style.textColor" -> textColor;
            case "style.border" -> border;
            default -> null;
        };
    }

    /** Setzt eine freigebbare Farbeigenschaft. Gibt false zurück, wenn Pfad oder Wert ungültig sind. */
    public boolean set(String path, String value) {
        if (value != null && !Colors.isValid(value)) return false;
        switch (path) {
            case "style.color" -> color = value;
            case "style.hoverColor" -> hoverColor = value;
            case "style.textColor" -> textColor = value;
            case "style.border" -> border = value;
            default -> {
                return false;
            }
        }
        return true;
    }
}
