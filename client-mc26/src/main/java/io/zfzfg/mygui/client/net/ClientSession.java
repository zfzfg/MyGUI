package io.zfzfg.mygui.client.net;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.MyGuiClient;
import io.zfzfg.mygui.client.render.TextureLoader;
import io.zfzfg.mygui.client.screen.EditorScreen;
import io.zfzfg.mygui.client.screen.PlayerGuiScreen;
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
    private static String serverType = "";

    private ClientSession() {}

    public static boolean isConnected() {
        return welcomed && compatible;
    }

    /** Nur Anzeige – jede Editor-Anfrage prüft der Server erneut. */
    public static boolean isCreator() {
        return isConnected() && creator;
    }

    public static String serverType() {
        return serverType;
    }

    public static void reset() {
        helloSent = welcomed = compatible = creator = false;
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
        MyGuiClient.LOG.info("MyGUI-Handshake gesendet (Protokoll {})", Protocol.VERSION);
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
            MyGuiClient.LOG.warn("Paket {} zu groß ({} Bytes) – nicht gesendet", env.type(), data.length);
            return false;
        }
        if (!ClientPlayNetworking.canSend(MainPayload.TYPE)) return false;
        ClientPlayNetworking.send(new MainPayload(data));
        return true;
    }

    /** Lädt große Daten in Chunks hoch und schließt mit editor.commit ab. Gibt die Commit-ID zurück. */
    public static String upload(String kind, byte[] data) {
        String upload = "u" + IDS.incrementAndGet();
        List<JsonObject> parts = Chunks.split(upload, data);
        if (parts.size() > Limits.MAX_CHUNKS) return null;
        for (JsonObject p : parts) send(Envelope.of(Protocol.EDITOR_CHUNK, p));
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", upload);
        commit.addProperty("kind", kind);
        commit.addProperty("sha256", Chunks.sha256(data));
        return request(Protocol.EDITOR_COMMIT, commit);
    }

    // ── Eingang ─────────────────────────────────────────────────────────────────

    public static void receive(byte[] data) {
        Envelope env;
        try {
            env = EnvelopeCodec.decode(data, Limits.MAX_CLIENTBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            MyGuiClient.LOG.warn("Ungültiges Paket vom Server: {}", e.getMessage());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.gui.screen();
        switch (env.type()) {
            case Protocol.WELCOME -> onWelcome(env);
            case Protocol.ERROR -> notify(Tr.fromServer(env.str("key"), env.arr("args")), true);
            case Protocol.TOAST -> notify(Tr.fromServer(env.str("key"), env.arr("args")), false);
            case Protocol.GUI_OPEN -> {
                JsonObject tree = env.obj("gui");
                try {
                    GuiDefinition gui = GuiCodec.fromTree(tree);
                    JsonObject player = env.obj("player");
                    if (screen instanceof PlayerGuiScreen old) old.markReplaced(); // Server hat schon umgeschaltet
                    mc.gui.setScreen(new PlayerGuiScreen(gui, player == null ? new JsonObject() : player, env.bool("customize")));
                } catch (GuiCodec.CodecException e) {
                    notify(Tr.c(e.key, e.detail == null ? "" : e.detail), true);
                }
            }
            case Protocol.GUI_CLOSE -> {
                if (screen instanceof PlayerGuiScreen p) p.closeFromServer();
            }
            case Protocol.GUI_CUSTOM_RESULT -> {
                if (screen instanceof PlayerGuiScreen p) p.updateOverrides(env.str("gui"), env.obj("player"));
            }
            case Protocol.TEXTURE_CHUNK -> TextureLoader.accept(env);
            // Der Server schickt das nur nach eigener Rechteprüfung – nicht vom lokalen Flag abhängig machen
            case Protocol.EDITOR_OPEN -> mc.gui.setScreen(new EditorScreen(env.str("gui")));
            default -> {
                if (screen instanceof Listener l) l.onEnvelope(env);
                else if (screen != null && EditorScreen.active() != null) EditorScreen.active().onEnvelope(env);
            }
        }
    }

    private static void onWelcome(Envelope env) {
        welcomed = true;
        compatible = env.bool("compatible");
        creator = env.bool("creator");
        serverType = env.str("serverType") == null ? "" : env.str("serverType");
        if (!compatible) {
            int server = env.integer("protocol", -1);
            Component msg = server > Protocol.VERSION
                    ? Tr.c("mygui.handshake.client_outdated", Protocol.VERSION, server)
                    : Tr.c("mygui.handshake.server_outdated", Protocol.VERSION, server);
            notify(msg, true);
        }
        MyGuiClient.LOG.info("MyGUI-Server erkannt: {} (Protokoll {}, kompatibel: {}, Creator: {})", serverType, env.integer("protocol", -1), compatible, creator);
    }

    /** In MyGUI-Screens als Toast, sonst im Chat. */
    public static void notify(Component msg, boolean error) {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc.gui.screen();
        if (s instanceof PlayerGuiScreen || s instanceof EditorScreen || s instanceof io.zfzfg.mygui.client.screen.ImageConverterScreen) {
            Toasts.show(msg, error ? Toasts.Level.ERROR : Toasts.Level.INFO);
        } else if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[MyGUI] ").append(msg));
        }
    }
}
