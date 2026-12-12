package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Chunks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

/** Uploaded images are decoded under limits and written anew, so nothing the client sent reaches another player unchanged. */
class TextureStoreTest {
    @TempDir
    Path dir;

    private static byte[] png(int w, int h) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFFFF0000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static void writeChunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }

    /** A 16x16 PNG with its header claiming another size, with a correct checksum. */
    private static byte[] forgedSize(int w, int h) throws IOException {
        byte[] original = png(16, 16);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        out.write(original, 0, 8);
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream ihdr = new DataOutputStream(header);
        ihdr.writeInt(w);
        ihdr.writeInt(h);
        ihdr.write(Arrays.copyOfRange(original, 24, 29));
        writeChunk(data, "IHDR", header.toByteArray());
        out.write(original, 33, original.length - 33);
        return out.toByteArray();
    }

    /** A valid PNG with a text chunk behind the header. */
    private static byte[] withText(String text) throws IOException {
        byte[] original = png(16, 16);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(original, 0, 33);
        writeChunk(new DataOutputStream(out), "tEXt", ("Comment\0" + text).getBytes(StandardCharsets.ISO_8859_1));
        out.write(original, 33, original.length - 33);
        return out.toByteArray();
    }

    private void assertRejected(byte[] data, String key, String hint) {
        var e = assertThrows(TextureStore.RejectedException.class, () -> new TextureStore(dir).store(data), hint);
        assertEquals(key, e.key, hint);
    }

    @Test
    void wrongSizesAreRefused() throws Exception {
        TextureStore store = new TextureStore(dir);
        for (int[] size : new int[][]{{8, 8}, {17, 17}, {32, 16}, {16, 32}, {512, 512}, {100, 100}})
            assertRejected(png(size[0], size[1]), "mygui.error.texture_size", size[0] + "x" + size[1]);
        assertNotNull(store.store(png(Limits.MIN_TEXTURE_SIZE, Limits.MIN_TEXTURE_SIZE)));
        assertNotNull(store.store(png(Limits.MAX_TEXTURE_SIZE, Limits.MAX_TEXTURE_SIZE)));
    }

    @Test
    void aForgedHeaderIsRefusedBeforeDecoding() throws Exception {
        for (int[] size : new int[][]{{65536, 65536}, {1 << 30, 1 << 30}, {Integer.MAX_VALUE, Integer.MAX_VALUE}, {0, 0}, {-1, -1}, {256, 257}})
        {
            // Decoding these would take gigabytes of memory, so getting an answer at all is the point
            var e = assertThrows(TextureStore.RejectedException.class, () -> new TextureStore(dir).store(forgedSize(size[0], size[1])));
            assertTrue(e.key.equals("mygui.error.texture_size") || e.key.equals("mygui.error.texture_invalid"), e.key);
        }
    }

    @Test
    void anythingButAPngIsRefused() throws Exception {
        byte[] good = png(16, 16);
        assertRejected(null, "mygui.error.texture_invalid", "null");
        assertRejected(new byte[0], "mygui.error.texture_invalid", "empty");
        assertRejected("<svg/>".getBytes(StandardCharsets.UTF_8), "mygui.error.texture_invalid", "text");
        assertRejected(Arrays.copyOf(good, good.length / 2), "mygui.error.texture_invalid", "cut");
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        assertRejected(jpeg.toByteArray(), "mygui.error.texture_invalid", "jpeg");
    }

    @Test
    void aFileOverTheLimitIsRefusedWithItsOwnMessage() {
        assertRejected(new byte[Limits.MAX_TEXTURE_BYTES + 1], "mygui.error.upload_too_large", "too large");
    }

    @Test
    void randomDamageNeverEscapesAsAnotherException() throws Exception {
        byte[] good = png(16, 16);
        TextureStore store = new TextureStore(dir);
        for (int seed = 0; seed < 500; seed++) {
            Random random = new Random(seed);
            byte[] data = good.clone();
            for (int i = 0; i < 1 + random.nextInt(6); i++) data[random.nextInt(data.length)] = (byte) random.nextInt(256);
            try {
                String hash = store.store(data);
                assertEquals(hash, Chunks.sha256(store.read(hash).orElseThrow()), "seed " + seed);
                assertNotNull(ImageIO.read(new ByteArrayInputStream(store.read(hash).orElseThrow())), "seed " + seed);
            } catch (TextureStore.RejectedException expected) {
                // the declared answer
            }
        }
    }

    @Test
    void reencodingDropsEverythingButThePixels() throws Exception {
        TextureStore store = new TextureStore(dir);
        byte[] marked = withText("secret-metadata");
        assertTrue(new String(marked, StandardCharsets.ISO_8859_1).contains("secret-metadata"));

        String hash = store.store(marked);

        assertFalse(new String(store.read(hash).orElseThrow(), StandardCharsets.ISO_8859_1).contains("secret-metadata"));
        assertEquals(hash, store.store(png(16, 16)), "same pixels, same file");
        try (var files = Files.list(dir)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void parallelStoresOfTheSameImageDoNotFail() throws Exception {
        TextureStore store = new TextureStore(dir);
        byte[] image = png(16, 16);
        int threads = 8;
        int storesPerThread = 100;
        var failures = new ConcurrentLinkedQueue<Throwable>();
        var hashes = new ConcurrentLinkedQueue<String>();
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < storesPerThread; i++) hashes.add(store.store(image));
                    } catch (Throwable e) {
                        failures.add(e);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) future.get();
        } finally {
            pool.shutdownNow();
        }

        assertTrue(failures.isEmpty(), () -> "parallel stores failed: " + failures.peek());
        assertEquals(threads * storesPerThread, hashes.size());
        String hash = hashes.peek();
        assertTrue(hashes.stream().allMatch(hash::equals));
        assertEquals(hash, Chunks.sha256(Files.readAllBytes(dir.resolve(hash + ".png"))));

        // A sequential store still repairs a damaged file under the same name
        Files.write(dir.resolve(hash + ".png"), new byte[]{1, 2, 3});
        assertEquals(hash, store.store(image));
        assertEquals(hash, Chunks.sha256(Files.readAllBytes(dir.resolve(hash + ".png"))));
    }

    @Test
    void readingOnlyAcceptsRealHashes() throws Exception {
        TextureStore store = new TextureStore(dir);
        Files.writeString(dir.getParent().resolve("evil.png"), "x");
        for (String bad : new String[]{null, "", "../evil", "..\\evil", "ABC", "a".repeat(63), "A".repeat(64), "g".repeat(64)}) {
            assertFalse(store.has(bad), String.valueOf(bad));
            assertTrue(store.read(bad).isEmpty(), String.valueOf(bad));
        }
    }
}
