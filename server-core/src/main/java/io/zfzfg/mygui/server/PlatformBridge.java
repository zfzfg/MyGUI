package io.zfzfg.mygui.server;

import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Everything that differs between server platforms (Paper today, a Fabric server adapter later).
 * Every call runs on the server main thread.
 */
public interface PlatformBridge {
    /** {@code paper} or {@code fabric}, see Protocol.SERVER_* */
    String serverType();

    void send(UUID player, byte[] payload);

    boolean hasPermission(UUID player, String permission);

    String name(UUID player);

    /**
     * Runs a command as the player. The command has no leading slash.
     *
     * @return true when the command was found
     */
    boolean runAsPlayer(UUID player, String command);

    /**
     * Runs a command as the console.
     *
     * @return true when the command was found
     */
    boolean runAsConsole(String command);

    /** First token only. {@link CommandAccess#UNKNOWN} when the name is not registered. */
    CommandAccess checkCommand(UUID player, String commandLine);

    /** Command names this player may run. Hides a namespaced alias when the short name exists. */
    List<String> runnableCommands(UUID player);

    /** Tab completion for a creator. {@code partial} has no leading slash. At most a few dozen entries. */
    List<String> suggestCommand(UUID player, String partial);

    /**
     * Chat message from the platform language files (players without the mod, and command output).
     *
     * @param key key without a prefix, for example {@code no_mod}
     */
    void message(UUID player, String key, Object... args);

    Logger logger();
}
