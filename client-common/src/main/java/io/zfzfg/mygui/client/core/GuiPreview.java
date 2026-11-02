package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Builds a player-like preview of a GUI for the editor ("preview as player").
 */
public final class GuiPreview {
    private GuiPreview() {}

    private static final List<Map<String, String>> SAMPLE_ROWS = List.of(
            Map.of("rank", "1", "name", "Notch", "value", "100", "ping", "12ms", "world", "world"),
            Map.of("rank", "2", "name", "Jeb", "value", "85", "ping", "24ms", "world", "world"),
            Map.of("rank", "3", "name", "Alex", "value", "70", "ping", "35ms", "world", "world")
    );

    public static GuiDefinition sample(GuiDefinition gui) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;

        if (copy.title != null) copy.title = Placeholders.preview(copy.title);

        List<Element> elements = new ArrayList<>(copy.elements);
        List<Element> expanded = new ArrayList<>();

        for (Element s : elements) {
            if (s.type == ElementType.SCROLL && s.list != null) {
                expanded.add(s);
                List<Element> templateChildren = new ArrayList<>();
                for (Element child : elements) {
                    if (s.id.equals(child.parent)) templateChildren.add(child);
                }

                int rowHeight = s.list.rowHeight != null ? s.list.rowHeight : 16;
                for (int i = 0; i < SAMPLE_ROWS.size(); i++) {
                    Map<String, String> row = SAMPLE_ROWS.get(i);
                    for (Element tChild : templateChildren) {
                        Element clone = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(tChild), Element.class);
                        clone.id = tChild.id + "_" + i;
                        clone.parent = s.id;
                        clone.rowIndex = i;
                        clone.rowTemplate = tChild.id;
                        clone.rect = new Rect(tChild.rect.x, tChild.rect.y + i * rowHeight, tChild.rect.w, tChild.rect.h);

                        Function<String, String> resolver = key -> {
                            if (Placeholders.isRow(key)) {
                                String field = key.substring(4);
                                return row.getOrDefault(field, "");
                            }
                            return Placeholders.previewValue(key);
                        };

                        if (clone.text != null) clone.text = Placeholders.replace(clone.text, resolver);
                        if (clone.tooltip != null) clone.tooltip = Placeholders.replace(clone.tooltip, resolver);
                        if (clone.placeholder != null) clone.placeholder = Placeholders.replace(clone.placeholder, resolver);
                        expanded.add(clone);
                    }
                }
            } else if (s.parent == null || elements.stream().noneMatch(p -> p.id.equals(s.parent) && p.type == ElementType.SCROLL && p.list != null)) {
                expanded.add(s);
            }
        }

        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null) continue;
            element.group = null;
            if (element.rowIndex == null) {
                if (element.text != null) element.text = Placeholders.preview(element.text);
                if (element.tooltip != null) element.tooltip = Placeholders.preview(element.tooltip);
                if (element.placeholder != null) element.placeholder = Placeholders.preview(element.placeholder);
            }
            if (element.action != null && element.action.type != null && (element.action.type.isRun() || element.action.type == ActionType.OPEN_URL)) {
                Action view = new Action();
                view.type = element.action.type;
                view.confirm = element.action.confirm;
                element.action = view;
            }
            kept.add(element);
        }

        copy.elements = kept;
        return copy;
    }
}
