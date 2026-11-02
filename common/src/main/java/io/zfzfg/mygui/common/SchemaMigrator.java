package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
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
        return obj;
    }
}
