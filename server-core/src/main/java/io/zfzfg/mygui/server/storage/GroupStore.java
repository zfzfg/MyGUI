package io.zfzfg.mygui.server.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/**
 * {@code groups.json}: id to title. Membership lives on each GUI in {@link LookStore}.
 * A broken file is left in place. Headings then fall back to the id stored on the GUI.
 */
public final class GroupStore {
    public static final int SCHEMA = 1;

    /**
     * Largest group file refused on load. This store writes at most {@link Limits#MAX_GROUPS}
     * entries of a 32-character id and a 48-character title; even with every title character
     * escaped or multi-byte, the compact file stays below 24 KiB. 64 KiB leaves room for hand
     * formatting, while a planted file past it is refused by size alone, before it is read or
     * parsed.
     */
    static final long MAX_FILE_BYTES = 64 * 1024L;

    private final Path file;
    private final Logger log;
    private final Map<String, String> titles = new LinkedHashMap<>();
    private boolean broken;

    public GroupStore(Path file, Logger log) {
        this.file = file;
        this.log = log;
    }

    public synchronized List<String> loadAll() {
        titles.clear();
        broken = false;
        try {
            JsonObject root = JsonParser.parseString(AtomicFiles.readString(file, MAX_FILE_BYTES)).getAsJsonObject();
            if (!schemaIsCurrent(root)) throw new IllegalStateException("schema");
            JsonObject groups = root.getAsJsonObject("groups");
            if (groups == null) throw new IllegalStateException("groups");
            if (groups.size() > Limits.MAX_GROUPS) throw new IllegalStateException("too many");
            List<String> ids = new java.util.ArrayList<>(groups.keySet());
            ids.sort(String::compareTo);
            for (String id : ids) {
                if (!Ids.isValid(id) || !(groups.get(id) instanceof JsonPrimitive titleField) || !titleField.isString())
                    throw new IllegalStateException("id");
                String title = titleField.getAsString();
                if (!validTitle(title)) throw new IllegalStateException("title");
                titles.put(id, title);
            }
        } catch (NoSuchFileException e) {
            // Only a genuinely missing file is empty. Files.notExists also reports a path under a
            // regular file as missing, so the read itself decides: a missing file or parent lands
            // here, while a parent that is a file fails as a broken file below. A broken symlink
            // lands here too, so check without following links before calling it missing: present
            // without following links but absent through them is a broken file, not a missing one
            // a write may silently replace.
            if (!isBrokenSymlink(file)) return List.of();
            broken = true;
            titles.clear();
            log.warning("Group file is broken and stays as it is: " + e.getMessage());
            return List.of(file.getFileName().toString());
        } catch (RuntimeException | IOException | StackOverflowError e) {
            broken = true;
            titles.clear();
            log.warning("Group file is broken and stays as it is: " + e.getMessage());
            return List.of(file.getFileName().toString());
        }
        return List.of();
    }

    public synchronized boolean isBroken() {
        return broken;
    }

    public synchronized boolean known(String id) {
        return id != null && titles.containsKey(id);
    }

    /** Sorted by id, so the list does not jump around. */
    public synchronized Map<String, String> all() {
        return new TreeMap<>(titles);
    }

    public synchronized String title(String id) {
        String title = titles.get(id);
        return title == null ? id : title;
    }

    public synchronized void create(String id, String title) throws IOException {
        ensureWritable();
        if (!Ids.isValid(id)) throw new IllegalArgumentException("id");
        if (titles.containsKey(id)) throw new IllegalArgumentException("exists");
        if (titles.size() >= Limits.MAX_GROUPS) throw new IllegalArgumentException("full");
        if (!validTitle(title)) throw new IllegalArgumentException("title");
        Map<String, String> next = new LinkedHashMap<>(titles);
        next.put(id, title);
        write(next);
        titles.put(id, title);
    }

    public synchronized void rename(String id, String title) throws IOException {
        ensureWritable();
        if (!titles.containsKey(id)) throw new IllegalArgumentException("missing");
        if (!validTitle(title)) throw new IllegalArgumentException("title");
        Map<String, String> next = new LinkedHashMap<>(titles);
        next.put(id, title);
        write(next);
        titles.put(id, title);
    }

    public synchronized void delete(String id) throws IOException {
        ensureWritable();
        if (!titles.containsKey(id)) return;
        Map<String, String> next = new LinkedHashMap<>(titles);
        next.remove(id);
        write(next);
        titles.remove(id);
    }

    public static boolean validTitle(String title) {
        return title != null && !title.isBlank() && title.length() <= Limits.MAX_GROUP_TITLE && !CommandText.hasControl(title);
    }

    private void ensureWritable() throws IOException {
        if (broken) throw new IOException("Not overwriting the broken group file " + file);
        if (isBrokenSymlink(file)) {
            // The link appeared after the load that saw the file as missing: report it
            // broken now, so the write neither replaces the link nor creates its target.
            broken = true;
            titles.clear();
            log.warning("Group file is broken and stays as it is: symbolic link to a missing target");
            throw new IOException("Not overwriting the broken group file " + file);
        }
    }

    /** Present without following links but absent through them: a dangling link, not a missing file. */
    private static boolean isBrokenSymlink(Path file) {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.exists(file);
    }

    /** A missing or null schema is a legacy file. Anything else must be integral and current. */
    private static boolean schemaIsCurrent(JsonObject root) {
        if (!root.has("schema") || root.get("schema").isJsonNull()) return true;
        if (!(root.get("schema") instanceof JsonPrimitive field) || !field.isNumber()) return false;
        try {
            var value = new BigDecimal(field.getAsNumber().toString());
            return value.stripTrailingZeros().scale() <= 0 && value.intValueExact() == SCHEMA;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Writes the given state first, so a failed write leaves memory at what the file says. */
    private void write(Map<String, String> state) throws IOException {
        JsonObject groups = new JsonObject();
        state.forEach(groups::addProperty);
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.add("groups", groups);
        AtomicFiles.write(file, GuiCodec.GSON.toJson(root));
    }
}
