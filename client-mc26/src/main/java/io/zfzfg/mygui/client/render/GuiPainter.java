package io.zfzfg.mygui.client.render;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.AnimFrame;
import io.zfzfg.mygui.client.core.ImageFit;
import io.zfzfg.mygui.client.core.Skin;
import io.zfzfg.mygui.client.core.StyleResolver;
import io.zfzfg.mygui.client.core.TextFit;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Zeichnet eine GUI-Definition. Editor und Spieler-Ansicht nutzen denselben Code,
 * damit die Vorschau im Editor exakt dem entspricht, was Spieler sehen.
 * Koordinaten in GUI-Pixeln; der Aufrufer verschiebt/skaliert über {@code g.pose()}.
 */
public final class GuiPainter {
    /** Laufzeitzustand der Spieler-Ansicht (Hover, Schalter, Eingaben). */
    public static final class State {
        public String hovered;
        public String pressed;
        public String focusedInput;
        /** Field the player has to fix before the last click can go out. */
        public String invalidInput;
        public final Map<String, Boolean> toggles = new HashMap<>();
        public final Map<String, Double> sliders = new HashMap<>();
        public final Map<String, String> inputs = new HashMap<>();
        /** Scroll position per scroll element. */
        public final Map<String, Integer> scrolls = new HashMap<>();
        /** When the GUI opened, 0 = no appear effects. */
        public long openedAt;
        /** Whether a field this button reads holds input not sent yet. */
        public java.util.function.Predicate<Element> hasUnsaved = e -> false;

        /** What a field holds right now, in the form the server expects. */
        public String value(Element e) {
            return switch (e.type) {
                case SLIDER -> sliders.containsKey(e.id) ? String.valueOf(Math.round(sliders.get(e.id))) : InputRules.startValue(e);
                case TOGGLE -> toggles.containsKey(e.id) ? String.valueOf(toggles.get(e.id)) : InputRules.startValue(e);
                default -> inputs.getOrDefault(e.id, InputRules.startValue(e));
            };
        }
    }

    /** Opacity of the element being painted. Rendering is single-threaded and it is reset after each element. */
    private static float alpha = 1;
    /** GUI being painted, so texts can read the fields they mention. Single-threaded like {@link #alpha}. */
    private static GuiDefinition painting;
    private static final int GHOST_ROWS = 2;

    private GuiPainter() {}

    /** Shows the current field values in a text. Stays in the client: nothing here goes to the server. */
    public static String resolveInputs(GuiDefinition gui, State state, String text) {
        if (gui == null || !Placeholders.hasInputToken(text)) return text;
        return Placeholders.fillInputs(text, id -> gui.find(id).filter(InputRules::isInput)
                .map(e -> state == null ? InputRules.startValue(e) : state.value(e)).orElse(null));
    }

    private static int a(int argb) {
        if (alpha >= 1) return argb;
        return (Math.round((argb >>> 24) * alpha) << 24) | (argb & 0xFFFFFF);
    }

    /** Draws one element with its appear effect. With a state (player view), scroll children are drawn inside their parent. */
    private static void paintAnimated(GuiGraphicsExtractor g, Font font, GuiDefinition gui, Element e, JsonObject overrides, State state) {
        JsonObject ov = overrides != null && overrides.has(e.id) && overrides.get(e.id).isJsonObject() ? overrides.getAsJsonObject(e.id) : null;
        AnimFrame frame = state != null && state.openedAt > 0 && e.anim != null ? AnimFrame.of(e.anim, System.currentTimeMillis() - state.openedAt) : AnimFrame.NONE;
        if (frame.alpha() < 0.02f) return;
        Rect r = e.rect;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(frame.dx(), frame.dy());
        if (frame.scale() != 1) {
            pose.translate(r.x + r.w / 2f, r.y + r.h / 2f);
            pose.scale(frame.scale(), frame.scale());
            pose.translate(-(r.x + r.w / 2f), -(r.y + r.h / 2f));
        }
        alpha = frame.alpha();
        paintElement(g, font, e, ov, state, Skin.of(Skin.of(gui), e));
        alpha = 1;
        if (e.type == ElementType.SCROLL && state != null) paintScrolled(g, font, gui, e, overrides, state);
        pose.popMatrix();
    }

    private static void paintScrolled(GuiGraphicsExtractor g, Font font, GuiDefinition gui, Element scroll, JsonObject overrides, State state) {
        Rect r = scroll.rect;
        int max = gui.scrollMax(scroll), offset = Math.clamp(state.scrolls.getOrDefault(scroll.id, 0), 0, max);
        g.enableScissor(r.x, r.y, r.right(), r.bottom());
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, -offset);
        for (Element child : gui.elements)
            if (child != null && child.type != null && child.rect != null && scroll.id.equals(child.parent)) paintAnimated(g, font, gui, child, overrides, state);
        pose.popMatrix();
        g.disableScissor();
        if (max > 0) {
            int barH = Math.max(6, r.h * r.h / (r.h + max)), barY = r.y + (r.h - barH) * offset / max;
            Skin skin = Skin.of(Skin.of(gui), scroll);
            if (skin == null) g.fill(r.right() - 2, barY, r.right(), barY + barH, 0xC0FFFFFF);
            else SkinPainter.raised(g, r.right() - 5, barY, 4, barH, skin.button(), 0, 0);
        }
    }

    /** A fading image needs the tinted blit, the plain one has no opacity. */
    private static void blitImage(GuiGraphicsExtractor g, Identifier tex, int[] size, ImageFit fit) {
        if (alpha >= 1 || size == null) {
            g.blit(tex, fit.x(), fit.y(), fit.x() + fit.w(), fit.y() + fit.h(), fit.u0(), fit.u1(), fit.v0(), fit.v1());
            return;
        }
        int rw = Math.max(1, Math.round((fit.u1() - fit.u0()) * size[0])), rh = Math.max(1, Math.round((fit.v1() - fit.v0()) * size[1]));
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(fit.x(), fit.y());
        pose.scale(fit.w() / (float) rw, fit.h() / (float) rh);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, fit.u0() * size[0], fit.v0() * size[1], rw, rh, rw, rh, size[0], size[1], a(0xFFFFFFFF));
        pose.popMatrix();
    }

    public static void paint(GuiGraphicsExtractor g, GuiDefinition gui, JsonObject overrides, State state) {
        paint(g, gui, overrides, state, e -> false);
    }

    /** @param skip elements left out, for layers hidden in the editor */
    public static void paint(GuiGraphicsExtractor g, GuiDefinition gui, JsonObject overrides, State state, java.util.function.Predicate<Element> skip) {
        Font font = Minecraft.getInstance().font;
        painting = gui;
        int w = gui.size.w, h = gui.size.h;
        GuiDefinition.Background bg = gui.background;
        Skin guiSkin = Skin.of(gui);
        if (guiSkin != null) {
            paintSkinnedBackground(g, bg, guiSkin, w, h);
        } else if (bg != null) {
            if (bg.color != null) {
                int top = Colors.parse(bg.color, 0);
                if (Colors.isValid(bg.color2)) g.fillGradient(0, 0, w, h, top, Colors.parse(bg.color2, top));
                else g.fill(0, 0, w, h, top);
            }
            Identifier tex = bg.texture == null ? null : TextureLoader.get(bg.texture);
            if (tex != null) g.blit(tex, 0, 0, w, h, 0, 1, 0, 1);
            if (bg.border != null && (Colors.parse(bg.border, 0) >>> 24) != 0) g.outline(0, 0, w, h, Colors.parse(bg.border, 0));
        }
        if (gui.elements == null) return;
        for (Element e : gui.elements) {
            if (e == null || e.type == null || e.rect == null || skip.test(e)) continue;
            // In the player view a child is drawn by its scroll parent. The editor shows it in place, even below the GUI.
            if (state != null && e.parent != null) continue;
            paintAnimated(g, font, gui, e, overrides, state);
            if (state == null) paintGhostRows(g, font, gui, e);
        }
    }

    /** Editor only: faint copies of a row template, so the canvas shows that it repeats. */
    private static void paintGhostRows(GuiGraphicsExtractor g, Font font, GuiDefinition gui, Element e) {
        if (e.parent == null) return;
        Element list = gui.find(e.parent).orElse(null);
        if (!ListExpander.isList(list) || list.rect == null) return;
        int rowHeight = list.list.rowHeight != null ? list.list.rowHeight : 16;
        // Same rule as ListExpander: a grid needs both values
        boolean grid = list.list.columns != null && list.list.columns > 1 && list.list.columnWidth != null && list.list.columnWidth > 0;
        int columns = grid ? list.list.columns : 1, columnWidth = grid ? list.list.columnWidth : 0;
        int rows = Math.min(grid ? GHOST_ROWS * columns : GHOST_ROWS, list.list.limit != null ? list.list.limit - 1 : GHOST_ROWS);
        Rect r = list.rect;
        Skin skin = Skin.of(Skin.of(gui), e);
        g.enableScissor(r.x, r.y, r.right(), r.bottom());
        var pose = g.pose();
        alpha = 0.35f;
        for (int i = 1; i <= rows; i++) {
            pose.pushMatrix();
            pose.translate((i % columns) * columnWidth, (i / columns) * rowHeight);
            paintElement(g, font, e, null, null, skin);
            pose.popMatrix();
        }
        alpha = 1;
        g.disableScissor();
    }

    /** The bevel stays visible around a background image or gradient. */
    private static void paintSkinnedBackground(GuiGraphicsExtractor g, GuiDefinition.Background bg, Skin skin, int w, int h) {
        int fill = Colors.parse(bg.color, skin.panel());
        SkinPainter.raised(g, 0, 0, w, h, fill, Colors.parse(bg.border, skin.outline()), 2);
        int in = 3, iw = w - 2 * in, ih = h - 2 * in;
        if (iw <= 0 || ih <= 0) return;
        Identifier tex = bg.texture == null ? null : TextureLoader.get(bg.texture);
        if (tex != null) g.blit(tex, in, in, in + iw, in + ih, 0, 1, 0, 1);
        else if (Colors.isValid(bg.color2)) g.fillGradient(in, in, in + iw, in + ih, fill, Colors.parse(bg.color2, fill));
        else SkinPainter.pattern(g, skin.pattern(), in, in, iw, ih, 0xFFFFFFFF);
    }

    /** Pixel look of one element. @return false if the type has no shape of its own and the plain code draws it */
    private static boolean paintSkinned(GuiGraphicsExtractor g, Font font, Element e, Skin skin, State state, int color, int border, int textColor, boolean hovered, boolean pressed, String text) {
        Rect r = e.rect;
        int edge = hovered ? a(0xFFFFFFFF) : border;
        switch (e.type) {
            case PANEL -> {
                SkinPainter.raised(g, r.x, r.y, r.w, r.h, color, border, 1);
                skinSurface(g, e, skin, r, color);
            }
            case SCROLL -> {
                SkinPainter.inset(g, r.x, r.y, r.w, r.h, color, border);
                if (state == null) {
                    int rh = e.list != null && e.list.rowHeight != null ? e.list.rowHeight : 0;
                    if (rh > 0 && rh < r.h) g.fill(r.x + 2, r.y + rh, r.right() - 2, r.y + rh + 1, 0x40FFFFFF);
                }
            }
            case BUTTON -> {
                // Selected looks held down, like the tab of the open page
                boolean down = pressed || StyleResolver.isSelected(e);
                if (down) SkinPainter.inset(g, r.x, r.y, r.w, r.h, color, edge);
                else SkinPainter.raised(g, r.x, r.y, r.w, r.h, color, edge, 1);
                if (!hovered && !down) skinSurface(g, e, skin, r, color);
                return false;
            }
            case TOGGLE -> {
                boolean on = state != null && state.toggles.containsKey(e.id) ? state.toggles.get(e.id) : Boolean.TRUE.equals(e.checked);
                int s = Math.min(r.h, 11), by = r.y + (r.h - s) / 2;
                SkinPainter.inset(g, r.x, by, s, s, color, hovered ? edge : border);
                if (on) SkinPainter.check(g, r.x, by, s, a(skin.accent()));
                textBlock(g, font, e, text, r.x + s + 4, r.y, r.w - s - 4, r.h, textColor, false, skin);
            }
            case SLIDER -> {
                double min = InputRules.min(e), max = InputRules.max(e);
                double v = state != null ? Double.parseDouble(state.value(e)) : Double.parseDouble(InputRules.startValue(e));
                double t = max > min ? (v - min) / (max - min) : 0;
                int ty = r.y + r.h / 2;
                SkinPainter.inset(g, r.x, ty - 3, r.w, 6, a(skin.inset()), 0);
                int kw = Math.min(6, r.w), kx = r.x + (int) Math.round(t * (r.w - kw));
                SkinPainter.raised(g, kx, r.y, kw, r.h, color, edge, 0);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Gradient or pattern inside the bevel. */
    private static void skinSurface(GuiGraphicsExtractor g, Element e, Skin skin, Rect r, int color) {
        if (r.w <= 4 || r.h <= 4) return;
        String bottom = e.style == null ? null : e.style.color2;
        if (Colors.isValid(bottom)) g.fillGradient(r.x + 2, r.y + 2, r.right() - 2, r.bottom() - 2, color, a(Colors.parse(bottom, color)));
        else if (e.type == ElementType.PANEL) SkinPainter.pattern(g, skin.pattern(), r.x + 2, r.y + 2, r.w - 4, r.h - 4, a(0xFFFFFFFF));
    }

    public static void paintElement(GuiGraphicsExtractor g, Font font, Element e, JsonObject ov, State state, Skin skin) {
        Rect r = e.rect;
        boolean disabled = Boolean.TRUE.equals(e.disabled);
        boolean hovered = !disabled && state != null && e.id != null && e.id.equals(state.hovered);
        boolean pressed = hovered && e.id.equals(state.pressed);
        int color = a(hovered ? StyleResolver.hoverColor(e, ov, skin) : StyleResolver.color(e, ov, skin));
        int border = a(StyleResolver.border(e, ov, skin));
        int textColor = a(hovered ? StyleResolver.hoverTextColor(e, ov, skin) : StyleResolver.textColor(e, ov, skin));
        String text = e.text == null ? "" : resolveInputs(painting, state, state == null ? Placeholders.preview(e.text) : e.text);
        boolean skinned = skin != null && paintSkinned(g, font, e, skin, state, color, border, textColor, hovered, pressed, text);

        if (!skinned) switch (e.type) {
            case PANEL -> gradientBox(g, e, r, color, border, false);
            case SCROLL -> {
                box(g, r, color, border);
                // The editor marks the area, players only see the box
                if (state == null) {
                    g.outline(r.x + 1, r.y + 1, r.w - 2, r.h - 2, 0x60FFFFFF);
                    int rh = e.list != null && e.list.rowHeight != null ? e.list.rowHeight : 0;
                    if (rh > 0 && rh < r.h) {
                        g.fill(r.x + 1, r.y + rh, r.x + r.w - 1, r.y + rh + 1, 0x40FFFFFF);
                    }
                }
            }
            case ITEM -> {
                if (skin != null) SkinPainter.inset(g, r.x, r.y, r.w, r.h, color, border);
                else box(g, r, color, border);
                ItemStack stack = stack(e);
                if (stack.isEmpty()) {
                    // Only the editor marks it: for a player an empty row or unknown item is just an empty slot
                    if (state == null) placeholder(g, r);
                } else if (alpha >= 0.5f) { // Item rendering has no opacity, so it pops in halfway
                    float s = Math.min(r.w, r.h) / 16f;
                    var pose = g.pose();
                    pose.pushMatrix();
                    pose.translate(r.x + (r.w - 16 * s) / 2, r.y + (r.h - 16 * s) / 2);
                    pose.scale(s, s);
                    g.item(stack, 0, 0);
                    if (e.count != null) g.itemDecorations(font, stack, 0, 0, e.count);
                    pose.popMatrix();
                }
            }
            case BUTTON -> {
                if (skin == null) gradientBox(g, e, r, color, border, hovered);
                int textLeft = r.x + 4;
                Identifier icon = icon(e);
                if (icon != null) {
                    int s = Math.max(4, Math.min(r.h - 4, 16));
                    blitImage(g, icon, TextureLoader.size(e.style.icon), new ImageFit(r.x + 3, r.y + (r.h - s) / 2, s, s, 0, 1, 0, 1));
                    textLeft = r.x + 5 + s;
                }
                textBlock(g, font, e, text, textLeft, r.y + (pressed ? 1 : 0), r.right() - 4 - textLeft, r.h, textColor, true, skin);
            }
            case PROGRESS -> {
                if (skin != null) SkinPainter.inset(g, r.x, r.y, r.w, r.h, color, border);
                else box(g, r, color, border);
                long min = InputRules.min(e), max = InputRules.max(e);
                double v = e.value == null || e.value.isNaN() ? min : e.value;
                double t = max > min ? Math.clamp((v - min) / (max - min), 0, 1) : 0;
                int inner = Math.max(0, r.w - 2), filled = (int) Math.round(t * inner);
                if (filled > 0 && r.h > 2) g.fill(r.x + 1, r.y + 1, r.x + 1 + filled, r.bottom() - 1, a(StyleResolver.barColor(e, skin)));
                textBlock(g, font, e, text, r.x + 2, r.y, r.w - 4, r.h, textColor, true, skin);
            }
            case LABEL -> {
                if ((color >>> 24) != 0) g.fill(r.x, r.y, r.right(), r.bottom(), color);
                textBlock(g, font, e, text, r.x, r.y, r.w, r.h, textColor, false, skin);
            }
            case IMAGE -> {
                Identifier tex = icon(e);
                if (tex != null) {
                    int[] size = TextureLoader.size(e.style.icon);
                    ImageFit fit = size == null ? ImageFit.of(null, 0, 0, r.x, r.y, r.w, r.h)
                            : ImageFit.of(e.style.fit, size[0], size[1], r.x, r.y, r.w, r.h);
                    blitImage(g, tex, size, fit);
                }
                else placeholder(g, r);
                if ((border >>> 24) != 0) g.outline(r.x, r.y, r.w, r.h, border);
            }
            case TOGGLE -> {
                boolean on = state != null && state.toggles.containsKey(e.id) ? state.toggles.get(e.id) : Boolean.TRUE.equals(e.checked);
                int s = Math.min(r.h, 10);
                int by = r.y + (r.h - s) / 2;
                g.fill(r.x, by, r.x + s, by + s, color);
                g.outline(r.x, by, s, s, hovered ? textColor : border);
                if (on) g.fill(r.x + 2, by + 2, r.x + s - 2, by + s - 2, a(0xFF7BE0A3));
                textBlock(g, font, e, text, r.x + s + 4, r.y, r.w - s - 4, r.h, textColor, false, skin);
            }
            case SLIDER -> {
                double min = InputRules.min(e), max = InputRules.max(e);
                double v = state != null ? Double.parseDouble(state.value(e)) : Double.parseDouble(InputRules.startValue(e));
                double t = max > min ? (v - min) / (max - min) : 0;
                int ty = r.y + r.h / 2;
                g.fill(r.x, ty - 1, r.right(), ty + 1, border == 0 ? a(0xFF334254) : border);
                int kx = r.x + (int) Math.round(t * (r.w - 4));
                g.fill(kx, r.y, kx + 4, r.bottom(), hovered ? color : a(color >>> 24 == 0 ? 0xFFEDF4FF : Colors.shade(color | 0xFF000000, 0.35f)));
            }
            case TEXT_INPUT -> {
                boolean focused = state != null && e.id.equals(state.focusedInput);
                boolean invalid = state != null && e.id.equals(state.invalidInput);
                if (skin != null) SkinPainter.inset(g, r.x, r.y, r.w, r.h, color, invalid ? Theme.ERROR : focused ? textColor : border);
                else box(g, r, color, invalid ? Theme.ERROR : focused ? 0xFFFFFFFF : border);
                String value = state != null ? state.value(e) : (e.text == null ? "" : Placeholders.preview(e.text));
                boolean empty = value.isEmpty();
                String shown = empty ? (e.placeholder == null ? "" : e.placeholder) : value;
                // A fixed grey is unreadable on light designs like parchment
                int c = !empty ? textColor : skin != null ? (textColor & 0xFFFFFF) | ((textColor >>> 25) << 24) : a(0xFF6B7C90);
                String clipped = shown;
                while (font.width(clipped) > r.w - 6 && !clipped.isEmpty()) clipped = empty ? clipped.substring(0, clipped.length() - 1) : clipped.substring(1);
                g.text(font, clipped, r.x + 3, r.y + (r.h - 8) / 2, c, false);
                if (state != null && e.id.equals(state.focusedInput) && (System.currentTimeMillis() / 500) % 2 == 0) {
                    int cx = r.x + 3 + (empty ? 0 : font.width(clipped));
                    g.fill(cx, r.y + 3, cx + 1, r.bottom() - 3, skin != null ? textColor : 0xFFFFFFFF);
                }
            }
        }
        if (state != null && e.style != null && Boolean.TRUE.equals(e.style.highlightDirty) && state.hasUnsaved.test(e)) g.outline(r.x, r.y, r.w, r.h, a(StyleResolver.accent(skin)));
        if (Boolean.TRUE.equals(e.disabled)) g.fill(r.x, r.y, r.right(), r.bottom(), 0x880B1017);
    }

    private static Identifier icon(Element e) {
        return e.style == null || e.style.icon == null ? null : TextureLoader.get(e.style.icon);
    }

    private static ItemStack stack(Element e) {
        Identifier key = e.item == null ? null : Identifier.tryParse(e.item);
        return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    private static void gradientBox(GuiGraphicsExtractor g, Element e, Rect r, int color, int border, boolean hovered) {
        String bottom = e.style == null ? null : e.style.color2;
        if (hovered || !Colors.isValid(bottom)) {
            box(g, r, color, border);
            return;
        }
        g.fillGradient(r.x, r.y, r.right(), r.bottom(), color, a(Colors.parse(bottom, color)));
        if ((border >>> 24) != 0) g.outline(r.x, r.y, r.w, r.h, border);
    }

    private static void box(GuiGraphicsExtractor g, Rect r, int color, int border) {
        if ((color >>> 24) != 0) g.fill(r.x, r.y, r.right(), r.bottom(), color);
        if ((border >>> 24) != 0) g.outline(r.x, r.y, r.w, r.h, border);
    }

    private static void placeholder(GuiGraphicsExtractor g, Rect r) {
        g.fill(r.x, r.y, r.right(), r.bottom(), 0x40FFFFFF);
        g.outline(r.x, r.y, r.w, r.h, 0x80FFFFFF);
        Font font = Minecraft.getInstance().font;
        if (r.w >= 8 && r.h >= 9) g.centeredText(font, "?", r.x + r.w / 2, r.y + (r.h - 8) / 2, 0xC0FFFFFF);
    }

    /** Text mit Ausrichtung und Größe; bricht um, wenn das Rechteck mehrere Zeilen erlaubt. */
    private static void textBlock(GuiGraphicsExtractor g, Font font, Element e, String text, int x, int y, int w, int h, int color, boolean centerVertically, Skin skin) {
        if (text.isEmpty() || w <= 0) return;
        int scale = StyleResolver.scale(e);
        String align = StyleResolver.align(e);
        boolean shadow = StyleResolver.shadow(e, skin);
        int innerW = w / scale, innerH = h / scale;
        List<FormattedCharSequence> lines = font.split(Component.literal(text), Math.max(1, innerW));
        int maxLines = Math.max(1, (innerH + 1) / 10);
        if (lines.size() > maxLines) lines = cutLines(font, text, lines, maxLines, innerW);
        int blockH = lines.size() * 10 - 2;
        int top = centerVertically || lines.size() == 1 ? (innerH - blockH) / 2 : 0;
        // Scissor vor der eigenen Verschiebung setzen – er wird mit der aktuellen Pose umgerechnet
        g.enableScissor(x, y, x + w, y + h);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        if (scale != 1) pose.scale(scale, scale);
        for (int i = 0; i < lines.size(); i++) {
            FormattedCharSequence line = lines.get(i);
            int lw = font.width(line);
            int lx = switch (align) {
                case "center" -> (innerW - lw) / 2;
                case "right" -> innerW - lw;
                default -> 0;
            };
            g.text(font, line, lx, top + i * 10, color, shadow);
        }
        pose.popMatrix();
        g.disableScissor();
    }

    /** What doesn't fit ends in an ellipsis, so a cut text doesn't look finished. */
    private static List<FormattedCharSequence> cutLines(Font font, String text, List<FormattedCharSequence> lines, int maxLines, int width) {
        List<FormattedCharSequence> out = new java.util.ArrayList<>(lines.subList(0, maxLines));
        var plain = font.getSplitter().splitLines(text, Math.max(1, width), net.minecraft.network.chat.Style.EMPTY);
        if (plain.size() < maxLines) return out;
        String last = TextFit.ellipsize(plain.get(maxLines - 1).getString(), font::width, width);
        out.set(maxLines - 1, Component.literal(last).getVisualOrderText());
        return out;
    }

    /** Für Editor-Hinweise: Name eines Elementtyps. */
    public static Component typeName(ElementType t) {
        return Tr.c("mygui.element." + t.id());
    }
}
