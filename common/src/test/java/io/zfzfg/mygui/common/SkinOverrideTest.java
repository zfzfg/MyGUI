package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class SkinOverrideTest {
    @Test
    void overlayLeavesTheStoredGuiAloneAndKeepsElementDesigns() {
        GuiDefinition gui = sample();
        String before = GuiCodec.toJson(gui);
        GuiDefinition view = SkinOverride.apply(gui, "oak");
        assertEquals(before, GuiCodec.toJson(gui));
        assertEquals("oak", view.background.skin);
        assertNull(view.background.color);
        assertEquals("tex", view.background.texture);
        assertNull(view.elements.getFirst().style.color);
        assertEquals("danger", view.elements.getFirst().style.variant);
        Element own = view.elements.get(1);
        assertEquals("end", own.style.skin);
        assertEquals("#FF0000FF", own.style.color);
        Element flat = view.elements.get(2);
        assertEquals(Skins.FLAT, flat.style.skin);
        assertEquals("#FFABCDEF", flat.style.color);
    }

    @Test
    void flatRestoresThePlainBackground() {
        GuiDefinition view = SkinOverride.apply(sample(), Skins.FLAT);
        assertNull(view.background.skin);
        assertEquals(GuiDefinition.Background.DEFAULT_COLOR, view.background.color);
        assertEquals("tex", view.background.texture);
    }

    @Test
    void anUnknownIdDoesNothing() {
        GuiDefinition gui = sample();
        SkinOverride.applyInPlace(gui, "nope");
        assertEquals("nether", gui.background.skin);
        assertEquals("#FF00FF00", gui.elements.getFirst().style.color);
    }

    @Test
    void anEmptyPolicyReleasesNothing() {
        assertFalse(new EditPolicy().releasesAnything());
        EditPolicy policy = new EditPolicy();
        policy.defaults = new ArrayList<>();
        policy.defaults.add(EditPolicy.STYLE);
        assertTrue(policy.releasesAnything());
        EditPolicy zones = new EditPolicy();
        zones.zones.add("area");
        assertTrue(zones.releasesAnything());
        EditPolicy one = new EditPolicy();
        one.elements.put("buy", new ArrayList<>());
        assertFalse(one.releasesAnything());
        one.elements.get("buy").add(EditPolicy.TEXT);
        assertTrue(one.releasesAnything());
    }

    private static GuiDefinition sample() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.background.skin = "nether";
        gui.background.color = "#FF112233";
        gui.background.texture = "tex";
        Element button = new Element();
        button.id = "buy";
        button.type = ElementType.BUTTON;
        button.rect = new Rect(0, 0, 20, 10);
        button.style.color = "#FF00FF00";
        button.style.variant = "danger";
        Element own = new Element();
        own.id = "mark";
        own.type = ElementType.LABEL;
        own.rect = new Rect(0, 12, 20, 10);
        own.style.skin = "end";
        own.style.color = "#FF0000FF";
        Element flat = new Element();
        flat.id = "note";
        flat.type = ElementType.LABEL;
        flat.rect = new Rect(0, 24, 20, 10);
        flat.style.skin = Skins.FLAT;
        flat.style.color = "#FFABCDEF";
        gui.elements = new ArrayList<>(java.util.List.of(button, own, flat));
        return gui;
    }
}
