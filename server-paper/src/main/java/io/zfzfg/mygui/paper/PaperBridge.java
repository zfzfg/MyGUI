package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.CommandAccess;
import io.zfzfg.mygui.server.PlatformBridge;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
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
        return permitted(command, p) ? CommandAccess.OK : CommandAccess.DENIED;
    }

    /** Another plugin's command may fail its own permission check; that must read as denied, never break the view. */
    private static boolean permitted(Command command, Player player) {
        try {
            return command.testPermissionSilent(player);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            return false;
        }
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
            if (!label.isBlank() && permitted(entry.getValue(), p)) names.add(label.toLowerCase(Locale.ROOT));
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
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            // tabComplete runs other plugins' completers; one broken completer must not break the editor.
            return List.of();
        }
    }

    @Override
    public int onlineCount() {
        return Bukkit.getOnlinePlayers().size();
    }

    @Override
    public int maxPlayers() {
        return Bukkit.getMaxPlayers();
    }

    @Override
    public String playerWorld(UUID player) {
        Player p = Bukkit.getPlayer(player);
        return p != null ? p.getWorld().getName() : "world";
    }

    @Override
    public double tps() {
        double[] tps = Bukkit.getTPS();
        return tps.length > 0 ? Math.min(20.0, Math.max(0.0, tps[0])) : 20.0;
    }

    @Override
    public int playerPing(UUID player) {
        Player p = Bukkit.getPlayer(player);
        return p != null ? p.getPing() : 0;
    }

    @Override
    public long playerStatistic(UUID player, String stat) {
        Player p = Bukkit.getPlayer(player);
        if (p == null || stat == null) return 0L;
        String clean = stat.toLowerCase(Locale.ROOT).replace("minecraft:", "").trim();
        org.bukkit.Statistic s = switch (clean) {
            case "deaths" -> org.bukkit.Statistic.DEATHS;
            case "mob_kills" -> org.bukkit.Statistic.MOB_KILLS;
            case "player_kills" -> org.bukkit.Statistic.PLAYER_KILLS;
            case "play_time", "play_one_minute" -> org.bukkit.Statistic.PLAY_ONE_MINUTE;
            case "jump" -> org.bukkit.Statistic.JUMP;
            default -> null;
        };
        if (s == null) return 0L;
        try {
            return p.getStatistic(s);
        } catch (IllegalArgumentException e) {
            return 0L;
        }
    }

    @Override
    public boolean isPapiAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    @Override
    public boolean isOnline(String name) {
        return Bukkit.getPlayerExact(name) != null;
    }

    @Override
    public boolean isPapiAllowed(String identifier) {
        return plugin.isPapiAllowed(identifier);
    }

    @Override
    public String resolvePapi(UUID player, String identifier) {
        return plugin.resolvePapi(player, identifier);
    }

    @Override
    public List<String> allowedPapi() {
        return plugin.allowedPapi();
    }

    @Override
    public List<Map<String, String>> topStatistic(String stat, int limit) {
        return plugin.statsCache().top(stat, limit);
    }

    @Override
    public List<Map<String, String>> onlinePlayers(int limit) {
        List<Map<String, String>> list = new java.util.ArrayList<>();
        int rank = 1;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (rank > limit) break;
            Map<String, String> row = new java.util.HashMap<>();
            row.put("rank", String.valueOf(rank++));
            row.put("name", p.getName());
            row.put("ping", p.getPing() + "ms");
            row.put("value", p.getPing() + "ms");
            row.put("world", p.getWorld().getName());
            row.put("uuid", p.getUniqueId().toString());
            list.add(row);
        }
        return list;
    }

    @Override
    public String itemMaterial(String token) {
        if (token == null || token.isBlank()) return null;
        Material material = Material.matchMaterial(token.trim());
        if (material == null || material.isAir() || !material.isItem()) return null;
        return material.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public void message(UUID player, String key, Object... args) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) plugin.messages().send(p, key, args);
    }

    @Override
    public void runOnMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (org.bukkit.plugin.IllegalPluginAccessException e) {
            // The plugin is being disabled, nobody is left to answer
        }
    }

    @Override
    public boolean isMainThread() {
        return Bukkit.isPrimaryThread();
    }

    @Override
    public Logger logger() {
        return plugin.getLogger();
    }
}
