package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A client cannot make the server send the same texture over and over. */
class TextureRequestTest {
    @TempDir
    Path temp;

    @Test
    void aRepeatInsideTheWindowSendsNothing() throws Exception {
        TestServer t = new TestServer(temp);
        String hash = uploaded(t);

        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(1, chunks(t, hash));
        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(1, chunks(t, hash), "a repeat inside the window sends nothing");

        t.clock.addAndGet(Limits.TEXTURE_RESEND_MS);
        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(2, chunks(t, hash), "after the window the texture is sent again");
    }

    @Test
    void aClockStepBackwardsSendsAgain() throws Exception {
        TestServer t = new TestServer(temp);
        String hash = uploaded(t);

        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(1, chunks(t, hash));

        t.clock.addAndGet(-3_600_000);
        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(2, chunks(t, hash), "a clock that went back counts as elapsed time");
    }

    @Test
    void aNewSessionGetsTheTextureAgain() throws Exception {
        TestServer t = new TestServer(temp);
        String hash = uploaded(t);
        t.receive(Protocol.TEXTURE_REQUEST, request(hash));

        t.server.onQuit(TestServer.PLAYER);
        t.server.onJoin(TestServer.PLAYER);
        t.hello();
        t.receive(Protocol.TEXTURE_REQUEST, request(hash));
        assertEquals(2, chunks(t, hash));
    }

    private static String uploaded(TestServer t) throws Exception {
        t.platform.perms.add(Permissions.CREATOR);
        t.hello();
        t.upload(Protocol.KIND_TEXTURE, MyGuiServerTest.png(16, 16), null);
        return t.last().str("hash");
    }

    private static JsonObject request(String hash) {
        JsonArray hashes = new JsonArray();
        hashes.add(hash);
        JsonObject body = new JsonObject();
        body.add("hashes", hashes);
        return body;
    }

    private static long chunks(TestServer t, String hash) throws Exception {
        long count = 0;
        for (byte[] raw : t.platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.TEXTURE_CHUNK.equals(env.type()) && hash.equals(env.str("upload"))) count++;
        }
        return count;
    }
}
