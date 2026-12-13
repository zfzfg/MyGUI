package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.server.GuiList;
import io.zfzfg.mygui.server.MyGuiServer;
import io.zfzfg.mygui.server.Permissions;
import io.zfzfg.mygui.server.storage.VersionStore;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /mygui open|edit|list|close|reset|reload|info|access|versions|view|release|look|alias|dev|bind|clear|key|keys */
final class MyGuiCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBS = List.of(
            "open", "edit", "list", "close", "reset", "reload", "info", "access", "versions", "view", "release", "look", "alias", "dev", "bind", "clear", "key", "keys");
    private static final List<String> GUI_COMMANDS = List.of("open", "edit", "info", "access", "versions", "view", "release", "alias");
    private final MyGuiPlugin plugin;

    MyGuiCommand(MyGuiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages msg = plugin.messages();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "open" -> open(sender, args);
            case "edit" -> edit(sender, args);
            case "list" -> list(sender, args);
            case "close" -> close(sender, args);
            case "reset" -> reset(sender, args);
            case "reload" -> reload(sender);
            case "info" -> info(sender, args);
            case "access" -> access(sender, args);
            case "versions" -> versions(sender, args);
            case "view" -> view(sender, args);
            case "release" -> release(sender, args);
            case "look" -> look(sender);
            case "alias" -> alias(sender, args);
            case "dev" -> dev(sender, args);
            case "bind" -> bind(sender, args);
            case "clear" -> clearItem(sender, args);
            case "key" -> key(sender, args);
            case "keys" -> keys(sender);
            default -> msg.send(sender, "usage");
        }
        return true;
    }

    private void open(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        MyGuiServer core = plugin.core();
        if (args.length < 2) {
            msg.send(sender, "usage");
            return;
        }
        boolean forOther = args.length >= 3;
        // The admin check comes first: resolving first would tell a sender without
        // the right which ids exist (drafts included) by not-found versus denied.
        if (forOther && !sender.hasPermission(Permissions.ADMIN)) {
            deny(sender);
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        Player target;
        if (forOther) {
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                msg.send(sender, "player_not_found", args[2]);
                return;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            msg.send(sender, "players_only");
            return;
        }
        switch (core.openGui(target.getUniqueId(), gui, !forOther)) {
            case OK -> { if (forOther) msg.send(sender, "opened_for", gui, target.getName()); }
            case NOT_FOUND -> msg.send(sender, "gui_not_found", gui);
            case NOT_RELEASED -> msg.send(sender, "gui_not_released", gui);
            case NO_PERMISSION -> deny(sender);
            case NO_MOD -> { if (forOther) msg.send(sender, "target_no_mod", target.getName()); }
        }
    }

    private void edit(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "players_only");
            return;
        }
        MyGuiServer core = plugin.core();
        if (!core.isCreator(player.getUniqueId()) && !sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        String gui = null;
        if (args.length >= 2) {
            gui = resolve(sender, args[1]);
            if (gui == null) return;
        }
        if (core.openEditor(player.getUniqueId(), gui)) msg.send(sender, "editor_opening");
    }

    private void list(CommandSender sender, String[] args) {
        if (!canSeeList(sender)) {
            deny(sender);
            return;
        }
        Messages msg = plugin.messages();
        List<String> extra = new ArrayList<>();
        for (int i = 1; i < args.length; i++) extra.add(args[i]);
        GuiList.Page page = plugin.core().listPage(extra);
        if (page.invalid()) {
            msg.send(sender, "usage");
            return;
        }
        if (page.total() == 0) {
            if (page.filter() != null) msg.send(sender, "list_none", page.filter());
            else msg.send(sender, "list_empty");
            return;
        }
        msg.send(sender, "list_header", page.total());
        for (GuiList.Row row : page.rows()) msg.send(sender, "list_entry", row.id(), row.title());
        if (page.pages() > 1) msg.send(sender, "list_page", page.page(), page.pages());
    }

    private void close(CommandSender sender, String[] args) {
        MyGuiServer core = plugin.core();
        if (args.length >= 2) {
            if (!sender.hasPermission(Permissions.ADMIN)) {
                deny(sender);
                return;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.messages().send(sender, "player_not_found", args[1]);
                return;
            }
            core.closeGui(target.getUniqueId());
        } else if (sender instanceof Player player) {
            core.closeGui(player.getUniqueId());
        } else {
            plugin.messages().send(sender, "usage");
        }
    }

    private void reset(CommandSender sender, String[] args) {
        if (!sender.hasPermission(Permissions.ADMIN)) {
            deny(sender);
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "usage");
            return;
        }
        var target = Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "player_not_found", args[1]);
            return;
        }
        // A known alias resolves to its GUI id, like the other commands. An
        // unknown id keeps the raw key, so reset still clears a stale entry.
        String gui = null;
        if (args.length >= 3) {
            String resolved = plugin.core().resolveGuiId(args[2]);
            gui = resolved != null ? resolved : args[2].toLowerCase(Locale.ROOT);
        }
        try {
            plugin.core().playerData().reset(target.getUniqueId(), gui);
            plugin.messages().send(sender, "reset_done", args[1]);
        } catch (IOException e) {
            plugin.messages().send(sender, "storage_error", e.getMessage());
        }
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission(Permissions.ADMIN)) {
            deny(sender);
            return;
        }
        try {
            List<String> problems = plugin.reload();
            plugin.messages().send(sender, "reloaded", plugin.core().guiIds().size(), plugin.core().actions().names().size());
            if (!problems.isEmpty()) plugin.messages().send(sender, "reload_problems", String.join(", ", problems));
        } catch (IOException e) {
            plugin.messages().send(sender, "storage_error", e.getMessage());
        }
    }

    /** Tries a plugin's GUI file from {@code plugins/MyGUI/dev/} without a restart. */
    private void dev(CommandSender sender, String[] args) {
        if (!sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        Messages msg = plugin.messages();
        if (args.length < 2) {
            msg.send(sender, "usage");
            return;
        }
        // A known alias resolves to its GUI id, like the other commands. An
        // unknown id keeps the raw key, so a dev file of a GUI that is not
        // installed yet still installs.
        String resolved = plugin.core().resolveGuiId(args[1]);
        String gui = resolved != null ? resolved : args[1].toLowerCase(Locale.ROOT);
        var result = plugin.core().installDevFile(gui);
        msg.send(sender, "dev_result", result.status().name(), result.version());
        if (!result.problems().isEmpty()) msg.send(sender, "dev_problems", String.join("; ", result.problems()));
    }

    private void info(CommandSender sender, String[] args) {
        if (!canSeeList(sender)) {
            deny(sender);
            return;
        }
        Messages msg = plugin.messages();
        if (args.length < 2) {
            msg.send(sender, "usage");
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        UUID subject = null;
        String subjectName = null;
        if (args.length >= 3) {
            Player player = Bukkit.getPlayerExact(args[2]);
            if (player == null) {
                msg.send(sender, "player_not_found", args[2]);
                return;
            }
            subject = player.getUniqueId();
            subjectName = player.getName();
        }
        MyGuiServer.GuiInfo info = plugin.core().describe(gui, subject);
        if (info == null) {
            msg.send(sender, "gui_not_found", gui);
            return;
        }
        msg.send(sender, "info_header", info.id(), info.title());
        switch (info.mode()) {
            case "admin" -> msg.send(sender, "info_access_admin");
            case "permission" -> msg.send(sender, "info_access_permission", info.permission());
            default -> msg.send(sender, "info_access_all");
        }
        msg.send(sender, "info_versions", info.released() == null ? "-" : info.released(), info.latest(), info.versionCount());
        if (subjectName != null) msg.send(sender, info.subjectOpen() ? "info_player_yes" : "info_player_no", subjectName);
        if (info.buttons().isEmpty()) msg.send(sender, "info_no_buttons");
        for (MyGuiServer.ButtonInfo button : info.buttons()) {
            String node = button.permission() == null || button.permission().isBlank() ? "-" : button.permission();
            if (subject == null) msg.send(sender, "info_button", button.element(), button.text(), button.mode(), node);
            else msg.send(sender, button.blocked() ? "info_button_blocked" : "info_button_ok", button.element(), button.text(), button.mode(), node);
        }
    }

    private void access(CommandSender sender, String[] args) {
        if (!sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        Messages msg = plugin.messages();
        if (args.length < 3) {
            msg.send(sender, "access_usage");
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        String mode = args[2].toLowerCase(Locale.ROOT);
        String node = args.length >= 4 ? args[3] : null;
        try {
            var result = plugin.core().setAccess(actor(sender), gui, mode, node);
            if (result != null) msg.send(sender, messageKey(result.key()), result.args());
            else msg.send(sender, "access_saved", gui, "permission".equals(mode) ? mode + " " + node : mode);
        } catch (IOException e) {
            msg.send(sender, "storage_error", e.getMessage());
        }
    }

    private void versions(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        if (args.length < 2) {
            msg.send(sender, "usage");
            return;
        }
        boolean deleting = args.length >= 3 && "delete".equalsIgnoreCase(args[2]);
        // Both rights are checked before the id is resolved, so a sender without
        // them cannot tell existing ids (drafts included) from missing ones.
        if (deleting) {
            if (!canDelete(sender)) {
                deny(sender);
                return;
            }
        } else if (!sender.hasPermission(Permissions.VERSIONS)) {
            deny(sender);
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        if (deleting) {
            if (args.length < 4) {
                msg.send(sender, "usage");
                return;
            }
            boolean old = "old".equalsIgnoreCase(args[3]);
            List<Integer> which = new ArrayList<>();
            if (!old) {
                try {
                    which.add(Integer.parseInt(args[3]));
                } catch (NumberFormatException e) {
                    msg.send(sender, "usage");
                    return;
                }
            }
            try {
                var result = plugin.core().deleteVersions(actor(sender), gui, which, old);
                if (result != null) msg.send(sender, messageKey(result.key()), result.args());
                else if (old) msg.send(sender, "versions_deleted", gui);
                else msg.send(sender, "version_deleted", which.get(0), gui);
            } catch (IOException e) {
                msg.send(sender, "storage_error", e.getMessage());
            }
            return;
        }
        if (!plugin.core().versions().has(gui)) {
            msg.send(sender, "gui_not_found", gui);
            return;
        }
        msg.send(sender, "versions_header", gui);
        for (VersionStore.VersionMeta row : plugin.core().versions().history(gui)) {
            boolean released = row.v == (plugin.core().versions().releasedNumber(gui) == null ? -1 : plugin.core().versions().releasedNumber(gui));
            msg.send(sender, released ? "versions_entry_released" : "versions_entry", row.v,
                    row.message == null || row.message.isBlank() ? "-" : row.message,
                    row.byName == null ? "-" : row.byName,
                    row.at == null ? "" : row.at);
        }
    }

    private void view(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "players_only");
            return;
        }
        if (!sender.hasPermission(Permissions.VERSIONS)) {
            deny(sender);
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        int version = 0;
        if (args.length >= 3) {
            try {
                version = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                plugin.messages().send(sender, "usage");
                return;
            }
        }
        var result = plugin.core().view(player.getUniqueId(), gui, version);
        // The core already sends the no-mod chat line itself (like the packet path).
        if (result == null) plugin.messages().send(sender, "view_opening", version == 0 ? plugin.core().versions().latestNumber(gui) : version, gui);
        else if (!"mygui.error.no_mod".equals(result.key())) plugin.messages().send(sender, messageKey(result.key()), result.args());
    }

    private void release(CommandSender sender, String[] args) {
        boolean console = !(sender instanceof Player);
        if (!console && !plugin.core().isCreator(((Player) sender).getUniqueId())) {
            deny(sender);
            return;
        }
        if (args.length < 3) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        int version;
        try {
            version = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            plugin.messages().send(sender, "usage");
            return;
        }
        try {
            var result = plugin.core().release(actor(sender), console, gui, version);
            if (result != null) plugin.messages().send(sender, messageKey(result.key()), result.args());
            else plugin.messages().send(sender, "released_done", gui, version);
        } catch (IOException e) {
            plugin.messages().send(sender, "storage_error", e.getMessage());
        }
    }

    private static UUID actor(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId() : null;
    }

    private static boolean canSeeList(CommandSender sender) {
        return sender.hasPermission(Permissions.CREATOR) || sender.hasPermission(Permissions.MANAGE) || sender.hasPermission(Permissions.ADMIN);
    }

    private boolean canDelete(CommandSender sender) {
        if (!(sender instanceof Player player)) return true;
        return plugin.core().isCreator(player.getUniqueId()) || sender.hasPermission(Permissions.MANAGE);
    }

    /** Creator or manager: the rights {@code edit} checks, and {@code versions delete} for a player. */
    private static boolean creatorOrManage(CommandSender sender) {
        return sender.hasPermission(Permissions.CREATOR) || sender.hasPermission(Permissions.MANAGE);
    }

    /** Whether tab completion offers this subcommand. Mirrors the check each subcommand makes itself. */
    private static boolean maySee(CommandSender sender, String sub) {
        return switch (sub) {
            case "open", "close" -> true;
            case "look" -> sender.hasPermission(Permissions.CUSTOMIZE);
            case "edit" -> creatorOrManage(sender);
            case "list", "info" -> canSeeList(sender);
            case "alias", "release" -> sender.hasPermission(Permissions.CREATOR);
            case "access", "dev", "bind", "clear", "key" -> sender.hasPermission(Permissions.MANAGE);
            case "keys" -> true;
            // Listing versions needs the versions right, deleting one creator or manage.
            case "versions" -> sender.hasPermission(Permissions.VERSIONS) || creatorOrManage(sender);
            case "view" -> sender.hasPermission(Permissions.VERSIONS);
            case "reset", "reload" -> sender.hasPermission(Permissions.ADMIN);
            default -> false;
        };
    }

    /** Protocol keys become the short chat keys where the wording differs. */
    private static String messageKey(String key) {
        if (key == null) return "no_permission";
        return switch (key) {
            case "mygui.error.gui_not_found" -> "gui_not_found";
            case "mygui.error.no_permission" -> "no_permission";
            case "mygui.error.version_released" -> "version_released_protected";
            case "mygui.error.validation_failed" -> "validation_failed";
            case "mygui.validation.permission" -> "access_usage";
            case "mygui.error.no_mod" -> "no_mod";
            case "mygui.error.version_old_base" -> "version_old_base";
            case "mygui.error.provider_broken" -> "provider_broken";
            case "mygui.error.storage" -> "storage_error";
            case "mygui.look.alias_taken" -> "alias_taken";
            case "mygui.look.usage" -> "alias_usage";
            case "mygui.error.gui_not_released" -> "gui_not_released";
            case "mygui.item.unknown" -> "item_unknown";
            case "mygui.item.unbound" -> "item_unbound";
            case "mygui.key.bad_key" -> "key_bad";
            case "mygui.key.duplicate" -> "key_duplicate";
            case "mygui.key.limit" -> "key_limit";
            case "mygui.key.not_released" -> "key_not_released";
            case "mygui.key.not_published" -> "key_not_published";
            default -> "no_permission";
        };
    }

    private void look(CommandSender sender) {
        Messages msg = plugin.messages();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "players_only");
            return;
        }
        if (!sender.hasPermission(Permissions.CUSTOMIZE)) {
            deny(sender);
            return;
        }
        if (plugin.core().openLook(player.getUniqueId(), null)) msg.send(sender, "look_opening");
    }

    private void alias(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        boolean console = !(sender instanceof Player);
        if (!console && !sender.hasPermission(Permissions.CREATOR)) {
            deny(sender);
            return;
        }
        if (args.length < 2) {
            msg.send(sender, "alias_usage");
            return;
        }
        String gui = resolve(sender, args[1]);
        if (gui == null) return;
        String name = args.length >= 3 ? args[2] : null;
        try {
            var result = plugin.core().assignAlias(actor(sender), console, gui, name);
            if (result != null) msg.send(sender, messageKey(result.key()), result.args());
            else if (name == null || name.isBlank()) msg.send(sender, "alias_cleared", gui);
            else msg.send(sender, "alias_saved", gui, name.toLowerCase(Locale.ROOT));
        } catch (IOException e) {
            msg.send(sender, "storage_error", e.getMessage());
        }
    }

    private void bind(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        if (!sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        if (args.length != 3) {
            msg.send(sender, "bind_usage");
            return;
        }
        String gui = resolve(sender, args[2]);
        if (gui == null) return;
        try {
            var result = plugin.core().bindItem(actor(sender), !(sender instanceof Player), args[1], gui);
            if (result != null) msg.send(sender, messageKey(result.key()), result.args());
            else {
                String key = plugin.core().itemKey(args[1]);
                msg.send(sender, "bind_saved", key == null ? args[1] : key, gui);
            }
        } catch (IOException e) {
            msg.send(sender, "storage_error", e.getMessage());
        }
    }

    private void clearItem(CommandSender sender, String[] args) {
        Messages msg = plugin.messages();
        if (!sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        if (args.length != 2) {
            msg.send(sender, "clear_usage");
            return;
        }
        try {
            var result = plugin.core().clearItem(actor(sender), !(sender instanceof Player), args[1]);
            if (result != null) msg.send(sender, messageKey(result.key()), result.args());
            else {
                String key = plugin.core().itemKey(args[1]);
                msg.send(sender, "bind_cleared", key == null ? args[1] : key);
            }
        } catch (IOException e) {
            msg.send(sender, "storage_error", e.getMessage());
        }
    }

    private void key(CommandSender sender, String[] args) {
        if (!sender.hasPermission(Permissions.MANAGE)) {
            deny(sender);
            return;
        }
        Messages msg = plugin.messages();
        if (args.length < 2) {
            msg.send(sender, "key_usage");
            return;
        }
        boolean console = !(sender instanceof Player);
        boolean clear = "clear".equalsIgnoreCase(args[1]);
        if (args.length != 3) {
            msg.send(sender, "key_usage");
            return;
        }
        String[] target = menuTarget(sender, clear ? args[2] : args[1]);
        if (target == null) return;
        try {
            var result = clear
                    ? plugin.core().clearMenuKey(actor(sender), console, target[0], target[1])
                    : plugin.core().setMenuKey(actor(sender), console, target[0], target[1], args[2]);
            if (result != null) msg.send(sender, messageKey(result.key()), result.args());
            else if (clear) msg.send(sender, "key_cleared", target[1]);
            else msg.send(sender, "key_saved", target[1], args[2]);
        } catch (IOException e) {
            msg.send(sender, "storage_error", e.getMessage());
        }
    }

    /** Builtin screens stay {@code editor} and {@code look}. Anything else is a GUI id or its alias. */
    private String[] menuTarget(CommandSender sender, String token) {
        if (token != null && (token.equalsIgnoreCase("editor") || token.equalsIgnoreCase("look")))
            return new String[]{"builtin", token.toLowerCase(Locale.ROOT)};
        String gui = resolve(sender, token);
        return gui == null ? null : new String[]{"gui", gui};
    }

    private void keys(CommandSender sender) {
        Messages msg = plugin.messages();
        var core = plugin.core();
        if (sender instanceof Player player && core.openMenuKeys(player.getUniqueId())) return;
        if (!core.menuKeysReady()) {
            msg.send(sender, "storage_error", "server.json");
            return;
        }
        String summary = core.menuKeySummary(actor(sender), msg.plain(sender, "keys_editor"), msg.plain(sender, "keys_look"));
        if (summary.isEmpty()) msg.send(sender, "keys_none");
        else msg.send(sender, "keys_need_mod", summary);
    }

    /** Id, or the GUI an alias points at. Sends the not-found line and returns null. */
    private String resolve(CommandSender sender, String raw) {
        String id = plugin.core().resolveGuiId(raw);
        if (id == null) plugin.messages().send(sender, "gui_not_found", raw == null ? "" : raw);
        return id;
    }

    private void deny(CommandSender sender) {
        plugin.messages().send(sender, "no_permission");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) return List.of();
        List<String> options = new ArrayList<>();
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission(Permissions.ADMIN);
        if (args.length == 1) {
            for (String name : SUBS) if (maySee(sender, name)) options.add(name);
        } else if (!maySee(sender, sub)) {
            return List.of();
        } else if (args.length == 2 && GUI_COMMANDS.contains(sub)) {
            options.addAll(plugin.core().completableGuis(actor(sender)));
        } else if (args.length == 2 && "bind".equals(sub)) {
            for (Material material : Material.values()) {
                if (material.isItem() && !material.isAir()) options.add(material.name().toLowerCase(Locale.ROOT));
            }
        } else if (args.length == 3 && "bind".equals(sub)) {
            options.addAll(plugin.core().completableGuis(actor(sender)));
        } else if (args.length == 2 && "clear".equals(sub)) {
            options.addAll(plugin.core().boundItems());
        } else if (args.length == 2 && "key".equals(sub)) {
            options.addAll(plugin.core().completableGuis(actor(sender)));
            options.addAll(List.of("editor", "look", "clear"));
        } else if (args.length == 3 && "key".equals(sub) && "clear".equalsIgnoreCase(args[1])) {
            options.addAll(plugin.core().completableGuis(actor(sender)));
            options.add("editor");
            options.add("look");
        } else if (args.length == 3 && "access".equals(sub)) {
            options.addAll(List.of("all", "admin", "permission"));
        } else if (args.length == 3 && "versions".equals(sub)) {
            if (creatorOrManage(sender)) options.add("delete");
        } else if (args.length == 4 && "versions".equals(sub) && "delete".equalsIgnoreCase(args[2]) && creatorOrManage(sender)) {
            options.add("old");
            addVersions(options, args[1]);
        } else if (args.length == 3 && List.of("view", "release").contains(sub)) {
            addVersions(options, args[1]);
        } else if (args.length == 3 && "info".equals(sub)) {
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        } else if (admin && ((args.length == 3 && "open".equals(sub)) || (args.length == 2 && List.of("close", "reset").contains(sub)))) {
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }

    private void addVersions(List<String> options, String gui) {
        String named = plugin.core().resolveGuiId(gui);
        if (named != null) for (VersionStore.VersionMeta row : plugin.core().versions().history(named)) options.add(Integer.toString(row.v));
    }
}
