package io.zfzfg.mygui.sample;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/** Runs with or without MyGUI: only this class is safe to load when MyGUI is missing. */
public final class SamplePlugin extends JavaPlugin {
    private DemoGui gui;

    @Override
    public void onEnable() {
        // DemoGui refers to API classes, so loading it without MyGUI would throw NoClassDefFoundError
        if (!getServer().getPluginManager().isPluginEnabled("MyGUI")) {
            getLogger().info("MyGUI not found, running without GUIs");
            return;
        }
        gui = new DemoGui(this);
        gui.start();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (gui == null) {
            sender.sendMessage("This needs the MyGUI plugin.");
            return true;
        }
        return gui.command(sender, args);
    }
}
