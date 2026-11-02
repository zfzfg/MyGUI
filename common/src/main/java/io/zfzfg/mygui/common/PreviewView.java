package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * "Preview as player" for the editor: sample values instead of live data, no commands in the copy.
 * Lives in common so the client editor and the server render the same preview.
 */
public final class PreviewView {
    private static final List<Map<String, String>> SAMPLE_ROWS = List.of(
            Map.of("rank", "1", "name", "Notch", "value", "100", "ping", "12ms", "world", "world"),
            Map.of("rank", "2", "name", "Jeb", "value", "85", "ping", "24ms", "world", "world"),
            Map.of("rank", "3", "name", "Alex", "value", "70", "ping", "35ms", "world", "world")
    );

    private PreviewView() {}

    public static GuiDefinition sample(GuiDefinition gui) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;
        if (copy.title != null) copy.title = Placeholders.preview(copy.title);

        List<Element> expanded = ListExpander.expand(copy.elements, s -> SAMPLE_ROWS, Placeholders::previewValue);

        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null) continue;
            element.group = null;
            if (element.rowIndex == null) {
                if (element.text != null) element.text = Placeholders.preview(element.text);
                if (element.tooltip != null) element.tooltip = Placeholders.preview(element.tooltip);
                if (element.placeholder != null) element.placeholder = Placeholders.preview(element.placeholder);
            }
            if (element.action != null && element.action.type != null
                    && (element.action.type.isRun() || element.action.type == ActionType.OPEN_URL)) {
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
