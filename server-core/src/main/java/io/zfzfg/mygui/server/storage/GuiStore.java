package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
        guis.clear();
        List<String> broken = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                String name = f.getFileName().toString();
                String id = name.substring(0, name.length() - 5);
                try {
                    GuiDefinition gui = GuiCodec.fromJson(Files.readString(f, StandardCharsets.UTF_8));
                    if (!Ids.isValid(id) || !id.equals(gui.id)) throw new GuiCodec.CodecException("mygui.validation.gui_id", name);
                    guis.put(id, gui);
                } catch (GuiCodec.CodecException | IOException e) {
                    broken.add(name);
                    log.warning("GUI-Datei " + name + " übersprungen: " + e.getMessage());
                }
            }
        }
        return broken;
    }

    public synchronized Optional<GuiDefinition> get(String id) {
        GuiDefinition gui = guis.get(id);
        return gui == null ? Optional.empty() : Optional.of(GuiCodec.copy(gui));
    }

    public synchronized boolean has(String id) {
        return guis.containsKey(id);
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

    /** Speichert atomar (temporäre Datei + Umbenennen). Die ID muss vorher validiert sein. */
    public synchronized void save(GuiDefinition gui) throws IOException {
        if (!Ids.isValid(gui.id)) throw new IllegalArgumentException("invalid id");
        Files.createDirectories(dir);
        Path target = dir.resolve(gui.id + ".json");
        Path tmp = dir.resolve(gui.id + ".json.tmp");
        Files.writeString(tmp, GuiCodec.toPrettyJson(gui), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        guis.put(gui.id, GuiCodec.copy(gui));
    }

    public synchronized boolean delete(String id) throws IOException {
        if (!Ids.isValid(id) || guis.remove(id) == null) return false;
        Files.deleteIfExists(dir.resolve(id + ".json"));
        return true;
    }
}
