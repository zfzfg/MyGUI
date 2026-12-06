package io.zfzfg.mygui.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;

/**
 * Chat-Texte in der Sprache des Spielers (Deutsch für de_*, sonst Englisch).
 * Texte nutzen MiniMessage; Argumente werden vorher maskiert.
 */
final class Messages {
    private final Properties en = new Properties();
    private final Properties de = new Properties();

    Messages(JavaPlugin plugin) {
        load(plugin, "messages_en.properties", en);
        load(plugin, "messages_de.properties", de);
    }

    private static void load(JavaPlugin plugin, String name, Properties into) {
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) into.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            plugin.getLogger().warning("Language file " + name + " is missing: " + e.getMessage());
        }
    }

    Component get(CommandSender to, String key, Object... args) {
        Locale locale = to instanceof Player p ? p.locale() : Locale.getDefault();
        Properties props = "de".equals(locale.getLanguage()) ? de : en;
        String raw = props.getProperty(key, en.getProperty(key, key));
        Object[] safe = new Object[args.length];
        for (int i = 0; i < args.length; i++) safe[i] = MiniMessage.miniMessage().escapeTags(String.valueOf(args[i]));
        String text = new MessageFormat(raw.replace("'", "''"), locale).format(safe);
        return MiniMessage.miniMessage().deserialize(props.getProperty("prefix", "").strip() + " " + text);
    }

    void send(CommandSender to, String key, Object... args) {
        to.sendMessage(get(to, key, args));
    }

    /** One word in the sender's language, without prefix or tags, to go inside another message. */
    String plain(CommandSender to, String key) {
        Locale locale = to instanceof Player p ? p.locale() : Locale.getDefault();
        Properties props = "de".equals(locale.getLanguage()) ? de : en;
        return MiniMessage.miniMessage().stripTags(props.getProperty(key, en.getProperty(key, key)));
    }
}
