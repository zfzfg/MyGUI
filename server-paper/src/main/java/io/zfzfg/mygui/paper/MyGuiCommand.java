package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.server.MyGuiServer;
import io.zfzfg.mygui.server.Permissions;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /mygui open|edit|list|close|reset|reload */
final class MyGuiCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBS = List.of("open", "edit", "list", "close", "reset", "reload");
    private final MyGuiPlugin plugin;

    MyGuiCommand(MyGuiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages msg = plugin.messages();
        MyGuiServer core = plugin.core();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "open" -> {
                if (args.length < 2) return usage(sender);
                String gui = args[1].toLowerCase(Locale.ROOT);
                Player target;
                boolean forOther = args.length >= 3;
                if (forOther) {
                    if (!sender.hasPermission(Permissions.ADMIN)) return deny(sender);
                    target = Bukkit.getPlayerExact(args[2]);
                    if (target == null) {
                        msg.send(sender, "player_not_found", args[2]);
                        return true;
                    }
                } else if (sender instanceof Player p) {
                    target = p;
                } else {
                    msg.send(sender, "players_only");
                    return true;
                }
                switch (core.openGui(target.getUniqueId(), gui, !forOther)) {
                    case OK -> { if (forOther) msg.send(sender, "opened_for", gui, target.getName()); }
                    case NOT_FOUND -> msg.send(sender, "gui_not_found", gui);
                    case NO_PERMISSION -> deny(sender);
                    case NO_MOD -> { if (forOther) msg.send(sender, "target_no_mod", target.getName()); }
                }
            }
            case "edit" -> {
                if (!(sender instanceof Player p)) {
                    msg.send(sender, "players_only");
                    return true;
                }
                if (!core.isCreator(p.getUniqueId())) return deny(sender);
                String gui = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : null;
                if (core.openEditor(p.getUniqueId(), gui)) msg.send(sender, "editor_opening");
            }
            case "list" -> {
                if (!sender.hasPermission(Permissions.ADMIN) && !sender.hasPermission(Permissions.CREATOR)) return deny(sender);
                Map<String, String> titles = core.guis().titles();
                if (titles.isEmpty()) {
                    msg.send(sender, "list_empty");
                    return true;
                }
                msg.send(sender, "list_header", titles.size());
                titles.forEach((id, title) -> msg.send(sender, "list_entry", id, title));
            }
            case "close" -> {
                if (args.length >= 2) {
                    if (!sender.hasPermission(Permissions.ADMIN)) return deny(sender);
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        msg.send(sender, "player_not_found", args[1]);
                        return true;
                    }
                    core.closeGui(target.getUniqueId());
                } else if (sender instanceof Player p) {
                    core.closeGui(p.getUniqueId());
                }
            }
            case "reset" -> {
                if (!sender.hasPermission(Permissions.ADMIN)) return deny(sender);
                if (args.length < 2) return usage(sender);
                var target = Bukkit.getOfflinePlayerIfCached(args[1]);
                if (target == null) {
                    msg.send(sender, "player_not_found", args[1]);
                    return true;
                }
                try {
                    core.playerData().reset(target.getUniqueId(), args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : null);
                    msg.send(sender, "reset_done", args[1]);
                } catch (IOException e) {
                    msg.send(sender, "storage_error", e.getMessage());
                }
            }
            case "reload" -> {
                if (!sender.hasPermission(Permissions.ADMIN)) return deny(sender);
                try {
                    List<String> problems = plugin.reload();
                    msg.send(sender, "reloaded", core.guis().size(), core.actions().names().size());
                    if (!problems.isEmpty()) msg.send(sender, "reload_problems", String.join(", ", problems));
                } catch (IOException e) {
                    msg.send(sender, "storage_error", e.getMessage());
                }
            }
            default -> {
                return usage(sender);
            }
        }
        return true;
    }

    private boolean usage(CommandSender sender) {
        plugin.messages().send(sender, "usage");
        return true;
    }

    private boolean deny(CommandSender sender) {
        plugin.messages().send(sender, "no_permission");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) options.addAll(SUBS);
        else if (args.length == 2 && List.of("open", "edit").contains(args[0].toLowerCase(Locale.ROOT))) options.addAll(plugin.core().guis().ids());
        else if ((args.length == 3 && args[0].equalsIgnoreCase("open")) || (args.length == 2 && List.of("close", "reset").contains(args[0].toLowerCase(Locale.ROOT))))
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
