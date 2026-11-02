package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.PlatformBridge;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.logging.Logger;

/** Paper-Umsetzung von {@link PlatformBridge}. Permissions laufen über Bukkit (LuckPerms klinkt sich dort ein). */
final class PaperBridge implements PlatformBridge {
    private final MyGuiPlugin plugin;

    PaperBridge(MyGuiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String serverType() {
        return Protocol.SERVER_PAPER;
    }

    @Override
    public void send(UUID player, byte[] payload) {
        Player p = Bukkit.getPlayer(player);
        if (p == null) return;
        ensureChannel(p);
        p.sendPluginMessage(plugin, Protocol.CHANNEL, payload);
    }

    /**
     * Paper verwirft Plugin-Messages still, wenn der Client den Kanal nicht per minecraft:register gemeldet hat.
     * Fabric meldet seine Kanäle schon in der Konfigurationsphase, die Paper dafür nicht auswertet.
     * Gesendet wird erst nach einem gültigen hello – der Client hat den Mod also nachweislich.
     */
    private void ensureChannel(Player p) {
        if (p.getListeningPluginChannels().contains(Protocol.CHANNEL)) return;
        try {
            Object channels = p.getClass().getMethod("channels").invoke(p);
            if (channels instanceof java.util.Set<?> set) {
                @SuppressWarnings("unchecked")
                java.util.Set<String> s = (java.util.Set<String>) set;
                s.add(Protocol.CHANNEL);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("Kanal " + Protocol.CHANNEL + " konnte für " + p.getName() + " nicht registriert werden: " + e);
        }
    }

    @Override
    public boolean hasPermission(UUID player, String permission) {
        Player p = Bukkit.getPlayer(player);
        return p != null && p.hasPermission(permission);
    }

    @Override
    public String name(UUID player) {
        OfflinePlayer p = Bukkit.getOfflinePlayer(player);
        return p.getName() == null ? player.toString() : p.getName();
    }

    @Override
    public void runAsPlayer(UUID player, String command) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) p.performCommand(command);
    }

    @Override
    public void runAsConsole(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    @Override
    public void message(UUID player, String key, Object... args) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) plugin.messages().send(p, key, args);
    }

    @Override
    public Logger logger() {
        return plugin.getLogger();
    }
}
