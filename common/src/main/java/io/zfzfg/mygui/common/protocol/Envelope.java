package io.zfzfg.mygui.common.protocol;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;

/**
 * Umschlag jeder Nachricht: {@code {"p":1,"t":"gui.open","id":"…","body":{…}}}.
 *
 * @param protocol Protokollversion des Senders
 * @param type     Nachrichtentyp aus {@link Protocol}
 * @param id       Anfrage-ID; Antworten tragen dieselbe ID (darf {@code null} sein)
 * @param body     Nutzdaten, nie {@code null}
 */
public record Envelope(int protocol, String type, String id, JsonObject body) {

    public Envelope {
        if (body == null) body = new JsonObject();
    }

    public static Envelope of(String type, JsonObject body) {
        return new Envelope(Protocol.VERSION, type, null, body);
    }

    public static Envelope reply(Envelope request, String type, JsonObject body) {
        return new Envelope(Protocol.VERSION, type, request.id(), body);
    }

    public Envelope withId(String id) {
        return new Envelope(protocol, type, id, body);
    }

    // Kleine, tolerante Leser – fehlende oder falsch typisierte Felder liefern den Standardwert

    public String str(String key) {
        JsonElement e = body.get(key);
        return e instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    public int integer(String key, int fallback) {
        JsonElement e = body.get(key);
        if (!(e instanceof JsonPrimitive p) || !p.isNumber()) return fallback;
        try {
            var value = new BigDecimal(p.getAsNumber().toString());
            if (value.stripTrailingZeros().scale() > 0) return fallback;
            return value.intValueExact();
        } catch (NumberFormatException | ArithmeticException ex) {
            return fallback;
        }
    }

    public boolean bool(String key) {
        JsonElement e = body.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    public JsonObject obj(String key) {
        JsonElement e = body.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    public JsonArray arr(String key) {
        JsonElement e = body.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }
}
