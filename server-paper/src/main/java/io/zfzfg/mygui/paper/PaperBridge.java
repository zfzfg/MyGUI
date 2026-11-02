package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.CommandAccess;
import io.zfzfg.mygui.server.PlatformBridge;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Logger;

/** Paper implementation of {@link PlatformBridge}. Permissions go through Bukkit, so LuckPerms plugs in there. */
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
     * Paper drops plugin messages when the client never announced the channel.
     * Fabric announces its channels during configuration, which Paper does not read.
     * Sending only happens after a valid hello, so the client has the mod.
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
            plugin.getLogger().warning("Could not register channel " + Protocol.CHANNEL + " for " + p.getName() + ": " + e);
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
    public boolean runAsPlayer(UUID player, String command) {
        Player p = Bukkit.getPlayer(player);
        return p != null && p.performCommand(command);
    }

    @Override
    public boolean runAsConsole(String command) {
        return Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    @Override
    public CommandAccess checkCommand(UUID player, String commandLine) {
        String token = CommandText.firstToken(commandLine);
        if (token.isEmpty()) return CommandAccess.UNKNOWN;
        Command command = Bukkit.getCommandMap().getCommand(token);
        if (command == null) return CommandAccess.UNKNOWN;
        Player p = Bukkit.getPlayer(player);
        if (p == null) return CommandAccess.DENIED;
        return command.testPermissionSilent(p) ? CommandAccess.OK : CommandAccess.DENIED;
    }

    @Override
    public List<String> runnableCommands(UUID player) {
        Player p = Bukkit.getPlayer(player);
        if (p == null) return List.of();
        Map<String, Command> known = Bukkit.getCommandMap().getKnownCommands();
        Set<String> plain = new HashSet<>();
        for (String key : known.keySet()) if (!key.contains(":")) plain.add(key.toLowerCase(Locale.ROOT));
        Set<String> names = new TreeSet<>();
        for (var entry : known.entrySet()) {
            String key = entry.getKey();
            String label = key;
            int colon = key.indexOf(':');
            if (colon >= 0) {
                String shortName = key.substring(colon + 1);
                if (plain.contains(shortName.toLowerCase(Locale.ROOT))) continue;
                label = shortName;
            }
            if (!label.isBlank() && entry.getValue().testPermissionSilent(p)) names.add(label.toLowerCase(Locale.ROOT));
        }
        return List.copyOf(names);
    }

    @Override
    public List<String> suggestCommand(UUID player, String partial) {
        Player p = Bukkit.getPlayer(player);
        if (p == null || partial == null) return List.of();
        try {
            List<String> found = Bukkit.getCommandMap().tabComplete(p, partial);
            return found == null ? List.of() : found;
        } catch (IllegalArgumentException | CommandException e) {
            return List.of();
        }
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
