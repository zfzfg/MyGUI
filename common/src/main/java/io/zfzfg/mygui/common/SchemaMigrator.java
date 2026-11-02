package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.GuiDefinition;

/** Hebt ältere Schemata schrittweise auf {@link GuiDefinition#SCHEMA}. */
final class SchemaMigrator {
    private SchemaMigrator() {}

    static JsonObject migrate(JsonObject obj, int from) {
        // Schema 0 = Entwürfe ohne Feld "schema"; Struktur ist identisch zu 1
        if (from < 1) obj.addProperty("schema", 1);
        // Neue Schemata: hier "if (from < 2) { ... }" ergänzen
        return obj;
    }
}
