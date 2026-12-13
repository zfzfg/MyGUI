package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Unsaved editor work, one JSON file per GUI id. Crash protection only: every method is best effort
 * and never throws, because losing a draft must not break the editor.
 */
public final class DraftStore {
    private final Path dir;

    public DraftStore(Path dir) {
        this.dir = dir;
    }

    /** Writes through a temporary file, so a crash mid-write leaves the previous draft intact. */
    public void write(GuiDefinition gui) {
        if (gui == null || !Ids.isValid(gui.id)) return;
        try {
            Files.createDirectories(dir);
            Path target = file(gui.id);
            Path tmp = dir.resolve(gui.id + ".json.tmp");
            Files.writeString(tmp, GuiCodec.toPrettyJson(gui), StandardCharsets.UTF_8);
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
        } catch (IOException | RuntimeException ignored) {
            // best effort
        }
    }

    /**
     * The draft for this id when it differs from {@code current}. A draft equal to {@code current} is
     * deleted. Null when there is none, the id is invalid, its content belongs to another id or the
     * file cannot be read.
     */
    public GuiDefinition read(String id, GuiDefinition current) {
        if (!Ids.isValid(id)) return null;
        Path f = file(id);
        try {
            if (!Files.isRegularFile(f)) return null;
            // The copy fills in fields a damaged file has set to null, like a GUI that came from the server.
            // Null list entries stay through the copy, so the draft gets the same cleanup as a loaded GUI.
            GuiDefinition draft = GuiCodec.copy(GuiCodec.fromJson(Files.readString(f, StandardCharsets.UTF_8)));
            // The file name is the draft's identity, so content for another GUI must not be offered here.
            if (!id.equals(draft.id)) return null;
            EditorState.sanitize(draft);
            if (current != null && GuiCodec.toJson(draft).equals(GuiCodec.toJson(current))) {
                Files.deleteIfExists(f);
                return null;
            }
            return draft;
        } catch (IOException | GuiCodec.CodecException | RuntimeException e) {
            return null;
        }
    }

    public void delete(String id) {
        if (!Ids.isValid(id)) return;
        try {
            Files.deleteIfExists(file(id));
        } catch (IOException ignored) {
            // best effort
        }
    }

    private Path file(String id) {
        return dir.resolve(id + ".json");
    }
}
