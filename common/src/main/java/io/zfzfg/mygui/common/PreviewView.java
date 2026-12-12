package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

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
            Map.of("rank", "1", "name", "Notch", "value", "100", "ping", "12ms", "world", "world", "item", "minecraft:diamond"),
            Map.of("rank", "2", "name", "Jeb", "value", "85", "ping", "24ms", "world", "world", "item", "minecraft:emerald"),
            Map.of("rank", "3", "name", "Alex", "value", "70", "ping", "35ms", "world", "world", "item", "minecraft:gold_ingot")
    );

    private PreviewView() {}

    /** A slot grid shows its free slots too, that's most of what it looks like. */
    private static List<Map<String, String>> sampleRows(Element scroll) {
        if (scroll.list.slots == null) return SAMPLE_ROWS;
        List<Map<String, String>> rows = new ArrayList<>();
        for (int slot = 0; slot < Math.clamp(scroll.list.slots, 0, Limits.MAX_LIST_LIMIT); slot++)
            rows.add(slot < SAMPLE_ROWS.size() ? SAMPLE_ROWS.get(slot) : Map.of());
        return rows;
    }

    /** An empty slot row has nothing to run. The player view drops that action too. */
    private static boolean freePreviewSlot(Element element, GuiDefinition gui) {
        if (element.rowIndex == null || element.action == null) return false;
        Element list = gui.find(element.parent).orElse(null);
        if (list == null || list.list == null || list.list.slots == null) return false;
        List<Map<String, String>> rows = sampleRows(list);
        return element.rowIndex < rows.size() && rows.get(element.rowIndex).isEmpty();
    }

    /** Row copies read the sample row. Other placeholders use the preview values, and {input.…} stays. */
    private static Function<String, String> previewValues(Element element, GuiDefinition gui, Function<String, String> value) {
        if (element.rowIndex == null) return value;
        Element parent = gui.find(element.parent).orElse(null);
        Map<String, String> row = Map.of();
        if (parent != null && parent.list != null && element.rowIndex >= 0) {
            List<Map<String, String>> rows = sampleRows(parent);
            if (element.rowIndex < rows.size()) row = rows.get(element.rowIndex);
        }
        Map<String, String> data = row;
        return key -> Placeholders.isRow(key) ? data.getOrDefault(key.substring(4), "") : value.apply(key);
    }

    private static String displayText(String text, Function<String, String> values) {
        if (!Placeholders.hasPlaceholders(text)) return text;
        return Placeholders.replace(text, values);
    }

    /** A sample text says nothing about a state, so only real values can grey an element out. */
    private static void preview(Element element, Function<String, String> value, Map<String, String> real) {
        element.disabled = null;
        element.selected = null;
        element.count = null;
        Element.Bindings bind = element.bind;
        if (bind == null) return;
        if (bind.count != null) element.count = Element.Bindings.shownCount(value.apply(bind.count));
        if (bind.value != null && real.containsKey(bind.value)) previewValue(element, real.get(bind.value));
        if (bind.selected != null && bind.selects(value.apply(bind.selected))) element.selected = true;
        if (bind.enabled != null && real.containsKey(bind.enabled) && !"true".equalsIgnoreCase(real.get(bind.enabled))) element.disabled = true;
        if (bind.variant != null && real.containsKey(bind.variant)) element.style().variant = Style.VARIANTS.contains(real.get(bind.variant)) ? real.get(bind.variant) : null;
    }

    /** The range stays as authored, a preview only has to look right. */
    private static void previewValue(Element element, String value) {
        switch (element.type) {
            case SLIDER, PROGRESS -> {
                try {
                    element.value = Double.parseDouble(value.strip());
                } catch (NumberFormatException e) {
                    // Keeps the authored value, as the server would
                }
            }
            case TOGGLE -> element.checked = Boolean.parseBoolean(value);
            case TEXT_INPUT -> element.text = value;
            default -> { }
        }
    }

    public static GuiDefinition sample(GuiDefinition gui) {
        return sample(gui, Map.of());
    }

    /** @param real values to use in place of samples, for a creator looking at their own numbers */
    public static GuiDefinition sample(GuiDefinition gui, Map<String, String> real) {
        GuiDefinition copy = GuiCodec.copy(gui);
        copy.editPolicy = null;
        if (copy.elements == null) return copy;
        Function<String, String> value = key -> real.containsKey(key) ? real.get(key) : Placeholders.GUI_ID.equals(key) ? gui.id : Placeholders.previewValue(key);
        if (copy.title != null) copy.title = Placeholders.replace(copy.title, value);

        List<Element> expanded = ListExpander.expand(ListExpander.withoutHidden(copy.elements), PreviewView::sampleRows, value);

        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null || element.id == null || Boolean.TRUE.equals(element.hidden)) continue;
            if (element.bind != null && element.bind.visible != null && real.containsKey(element.bind.visible) && !"true".equalsIgnoreCase(real.get(element.bind.visible))) continue;
            element.group = null;
            // The live value is unknown here, and a bound item often has no authored id
            if (element.bind != null && element.bind.item != null && !Ids.isResource(element.item)) element.item = "minecraft:stone";
            preview(element, value, real);
            element.bind = null;
            element.hidden = null;
            if (element.rowIndex == null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, value);
                if (element.tooltip != null) element.tooltip = Placeholders.replace(element.tooltip, value);
                if (element.placeholder != null) element.placeholder = Placeholders.replace(element.placeholder, value);
            }
            if (freePreviewSlot(element, copy)) element.action = null;
            if (element.action != null) {
                Function<String, String> shown = previewValues(element, copy, value);
                element.action.confirm = displayText(element.action.confirm, shown);
                element.action.confirmYes = displayText(element.action.confirmYes, shown);
                element.action.confirmNo = displayText(element.action.confirmNo, shown);
                // The preview toast names the target GUI. Everything else stays out, like in the player view.
                String target = element.action.type == ActionType.OPEN_GUI || element.action.type == ActionType.CALL ? element.action.ref : null;
                element.action = element.action.forPlayer();
                element.action.ref = target;
            }
            kept.add(element);
        }

        copy.elements = kept;
        StackLayout.apply(copy.elements);
        for (Element element : copy.elements) {
            element.stack = null;
            element.stackIn = null;
        }
        return copy;
    }
}
