package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.ValueContext;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.StackLayout;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The GUI a player is allowed to see. Resolves placeholders and expands dynamic list rows.
 * Command text, template names and permission nodes are removed so a modified client cannot read them.
 * {@code confirm} stays, because the client has to show it.
 */
public final class PlayerView {
    static final long LOG_GAP_NANOS = 60_000_000_000L;
    /** Last log time per problem and source, so a broken source warns once a minute instead of on every view. */
    static final Map<String, Long> lastLog = new HashMap<>();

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
        return of(gui, player, denied, bridge, dataSources, null, Map.of(), outListData);
    }

    /**
     * @param extensions answers {@code {ext:…}}, may be null
     * @param params     the open GUI's parameters, for {@code {param.…}} and list sources
     */
    public static GuiDefinition of(GuiDefinition gui, UUID player, Predicate<Element> denied,
                                   PlatformBridge bridge, DataSourceRegistry dataSources, ExtensionRegistry extensions,
                                   Map<String, String> params, Map<String, List<Map<String, String>>> outListData) {
        return of(gui, player, denied, bridge, dataSources, extensions, params, outListData, null);
    }

    /**
     * @param outBindDisabled ids greyed out by {@code bind.enabled} alone, so clicks on them stay refused even when
     *                        {@code whenDenied} greys an element too. May be null.
     */
    static GuiDefinition of(GuiDefinition gui, UUID player, Predicate<Element> denied,
                            PlatformBridge bridge, DataSourceRegistry dataSources, ExtensionRegistry extensions,
                            Map<String, String> params, Map<String, List<Map<String, String>>> outListData,
                            Set<String> outBindDisabled) {
        GuiDefinition copy = GuiCodec.copy(gui);
        copy.editPolicy = null;
        if (copy.elements == null) return copy;
        Function<String, String> scalar = key -> Placeholders.GUI_ID.equals(key) ? gui.id : resolveScalar(player, key, bridge, params, extensions);
        Map<String, List<Map<String, String>>> listData = outListData != null ? outListData : new HashMap<>();

        if (bridge != null && copy.title != null) {
            copy.title = Placeholders.replace(copy.title, scalar);
        }

        // Before expanding: a list bound away has no rows and its source isn't asked. Row copies decide per row below.
        for (Element element : copy.elements) {
            if (element == null || element.bind == null || element.bind.visible == null) continue;
            if (ListExpander.isList(copy.find(element.parent).orElse(null))) continue;
            if (!isVisible(scalar.apply(element.bind.visible))) element.hidden = true;
        }

        List<Element> expanded = ListExpander.expand(ListExpander.withoutHidden(copy.elements),
                scroll -> {
                    List<Map<String, String>> rows = fetchRows(new ValueContext(player, params), scroll, dataSources, bridge);
                    listData.put(scroll.id, rows);
                    return rows;
                },
                scalar);

        // Filter and sanitize elements for player
        List<Element> kept = new ArrayList<>();
        for (Element element : expanded) {
            // A hand-edited file can get here with holes. The copy above already filled in rect and type.
            if (element == null || element.id == null || Boolean.TRUE.equals(element.hidden)) continue;
            element.group = null;
            // Only the server sets them, a hand-edited file can hold anything
            element.disabled = null;
            element.selected = null;
            element.count = null;
            Element.Bindings bind = element.bind;
            element.bind = null;
            element.hidden = null;
            Function<String, String> bound = element.rowIndex == null ? scalar : rowResolver(element, listData, scalar);
            if (element.rowIndex != null && bind != null && bind.visible != null && !isVisible(bound.apply(bind.visible))) continue;

            // Row copies are already resolved during expansion
            if (element.rowIndex == null && bridge != null) {
                if (element.text != null) element.text = Placeholders.replace(element.text, scalar);
                if (element.tooltip != null) element.tooltip = Placeholders.replaceTooltip(element.tooltip, scalar);
                if (element.placeholder != null) element.placeholder = Placeholders.replace(element.placeholder, scalar);
            }

            // After the placeholders, so a value is data and never read again
            if (bind != null) applyBind(element, bind, bound);
            // Only applyBind can have set it so far, so this marks the bind-disabled elements for the click check
            if (outBindDisabled != null && Boolean.TRUE.equals(element.disabled)) outBindDisabled.add(element.id);
            // A free slot holds nothing a handler could work on
            if (isFreeSlot(element, copy, listData)) element.action = null;
            else if (element.action != null) {
                // The client shows these. Row and scalar values are filled here, {input.…} stays for the client.
                element.action.confirm = displayText(element.action.confirm, bound);
                element.action.confirmYes = displayText(element.action.confirmYes, bound);
                element.action.confirmNo = displayText(element.action.confirmNo, bound);
            }

            boolean blocked = denied != null && denied.test(element);
            String mode = element.action == null ? null : CommandText.whenDenied(element.action.whenDenied);
            if (blocked && "hidden".equals(mode)) continue;
            if (blocked && "disabled".equals(mode)) element.disabled = true;
            stripCommands(element);
            // The target id is only there for the client's menu-key hint. A player who may not open it doesn't learn it.
            if (blocked && element.action != null) element.action.ref = null;
            kept.add(element);
        }

        copy.elements = kept;
        // After everything that can leave an element out, so what is left closes up
        StackLayout.apply(copy.elements);
        for (Element element : copy.elements) {
            element.stack = null;
            element.stackIn = null;
            // After expansion: players get finished rows, not the data source behind them
            element.list = null;
        }
        return copy;
    }

    private static boolean isFreeSlot(Element element, GuiDefinition gui, Map<String, List<Map<String, String>>> listData) {
        if (element.rowIndex == null || element.action == null) return false;
        Element list = gui.find(element.parent).orElse(null);
        if (list == null || list.list == null || list.list.slots == null) return false;
        List<Map<String, String>> rows = listData.get(element.parent);
        return rows != null && element.rowIndex >= 0 && element.rowIndex < rows.size() && rows.get(element.rowIndex).isEmpty();
    }

    /** Fails closed, because a missing value must not reveal or enable anything. */
    private static boolean isVisible(String value) {
        return "true".equalsIgnoreCase(value);
    }

    private static Function<String, String> rowResolver(Element element, Map<String, List<Map<String, String>>> listData, Function<String, String> scalar) {
        List<Map<String, String>> rows = listData.get(element.parent);
        Map<String, String> row = rows != null && element.rowIndex >= 0 && element.rowIndex < rows.size() ? rows.get(element.rowIndex) : Map.of();
        return key -> Placeholders.isRow(key) ? row.getOrDefault(key.substring(4), "") : scalar.apply(key);
    }

    /** Null means no answer: the authored value stays. A field type that doesn't fit is ignored, a hand-edited file can hold one. */
    private static void applyBind(Element e, Element.Bindings bind, Function<String, String> values) {
        boolean slider = e.type == ElementType.SLIDER || e.type == ElementType.PROGRESS;
        if (slider || (e.type == ElementType.TEXT_INPUT && InputRules.INTEGER.equals(e.inputType))) {
            Double min = bind.min == null ? null : number(values.apply(bind.min));
            Double max = bind.max == null ? null : number(values.apply(bind.max));
            double newMin = min != null ? min : InputRules.min(e), newMax = max != null ? max : InputRules.max(e);
            // An empty range would break the slider, so both stay as authored
            if ((min != null || max != null) && newMin < newMax) {
                e.min = newMin;
                e.max = newMax;
            }
        }
        if (bind.value != null) {
            String value = values.apply(bind.value);
            switch (e.type) {
                case SLIDER, PROGRESS -> {
                    Double number = number(value);
                    if (number != null) e.value = number;
                }
                case TOGGLE -> {
                    if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) e.checked = Boolean.parseBoolean(value);
                }
                case TEXT_INPUT -> {
                    if (value != null) e.text = shortened(Placeholders.clean(value));
                }
                default -> { }
            }
            // The client applies what the server kept for this player to persist fields only, and the bound value wins
            if (e.type == ElementType.SLIDER || e.type == ElementType.TOGGLE || e.type == ElementType.TEXT_INPUT) e.persist = null;
        }
        if (bind.item != null && e.type == ElementType.ITEM) {
            String item = values.apply(bind.item);
            if (item != null) e.item = Ids.isResource(item) ? item : null;
        }
        if (bind.icon != null && (e.type == ElementType.BUTTON || e.type == ElementType.IMAGE)) {
            String icon = values.apply(bind.icon);
            if (Ids.isHash(icon)) e.style().icon = icon;
        }
        if (bind.selected != null && bind.selects(values.apply(bind.selected))) e.selected = true;
        if (bind.count != null && e.type == ElementType.ITEM) e.count = Element.Bindings.shownCount(values.apply(bind.count));
        if (bind.enabled != null && e.type.isClickable() && !isVisible(values.apply(bind.enabled))) e.disabled = true;
        if (bind.variant != null) {
            String variant = values.apply(bind.variant);
            if (variant != null) e.style().variant = Style.VARIANTS.contains(variant) ? variant : null;
        }
    }

    private static String shortened(String text) {
        return Placeholders.clip(text, Limits.MAX_TEXT_LENGTH);
    }

    /** Null and text without placeholders stay as written, so a confirm dialog can still hold {input.…}. */
    private static String displayText(String text, Function<String, String> values) {
        if (!Placeholders.hasPlaceholders(text)) return text;
        return Placeholders.replace(text, values);
    }

    private static Double number(String text) {
        if (text == null) return null;
        try {
            double parsed = Double.parseDouble(text.trim());
            return Double.isNaN(parsed) || Math.abs(parsed) > InputRules.MAX_BOUND ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Rows of a list scroll. A failing source shows an empty list instead of breaking the GUI. The copy is what clicks
     * read later, so it holds no holes and a plugin can't change it afterwards.
     */
    private static List<Map<String, String>> fetchRows(ValueContext context, Element scroll, DataSourceRegistry dataSources, PlatformBridge bridge) {
        if (dataSources == null || scroll.list.source == null) return List.of();
        Optional<DataSource> source = dataSources.get(scroll.list.source);
        if (source.isEmpty()) return List.of();
        int limit = scroll.list.limit != null ? Math.clamp(scroll.list.limit, 1, Limits.MAX_LIST_LIMIT) : 10;
        long start = System.nanoTime();
        try {
            List<Map<String, String>> rows = source.get().fetch(context, limit);
            if (rows == null) return List.of();
            List<Map<String, String>> copy = new ArrayList<>();
            for (Map<String, String> row : rows) {
                if (copy.size() >= Limits.MAX_LIST_LIMIT) break;
                if (row == null) continue;
                Map<String, String> clean = new HashMap<>();
                row.forEach((key, value) -> {
                    if (key != null && value != null) clean.put(key, Placeholders.clip(value, Limits.MAX_TEXT_LENGTH));
                });
                copy.add(Map.copyOf(clean));
            }
            if (scroll.list.slots == null) return copy;
            return ListExpander.inSlots(copy, scroll.list.slots, slot -> {
                if (bridge != null && mayLog("slot " + scroll.list.source))
                    bridge.logger().warning("Data source " + scroll.list.source + " returned a row without a free slot: " + slot);
            });
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            if (bridge != null && mayLog("fail " + scroll.list.source))
                bridge.logger().warning("Data source " + scroll.list.source + " failed: " + e);
            return List.of();
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > ExtensionRegistry.SLOW_MS && bridge != null && mayLog("slow " + scroll.list.source))
                bridge.logger().warning("Data source " + scroll.list.source + " took " + ms + " ms on the main thread.");
        }
    }

    /** A source can fail for every player several times a second, one line a minute says the same. */
    private static boolean mayLog(String what) {
        long now = System.nanoTime();
        Long last = lastLog.get(what);
        if (last != null && now - last < LOG_GAP_NANOS) return false;
        lastLog.put(what, now);
        return true;
    }

    /** Every action kind, because a hand-edited file can put a command on a close button too. */
    private static void stripCommands(Element element) {
        if (element.action != null) element.action = element.action.forPlayer();
    }

    /** Like {@link #resolveScalar(UUID, String, PlatformBridge)}, also for {@code {param.x}} and {@code {ext:ns.key}}. An unknown parameter is empty text. */
    public static String resolveScalar(UUID player, String key, PlatformBridge bridge, Map<String, String> params, ExtensionRegistry extensions) {
        if (key == null || bridge == null) return null;
        Map<String, String> known = params == null ? Map.of() : params;
        if (Placeholders.isParam(key)) return known.getOrDefault(Placeholders.paramKey(key), "");
        if (Placeholders.isExt(key)) return extensions == null ? null : extensions.value(key, new ValueContext(player, known));
        return resolveScalar(player, key, bridge);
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
                return val == null ? "" : Placeholders.clip(val, Limits.MAX_TEXT_LENGTH);
            }
            return "";
        }
        return null;
    }
}
