package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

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
        return sample(gui, Map.of());
    }

    /** @param real values to use in place of samples, for a creator looking at their own numbers */
    public static GuiDefinition sample(GuiDefinition gui, Map<String, String> real) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;
        Function<String, String> value = key -> real.containsKey(key) ? real.get(key) : Placeholders.previewValue(key);
        if (copy.title != null) copy.title = Placeholders.replace(copy.title, value);

        List<Element> expanded = ListExpander.expand(copy.elements, s -> SAMPLE_ROWS, value);

        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null || element.id == null) continue;
            element.group = null;
            if (element.rowIndex == null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, value);
                if (element.tooltip != null) element.tooltip = Placeholders.replace(element.tooltip, value);
                if (element.placeholder != null) element.placeholder = Placeholders.replace(element.placeholder, value);
            }
            if (element.action != null) {
                // The preview toast names the target GUI. Everything else stays out, like in the player view.
                String target = element.action.type == ActionType.OPEN_GUI ? element.action.ref : null;
                element.action = element.action.forPlayer();
                element.action.ref = target;
            }
            kept.add(element);
        }

        copy.elements = kept;
        return copy;
    }
}
