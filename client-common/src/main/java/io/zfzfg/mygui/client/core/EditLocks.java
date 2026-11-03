package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;

import java.util.ArrayList;
import java.util.List;

/**
 * What the editor lets a creator change on a plugin's GUI. This only shapes the UI, the server checks every save
 * with {@code ProvidedGuiMerge.violations}. A GUI without a policy is not a plugin's GUI, and everything is free there.
 */
public final class EditLocks {
    private EditLocks() {}

    public static boolean isPluginGui(GuiDefinition gui) {
        return gui.editPolicy != null;
    }

    /** An element the admin added. Theirs, apart from having to stay in a zone. */
    public static boolean isCustom(Element e) {
        return e.id != null && e.id.startsWith(EditPolicy.CUSTOM_PREFIX);
    }

    /** One of {@link EditPolicy#ELEMENT_GROUPS}. */
    public static boolean allows(GuiDefinition gui, Element e, String group) {
        return gui.editPolicy == null || EditPolicy.allows(gui.editPolicy, e.id, group);
    }

    /** Action, bind, list, parent, type, id, ranges, input type: no group can release these on the plugin's own elements. */
    public static boolean functionEditable(GuiDefinition gui, Element e) {
        return gui.editPolicy == null || isCustom(e);
    }

    /** Delete, reorder and duplicate. The plugin's elements stay, in their order. */
    public static boolean structureEditable(GuiDefinition gui, Element e) {
        return functionEditable(gui, e);
    }

    /** {@link EditPolicy#TITLE} or {@link EditPolicy#BACKGROUND}. */
    public static boolean guiAllows(GuiDefinition gui, String group) {
        return gui.editPolicy == null || EditPolicy.allowsGui(gui.editPolicy, group);
    }

    /** Id, size and refresh stay the plugin's. */
    public static boolean guiFunctionEditable(GuiDefinition gui) {
        return gui.editPolicy == null;
    }

    public static List<Rect> zones(GuiDefinition gui) {
        List<Rect> out = new ArrayList<>();
        if (gui.editPolicy == null || gui.editPolicy.zones == null) return out;
        for (String id : gui.editPolicy.zones) gui.find(id).map(e -> e.rect).ifPresent(out::add);
        return out;
    }

    public static boolean inside(Rect zone, Rect r) {
        return r.x >= zone.x && r.y >= zone.y && r.right() <= zone.right() && r.bottom() <= zone.bottom();
    }

    /** The zone whose center is closest to the rectangle's, null without zones. */
    static Rect nearestZone(GuiDefinition gui, Rect r) {
        Rect best = null;
        long bestDistance = Long.MAX_VALUE;
        for (Rect zone : zones(gui)) {
            long dx = zone.x + zone.w / 2 - (r.x + r.w / 2), dy = zone.y + zone.h / 2 - (r.y + r.h / 2);
            long distance = dx * dx + dy * dy;
            if (zone.x <= r.x + r.w / 2 && r.x + r.w / 2 < zone.right() && zone.y <= r.y + r.h / 2 && r.y + r.h / 2 < zone.bottom()) distance = -1;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = zone;
            }
        }
        return best;
    }

    /** Keeps the rectangle inside its nearest zone, shrinking it if it has to. Without zones it stays as it is. */
    static void keepInZone(GuiDefinition gui, Rect r) {
        Rect zone = nearestZone(gui, r);
        if (zone == null) return;
        r.w = Math.max(1, Math.min(zone.w, r.w));
        r.h = Math.max(1, Math.min(zone.h, r.h));
        r.x = Math.clamp(r.x, zone.x, zone.right() - r.w);
        r.y = Math.clamp(r.y, zone.y, zone.bottom() - r.h);
    }

    /** Whether something new centered here lands in a zone. It is then nudged to fit. */
    public static boolean pointInZone(GuiDefinition gui, double x, double y) {
        for (Rect zone : zones(gui)) if (zone.contains(x, y)) return true;
        return false;
    }

    /**
     * Turns a plugin's GUI into a normal one, for duplicating. Without the policy nobody could show a hidden element
     * again, so the copy shows everything.
     */
    public static void detach(GuiDefinition gui) {
        gui.editPolicy = null;
        if (gui.elements == null) return;
        for (Element e : gui.elements) if (e != null) e.hidden = null;
    }
}
