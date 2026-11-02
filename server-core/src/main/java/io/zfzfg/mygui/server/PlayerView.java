package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The GUI a player is allowed to see. Command text, template names and permission nodes
 * are removed so a modified client cannot read them. {@code confirm} stays, because the
 * client has to show it.
 */
public final class PlayerView {
    private PlayerView() {}

    /**
     * @param denied element the player may not run. {@code whenDenied} then hides it or marks it disabled.
     */
    public static GuiDefinition of(GuiDefinition gui, Predicate<Element> denied) {
        GuiDefinition copy = GuiCodec.copy(gui);
        if (copy.elements == null) return copy;
        List<Element> kept = new ArrayList<>();
        for (Element element : copy.elements) {
            if (element == null) continue;
            element.group = null;
            boolean blocked = denied != null && denied.test(element);
            String mode = element.action == null ? null : element.action.whenDenied;
            if (blocked && "hidden".equals(mode)) continue;
            if (blocked && "disabled".equals(mode)) element.disabled = true;
            if (element.action != null && element.action.type != null && (element.action.type.isRun() || element.action.type == ActionType.OPEN_URL)) {
                Action view = new Action();
                view.type = element.action.type;
                view.confirm = element.action.confirm;
                element.action = view;
            }
            kept.add(element);
        }
        copy.elements = kept;
        return copy;
    }
}
