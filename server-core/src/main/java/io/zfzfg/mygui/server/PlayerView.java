package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The GUI a player is allowed to see. Resolves placeholders and expands dynamic list rows.
 * Command text, template names and permission nodes are removed so a modified client cannot read them.
 * {@code confirm} stays, because the client has to show it.
 */
public final class PlayerView {
    private PlayerView() {}

    /** Overload without live data resolution. */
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

        if (bridge != null && copy.title != null) {
            copy.title = Placeholders.replace(copy.title, key -> resolveScalar(player, key, bridge));
        }

        List<Element> expanded = ListExpander.expand(copy.elements,
                scroll -> {
                    List<Map<String, String>> rows = fetchRows(player, scroll, dataSources, bridge);
                    if (outListData != null) outListData.put(scroll.id, rows);
                    return rows;
                },
                key -> resolveScalar(player, key, bridge));

        // Filter and sanitize elements for player
        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            if (element == null) continue;
            element.group = null;

            // Row copies are already resolved during expansion
            if (element.rowIndex == null && bridge != null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, key -> resolveScalar(player, key, bridge));
                if (element.tooltip != null) element.tooltip = Placeholders.replace(element.tooltip, key -> resolveScalar(player, key, bridge));
                if (element.placeholder != null) element.placeholder = Placeholders.replace(element.placeholder, key -> resolveScalar(player, key, bridge));
            }

            boolean blocked = denied != null && denied.test(element);
            String mode = element.action == null ? null : element.action.whenDenied;
            if (blocked && "hidden".equals(mode)) continue;
            if (blocked && "disabled".equals(mode)) element.disabled = true;
            stripCommands(element);
            kept.add(element);
        }

        copy.elements = kept;
        return copy;
    }

    /** Rows of a list scroll. A failing data source shows an empty list instead of breaking the GUI. */
    private static List<Map<String, String>> fetchRows(UUID player, Element scroll, DataSourceRegistry dataSources, PlatformBridge bridge) {
        if (dataSources == null || scroll.list.source == null) return List.of();
        Optional<DataSource> source = dataSources.get(scroll.list.source);
        if (source.isEmpty()) return List.of();
        int limit = scroll.list.limit != null ? Math.clamp(scroll.list.limit, 1, Limits.MAX_LIST_LIMIT) : 10;
        try {
            List<Map<String, String>> rows = source.get().fetch(player, limit);
            return rows == null ? List.of() : rows;
        } catch (RuntimeException e) {
            if (bridge != null) bridge.logger().warning("Data source " + scroll.list.source + " failed: " + e);
            return List.of();
        }
    }

    /** Keeps the action kind and confirm text for the client; the command, template and permission stay on the server. */
    private static void stripCommands(Element element) {
        if (element.action != null && element.action.type != null
                && (element.action.type.isRun() || element.action.type == ActionType.OPEN_URL)) {
            Action view = new Action();
            view.type = element.action.type;
            view.confirm = element.action.confirm;
            element.action = view;
        }
    }

    /**
     * Value of a non-row placeholder for one player, or {@code null} to keep the text as written.
     */
    public static String resolveScalar(UUID player, String key, PlatformBridge bridge) {
        if (key == null || bridge == null) return null;
        if ("online".equals(key)) return String.valueOf(bridge.onlineCount());
        if ("max_players".equals(key)) return String.valueOf(bridge.maxPlayers());
        if ("player".equals(key)) return player != null ? bridge.name(player) : "Player";
        if ("world".equals(key)) return player != null ? bridge.playerWorld(player) : "world";
        if ("tps".equals(key)) return String.format(Locale.ROOT, "%.1f", bridge.tps());
        if ("ping".equals(key)) return player != null ? String.valueOf(bridge.playerPing(player)) : "0";
        if (Placeholders.isSupportedStat(key)) {
            return String.valueOf(player != null ? bridge.playerStatistic(player, key.substring(5)) : 0L);
        }
        if (Placeholders.isPapi(key)) {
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
