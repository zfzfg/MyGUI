package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Chunks;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Optional;

/**
 * Texturen als {@code textures/<sha256>.png}. Jedes hochgeladene Bild wird decodiert, geprüft
 * und neu kodiert; die Original-Bytes des Clients werden nie gespeichert.
 */
public final class TextureStore {
    /**
     * Largest file {@link #store} can write: the uncompressed scanlines of a maximal texture
     * ({@code MAX_TEXTURE_SIZE} rows of one filter byte plus four bytes per pixel), plus slack for
     * PNG and zlib framing. Deliberately above {@link Limits#MAX_TEXTURE_BYTES}, the upload limit:
     * re-encoding a maximal, incompressible texture can exceed it, and every stored file must read back.
     */
    static final long MAX_STORED_TEXTURE_BYTES =
            (long) Limits.MAX_TEXTURE_SIZE * (1L + 4L * Limits.MAX_TEXTURE_SIZE) + 16L * 1024;

    private final Path dir;

    public TextureStore(Path dir) {
        this.dir = dir;
    }

    public synchronized boolean has(String hash) {
        // Validation decides from has() whether a texture counts as stored. A file that read()
        // would refuse — oversized, unreadable or not hashing to its name — must not pass here,
        // or a GUI saves with a texture that is never sent and never re-uploaded.
        return load(hash).isPresent();
    }

    public synchronized Optional<byte[]> read(String hash) throws IOException {
        return load(hash);
    }

    private Optional<byte[]> load(String hash) {
        if (!Ids.isHash(hash)) return Optional.empty();
        Path file = dir.resolve(hash + ".png");
        if (!Files.isRegularFile(file)) return Optional.empty();
        byte[] data;
        try {
            // Reject oversized files before loading them: store() never writes more than
            // MAX_STORED_TEXTURE_BYTES, so anything larger was replaced or planted by hand.
            if (Files.size(file) > MAX_STORED_TEXTURE_BYTES) return Optional.empty();
            data = Files.readAllBytes(file);
        } catch (IOException e) {
            // A file that cannot be read (wrong permissions after a backup restore, or gone since
            // the check above) reads as absent, so one texture does not abort the rest of a batch.
            return Optional.empty();
        }
        // The file name is the sha256 of its content (see store). Mismatched bytes are not the
        // requested texture, however plausible they look, and must not be sent under its hash.
        if (data.length > MAX_STORED_TEXTURE_BYTES || !Chunks.sha256(data).equals(hash)) return Optional.empty();
        return Optional.of(data);
    }

    /**
     * @return Hash der gespeicherten (neu kodierten) Datei
     * @throws RejectedException mit Übersetzungsschlüssel, wenn das Bild nicht erlaubt ist
     */
    public synchronized String store(byte[] png) throws RejectedException, IOException {
        BufferedImage img = validate(png);
        BufferedImage argb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics graphics = argb.getGraphics();
        try {
            graphics.drawImage(img, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(argb, "png", out);
        byte[] clean = out.toByteArray();
        String hash = Chunks.sha256(clean);
        // The synchronized methods keep parallel stores from racing on AtomicFiles' fixed temp name.
        // Same name means same bytes, so writing again repairs a damaged file and changes nothing else
        AtomicFiles.write(dir.resolve(hash + ".png"), clean);
        return hash;
    }

    static BufferedImage validate(byte[] png) throws RejectedException {
        if (png == null || png.length == 0) throw new RejectedException("mygui.error.texture_invalid");
        if (png.length > Limits.MAX_TEXTURE_BYTES) throw new RejectedException("mygui.error.upload_too_large", Limits.MAX_TEXTURE_BYTES / 1024);
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
            if (!readers.hasNext() || in == null) throw new RejectedException("mygui.error.texture_invalid");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                // Größe vor dem Decodieren prüfen – schützt vor riesigen Bildern in kleinen Dateien
                int w = reader.getWidth(0), h = reader.getHeight(0);
                checkSize(w, h);
                BufferedImage img = reader.read(0);
                if (img == null) throw new RejectedException("mygui.error.texture_invalid");
                return img;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            throw new RejectedException("mygui.error.texture_invalid");
        }
    }

    static void checkSize(int w, int h) throws RejectedException {
        boolean pow2 = w > 0 && (w & (w - 1)) == 0;
        if (w != h || !pow2 || w < Limits.MIN_TEXTURE_SIZE || w > Limits.MAX_TEXTURE_SIZE)
            throw new RejectedException("mygui.error.texture_size", Limits.MIN_TEXTURE_SIZE, Limits.MAX_TEXTURE_SIZE);
    }

    public static final class RejectedException extends Exception {
        public final String key;
        public final Object[] args;

        public RejectedException(String key, Object... args) {
            super(key);
            this.key = key;
            this.args = args;
        }
    }
}
