package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void anUnreadableTextureDoesNotBlockTheRestOfTheBatch() throws Exception {
        TestServer t = new TestServer(temp);
        String blockedHash = uploaded(t);
        t.upload(Protocol.KIND_TEXTURE, MyGuiServerTest.png(32, 32), null);
        String validHash = t.last().str("hash");

        Path file = temp.resolve("textures").resolve(blockedHash + ".png");
        PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are needed to make a file unreadable");
        Set<PosixFilePermission> readable = view.readAttributes().permissions();
        Set<PosixFilePermission> unreadable = EnumSet.copyOf(readable);
        unreadable.remove(PosixFilePermission.OWNER_READ);
        unreadable.remove(PosixFilePermission.GROUP_READ);
        unreadable.remove(PosixFilePermission.OTHERS_READ);
        view.setPermissions(unreadable);
        try {
            // Root ignores the mode bits, so only keep the test where the file really cannot be read.
            boolean isUnreadable;
            try {
                Files.readAllBytes(file);
                isUnreadable = false;
            } catch (IOException e) {
                isUnreadable = true;
            }
            Assumptions.assumeTrue(isUnreadable, "an unreadable file can still be read here");

            t.receive(Protocol.TEXTURE_REQUEST, request(blockedHash, validHash));

            assertEquals(1, chunks(t, validHash), "the valid texture after the unreadable one is still sent");
            assertEquals(0, chunks(t, blockedHash), "the unreadable texture sends nothing");
            assertEquals(0, storageErrors(t), "no storage error reaches the player");
            assertTrue(t.platform.warnings().stream().noneMatch(warning -> warning.contains("Storage error")),
                    () -> "no storage warning is logged: " + t.platform.warnings());
        } finally {
            if (Files.exists(file)) view.setPermissions(readable);
        }
    }

    private static String uploaded(TestServer t) throws Exception {
        t.platform.perms.add(Permissions.CREATOR);
        t.hello();
        t.upload(Protocol.KIND_TEXTURE, MyGuiServerTest.png(16, 16), null);
        return t.last().str("hash");
    }

    private static JsonObject request(String... hashes) {
        JsonArray requested = new JsonArray();
        for (String hash : hashes) requested.add(hash);
        JsonObject body = new JsonObject();
        body.add("hashes", requested);
        return body;
    }

    private static long storageErrors(TestServer t) throws Exception {
        long count = 0;
        for (byte[] raw : t.platform.sent) {
            Envelope env = EnvelopeCodec.decode(raw, Limits.MAX_CLIENTBOUND_PACKET);
            if (Protocol.ERROR.equals(env.type()) && "mygui.error.storage".equals(env.str("key"))) count++;
        }
        return count;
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
