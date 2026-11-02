package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.ActionWhitelist;
import io.zfzfg.mygui.server.DataSource;
import io.zfzfg.mygui.server.MyGuiServer;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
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

public final class MyGuiPlugin extends JavaPlugin implements Listener {
    private MyGuiServer core;
    private Messages messages;
    private StatsCache statsCache;
    private List<String> allowedPapi = new ArrayList<>();
    private static final int PAPI_CACHE_LIMIT = 2000;
    private final Map<String, PapiCacheEntry> papiCache = new ConcurrentHashMap<>();

    private record PapiCacheEntry(String value, long expiresAt) {}

    @Override
    public void onEnable() {
        messages = new Messages(this);
        statsCache = new StatsCache(getLogger());
        core = new MyGuiServer(new PaperBridge(this), getDataFolder().toPath(), getPluginMeta().getVersion());

        saveDefaultConfig();
        loadPapiConfig();

        if (!new File(getDataFolder(), "actions.yml").exists()) saveResource("actions.yml", false);
        try {
            List<String> problems = reload();
            if (!problems.isEmpty()) getLogger().warning("Probleme beim Laden: " + problems);
        } catch (IOException | RuntimeException e) {
            // The plugin stays on: the command and the channel still work and the log names the problem
            getLogger().severe("Daten konnten nicht geladen werden: " + e);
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

        // Live refresh ticker: runs every 20 ticks (1s) on the main thread
        Bukkit.getScheduler().runTaskTimer(this, () -> core.tick(), 20L, 20L);

        // Stats cache background worker: refreshes every 60s
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> statsCache.refreshAsync(), 40L, 1200L);

        getLogger().info("MyGUI aktiv: " + core.guis().size() + " GUI(s), " + core.actions().names().size() + " Aktion(en)");
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }

    private void loadPapiConfig() {
        List<String> list = getConfig().getStringList("papi.allow");
        List<String> cleaned = new ArrayList<>();
        for (String s : list) {
            if (s != null && !s.isBlank()) cleaned.add(s.toLowerCase(Locale.ROOT).trim());
        }
        this.allowedPapi = Collections.unmodifiableList(cleaned);
        papiCache.clear();
    }

    public boolean isPapiAllowed(String identifier) {
        if (identifier == null) return false;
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
        if (cached != null && cached.expiresAt() > now) {
            return cached.value();
        }

        Player p = Bukkit.getPlayer(player);
        if (p == null) return "";

        String result = "";
        try {
            Class<?> clazz = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            Method method = clazz.getMethod("setPlaceholders", Player.class, String.class);
            Object res = method.invoke(null, p, "%" + identifier + "%");
            if (res instanceof String s && !s.equals("%" + identifier + "%")) {
                result = s;
            }
        } catch (Exception e) {
            getLogger().fine("PAPI resolution failed for " + identifier + ": " + e);
        }

        papiCache.put(cacheKey, new PapiCacheEntry(result, now + 1500L));
        // Entries expire quickly; drop them in bulk so the cache cannot grow with every player and identifier
        if (papiCache.size() > PAPI_CACHE_LIMIT) papiCache.values().removeIf(entry -> entry.expiresAt() <= now);
        return result;
    }

    public StatsCache statsCache() {
        return statsCache;
    }

    /** Public API for other plugins to register custom list data sources. */
    public void registerDataSource(DataSource source) {
        core.registerDataSource(source);
    }

    /** Reloads GUIs, config.yml and actions.yml. */
    List<String> reload() throws IOException {
        reloadConfig();
        loadPapiConfig();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> statsCache.refreshAsync());

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "actions.yml"));
        Map<String, ActionWhitelist.Entry> entries = new LinkedHashMap<>();
        List<String> problems = new java.util.ArrayList<>();
        for (String key : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(key);
            if (s == null) {
                problems.add("actions: " + key);
                continue;
            }
            var built = ActionWhitelist.build(s.getString("command"), s.getString("as"), s.getString("permission"), s.getString("description"));
            if (built.isEmpty()) problems.add("actions: " + key);
            else entries.put(key, built.get());
        }
        problems.addAll(core.reload(entries));
        return problems;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        core.onJoin(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        core.onQuit(event.getPlayer().getUniqueId());
    }

    MyGuiServer core() {
        return core;
    }

    Messages messages() {
        return messages;
    }
}
