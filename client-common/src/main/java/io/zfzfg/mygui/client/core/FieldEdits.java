package io.zfzfg.mygui.client.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Tells a player's unsaved input from what the server knows. A live update must not throw away a slider the player
 * moved but hasn't saved, while a field the player left alone keeps following the server.
 */
public final class FieldEdits {
    /** Last value the server knows per field: what it sent, or what the client sent it. */
    private final Map<String, String> known = new HashMap<>();
    /** What {@link #sent} replaced, in case the server refuses it. */
    private final Map<String, String> beforeSend = new HashMap<>();

    /** A field just appeared. Keeps an earlier value, because a list row can leave and come back with the player's text. */
    public void remember(String id, String value) {
        known.putIfAbsent(id, value);
    }

    /**
     * The server reports a value.
     *
     * @param local what the field holds right now
     * @return whether the field takes the value. False while it holds unsaved input.
     */
    public boolean incoming(String id, String value, String local) {
        // A refresh made before the server saw the click still carries the pre-send value.
        // While the field still holds the sent value, keep it and keep the pending refusal.
        String before = beforeSend.get(id);
        if (before != null && before.equals(value) && local != null && local.equals(known.get(id))) return false;
        boolean unsaved = isUnsaved(id, local);
        known.put(id, value);
        beforeSend.remove(id);
        return !unsaved;
    }

    /**
     * The value went out with a click, so from now on the server's answer counts again.
     * Sending the same value again (a persist field that is also a click input) keeps the
     * value a refusal must restore, instead of clearing it.
     */
    public void sent(String id, String value) {
        String before = known.put(id, value);
        if (before != null && !before.equals(value)) beforeSend.put(id, before);
    }

    /** The server named this field as the reason for refusing the click, so its value was not saved. */
    public void refused(String id) {
        String before = beforeSend.remove(id);
        if (before != null) known.put(id, before);
    }

    public boolean isUnsaved(String id, String local) {
        String value = known.get(id);
        return value != null && !value.equals(local);
    }
}
