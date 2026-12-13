package io.zfzfg.mygui.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.zfzfg.mygui.client.core.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Kleines Immediate-Mode-UI: Zeichnen und Klickflächen in einem Aufruf.
 * Jeder Frame registriert seine Flächen neu; Klicks gehen an die oberste Fläche des letzten Frames.
 * Tooltips erscheinen nach 500 ms – danach sofort beim Wechsel zum Nachbarn.
 */
public final class Ui {
    public enum Kind { NORMAL, PRIMARY, GHOST, DANGER, SELECTED }

    private record Hit(int x, int y, int w, int h, Consumer<MouseButtonEvent> action, int layer) {}

    private final List<Hit> hits = new ArrayList<>();
    private final List<Hit> building = new ArrayList<>();
    public final Font font = Minecraft.getInstance().font;
    public GuiGraphicsExtractor g;
    public int mx, my;
    private int layer;

    // Tooltip-Zustand
    private Component tooltip, lastTooltip;
    private int tipX, tipY;
    private long hoverStart;
    private long lastTooltipShown;

    public void begin(GuiGraphicsExtractor g, int mx, int my) {
        this.g = g;
        this.mx = mx;
        this.my = my;
        this.layer = 0;
        building.clear();
        tooltip = null;
    }

    /** Ab hier gezeichnete Flächen liegen über allem Bisherigen (Popups, Menüs). */
    public void overlay() {
        g.nextStratum();
        layer++;
    }

    public void end() {
        hits.clear();
        hits.addAll(building);
        drawTooltip();
    }

    public boolean hover(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    /** Klickfläche ohne Zeichnung. */
    public void region(int x, int y, int w, int h, Consumer<MouseButtonEvent> action) {
        building.add(new Hit(x, y, w, h, action, layer));
    }

    /** @return true, wenn eine Fläche den Klick angenommen hat */
    public boolean click(MouseButtonEvent e) {
        // Only the left button presses: the right button is the canvas context-menu gesture,
        // so it (and the middle button) must never run a button, least of all a destructive one.
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int top = -1;
        int highest = -1;
        Hit found = null;
        for (Hit h : hits) {
            highest = Math.max(highest, h.layer);
            if (e.x() >= h.x && e.y() >= h.y && e.x() < h.x + h.w && e.y() < h.y + h.h && h.layer >= top) {
                top = h.layer;
                found = h;
            }
        }
        // A popup registers hits in an overlay layer, but only over its own rect. A click on a
        // button underneath and outside that rect must not fall through: return false so the
        // screen closes the non-modal popup instead of also firing the button. Modal dialogs
        // cover the whole screen, the palette-drag ghost registers no hits, and without a
        // popup every hit sits in layer 0, so those clicks behave as before.
        if (found == null || found.layer < highest) return false;
        found.action.accept(e);
        return true;
    }

    public int topLayerAt(double x, double y) {
        int top = -1;
        for (Hit h : hits) if (x >= h.x && y >= h.y && x < h.x + h.w && y < h.y + h.h) top = Math.max(top, h.layer);
        return top;
    }

    // ── Bausteine ───────────────────────────────────────────────────────────────

    public void panel(int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, Theme.SURFACE);
        g.outline(x, y, w, h, Theme.LINE);
    }

    public void header(int x, int y, int w, Component text) {
        g.text(font, text, x, y, Theme.TEXT_MUTED, false);
    }

    public void separator(int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, Theme.LINE);
    }

    public boolean button(int x, int y, int w, int h, Component label, Kind kind, boolean enabled, Component tip, Runnable onClick) {
        boolean hov = enabled && hover(x, y, w, h);
        int bg, border, text;
        switch (kind) {
            case PRIMARY -> { bg = hov ? Theme.ACCENT_BG_HOVER : Theme.ACCENT_BG; border = Theme.ACCENT_LINE; text = Theme.TEXT; }
            case GHOST -> { bg = hov ? Theme.SURFACE_RAISED : 0; border = hov ? Theme.LINE : 0; text = Theme.TEXT; }
            case DANGER -> { bg = hov ? Theme.DANGER_HOVER : Theme.ERROR_BG; border = Theme.DANGER_LINE; text = Theme.TEXT; }
            case SELECTED -> { bg = Theme.ACCENT_BG; border = Theme.ACCENT; text = Theme.TEXT; }
            default -> { bg = hov ? Theme.BUTTON_HOVER : Theme.SURFACE_RAISED; border = hov ? Theme.ACCENT : Theme.LINE; text = Theme.TEXT; }
        }
        if (!enabled) {
            bg = kind == Kind.GHOST ? 0 : Theme.SURFACE_SUNKEN;
            border = kind == Kind.GHOST ? 0 : Theme.LINE;
            text = Theme.TEXT_DISABLED;
        }
        // Rückmeldung beim Drücken: Inhalt 1 px tiefer, solange die Maus gedrückt ist
        int press = hov && Minecraft.getInstance().mouseHandler.isLeftPressed() ? 1 : 0;
        if (bg != 0) g.fill(x, y, x + w, y + h, bg);
        if (border != 0) g.outline(x, y, w, h, border);
        String s = clip(label.getString(), w - 6);
        g.text(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2 + press, text, false);
        // Also while disabled: that's when a hint saying why matters most
        if (hover(x, y, w, h)) {
            if (tip != null) tooltip(tip);
            else if (!s.equals(label.getString())) tooltip(label);
        }
        if (enabled) region(x, y, w, h, e -> onClick.run());
        return hov;
    }

    public boolean button(int x, int y, int w, int h, Component label, Runnable onClick) {
        return button(x, y, w, h, label, Kind.NORMAL, true, null, onClick);
    }

    /** Kontrollkästchen mit Beschriftung; die ganze Zeile ist klickbar. */
    public void checkbox(int x, int y, int w, Component label, boolean checked, Runnable onToggle) {
        boolean hov = hover(x, y, w, 11);
        g.fill(x, y + 1, x + 9, y + 10, Theme.SURFACE_SUNKEN);
        g.outline(x, y + 1, 9, 9, hov ? Theme.ACCENT : Theme.LINE_STRONG);
        if (checked) g.fill(x + 2, y + 3, x + 7, y + 8, Theme.ACCENT);
        String s = clip(label.getString(), w - 13);
        g.text(font, s, x + 13, y + 2, Theme.TEXT, false);
        if (hov && !s.equals(label.getString())) tooltip(label);
        region(x, y, w, 11, e -> onToggle.run());
    }

    /** Read-only checkbox: same layout, no click. */
    public void checkboxLocked(int x, int y, int w, Component label, boolean checked) {
        g.fill(x, y + 1, x + 9, y + 10, Theme.SURFACE_SUNKEN);
        g.outline(x, y + 1, 9, 9, Theme.LINE);
        if (checked) g.fill(x + 2, y + 3, x + 7, y + 8, Theme.TEXT_DISABLED);
        String s = clip(label.getString(), w - 13);
        g.text(font, s, x + 13, y + 2, Theme.TEXT_DISABLED, false);
        if (hover(x, y, w, 11) && !s.equals(label.getString())) tooltip(label);
    }

    /** A small padlock built from fills, 7 wide and 8 high, because the editor has no icon set. */
    public void lockMark(int x, int y, int color) {
        g.fill(x + 1, y, x + 6, y + 1, color);
        g.fill(x + 1, y, x + 2, y + 4, color);
        g.fill(x + 5, y, x + 6, y + 4, color);
        g.fill(x, y + 4, x + 7, y + 8, color);
    }

    /** Farbfeld; Schachbrett zeigt Transparenz. */
    public void swatch(int x, int y, int w, int h, int argb) {
        checker(x, y, w, h, 3);
        if (argb != 0) g.fill(x, y, x + w, y + h, argb);
        g.outline(x, y, w, h, Theme.LINE_STRONG);
    }

    public void checker(int x, int y, int w, int h, int cell) {
        g.fill(x, y, x + w, y + h, 0xFFB0B6BF);
        for (int yy = 0; yy < h; yy += cell)
            for (int xx = (yy / cell) % 2 * cell; xx < w; xx += cell * 2)
                g.fill(x + xx, y + yy, x + Math.min(w, xx + cell), y + Math.min(h, yy + cell), 0xFF818994);
    }

    public void text(String s, int x, int y, int color) {
        g.text(font, s, x, y, color, false);
    }

    public void text(Component c, int x, int y, int color) {
        g.text(font, c, x, y, color, false);
    }

    /** Text mit Umbruch; gibt die benötigte Höhe zurück. */
    public int wrapped(Component c, int x, int y, int w, int color) {
        List<FormattedCharSequence> lines = font.split(c, w);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), x, y + i * 10, color, false);
        return lines.size() * 10;
    }

    public int wrappedHeight(Component c, int w) {
        return font.split(c, w).size() * 10;
    }

    public String clip(String s, int w) {
        if (font.width(s) <= w) return s;
        return font.plainSubstrByWidth(s, Math.max(0, w - font.width("…"))) + "…";
    }

    // ── Tooltip ─────────────────────────────────────────────────────────────────

    public void tooltip(Component c) {
        tooltip = c;
        tipX = mx;
        tipY = my;
    }

    /** Line breaks stay, each line then wraps on its own. */
    private List<FormattedCharSequence> tooltipLines() {
        String all = tooltip.getString();
        if (all.indexOf('\n') < 0) return font.split(tooltip, 180);
        List<FormattedCharSequence> lines = new java.util.ArrayList<>();
        for (String part : all.split("\n", -1)) {
            if (part.isEmpty()) lines.add(FormattedCharSequence.EMPTY);
            else lines.addAll(font.split(Component.literal(part), 180));
        }
        return lines;
    }

    private void drawTooltip() {
        long now = System.currentTimeMillis();
        if (tooltip == null) {
            if (lastTooltip != null) lastTooltipShown = now;
            lastTooltip = null;
            return;
        }
        if (lastTooltip == null || !lastTooltip.getString().equals(tooltip.getString())) {
            long sinceShown = now - lastTooltipShown;
            // A backwards clock step makes this negative; that is not "just shown", so the usual delay applies.
            // Nach einem gerade gezeigten Tooltip sofort, sonst kurze Verzögerung
            hoverStart = (sinceShown >= 0 && sinceShown < 400) || lastTooltip != null ? now - 500 : now;
            lastTooltip = tooltip;
        }
        // A backwards clock step while hovering this control puts hoverStart in the future; restart the 500 ms wait from now.
        if (now < hoverStart) hoverStart = now;
        if (now - hoverStart < 500) return;
        lastTooltipShown = now;
        g.nextStratum();
        List<FormattedCharSequence> lines = tooltipLines();
        int w = 0;
        for (FormattedCharSequence l : lines) w = Math.max(w, font.width(l));
        int h = lines.size() * 10 + 4;
        int x = Math.min(tipX + 10, g.guiWidth() - w - 8), y = Math.min(tipY + 12, g.guiHeight() - h - 4);
        g.fill(x - 3, y - 3, x + w + 3, y + h - 1, Theme.TOOLTIP_BG);
        g.outline(x - 3, y - 3, w + 6, h + 2, Theme.LINE_STRONG);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), x, y + i * 10, Theme.TEXT, false);
    }
}
