package io.zfzfg.mygui.client.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.CommandText;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import java.net.URI;
import java.util.ArrayList;
import io.zfzfg.mygui.client.MyGuiClient;
import io.zfzfg.mygui.client.render.TextureLoader;
import io.zfzfg.mygui.client.screen.EditorScreen;
import io.zfzfg.mygui.client.screen.GuiListScreen;
import io.zfzfg.mygui.client.screen.PlayerGuiScreen;
import io.zfzfg.mygui.client.screen.VersionsScreen;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Verbindung zum Server: Handshake, Senden und Verteilen eingehender Nachrichten.
 * Läuft vollständig auf dem Client-Thread (Fabric ruft Receiver dort auf).
 */
public final class ClientSession {
    /** Antworten, die an den offenen Screen gehen (Editor, Konverter). */
    public interface Listener {
        void onEnvelope(Envelope env);
    }

    private static final AtomicInteger IDS = new AtomicInteger();

    private static boolean helloSent;
    private static boolean welcomed;
    private static boolean compatible;
    private static boolean creator;
    private static boolean manage;
    private static boolean console;
    private static boolean versions;
    private static String serverType = "";
    private static boolean papiEnabled;
    private static List<String> allowedPapi = List.of();
    private static List<String> availableDataSources = List.of();

    private ClientSession() {}

    public static boolean isConnected() {
        return welcomed && compatible;
    }

    /** Nur Anzeige – jede Editor-Anfrage prüft der Server erneut. */
    public static boolean isCreator() {
        return isConnected() && creator;
    }

    public static boolean canManage() {
        return isConnected() && manage;
    }

    /** May store a console command. Only affects what the inspector offers. */
    public static boolean canConsole() {
        return isConnected() && console;
    }

    public static boolean canVersions() {
        return isConnected() && versions;
    }

    public static boolean isPapiEnabled() {
        return papiEnabled;
    }

    public static List<String> allowedPapi() {
        return allowedPapi;
    }

    public static List<String> availableDataSources() {
        return availableDataSources;
    }

    /** List replies carry the same flags, so a permission change arrives without reconnecting. */
    public static void applyRights(Envelope env) {
        if (env.body().has("creator")) creator = env.bool("creator");
        if (env.body().has("manage")) manage = env.bool("manage");
        if (env.body().has("console")) console = env.bool("console");
        if (env.body().has("versions")) versions = env.bool("versions");
        // Also reaches someone who became a creator after joining, or a data source registered later
        JsonObject catalog = env.obj("catalog");
        if (catalog != null) {
            if (catalog.get("papiEnabled") != null) papiEnabled = catalog.get("papiEnabled").getAsBoolean();
            if (catalog.get("papi") instanceof com.google.gson.JsonArray papi) {
                List<String> list = new ArrayList<>();
                for (JsonElement je : papi) list.add(je.getAsString());
                allowedPapi = list;
            }
            if (catalog.get("sources") instanceof JsonObject sources) availableDataSources = new ArrayList<>(sources.keySet());
        }
    }

    public static String serverType() {
        return serverType;
    }

    public static void reset() {
        helloSent = welcomed = compatible = creator = manage = console = versions = false;
        io.zfzfg.mygui.client.screen.MenuKeyClient.reset();
        papiEnabled = false;
        allowedPapi = List.of();
        availableDataSources = List.of();
        serverType = "";
    }

    public static void sendHello() {
        if (helloSent || !ClientPlayNetworking.canSend(MainPayload.TYPE)) return;
        helloSent = true;
        JsonObject b = new JsonObject();
        b.addProperty("protocol", Protocol.VERSION);
        b.addProperty("modVersion", MyGuiClient.version());
        b.addProperty("mcVersion", MyGuiClient.minecraftVersion());
        b.addProperty("locale", Minecraft.getInstance().getLanguageManager().getSelected());
        send(Envelope.of(Protocol.HELLO, b));
        MyGuiClient.LOG.info("MyGUI handshake sent (protocol {})", Protocol.VERSION);
    }

    /** Sendet eine Anfrage und gibt ihre ID zurück (für passende Antworten). */
    public static String request(String type, JsonObject body) {
        String id = "c" + IDS.incrementAndGet();
        send(new Envelope(Protocol.VERSION, type, id, body));
        return id;
    }

    public static boolean send(Envelope env) {
        byte[] data = EnvelopeCodec.encode(env);
        if (data.length > Limits.MAX_SERVERBOUND_PACKET) {
            MyGuiClient.LOG.warn("Packet {} is too large ({} bytes), not sent", env.type(), data.length);
            return false;
        }
        if (!ClientPlayNetworking.canSend(MainPayload.TYPE)) return false;
        ClientPlayNetworking.send(new MainPayload(data));
        return true;
    }

    /** Lädt große Daten in Chunks hoch und schließt mit editor.commit ab. Gibt die Commit-ID zurück. */
    public static String upload(String kind, byte[] data) {
        return upload(kind, data, null);
    }

    /** {@code extra} is merged into {@code editor.commit} (release, base version, message). */
    public static String upload(String kind, byte[] data, JsonObject extra) {
        String upload = "u" + IDS.incrementAndGet();
        List<JsonObject> parts = Chunks.split(upload, data);
        if (parts.size() > Limits.MAX_CHUNKS) return null;
        for (JsonObject p : parts) send(Envelope.of(Protocol.EDITOR_CHUNK, p));
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", upload);
        commit.addProperty("kind", kind);
        commit.addProperty("sha256", Chunks.sha256(data));
        if (extra != null) extra.entrySet().forEach(e -> commit.add(e.getKey(), e.getValue()));
        return request(Protocol.EDITOR_COMMIT, commit);
    }

    // ── Eingang ─────────────────────────────────────────────────────────────────

    public static void receive(byte[] data) {
        Envelope env;
        try {
            env = EnvelopeCodec.decode(data, Limits.MAX_CLIENTBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            MyGuiClient.LOG.warn("Invalid packet from the server: {}", e.getMessage());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.gui.screen();
        switch (env.type()) {
            case Protocol.WELCOME -> onWelcome(env);
            case Protocol.ERROR -> {
                notify(Tr.fromServer(env.str("key"), env.arr("args")), true);
                if (screen instanceof PlayerGuiScreen p && env.str("field") != null) p.markRefused(env.str("field"));
            }
            case Protocol.TOAST -> notify(Tr.fromServer(env.str("key"), env.arr("args")), false);
            case Protocol.GUI_OPEN -> {
                JsonObject tree = env.obj("gui");
                try {
                    GuiDefinition gui = GuiCodec.fromTree(tree);
                    JsonObject player = env.obj("player");
                    if (screen instanceof PlayerGuiScreen old) old.markReplaced(); // Server hat schon umgeschaltet
                    boolean versionPreview = env.bool("preview");
                    Screen parent = versionPreview ? screen : null;
                    PlayerGuiScreen opened = new PlayerGuiScreen(gui, player == null ? new JsonObject() : player, env.bool("customize"),
                            parent, versionPreview, env.integer("version", 0), env.str("skinFrom"));
                    mc.gui.setScreen(opened);
                    if (!versionPreview) opened.showKeyHint(io.zfzfg.mygui.client.screen.MenuKeyClient.closeHint(gui.id));
                } catch (GuiCodec.CodecException e) {
                    notify(Tr.c(e.key, e.detail == null ? "" : e.detail), true);
                }
            }
            case Protocol.GUI_OPEN_URL -> {
                String url = env.str("url");
                if (CommandText.isWebUrl(url) && screen instanceof PlayerGuiScreen p) {
                    p.keepSessionOnce();
                    ConfirmLinkScreen.confirmLinkNow(screen, URI.create(url));
                }
            }
            case Protocol.GUI_CLOSE -> {
                if (screen instanceof PlayerGuiScreen p) p.closeFromServer();
                else if (screen instanceof io.zfzfg.mygui.client.screen.LookScreen l && l.guiBehind() != null) mc.gui.setScreen(null);
            }
            case Protocol.GUI_UPDATE -> {
                // The design picker sits on top of an open GUI, which must not miss what changes meanwhile
                PlayerGuiScreen p = screen instanceof PlayerGuiScreen open ? open
                        : screen instanceof io.zfzfg.mygui.client.screen.LookScreen l ? l.guiBehind() : null;
                if (p != null) {
                    if (env.body().has("skinFrom")) p.noteSkin(env.str("skinFrom"));
                    p.applyUpdate(env.str("gui"), env.str("title"), env.obj("values"), env.body().has("elements") && env.body().get("elements").isJsonArray() ? env.body().getAsJsonArray("elements") : null);
                }
            }
            case Protocol.GUI_CUSTOM_RESULT -> {
                if (screen instanceof PlayerGuiScreen p) p.updateOverrides(env.str("gui"), env.obj("player"));
            }
            case Protocol.TEXTURE_CHUNK -> TextureLoader.accept(env);
            // Der Server schickt das nur nach eigener Rechteprüfung – nicht vom lokalen Flag abhängig machen
            case Protocol.EDITOR_OPEN -> mc.gui.setScreen(new EditorScreen(env.str("gui")));
            case Protocol.LOOK_OPEN -> mc.gui.setScreen(new io.zfzfg.mygui.client.screen.LookScreen(null, env.str("gui")));
            case Protocol.KEYS_SYNC -> {
                io.zfzfg.mygui.client.screen.MenuKeyClient.accept(env);
                if (mc.gui.screen() instanceof io.zfzfg.mygui.client.screen.MenuKeysScreen keys) keys.synced();
                else if (env.bool("open")) mc.gui.setScreen(new io.zfzfg.mygui.client.screen.MenuKeysScreen());
            }
            default -> {
                if (screen instanceof Listener l) l.onEnvelope(env);
                else if (screen != null && EditorScreen.active() != null) EditorScreen.active().onEnvelope(env);
            }
        }
    }

    private static void onWelcome(Envelope env) {
        welcomed = true;
        compatible = env.bool("compatible");
        applyRights(env);
        serverType = env.str("serverType") == null ? "" : env.str("serverType");
        if (env.body().has("papiEnabled")) papiEnabled = env.bool("papiEnabled");
        if (env.body().has("allowedPapi") && env.body().get("allowedPapi").isJsonArray()) {
            List<String> list = new ArrayList<>();
            for (JsonElement je : env.arr("allowedPapi")) list.add(je.getAsString());
            allowedPapi = list;
        }
        if (env.body().has("dataSources") && env.body().get("dataSources").isJsonArray()) {
            List<String> list = new ArrayList<>();
            for (JsonElement je : env.arr("dataSources")) list.add(je.getAsString());
            availableDataSources = list;
        }
        if (!compatible) {
            int server = env.integer("protocol", -1);
            Component msg = server > Protocol.VERSION
                    ? Tr.c("mygui.handshake.client_outdated", Protocol.VERSION, server)
                    : Tr.c("mygui.handshake.server_outdated", Protocol.VERSION, server);
            notify(msg, true);
        }
        MyGuiClient.LOG.info("MyGUI server found: {} (protocol {}, compatible: {}, creator: {})", serverType, env.integer("protocol", -1), compatible, creator);
    }

    /** In MyGUI-Screens als Toast, sonst im Chat. */
    public static void notify(Component msg, boolean error) {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc.gui.screen();
        if (s instanceof PlayerGuiScreen || s instanceof EditorScreen || s instanceof io.zfzfg.mygui.client.screen.ImageConverterScreen
                || s instanceof GuiListScreen || s instanceof VersionsScreen || s instanceof io.zfzfg.mygui.client.screen.LookScreen
                || s instanceof io.zfzfg.mygui.client.screen.MenuKeysScreen) {
            Toasts.show(msg, error ? Toasts.Level.ERROR : Toasts.Level.INFO);
        } else if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[MyGUI] ").append(msg));
        }
    }
}
