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

    /** Whether a player with exactly this name is on the server right now. */
    boolean isOnline(String name);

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

    /** Current online player count on the server. */
    default int onlineCount() {
        return 1;
    }

    /** Maximum allowed players. */
    default int maxPlayers() {
        return 20;
    }

    /** World name the player is currently in. */
    default String playerWorld(UUID player) {
        return "world";
    }

    /** Current server ticks per second. */
    default double tps() {
        return 20.0;
    }

    /** Ping of the given player in milliseconds. */
    default int playerPing(UUID player) {
        return 0;
    }

    /** Player's vanilla statistic value. */
    default long playerStatistic(UUID player, String stat) {
        return 0L;
    }

    /** Returns true if PlaceholderAPI is installed and active on the platform. */
    default boolean isPapiAvailable() {
        return false;
    }

    /** Checks if the specific PlaceholderAPI placeholder identifier is allowed by configuration.
     *  By default, all placeholders are allowed unless an explicit allowlist is configured. */
    default boolean isPapiAllowed(String identifier) {
        List<String> allowed = allowedPapi();
        if (allowed == null || allowed.isEmpty() || allowed.contains("*")) return true;
        return identifier != null && allowed.contains(identifier.toLowerCase(java.util.Locale.ROOT));
    }

    /** Resolves a single PlaceholderAPI placeholder for the given player. */
    default String resolvePapi(UUID player, String identifier) {
        return null;
    }

    /** Whitelisted PlaceholderAPI placeholder identifiers from config. */
    default List<String> allowedPapi() {
        return List.of();
    }

    /** Top players for a specific statistic (from cache/storage). */
    default List<java.util.Map<String, String>> topStatistic(String stat, int limit) {
        return List.of();
    }

    /** Online players list with rank, name, ping, world. */
    default List<java.util.Map<String, String>> onlinePlayers(int limit) {
        return List.of();
    }

    /**
     * Canonical vanilla item name, lower case, such as {@code diamond}.
     * Null when {@code token} is not an item a player can hold.
     */
    String itemMaterial(String token);

    /**
     * Chat message from the platform language files (players without the mod, and command output).
     *
     * @param key key without a prefix, for example {@code no_mod}
     */
    void message(UUID player, String key, Object... args);

    Logger logger();

    /** Runs the task on the main thread, at once when already there. Dropped when the platform is shutting down. */
    default void runOnMain(Runnable task) {
        task.run();
    }

    /** The API refuses calls from elsewhere, plugins can reach it from any thread. */
    default boolean isMainThread() {
        return true;
    }
}
