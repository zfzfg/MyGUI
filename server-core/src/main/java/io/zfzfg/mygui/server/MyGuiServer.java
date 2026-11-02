package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import io.zfzfg.mygui.server.storage.GuiStore;
import io.zfzfg.mygui.server.storage.PlayerDataStore;
import io.zfzfg.mygui.server.storage.TextureStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plattformunabhängiger Server-Kern. Die Adapter leiten Join/Quit, Pakete und Befehle hierher weiter.
 * Jede Anfrage wird erneut gegen die Rechte des Spielers geprüft.
 */
public final class MyGuiServer {
    private static final int MAX_TEXTURE_REQUEST = 32;

    private final PlatformBridge platform;
    private final GuiStore guis;
    private final TextureStore textures;
    private final PlayerDataStore playerData;
    private final ActionWhitelist actions = new ActionWhitelist();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final String modVersion;

    public MyGuiServer(PlatformBridge platform, Path dataDir, String modVersion) {
        this.platform = platform;
        this.modVersion = modVersion;
        this.guis = new GuiStore(dataDir.resolve("guis"), platform.logger());
        this.textures = new TextureStore(dataDir.resolve("textures"));
        this.playerData = new PlayerDataStore(dataDir.resolve("players"));
    }

    // ── Lebenszyklus ────────────────────────────────────────────────────────────

    /** Lädt GUIs neu und setzt die Whitelist. Gibt defekte Dateien und übersprungene Aktionen zurück. */
    public List<String> reload(Map<String, ActionWhitelist.Entry> whitelist) throws IOException {
        List<String> problems = new java.util.ArrayList<>(guis.loadAll());
        actions.replace(whitelist).forEach(a -> problems.add("actions: " + a));
        return problems;
    }

    public void onJoin(UUID player) {
        sessions.put(player, new Session(player));
    }

    public void onQuit(UUID player) {
        sessions.remove(player);
        playerData.unload(player);
    }

    public GuiStore guis() {
        return guis;
    }

    public ActionWhitelist actions() {
        return actions;
    }

    public PlayerDataStore playerData() {
        return playerData;
    }

    public boolean hasMod(UUID player) {
        Session s = sessions.get(player);
        return s != null && s.hasMod;
    }

    // ── Öffentliche API für Befehle ─────────────────────────────────────────────

    public enum OpenResult { OK, NO_MOD, NOT_FOUND, NO_PERMISSION }

    /** Öffnet eine GUI. {@code checkPermission=false}, wenn ein Admin sie für einen Spieler öffnet. */
    public OpenResult openGui(UUID player, String guiId, boolean checkPermission) {
        Session s = sessions.get(player);
        if (s == null || !s.hasMod) {
            platform.message(player, "no_mod");
            return OpenResult.NO_MOD;
        }
        Optional<GuiDefinition> gui = guis.get(guiId);
        if (gui.isEmpty()) return OpenResult.NOT_FOUND;
        if (checkPermission && !mayUse(player, guiId)) return OpenResult.NO_PERMISSION;
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(gui.get()));
        body.add("player", playerData.forGui(player, guiId));
        body.addProperty("customize", platform.hasPermission(player, Permissions.CUSTOMIZE));
        s.openGui = guiId;
        send(player, Envelope.of(Protocol.GUI_OPEN, body));
        return OpenResult.OK;
    }

    public void closeGui(UUID player) {
        Session s = sessions.get(player);
        if (s == null || !s.hasMod) return;
        s.openGui = null;
        send(player, Envelope.of(Protocol.GUI_CLOSE, new JsonObject()));
    }

    /** Öffnet den Editor im Client. Gibt false zurück, wenn Mod oder Recht fehlen. */
    public boolean openEditor(UUID player, String guiId) {
        Session s = sessions.get(player);
        if (s == null || !s.hasMod) {
            platform.message(player, "no_mod");
            return false;
        }
        if (!isCreator(player)) return false;
        JsonObject body = new JsonObject();
        if (guiId != null && Ids.isValid(guiId)) body.addProperty("gui", guiId);
        send(player, Envelope.of(Protocol.EDITOR_OPEN, body));
        return true;
    }

    // ── Eingehende Pakete ───────────────────────────────────────────────────────

    public void onPayload(UUID player, byte[] data) {
        Session s = sessions.computeIfAbsent(player, Session::new);
        if (!s.limiter.tryAcquire()) {
            if (s.droppedPackets++ % 100 == 0) platform.logger().warning("Rate-Limit: Pakete von " + platform.name(player) + " verworfen");
            return;
        }
        Envelope env;
        try {
            env = EnvelopeCodec.decode(data, Limits.MAX_SERVERBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            platform.logger().warning("Ungültiges Paket von " + platform.name(player) + ": " + e.getMessage());
            return;
        }
        if (!Protocol.HELLO.equals(env.type()) && !s.hasMod) return;
        try {
            switch (env.type()) {
                case Protocol.HELLO -> onHello(s, env);
                case Protocol.GUI_CLICK -> onClick(s, env);
                case Protocol.GUI_CLOSED -> {
                    // Nur die GUI schließen, die der Client meint – eine gerade neu geöffnete bleibt aktiv
                    if (s.openGui != null && s.openGui.equals(env.str("gui"))) s.openGui = null;
                }
                case Protocol.GUI_CUSTOM -> onCustom(s, env);
                case Protocol.TEXTURE_REQUEST -> onTextureRequest(s, env);
                case Protocol.EDITOR_LIST, Protocol.EDITOR_LOAD, Protocol.EDITOR_DELETE,
                     Protocol.EDITOR_CHUNK, Protocol.EDITOR_COMMIT -> onEditor(s, env);
                default -> { /* unbekannte Typen ignorieren – neuere Clients dürfen mehr senden */ }
            }
        } catch (IOException e) {
            platform.logger().warning("Speicherfehler: " + e.getMessage());
            error(player, env, "mygui.error.storage");
        }
    }

    private void onHello(Session s, Envelope env) {
        int protocol = env.integer("protocol", -1);
        String locale = env.str("locale");
        if (locale != null && locale.matches("[a-z]{2,3}_[a-z]{2,3}")) s.locale = locale;
        s.modVersion = env.str("modVersion");
        JsonObject body = new JsonObject();
        body.addProperty("protocol", Protocol.VERSION);
        body.addProperty("serverType", platform.serverType());
        body.addProperty("serverVersion", modVersion);
        if (protocol != Protocol.VERSION) {
            body.addProperty("compatible", false);
            send(s.player, Envelope.reply(env, Protocol.WELCOME, body));
            platform.logger().info(platform.name(s.player) + " nutzt Protokoll " + protocol + ", Server " + Protocol.VERSION);
            return;
        }
        s.hasMod = true;
        body.addProperty("compatible", true);
        body.addProperty("creator", isCreator(s.player));
        JsonObject limits = new JsonObject();
        limits.addProperty("maxElements", Limits.MAX_ELEMENTS);
        limits.addProperty("maxWidth", Limits.MAX_GUI_WIDTH);
        limits.addProperty("maxHeight", Limits.MAX_GUI_HEIGHT);
        limits.addProperty("maxTextureSize", Limits.MAX_TEXTURE_SIZE);
        limits.addProperty("maxTextureBytes", Limits.MAX_TEXTURE_BYTES);
        body.add("limits", limits);
        send(s.player, Envelope.reply(env, Protocol.WELCOME, body));
    }

    private void onClick(Session s, Envelope env) {
        String guiId = env.str("gui");
        if (guiId == null || !guiId.equals(s.openGui)) return;
        Optional<GuiDefinition> gui = guis.get(guiId);
        if (gui.isEmpty()) return;
        Optional<Element> element = gui.get().find(env.str("element"));
        if (element.isEmpty() || element.get().action == null || element.get().type == null || !element.get().type.isClickable()) return;
        Action a = element.get().action;
        switch (a.type) {
            case CLOSE -> closeGui(s.player);
            case OPEN_GUI -> {
                OpenResult r = openGui(s.player, a.ref, true);
                if (r == OpenResult.NO_PERMISSION) error(s.player, env, "mygui.error.no_permission");
                else if (r == OpenResult.NOT_FOUND) error(s.player, env, "mygui.error.gui_not_found", a.ref);
            }
            case RUN_PLAYER, RUN_CONSOLE -> {
                Optional<ActionWhitelist.Entry> entry = actions.get(a.ref);
                if (entry.isEmpty()) {
                    error(s.player, env, "mygui.error.action_missing", a.ref);
                    return;
                }
                ActionWhitelist.Entry e = entry.get();
                if (e.permission() != null && !e.permission().isBlank() && !platform.hasPermission(s.player, e.permission())) {
                    error(s.player, env, "mygui.error.no_permission");
                    return;
                }
                String cmd = ActionWhitelist.expand(e.command(), platform.name(s.player));
                // Der Eintrag entscheidet, wie ausgeführt wird – nicht die GUI und nicht der Client
                if (e.asConsole()) platform.runAsConsole(cmd);
                else platform.runAsPlayer(s.player, cmd);
            }
        }
    }

    private void onCustom(Session s, Envelope env) throws IOException {
        String guiId = env.str("gui");
        if (guiId == null || !guiId.equals(s.openGui)) return;
        if (!platform.hasPermission(s.player, Permissions.CUSTOMIZE)) {
            error(s.player, env, "mygui.error.no_permission");
            return;
        }
        Optional<GuiDefinition> gui = guis.get(guiId);
        Optional<Element> element = gui.flatMap(g -> g.find(env.str("element")));
        String path = env.str("path");
        String value = env.str("value");
        if (element.isEmpty() || path == null || element.get().playerEditable == null
                || !element.get().playerEditable.contains(path) || !Style.PLAYER_EDITABLE.contains(path)
                || (value != null && !Colors.isValid(value))) {
            error(s.player, env, "mygui.error.not_editable");
            return;
        }
        playerData.set(s.player, guiId, element.get().id, path, value);
        JsonObject body = new JsonObject();
        body.addProperty("gui", guiId);
        body.add("player", playerData.forGui(s.player, guiId));
        send(s.player, Envelope.reply(env, Protocol.GUI_CUSTOM_RESULT, body));
    }

    private void onTextureRequest(Session s, Envelope env) throws IOException {
        JsonArray hashes = env.arr("hashes");
        int n = 0;
        for (var h : hashes) {
            if (n++ >= MAX_TEXTURE_REQUEST) break;
            if (!h.isJsonPrimitive()) continue;
            String hash = h.getAsString();
            Optional<byte[]> png = textures.read(hash);
            if (png.isEmpty()) continue;
            for (JsonObject chunk : Chunks.split(hash, png.get())) {
                send(s.player, Envelope.of(Protocol.TEXTURE_CHUNK, chunk));
            }
        }
    }

    // ── Editor ──────────────────────────────────────────────────────────────────

    private void onEditor(Session s, Envelope env) throws IOException {
        // Das Creator-Recht wird bei jeder einzelnen Anfrage neu geprüft
        if (!isCreator(s.player)) {
            reject(s.player, env, "mygui.error.no_permission", List.of());
            return;
        }
        switch (env.type()) {
            case Protocol.EDITOR_LIST -> {
                JsonObject body = new JsonObject();
                JsonArray list = new JsonArray();
                guis.titles().forEach((id, title) -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("title", title);
                    list.add(o);
                });
                body.add("guis", list);
                JsonArray acts = new JsonArray();
                actions.names().forEach(acts::add);
                body.add("actions", acts);
                send(s.player, Envelope.reply(env, Protocol.EDITOR_LIST_RESULT, body));
            }
            case Protocol.EDITOR_LOAD -> {
                Optional<GuiDefinition> gui = guis.get(env.str("gui"));
                if (gui.isEmpty()) {
                    reject(s.player, env, "mygui.error.gui_not_found", List.of(), env.str("gui"));
                    return;
                }
                JsonObject body = new JsonObject();
                body.add("gui", GuiCodec.toTree(gui.get()));
                send(s.player, Envelope.reply(env, Protocol.EDITOR_LOAD_RESULT, body));
            }
            case Protocol.EDITOR_DELETE -> {
                String id = env.str("gui");
                if (!guis.delete(id)) {
                    reject(s.player, env, "mygui.error.gui_not_found", List.of(), id);
                    return;
                }
                platform.logger().info(platform.name(s.player) + " hat GUI " + id + " gelöscht");
                JsonObject body = new JsonObject();
                body.addProperty("kind", "delete");
                body.addProperty("gui", id);
                send(s.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
            }
            case Protocol.EDITOR_CHUNK -> {
                try {
                    s.uploads.accept(env.str("upload"), env.integer("seq", -1), env.integer("total", -1), env.str("data"));
                } catch (ChunkAssembler.ChunkException e) {
                    reject(s.player, env, "mygui.error.upload_failed", List.of());
                }
            }
            case Protocol.EDITOR_COMMIT -> onCommit(s, env);
            default -> {}
        }
    }

    private void onCommit(Session s, Envelope env) throws IOException {
        String upload = env.str("upload");
        byte[] data = upload == null ? null : s.uploads.complete(upload);
        if (data == null) {
            if (upload != null) s.uploads.cancel(upload);
            reject(s.player, env, "mygui.error.upload_failed", List.of());
            return;
        }
        if (!Chunks.sha256(data).equals(env.str("sha256"))) {
            reject(s.player, env, "mygui.error.upload_failed", List.of());
            return;
        }
        String kind = env.str("kind");
        if (Protocol.KIND_TEXTURE.equals(kind)) {
            try {
                String hash = textures.store(data);
                JsonObject body = new JsonObject();
                body.addProperty("kind", Protocol.KIND_TEXTURE);
                body.addProperty("hash", hash);
                send(s.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
            } catch (TextureStore.RejectedException e) {
                reject(s.player, env, e.key, List.of(), e.args);
            }
        } else if (Protocol.KIND_GUI.equals(kind)) {
            if (data.length > Limits.MAX_GUI_JSON_BYTES) {
                reject(s.player, env, "mygui.error.upload_too_large", List.of(), Limits.MAX_GUI_JSON_BYTES / 1024);
                return;
            }
            GuiDefinition gui;
            try {
                gui = GuiCodec.fromJson(new String(data, StandardCharsets.UTF_8));
            } catch (GuiCodec.CodecException e) {
                reject(s.player, env, e.key, List.of(), e.detail);
                return;
            }
            boolean isNew = !guis.has(gui.id);
            if (isNew && guis.size() >= Limits.MAX_GUIS) {
                reject(s.player, env, "mygui.error.too_many_guis", List.of(), Limits.MAX_GUIS);
                return;
            }
            String selfId = gui.id;
            List<ValidationIssue> issues = GuiValidator.validate(gui, actions::has, id -> guis.has(id) || id.equals(selfId));
            Set<String> textureIssues = new HashSet<>();
            if (gui.background != null && gui.background.texture != null && !textures.has(gui.background.texture)) textureIssues.add(null);
            for (Element e : gui.elements) if (e != null && e.style != null && e.style.icon != null && !textures.has(e.style.icon)) textureIssues.add(e.id);
            List<ValidationIssue> all = new java.util.ArrayList<>(issues);
            textureIssues.forEach(id -> all.add(new ValidationIssue(id, "mygui.validation.texture_missing")));
            if (!all.isEmpty()) {
                reject(s.player, env, "mygui.error.validation_failed", all, all.size());
                return;
            }
            guis.save(gui);
            platform.logger().info(platform.name(s.player) + " hat GUI " + gui.id + (isNew ? " erstellt" : " gespeichert"));
            JsonObject body = new JsonObject();
            body.addProperty("kind", Protocol.KIND_GUI);
            body.addProperty("gui", gui.id);
            body.addProperty("created", isNew);
            send(s.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
        } else {
            reject(s.player, env, "mygui.error.upload_failed", List.of());
        }
    }

    // ── Hilfen ──────────────────────────────────────────────────────────────────

    public boolean isCreator(UUID player) {
        return platform.hasPermission(player, Permissions.CREATOR);
    }

    public boolean mayUse(UUID player, String guiId) {
        return platform.hasPermission(player, Permissions.USE_ALL) || platform.hasPermission(player, Permissions.use(guiId));
    }

    private void send(UUID player, Envelope env) {
        platform.send(player, EnvelopeCodec.encode(env));
    }

    private void error(UUID player, Envelope request, String key, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        send(player, Envelope.reply(request, Protocol.ERROR, body));
    }

    private void reject(UUID player, Envelope request, String key, List<ValidationIssue> issues, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        JsonArray list = new JsonArray();
        for (ValidationIssue i : issues) {
            JsonObject o = new JsonObject();
            if (i.elementId() != null) o.addProperty("element", i.elementId());
            o.addProperty("key", i.key());
            o.add("args", toArray(i.args()));
            list.add(o);
        }
        body.add("issues", list);
        send(player, Envelope.reply(request, Protocol.EDITOR_REJECTED, body));
    }

    private static JsonArray toArray(Object... args) {
        JsonArray a = new JsonArray();
        if (args != null) for (Object o : args) a.add(new JsonPrimitive(String.valueOf(o)));
        return a;
    }
}
