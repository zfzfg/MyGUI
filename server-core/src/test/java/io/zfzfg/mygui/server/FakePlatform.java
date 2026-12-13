package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.CommandText;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Records what the core sends and runs. One permission set, as if every request came from the same player. */
final class FakePlatform implements PlatformBridge {
    final List<byte[]> sent = new ArrayList<>();
    /** Per player, for tests with more than one. {@link #sent} still holds everything in order. */
    final Map<UUID, List<byte[]>> sentTo = new java.util.HashMap<>();
    final Set<String> perms = new HashSet<>();
    /** Rights of one player. A player without an entry here uses {@link #perms}. */
    final Map<UUID, Set<String>> permsOf = new java.util.HashMap<>();
    final List<String> console = new ArrayList<>(), asPlayer = new ArrayList<>(), messages = new ArrayList<>();
    /** Item names this platform treats as vanilla items, lower case, such as {@code diamond}. */
    public final Set<String> items = new HashSet<>();

    final Map<String, CommandAccess> commandAccess = new java.util.HashMap<>();
    final List<String> suggestions = new ArrayList<>();
    boolean explode, failRunnableCommands;
    /** Players whose sends fail, to prove one broken session does not stop the others. */
    final Set<UUID> failSendFor = new HashSet<>();
    /** Players whose sends overflow the stack, for the same isolation proof with an {@code Error}. */
    final Set<UUID> overflowSendFor = new HashSet<>();
    boolean mainThread = true;
    /** Everything logged at warning or above. */
    final List<String> warnings = new ArrayList<>();
    /** Failures the core swallowed and logged. Quiet for a test, but they still have to be noticed. */
    final List<String> severe = new ArrayList<>();
    private final List<String> warned = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();

    FakePlatform() {
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) warnings.add(record.getMessage());
                if (record.getLevel().intValue() >= Level.SEVERE.intValue()) severe.add(record.getMessage() + ": " + record.getThrown());
                else if (record.getLevel() == Level.WARNING) warned.add(record.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
    }

    final Set<String> onlineNames = new HashSet<>(Set.of("Tester"));
    int online = 1;
    int max = 20;
    String worldName = "world";
    double currentTps = 20.0;
    int ping = 10;
    boolean papiActive = false;
    final List<String> allowedPapiList = new ArrayList<>();
    final Map<String, String> papiValues = new java.util.HashMap<>();
    final Map<String, List<Map<String, String>>> topStats = new java.util.HashMap<>();

    public String serverType() { return "test-platform"; }
    public void send(UUID player, byte[] payload) {
        if (failSendFor.contains(player)) throw new IllegalStateException("boom");
        if (overflowSendFor.contains(player)) throw new StackOverflowError("boom");
        sent.add(payload);
        sentTo.computeIfAbsent(player, id -> new ArrayList<>()).add(payload);
    }
    public boolean hasPermission(UUID player, String permission) {
        Set<String> own = permsOf.get(player);
        return (own != null ? own : perms).contains(permission);
    }
    public String name(UUID player) { return "Tester"; }
    public boolean isOnline(String name) { return onlineNames.contains(name); }
    public int onlineCount() { return online; }
    public int maxPlayers() { return max; }
    public String playerWorld(UUID player) { return worldName; }
    public double tps() { return currentTps; }
    public int playerPing(UUID player) { return ping; }
    public boolean isPapiAvailable() { return papiActive; }
    public boolean isPapiAllowed(String identifier) {
        if (allowedPapiList.isEmpty() || allowedPapiList.contains("*")) return true;
        return allowedPapiList.contains(identifier);
    }
    public String resolvePapi(UUID player, String identifier) { return papiValues.get(identifier); }
    public List<String> allowedPapi() { return allowedPapiList; }
    public List<Map<String, String>> topStatistic(String stat, int limit) { return topStats.getOrDefault(stat, List.of()); }
    public List<Map<String, String>> onlinePlayers(int limit) {
        return List.of(Map.of("rank", "1", "name", "Tester", "ping", ping + "ms", "world", worldName));
    }
    public boolean runAsPlayer(UUID player, String command) {
        if (explode) throw new IllegalStateException("boom");
        asPlayer.add(command);
        return true;
    }
    public boolean runAsConsole(String command) {
        if (explode) throw new IllegalStateException("boom");
        console.add(command);
        return true;
    }
    public CommandAccess checkCommand(UUID player, String commandLine) {
        return commandAccess.getOrDefault(CommandText.firstToken(commandLine), CommandAccess.UNKNOWN);
    }
    public List<String> runnableCommands(UUID player) {
        if (failRunnableCommands) throw new IllegalStateException("boom");
        return commandAccess.entrySet().stream().filter(e -> e.getValue() == CommandAccess.OK).map(Map.Entry::getKey).sorted().toList();
    }
    public List<String> suggestCommand(UUID player, String partial) { return suggestions; }

    @Override
    public String itemMaterial(String token) {
        if (token == null) return null;
        String key = token.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) key = key.substring("minecraft:".length());
        return items.contains(key) ? key : null;
    }

    public void message(UUID player, String key, Object... args) { messages.add(key); }
    public Logger logger() { return logger; }

    List<String> warnings() { return warned; }
    public boolean isMainThread() { return mainThread; }
}
