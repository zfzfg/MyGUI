package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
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
        return element.rowIndex >= 0 && element.rowIndex < rows.size() && rows.get(element.rowIndex).isEmpty();
    }

    /** The sample row behind a row copy, or empty when there is none. */
    private static Map<String, String> sampleRow(Element element, GuiDefinition gui) {
        if (element.rowIndex == null) return Map.of();
        Element parent = gui.find(element.parent).orElse(null);
        if (parent == null || parent.list == null || element.rowIndex < 0) return Map.of();
        List<Map<String, String>> rows = sampleRows(parent);
        return element.rowIndex < rows.size() ? rows.get(element.rowIndex) : Map.of();
    }

    /** Row copies read the sample row. Other placeholders use the preview values, and {input.…} stays. */
    private static Function<String, String> previewValues(Element element, GuiDefinition gui, Function<String, String> value) {
        if (element.rowIndex == null) return value;
        Map<String, String> data = sampleRow(element, gui);
        return key -> Placeholders.isRow(key) ? data.getOrDefault(key.substring(4), "") : value.apply(key);
    }

    private static String displayText(String text, Function<String, String> values) {
        if (!Placeholders.hasPlaceholders(text)) return text;
        return Placeholders.replace(text, values);
    }

    /**
     * A sample text says nothing about a state, so only real values can grey an element out.
     * A sample row is real sample data for the fields it holds, so row binds read it like the player view.
     */
    private static void preview(Element element, GuiDefinition gui, Function<String, String> value, Map<String, String> real) {
        element.disabled = null;
        element.selected = null;
        element.count = null;
        Element.Bindings bind = element.bind;
        if (bind == null) return;
        Function<String, String> bound = previewValues(element, gui, value);
        if (bind.count != null) element.count = Element.Bindings.shownCount(bound.apply(bind.count));
        if (bind.value != null && real.containsKey(bind.value)) previewValue(element, real.get(bind.value));
        if (bind.selected != null && bind.selects(bound.apply(bind.selected))) element.selected = true;
        if (bind.enabled != null && known(bind.enabled, element, gui, real)
                && !"true".equalsIgnoreCase(bound.apply(bind.enabled))) element.disabled = true;
        if (bind.variant != null && real.containsKey(bind.variant)) {
            String variant = real.get(bind.variant);
            if (variant != null) element.style().variant = Style.VARIANTS.contains(variant) ? variant : null;
        }
        // Like the player view: a missing or invalid icon keeps the authored one, an invalid item is cleared to the stone placeholder.
        if (bind.icon != null && (element.type == ElementType.BUTTON || element.type == ElementType.IMAGE)
                && real.containsKey(bind.icon) && Ids.isHash(real.get(bind.icon))) element.style().icon = real.get(bind.icon);
        if (bind.item != null && element.type == ElementType.ITEM && real.containsKey(bind.item))
            element.item = Ids.isResource(real.get(bind.item)) ? real.get(bind.item) : "minecraft:stone";
    }

    /** A real value, or a field the sample row actually holds. A missing sample field says nothing. */
    private static boolean known(String key, Element element, GuiDefinition gui, Map<String, String> real) {
        return real.containsKey(key) || (Placeholders.isRow(key) && sampleRow(element, gui).containsKey(key.substring(4)));
    }

    /** The range stays as authored, a preview only has to look right. Invalid results keep the authored value, as the server would. */
    private static void previewValue(Element element, String value) {
        switch (element.type) {
            case SLIDER, PROGRESS -> {
                Double number = number(value);
                if (number != null) element.value = number;
            }
            case TOGGLE -> {
                if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) element.checked = Boolean.parseBoolean(value);
            }
            case TEXT_INPUT -> element.text = value;
            default -> { }
        }
    }

    /** Like the player view: NaN and values past the bound stay unset, so the authored value stands. */
    private static Double number(String text) {
        if (text == null) return null;
        try {
            double parsed = Double.parseDouble(text.strip());
            return Double.isNaN(parsed) || Math.abs(parsed) > InputRules.MAX_BOUND ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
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

        // Like the player view: an element bound away by a real value is hidden before expanding, so its stack
        // members and scroll children go with it. Row copies still decide per row below.
        for (Element element : copy.elements) {
            if (element == null || element.bind == null || element.bind.visible == null) continue;
            if (ListExpander.isList(copy.find(element.parent).orElse(null))) continue;
            if (real.containsKey(element.bind.visible) && !"true".equalsIgnoreCase(real.get(element.bind.visible))) element.hidden = true;
        }

        List<Element> expanded = ListExpander.expand(ListExpander.withoutHidden(copy.elements), PreviewView::sampleRows, value);

        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null || element.id == null || Boolean.TRUE.equals(element.hidden)) continue;
            if (element.bind != null && element.bind.visible != null && known(element.bind.visible, element, copy, real)
                    && !"true".equalsIgnoreCase(previewValues(element, copy, value).apply(element.bind.visible))) continue;
            element.group = null;
            // The live value is unknown here, and a bound item often has no authored id
            if (element.bind != null && element.bind.item != null && !Ids.isResource(element.item)) element.item = "minecraft:stone";
            preview(element, copy, value, real);
            element.bind = null;
            element.hidden = null;
            if (element.rowIndex == null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, value);
                if (element.tooltip != null) element.tooltip = Placeholders.replaceTooltip(element.tooltip, value);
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
