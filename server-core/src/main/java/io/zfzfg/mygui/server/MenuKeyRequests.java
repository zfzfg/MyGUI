package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.KeyBindingStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server menu keys: the list a player may open, and the changes an operator saves.
 * With {@code keys.allow-player-binds} a player may also give a key to a released GUI without a server key.
 * That opens like {@code /mygui open} for oneself, so it needs no right beyond the GUI's own access rule.
 */
final class MenuKeyRequests {
    private final MyGuiServer server;

    MenuKeyRequests(MyGuiServer server) {
        this.server = server;
    }

    void handle(Session session, Envelope env) throws IOException {
        switch (env.type()) {
            // The keys screen asks when it opens, so only it pays for the list of GUIs a player could add
            case Protocol.KEYS_LIST -> sync(session.player, env, false, addableDue(session));
            case Protocol.KEYS_ACTIVATE -> activate(session, env);
            case Protocol.KEYS_SET -> set(session, env);
            case Protocol.KEYS_CLEAR -> clear(session, env);
            default -> { }
        }
    }

    void sync(UUID player, Envelope reply, boolean open) {
        sync(player, reply, open, false);
    }

    /** Up to 512 rows answer one small packet, so a repeated {@code keys.list} only gets them every few seconds. */
    private boolean addableDue(Session session) {
        if (!server.playerBinds()) return false;
        long now = server.now();
        // A clock that went back sends the list again rather than never
        if (session.addableSentAt != Long.MIN_VALUE && now >= session.addableSentAt && now - session.addableSentAt < Limits.ADDABLE_RESEND_MS)
            return false;
        session.addableSentAt = now;
        return true;
    }

    private void sync(UUID player, Envelope reply, boolean open, boolean addable) {
        if (server.serverId() == null) return;
        JsonObject body = body(player, open, addable);
        Envelope envelope = reply == null ? Envelope.of(Protocol.KEYS_SYNC, body) : Envelope.reply(reply, Protocol.KEYS_SYNC, body);
        server.send(player, envelope);
    }

    /**
     * The keys line for a player without the mod: only menus that player may open, like {@code binds}.
     * {@code viewer} null is the console, which sees every key. The adapter passes the two names in the viewer's language.
     * Empty when there is nothing to list.
     */
    String summary(UUID viewer, String editorName, String lookName) {
        StringBuilder out = new StringBuilder();
        for (KeyBindingStore.Binding binding : server.menuKeys().bindings()) {
            if (viewer != null && !visible(viewer, binding)) continue;
            if (!out.isEmpty()) out.append(", ");
            String name = MenuKey.GUI.equals(binding.kind()) ? title(viewer, binding.id()) : MenuKey.EDITOR.equals(binding.id()) ? editorName : lookName;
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
        // arr() reads any non-array as empty, so a present non-array must be refused instead of stored as a plain chord
        if (env.body().has("modifiers") && !env.body().get("modifiers").isJsonArray()) {
            server.error(session.player, env, "mygui.key.bad_key", "");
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
        // A player's own key only ever names a GUI, and openGui checks the access rule like /mygui open
        boolean own = server.playerBinds() && MenuKey.GUI.equals(kind) && MenuKey.ref(kind, id) != null;
        KeyBindingStore.Binding binding = server.menuKeys().get(kind, id);
        // A server key this player would not get in keys.sync answers like no key at all, so probing cannot tell a bound menu from an unbound one
        if (!own && (binding == null || !visible(session.player, binding))) {
            server.error(session.player, env, "mygui.key.not_published");
            return;
        }
        if (MenuKey.GUI.equals(kind)) {
            MyGuiServer.OpenOutcome outcome = server.attemptOpen(session.player, id, true, Map.of());
            if (outcome == MyGuiServer.OpenOutcome.OK || outcome == MyGuiServer.OpenOutcome.TOO_LARGE) return;
            String key = switch (outcome) {
                case NOT_FOUND -> "mygui.error.gui_not_found";
                case NOT_RELEASED -> "mygui.error.gui_not_released";
                case NO_PERMISSION -> "mygui.error.no_permission";
                case NO_MOD -> "mygui.error.no_mod";
                case OK, TOO_LARGE -> null;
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

    private JsonObject body(UUID player, boolean open, boolean addable) {
        JsonObject body = new JsonObject();
        body.addProperty("serverId", server.serverId());
        if (!server.serverName().isBlank()) body.addProperty("serverName", server.serverName());
        JsonArray binds = new JsonArray();
        for (KeyBindingStore.Binding binding : server.menuKeys().bindings()) {
            if (!visible(player, binding)) continue;
            JsonObject row = row(binding);
            row.addProperty("title", MenuKey.GUI.equals(binding.kind()) ? title(player, binding.id()) : "");
            binds.add(row);
        }
        body.add("binds", binds);
        // The operator page shows every key, also on GUIs this operator may not open, so it doesn't offer a taken key as free
        if (server.isManage(player)) {
            JsonArray all = new JsonArray();
            for (KeyBindingStore.Binding binding : server.menuKeys().bindings()) all.add(row(binding));
            body.add("all", all);
        }
        if (server.playerBinds()) {
            body.addProperty("playerBinds", true);
            if (addable) body.add("addable", addable(player));
        }
        if (open) body.addProperty("open", true);
        return body;
    }

    private static JsonObject row(KeyBindingStore.Binding binding) {
        JsonObject row = new JsonObject();
        row.addProperty("kind", binding.kind());
        row.addProperty("id", binding.id());
        row.addProperty("key", binding.chord().key());
        JsonArray modifiers = new JsonArray();
        binding.chord().modifiers().forEach(modifiers::add);
        row.add("modifiers", modifiers);
        return row;
    }

    /** Released GUIs this player may open that have no server key: what the keys screen offers to add. Tab completion already names these. */
    private JsonArray addable(UUID player) {
        JsonArray out = new JsonArray();
        for (String id : server.guiIds()) {
            if (out.size() >= Limits.MAX_GUIS) break;
            if (server.menuKeys().get(MenuKey.GUI, id) != null || server.liveGui(id) == null || !server.mayOpen(player, id)) continue;
            JsonObject row = new JsonObject();
            row.addProperty("id", id);
            row.addProperty("title", title(player, id));
            out.add(row);
        }
        return out;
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

    /**
     * The released title resolved for this viewer, or the id when it is missing or resolves to blank:
     * an empty name would read as the editor or the designs.
     */
    private String title(UUID viewer, String guiId) {
        GuiDefinition gui = server.liveGui(guiId);
        if (gui == null || gui.title == null) return guiId;
        String shown = server.shownTitle(viewer, guiId, gui.title);
        return shown == null || shown.isBlank() ? guiId : shown;
    }
}
