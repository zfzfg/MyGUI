package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.KeyBindingStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server menu keys: the list a player may open, and the changes an operator saves. */
final class MenuKeyRequests {
    private final MyGuiServer server;

    MenuKeyRequests(MyGuiServer server) {
        this.server = server;
    }

    void handle(Session session, Envelope env) throws IOException {
        switch (env.type()) {
            case Protocol.KEYS_LIST -> sync(session.player, env, false);
            case Protocol.KEYS_ACTIVATE -> activate(session, env);
            case Protocol.KEYS_SET -> set(session, env);
            case Protocol.KEYS_CLEAR -> clear(session, env);
            default -> { }
        }
    }

    void sync(UUID player, Envelope reply, boolean open) {
        if (server.serverId() == null) return;
        JsonObject body = body(player, open);
        Envelope envelope = reply == null ? Envelope.of(Protocol.KEYS_SYNC, body) : Envelope.reply(reply, Protocol.KEYS_SYNC, body);
        server.send(player, envelope);
    }

    /** The keys line for a player without the mod. Empty when this server has no keys. */
    String summary() {
        StringBuilder out = new StringBuilder();
        for (KeyBindingStore.Binding binding : server.menuKeys().bindings()) {
            if (!out.isEmpty()) out.append(", ");
            String name = MenuKey.GUI.equals(binding.kind()) ? title(binding.id()) : MenuKey.EDITOR.equals(binding.id()) ? "Editor" : "Designs";
            out.append(binding.chord().label()).append(": ").append(name);
        }
        return out.toString();
    }

    MyGuiServer.CallResult setKey(UUID actor, boolean console, String kind, String id, String token) throws IOException {
        if (!console && !server.isManage(actor)) return MyGuiServer.CallResult.of("mygui.error.no_permission");
        if (server.serverId() == null) return MyGuiServer.CallResult.of("mygui.error.storage", "server.json");
        String ref = MenuKey.ref(kind, id);
        if (ref == null) return MyGuiServer.CallResult.of("mygui.key.not_published");
        MenuKey.Parsed parsed = MenuKey.parse(token);
        if (!parsed.ok()) return MyGuiServer.CallResult.of("mygui.key.bad_key", token == null ? "" : token);
        MyGuiServer.CallResult released = requireReleased(kind, id);
        if (released != null) return released;
        return store(actor, kind, id, parsed.chord());
    }

    MyGuiServer.CallResult clearKey(UUID actor, boolean console, String kind, String id) throws IOException {
        if (!console && !server.isManage(actor)) return MyGuiServer.CallResult.of("mygui.error.no_permission");
        if (server.serverId() == null) return MyGuiServer.CallResult.of("mygui.error.storage", "server.json");
        if (MenuKey.ref(kind, id) == null) return MyGuiServer.CallResult.of("mygui.key.not_published");
        if (server.menuKeys().isBroken(kind, id)) return MyGuiServer.CallResult.of("mygui.error.storage", id);
        if (!server.menuKeys().clear(kind, id)) return MyGuiServer.CallResult.of("mygui.key.not_published");
        server.platformLog(server.name(actor) + " cleared the menu key " + MenuKey.ref(kind, id));
        server.broadcastMenuKeys();
        return null;
    }

    private void set(Session session, Envelope env) throws IOException {
        if (!server.isManage(session.player)) {
            server.error(session.player, env, "mygui.error.no_permission");
            return;
        }
        if (server.serverId() == null) {
            server.error(session.player, env, "mygui.error.storage", "server.json");
            return;
        }
        String kind = env.str("kind");
        String id = env.str("id");
        if (MenuKey.ref(kind, id) == null) {
            server.error(session.player, env, "mygui.key.not_published");
            return;
        }
        List<String> modifiers = new ArrayList<>();
        for (JsonElement item : env.arr("modifiers")) {
            if (item == null || !item.isJsonPrimitive()) {
                server.error(session.player, env, "mygui.key.bad_key", "");
                return;
            }
            modifiers.add(item.getAsString());
        }
        MenuKey.Chord chord = MenuKey.chord(env.str("key"), modifiers, false);
        if (chord == null || chord.off()) {
            server.error(session.player, env, "mygui.key.bad_key", env.str("key") == null ? "" : env.str("key"));
            return;
        }
        MyGuiServer.CallResult released = requireReleased(kind, id);
        if (released != null) {
            server.error(session.player, env, released.key(), released.args());
            return;
        }
        MyGuiServer.CallResult result = store(session.player, kind, id, chord);
        if (result != null) server.error(session.player, env, result.key(), result.args());
    }

    private void clear(Session session, Envelope env) throws IOException {
        MyGuiServer.CallResult result = clearKey(session.player, false, env.str("kind"), env.str("id"));
        if (result != null) server.error(session.player, env, result.key(), result.args());
    }

    private void activate(Session session, Envelope env) {
        if (server.serverId() == null) {
            server.error(session.player, env, "mygui.key.not_published");
            return;
        }
        String kind = env.str("kind");
        String id = env.str("id");
        if (server.menuKeys().get(kind, id) == null) {
            server.error(session.player, env, "mygui.key.not_published");
            return;
        }
        if (MenuKey.GUI.equals(kind)) {
            OpenResult result = server.openGui(session.player, id, true);
            if (result == OpenResult.OK) return;
            String key = switch (result) {
                case NOT_FOUND -> "mygui.error.gui_not_found";
                case NOT_RELEASED -> "mygui.error.gui_not_released";
                case NO_PERMISSION -> "mygui.error.no_permission";
                case NO_MOD -> "mygui.error.no_mod";
                case OK -> null;
            };
            server.error(session.player, env, key, id);
            return;
        }
        boolean opened = MenuKey.EDITOR.equals(id) ? server.openEditor(session.player, null) : server.openLook(session.player, null);
        if (!opened) server.error(session.player, env, "mygui.error.no_permission");
    }

    private MyGuiServer.CallResult store(UUID actor, String kind, String id, MenuKey.Chord chord) throws IOException {
        KeyBindingStore.Refusal refusal = server.menuKeys().bind(kind, id, chord);
        if (refusal != null) {
            return switch (refusal.problem()) {
                case "duplicate" -> MyGuiServer.CallResult.of("mygui.key.duplicate", refusal.other());
                case "limit" -> MyGuiServer.CallResult.of("mygui.key.limit");
                default -> MyGuiServer.CallResult.of("mygui.error.storage", id);
            };
        }
        server.platformLog(server.name(actor) + " set the menu key " + MenuKey.ref(kind, id) + " to " + chord.label());
        server.broadcastMenuKeys();
        return null;
    }

    private MyGuiServer.CallResult requireReleased(String kind, String id) {
        if (!MenuKey.GUI.equals(kind)) return null;
        if (!server.exists(id)) return MyGuiServer.CallResult.of("mygui.error.gui_not_found", id);
        if (server.liveGui(id) == null) return MyGuiServer.CallResult.of("mygui.key.not_released", id);
        return null;
    }

    private JsonObject body(UUID player, boolean open) {
        JsonObject body = new JsonObject();
        body.addProperty("serverId", server.serverId());
        if (!server.serverName().isBlank()) body.addProperty("serverName", server.serverName());
        JsonArray binds = new JsonArray();
        for (KeyBindingStore.Binding binding : server.menuKeys().bindings()) {
            if (!visible(player, binding)) continue;
            JsonObject row = new JsonObject();
            row.addProperty("kind", binding.kind());
            row.addProperty("id", binding.id());
            row.addProperty("title", MenuKey.GUI.equals(binding.kind()) ? title(binding.id()) : "");
            row.addProperty("key", binding.chord().key());
            JsonArray modifiers = new JsonArray();
            binding.chord().modifiers().forEach(modifiers::add);
            row.add("modifiers", modifiers);
            binds.add(row);
        }
        body.add("binds", binds);
        if (open) body.addProperty("open", true);
        return body;
    }

    private boolean visible(UUID player, KeyBindingStore.Binding binding) {
        return switch (binding.kind()) {
            case MenuKey.GUI -> server.liveGui(binding.id()) != null && server.mayOpen(player, binding.id());
            case MenuKey.BUILTIN -> switch (binding.id()) {
                case MenuKey.EDITOR -> server.isCreator(player) || server.isManage(player);
                case MenuKey.LOOK -> server.canCustomize(player);
                default -> false;
            };
            default -> false;
        };
    }

    private String title(String guiId) {
        GuiDefinition gui = server.liveGui(guiId);
        return gui == null || gui.title == null ? guiId : gui.title;
    }
}
