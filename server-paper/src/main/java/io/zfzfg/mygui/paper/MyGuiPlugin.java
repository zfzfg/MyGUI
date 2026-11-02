package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.ActionWhitelist;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MyGuiPlugin extends JavaPlugin implements Listener {
    private MyGuiServer core;
    private Messages messages;

    @Override
    public void onEnable() {
        messages = new Messages(this);
        core = new MyGuiServer(new PaperBridge(this), getDataFolder().toPath(), getPluginMeta().getVersion());
        if (!new File(getDataFolder(), "actions.yml").exists()) saveResource("actions.yml", false);
        try {
            List<String> problems = reload();
            if (!problems.isEmpty()) getLogger().warning("Probleme beim Laden: " + problems);
        } catch (IOException e) {
            getLogger().severe("Daten konnten nicht geladen werden: " + e.getMessage());
        }

        var messenger = getServer().getMessenger();
        messenger.registerOutgoingPluginChannel(this, Protocol.CHANNEL);
        // Paper ruft den Listener auf dem Hauptthread auf – der Kern erwartet genau das
        messenger.registerIncomingPluginChannel(this, Protocol.CHANNEL, (channel, player, data) -> core.onPayload(player.getUniqueId(), data));

        getServer().getPluginManager().registerEvents(this, this);
        for (Player p : Bukkit.getOnlinePlayers()) core.onJoin(p.getUniqueId()); // /reload: Clients schicken erst beim nächsten Join ein hello

        MyGuiCommand command = new MyGuiCommand(this);
        PluginCommand cmd = getCommand("mygui");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
        getLogger().info("MyGUI aktiv: " + core.guis().size() + " GUI(s), " + core.actions().names().size() + " Aktion(en)");
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }

    /** Lädt GUIs und actions.yml neu. */
    List<String> reload() throws IOException {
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
