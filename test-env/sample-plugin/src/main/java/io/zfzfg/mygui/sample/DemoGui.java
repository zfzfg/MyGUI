package io.zfzfg.mygui.sample;

import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.ClickContext;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.InstallResult;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.api.ValueContext;
import io.zfzfg.mygui.api.ValueInfo;
import io.zfzfg.mygui.api.ValueSource;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Everything that touches the MyGUI API. Loaded only when MyGUI is enabled. */
final class DemoGui {
    private static final String GUI_ID = "demo-panel";
    /** The plugin's own objects. A real plugin checks a player's rights on them here. */
    private static final Map<String, List<String>> CRATES = Map.of("alpha", List.of("alpha-1", "alpha-2"), "beta", List.of("beta-1"));

    private final JavaPlugin plugin;
    private final Map<UUID, Integer> clicks = new HashMap<>();
    private MyGuiApi api;

    DemoGui(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void start() {
        var registration = plugin.getServer().getServicesManager().getRegistration(MyGuiApi.class);
        if (registration == null) {
            plugin.getLogger().warning("MyGUI is enabled but offers no service");
            return;
        }
        api = registration.getProvider();
        plugin.getLogger().info("Found the MyGUI service, API version " + api.apiVersion());

        // Register first and install last: validating the file needs the action, values and list to exist
        GuiExtension extension = api.register(plugin.getName(), "demo");
        extension.action("bump", new ActionInfo("Open crate", "Counts a click", null), this::bump);
        extension.asyncAction("slow", new ActionInfo("Slow save", "Answers from another thread", null), this::slow);
        extension.values(new Values());
        extension.list(new Items());
        extension.list(new FixedList("demo-none", List.of()));
        extension.list(new FixedList("demo-slots", List.of(Map.of("slot", "1", "item", "minecraft:diamond", "count", "32"), Map.of("slot", "3", "item", "minecraft:emerald", "count", "1"))));
        extension.fragment("demo-nav", readFile("demo-nav"));
        InstallResult result = extension.installGui(readFile(GUI_ID), plugin.getPluginMeta().getVersion());
        plugin.getLogger().info("installGui " + GUI_ID + ": " + result.status() + " version " + result.version() + " " + result.problems());
    }

    private ClickResult bump(ClickContext click) {
        // A hand-edited file can hold anything, so the handler checks what it is told
        String crate = click.args().get("crate");
        if (crate == null || !CRATES.containsKey(crate)) return ClickResult.error("This crate doesn't exist.");
        int count = clicks.merge(click.player(), 1, Integer::sum);
        plugin.getLogger().info("demo-bump-" + crate + "-" + count);
        // Sends what changed on the next tick, while the GUI stays open
        api.refresh(click.player());
        return ClickResult.ok();
    }

    /** Answers a second later from another thread, which is what MyGUI has to bring back to the main thread. */
    private CompletableFuture<ClickResult> slow(ClickContext click) {
        CompletableFuture<ClickResult> future = new CompletableFuture<>();
        plugin.getServer().getScheduler().runTaskLaterAsynchronously(plugin, () -> {
            plugin.getLogger().info("demo-slow-done-" + click.args().get("value"));
            future.complete(ClickResult.toast("Saved"));
        }, 20L);
        return future;
    }

    private final class Values implements ValueSource {
        @Override
        public String value(String key, ValueContext context) {
            int count = clicks.getOrDefault(context.player(), 0);
            return switch (key) {
                case "clicks" -> String.valueOf(count);
                case "on" -> String.valueOf(count % 2 == 1);
                case "state" -> count == 0 ? "warning" : "success";
                default -> null;
            };
        }

        @Override
        public List<ValueInfo> catalog() {
            return List.of(new ValueInfo("clicks", "Clicks", "3"), new ValueInfo("on", "Switched on", "true"), new ValueInfo("state", "State", "success"));
        }
    }

    private record FixedList(String name, List<Map<String, String>> rows) implements DataSource {
        @Override
        public List<Map<String, String>> fetch(UUID player, int limit) {
            return rows;
        }

        @Override
        public List<String> columns() {
            return List.of("slot", "item", "count");
        }
    }

    private static final class Items implements DataSource {
        @Override
        public String name() {
            return "demo-items";
        }

        @Override
        public List<Map<String, String>> fetch(UUID player, int limit) {
            return List.of();
        }

        /** The rows depend on the crate the GUI was opened with. */
        @Override
        public List<Map<String, String>> fetch(ValueContext context, int limit) {
            return CRATES.getOrDefault(context.params().getOrDefault("crate", ""), List.of()).stream()
                    .limit(limit)
                    .map(name -> Map.of("name", name))
                    .toList();
        }

        @Override
        public List<String> columns() {
            return List.of("name");
        }
    }

    boolean command(CommandSender sender, String[] args) {
        if (api == null) return true;
        if (args.length == 2 && args[0].equals("open") && sender instanceof Player player) {
            if (!CRATES.containsKey(args[1])) {
                sender.sendMessage("Unknown crate.");
                return true;
            }
            OpenResult result = api.open(player.getUniqueId(), GUI_ID, Map.of("crate", args[1]));
            if (result != OpenResult.OK) sender.sendMessage("Can't open the GUI: " + result);
            return true;
        }
        if (args.length == 1 && args[0].equals("disable") && sender.hasPermission("demo.admin")) {
            disableForTest();
            return true;
        }
        return false;
    }

    /** Only for test-env/run.ps1: nobody else can claim a namespace while its owner is registered, so this proves it was released. */
    private void disableForTest() {
        plugin.getServer().getPluginManager().disablePlugin(plugin);
        try (GuiExtension probe = api.register("MyGuiSampleProbe", "demo")) {
            plugin.getLogger().info("demo-disabled: namespace " + probe.namespace() + " is free again");
        } catch (IllegalArgumentException e) {
            plugin.getLogger().severe("demo-disabled: still registered: " + e.getMessage());
        }
    }

    private String readFile(String name) {
        try (InputStream in = plugin.getResource("mygui/" + name + ".json")) {
            if (in == null) throw new IllegalStateException("The jar lacks the GUI file");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Can't read the GUI file", e);
        }
    }
}
