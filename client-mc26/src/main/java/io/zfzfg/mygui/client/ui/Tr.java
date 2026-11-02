package io.zfzfg.mygui.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/** Kurzformen für übersetzte Texte aus assets/mygui/lang. */
public final class Tr {
    private Tr() {}

    public static String s(String key, Object... args) {
        return I18n.get(key, args);
    }

    public static Component c(String key, Object... args) {
        return Component.translatable(key, args);
    }

    /** Übersetzt einen Schlüssel mit Argumenten aus einer Server-Antwort. */
    public static Component fromServer(String key, JsonArray args) {
        Object[] a = new Object[args == null ? 0 : args.size()];
        for (int i = 0; i < a.length; i++) {
            JsonElement e = args.get(i);
            a[i] = e.isJsonPrimitive() ? e.getAsString() : "";
        }
        // Nur eigene Schlüssel übersetzen – sonst den Rohtext zeigen
        return key != null && key.startsWith("mygui.") ? Component.translatable(key, a) : Component.literal(String.valueOf(key));
    }
}
