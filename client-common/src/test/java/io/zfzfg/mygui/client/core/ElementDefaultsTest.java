package io.zfzfg.mygui.client.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.StackLayout;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every element type with text gets that text from a dynamically built key
 * (mygui.element.<type>.default in EditorScreen.addElement), so checkLang cannot
 * see a missing one: the editor would show and save the raw key instead.
 * The lang files live in client-mc26; walk up from the working directory to the repo root.
 *
 * <p>The same hole applies to every other key built at runtime from a prefix
 * ending in a dot, which checkLang exempts. {@link #everyRuntimeBuiltKeyExistsInBothLanguages()}
 * enumerates those families from their domains, so a new domain value without
 * a translation in both languages fails here.</p>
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

    @Test
    void everyRuntimeBuiltKeyExistsInBothLanguages() throws IOException {
        JsonObject en = lang("en_us.json");
        JsonObject de = lang("de_de.json");
        Set<String> keys = new LinkedHashSet<>();

        // mygui.element.<type> and .tip: palette, layer actions and hints in the editor.
        for (ElementType type : ElementType.values()) {
            keys.add("mygui.element." + type.id());
            keys.add("mygui.element." + type.id() + ".tip");
        }
        // mygui.action.<type>: EditorScreen and the player preview show the action by its enum name.
        // The action dropdown also builds "none" (no action) and "run" (either run type).
        for (ActionType type : ActionType.values())
            keys.add("mygui.action." + type.name().toLowerCase(Locale.ROOT));
        keys.add("mygui.action.none");
        keys.add("mygui.action.run");
        // mygui.prop.anim.<preset>: the appear-effect dropdown, plus "none" for no effect.
        for (String preset : Anim.PRESETS) keys.add("mygui.prop.anim." + preset);
        keys.add("mygui.prop.anim.none");
        // mygui.prop.variant.<variant>: the variant dropdown, plus "none" for no variant.
        for (String variant : Style.VARIANTS) keys.add("mygui.prop.variant." + variant);
        keys.add("mygui.prop.variant.none");
        // mygui.prop.stack.<direction>: the stack dropdown, plus "none" for a free placement.
        for (String dir : List.of(StackLayout.COLUMN, StackLayout.ROW)) keys.add("mygui.prop.stack." + dir);
        keys.add("mygui.prop.stack.none");
        // mygui.prop.input_type.<type>: the format dropdown of a text field.
        for (String type : List.of(InputRules.TEXT, InputRules.INTEGER, InputRules.PLAYER))
            keys.add("mygui.prop.input_type." + type);
        // mygui.prop.bind.<field>: one inspector row per field the bind group shows for an element.
        Set<String> bindFields = new LinkedHashSet<>();
        for (ElementType type : ElementType.values())
            bindFields.addAll(BindFields.fieldsFor(new Element("x", type, new Rect())));
        Element numberField = new Element("n", ElementType.TEXT_INPUT, new Rect());
        numberField.inputType = InputRules.INTEGER;
        bindFields.addAll(BindFields.fieldsFor(numberField));
        for (String field : bindFields) keys.add("mygui.prop.bind." + field);
        // mygui.prop.<suffix>: the player-editable colour checkboxes in the inspector
        // (EditorScreen takes the suffix after "style.") and the colour popup tabs
        // (ColorPopup takes it after the first dot); both sites build the same key.
        for (String path : Style.PLAYER_EDITABLE)
            keys.add("mygui.prop." + path.substring(path.indexOf('.') + 1));
        // mygui.settings.preset.<id> and .tip: the editor colour schemes.
        for (ThemePalette preset : ThemePalette.PRESETS) {
            keys.add("mygui.settings.preset." + preset.id());
            keys.add("mygui.settings.preset." + preset.id() + ".tip");
        }
        // mygui.design.<id>: the design menus, flat included as LookScreen builds its key the same way.
        for (String id : Skins.IDS) keys.add("mygui.design." + id);
        keys.add("mygui.design." + Skins.FLAT);
        // mygui.design.group.<group>: the group headers above the designs.
        for (String group : Skin.MENU_GROUPS) keys.add("mygui.design.group." + group);
        // mygui.prop.when_denied.<value>: literal values only, there is no domain constant for them.
        for (String denied : List.of("normal", "disabled", "hidden")) keys.add("mygui.prop.when_denied." + denied);
        // mygui.template.<id> and .tip: the template cards on the editor start screen.
        for (String id : Templates.IDS) {
            keys.add("mygui.template." + id);
            keys.add("mygui.template." + id + ".tip");
        }
        // mygui.placeholder.<key>: the value picker's descriptions. valueName in
        // EditorScreen replaces ':' with '.', and shows nothing for a missing key.
        // No built-in key is an input, a parameter or a plugin value, so every
        // one of them takes that built-key path (with the empty catalog).
        for (String key : ValueCatalog.BUILT_IN)
            keys.add("mygui.placeholder." + key.replace(':', '.'));
        // The default row columns: keysFor adds "row.<column>" for a list element,
        // so the picker looks up mygui.placeholder.row.<column> for these too.
        // EMPTY knows no source, so any source name yields the default columns.
        for (String column : ValueCatalog.EMPTY.columns("unknown"))
            keys.add("mygui.placeholder.row." + column);

        List<String> missing = new ArrayList<>();
        for (String key : keys) {
            if (!en.has(key)) missing.add(key + " is missing in en_us.json");
            if (!de.has(key)) missing.add(key + " is missing in de_de.json");
        }
        assertTrue(missing.isEmpty(), () -> "Runtime-built keys are missing:\n" + String.join("\n", missing));
    }
}
