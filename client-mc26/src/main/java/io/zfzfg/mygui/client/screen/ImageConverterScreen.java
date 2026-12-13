package io.zfzfg.mygui.client.screen;

import io.zfzfg.mygui.client.ui.EditorLook;
import com.mojang.blaze3d.platform.NativeImage;
import io.zfzfg.mygui.client.core.ConverterPreviewFit;
import io.zfzfg.mygui.client.core.ConverterScroll;
import io.zfzfg.mygui.client.core.ImageLibrary;
import io.zfzfg.mygui.client.core.RowScroll;
import io.zfzfg.mygui.client.core.SegmentedButtonLayout;
import io.zfzfg.mygui.client.core.Theme;
import io.zfzfg.mygui.client.core.image.ImageConverter;
import io.zfzfg.mygui.client.core.image.ImageConverter.Mode;
import io.zfzfg.mygui.client.core.image.ImageConverter.Outline;
import io.zfzfg.mygui.client.core.image.ImageConverter.Pixels;
import io.zfzfg.mygui.client.core.image.ImageConverter.Settings;
import io.zfzfg.mygui.client.net.ClientSession;
import io.zfzfg.mygui.client.ui.ColorPopup;
import io.zfzfg.mygui.client.ui.Popup;
import io.zfzfg.mygui.client.ui.Toasts;
import io.zfzfg.mygui.client.ui.Tr;
import io.zfzfg.mygui.client.ui.Ui;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Bild-Konverter im Spiel (Port des Item Texture Studio). Bilder kommen per Drag & Drop aufs Fenster
 * oder aus dem Ordner {@code .minecraft/mygui-images}. Das Ergebnis wird hochgeladen und als Hash zurückgegeben.
 */
public final class ImageConverterScreen extends Screen implements ClientSession.Listener, EditorLook.Styled {
    private static final Identifier RESULT_ID = Identifier.fromNamespaceAndPath("mygui", "converter/result");
    private static final Identifier SOURCE_ID = Identifier.fromNamespaceAndPath("mygui", "converter/source");
    private static final int SOURCE_MAX = 256;
    /** Einstellungen bleiben für das nächste Bild erhalten – wie „Einstellungen auf alle“ im Original. */
    private static Settings lastSettings = new Settings();

    private final Screen parent;
    private final Consumer<String> onDone;
    private final Ui ui = new Ui();
    private final Settings s = lastSettings.copy();
    private Pixels source;
    private String sourceName;
    private int[] result;
    private DynamicTexture resultTex, sourceTex;
    private int resultTexSize = -1;
    private List<Path> library = List.of();
    /** First visible library row; the wheel over the list moves this window. */
    private int libraryScroll;
    // List geometry and visible row count from the last render, for the wheel hit test (like srcX/srcY below).
    private int libX, libY, libW, libH, libRows;
    /** Scroll offset of the settings column; 0 while everything fits. */
    private int settingsScroll;
    /**
     * Content height measured by the last render (wrapping depends on language and
     * column width); starts at the classic-width {@link ConverterScroll#CONTENT_H}.
     */
    private int settingsContentH = ConverterScroll.CONTENT_H;
    // Settings column geometry from the last render, for the wheel hit test.
    private int setX, setW, setBottom;
    private String uploadRequest;
    private Popup popup;
    private boolean draggingCrop;
    private double dragX, dragY, dragCx, dragCy;
    private int srcX, srcY, srcW, srcH;

    public ImageConverterScreen(Screen parent, Consumer<String> onDone) {
        super(Tr.c("mygui.converter.title"));
        this.parent = parent;
        this.onDone = onDone;
    }

    private Path libraryDir() {
        return minecraft.gameDirectory.toPath().resolve("mygui-images");
    }

    @Override
    protected void init() {
        EditorLook.enter(this);
        // A resize re-runs init on this screen: reload the files but keep the
        // scrolled-to window; renderLibrary clamps it to the new window height.
        refreshLibrary(false);
    }

    private void refreshLibrary(boolean resetScroll) {
        Path dir = libraryDir();
        try {
            Files.createDirectories(dir);
            library = new ImageLibrary(dir).files();
        } catch (IOException e) {
            library = List.of();
        }
        // Only the Refresh button returns to the top; a resize keeps the window,
        // clamped to the (possibly shrunk) list with the last known row count.
        // renderLibrary re-clamps with the new row count before drawing.
        libraryScroll = resetScroll ? 0 : RowScroll.clamp(libraryScroll, library.size(), libRows);
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty()) load(files.get(0));
    }

    private void load(Path file) {
        try {
            source = ImageConverter.load(file);
            sourceName = file.getFileName().toString();
            s.cx = s.cy = .5;
            s.zoom = 1;
            updateSourceTexture();
            rerender();
        } catch (IOException | RuntimeException e) {
            Toasts.error(Tr.c("mygui.converter.load_failed", file.getFileName().toString()));
        }
    }

    // ── Texturen für die Vorschau ───────────────────────────────────────────────

    private void rerender() {
        if (source == null) return;
        result = ImageConverter.render(source, s);
        int n = s.size;
        if (resultTex == null || resultTexSize != n) {
            if (resultTex != null) minecraft.getTextureManager().release(RESULT_ID);
            resultTex = new DynamicTexture(() -> "mygui converter result", n, n, false);
            minecraft.getTextureManager().register(RESULT_ID, resultTex);
            resultTexSize = n;
        }
        NativeImage img = resultTex.getPixels();
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) img.setPixel(x, y, result[y * n + x]);
        resultTex.upload();
    }

    private void updateSourceTexture() {
        double scale = Math.min(1, SOURCE_MAX / (double) Math.max(source.w(), source.h()));
        int w = Math.max(1, (int) Math.round(source.w() * scale)), h = Math.max(1, (int) Math.round(source.h() * scale));
        if (sourceTex != null) minecraft.getTextureManager().release(SOURCE_ID);
        sourceTex = new DynamicTexture(() -> "mygui converter source", w, h, false);
        NativeImage img = sourceTex.getPixels();
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                img.setPixel(x, y, source.get(Math.min(source.w() - 1, (int) (x / scale)), Math.min(source.h() - 1, (int) (y / scale))));
        sourceTex.upload();
        minecraft.getTextureManager().register(SOURCE_ID, sourceTex);
    }

    @Override
    public void removed() {
        if (resultTex != null) minecraft.getTextureManager().release(RESULT_ID);
        if (sourceTex != null) minecraft.getTextureManager().release(SOURCE_ID);
        resultTex = sourceTex = null;
        lastSettings = s.copy();
    }

    // ── Hochladen ───────────────────────────────────────────────────────────────

    private void upload() {
        if (result == null || uploadRequest != null) return;
        try {
            byte[] png = ImageConverter.toPng(result, s.size);
            if (png.length > Limits.MAX_TEXTURE_BYTES) {
                Toasts.error(Tr.c("mygui.error.upload_too_large", Limits.MAX_TEXTURE_BYTES / 1024));
                return;
            }
            uploadRequest = ClientSession.upload(Protocol.KIND_TEXTURE, png);
            if (uploadRequest == null) Toasts.error(Tr.c("mygui.error.upload_failed"));
        } catch (IOException e) {
            Toasts.error(Tr.c("mygui.error.upload_failed"));
        }
    }

    @Override
    public void onEnvelope(Envelope env) {
        if (env.id() == null || !env.id().equals(uploadRequest)) {
            if (EditorScreen.active() != null) EditorScreen.active().onEnvelope(env); // Listen-Updates usw. nicht verlieren
            return;
        }
        uploadRequest = null;
        if (Protocol.EDITOR_SAVED.equals(env.type()) && Protocol.KIND_TEXTURE.equals(env.str("kind"))) {
            String hash = env.str("hash");
            minecraft.gui.setScreen(parent);
            onDone.accept(hash);
            Toasts.success(Tr.c("mygui.converter.uploaded"));
        } else if (Protocol.EDITOR_REJECTED.equals(env.type())) {
            Toasts.error(Tr.fromServer(env.str("key"), env.arr("args")));
        }
    }

    // ── Zeichnen ────────────────────────────────────────────────────────────────

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Theme.BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        ui.begin(g, mouseX, mouseY);
        // Kopfzeile
        g.fill(0, 0, width, Theme.TOOLBAR_H, Theme.SURFACE);
        g.fill(0, Theme.TOOLBAR_H - 1, width, Theme.TOOLBAR_H, Theme.LINE);
        ui.text(Tr.c("mygui.converter.title"), 6, 7, Theme.TEXT);
        Component up = Tr.c(uploadRequest != null ? "mygui.converter.uploading" : "mygui.converter.upload");
        int uw = font.width(up) + 14;
        ui.button(width - uw - 4, 4, uw, 14, up, Ui.Kind.PRIMARY, result != null && uploadRequest == null, Tr.c("mygui.converter.upload.tip"), this::upload);
        Component cancel = Tr.c("mygui.converter.cancel");
        int cw = font.width(cancel) + 12;
        ui.button(width - uw - cw - 8, 4, cw, 14, cancel, Ui.Kind.GHOST, true, null, this::onClose);

        int top = Theme.TOOLBAR_H + 6;
        // Below the classic width both side columns shrink equally (ConverterPreviewFit.columns),
        // so the centre keeps room for usable previews at scaled widths 320 and 341.
        var columns = ConverterPreviewFit.columns(width);
        renderLibrary(g, 6, top, columns.leftW() - 6, height - top - 6);
        renderSettings(g, width - columns.rightW(), top, columns.rightW() - 6);
        renderPreviews(g, columns.leftW() + 6, top, columns.centerW(), height - top - 6);

        if (popup != null) {
            ui.overlay();
            popup.render(ui);
        }
        ui.end();
        Toasts.render(g);
    }

    private void renderLibrary(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        // Ablagefläche
        int dropH = 44;
        boolean hov = ui.hover(x, y, w, dropH);
        g.fill(x, y, x + w, y + dropH, hov ? Theme.DROP_HOVER : Theme.SURFACE_SUNKEN);
        dashed(g, x, y, w, dropH, hov ? Theme.ACCENT : Theme.LINE_STRONG);
        ui.wrapped(Tr.c("mygui.converter.drop"), x + 6, y + 6, w - 12, Theme.TEXT_MUTED);
        y += dropH + 8;

        ui.text(Tr.c("mygui.converter.library"), x, y, Theme.TEXT_MUTED);
        ui.button(x + w - 30, y - 2, 14, 12, Component.literal("⟳"), Ui.Kind.GHOST, true, Tr.c("mygui.converter.refresh"), () -> refreshLibrary(true));
        ui.button(x + w - 14, y - 2, 14, 12, Component.literal("📁"), Ui.Kind.GHOST, true, Tr.c("mygui.converter.open_folder"), this::openFolder);
        y += 12;
        int listH = h - (dropH + 8 + 12);
        libX = x;
        libY = y;
        libW = w;
        libH = listH;
        int rows = Math.max(1, listH / 13);
        libRows = rows;
        if (library.isEmpty()) {
            ui.wrapped(Tr.c("mygui.converter.library.empty"), x, y, w, Theme.TEXT_DISABLED);
            return;
        }
        // A taller window or a shorter list must not leave the window past the last row.
        libraryScroll = RowScroll.clamp(libraryScroll, library.size(), rows);
        for (int i = 0; i < rows && libraryScroll + i < library.size(); i++) {
            Path p = library.get(libraryScroll + i);
            int ry = y + i * 13;
            String name = p.getFileName().toString();
            boolean sel = name.equals(sourceName);
            boolean rh = ui.hover(x, ry, w, 13);
            if (sel) g.fill(x, ry, x + w, ry + 13, Theme.ACCENT_BG);
            else if (rh) g.fill(x, ry, x + w, ry + 13, Theme.SURFACE_RAISED);
            ui.text(ui.clip(name, w - 6), x + 3, ry + 3, Theme.TEXT);
            ui.region(x, ry, w, 13, e -> load(p));
        }
        int maxFirst = RowScroll.maxFirst(library.size(), rows);
        if (maxFirst > 0 && listH > 0) {
            int barH = Math.max(8, listH * rows / library.size());
            int barY = y + Math.max(0, listH - barH) * libraryScroll / maxFirst;
            g.fill(x + w - 3, barY, x + w - 1, Math.min(y + listH, barY + barH), Theme.LINE_STRONG);
        }
    }

    private void dashed(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 6) {
            g.fill(x + i, y, x + Math.min(w, i + 3), y + 1, color);
            g.fill(x + i, y + h - 1, x + Math.min(w, i + 3), y + h, color);
        }
        for (int i = 0; i < h; i += 6) {
            g.fill(x, y + i, x + 1, y + Math.min(h, i + 3), color);
            g.fill(x + w - 1, y + i, x + w, y + Math.min(h, i + 3), color);
        }
    }

    private void renderPreviews(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (source == null) {
            ui.wrapped(Tr.c("mygui.converter.empty"), x + 10, y + h / 3, w - 20, Theme.TEXT_MUTED);
            return;
        }
        // Two result previews side by side. Small outputs are enlarged by a whole number;
        // a large one shrinks fractionally on a narrow column (ConverterPreviewFit), so
        // neither preview covers the library or the settings.
        int n = s.size;
        var fit = ConverterPreviewFit.of(w, h, n);
        int size = fit.size();
        int bx = x + (w - fit.totalWidth()) / 2;
        ui.checker(bx, y, size, size, fit.checker());
        blitResult(g, bx, y, n, fit);
        g.outline(bx - 1, y - 1, size + 2, size + 2, Theme.LINE);
        int dx = bx + size + ConverterPreviewFit.GAP;
        g.fill(dx, y, dx + size, y + size, 0xFF39322D);
        blitResult(g, dx, y, n, fit);
        g.outline(dx - 1, y - 1, size + 2, size + 2, Theme.LINE);
        ui.text(ui.clip(Tr.s("mygui.converter.preview.alpha", n, n), size), bx, y + size + 3, Theme.TEXT_MUTED);
        ui.text(ui.clip(Tr.s("mygui.converter.preview.dark"), size), dx, y + size + 3, Theme.TEXT_MUTED);

        // Original mit Ausschnitt
        int sy = y + size + 18;
        int availH = y + h - sy - 14;
        if (availH < 30 || sourceTex == null) return;
        // Clipped to the centre column like the preview labels, so a long file name
        // ends with an ellipsis instead of running into the settings column.
        ui.text(ui.clip(Tr.c("mygui.converter.source", sourceName, source.w(), source.h()).getString(), w), x, sy, Theme.TEXT_MUTED);
        sy += 11;
        double sc = Math.min((w - 4) / (double) source.w(), availH / (double) source.h());
        srcW = Math.max(1, (int) (source.w() * sc));
        srcH = Math.max(1, (int) (source.h() * sc));
        srcX = x + (w - srcW) / 2;
        srcY = sy;
        g.fill(srcX, srcY, srcX + srcW, srcY + srcH, 0xFF0B1017);
        g.blit(SOURCE_ID, srcX, srcY, srcX + srcW, srcY + srcH, 0, 1, 0, 1);
        if (s.mode == Mode.CROP) {
            ImageConverter.Crop c = ImageConverter.cropRect(source, s);
            int cx = srcX + (int) (c.x() * sc), cy = srcY + (int) (c.y() * sc), cs = (int) (c.s() * sc);
            g.fill(srcX, srcY, srcX + srcW, cy, 0x99000000);
            g.fill(srcX, cy + cs, srcX + srcW, srcY + srcH, 0x99000000);
            g.fill(srcX, cy, cx, cy + cs, 0x99000000);
            g.fill(cx + cs, cy, srcX + srcW, cy + cs, 0x99000000);
            g.outline(cx, cy, cs, cs, Theme.ACCENT);
            for (int k = 1; k < 3; k++) {
                g.fill(cx + cs * k / 3, cy, cx + cs * k / 3 + 1, cy + cs, 0x55FFFFFF);
                g.fill(cx, cy + cs * k / 3, cx + cs, cy + cs * k / 3 + 1, 0x55FFFFFF);
            }
            ui.text(ui.clip(Tr.s("mygui.converter.crop_hint"), w), x, srcY + srcH + 3, Theme.TEXT_DISABLED);
        }
    }

    // Whole-number enlargements draw straight into the display rectangle, as before;
    // only a fractionally shrunk preview goes through the pose scale, like the
    // start cards in the editor.
    private void blitResult(GuiGraphicsExtractor g, int x, int y, int n, ConverterPreviewFit.Fit fit) {
        if (fit.scale() >= 1) {
            g.blit(RESULT_ID, x, y, x + fit.size(), y + fit.size(), 0, 1, 0, 1);
            return;
        }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(fit.scale(), fit.scale());
        g.blit(RESULT_ID, 0, 0, n, n, 0, 1, 0, 1);
        pose.popMatrix();
    }

    private int row(int x, int y, int w, Component label, List<Component> options, int selected, Consumer<Integer> pick) {
        // Clipped to the column so a long label stays on screen in a narrowed settings column.
        ui.text(ui.clip(label.getString(), w), x, y, Theme.TEXT_MUTED);
        // Labels that do not fit the equal split get label-sized buttons that wrap
        // to a second line instead of clipping (SegmentedButtonLayout, as in the
        // editor inspector). A button line cut by the scrolling area still shows
        // its label, but its buttons take no clicks; a fully visible wrapped line
        // can be clicked like a single row could before.
        int[] labelWidths = options.stream().mapToInt(c -> font.width(c.getString())).toArray();
        SegmentedButtonLayout.Place[] places = SegmentedButtonLayout.place(w, labelWidths);
        int buttonsY = y + 10;
        for (int i = 0; i < options.size(); i++) {
            SegmentedButtonLayout.Place p = places[i];
            if (!ConverterScroll.fullyVisible(buttonsY + p.y(), 13, height, settingsContentH)) continue;
            int idx = i;
            ui.button(x + p.x(), buttonsY + p.y(), p.width(), 13, options.get(i), i == selected ? Ui.Kind.SELECTED : Ui.Kind.NORMAL, source != null, null, () -> {
                pick.accept(idx);
                rerender();
            });
        }
        // One line advances exactly as before (buttons plus 4px); each wrapped
        // line adds one SegmentedButtonLayout row step.
        return buttonsY + SegmentedButtonLayout.height(SegmentedButtonLayout.rows(places)) - 1;
    }

    private int stepper(int x, int y, int w, Component label, String value, boolean enabled, Runnable minus, Runnable plus) {
        ui.text(ui.clip(label.getString(), w), x, y + 3, enabled ? Theme.TEXT_MUTED : Theme.TEXT_DISABLED);
        ui.text(value, x + w - 46 + (30 - font.width(value)) / 2, y + 3, enabled ? Theme.TEXT : Theme.TEXT_DISABLED);
        // As in row(): a partly visible stepper shows its value, but the buttons stay inert.
        if (ConverterScroll.fullyVisible(y, 13, height, settingsContentH)) {
            ui.button(x + w - 62, y, 14, 13, Component.literal("−"), Ui.Kind.NORMAL, enabled && source != null, null, () -> { minus.run(); rerender(); });
            ui.button(x + w - 14, y, 14, 13, Component.literal("+"), Ui.Kind.NORMAL, enabled && source != null, null, () -> { plus.run(); rerender(); });
        }
        return y + 17;
    }

    private void renderSettings(GuiGraphicsExtractor g, int x, int y, int w) {
        // When the measured content does not fit, the rows scroll as one area
        // (ConverterScroll); a resize pulls the offset back to what still fits.
        // When everything fits the scroll stays 0, the scissor covers the whole
        // column and every row sits at its classic spot.
        settingsScroll = ConverterScroll.clamp(settingsScroll, height, settingsContentH);
        setX = x;
        setW = w;
        setBottom = ConverterScroll.viewBottom(height, settingsContentH);
        g.enableScissor(x, ConverterScroll.VIEW_TOP, x + w, setBottom);
        y -= settingsScroll;
        List<Component> sizes = new ArrayList<>();
        int sel = 0;
        for (int i = 0; i < ImageConverter.SIZES.length; i++) {
            sizes.add(Component.literal(String.valueOf(ImageConverter.SIZES[i])));
            if (ImageConverter.SIZES[i] == s.size) sel = i;
        }
        y = row(x, y, w, Tr.c("mygui.converter.size"), sizes, sel, i -> s.size = ImageConverter.SIZES[i]);
        int modeTop = y;
        y = row(x, y, w, Tr.c("mygui.converter.mode"), List.of(Tr.c("mygui.converter.mode.contain"), Tr.c("mygui.converter.mode.crop"), Tr.c("mygui.converter.mode.stretch")),
                s.mode.ordinal(), i -> s.mode = Mode.values()[i]);
        if (ConverterScroll.fullyVisible(modeTop, y - modeTop - 4, height, settingsContentH) && ui.hover(x, modeTop + 10, w, y - modeTop - 14)) ui.tooltip(Tr.c("mygui.converter.mode.tip"));
        y = stepper(x, y, w, Tr.c("mygui.converter.zoom"), String.format(Locale.ROOT, "%.2f×", s.zoom), s.mode == Mode.CROP,
                () -> s.zoom = Math.max(1, s.zoom - .25), () -> s.zoom = Math.min(8, s.zoom + .25));
        y = stepper(x, y, w, Tr.c("mygui.converter.padding"), s.padding + " %", true,
                () -> s.padding = Math.max(0, s.padding - 2), () -> s.padding = Math.min(30, s.padding + 2));
        int samplingTop = y;
        y = row(x, y, w, Tr.c("mygui.converter.sampling"), List.of(Tr.c("mygui.converter.sampling.smooth"), Tr.c("mygui.converter.sampling.nearest")),
                s.smooth ? 0 : 1, i -> s.smooth = i == 0);
        if (ConverterScroll.fullyVisible(samplingTop, y - samplingTop - 4, height, settingsContentH) && ui.hover(x, samplingTop + 10, w, y - samplingTop - 14)) ui.tooltip(Tr.c("mygui.converter.sampling.tip"));
        List<Component> levels = new ArrayList<>();
        int lsel = 0;
        for (int i = 0; i < ImageConverter.COLOR_LEVELS.length; i++) {
            int l = ImageConverter.COLOR_LEVELS[i];
            levels.add(l == 0 ? Tr.c("mygui.converter.none") : Component.literal(String.valueOf(l)));
            if (l == s.colors) lsel = i;
        }
        y = row(x, y, w, Tr.c("mygui.converter.colors"), levels, lsel, i -> s.colors = ImageConverter.COLOR_LEVELS[i]);
        y = row(x, y, w, Tr.c("mygui.converter.outline"), List.of(Tr.c("mygui.converter.none"), Tr.c("mygui.converter.outline.dark"), Tr.c("mygui.converter.outline.black")),
                s.outline.ordinal(), i -> s.outline = Outline.values()[i]);

        ui.separator(x, y, w);
        y += 5;
        // A partly visible key row shows its box and colour, but takes no clicks.
        if (ConverterScroll.fullyVisible(y, 11, height, settingsContentH)) {
            ui.checkbox(x, y, w, Tr.c("mygui.converter.key"), s.key, () -> {
                s.key = !s.key;
                rerender();
            });
        } else {
            ui.checkboxLocked(x, y, w, Tr.c("mygui.converter.key"), s.key);
        }
        y += 14;
        int key = 0xFF000000 | s.keyColor;
        ui.swatch(x, y, 14, 13, key);
        if (ConverterScroll.fullyVisible(y, 13, height, settingsContentH)) {
            int sy = y;
            ui.region(x, y, 14, 13, e -> popup = new ColorPopup(x - 40, sy + 15, width, height, List.of("style.color"), "style.color", key,
                    (p, c) -> {
                        if (c != null) {
                            s.keyColor = c & 0xFFFFFF;
                            s.key = true;
                            rerender();
                        }
                    }, () -> popup = null));
            ui.button(x + 18, y, w - 18, 13, Tr.c("mygui.converter.key.pick"), Ui.Kind.NORMAL, source != null, null, () -> {
                s.keyColor = ImageConverter.topLeftColor(source);
                s.key = true;
                rerender();
            });
        }
        y += 17;
        y = stepper(x, y, w, Tr.c("mygui.converter.tolerance"), String.valueOf(s.tolerance), s.key,
                () -> s.tolerance = Math.max(0, s.tolerance - 5), () -> s.tolerance = Math.min(180, s.tolerance + 5));
        // The stepper returned 17px (13px row plus 4px gap); undo the scroll shift
        // to measure the content height the next frame clamps and scrolls by.
        settingsContentH = y + settingsScroll - 4 - ConverterScroll.VIEW_TOP;
        ui.wrapped(Tr.c("mygui.converter.honest"), x, y + 2, w, Theme.TEXT_DISABLED);
        g.disableScissor();
        settingsScrollBar(g, x, w);
    }

    /** Thumb of the scrolling settings, only while the rows do not all fit. */
    private void settingsScrollBar(GuiGraphicsExtractor g, int x, int w) {
        int max = ConverterScroll.maxScroll(height, settingsContentH);
        if (max == 0) return;
        int viewH = ConverterScroll.viewHeight(height, settingsContentH);
        int barH = Math.max(8, viewH * viewH / Math.max(1, settingsContentH));
        int barY = ConverterScroll.VIEW_TOP + Math.max(0, viewH - barH) * settingsScroll / max;
        g.fill(x + w + 1, barY, x + w + 3, Math.min(setBottom, barY + barH), Theme.LINE_STRONG);
    }

    private void openFolder() {
        Path dir = libraryDir();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String[] cmd = os.contains("win") ? new String[]{"explorer", dir.toString()}
                : os.contains("mac") ? new String[]{"open", dir.toString()}
                : new String[]{"xdg-open", dir.toString()};
        try {
            new ProcessBuilder(cmd).start();
        } catch (IOException e) {
            Toasts.info(Component.literal(dir.toString()));
        }
    }

    // ── Eingabe ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (popup != null) {
            if (!ui.click(event)) popup = null;
            return true;
        }
        if (ui.click(event)) return true;
        if (source != null && s.mode == Mode.CROP && event.x() >= srcX && event.y() >= srcY && event.x() < srcX + srcW && event.y() < srcY + srcH) {
            draggingCrop = true;
            ImageConverter.Crop c = ImageConverter.cropRect(source, s);
            s.cx = (c.x() + c.s() / 2) / source.w();
            s.cy = (c.y() + c.s() / 2) / source.h();
            dragX = event.x();
            dragY = event.y();
            dragCx = s.cx;
            dragCy = s.cy;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingCrop && source != null) {
            double half = ImageConverter.cropRect(source, s).s() / 2;
            s.cx = Math.max(half / source.w(), Math.min(1 - half / source.w(), dragCx + (event.x() - dragX) / srcW));
            s.cy = Math.max(half / source.h(), Math.min(1 - half / source.h(), dragCy + (event.y() - dragY) / srcH));
            rerender();
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingCrop = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return popup.scrolled(scrollY);
        if (source != null && s.mode == Mode.CROP && x >= srcX && y >= srcY && x < srcX + srcW && y < srcY + srcH) {
            s.zoom = Math.max(1, Math.min(8, s.zoom + scrollY * .25));
            rerender();
            return true;
        }
        if (x >= setX && x < setX + setW && y >= ConverterScroll.VIEW_TOP && y < setBottom) {
            settingsScroll = ConverterScroll.scrollBy(settingsScroll, height, -(int) Math.round(scrollY * 18), settingsContentH);
            return true;
        }
        if (x >= libX && y >= libY && x < libX + libW && y < libY + libH) {
            // Three rows a notch; RowScroll stops at the first and last row.
            libraryScroll = RowScroll.scroll(libraryScroll, library.size(), libRows, -(int) Math.signum(scrollY) * 3);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (popup != null && event.isEscape()) {
            popup = null;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
