package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.server.storage.GroupStore;
import io.zfzfg.mygui.server.storage.LookStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Handles look.* requests: the design list, a design for one player or for all, groups and aliases. */
final class LookRequests {
    private final MyGuiServer server;
    private final PlatformBridge platform;
    private final LookStore looks;
    private final GroupStore groups;

    LookRequests(MyGuiServer server, PlatformBridge platform, LookStore looks, GroupStore groups) {
        this.server = server;
        this.platform = platform;
        this.looks = looks;
        this.groups = groups;
    }

    private boolean lookAllowed(UUID player, String type) {
        return switch (type) {
            case Protocol.LOOK_LIST, Protocol.LOOK_SET -> platform.hasPermission(player, Permissions.CUSTOMIZE);
            case Protocol.LOOK_GROUP, Protocol.LOOK_ALIAS -> server.isCreator(player);
            default -> false;
        };
    }

    void handle(Session session, Envelope env) throws IOException {
        if (!lookAllowed(session.player, env.type())) {
            server.error(session.player, env, "mygui.error.no_permission");
            return;
        }
        switch (env.type()) {
            case Protocol.LOOK_LIST -> sendLookList(session, env);
            case Protocol.LOOK_SET -> setLook(session, env);
            case Protocol.LOOK_GROUP -> editGroup(session, env);
            case Protocol.LOOK_ALIAS -> editAlias(session, env);
            default -> { }
        }
    }

    private void sendLookList(Session session, Envelope env) {
        boolean creator = server.isCreator(session.player);
        JsonObject body = new JsonObject();
        body.addProperty("creator", creator);
        body.add("groups", server.groupList());
        JsonArray list = new JsonArray();
        for (String id : server.guiIds()) {
            if (!creator && (server.liveGui(id) == null || !server.mayOpen(session.player, id))) continue;
            list.add(lookRow(session.player, id, creator));
        }
        body.add("guis", list);
        server.send(session.player, Envelope.reply(env, Protocol.LOOK_LIST_RESULT, body));
    }

    private JsonObject lookRow(UUID player, String id, boolean creator) {
        JsonObject row = new JsonObject();
        row.addProperty("id", id);
        GuiDefinition stored = server.guis().get(id).orElseGet(() -> server.versions().latest(id).orElse(null));
        row.addProperty("title", stored == null || stored.title == null ? "" : server.shownTitle(player, id, stored.title));
        LookStore.Look look = looks.get(id);
        if (look.group() != null) row.addProperty("group", look.group());
        if (creator && look.alias() != null) row.addProperty("alias", look.alias());
        if (look.skin() != null) row.addProperty("serverSkin", look.skin());
        String fileSkin = stored == null || stored.background == null ? null : stored.background.skin;
        if (fileSkin != null) row.addProperty("fileSkin", fileSkin);
        String personal = server.playerData().skin(player, id);
        String from = personal != null ? "personal" : look.skin() != null ? "server" : "file";
        String shown = personal != null ? personal : look.skin() != null ? look.skin() : fileSkin;
        row.addProperty("skinFrom", from);
        if (shown != null) row.addProperty("skin", shown);
        server.addProvider(row, id);
        return row;
    }

    private void setLook(Session session, Envelope env) throws IOException {
        if (!env.body().has("skin")) {
            server.error(session.player, env, "mygui.look.bad_skin");
            return;
        }
        String skin = env.str("skin");
        if (wrongType(env.body(), "skin") || (skin != null && !Skins.isValid(skin))) {
            server.error(session.player, env, "mygui.look.bad_skin");
            return;
        }
        if (wrongType(env.body(), "scope")) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        String scope = env.str("scope");
        if (scope == null) scope = "self";
        if (!"self".equals(scope) && !"all".equals(scope)) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        if ("all".equals(scope) && !server.isCreator(session.player)) {
            server.error(session.player, env, "mygui.error.no_permission");
            return;
        }
        boolean hasGui = env.body().has("gui");
        boolean hasGroup = env.body().has("group");
        boolean hasPack = env.body().has("pack");
        if ((hasGui ? 1 : 0) + (hasGroup ? 1 : 0) + (hasPack ? 1 : 0) != 1) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        List<String> ids = lookTargets(session, env, scope, hasGui, hasGroup, hasPack);
        if (ids == null) return;
        // A personal choice only makes sense for what this player can open
        if ("self".equals(scope)) ids = ids.stream().filter(id -> server.mayOpen(session.player, id)).toList();
        // One blocked file must not stop the rest: finish every GUI, refresh the ones that took
        // the new design, then report the first failure like a single failed save.
        List<String> applied = new ArrayList<>();
        IOException failure = null;
        for (String id : ids) {
            try {
                applyLook(session.player, id, scope, skin);
                applied.add(id);
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        for (String id : applied) server.refreshOpen(id);
        if (failure != null) throw failure;
        server.toast(session.player, "mygui.look.saved");
        sendLookList(session, env);
    }

    /** Null means the caller already answered with an error. */
    private List<String> lookTargets(Session session, Envelope env, String scope, boolean hasGui, boolean hasGroup, boolean hasPack) {
        if (hasGui) {
            if (presentButNotString(env.body(), "gui")) {
                server.error(session.player, env, "mygui.look.usage");
                return null;
            }
            String id = env.str("gui");
            if (!Ids.isValid(id) || !server.exists(id)) {
                server.error(session.player, env, "mygui.error.gui_not_found", id);
                return null;
            }
            if ("self".equals(scope)) {
                // A GUI nobody can open yet answers like a missing one: mayOpen alone would reveal a draft and store a skin for it.
                if (server.liveGui(id) == null) {
                    server.error(session.player, env, "mygui.error.gui_not_found", id);
                    return null;
                }
                if (!server.mayOpen(session.player, id)) {
                    server.error(session.player, env, "mygui.look.not_open", id);
                    return null;
                }
            }
            return List.of(id);
        }
        if (!server.isCreator(session.player)) {
            server.error(session.player, env, "mygui.error.no_permission");
            return null;
        }
        if (hasGroup) {
            if (presentButNotString(env.body(), "group")) {
                server.error(session.player, env, "mygui.look.usage");
                return null;
            }
            String group = env.str("group");
            if (!Ids.isValid(group) || (!groups.known(group) && looks.members(group).isEmpty())) {
                server.error(session.player, env, "mygui.look.group_missing", group);
                return null;
            }
            return looks.members(group).stream().filter(server::exists).toList();
        }
        String pack = env.str("pack");
        if (pack == null || pack.isBlank() || pack.length() > Limits.MAX_TITLE_LENGTH || CommandText.hasControl(pack)) {
            server.error(session.player, env, "mygui.look.usage");
            return null;
        }
        List<String> ids = new ArrayList<>();
        for (String id : server.guiIds()) if (pack.equals(server.providers().owner(id))) ids.add(id);
        if (ids.isEmpty()) {
            server.error(session.player, env, "mygui.look.pack_empty", pack);
            return null;
        }
        return ids;
    }

    private void applyLook(UUID player, String guiId, String scope, String skin) throws IOException {
        if ("self".equals(scope)) {
            server.playerData().setSkin(player, guiId, skin);
            return;
        }
        if (looks.isBroken(guiId)) throw new IOException("Not overwriting the broken look file " + guiId);
        looks.save(guiId, looks.get(guiId).withSkin(skin));
        platform.logger().info(server.name(player) + " set the default design of " + guiId + " to " + (skin == null ? "the file" : skin));
    }

    private void editGroup(Session session, Envelope env) throws IOException {
        String op = env.str("op");
        if (op == null) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        switch (op) {
            case "create" -> {
                String id = env.str("id");
                String title = env.str("title");
                if (!Ids.isValid(id) || !GroupStore.validTitle(title)) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                if (groups.known(id)) {
                    server.error(session.player, env, "mygui.look.group_exists", id);
                    return;
                }
                if (groups.all().size() >= Limits.MAX_GROUPS) {
                    server.error(session.player, env, "mygui.look.group_full", Limits.MAX_GROUPS);
                    return;
                }
                groups.create(id, title);
            }
            case "rename" -> {
                if (presentButNotString(env.body(), "id")) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                String id = env.str("id");
                String title = env.str("title");
                if (!groups.known(id)) {
                    server.error(session.player, env, "mygui.look.group_missing", id);
                    return;
                }
                if (!GroupStore.validTitle(title)) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                groups.rename(id, title);
            }
            case "delete" -> {
                String id = env.str("id");
                if (!Ids.isValid(id)) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                // A broken group file refuses the delete, so memberships must not go first
                if (groups.isBroken()) throw new IOException("Not overwriting the broken group file");
                looks.clearGroup(id);
                groups.delete(id);
            }
            case "add" -> {
                if (presentButNotString(env.body(), "id")) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                String id = env.str("id");
                String gui = env.str("gui");
                if (!groups.known(id)) {
                    server.error(session.player, env, "mygui.look.group_missing", id);
                    return;
                }
                if (presentButNotString(env.body(), "gui")) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                if (!Ids.isValid(gui) || !server.exists(gui)) {
                    server.error(session.player, env, "mygui.error.gui_not_found", gui);
                    return;
                }
                if (looks.isBroken(gui)) {
                    server.error(session.player, env, "mygui.error.storage", gui);
                    return;
                }
                looks.save(gui, looks.get(gui).withGroup(id));
            }
            case "remove" -> {
                if (presentButNotString(env.body(), "gui")) {
                    server.error(session.player, env, "mygui.look.usage");
                    return;
                }
                String gui = env.str("gui");
                if (!Ids.isValid(gui) || !server.exists(gui)) {
                    server.error(session.player, env, "mygui.error.gui_not_found", gui);
                    return;
                }
                if (looks.isBroken(gui)) {
                    server.error(session.player, env, "mygui.error.storage", gui);
                    return;
                }
                looks.save(gui, looks.get(gui).withGroup(null));
            }
            default -> {
                server.error(session.player, env, "mygui.look.usage");
                return;
            }
        }
        server.toast(session.player, "mygui.look.saved");
        sendLookList(session, env);
    }

    /** Present but neither a string nor the explicit null clear; {@code Envelope.str} alone would read both as null. */
    private static boolean wrongType(JsonObject body, String key) {
        JsonElement value = body.get(key);
        return value != null && !value.isJsonNull()
                && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString());
    }

    /** Present but not a string, an explicit null included: a gui or group target has no null clear. */
    private static boolean presentButNotString(JsonObject body, String key) {
        JsonElement value = body.get(key);
        return value != null
                && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString());
    }

    private void editAlias(Session session, Envelope env) throws IOException {
        if (!env.body().has("gui") || !env.body().has("alias")) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        if (presentButNotString(env.body(), "gui")) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        String gui = env.str("gui");
        if (!Ids.isValid(gui)) {
            server.error(session.player, env, "mygui.error.gui_not_found", gui);
            return;
        }
        if (wrongType(env.body(), "alias")) {
            server.error(session.player, env, "mygui.look.usage");
            return;
        }
        MyGuiServer.CallResult result = server.assignAlias(session.player, false, gui, env.str("alias"));
        if (result != null) {
            server.error(session.player, env, result.key(), result.args());
            return;
        }
        server.toast(session.player, "mygui.look.alias_saved");
        sendLookList(session, env);
    }
}
