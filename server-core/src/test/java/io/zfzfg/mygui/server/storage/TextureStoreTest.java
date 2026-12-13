package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Chunks;
import org.junit.jupiter.api.Assumptions;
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
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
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
    /** A maximal texture with random opaque pixels: incompressible, but small enough to pass the upload limit. */
    private static byte[] noisyMaximalPng(long seed) throws IOException {
        Random random = new Random(seed);
        BufferedImage image = new BufferedImage(Limits.MAX_TEXTURE_SIZE, Limits.MAX_TEXTURE_SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < Limits.MAX_TEXTURE_SIZE; y++)
            for (int x = 0; x < Limits.MAX_TEXTURE_SIZE; x++)
                image.setRGB(x, y, 0xFF000000 | random.nextInt(0x1000000));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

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

    @Test
    void readingRefusesBytesThatDoNotHashToTheName() throws Exception {
        TextureStore store = new TextureStore(dir);
        String hash = store.store(png(16, 16));
        Path file = dir.resolve(hash + ".png");
        byte[] clean = Files.readAllBytes(file);

        Files.write(file, Arrays.copyOf(clean, clean.length / 2));
        assertTrue(store.read(hash).isEmpty(), "truncated");
        assertFalse(store.has(hash), "a truncated file does not count as stored");

        byte[] corrupt = clean.clone();
        corrupt[clean.length / 2] ^= (byte) 0xFF;
        Files.write(file, corrupt);
        assertTrue(store.read(hash).isEmpty(), "corrupt");
        assertFalse(store.has(hash), "a corrupt file does not count as stored");

        Files.write(file, new byte[]{1, 2, 3});
        assertTrue(store.read(hash).isEmpty(), "junk under a stored hash");
        assertFalse(store.has(hash), "junk under a stored hash does not count as stored");

        String neverStored = "a".repeat(64);
        Files.write(dir.resolve(neverStored + ".png"), new byte[]{1, 2, 3});
        assertTrue(store.read(neverStored).isEmpty(), "junk under a foreign hash");
        assertFalse(store.has(neverStored), "junk under a foreign hash does not count as stored");

        String other = Chunks.sha256("other".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve(other + ".png"), clean);
        assertTrue(store.read(other).isEmpty(), "decodable PNG under the wrong name");
        assertFalse(store.has(other), "a decodable PNG under the wrong name does not count as stored");

        Files.write(file, clean);
        assertTrue(store.has(hash), "the intact file counts as stored");
        assertArrayEquals(clean, store.read(hash).orElseThrow(), "the intact file reads back");

        Files.write(file, new byte[]{1, 2, 3});
        assertFalse(store.has(hash), "the damaged file no longer counts as stored");
        assertEquals(hash, store.store(png(16, 16)), "storing again repairs the damaged file");
        assertTrue(store.has(hash), "the repaired file counts as stored again");
        assertArrayEquals(clean, store.read(hash).orElseThrow(), "the repaired file reads back");
    }

    @Test
    void readingRefusesOversizedFilesEvenUnderTheirOwnHash() throws Exception {
        TextureStore store = new TextureStore(dir);

        // Far above anything store() can write for a maximal texture, so the name matching
        // the content must not save it: the size alone refuses it before it is loaded.
        byte[] oversized = new byte[1024 * 1024];
        Arrays.fill(oversized, (byte) 0x5A);
        String oversizedHash = Chunks.sha256(oversized);
        Files.write(dir.resolve(oversizedHash + ".png"), oversized);
        assertTrue(store.read(oversizedHash).isEmpty(), "oversized, although the name matches");
        assertFalse(store.has(oversizedHash), "an oversized file does not count as stored, although the name matches");

        String foreign = "b".repeat(64);
        Files.write(dir.resolve(foreign + ".png"), new byte[300 * 1024]);
        assertTrue(store.read(foreign).isEmpty(), "300 KiB of junk");
        assertFalse(store.has(foreign), "300 KiB of junk does not count as stored");
    }

    @Test
    void readingAcceptsMatchingContentAboveTheUploadLimit() throws Exception {
        // The read ceiling sits above the upload limit, because re-encoding a maximal texture may exceed it
        TextureStore store = new TextureStore(dir);
        byte[] data = new byte[Limits.MAX_TEXTURE_BYTES + 1];
        new Random(1).nextBytes(data);
        String hash = Chunks.sha256(data);
        Files.write(dir.resolve(hash + ".png"), data);
        assertTrue(store.has(hash), "matching content above the upload limit counts as stored");
        assertArrayEquals(data, store.read(hash).orElseThrow());
    }

    @Test
    void aMaximalNoisyTextureStillReadsBack() throws Exception {
        TextureStore store = new TextureStore(dir);
        String hash = store.store(noisyMaximalPng(72));

        assertTrue(store.has(hash), "a maximal stored texture counts as stored");
        assertEquals(hash, Chunks.sha256(store.read(hash).orElseThrow()));
    }

    @Test
    void aDirectoryAtTheTexturePathReadsAsAbsentAndBlocksStoring() throws Exception {
        TextureStore store = new TextureStore(dir);
        String blockedHash = store.store(png(16, 16));
        Path blocked = dir.resolve(blockedHash + ".png");
        Files.delete(blocked);
        Files.createDirectory(blocked);

        assertFalse(store.has(blockedHash), "a directory is not a stored texture");
        assertTrue(store.read(blockedHash).isEmpty(), "a directory reads as absent, not as an error");

        assertThrows(IOException.class, () -> store.store(png(16, 16)));
        assertTrue(Files.isDirectory(blocked), "the directory stays in place for the admin");

        String otherHash = store.store(png(32, 32));
        assertNotEquals(blockedHash, otherHash);
        assertTrue(store.has(otherHash));
        assertEquals(otherHash, Chunks.sha256(store.read(otherHash).orElseThrow()), "a different texture still reads back");
    }

    @Test
    void anUnreadableTextureReadsAsAbsentAndStoringAgainRepairsIt() throws Exception {
        TextureStore store = new TextureStore(dir);
        String hash = store.store(png(16, 16));
        String otherHash = store.store(png(32, 32));
        Path file = dir.resolve(hash + ".png");
        byte[] clean = Files.readAllBytes(file);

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

            assertFalse(store.has(hash), "an unreadable texture does not count as stored, so validation asks for it again");
            assertTrue(store.read(hash).isEmpty(), "an unreadable texture reads as absent, not as an error");
            assertEquals(otherHash, Chunks.sha256(store.read(otherHash).orElseThrow()),
                    "a valid texture read afterwards still returns its bytes");

            assertEquals(hash, store.store(png(16, 16)), "storing again overwrites the unreadable file");
            assertTrue(store.has(hash), "the repaired file counts as stored again");
            assertArrayEquals(clean, store.read(hash).orElseThrow(), "the repaired file reads back");
        } finally {
            if (Files.exists(file)) view.setPermissions(readable);
        }
    }
}
