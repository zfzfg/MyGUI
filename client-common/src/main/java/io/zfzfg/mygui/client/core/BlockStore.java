package io.zfzfg.mygui.client.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.Element;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Saved groups of elements, one JSON file each. They stay on this client. Inserting one is an ordinary
 * change, so the server checks its contents like any other on save.
 */
public final class BlockStore {
    private static final String EXT = ".json";

    private final Path dir;

    public BlockStore(Path dir) {
        this.dir = dir;
    }

    /** Names in order. A folder that does not exist yet simply has none. */
    public List<String> names() {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile).map(f -> f.getFileName().toString()).filter(f -> f.endsWith(EXT))
                    .map(f -> f.substring(0, f.length() - EXT.length())).filter(Ids::isValid).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** Stores under a free name based on {@code base}, so an existing block is never overwritten. */
    public String save(String base, List<Element> elements) throws IOException {
        Files.createDirectories(dir);
        String clean = Ids.sanitize(base);
        if (clean.length() > 28) clean = clean.substring(0, 28);
        String name = clean;
        for (int n = 2; Files.exists(file(name)); n++) name = clean + "_" + n;
        JsonArray array = new JsonArray();
        for (Element e : elements) array.add(GuiCodec.GSON.toJsonTree(e));
        // Through a temporary file, so a crash mid-write never leaves a partial .json that names() lists.
        Path tmp = dir.resolve(name + EXT + ".tmp");
        Files.writeString(tmp, GuiCodec.GSON.toJson(array), StandardCharsets.UTF_8);
        moveIntoPlace(tmp, file(name));
        return name;
    }

    // Extracted because save() always picks a free target name, so a blocked target cannot be set up through it.
    static void moveIntoPlace(Path tmp, Path target) throws IOException {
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
    }

    /** Parts that can't be used are left out. A broken file yields nothing and stays in place. */
    public List<Element> load(String name) {
        List<Element> out = new ArrayList<>();
        if (!Ids.isValid(name)) return out;
        try {
            if (!(JsonParser.parseString(Files.readString(file(name), StandardCharsets.UTF_8)) instanceof JsonArray array)) return out;
            for (JsonElement item : array) {
                try {
                    if (!hasUsableFieldTypes(item)) continue;
                    Element e = GuiCodec.GSON.fromJson(item, Element.class);
                    if (e != null && e.id != null && e.type != null && e.rect != null) out.add(e);
                } catch (RuntimeException e) {
                    // One unusable entry must not lose the rest of the block.
                }
            }
        } catch (IOException | RuntimeException e) {
            return out;
        }
        return out;
    }

    // Gson adapters parse "10" as 10, truncate 1.9 to 1, wrap overflowing numbers and read any other
    // string as false, so a hand-edited block would load silently reinterpreted. GuiCodec rejects the
    // same fields in GUI files; a block entry with a wrong-typed integer or boolean is left out instead.
    // Missing and null fields keep loading as before.
    private static boolean hasUsableFieldTypes(JsonElement item) {
        if (!(item instanceof JsonObject e)) return false;
        if (!intsUsable(e, "step", "maxLength", "rowIndex")) return false;
        if (!booleansUsable(e, "checked", "persist", "disabled", "selected", "hidden")) return false;
        if (e.get("rect") instanceof JsonObject rect && !intsUsable(rect, "x", "y", "w", "h")) return false;
        if (e.get("style") instanceof JsonObject style
                && (!intsUsable(style, "scale") || !booleansUsable(style, "shadow", "highlightDirty"))) return false;
        if (e.get("action") instanceof JsonObject action
                && (!intsUsable(action, "cooldown") || !booleansUsable(action, "closeAfter", "confirmDanger"))) return false;
        if (e.get("list") instanceof JsonObject list
                && !intsUsable(list, "limit", "rowHeight", "columns", "columnWidth", "slots")) return false;
        if (e.get("stack") instanceof JsonObject stack && !intsUsable(stack, "gap", "padding")) return false;
        if (e.get("anim") instanceof JsonObject anim && !intsUsable(anim, "duration", "delay")) return false;
        return true;
    }

    private static boolean intsUsable(JsonObject obj, String... fields) {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!(value instanceof JsonPrimitive p) || !p.isNumber()) return false;
            try {
                var number = new BigDecimal(p.getAsNumber().toString());
                if (number.stripTrailingZeros().scale() > 0) return false;
                number.intValueExact();
            } catch (NumberFormatException | ArithmeticException ex) {
                return false;
            }
        }
        return true;
    }

    private static boolean booleansUsable(JsonObject obj, String... fields) {
        for (String field : fields) {
            JsonElement value = obj.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!(value instanceof JsonPrimitive p) || !p.isBoolean()) return false;
        }
        return true;
    }

    public void delete(String name) throws IOException {
        if (Ids.isValid(name)) Files.deleteIfExists(file(name));
    }

    private Path file(String name) {
        return dir.resolve(name + EXT);
    }
}
