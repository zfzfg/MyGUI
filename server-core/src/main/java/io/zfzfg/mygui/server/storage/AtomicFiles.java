package io.zfzfg.mygui.server.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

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
        if (!Files.isRegularFile(file) && Files.exists(file)) {
            throw new IOException("Refusing to read file that is not a regular file: " + file);
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    static void write(Path target, String content) throws IOException {
        write(target, content.getBytes(StandardCharsets.UTF_8));
    }

    static void write(Path target, byte[] content) throws IOException {
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        // A fifo at the temp path would block forever opening it for writing, so refuse
        // any existing non-regular temp file instead of writing to it.
        if (Files.exists(tmp, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(tmp)) {
            throw new IOException("Refusing to write temp file that is not a regular file: " + tmp);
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
