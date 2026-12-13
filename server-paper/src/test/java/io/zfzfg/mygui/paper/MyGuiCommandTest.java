package io.zfzfg.mygui.paper;

import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.server.CommandAccess;
import io.zfzfg.mygui.server.MyGuiServer;
import io.zfzfg.mygui.server.Permissions;
import io.zfzfg.mygui.server.PlatformBridge;
import io.zfzfg.mygui.server.storage.VersionStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /mygui open} for another player and {@code /mygui versions} must answer
 * {@code no_permission} before they look the GUI up, or the reply tells an
 * unauthorized sender which ids exist (drafts included). {@code /mygui view}
 * must not repeat the no-mod line the core already sent.
 */
class MyGuiCommandTest {
    @TempDir
    Path dir;

    private final Map<UUID, Set<String>> permsOf = new ConcurrentHashMap<>();
    private final Map<UUID, Player> playersById = new ConcurrentHashMap<>();
    private final Map<UUID, List<String>> chatOf = new ConcurrentHashMap<>();
    private MyGuiServer core;
    private MyGuiCommand command;

    @BeforeEach
    void setUp() throws Exception {
        Messages messages = messages();
        FakeBridge bridge = new FakeBridge(messages);
        core = new MyGuiServer(bridge, dir, "test");
        core.reload(Map.of());
        GuiDefinition draft = new GuiDefinition();
        draft.id = "draft";
        draft.title = "Draft";
        assertEquals(VersionStore.Status.SAVED,
                core.versions().save(draft, "draft", null, "tester", false, null, g -> {}).status());

        MyGuiPlugin plugin = allocate(MyGuiPlugin.class);
        setField(MyGuiPlugin.class, plugin, "core", core);
        setField(MyGuiPlugin.class, plugin, "messages", messages);
        command = new MyGuiCommand(plugin);
    }

    @Test
    void openForOtherWithoutAdminAnswersNoPermissionForDraftAndMissingAlike() {
        Player sender = player("NoAdmin");
        command.onCommand(sender, null, "mygui", new String[]{"open", "draft", "Target"});
        List<String> forDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"open", "missing", "Target"});
        List<String> forMissing = chat(sender);

        assertEquals(1, forDraft.size());
        assertTrue(forDraft.get(0).contains("don't have permission"), forDraft.toString());
        assertEquals(forDraft, forMissing, "a missing id must look exactly like an existing draft");
    }

    @Test
    void openForOtherWithAdminStillReportsMissingGui() {
        Player sender = player("Admin", Permissions.ADMIN);
        command.onCommand(sender, null, "mygui", new String[]{"open", "missing", "Target"});

        List<String> chat = chat(sender);
        assertEquals(1, chat.size());
        assertTrue(chat.get(0).contains("no GUI called \"missing\""), chat.toString());
    }

    @Test
    void versionsWithoutRightsAnswersNoPermissionForDraftAndMissingAlike() {
        Player sender = player("Plain");
        command.onCommand(sender, null, "mygui", new String[]{"versions", "draft"});
        List<String> listDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"versions", "missing"});
        List<String> listMissing = chat(sender);

        command.onCommand(sender, null, "mygui", new String[]{"versions", "draft", "delete", "old"});
        List<String> deleteDraft = chat(sender);
        command.onCommand(sender, null, "mygui", new String[]{"versions", "missing", "delete", "old"});
        List<String> deleteMissing = chat(sender);

        for (List<String> reply : List.of(listDraft, deleteDraft)) {
            assertEquals(1, reply.size());
            assertTrue(reply.get(0).contains("don't have permission"), reply.toString());
        }
        assertEquals(listDraft, listMissing, "a missing id must look exactly like an existing draft");
        assertEquals(deleteDraft, deleteMissing, "a missing id must look exactly like an existing draft");
    }

    @Test
    void versionsWithRightsStillReportsMissingGuiAndListsDraft() {
        Player viewer = player("Viewer", Permissions.VERSIONS);
        command.onCommand(viewer, null, "mygui", new String[]{"versions", "missing"});
        List<String> missing = chat(viewer);
        assertEquals(1, missing.size());
        assertTrue(missing.get(0).contains("no GUI called \"missing\""), missing.toString());

        command.onCommand(viewer, null, "mygui", new String[]{"versions", "draft"});
        List<String> listed = chat(viewer);
        assertTrue(listed.stream().anyMatch(line -> line.contains("Versions of draft")), listed.toString());
        assertTrue(listed.stream().anyMatch(line -> line.contains("v1")), listed.toString());

        Player manager = player("Manager", Permissions.MANAGE);
        command.onCommand(manager, null, "mygui", new String[]{"versions", "missing", "delete", "old"});
        List<String> deleteMissing = chat(manager);
        assertEquals(1, deleteMissing.size());
        assertTrue(deleteMissing.get(0).contains("no GUI called \"missing\""), deleteMissing.toString());
    }

    @Test
    void viewWithoutModSendsNoModOnce() {
        Player sender = player("Viewer", Permissions.VERSIONS);
        core.onJoin(sender.getUniqueId());
        command.onCommand(sender, null, "mygui", new String[]{"view", "draft"});

        List<String> chat = chat(sender);
        assertEquals(1, chat.size(), "the core and the command must not both send the no-mod line");
        assertTrue(chat.get(0).contains("needs the MyGUI mod"), chat.toString());
    }

    private List<String> chat(Player player) {
        List<String> chat = chatOf.getOrDefault(player.getUniqueId(), List.of());
        chatOf.put(player.getUniqueId(), new ArrayList<>());
        return chat;
    }

    /** A {@link Player} stub that records chat as plain text and reads its rights from {@link #permsOf}. */
    private Player player(String name, String... permissions) {
        UUID id = UUID.randomUUID();
        permsOf.put(id, Set.of(permissions));
        chatOf.put(id, new ArrayList<>());
        Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "locale" -> Locale.ENGLISH;
                    case "hasPermission" -> args[0] instanceof Permission permission
                            ? permsOf.get(id).contains(permission.getName())
                            : permsOf.get(id).contains((String) args[0]);
                    case "sendMessage" -> {
                        chatOf.computeIfAbsent(id, ignored -> new ArrayList<>()).add(plain(args[0]));
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> name;
                    default -> defaultValue(method.getReturnType());
                });
        playersById.put(id, player);
        return player;
    }

    private static String plain(Object value) {
        if (value instanceof Component component) return PlainTextComponentSerializer.plainText().serialize(component);
        if (value instanceof ComponentLike like) return PlainTextComponentSerializer.plainText().serialize(like.asComponent());
        if (value instanceof String[] lines) return String.join("\n", lines);
        return String.valueOf(value);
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

    /** The core sends through the bridge; the bridge writes chat like PaperBridge does. */
    private final class FakeBridge implements PlatformBridge {
        private final Messages messages;
        private final Logger logger = Logger.getAnonymousLogger();

        FakeBridge(Messages messages) {
            this.messages = messages;
            logger.setUseParentHandlers(false);
        }

        @Override public String serverType() { return "test"; }
        @Override public void send(UUID player, byte[] payload) {}
        @Override public boolean hasPermission(UUID player, String permission) {
            return permsOf.getOrDefault(player, Set.of()).contains(permission);
        }
        @Override public String name(UUID player) {
            Player found = playersById.get(player);
            return found == null ? "Tester" : found.getName();
        }
        @Override public boolean isOnline(String name) { return false; }
        @Override public boolean runAsPlayer(UUID player, String command) { return false; }
        @Override public boolean runAsConsole(String command) { return false; }
        @Override public CommandAccess checkCommand(UUID player, String commandLine) { return CommandAccess.UNKNOWN; }
        @Override public List<String> runnableCommands(UUID player) { return List.of(); }
        @Override public List<String> suggestCommand(UUID player, String partial) { return List.of(); }
        @Override public String itemMaterial(String token) { return null; }
        @Override public void message(UUID player, String key, Object... args) {
            Player target = playersById.get(player);
            if (target != null) messages.send(target, key, args);
        }
        @Override public Logger logger() { return logger; }
    }

    /** Real language files, without a JavaPlugin to load them from. */
    private static Messages messages() throws Exception {
        Messages messages = allocate(Messages.class);
        setField(Messages.class, messages, "en", properties("messages_en.properties"));
        setField(Messages.class, messages, "de", properties("messages_de.properties"));
        return messages;
    }

    private static Properties properties(String name) throws Exception {
        Properties properties = new Properties();
        try (InputStream in = MyGuiCommandTest.class.getResourceAsStream("/" + name)) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }

    private static void setField(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** A plugin instance with only the fields the command reads; no server ever starts. */
    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        return (T) ((sun.misc.Unsafe) theUnsafe.get(null)).allocateInstance(type);
    }
}
