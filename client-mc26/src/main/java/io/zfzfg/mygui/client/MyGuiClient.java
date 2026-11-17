package io.zfzfg.mygui.client;

import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.net.MainPayload;
import io.zfzfg.mygui.client.render.TextureLoader;
import io.zfzfg.mygui.client.ui.EditorLook;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MyGuiClient implements ClientModInitializer {
    public static final String MOD_ID = "mygui";
    public static final Logger LOG = LoggerFactory.getLogger("MyGUI");

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.clientboundPlay().register(MainPayload.TYPE, MainPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(MainPayload.TYPE, MainPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(MainPayload.TYPE, (payload, context) -> ClientSession.receive(payload.data()));

        // hello, sobald der Server den Kanal kennt – bei Paper kommt die Registrierung nach dem Join
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ClientSession.sendHello());
        ServerboundPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(MainPayload.TYPE.id())) ClientSession.sendHello();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClientSession.reset();
            TextureLoader.reset();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            TextureLoader.tick();
            EditorLook.tick();
            io.zfzfg.mygui.client.screen.MenuKeyClient.tick(client);
        });
        // Registers the unbound controls-menu entry. PauseScreen keeps its buttons in a private grid, so there is no pause button.
        io.zfzfg.mygui.client.screen.MenuKeyClient.OPEN_SCREEN.getName();

        EditorLook.load();

        TextureLoader.init();
        LOG.info("MyGUI {} loaded", version());
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer(MOD_ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    public static String minecraftVersion() {
        return FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }
}
