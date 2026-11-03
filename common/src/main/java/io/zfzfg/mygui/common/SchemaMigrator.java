package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.model.GuiDefinition;

/** Hebt ältere Schemata schrittweise auf {@link GuiDefinition#SCHEMA}. */
final class SchemaMigrator {
    private SchemaMigrator() {}

    static JsonObject migrate(JsonObject obj, int from) {
        // Schema 0 = drafts without a schema field; the structure matches schema 1.
        if (from < 1) obj.addProperty("schema", 1);
        // Schema 2 adds optional action fields. Old buttons keep their template ref.
        if (from < 2) obj.addProperty("schema", 2);
        // Schema 3 adds optional look fields and the item element. Old GUIs look the same.
        if (from < 3) obj.addProperty("schema", 3);
        // Schema 4 adds live data: refresh interval and list scroll configurations.
        if (from < 4) obj.addProperty("schema", 4);
        // Schema 5 adds optional pixel designs. Old GUIs keep their plain look.
        if (from < 5) obj.addProperty("schema", 5);
        // Schema 6 stops filling in missing background colours.
        if (from < 6) {
            migrateBackgroundColors(obj);
            obj.addProperty("schema", 6);
        }
        // Schema 7 adds optional input fields. Old fields look the same and send nothing.
        if (from < 7) obj.addProperty("schema", 7);
        // Schema 8 adds plugin calls, bindings, list columns and edit policies. All optional, old GUIs stay as they are.
        if (from < 8) obj.addProperty("schema", 8);
        // Schema 9 adds element states, list extras and dialog texts. All optional, old GUIs stay as they are.
        if (from < 9) obj.addProperty("schema", 9);
        return obj;
    }

    /**
     * Without a design a missing colour used to mean the default, so it is written out now. With a design
     * the default is what reloading wrongly put over the palette, so it goes.
     */
    private static void migrateBackgroundColors(JsonObject obj) {
        if (!(obj.get("background") instanceof JsonObject bg)) return;
        boolean design = bg.get("skin") instanceof JsonPrimitive p && p.isString() && Skins.IDS.contains(p.getAsString());
        migrateColor(bg, "color", GuiDefinition.Background.DEFAULT_COLOR, design);
        migrateColor(bg, "border", GuiDefinition.Background.DEFAULT_BORDER, design);
    }

    private static void migrateColor(JsonObject bg, String key, String fallback, boolean design) {
        if (!design) {
            if (!bg.has(key)) bg.addProperty(key, fallback);
        } else if (bg.get(key) instanceof JsonPrimitive p && p.isString() && fallback.equalsIgnoreCase(p.getAsString())) {
            bg.remove(key);
        }
    }
}
