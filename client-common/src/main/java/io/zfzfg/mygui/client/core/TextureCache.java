package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.protocol.Chunks;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Lokaler Cache {@code .minecraft/mygui-cache/<sha256>.png}. Gilt für alle Server, weil der Hash den Inhalt
 * eindeutig beschreibt. Aufräumen: nach 30 Tagen ohne Nutzung, und älteste zuerst, wenn größer als 64 MB.
 */
public final class TextureCache {
    public static final Duration MAX_AGE = Duration.ofDays(30);
    public static final long MAX_BYTES = 64L * 1024 * 1024;

    private final Path dir;

    public TextureCache(Path dir) {
        this.dir = dir;
    }

    public boolean has(String hash) {
        return Ids.isHash(hash) && Files.isRegularFile(dir.resolve(hash + ".png"));
    }

    /** Liest die Datei und markiert sie als benutzt. */
    public Optional<byte[]> read(String hash) {
        if (!has(hash)) return Optional.empty();
        Path f = dir.resolve(hash + ".png");
        try {
            byte[] data = Files.readAllBytes(f);
            if (!Chunks.sha256(data).equals(hash)) { // beschädigt: neu anfordern
                Files.deleteIfExists(f);
                return Optional.empty();
            }
            Files.setLastModifiedTime(f, FileTime.from(Instant.now()));
            return Optional.of(data);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Stores only what matches its hash, through a temporary file so a crash mid-write leaves the previous file intact. */
    public boolean write(String hash, byte[] data) {
        if (!Ids.isHash(hash) || !Chunks.sha256(data).equals(hash)) return false;
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(hash + ".png");
            Path tmp = dir.resolve(hash + ".png.tmp");
            Files.write(tmp, data);
            try {
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public void cleanup() {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> entries = files.toList();
            // A .png.tmp is never a finished entry: either a crash left it behind, or its write already failed.
            for (Path p : entries) {
                if (!p.toString().endsWith(".png.tmp")) continue;
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // One undeletable leftover must not stop the rest of the cleanup.
                }
            }
            List<Path> pngs = entries.stream()
                    .filter(p -> p.toString().endsWith(".png"))
                    .filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(TextureCache::modified))
                    .toList();
            long total = 0;
            for (Path p : pngs) total += size(p);
            Instant cutoff = Instant.now().minus(MAX_AGE);
            for (Path p : pngs) {
                if (modified(p).toInstant().isBefore(cutoff) || total > MAX_BYTES) {
                    long entrySize = size(p);
                    try {
                        if (Files.deleteIfExists(p)) total -= entrySize;
                    } catch (IOException ignored) {
                        // One undeletable entry must not stop the rest of the cleanup.
                    }
                }
            }
        } catch (IOException ignored) {
            // Aufräumen ist optional
        }
    }

    private static FileTime modified(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }
}
