package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.MenuKeyFile;
import io.zfzfg.mygui.client.core.MenuKeyPlan;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.system.MemoryStack;
import com.mojang.blaze3d.platform.InputConstants;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The effective menu key for this server, and the one controls-menu binding that opens the keys screen.
 * Personal rows live in {@code config/mygui-keys}. The server never hears them.
 */
public final class MenuKeyClient {
    /** Unbound. The operator cannot move this; Minecraft's controls screen can, and it is the same on every server. */
    public static final KeyMapping OPEN_SCREEN = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.mygui.menu_keys",
            InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.getValue(),
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("mygui", "mygui"))));

    private static String serverId = "";
    private static String serverName = "";
    private static boolean synced;
    private static boolean fileBroken;
    private static List<MenuKeyPlan.Published> published = List.of();
    private static Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
    private static String hintHash = "";
    /** Menus whose "G closes" line this player has seen on this server. */
    private static List<String> seen = List.of();
    /** The server allows menus the player adds. */
    private static boolean playerBinds;
    /** GUIs the player could add, from the last answer to {@code keys.list}. */
    private static List<MenuKeyPlan.Addable> addable = List.of();
    private static boolean addableKnown;
    private static Map<String, String> ownTitles = Map.of();
    /** Every server key, only sent to operators. Null when this client is not told. */
    private static Map<String, MenuKey.Chord> serverKeys;
    /** A key just asked the server for this menu. The GUI that opens next gets the "G closes" line once. */
    private static String pendingOpen;
    private static long pendingAt;
    private static final Set<String> held = new HashSet<>();
    /** The keys screen is waiting for a press. That press must not also open a menu. */
    public static boolean capturing;

    private MenuKeyClient() {}

    public static void reset() {
        serverId = "";
        serverName = "";
        synced = false;
        fileBroken = false;
        published = List.of();
        overrides = new LinkedHashMap<>();
        hintHash = "";
        seen = List.of();
        playerBinds = false;
        addable = List.of();
        addableKnown = false;
        ownTitles = Map.of();
        serverKeys = null;
        pendingOpen = null;
        held.clear();
        capturing = false;
    }

    public static boolean synced() {
        return synced && ClientSession.isConnected();
    }

    public static String serverName() {
        return serverName.isBlank() ? Tr.s("mygui.keys.this_server") : serverName;
    }

    public static List<MenuKeyPlan.Row> rows() {
        return MenuKeyPlan.merge(published, overrides, protectedKeys(), playerBinds, ownTitles);
    }

    public static boolean playerBinds() {
        return synced() && playerBinds;
    }

    public static List<MenuKeyPlan.Addable> addable() {
        return addable;
    }

    /** False until the keys screen got its list, so an own menu is not called unavailable too early. */
    public static boolean addableKnown() {
        return addableKnown;
    }

    /** The operator's key for a menu: from the full list operators get, else from what this player may open. */
    public static MenuKey.Chord serverKey(String kind, String id) {
        String ref = MenuKey.ref(kind, id);
        if (ref == null) return null;
        if (serverKeys != null) return serverKeys.get(ref);
        for (MenuKeyPlan.Published menu : published) if (ref.equals(menu.ref())) return menu.server();
        return null;
    }

    /** The vanilla control a personal key would clash with, or null. */
    public static String vanillaName(MenuKey.Chord chord) {
        return MenuKeyPlan.vanilla(chord, protectedKeys());
    }

    /** The other menu that already uses this chord, or null. */
    public static MenuKeyPlan.Row takenBy(String ref, MenuKey.Chord chord) {
        return MenuKeyPlan.taken(rows(), ref, chord);
    }

    /** A new personal row for {@code ref} (null: a menu not chosen yet) would push another one out of the file. */
    public static boolean full(String ref) {
        return MenuKeyPlan.full(overrides, MenuKeyPlan.live(published, overrides, playerBinds), ref);
    }

    /** {@code Shift+Y} with the main key as this keyboard layout prints it, the way the controls screen shows it. */
    public static String label(MenuKey.Chord chord) {
        return chord == null ? "" : chord.label(MenuKeyClient::keyName);
    }

    private static String keyName(String keyId) {
        try {
            return InputConstants.getKey(keyId).getDisplayName().getString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static void accept(Envelope env) {
        String id = env.str("serverId");
        if (!MenuKeyFile.validServerId(id)) {
            reset();
            return;
        }
        boolean switched = !id.equals(serverId);
        serverId = id;
        // Absent means the operator set no name. Another server's name, or the file's, would label the wrong server.
        String name = env.str("serverName");
        serverName = name == null ? "" : name;
        if (switched) {
            addable = List.of();
            addableKnown = false;
            ownTitles = Map.of();
            load();
        }
        List<MenuKeyPlan.Published> next = new ArrayList<>();
        for (JsonElement item : env.arr("binds")) {
            if (!item.isJsonObject()) continue;
            JsonObject row = item.getAsJsonObject();
            MenuKey.Chord chord = chordOf(row);
            if (chord == null) continue;
            next.add(new MenuKeyPlan.Published(text(row, "kind"), text(row, "id"), text(row, "title"), chord));
        }
        published = List.copyOf(next);
        playerBinds = env.bool("playerBinds");
        if (!playerBinds) {
            addable = List.of();
            ownTitles = Map.of();
        } else if (env.body().has("addable") && env.body().get("addable").isJsonArray()) {
            acceptAddable(env);
        }
        serverKeys = null;
        if (env.body().has("all") && env.body().get("all").isJsonArray()) {
            Map<String, MenuKey.Chord> all = new HashMap<>();
            for (JsonElement item : env.arr("all")) {
                if (!item.isJsonObject()) continue;
                MenuKey.Chord chord = chordOf(item.getAsJsonObject());
                if (chord != null) all.put(MenuKey.ref(text(item.getAsJsonObject(), "kind"), text(item.getAsJsonObject(), "id")), chord);
            }
            serverKeys = Map.copyOf(all);
        }
        synced = true;
        hint();
    }

    private static void acceptAddable(Envelope env) {
        List<MenuKeyPlan.Addable> list = new ArrayList<>();
        Map<String, String> titles = new HashMap<>();
        for (JsonElement item : env.arr("addable")) {
            if (!item.isJsonObject()) continue;
            MenuKeyPlan.Addable gui = new MenuKeyPlan.Addable(text(item.getAsJsonObject(), "id"), text(item.getAsJsonObject(), "title"));
            if (gui.ref() == null) continue;
            list.add(gui);
            titles.put(gui.id(), gui.title());
        }
        addable = List.copyOf(list);
        ownTitles = Map.copyOf(titles);
        addableKnown = true;
    }

    /** Null when the menu is off, clashing, or not published. */
    public static String also(String guiId) {
        if (!synced() || guiId == null) return null;
        for (MenuKeyPlan.Row row : rows()) {
            if (!MenuKey.GUI.equals(row.kind()) || !guiId.equals(row.id())) continue;
            if (!row.fires() || row.effective() == null || row.effective().off()) return null;
            return Tr.s("mygui.keys.also", label(row.effective()));
        }
        return null;
    }

    /**
     * Whether this key press is the key of the given menu, so the screen it opened can close. Editor, GUI list and
     * Designs ask this after their own shortcuts: G on the canvas is the grid, not a menu. The press that opened the
     * screen is still held and doesn't count, also not as key repeat.
     */
    public static boolean pressed(KeyEvent event, String kind, String id) {
        String ref = MenuKey.ref(kind, id);
        if (!synced() || capturing || ref == null || held.contains(ref)) return false;
        String name = InputConstants.getKey(event).getName();
        for (MenuKeyPlan.Row row : rows()) {
            if (!ref.equals(row.ref()) || !row.fires()) continue;
            MenuKey.Chord chord = row.effective();
            if (!chord.key().equals(name) || chord.modifiers().contains("shift") != event.hasShiftDown()
                    || chord.modifiers().contains("ctrl") != event.hasControlDown() || chord.modifiers().contains("alt") != event.hasAltDown()) return false;
            held.add(ref);
            return true;
        }
        return false;
    }

    /**
     * The short "G closes" line for a GUI that just opened, or null. Only the first time a key opened
     * this GUI on this server; remembering it is part of the personal file.
     */
    public static String closeHint(String guiId) {
        String ref = MenuKey.ref(MenuKey.GUI, guiId);
        String pending = pendingOpen;
        if (ref != null && ref.equals(pending)) pendingOpen = null;
        if (!synced() || !MenuKeyPlan.closeHint(pending, pendingAt, System.currentTimeMillis(), ref, seen)) return null;
        for (MenuKeyPlan.Row row : rows()) {
            if (!ref.equals(row.ref()) || !row.fires()) continue;
            seen = MenuKeyPlan.seen(seen, ref);
            write();
            return Tr.s("mygui.keys.closes", label(row.effective()));
        }
        return null;
    }

    public static boolean save(String ref, MenuKey.Chord chord) {
        if (!MenuKeyFile.validServerId(serverId) || fileBroken || MenuKey.kindOf(ref) == null || chord == null) return false;
        Map<String, MenuKey.Chord> next = new LinkedHashMap<>(overrides);
        next.put(ref, chord);
        if (!write(next)) return false;
        overrides = next;
        return true;
    }

    /** Drops the personal row: a published menu follows the server key again, the player's own menu is gone. */
    public static boolean useServer(String ref) {
        if (!MenuKeyFile.validServerId(serverId) || fileBroken || MenuKey.kindOf(ref) == null) return false;
        Map<String, MenuKey.Chord> next = new LinkedHashMap<>(overrides);
        next.remove(ref);
        if (!write(next)) return false;
        overrides = next;
        return true;
    }

    public static boolean hasRow(String ref) {
        return ref != null && overrides.containsKey(ref);
    }

    /**
     * Fires menu keys with no screen open, or over a player GUI, where another menu's key replaces it and its own closes it.
     * In the editor, the GUI list and Designs it only follows which keys are let go: they handle their own key in
     * {@code keyPressed}, after their shortcuts, through {@link #pressed}.
     */
    public static void tick(Minecraft minecraft) {
        if (OPEN_SCREEN.consumeClick() && minecraft.gui.screen() == null) {
            minecraft.gui.setScreen(new MenuKeysScreen());
            return;
        }
        if (!synced() || capturing) {
            held.clear();
            return;
        }
        Screen screen = minecraft.gui.screen();
        if (screen != null && !menuScreen(screen)) {
            held.clear();
            return;
        }
        boolean firing = screen == null || screen instanceof PlayerGuiScreen;
        if (firing && blocked(screen)) return;
        boolean shift = down(InputConstants.KEY_LSHIFT) || down(InputConstants.KEY_RSHIFT);
        boolean ctrl = down(InputConstants.KEY_LCONTROL) || down(InputConstants.KEY_RCONTROL);
        boolean alt = down(InputConstants.KEY_LALT) || down(InputConstants.KEY_RALT);
        Set<String> still = new HashSet<>();
        for (MenuKeyPlan.Row row : rows()) {
            if (!row.fires() || row.effective() == null || row.effective().off()) continue;
            MenuKey.Chord chord = row.effective();
            if (chord.modifiers().contains("shift") != shift || chord.modifiers().contains("ctrl") != ctrl || chord.modifiers().contains("alt") != alt)
                continue;
            if (!down(chord.key())) continue;
            still.add(row.ref());
            if (!firing || held.contains(row.ref())) continue;
            held.add(row.ref());
            fire(minecraft, screen, row);
            return;
        }
        held.retainAll(still);
    }

    /** The press that was just recorded is already down. Remember it so the tick does not open the menu. */
    public static void suppress(String ref) {
        if (ref != null) held.add(ref);
    }

    private static void fire(Minecraft minecraft, Screen screen, MenuKeyPlan.Row row) {
        if (screen instanceof PlayerGuiScreen gui && MenuKey.GUI.equals(row.kind()) && row.id().equals(gui.guiId())) {
            minecraft.gui.setScreen(null);
            return;
        }
        if (MenuKey.GUI.equals(row.kind())) {
            pendingOpen = row.ref();
            pendingAt = System.currentTimeMillis();
        }
        JsonObject body = new JsonObject();
        body.addProperty("kind", row.kind());
        body.addProperty("id", row.id());
        ClientSession.send(Envelope.of(Protocol.KEYS_ACTIVATE, body));
    }

    private static boolean menuScreen(Screen screen) {
        return screen instanceof PlayerGuiScreen || screen instanceof EditorScreen || screen instanceof GuiListScreen || screen instanceof LookScreen;
    }

    private static boolean blocked(Screen screen) {
        if (screen != null && screen.getFocused() instanceof EditBox) return true;
        return screen instanceof PlayerGuiScreen gui && gui.menuKeyBlocked();
    }

    private static void hint() {
        MenuKeyPlan.Hint hint = MenuKeyPlan.hint(hintHash, published, rows());
        if (hint == null) return;
        Component line;
        if (hint.blocked()) line = Tr.c("mygui.keys.hint_blocked");
        else line = hint.fresh() ? Tr.c("mygui.keys.hint", list(hint)) : Tr.c("mygui.keys.hint_new", list(hint));
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.sendSystemMessage(Component.literal("[MyGUI] ").append(line));
        hintHash = hint.hash();
        write();
    }

    private static String list(MenuKeyPlan.Hint hint) {
        StringBuilder out = new StringBuilder();
        for (MenuKeyPlan.Row row : hint.shown()) {
            if (!out.isEmpty()) out.append(", ");
            out.append(Tr.s("mygui.keys.opens", label(row.effective()), name(row)));
        }
        if (hint.more() > 0) out.append(" (+").append(hint.more()).append(')');
        return out.toString();
    }

    /** The GUI's title, its id when it has none, or the translated name of Editor and Designs. */
    public static String name(MenuKeyPlan.Row row) {
        if (MenuKey.GUI.equals(row.kind())) return row.title() != null && !row.title().isBlank() ? row.title() : row.id();
        return Tr.s(MenuKey.EDITOR.equals(row.id()) ? "mygui.keys.editor" : "mygui.keys.look");
    }

    private static void load() {
        overrides = new LinkedHashMap<>();
        hintHash = "";
        seen = List.of();
        fileBroken = false;
        MenuKeyFile.Data data = MenuKeyFile.read(MenuKeyFile.file(dir(), serverId));
        if (data.broken()) {
            fileBroken = true;
            return;
        }
        overrides.putAll(data.overrides());
        hintHash = data.hintHash();
        seen = data.seen();
    }

    private static boolean write() {
        return write(overrides);
    }

    /** Writes the given rows first, so a failed write leaves memory at what the file says. */
    private static boolean write(Map<String, MenuKey.Chord> rows) {
        boolean ok = MenuKeyFile.write(dir(), serverId, serverName, hintHash, rows, MenuKeyPlan.live(published, rows, playerBinds), seen);
        if (!ok) fileBroken = MenuKeyFile.read(MenuKeyFile.file(dir(), serverId)).broken();
        return ok;
    }

    private static java.nio.file.Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("mygui-keys");
    }

    private static Map<String, String> protectedKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.options == null) return Map.of();
        Options options = minecraft.options;
        List<KeyMapping> mappings = new ArrayList<>(List.of(options.keyInventory, options.keyDrop, options.keySwapOffhand, options.keyChat,
                options.keyCommand, options.keyAttack, options.keyUse, options.keyShift, options.keySprint, options.keyJump,
                options.keyUp, options.keyDown, options.keyLeft, options.keyRight, options.keyScreenshot, options.keyFullscreen));
        if (options.keyHotbarSlots != null) for (KeyMapping slot : options.keyHotbarSlots) mappings.add(slot);
        // Its press opens the keys screen first, so a menu on the same key would never open
        mappings.add(OPEN_SCREEN);
        Map<String, String> out = new LinkedHashMap<>();
        for (KeyMapping mapping : mappings) {
            if (mapping == null || mapping.isUnbound()) continue;
            var key = KeyMappingHelper.getBoundKeyOf(mapping);
            if (key == null || InputConstants.UNKNOWN.equals(key)) continue;
            out.putIfAbsent(key.getName(), Component.translatable(mapping.getName()).getString());
        }
        return out;
    }

    private static boolean down(int code) {
        return InputConstants.isKeyDown(code);
    }

    private static boolean down(String keyId) {
        InputConstants.Key key;
        try {
            key = InputConstants.getKey(keyId);
        } catch (RuntimeException e) {
            // A name this Minecraft doesn't know throws, and an exception here would end the client tick every time
            return false;
        }
        if (key == null || InputConstants.UNKNOWN.equals(key)) return false;
        if (key.getType() == InputConstants.Type.MOUSE) {
            int button = key.getValue();
            if (button <= 0) return false;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FloatBuffer x = stack.mallocFloat(1);
                FloatBuffer y = stack.mallocFloat(1);
                int bits = SDLMouse.SDL_GetMouseState(x, y);
                return (bits & (1 << (button - 1))) != 0;
            }
        }
        return InputConstants.isKeyDown(key.getValue());
    }

    /** A server row: a menu reference and a real key. Null when either is missing or not allowed. */
    private static MenuKey.Chord chordOf(JsonObject row) {
        if (MenuKey.ref(text(row, "kind"), text(row, "id")) == null) return null;
        MenuKey.Chord chord = MenuKey.chord(text(row, "key"), modifiers(row), false);
        return chord == null || chord.off() ? null : chord;
    }

    private static List<String> modifiers(JsonObject row) {
        List<String> mods = new ArrayList<>();
        if (!row.has("modifiers") || !row.get("modifiers").isJsonArray()) return mods;
        for (JsonElement item : row.getAsJsonArray("modifiers")) if (item.isJsonPrimitive()) mods.add(item.getAsString());
        return mods;
    }

    private static String text(JsonObject row, String key) {
        return row.has(key) && row.get(key).isJsonPrimitive() ? row.get(key).getAsString() : "";
    }
}
