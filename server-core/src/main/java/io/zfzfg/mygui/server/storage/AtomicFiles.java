package io.zfzfg.mygui.server.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.ToLongFunction;

/** Writes a file by renaming a temp file, so a crash cannot leave a half-written GUI. */
final class AtomicFiles {
    private AtomicFiles() {}

    /**
     * Reads a whole file, refusing an existing non-regular file instead of opening it.
     * Opening a fifo for reading blocks until a writer appears, and no store file is a
     * device or a directory, so such a path fails with the IOException a directory read
     * already gave the callers. A missing path falls through to the read, keeping the
     * {@code NoSuchFileException} the callers rely on to tell "absent" from "broken".
     */
    static String readString(Path file) throws IOException {
        return readString(file, Long.MAX_VALUE);
    }

    /**
     * Reads a whole file, refusing one larger than {@code maxBytes} by size alone, before
     * it is read or parsed. Stores whose legitimate content is tiny pass a bound well above
     * anything they write, so a replaced or planted oversized file fails as a broken file
     * instead of exhausting memory at startup or login. Only a regular file gets the size
     * check: a path that is not there falls through to the read, whose exception kind tells
     * a missing file ({@code NoSuchFileException}) from a parent that is a regular file
     * ({@code NotDirectoryException}), which {@code Files.size} would report alike.
     */
    static String readString(Path file, long maxBytes) throws IOException {
        boolean regular = Files.isRegularFile(file);
        if (!regular && Files.exists(file)) {
            throw new IOException("Refusing to read file that is not a regular file: " + file);
        }
        if (regular && Files.size(file) > maxBytes) {
            throw new IOException("Refusing to read file larger than " + maxBytes + " bytes: " + file);
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** Directory entries for {@code file}, or -1 where the platform does not report them (no {@code unix} view). */
    private static long linkCount(Path file) {
        try {
            Object links = Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS);
            return links instanceof Number number ? number.longValue() : -1;
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    static void write(Path target, String content) throws IOException {
        write(target, content.getBytes(StandardCharsets.UTF_8));
    }

    static void write(Path target, byte[] content) throws IOException {
        write(target, content, AtomicFiles::linkCount);
    }

    /** Like {@link #write(Path, byte[])}, but the temp file's link count comes from {@code linkCountOf}, so tests can report the unknown count (-1) on platforms that do report one. */
    static void write(Path target, byte[] content, ToLongFunction<Path> linkCountOf) throws IOException {
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        // A fifo at the temp path would block forever opening it for writing, and a
        // symlink there would let the write follow the link and overwrite its target,
        // so refuse any existing temp path that is not itself a regular file. A hardlink
        // there is a regular file, but truncating it would overwrite the linked file and
        // moving it would leave the target linked to it, so refuse a temp file that is
        // reported with more than one link. Where the platform does not report the link
        // count (-1), a leftover from a crashed write must not brick every later save:
        // unlink the temp name (which leaves any linked file untouched) and write a
        // fresh temp file instead of truncating the leftover in place.
        if (Files.exists(tmp, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(tmp, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Refusing to write temp file that is not a regular file: " + tmp);
            }
            long links = linkCountOf.applyAsLong(tmp);
            if (links > 1) {
                throw new IOException("Refusing to write temp file that is linked to another file: " + tmp);
            }
            if (links < 0) {
                Files.delete(tmp);
            }
        }
        try {
            Files.write(tmp, content);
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
    }
}
