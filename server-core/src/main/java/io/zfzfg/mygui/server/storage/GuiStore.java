package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** GUI-Definitionen als {@code guis/<id>.json}, im Speicher gecacht. */
public final class GuiStore {
    /**
     * Largest stored GUI or version file read back, checked with {@code Files.size} before
     * anything is read. {@code Limits.MAX_GUI_JSON_BYTES} bounds the compact JSON a client
     * sends; the stores write the pretty form, and a maximal valid GUI's pretty form is
     * larger than that, so stored files need their own bound.
     *
     * <p>Derivation for a validator-clean GUI: per element the validator caps authored
     * strings at texts 3×256, a command chain of 8×1024, dialog and feedback texts 4×256,
     * url 512, permission 128, call ref 49, call args 16×(32+256), list source and empty
     * text 32+256, bind keys 10×64 plus selectedValue 256, ids and resource names
     * (element id, group, parent, stack target, item and two sounds) 515, and style icon,
     * colours and enum tokens about 200 — under 18,000 chars per element. For the maximum
     * of 256 elements that is under 4.5 million chars. Gson writes at most 6 bytes per
     * char (a control char as {@code \\uXXXX}; ordinary UTF-8 needs at most 4), and
     * pretty-printing structure (field names, punctuation, indentation) adds well under
     * 1 MiB, so a stored file stays under 27 MiB. 32 MiB leaves headroom and still bounds
     * what one planted file can make a load read.
     */
    static final int MAX_STORED_BYTES = 32 * 1024 * 1024;

    private final Path dir;
    private final Logger log;
    private final Map<String, GuiDefinition> guis = new TreeMap<>();

    public GuiStore(Path dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    /** Lädt alle Dateien neu. Defekte Dateien werden protokolliert und übersprungen. */
    public synchronized List<String> loadAll() throws IOException {
        Files.createDirectories(dir);
        List<String> broken = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> files = stream.filter(p -> {
                String name = p.getFileName().toString();
                // <id>.meta.json is access, not a GUI. The old filter would report it as broken.
                return name.endsWith(".json") && !name.endsWith(".meta.json");
            }).sorted().toList();
            guis.clear();
            for (Path f : files) {
                String name = f.getFileName().toString();
                String id = name.substring(0, name.length() - 5);
                try {
                    // Refuse an oversized file by size alone, before reading it whole:
                    // one planted file must not exhaust memory at startup.
                    if (Files.size(f) > MAX_STORED_BYTES) {
                        broken.add(name);
                        log.warning("GUI file " + name + " skipped: larger than " + MAX_STORED_BYTES + " bytes");
                        continue;
                    }
                    GuiDefinition gui = GuiCodec.fromJson(AtomicFiles.readString(f));
                    if (!Ids.isValid(id) || !id.equals(gui.id)) throw new GuiCodec.CodecException("mygui.validation.gui_id", name);
                    var issues = io.zfzfg.mygui.common.validation.GuiValidator.validate(gui, null, null);
                    if (!issues.isEmpty()) {
                        broken.add("check: " + name);
                        log.warning("GUI " + name + " loaded with " + issues.size() + " problem(s): " + issues);
                    }
                    guis.put(id, gui);
                } catch (GuiCodec.CodecException | IOException | RuntimeException e) {
                    broken.add(name);
                    log.warning("GUI file " + name + " skipped: " + e.getMessage());
                }
            }
        }
        return broken;
    }

    public synchronized Optional<GuiDefinition> get(String id) {
        if (id == null) return Optional.empty();
        GuiDefinition gui = guis.get(id);
        return gui == null ? Optional.empty() : Optional.of(GuiCodec.copy(gui));
    }

    public synchronized boolean has(String id) {
        return id != null && guis.containsKey(id);
    }

    public synchronized Collection<String> ids() {
        return List.copyOf(guis.keySet());
    }

    public synchronized Map<String, String> titles() {
        Map<String, String> out = new TreeMap<>();
        guis.forEach((id, g) -> out.put(id, g.title == null ? "" : g.title));
        return out;
    }

    public synchronized int size() {
        return guis.size();
    }

    /** Writes atomically. The id must already be valid. */
    public synchronized void save(GuiDefinition gui) throws IOException {
        if (gui == null || !Ids.isValid(gui.id)) throw new IllegalArgumentException("invalid id");
        AtomicFiles.write(dir.resolve(gui.id + ".json"), GuiCodec.toPrettyJson(gui));
        guis.put(gui.id, GuiCodec.copy(gui));
    }

    /** Removes the GUI file and a sibling meta file so a reused id does not inherit old rules. */
    public synchronized boolean delete(String id) throws IOException {
        if (!Ids.isValid(id)) return false;
        boolean had = guis.containsKey(id);
        Path file = dir.resolve(id + ".json");
        Path meta = dir.resolve(id + ".meta.json");
        // Both files go or neither: removing the meta file while the GUI file is
        // blocked would reopen the GUI to everyone after a restart (a missing
        // meta file reads as ALL), and removing the GUI file while the meta file
        // is blocked would leave an access rule without its GUI. Fail before
        // anything is removed, so a retry after fixing the block deletes both.
        checkDeletable(file);
        checkDeletable(meta);
        boolean removed = Files.deleteIfExists(file);
        removed |= Files.deleteIfExists(meta);
        guis.remove(id);
        return had || removed;
    }

    /**
     * Fails before a delete when the path cannot be removed, so a two-file delete removes both or neither.
     * Checked without following links: deleting a symlink removes the link itself, never its target,
     * so a link to a non-empty directory does not block the delete.
     */
    private static void checkDeletable(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> children = Files.list(path)) {
                if (children.findAny().isPresent()) throw new DirectoryNotEmptyException(path.toString());
            }
        }
        Path parent = path.getParent();
        if (parent != null && !Files.isWritable(parent)) throw new AccessDeniedException(parent.toString());
    }
}
