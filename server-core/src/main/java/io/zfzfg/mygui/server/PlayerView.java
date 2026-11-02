package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The GUI a player is allowed to see. Resolves placeholders and expands dynamic list rows.
 * Command text, template names and permission nodes are removed so a modified client cannot read them.
 * {@code confirm} stays, because the client has to show it.
 */
public final class PlayerView {
    private PlayerView() {}

    /** Backwards-compatible overload without live data resolution. */
    public static GuiDefinition of(GuiDefinition gui, Predicate<Element> denied) {
        return of(gui, null, denied, null, null, null);
    }

    /**
     * Builds the complete PlayerView: expands dynamic lists, resolves placeholders and applies permission filters.
     *
     * @param denied element the player may not run. {@code whenDenied} then hides it or marks it disabled.
     * @param outListData optional map of scrollId -> list of row maps, populated for click handling and diffing.
     */
    public static GuiDefinition of(GuiDefinition gui, UUID player, Predicate<Element> denied,
                                   PlatformBridge bridge, DataSourceRegistry dataSources,
                                   Map<String, List<Map<String, String>>> outListData) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;

        // Resolve title placeholders
        if (bridge != null && copy.title != null) {
            copy.title = Placeholders.replace(copy.title, key -> resolveScalar(player, key, bridge));
        }

        // Expand dynamic list scroll elements
        List<Element> elements = new ArrayList<>(copy.elements);
        List<Element> expandedElements = new ArrayList<>();

        for (Element s : elements) {
            if (s.type == ElementType.SCROLL && s.list != null && s.list.source != null) {
                // Find all children belonging to this scroll element (the row template)
                List<Element> templateChildren = new ArrayList<>();
                for (Element child : elements) {
                    if (s.id.equals(child.parent)) {
                        templateChildren.add(child);
                    }
                }

                List<Map<String, String>> rows = List.of();
                if (dataSources != null) {
                    rows = dataSources.get(s.list.source)
                            .map(ds -> ds.fetch(player, s.list.limit != null ? s.list.limit : 10))
                            .orElse(List.of());
                }
                if (outListData != null) {
                    outListData.put(s.id, rows);
                }

                // Keep the scroll container itself
                expandedElements.add(s);

                // Generate rows
                int rowHeight = s.list.rowHeight != null ? s.list.rowHeight : 16;
                for (int i = 0; i < rows.size(); i++) {
                    Map<String, String> row = rows.get(i);
                    final int rowIndex = i;
                    for (Element tChild : templateChildren) {
                        Element clone = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(tChild), Element.class);
                        clone.id = deriveRowId(tChild.id, i);
                        clone.parent = s.id;
                        clone.rowIndex = rowIndex;
                        clone.rowTemplate = tChild.id;
                        clone.rect = new Rect(tChild.rect.x, tChild.rect.y + i * rowHeight, tChild.rect.w, tChild.rect.h);

                        Function<String, String> resolver = key -> {
                            if (Placeholders.isRow(key)) {
                                String field = key.substring(4);
                                return row.getOrDefault(field, "");
                            }
                            return resolveScalar(player, key, bridge);
                        };

                        if (clone.text != null) clone.text = Placeholders.replace(clone.text, resolver);
                        if (clone.tooltip != null) clone.tooltip = Placeholders.replace(clone.tooltip, resolver);
                        if (clone.placeholder != null) clone.placeholder = Placeholders.replace(clone.placeholder, resolver);

                        expandedElements.add(clone);
                    }
                }
            } else if (s.parent == null || elements.stream().noneMatch(p -> p.id.equals(s.parent) && p.type == ElementType.SCROLL && p.list != null)) {
                // Keep regular non-template elements
                expandedElements.add(s);
            }
        }

        // Filter and sanitize elements for player
        List<Element> kept = new ArrayList<>();
        for (Element element : expandedElements) {
            if (element == null) continue;
            element.group = null;

            // Resolve scalar placeholders on regular elements
            if (element.rowIndex == null && bridge != null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, key -> resolveScalar(player, key, bridge));
                if (element.tooltip != null) element.tooltip = Placeholders.replace(element.tooltip, key -> resolveScalar(player, key, bridge));
                if (element.placeholder != null) element.placeholder = Placeholders.replace(element.placeholder, key -> resolveScalar(player, key, bridge));
            }

            boolean blocked = denied != null && denied.test(element);
            String mode = element.action == null ? null : element.action.whenDenied;
            if (blocked && "hidden".equals(mode)) continue;
            if (blocked && "disabled".equals(mode)) element.disabled = true;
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

    /**
     * Builds a sample preview view for the editor ("preview as player").
     */
    public static GuiDefinition sample(GuiDefinition gui) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;

        if (copy.title != null) copy.title = Placeholders.preview(copy.title);

        List<Element> elements = new ArrayList<>(copy.elements);
        List<Element> expanded = new ArrayList<>();

        List<Map<String, String>> sampleRows = List.of(
                Map.of("rank", "1", "name", "Notch", "value", "100", "ping", "12ms", "world", "world"),
                Map.of("rank", "2", "name", "Jeb", "value", "85", "ping", "24ms", "world", "world"),
                Map.of("rank", "3", "name", "Alex", "value", "70", "ping", "35ms", "world", "world")
        );

        for (Element s : elements) {
            if (s.type == ElementType.SCROLL && s.list != null) {
                List<Element> templateChildren = new ArrayList<>();
                for (Element child : elements) {
                    if (s.id.equals(child.parent)) templateChildren.add(child);
                }

                int rowHeight = s.list.rowHeight != null ? s.list.rowHeight : 16;
                expanded.add(s);
                for (int i = 0; i < sampleRows.size(); i++) {
                    Map<String, String> row = sampleRows.get(i);
                    for (Element tChild : templateChildren) {
                        Element clone = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(tChild), Element.class);
                        clone.id = deriveRowId(tChild.id, i);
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

    public static String deriveRowId(String templateId, int rowIndex) {
        String suffix = "_" + rowIndex;
        if (templateId == null || templateId.isEmpty()) return "r" + suffix;
        int maxBaseLen = 32 - suffix.length();
        String base = templateId.length() > maxBaseLen ? templateId.substring(0, maxBaseLen) : templateId;
        return base + suffix;
    }

    public static String resolveScalar(UUID player, String key, PlatformBridge bridge) {
        if (key == null || bridge == null) return null;
        if ("online".equals(key)) return String.valueOf(bridge.onlineCount());
        if ("max_players".equals(key)) return String.valueOf(bridge.maxPlayers());
        if ("player".equals(key)) return player != null ? bridge.name(player) : "Player";
        if ("world".equals(key)) return player != null ? bridge.playerWorld(player) : "world";
        if ("tps".equals(key)) return String.format(Locale.ROOT, "%.1f", bridge.tps());
        if ("ping".equals(key)) return player != null ? String.valueOf(bridge.playerPing(player)) : "0";
        if (key.startsWith("stat:")) {
            String stat = key.substring(5);
            return String.valueOf(player != null ? bridge.playerStatistic(player, stat) : 0L);
        }
        if (key.startsWith("papi:")) {
            String identifier = key.substring(5);
            if (bridge.isPapiAvailable() && bridge.isPapiAllowed(identifier)) {
                String val = bridge.resolvePapi(player, identifier);
                return val == null ? "" : val;
            }
            return "";
        }
        return null;
    }
}
