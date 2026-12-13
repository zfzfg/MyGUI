package io.zfzfg.mygui.common.protocol;

import io.zfzfg.mygui.common.Limits;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Setzt Chunks wieder zusammen. Eine Instanz gehört zu genau einem Gegenüber
 * (auf dem Server: ein Spieler), damit die Grenzen pro Spieler gelten.
 */
public final class ChunkAssembler {
    private final Map<String, Upload> uploads = new HashMap<>();
    private final int maxOpen;
    private final int maxBytes;
    private final LongSupplier clock;

    public ChunkAssembler(int maxOpen, int maxBytes, LongSupplier clock) {
        this.maxOpen = maxOpen;
        this.maxBytes = maxBytes;
        this.clock = clock;
    }

    public ChunkAssembler(int maxOpen, int maxBytes) {
        this(maxOpen, maxBytes, System::currentTimeMillis);
    }

    /** Nimmt einen Chunk an. Wirft bei jedem Regelverstoß und verwirft dann den ganzen Upload. */
    public synchronized void accept(String uploadId, int seq, int total, String base64) throws ChunkException {
        expire();
        if (uploadId == null || uploadId.isEmpty() || uploadId.length() > 64) throw new ChunkException("invalid upload id");
        if (total < 1 || total > Limits.MAX_CHUNKS) throw fail(uploadId, "invalid total");
        if (seq < 0 || seq >= total) throw fail(uploadId, "invalid seq");
        Upload u = uploads.get(uploadId);
        if (u == null) {
            if (uploads.size() >= maxOpen) throw new ChunkException("too many open uploads");
            u = new Upload(total, clock.getAsLong());
            uploads.put(uploadId, u);
        }
        if (u.parts.length != total) throw fail(uploadId, "total changed");
        if (u.parts[seq] != null) throw fail(uploadId, "duplicate seq");
        if (base64 == null) throw fail(uploadId, "invalid base64");
        byte[] data;
        try {
            data = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw fail(uploadId, "invalid base64");
        }
        if (data.length > Limits.CHUNK_RAW_BYTES) throw fail(uploadId, "chunk too large");
        u.bytes += data.length;
        if (u.bytes > maxBytes) throw fail(uploadId, "upload too large");
        u.parts[seq] = data;
        u.received++;
    }

    /** Liefert die zusammengesetzten Daten und entfernt den Upload; {@code null}, wenn noch Teile fehlen. */
    public synchronized byte[] complete(String uploadId) {
        expire();
        Upload u = uploads.get(uploadId);
        if (u == null || u.received < u.parts.length) return null;
        uploads.remove(uploadId);
        ByteArrayOutputStream out = new ByteArrayOutputStream(u.bytes);
        for (byte[] p : u.parts) out.writeBytes(p);
        return out.toByteArray();
    }

    public synchronized boolean isComplete(String uploadId) {
        expire();
        Upload u = uploads.get(uploadId);
        return u != null && u.received == u.parts.length;
    }

    public synchronized void cancel(String uploadId) {
        uploads.remove(uploadId);
    }

    public synchronized int openUploads() {
        expire();
        return uploads.size();
    }

    private void expire() {
        long now = clock.getAsLong();
        for (Iterator<Upload> it = uploads.values().iterator(); it.hasNext(); ) {
            Upload u = it.next();
            // A clock that went back restarts the wait from the stepped-back time, or the upload lingers until the clock catches up plus the timeout
            if (now < u.started) {
                u.started = now;
            } else if (now - u.started > Limits.UPLOAD_TIMEOUT_MS) {
                it.remove();
            }
        }
    }

    private ChunkException fail(String uploadId, String msg) {
        uploads.remove(uploadId);
        return new ChunkException(msg);
    }

    private static final class Upload {
        final byte[][] parts;
        long started;
        int received, bytes;

        Upload(int total, long started) {
            this.parts = new byte[total][];
            this.started = started;
        }
    }

    public static final class ChunkException extends Exception {
        public ChunkException(String message) {
            super(message);
        }
    }
}
