package io.zfzfg.mygui.client.screen;

import com.google.gson.JsonArray;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.system.MemoryStack;
import com.mojang.blaze3d.platform.InputConstants;

import java.nio.FloatBuffer;
import java.util.ArrayList;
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
        return MenuKeyPlan.merge(published, overrides, protectedKeys());
    }

    public static void accept(Envelope env) {
        String id = env.str("serverId");
        if (!MenuKeyFile.validServerId(id)) {
            reset();
            return;
        }
        boolean switched = !id.equals(serverId);
        serverId = id;
        if (env.body().has("serverName")) {
            String name = env.str("serverName");
            serverName = name == null ? "" : name;
        }
        if (switched) load();
        List<MenuKeyPlan.Published> next = new ArrayList<>();
        for (JsonElement item : env.arr("binds")) {
            if (!item.isJsonObject()) continue;
            JsonObject row = item.getAsJsonObject();
            String kind = text(row, "kind");
            String menu = text(row, "id");
            if (MenuKey.ref(kind, menu) == null) continue;
            MenuKey.Chord chord = MenuKey.chord(text(row, "key"), modifiers(row), false);
            if (chord == null || chord.off()) continue;
            next.add(new MenuKeyPlan.Published(kind, menu, text(row, "title"), chord));
        }
        published = List.copyOf(next);
        synced = true;
        hint();
    }

    /** Null when the menu is off, clashing, or not published. */
    public static String also(String guiId) {
        if (!synced() || guiId == null) return null;
        for (MenuKeyPlan.Row row : rows()) {
            if (!MenuKey.GUI.equals(row.kind()) || !guiId.equals(row.id())) continue;
            if (!row.fires() || row.effective() == null || row.effective().off()) return null;
            return Tr.s("mygui.keys.also", row.effective().label());
        }
        return null;
    }

    public static boolean save(String ref, MenuKey.Chord chord) {
        if (!MenuKeyFile.validServerId(serverId) || fileBroken || MenuKey.kindOf(ref) == null || chord == null) return false;
        overrides.put(ref, chord);
        return write();
    }

    public static boolean useServer(String ref) {
        if (!MenuKeyFile.validServerId(serverId) || fileBroken || MenuKey.kindOf(ref) == null) return false;
        overrides.remove(ref);
        return write();
    }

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
        if (blocked(screen)) return;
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
            if (held.contains(row.ref())) continue;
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
        if (MenuKey.BUILTIN.equals(row.kind()) && MenuKey.EDITOR.equals(row.id())
                && (screen instanceof EditorScreen || screen instanceof GuiListScreen)) {
            minecraft.gui.setScreen(null);
            return;
        }
        if (MenuKey.BUILTIN.equals(row.kind()) && MenuKey.LOOK.equals(row.id()) && screen instanceof LookScreen) {
            minecraft.gui.setScreen(null);
            return;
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
        if (screen instanceof PlayerGuiScreen gui) return gui.menuKeyBlocked();
        if (screen instanceof EditorScreen editor) return editor.menuKeyBlocked();
        if (screen instanceof GuiListScreen list) return list.menuKeyBlocked();
        if (screen instanceof LookScreen look) return look.menuKeyBlocked();
        return false;
    }

    private static void hint() {
        MenuKeyPlan.Hint hint = MenuKeyPlan.hint(hintHash, published);
        if (hint == null) return;
        String list = list(hint);
        Component line = hint.fresh() ? Tr.c("mygui.keys.hint", list) : Tr.c("mygui.keys.hint_new", list);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.sendSystemMessage(Component.literal("[MyGUI] ").append(line));
        hintHash = hint.hash();
        write();
    }

    private static String list(MenuKeyPlan.Hint hint) {
        StringBuilder out = new StringBuilder();
        for (MenuKeyPlan.Published menu : hint.shown()) {
            if (!out.isEmpty()) out.append(", ");
            String name = MenuKey.GUI.equals(menu.kind()) && menu.title() != null && !menu.title().isBlank()
                    ? menu.title() : Tr.s(MenuKey.EDITOR.equals(menu.id()) ? "mygui.keys.editor" : "mygui.keys.look");
            out.append(Tr.s("mygui.keys.opens", menu.server().label(), name));
        }
        if (hint.more() > 0) out.append(" (+").append(hint.more()).append(')');
        return out.toString();
    }

    private static void load() {
        overrides = new LinkedHashMap<>();
        hintHash = "";
        fileBroken = false;
        MenuKeyFile.Data data = MenuKeyFile.read(MenuKeyFile.file(dir(), serverId));
        if (data.broken()) {
            fileBroken = true;
            return;
        }
        overrides.putAll(data.overrides());
        hintHash = data.hintHash();
        if (serverName.isBlank()) serverName = data.name();
    }

    private static boolean write() {
        Set<String> live = new HashSet<>();
        for (MenuKeyPlan.Published menu : published) if (menu.ref() != null) live.add(menu.ref());
        boolean ok = MenuKeyFile.write(dir(), serverId, serverName, hintHash, overrides, live);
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
        var key = InputConstants.getKey(keyId);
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
