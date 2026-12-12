package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Rules for GUIs a plugin ships: what survives a plugin update, and what an admin may change at all.
 * Everything compares JSON trees of {@link GuiCodec#copy copies}, so a null a hand-edited file holds and the default it stands for are the same.
 */
public final class ProvidedGuiMerge {
    public static final String LOCKED = "mygui.validation.locked";

    private static final Map<String, List<String>> GROUP_FIELDS = Map.of(
            EditPolicy.TEXT, List.of("text", "tooltip", "placeholder"),
            EditPolicy.STYLE, List.of("style"),
            EditPolicy.LAYOUT, List.of("rect"),
            EditPolicy.SOUNDS, List.of("hoverSound", "clickSound"),
            EditPolicy.ANIM, List.of("anim"),
            EditPolicy.HIDE, List.of("hidden"));
    /** Top-level fields that can be released. Anything else on the GUI, like size and refresh, stays the plugin's. */
    private static final List<String> GUI_FIELDS = List.of(EditPolicy.TITLE, EditPolicy.BACKGROUND);
    /** Only sorts elements in the editor, players never see it. */
    private static final String FREE_FIELD = "group";

    /** What an update dropped, in the admin's language through {@code key} and readable for the log through {@code text}. */
    public record Note(String key, List<String> args, String text) {
        public static Note of(String key, String text, String... args) {
            return new Note(key, List.of(args), text);
        }
    }

    public record Result(GuiDefinition gui, List<Note> notes) {}

    private ProvidedGuiMerge() {}

    /**
     * Three-way merge starting from {@code newBase}. Only what the new policy releases and {@code current} changed against {@code oldBase} stays.
     * Elements with the custom prefix stay while they fit a zone of {@code newBase}, behind the plugin's elements.
     */
    public static Result merge(GuiDefinition oldBase, GuiDefinition current, GuiDefinition newBase) {
        GuiDefinition base = GuiCodec.copy(newBase);
        GuiDefinition old = oldBase == null ? base : GuiCodec.copy(oldBase);
        GuiDefinition now = current == null ? old : GuiCodec.copy(current);
        EditPolicy policy = base.editPolicy;
        List<Note> notes = new ArrayList<>();

        JsonObject out = GuiCodec.toTree(base);
        JsonObject oldTree = GuiCodec.toTree(old), nowTree = GuiCodec.toTree(now);
        for (String field : GUI_FIELDS) {
            if (same(nowTree.get(field), oldTree.get(field))) continue;
            if (EditPolicy.allowsGui(policy, field)) put(out, field, nowTree.get(field));
            else notes.add(Note.of("mygui.update.gui_not_released", "GUI " + field + ": the admin's change was dropped, the plugin no longer releases it", field));
        }
        for (String field : guiLockedFields(nowTree)) {
            if (!same(nowTree.get(field), oldTree.get(field))) notes.add(Note.of("mygui.update.gui_plugin_only", "GUI " + field + ": the admin's change was dropped, only the plugin sets it", field));
        }

        Map<String, JsonObject> oldElements = trees(old), nowElements = trees(now), baseElements = trees(base);
        JsonArray elements = new JsonArray();
        for (var entry : baseElements.entrySet()) {
            elements.add(mergeElement(entry.getKey(), entry.getValue(), oldElements.get(entry.getKey()), nowElements.get(entry.getKey()), policy, notes));
        }

        Map<String, Element> customs = new LinkedHashMap<>();
        if (now.elements != null) {
            for (Element element : now.elements)
                if (element != null && isCustom(element.id)) customs.putIfAbsent(element.id, element);
        }
        for (var entry : nowElements.entrySet()) {
            String id = entry.getKey();
            if (baseElements.containsKey(id) || isCustom(id)) continue;
            JsonObject before = oldElements.get(id);
            if (before == null) notes.add(Note.of("mygui.update.not_custom", "Element " + id + ": not part of the plugin's file and without the custom prefix, dropped", id));
            else if (!same(before, entry.getValue())) notes.add(Note.of("mygui.update.removed", "Element " + id + ": the plugin removed it, the admin's changes went with it", id));
        }
        dropUnfitting(customs, base, notes);
        for (String id : customs.keySet()) elements.add(nowElements.get(id));

        out.add("elements", elements);
        return new Result(GuiCodec.GSON.fromJson(out, GuiDefinition.class), notes);
    }

    private static JsonObject mergeElement(String id, JsonObject base, JsonObject old, JsonObject now, EditPolicy policy, List<Note> notes) {
        if (now == null) {
            if (old != null) notes.add(Note.of("mygui.update.restored", "Element " + id + ": missing from the admin's version, the plugin's is back", id));
            return base;
        }
        if (old == null) {
            if (!same(now, base)) notes.add(Note.of("mygui.update.replaced", "Element " + id + ": the plugin added this id, it replaces the element that had it", id));
            return base;
        }
        for (var group : GROUP_FIELDS.entrySet()) {
            for (String field : group.getValue()) {
                if (same(now.get(field), old.get(field))) continue;
                if (EditPolicy.allows(policy, id, group.getKey())) put(base, field, now.get(field));
                else notes.add(Note.of("mygui.update.not_released", "Element " + id + ": change to " + field + " dropped, the plugin doesn't release " + group.getKey(), id, field));
            }
        }
        if (!same(function(now), function(old))) notes.add(Note.of("mygui.update.function", "Element " + id + ": change to its function dropped, only the plugin sets that", id));
        return base;
    }

    /** Parents can depend on each other, so this repeats until nothing more goes. */
    private static void dropUnfitting(Map<String, Element> customs, GuiDefinition base, List<Note> notes) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (var it = customs.entrySet().iterator(); it.hasNext(); ) {
                Element element = it.next().getValue();
                boolean zone = insideZone(element, base);
                if (zone && parentAllowed(element, base, customs.keySet())) continue;
                notes.add(Note.of(zone ? "mygui.update.parent_gone" : "mygui.update.zone_gone", "Element " + element.id + ": " + (zone ? "the element it was placed in is gone" : "no longer inside a zone") + ", dropped", element.id));
                it.remove();
                changed = true;
            }
        }
    }

    /**
     * What {@code submitted} changes that {@code policy} doesn't allow, one issue per element.
     *
     * @param policy null releases nothing
     */
    public static List<ValidationIssue> violations(GuiDefinition base, EditPolicy policy, GuiDefinition submitted) {
        GuiDefinition baseCopy = GuiCodec.copy(base);
        GuiDefinition sent = GuiCodec.copy(submitted);
        List<ValidationIssue> out = new ArrayList<>();

        JsonObject baseTree = GuiCodec.toTree(baseCopy), sentTree = GuiCodec.toTree(sent);
        boolean guiChanged = false;
        for (String field : GUI_FIELDS)
            if (!EditPolicy.allowsGui(policy, field) && !same(baseTree.get(field), sentTree.get(field))) guiChanged = true;
        Set<String> fields = new HashSet<>(guiLockedFields(baseTree));
        fields.addAll(guiLockedFields(sentTree));
        for (String field : fields) if (!same(baseTree.get(field), sentTree.get(field))) guiChanged = true;
        if (guiChanged) out.add(new ValidationIssue(null, LOCKED));

        Map<String, JsonObject> baseElements = trees(baseCopy);
        Set<String> customIds = new HashSet<>();
        Set<String> seen = new HashSet<>();
        List<String> sentOrder = new ArrayList<>();
        for (Element element : sent.elements) if (element != null && isCustom(element.id)) customIds.add(element.id);
        for (Element element : sent.elements) {
            if (element == null) continue;
            String id = element.id;
            JsonObject before = id == null ? null : baseElements.get(id);
            boolean locked;
            if (id == null || !seen.add(id)) locked = true;
            else if (before == null) locked = !isCustom(id) || !insideZone(element, baseCopy) || !parentAllowed(element, baseCopy, customIds);
            else locked = changesLocked(id, before, tree(element), policy);
            if (locked) out.add(new ValidationIssue(id, LOCKED));
            if (before != null) sentOrder.add(id);
        }
        for (String id : baseElements.keySet()) if (!seen.contains(id)) out.add(new ValidationIssue(id, LOCKED));

        // Layers decide what covers what, and an update puts the plugin's order back anyway
        List<String> baseOrder = new ArrayList<>(baseElements.keySet());
        baseOrder.retainAll(sentOrder);
        for (int i = 0; i < Math.min(baseOrder.size(), sentOrder.size()); i++) {
            if (!baseOrder.get(i).equals(sentOrder.get(i))) {
                out.add(new ValidationIssue(sentOrder.get(i), LOCKED));
                break;
            }
        }
        return out;
    }

    private static boolean changesLocked(String id, JsonObject before, JsonObject after, EditPolicy policy) {
        for (var group : GROUP_FIELDS.entrySet()) {
            if (EditPolicy.allows(policy, id, group.getKey())) continue;
            for (String field : group.getValue()) if (!same(before.get(field), after.get(field))) return true;
        }
        return !same(function(before), function(after));
    }

    /** Checks a plugin's file: a null-tolerant list of readable problems. */
    public static List<String> checkBundle(GuiDefinition gui, String namespace) {
        List<String> out = new ArrayList<>();
        if (gui == null) return List.of("No GUI");
        if (gui.id == null || !gui.id.startsWith(namespace + "-")) out.add("The GUI id must start with " + namespace + "-: " + gui.id);
        if (gui.elements != null) {
            for (Element element : gui.elements)
                if (element != null && isCustom(element.id)) out.add("Element " + element.id + ": " + EditPolicy.CUSTOM_PREFIX + " is reserved for elements an admin adds");
        }
        EditPolicy policy = gui.editPolicy;
        if (policy == null) return out;
        checkGroups(policy.gui, EditPolicy.GUI_GROUPS, "editPolicy.gui", out);
        checkGroups(policy.defaults, EditPolicy.ELEMENT_GROUPS, "editPolicy.defaults", out);
        if (policy.elements != null) {
            for (var entry : policy.elements.entrySet()) {
                if (gui.find(entry.getKey()).isEmpty()) out.add("editPolicy.elements names an unknown element: " + entry.getKey());
                checkGroups(entry.getValue(), EditPolicy.ELEMENT_GROUPS, "editPolicy.elements." + entry.getKey(), out);
            }
        }
        if (policy.zones != null) {
            for (String zone : policy.zones) {
                if (gui.find(zone).isEmpty()) out.add("editPolicy.zones names an unknown element: " + zone);
                // The server checks added elements against the plugin's rectangle, so a moved zone would accept what the save then rejects
                else if (EditPolicy.allows(policy, zone, EditPolicy.LAYOUT)) out.add("editPolicy: zone " + zone + " must not release layout");
            }
        }
        return out;
    }

    private static void checkGroups(List<String> groups, Set<String> known, String where, List<String> out) {
        if (groups == null) return;
        // Set.of throws on null
        for (String group : groups)
            if (group == null || !known.contains(group)) out.add(where + " names an unknown group: " + group);
    }

    private static boolean isCustom(String id) {
        return id != null && id.startsWith(EditPolicy.CUSTOM_PREFIX);
    }

    private static boolean insideZone(Element element, GuiDefinition base) {
        EditPolicy policy = base.editPolicy;
        if (element.rect == null || policy == null || policy.zones == null) return false;
        for (String zoneId : policy.zones) {
            Rect zone = base.find(zoneId).map(found -> found.rect).orElse(null);
            // Long math like EditLocks.inside: a hand-edited zone can extend past Integer.MAX_VALUE, where right() wraps.
            if (zone != null && element.rect.x >= zone.x && element.rect.y >= zone.y
                    && (long) element.rect.x + element.rect.w <= (long) zone.x + zone.w
                    && (long) element.rect.y + element.rect.h <= (long) zone.y + zone.h) return true;
        }
        return false;
    }

    /** A child of a plugin's list would become part of its row template, so that's off limits. */
    private static boolean parentAllowed(Element element, GuiDefinition base, Set<String> customs) {
        if (element.parent == null || customs.contains(element.parent)) return true;
        return base.find(element.parent).filter(parent -> !ListExpander.isList(parent)).isPresent();
    }

    private static List<String> guiLockedFields(JsonObject gui) {
        List<String> out = new ArrayList<>();
        for (String key : gui.keySet()) {
            if (!GUI_FIELDS.contains(key) && !List.of("schema", "id", "elements", "editPolicy").contains(key)) out.add(key);
        }
        return out;
    }

    private static Map<String, JsonObject> trees(GuiDefinition gui) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (gui.elements == null) return out;
        for (Element element : gui.elements)
            if (element != null && element.id != null) out.putIfAbsent(element.id, tree(element));
        return out;
    }

    private static JsonObject tree(Element element) {
        JsonObject tree = GuiCodec.GSON.toJsonTree(element).getAsJsonObject();
        if (tree.has("hidden") && !Boolean.TRUE.equals(element.hidden)) tree.remove("hidden");
        return tree;
    }

    /** Everything no group can release: action, bind, type, parent and any field added later, so a new field starts out locked. */
    private static JsonObject function(JsonObject element) {
        JsonObject out = element.deepCopy();
        GROUP_FIELDS.values().forEach(fields -> fields.forEach(out::remove));
        out.remove(FREE_FIELD);
        return out;
    }

    private static boolean same(JsonElement a, JsonElement b) {
        return Objects.equals(a, b);
    }

    private static void put(JsonObject target, String field, JsonElement value) {
        if (value == null) target.remove(field);
        else target.add(field, value);
    }
}
