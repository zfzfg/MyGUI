package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which images a refused save names, and how a re-encoded hash moves into the GUI. */
class TextureCarryTest {
    private static final String A = "a".repeat(64), B = "b".repeat(64), C = "c".repeat(64);

    private static GuiDefinition gui() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.background = GuiDefinition.Background.plain();
        gui.background.texture = A;
        Element icon = new Element("icon", ElementType.IMAGE, new Rect(0, 0, 16, 16));
        icon.style().icon = B;
        Element again = new Element("again", ElementType.BUTTON, new Rect(0, 20, 16, 16));
        again.style().icon = B;
        Element plain = new Element("plain", ElementType.LABEL, new Rect(0, 40, 16, 16));
        gui.elements.addAll(List.of(icon, again, plain));
        return gui;
    }

    @Test
    void theRefusalNamesEachMissingImageOnce() {
        GuiDefinition gui = gui();
        List<ValidationIssue> issues = Arrays.asList(
                new ValidationIssue("icon", TextureCarry.MISSING),
                new ValidationIssue(null, "mygui.validation.gui_id"),
                null,
                new ValidationIssue(null, TextureCarry.MISSING),
                new ValidationIssue("again", TextureCarry.MISSING),
                new ValidationIssue("plain", TextureCarry.MISSING),
                new ValidationIssue("gone", TextureCarry.MISSING));
        assertEquals(List.of(B, A), TextureCarry.missing(gui, issues));
        assertTrue(TextureCarry.missing(gui, null).isEmpty());
        assertTrue(TextureCarry.missing(null, issues).isEmpty());

        gui.background = null;
        assertEquals(List.of(B), TextureCarry.missing(gui, issues));
        gui.find("icon").orElseThrow().style.icon = "not-a-hash";
        gui.find("again").orElseThrow().style = null;
        assertTrue(TextureCarry.missing(gui, issues).isEmpty());
    }

    @Test
    void aNewHashReplacesEveryReference() {
        GuiDefinition gui = gui();
        gui.elements.add(null);
        assertEquals(2, TextureCarry.remap(gui, B, C));
        assertEquals(C, gui.find("icon").orElseThrow().style.icon);
        assertEquals(C, gui.find("again").orElseThrow().style.icon);
        assertNull(gui.find("plain").orElseThrow().style.icon);
        gui.find("plain").orElseThrow().style = null;
        assertEquals(1, TextureCarry.remap(gui, A, C));
        assertEquals(C, gui.background.texture);

        assertEquals(0, TextureCarry.remap(gui, C, C));
        assertEquals(0, TextureCarry.remap(gui, C, "not-a-hash"));
        assertEquals(0, TextureCarry.remap(gui, null, A));
        assertEquals(0, TextureCarry.remap(null, C, A));
        gui.background = null;
        gui.elements = null;
        assertEquals(0, TextureCarry.remap(gui, C, A));
    }
}
