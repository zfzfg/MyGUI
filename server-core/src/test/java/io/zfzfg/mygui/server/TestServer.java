package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** A core with a fake platform and one joined player. The clock only moves when a test moves it. */
final class TestServer {
    static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    final FakePlatform platform = new FakePlatform();
    final AtomicLong clock = new AtomicLong(10_000_000);
    final MyGuiServer server;
    final Path dir;
    private int uploads;

    TestServer(Path dir) throws IOException {
        this.dir = dir;
        server = new MyGuiServer(platform, dir, "test");
        server.setClock(clock::get);
        server.reload(Map.of(
                "shop_buy", new ActionWhitelist.Entry("eco take %player% 100", true, Permissions.PUBLIC, "Buy"),
                "vip", new ActionWhitelist.Entry("kit vip", false, "group.vip", "Kit")));
        server.onJoin(PLAYER);
    }

    /** Sends a packet like the channel listener does. The clock moves so the rate limiter never interferes. */
    void receive(String type, JsonObject body) {
        receiveAs(PLAYER, type, body);
    }

    void receiveAs(UUID player, String type, JsonObject body) {
        clock.addAndGet(1000);
        server.onPayload(player, EnvelopeCodec.encode(new Envelope(Protocol.VERSION, type, "r", body)));
    }

    void hello() {
        helloAs(PLAYER);
    }

    void helloAs(UUID player) {
        JsonObject body = new JsonObject();
        body.addProperty("protocol", Protocol.VERSION);
        body.addProperty("locale", "de_de");
        receiveAs(player, Protocol.HELLO, body);
    }

    /** The last packet this player got, or null. */
    Envelope lastTo(UUID player) throws EnvelopeCodec.ProtocolException {
        List<byte[]> sent = platform.sentTo.getOrDefault(player, List.of());
        return sent.isEmpty() ? null : EnvelopeCodec.decode(sent.get(sent.size() - 1), Limits.MAX_CLIENTBOUND_PACKET);
    }

    void upload(String kind, byte[] data, JsonObject extra) {
        String id = "u" + uploads++;
        for (JsonObject chunk : Chunks.split(id, data)) receive(Protocol.EDITOR_CHUNK, chunk);
        JsonObject commit = new JsonObject();
        commit.addProperty("upload", id);
        commit.addProperty("kind", kind);
        commit.addProperty("sha256", Chunks.sha256(data));
        if (extra != null) extra.entrySet().forEach(e -> commit.add(e.getKey(), e.getValue()));
        receive(Protocol.EDITOR_COMMIT, commit);
    }

    Envelope last() throws EnvelopeCodec.ProtocolException {
        List<byte[]> sent = platform.sent;
        return EnvelopeCodec.decode(sent.get(sent.size() - 1), Limits.MAX_CLIENTBOUND_PACKET);
    }
}
