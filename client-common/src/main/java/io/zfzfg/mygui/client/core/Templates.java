package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;

import java.util.List;
import java.util.function.Function;

/**
 * Startvorlagen für den leeren Zustand. Texte kommen über {@code tr} in der Sprache des Creators,
 * denn GUI-Inhalte sind einsprachig – der Creator soll direkt in seiner Sprache weiterarbeiten.
 */
public final class Templates {
    public static final List<String> IDS = List.of("empty", "menu", "shop", "info");

    private Templates() {}

    /** @param tr übersetzt einen Schlüssel wie {@code mygui.template.menu.title} */
    public static GuiDefinition create(String template, String guiId, Function<String, String> tr) {
        GuiDefinition g = new GuiDefinition();
        g.id = guiId;
        switch (template) {
            case "menu" -> {
                g.title = tr.apply("mygui.template.menu.title");
                g.size = new GuiDefinition.Size(176, 132);
                g.elements.add(label("title", 8, 8, 160, g.title, true));
                g.elements.add(button("btn_1", 28, 32, 120, tr.apply("mygui.template.menu.button1"), new Action(ActionType.RUN_PLAYER, "spawn")));
                g.elements.add(button("btn_2", 28, 58, 120, tr.apply("mygui.template.menu.button2"), null));
                g.elements.add(button("btn_3", 28, 84, 120, tr.apply("mygui.template.menu.button3"), null));
                g.elements.add(button("close", 28, 108, 120, tr.apply("mygui.template.close"), new Action(ActionType.CLOSE, null)));
            }
            case "shop" -> {
                g.title = tr.apply("mygui.template.shop.title");
                g.size = new GuiDefinition.Size(220, 140);
                g.elements.add(label("title", 8, 8, 204, g.title, true));
                for (int i = 0; i < 3; i++) {
                    int x = 8 + i * 70;
                    Element card = new Element("card_" + (i + 1), ElementType.PANEL, new Rect(x, 24, 64, 84));
                    g.elements.add(card);
                    Element name = label("item_" + (i + 1), x + 4, 30, 56, tr.apply("mygui.template.shop.item") + " " + (i + 1), true);
                    g.elements.add(name);
                    g.elements.add(button("buy_" + (i + 1), x + 4, 84, 56, tr.apply("mygui.template.shop.buy"), null));
                }
                g.elements.add(button("close", 160, 114, 52, tr.apply("mygui.template.close"), new Action(ActionType.CLOSE, null)));
            }
            case "info" -> {
                g.title = tr.apply("mygui.template.info.title");
                g.size = new GuiDefinition.Size(200, 120);
                g.elements.add(label("title", 8, 8, 184, g.title, true));
                Element text = label("text", 8, 26, 184, tr.apply("mygui.template.info.text"), false);
                text.rect.h = 60;
                g.elements.add(text);
                g.elements.add(button("ok", 70, 94, 60, tr.apply("mygui.template.info.ok"), new Action(ActionType.CLOSE, null)));
            }
            default -> g.title = tr.apply("mygui.template.empty.title");
        }
        Skin.apply(g, Skin.DEFAULT);
        return g;
    }

    private static Element label(String id, int x, int y, int w, String text, boolean centered) {
        Element e = new Element(id, ElementType.LABEL, new Rect(x, y, w, 10));
        e.text = text;
        if (centered) e.style.align = "center";
        return e;
    }

    private static Element button(String id, int x, int y, int w, String text, Action action) {
        Element e = new Element(id, ElementType.BUTTON, new Rect(x, y, w, 20));
        e.text = text;
        e.action = action;
        return e;
    }
}
