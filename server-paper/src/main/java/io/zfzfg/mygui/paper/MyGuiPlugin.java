package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.ActionWhitelist;
import io.zfzfg.mygui.server.MyGuiServer;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public final class MyGuiPlugin extends JavaPlugin implements Listener {
    private MyGuiServer core;
    private Messages messages;
    private StatsCache statsCache;
    private List<String> allowedPapi = new ArrayList<>();
    /** A malformed {@code papi.allow} denies everything; kept apart from the list because an empty list means "allow all". */
    private boolean papiDenyAll;
    private static final int PAPI_CACHE_LIMIT = 2000;
    private static final long PAPI_CACHE_MS = 1500L;
    private final Map<String, PapiCacheEntry> papiCache = new ConcurrentHashMap<>();
    /** PlaceholderAPI is optional, so there is no compile-time reference. Looked up once, null when it is missing. */
    private Method papiMethod;
    private boolean papiLookedUp;

    /** A resolved placeholder with the wall-clock time it was resolved at. Package-private for tests. */
    record PapiCacheEntry(String value, long storedAt) {}

    /**
     * Fresh only while the clock moved forward less than the cache time. A step backwards
     * counts as elapsed, or the stale value stays served until the clock catches up.
     */
    static boolean papiFresh(long storedAt, long now) {
        return now >= storedAt && now - storedAt < PAPI_CACHE_MS;
    }

    static boolean papiExpired(long storedAt, long now) {
        return !papiFresh(storedAt, now);
    }

    @Override
    public void onEnable() {
        messages = new Messages(this);
        statsCache = new StatsCache(getLogger());
        core = new MyGuiServer(new PaperBridge(this), getDataFolder().toPath(), getPluginMeta().getVersion());
        // First, so plugins that depend on us find it even when loading data fails below
        getServer().getServicesManager().register(MyGuiApi.class, core.api(), this, ServicePriority.Normal);

        saveDefaultConfig();
        loadPapiConfig();

        if (!new File(getDataFolder(), "actions.yml").exists()) saveResource("actions.yml", false);
        try {
            List<String> problems = reload();
            if (!problems.isEmpty()) getLogger().warning("Problems while loading: " + problems);
        } catch (IOException | RuntimeException e) {
            // The plugin stays on: the command and the channel still work and the log names the problem
            getLogger().severe("Could not load data: " + e);
        }

        var messenger = getServer().getMessenger();
        messenger.registerOutgoingPluginChannel(this, Protocol.CHANNEL);
        messenger.registerIncomingPluginChannel(this, Protocol.CHANNEL, (channel, player, data) -> core.onPayload(player.getUniqueId(), data));

        getServer().getPluginManager().registerEvents(this, this);
        for (Player p : Bukkit.getOnlinePlayers()) core.onJoin(p.getUniqueId());

        MyGuiCommand command = new MyGuiCommand(this);
        PluginCommand cmd = getCommand("mygui");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }

        // Every tick, so a plugin's refresh shows at once. Idle sessions cost a time comparison.
        Bukkit.getScheduler().runTaskTimer(this, () -> core.tick(), 1L, 1L);

        // Stats cache background worker: refreshes every 60s
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> statsCache.refreshAsync(), 40L, 1200L);

        getLogger().info("MyGUI enabled: " + core.guis().size() + " GUI(s), " + core.actions().names().size() + " action(s)");
    }

    @Override
    public void onDisable() {
        if (core != null) getServer().getServicesManager().unregister(MyGuiApi.class, core.api());
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }

    /** The parsed {@code papi.allow}: the cleaned list, plus whether a malformed value denies everything. */
    record PapiAllow(List<String> allowed, boolean denyAll) {}

    private void loadPapiConfig() {
        applyPapiAllow(parsePapiAllow(getConfig(), getLogger()));
        papiCache.clear();
        papiLookedUp = false;
    }

    void applyPapiAllow(PapiAllow parsed) {
        this.allowedPapi = parsed.allowed();
        this.papiDenyAll = parsed.denyAll();
    }

    /**
     * Reads {@code papi.allow} from the raw value, not via {@code getStringList}: Bukkit reads a
     * scalar such as {@code allow: vault_eco_balance} as an empty list, which would silently mean
     * "allow all". A non-list value therefore denies every placeholder and warns, instead.
     * The same applies to a non-empty list whose entries are all unusable (non-strings or blank):
     * cleaning it would also leave the allow-all empty list. An empty list stays allow-all.
     */
    static PapiAllow parsePapiAllow(ConfigurationSection config, Logger logger) {
        Object raw = config.get("papi.allow");
        if (raw == null) return new PapiAllow(List.of(), false);
        if (!(raw instanceof List<?> list)) {
            logger.warning("papi.allow in config.yml is not a list (found: " + raw + "); denying all PlaceholderAPI placeholders. Use a YAML list or remove the entry.");
            return new PapiAllow(List.of(), true);
        }
        if (list.isEmpty()) return new PapiAllow(List.of(), false);
        List<String> cleaned = new ArrayList<>();
        for (Object entry : list) {
            if (entry instanceof String s && !s.isBlank()) cleaned.add(s.toLowerCase(Locale.ROOT).trim());
        }
        if (cleaned.isEmpty()) {
            logger.warning("papi.allow in config.yml has no usable entry (found: " + list + "); denying all PlaceholderAPI placeholders. Use a YAML list of identifier strings or remove the entry.");
            return new PapiAllow(List.of(), true);
        }
        return new PapiAllow(Collections.unmodifiableList(cleaned), false);
    }

    /**
     * Reads {@code providers.skip-install} from the raw value: Bukkit's {@code getStringList}
     * reads a scalar such as {@code skip-install: MyPlugin} as an empty list, which would install
     * and update that plugin's GUIs although the admin meant to skip them while building. A scalar
     * string therefore counts as that one plugin. In a list only string entries count, because
     * {@code getStringList} would stringify numbers and booleans into plugin names; every
     * non-string entry warns and is ignored, like a non-string scalar. A missing, blank or
     * empty value skips nothing.
     */
    static List<String> parseSkipInstall(ConfigurationSection config, Logger logger) {
        Object raw = config.get("providers.skip-install");
        if (raw == null) return List.of();
        if (raw instanceof String s) return s.isBlank() ? List.of() : List.of(s.trim());
        if (raw instanceof List<?> list) {
            List<String> names = new ArrayList<>();
            for (Object entry : list) {
                if (entry instanceof String s) names.add(s);
                else warnBadSkipInstall(logger, entry);
            }
            return Collections.unmodifiableList(names);
        }
        warnBadSkipInstall(logger, raw);
        return List.of();
    }

    private static void warnBadSkipInstall(Logger logger, Object found) {
        logger.warning("providers.skip-install in config.yml is not a list or a plugin name (found: " + found + "); ignoring it. Use a YAML list of plugin names or one plugin name.");
    }

    /**
     * Reads {@code server-name} from the raw value, not via {@code getString}: Bukkit's
     * {@code getString} stringifies any value, so {@code server-name: 123} became the
     * shown name "123" and {@code server-name: [a, b]} "[a, b]" instead of being
     * ignored. Only a string counts; any other value falls back to empty (the client
     * then shows "This server") and warns. A missing value stays empty.
     */
    static String parseServerName(ConfigurationSection config, Logger logger) {
        Object raw = config.get("server-name");
        if (raw == null) return "";
        if (raw instanceof String s) return s;
        logger.warning("server-name in config.yml is not a string (found: " + raw + "); ignoring it. Use a string or remove the entry.");
        return "";
    }

    /**
     * Reads {@code keys.allow-player-binds} from the raw value, not via {@code getBoolean}:
     * Bukkit returns the default for every non-boolean, so a quoted {@code 'true'} silently
     * stayed off with no hint why. Only a boolean counts; any other value falls back to
     * false and warns. A missing value stays false.
     */
    static boolean parsePlayerBinds(ConfigurationSection config, Logger logger) {
        Object raw = config.get("keys.allow-player-binds");
        if (raw == null) return false;
        if (raw instanceof Boolean b) return b;
        logger.warning("keys.allow-player-binds in config.yml is not a boolean (found: " + raw + "); treating it as false. Use true or false or remove the entry.");
        return false;
    }

    /** The parsed {@code actions.yml}: usable entries plus one {@code actions: <name>} problem per skipped entry. */
    record ParsedActions(Map<String, ActionWhitelist.Entry> entries, List<String> problems) {}

    /**
     * Reads {@code actions.yml} from the raw values, not via {@code getString}: Bukkit's
     * {@code getString} stringifies any scalar or list, so {@code permission: 123} became
     * the permission node "123", {@code command: [eco, give]} the command "[eco, give]" and
     * {@code command: 42} the command "42", none of them reported. A field therefore only
     * counts when its YAML value is a string; any non-string value among {@code command},
     * {@code as}, {@code permission} and {@code description} skips the whole entry and
     * reports it like other invalid entries. Missing fields keep their previous meaning.
     */
    static ParsedActions parseActions(ConfigurationSection actions) {
        Map<String, ActionWhitelist.Entry> entries = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        if (actions == null) return new ParsedActions(entries, problems);
        for (String key : actions.getKeys(false)) {
            ConfigurationSection section = actions.getConfigurationSection(key);
            if (section == null) {
                problems.add("actions: " + key);
                continue;
            }
            Object command = section.get("command");
            Object as = section.get("as");
            Object permission = section.get("permission");
            Object description = section.get("description");
            if (nonString(command) || nonString(as) || nonString(permission) || nonString(description)) {
                problems.add("actions: " + key);
                continue;
            }
            var built = ActionWhitelist.build(
                    command instanceof String s ? s : null,
                    as instanceof String s ? s : null,
                    permission instanceof String s ? s : null,
                    description instanceof String s ? s : null);
            if (built.isEmpty()) problems.add("actions: " + key);
            else entries.put(key, built.get());
        }
        return new ParsedActions(entries, problems);
    }

    private static boolean nonString(Object value) {
        return value != null && !(value instanceof String);
    }

    public boolean isPapiAllowed(String identifier) {
        if (identifier == null || papiDenyAll) return false;
        // By default, all placeholders are allowed if allowlist is empty or contains '*'
        if (allowedPapi.isEmpty() || allowedPapi.contains("*")) return true;
        return allowedPapi.contains(identifier.toLowerCase(Locale.ROOT));
    }

    public List<String> allowedPapi() {
        return allowedPapi;
    }

    public String resolvePapi(UUID player, String identifier) {
        if (player == null || identifier == null) return "";
        String cacheKey = player + ":" + identifier.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        PapiCacheEntry cached = papiCache.get(cacheKey);
        // A clock that went back counts as elapsed time, or a stale value is served until the clock catches up
        if (cached != null && papiFresh(cached.storedAt(), now)) {
            return cached.value();
        }

        Player p = Bukkit.getPlayer(player);
        if (p == null) return "";

        String result = "";
        try {
            Method method = papiMethod();
            Object res = method == null ? null : method.invoke(null, p, "%" + identifier + "%");
            if (res instanceof String s && !s.equals("%" + identifier + "%")) {
                result = s;
            }
        } catch (Exception e) {
            getLogger().fine("PAPI resolution failed for " + identifier + ": " + e);
        }

        papiCache.put(cacheKey, new PapiCacheEntry(result, now));
        // Entries expire quickly; drop them in bulk so the cache cannot grow with every player and identifier
        if (papiCache.size() > PAPI_CACHE_LIMIT) papiCache.values().removeIf(entry -> papiExpired(entry.storedAt(), now));
        return result;
    }

    private Method papiMethod() {
        if (!papiLookedUp) {
            papiLookedUp = true;
            try {
                papiMethod = Class.forName("me.clip.placeholderapi.PlaceholderAPI").getMethod("setPlaceholders", Player.class, String.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                papiMethod = null;
            }
        }
        return papiMethod;
    }

    public StatsCache statsCache() {
        return statsCache;
    }

    /** Reloads GUIs, config.yml and actions.yml. */
    List<String> reload() throws IOException {
        reloadConfig();
        loadPapiConfig();
        core.setServerName(parseServerName(getConfig(), getLogger()));
        // Before core.reload, which sends every player the new keys.sync
        core.setPlayerBinds(parsePlayerBinds(getConfig(), getLogger()));
        core.setSkipInstall(parseSkipInstall(getConfig(), getLogger()));
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> statsCache.refreshAsync());

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "actions.yml"));
        var parsed = parseActions(yml);
        List<String> problems = new ArrayList<>(parsed.problems());
        problems.addAll(core.reload(parsed.entries()));
        return problems;
    }

    /**
     * Right-click with a bound item in the main hand. Off-hand use is ignored. Cancels only a real open.
     * An air click is built with no block, so {@code isCancelled()} is already true. {@code ignoreCancelled}
     * would skip it and the item would never open its GUI.
     */
    @EventHandler
    public void onUseItem(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getItem() == null || event.getItem().getType().isAir()) return;
        OpenResult result = core.useItem(event.getPlayer().getUniqueId(), event.getItem().getType().name());
        if (result == null) return;
        if (result == OpenResult.OK) {
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            event.setUseInteractedBlock(Event.Result.DENY);
        } else if (result == OpenResult.NO_PERMISSION) {
            messages.send(event.getPlayer(), "no_permission");
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        core.onJoin(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        core.onQuit(event.getPlayer().getUniqueId());
    }

    /** A disabled plugin's classes are gone soon, so its handlers go with it. */
    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        core.extensions().removeOwner(event.getPlugin().getName());
    }

    MyGuiServer core() {
        return core;
    }

    Messages messages() {
        return messages;
    }
}
