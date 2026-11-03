package io.zfzfg.mygui.common.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an admin may change on a GUI a plugin ships. Only the plugin's file sets this, the server replaces whatever a client sends.
 * Function fields (action, bind, list, type, id, parent) can't be released.
 */
public class EditPolicy {
    public static final String TITLE = "title", BACKGROUND = "background";
    public static final String TEXT = "text", STYLE = "style", LAYOUT = "layout", SOUNDS = "sounds", ANIM = "anim", HIDE = "hide";
    public static final Set<String> GUI_GROUPS = Set.of(TITLE, BACKGROUND);
    public static final Set<String> ELEMENT_GROUPS = Set.of(TEXT, STYLE, LAYOUT, SOUNDS, ANIM, HIDE);
    /** Elements an admin adds carry this prefix, so a later plugin version can't collide with them. */
    public static final String CUSTOM_PREFIX = "custom_";

    /** GUI properties: {@link #GUI_GROUPS}. */
    public List<String> gui = new ArrayList<>();
    /** Groups of {@link #ELEMENT_GROUPS} for every element without its own entry. */
    public List<String> defaults = new ArrayList<>();
    /** Element id to groups, replaces {@link #defaults} for that element. */
    public Map<String, List<String>> elements = new HashMap<>();
    /** Elements whose rectangle may receive elements the admin adds. */
    public List<String> zones = new ArrayList<>();

    /**
     * Whether an admin may change this group on this element. Elements the admin added are theirs.
     * A null policy releases nothing, so a GUI without a plugin needs its own check for {@code gui.editPolicy == null}.
     */
    public static boolean allows(EditPolicy policy, String elementId, String group) {
        if (policy == null || elementId == null || group == null) return false;
        if (elementId.startsWith(CUSTOM_PREFIX)) return true;
        List<String> groups = policy.elements != null && policy.elements.containsKey(elementId) ? policy.elements.get(elementId) : policy.defaults;
        return groups != null && groups.contains(group);
    }

    /** @param group {@link #TITLE} or {@link #BACKGROUND} */
    public static boolean allowsGui(EditPolicy policy, String group) {
        return policy != null && policy.gui != null && group != null && policy.gui.contains(group);
    }

    /** Whether a creator still has something to change in the editor. An empty policy releases nothing. */
    public boolean releasesAnything() {
        if (gui != null && !gui.isEmpty()) return true;
        if (defaults != null && !defaults.isEmpty()) return true;
        if (zones != null && !zones.isEmpty()) return true;
        if (elements == null) return false;
        for (List<String> groups : elements.values()) if (groups != null && !groups.isEmpty()) return true;
        return false;
    }
}
