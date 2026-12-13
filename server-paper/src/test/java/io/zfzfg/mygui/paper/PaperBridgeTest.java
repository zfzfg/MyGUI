package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.server.CommandAccess;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A custom {@link Command} whose permission check or tab completer throws must not break
 * {@code gui.open} or {@code editor.list}: {@code checkCommand} reads it as denied,
 * {@code runnableCommands} skips it and {@code suggestCommand} answers empty.
 */
class PaperBridgeTest {
    private final UUID playerId = UUID.randomUUID();
    private final Player player = playerProxy();
    private final FakeCommandMap commandMap = new FakeCommandMap();
    private Server previousServer;
    private PaperBridge bridge;

    @BeforeEach
    void setUp() throws Exception {
        previousServer = serverField().get(null) instanceof Server server ? server : null;
        serverField().set(null, serverProxy());
        bridge = new PaperBridge(null);
    }

    @AfterEach
    void tearDown() throws Exception {
        serverField().set(null, previousServer);
    }

    @Test
    void checkCommandDeniesCommandWhosePermissionCheckThrows() {
        commandMap.known.put("broken", new ThrowingCommand("broken"));

        assertEquals(CommandAccess.DENIED, bridge.checkCommand(playerId, "broken arg"));
    }

    @Test
    void checkCommandDeniesCommandWhosePermissionCheckFailsToLink() {
        commandMap.known.put("unlinked", new UnlinkableCommand("unlinked"));

        assertEquals(CommandAccess.DENIED, bridge.checkCommand(playerId, "unlinked"));
    }

    @Test
    void checkCommandStillAnswersNormallyForWorkingCommands() {
        commandMap.known.put("allowed", new FixedCommand("allowed", true));
        commandMap.known.put("forbidden", new FixedCommand("forbidden", false));

        assertEquals(CommandAccess.OK, bridge.checkCommand(playerId, "allowed"));
        assertEquals(CommandAccess.DENIED, bridge.checkCommand(playerId, "forbidden arg"));
        assertEquals(CommandAccess.UNKNOWN, bridge.checkCommand(playerId, "missing"));
    }

    @Test
    void runnableCommandsSkipsThrowingCommandAndKeepsTheRest() {
        commandMap.known.put("allowed", new FixedCommand("allowed", true));
        commandMap.known.put("broken", new ThrowingCommand("broken"));
        commandMap.known.put("forbidden", new FixedCommand("forbidden", false));

        assertEquals(List.of("allowed"), bridge.runnableCommands(playerId));
    }

    @Test
    void suggestCommandAnswersEmptyWhenTabCompleteThrows() {
        commandMap.failTabComplete = true;

        assertTrue(bridge.suggestCommand(playerId, "bro").isEmpty());
    }

    @Test
    void suggestCommandPassesSuggestionsThrough() {
        commandMap.suggestions = List.of("broken");

        assertEquals(List.of("broken"), bridge.suggestCommand(playerId, "bro"));
    }

    private Server serverProxy() {
        return (Server) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getPlayer" -> playerId.equals(args[0]) ? player : null;
                    case "getCommandMap" -> commandMap.proxy();
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "paper-bridge-test-server";
                    default -> defaultValue(method.getReturnType());
                });
    }

    private Player playerProxy() {
        return (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> playerId;
                    case "getName" -> "Tester";
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Tester";
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Field serverField() throws Exception {
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        return field;
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }

    /** A {@link CommandMap} whose completer can be told to throw like a broken plugin's would. */
    private final class FakeCommandMap {
        private final Map<String, Command> known = new LinkedHashMap<>();
        private boolean failTabComplete;
        private List<String> suggestions = List.of();
        private CommandMap proxy;

        private CommandMap proxy() {
            if (proxy == null) {
                proxy = (CommandMap) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CommandMap.class},
                        (self, method, args) -> switch (method.getName()) {
                            case "getCommand" -> known.get(args[0]);
                            case "getKnownCommands" -> known;
                            case "tabComplete" -> {
                                if (failTabComplete) throw new IllegalStateException("boom");
                                yield suggestions;
                            }
                            case "equals" -> self == args[0];
                            case "hashCode" -> System.identityHashCode(self);
                            case "toString" -> "paper-bridge-test-command-map";
                            default -> defaultValue(method.getReturnType());
                        });
            }
            return proxy;
        }
    }

    private static class FixedCommand extends Command {
        private final boolean allowed;

        FixedCommand(String name, boolean allowed) {
            super(name);
            this.allowed = allowed;
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return true;
        }

        @Override
        public boolean testPermissionSilent(CommandSender target) {
            return allowed;
        }
    }

    private static final class ThrowingCommand extends Command {
        ThrowingCommand(String name) {
            super(name);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return true;
        }

        @Override
        public boolean testPermissionSilent(CommandSender target) {
            throw new IllegalStateException("boom");
        }
    }

    private static final class UnlinkableCommand extends Command {
        UnlinkableCommand(String name) {
            super(name);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return true;
        }

        @Override
        public boolean testPermissionSilent(CommandSender target) {
            throw new LinkageError("boom");
        }
    }
}
