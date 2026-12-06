package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Images a save was refused for because the server doesn't have them. The client often still has them in its
 * cache: after importing a GUI, inserting a block or copying a design from another server. They go up as normal
 * texture uploads, which the server checks and re-encodes, so a hash can change and the references follow it.
 */
public final class TextureCarry {
    public static final String MISSING = "mygui.validation.texture_missing";

    private TextureCarry() {}

    /** Hashes the server named as missing, in the order of the issues, without repeats. An issue without element is the background. */
    public static List<String> missing(GuiDefinition gui, List<ValidationIssue> issues) {
        Set<String> out = new LinkedHashSet<>();
        if (gui == null || issues == null) return List.of();
        for (ValidationIssue issue : issues) {
            if (issue == null || !MISSING.equals(issue.key())) continue;
            String hash;
            if (issue.elementId() == null) hash = gui.background == null ? null : gui.background.texture;
            else hash = gui.find(issue.elementId()).map(element -> element.style == null ? null : element.style.icon).orElse(null);
            if (Ids.isHash(hash)) out.add(hash);
        }
        return List.copyOf(out);
    }

    /** Points every reference to {@code from} at {@code to}. Returns how many changed. */
    public static int remap(GuiDefinition gui, String from, String to) {
        if (gui == null || from == null || !Ids.isHash(to) || from.equals(to)) return 0;
        int changed = 0;
        if (gui.background != null && from.equals(gui.background.texture)) {
            gui.background.texture = to;
            changed++;
        }
        if (gui.elements != null) {
            for (Element element : gui.elements) {
                if (element == null || element.style == null || !from.equals(element.style.icon)) continue;
                element.style.icon = to;
                changed++;
            }
        }
        return changed;
    }
}
