package io.zfzfg.mygui.client.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.model.ElementType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every element type with text gets that text from a dynamically built key
 * (mygui.element.<type>.default in EditorScreen.addElement), so checkLang cannot
 * see a missing one: the editor would show and save the raw key instead.
 * The lang files live in client-mc26; walk up from the working directory to the repo root.
 */
class ElementDefaultsTest {
    private static JsonObject lang(String file) throws IOException {
        String relative = "client-mc26/src/main/resources/assets/mygui/lang/" + file;
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isRegularFile(dir.resolve(relative))) dir = dir.getParent();
        if (dir == null) fail("lang file not found: " + relative);
        return JsonParser.parseString(Files.readString(dir.resolve(relative), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void everyTextElementHasDefaultTextInBothLanguages() throws IOException {
        JsonObject en = lang("en_us.json");
        JsonObject de = lang("de_de.json");
        for (ElementType type : ElementType.values()) {
            if (!type.hasText()) continue;
            String key = "mygui.element." + type.id() + ".default";
            assertTrue(en.has(key), key + " is missing in en_us.json");
            assertTrue(de.has(key), key + " is missing in de_de.json");
        }
    }

    @Test
    void progressDefaultIsRealText() throws IOException {
        // A newly added progress bar showed the raw key because this key was missing in both files.
        JsonElement en = lang("en_us.json").get("mygui.element.progress.default");
        JsonElement de = lang("de_de.json").get("mygui.element.progress.default");
        assertTrue(en != null && !en.getAsString().isBlank(), "en_us progress default is missing or blank");
        assertTrue(de != null && !de.getAsString().isBlank(), "de_de progress default is missing or blank");
    }
}
