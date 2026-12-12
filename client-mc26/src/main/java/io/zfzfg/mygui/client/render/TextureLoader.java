package io.zfzfg.mygui.client.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import io.zfzfg.mygui.client.MyGuiClient;
import io.zfzfg.mygui.client.core.TextureCache;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Texturen nach Hash: erst aus dem Speicher, dann aus dem Datei-Cache, sonst beim Server anfragen.
 * Anfragen werden gesammelt und einmal pro Tick verschickt.
 */
public final class TextureLoader {
    private static final Map<String, Identifier> LOADED = new HashMap<>();
    private static final Map<String, int[]> SIZES = new HashMap<>();
    private static final Set<String> REQUESTED = new LinkedHashSet<>();
    private static final Set<String> PENDING = new LinkedHashSet<>();
    /** Hashes whose PNG could not be decoded this session: tried once, then placeholder only until {@link #reset()}. */
    private static final Set<String> BROKEN = new LinkedHashSet<>();
    private static final ChunkAssembler ASSEMBLER = new ChunkAssembler(64, Limits.MAX_TEXTURE_BYTES);
    private static TextureCache cache;

    private TextureLoader() {}

    public static void init() {
        cache = new TextureCache(Minecraft.getInstance().gameDirectory.toPath().resolve("mygui-cache"));
        cache.cleanup();
    }

    /** @return Textur-ID oder {@code null}, solange sie noch lädt */
    public static Identifier get(String hash) {
        if (!Ids.isHash(hash)) return null;
        Identifier id = LOADED.get(hash);
        if (id != null) return id;
        if (BROKEN.contains(hash) || REQUESTED.contains(hash) || PENDING.contains(hash)) return null; // nicht jeden Frame die Platte fragen
        Optional<byte[]> local = cache.read(hash);
        if (local.isPresent()) {
            // register() remembers undecodable data as BROKEN, so a bad cache file is neither retried nor re-logged every frame
            if (register(hash, local.get())) return LOADED.get(hash);
            return null;
        }
        PENDING.add(hash);
        return null;
    }

    /** @return width and height of a loaded texture, or {@code null} */
    public static int[] size(String hash) {
        return SIZES.get(hash);
    }

    /** Einmal pro Client-Tick: gesammelte Anfragen verschicken. */
    public static void tick() {
        if (PENDING.isEmpty() || !ClientSession.isConnected()) return;
        JsonArray arr = new JsonArray();
        var it = PENDING.iterator();
        while (it.hasNext() && arr.size() < 32) {
            String h = it.next();
            arr.add(h);
            REQUESTED.add(h);
            it.remove();
        }
        JsonObject body = new JsonObject();
        body.add("hashes", arr);
        ClientSession.send(Envelope.of(Protocol.TEXTURE_REQUEST, body));
    }

    public static void accept(Envelope env) {
        String hash = env.str("upload");
        if (!Ids.isHash(hash) || !REQUESTED.contains(hash)) return;
        try {
            ASSEMBLER.accept(hash, env.integer("seq", -1), env.integer("total", -1), env.str("data"));
        } catch (ChunkAssembler.ChunkException e) {
            REQUESTED.remove(hash);
            return;
        }
        byte[] data = ASSEMBLER.complete(hash);
        if (data == null) return;
        REQUESTED.remove(hash);
        if (cache.write(hash, data)) register(hash, data);
        else MyGuiClient.LOG.warn("Texture {} does not match its hash, dropped", hash);
    }

    /** Für den Editor: eine gerade hochgeladene Textur sofort anzeigen. */
    public static void putLocal(String hash, byte[] png) {
        if (cache.write(hash, png)) register(hash, png);
    }

    /** The cached file of a texture, checked against its hash. Empty when this client never had it or the cache dropped it. */
    public static Optional<byte[]> cached(String hash) {
        return cache == null || !Ids.isHash(hash) ? Optional.empty() : cache.read(hash);
    }

    /** Nach dem Verlassen des Servers: offene Anfragen und als kaputt gemerkte Texturen vergessen, geladene Texturen behalten. */
    public static void reset() {
        REQUESTED.clear();
        PENDING.clear();
        BROKEN.clear();
    }

    private static boolean register(String hash, byte[] png) {
        try {
            NativeImage img = NativeImage.read(png);
            SIZES.put(hash, new int[]{img.getWidth(), img.getHeight()});
            Identifier id = Identifier.fromNamespaceAndPath(Protocol.NAMESPACE, "tex/" + hash);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "mygui " + hash, img));
            LOADED.put(hash, id);
            return true;
        } catch (IOException | RuntimeException e) {
            BROKEN.add(hash); // the hash matches the data, so re-requesting would only fetch the same undecodable PNG again
            MyGuiClient.LOG.warn("Could not load texture {}: {}", hash, e.getMessage());
            return false;
        }
    }
}
