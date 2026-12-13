package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.client.core.image.ImageConverter;
import io.zfzfg.mygui.client.core.image.ImageConverter.Pixels;
import io.zfzfg.mygui.client.core.image.ImageConverter.Settings;
import io.zfzfg.mygui.common.PreviewView;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

class ClientCoreTest {

    private static double luminance(int argb) {
        double[] c = {(argb >> 16 & 255) / 255.0, (argb >> 8 & 255) / 255.0, (argb & 255) / 255.0};
        for (int i = 0; i < 3; i++) c[i] = c[i] <= 0.03928 ? c[i] / 12.92 : Math.pow((c[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    @Test
    void presetTextIsReadable() {
        for (ThemePalette p : ThemePalette.PRESETS) {
            for (int fg : new int[]{p.text(), p.textMuted(), p.textDisabled(), p.error(), p.warning(), p.accent()})
                assertTrue(contrast(fg, p.surface()) >= 4.5, p.id() + " " + Integer.toHexString(fg));
            for (int bg : new int[]{p.surfaceRaised(), p.accentBg(), p.accentBgHover(), p.buttonHover(), p.errorBg(), p.dangerHover()})
                assertTrue(contrast(p.text(), bg) >= 4.5, p.id() + " on " + Integer.toHexString(bg));
            assertTrue(contrast(p.accent(), p.canvasBg()) >= 3, p.id() + " selection");
        }
    }

    @Test
    void editorSettingsRoundTrip() {
        EditorSettings s = new EditorSettings();
        s.scale = 3;
        s.preset = "birch";
        s.canvasColor = 0xFF102030;
        s.wideSidebars = true;
        s.gridStrength = EditorSettings.GRID_WEAK;
        s.showGrid = false;
        s.gridSize = 8;
        assertEquals(s.toJson(), EditorSettings.parse(s.toJson().toString()).toJson());
    }

    @Test
    void editorSettingsFallBackOnBadValues() {
        assertEquals(new EditorSettings().toJson(), EditorSettings.parse("not json {").toJson());
        EditorSettings r = EditorSettings.parse("{\"scale\":99,\"preset\":\"x\",\"canvasColor\":\"red\",\"gridStrength\":-4,\"gridSize\":3,\"showGrid\":\"no\"}");
        assertEquals(EditorSettings.MAX_SCALE, r.scale);
        assertEquals("midnight", r.preset);
        assertNull(r.canvasColor);
        assertNull(r.guiSkin);
        EditorSettings oak = EditorSettings.parse("{\"guiSkin\":\"oak\"}");
        assertEquals("oak", oak.guiSkin);
        assertNull(EditorSettings.parse("{\"guiSkin\":\"nope\"}").guiSkin);
        assertEquals(EditorSettings.GRID_WEAK, r.gridStrength);
        assertEquals(4, r.gridSize);
        assertTrue(r.showGrid);
    }

    @Test
    void editorSettingsFallBackOnFractionalOrOverflowingNumbers() {
        EditorSettings defaults = new EditorSettings();
        EditorSettings fractional = EditorSettings.parse("{\"scale\":2.9,\"gridStrength\":2.9,\"gridSize\":2.9}");
        assertEquals(defaults.scale, fractional.scale);
        assertEquals(defaults.gridStrength, fractional.gridStrength);
        assertEquals(defaults.gridSize, fractional.gridSize);
        assertEquals(defaults.scale, EditorSettings.parse("{\"scale\":-0.9}").scale);
        assertEquals(defaults.gridStrength, EditorSettings.parse("{\"gridStrength\":0.9}").gridStrength);
        assertEquals(defaults.gridSize, EditorSettings.parse("{\"gridSize\":8.9}").gridSize);
        assertEquals(defaults.scale, EditorSettings.parse("{\"scale\":9999999999}").scale);
        assertEquals(defaults.gridStrength, EditorSettings.parse("{\"gridStrength\":9999999999}").gridStrength);
        assertEquals(defaults.gridSize, EditorSettings.parse("{\"gridSize\":9999999999}").gridSize);
        // Integral values keep loading and clamping as before, including 2.0.
        EditorSettings integral = EditorSettings.parse("{\"scale\":2.0,\"gridStrength\":2,\"gridSize\":8}");
        assertEquals(2, integral.scale);
        assertEquals(2, integral.gridStrength);
        assertEquals(8, integral.gridSize);
        EditorSettings clamped = EditorSettings.parse("{\"scale\":99,\"gridStrength\":99}");
        assertEquals(EditorSettings.MAX_SCALE, clamped.scale);
        assertEquals(EditorSettings.GRID_STRONG, clamped.gridStrength);
    }

    @Test
    void globalDesignFollowsTheServerWhenAPersonalChoiceExists() {
        assertFalse(GuiSkinChoice.applyGlobal("personal", "oak"));
        assertFalse(GuiSkinChoice.applyGlobal("file", null));
        assertFalse(GuiSkinChoice.applyGlobal("file", "nope"));
        assertFalse(GuiSkinChoice.applyGlobal("preview", "oak"));
        assertTrue(GuiSkinChoice.applyGlobal("file", "oak"));
        assertTrue(GuiSkinChoice.applyGlobal("server", Skins.FLAT));
    }

    @Test
    void themeUsesSettingsAndResets() {
        EditorSettings s = new EditorSettings();
        s.preset = "birch";
        s.canvasColor = 0xFF102030;
        s.wideSidebars = true;
        Theme.apply(s);
        assertEquals(ThemePalette.BIRCH.surface(), Theme.SURFACE);
        assertEquals(0xFF102030, Theme.CANVAS_BG);
        assertEquals(140, Theme.LEFT_W);
        Theme.reset();
        assertEquals(ThemePalette.MIDNIGHT.surface(), Theme.SURFACE);
        assertEquals(112, Theme.LEFT_W);
    }

    static EditorState state() {
        GuiDefinition g = new GuiDefinition();
        g.id = "test";
        g.size = new GuiDefinition.Size(100, 80);
        return new EditorState(g);
    }

    @Test
    void addUndoRedo() {
        EditorState s = state();
        s.checkpoint();
        Element e = s.add(ElementType.BUTTON, 50, 40, "Hi");
        assertEquals("button_1", e.id);
        assertTrue(s.isDirty());
        s.checkpoint();
        s.moveSelected(5, 0);
        assertEquals(25, s.gui().elements.get(0).rect.x);
        s.undo();
        assertEquals(20, s.gui().elements.get(0).rect.x);
        s.undo();
        assertTrue(s.gui().elements.isEmpty());
        assertTrue(s.selection().isEmpty());
        s.redo();
        s.redo();
        assertEquals(25, s.gui().elements.get(0).rect.x);
    }

    @Test
    void elementsStayInsideGui() {
        EditorState s = state();
        s.add(ElementType.BUTTON, 0, 0, "x");
        s.moveSelected(-500, 999);
        Rect r = s.gui().elements.get(0).rect;
        assertEquals(0, r.x);
        assertEquals(80 - r.h, r.y);
        s.resizeGui(40, 30);
        assertTrue(r.right() <= 40 && r.bottom() <= 30);
        assertTrue(GuiValidator.isValid(s.gui()));
    }

    @Test
    void copyPasteCreatesNewIdsWithOffset() {
        EditorState s = state();
        s.add(ElementType.LABEL, 30, 30, "a");
        s.copy();
        s.paste();
        assertEquals(2, s.gui().elements.size());
        Element copy = s.gui().elements.get(1);
        assertEquals("label_2", copy.id);
        assertEquals(s.gui().elements.get(0).rect.x + EditorState.PASTE_OFFSET, copy.rect.x);
        assertEquals(List.of("label_2"), List.copyOf(s.selection()));
    }

    @Test
    void reorderAndHitTest() {
        EditorState s = state();
        s.add(ElementType.PANEL, 50, 40, null);
        s.add(ElementType.BUTTON, 50, 40, "b");
        assertEquals("button_1", s.elementAt(50, 40).id);
        s.reorderSelected(-1);
        assertEquals("panel_1", s.elementAt(50, 40).id);
    }

    @Test
    void renameRejectsDuplicatesAndInvalid() {
        EditorState s = state();
        Element a = s.add(ElementType.BUTTON, 20, 20, "a");
        s.add(ElementType.BUTTON, 60, 60, "b");
        assertFalse(s.rename(a, "button_2"));
        assertFalse(s.rename(a, "Bad Id"));
        assertTrue(s.rename(a, "buy"));
        assertTrue(s.selection().isEmpty() || !s.selection().contains("button_1"));
    }

    @Test
    void validationIssuesAreAttachedToElements() {
        EditorState s = state();
        Element e = s.add(ElementType.BUTTON, 50, 40, "x");
        e.style.color = "nope";
        s.revalidate();
        assertEquals("mygui.validation.color", s.issuesOf(e.id).get(0).key());
        assertEquals(1, s.issueCount());
    }

    @Test
    void snappingPrefersGuidesThenGrid() {
        Rect moving = new Rect(52, 13, 20, 10);
        Snapping.Result r = Snapping.snap(moving, List.of(new Rect(50, 50, 30, 10)), 200, 100, 4);
        assertEquals(50, r.x()); // linke Kante an linker Kante
        assertEquals(12, r.y()); // kein Ziel in der Nähe → Raster
        assertEquals(1, r.guides().size());
        assertEquals(17, Snapping.toGrid(17, 1));
    }

    @Test
    void templatesAreValid() {
        for (String t : Templates.IDS) {
            GuiDefinition g = Templates.create(t, "t_" + t, key -> key.substring(key.lastIndexOf('.') + 1));
            assertTrue(GuiValidator.isValid(g), t + ": " + GuiValidator.validate(g, null, null));
        }
    }

    static Pixels solid(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return new Pixels(w, h, px);
    }

    @Test
    void converterContainKeepsAspectAndPadding() {
        Settings s = new Settings();
        s.size = 16;
        s.padding = 0;
        s.colors = 0;
        int[] out = ImageConverter.render(solid(64, 32, 0xFFFF0000), s); // 2:1 → 16×8 mittig
        assertEquals(256, out.length);
        assertEquals(0, out[0]); // oben links leer
        assertEquals(0xFFFF0000, out[8 * 16 + 8]);
        assertEquals(0, out[3 * 16 + 8]);
        assertEquals(0xFFFF0000, out[4 * 16 + 8]);
    }

    @Test
    void converterColorKeyQuantizeAndOutline() {
        Pixels src = solid(32, 32, 0xFFFFFFFF);
        for (int y = 8; y < 24; y++) for (int x = 8; x < 24; x++) src.argb()[y * 32 + x] = 0xFF123456;
        Settings s = new Settings();
        s.size = 16;
        s.padding = 0;
        s.key = true;
        s.keyColor = 0xFFFFFF;
        s.colors = 3; // Stufen 0, 128, 255 (gerundet)
        s.outline = ImageConverter.Outline.BLACK;
        s.smooth = false;
        int[] out = ImageConverter.render(src, s);
        assertEquals(0, out[0]); // weiß entfernt
        int c = out[8 * 16 + 8];
        assertEquals(0xFF, c >>> 24);
        assertTrue(((c >> 16) & 255) == 0 || ((c >> 16) & 255) == 128 || ((c >> 16) & 255) == 255);
        assertEquals(0xFF000000, out[3 * 16 + 8]); // Kontur direkt über dem Motiv (Motiv beginnt bei y=4)
    }

    @Test
    void converterCropAndPng(@TempDir Path dir) throws Exception {
        Settings s = new Settings();
        s.mode = ImageConverter.Mode.CROP;
        s.zoom = 2;
        s.cx = 0;
        Pixels src = solid(100, 50, 0xFF00FF00);
        ImageConverter.Crop c = ImageConverter.cropRect(src, s);
        assertEquals(0, c.x());
        assertEquals(25, c.s());
        byte[] png = ImageConverter.toPng(ImageConverter.render(src, s), s.size);
        assertTrue(png.length > 8 && png[1] == 'P');

        TextureCache cache = new TextureCache(dir);
        String hash = io.zfzfg.mygui.common.protocol.Chunks.sha256(png);
        assertFalse(cache.write("0".repeat(64), png)); // falscher Hash
        assertTrue(cache.write(hash, png));
        assertArrayEquals(png, cache.read(hash).orElseThrow());
    }

    /** A PNG signature and IHDR only: enough for a reader to report its size, too short to decode. */
    private static Path pngHeader(Path dir, String name, int w, int h) throws IOException {
        byte[] type = "IHDR".getBytes(StandardCharsets.US_ASCII);
        byte[] data = new byte[13];
        data[0] = (byte) (w >>> 24); data[1] = (byte) (w >>> 16); data[2] = (byte) (w >>> 8); data[3] = (byte) w;
        data[4] = (byte) (h >>> 24); data[5] = (byte) (h >>> 16); data[6] = (byte) (h >>> 8); data[7] = (byte) h;
        data[8] = 8; // bit depth
        data[9] = 6; // RGBA; compression, filter and interlace stay 0
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(data);
        long value = crc.getValue();
        var out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});
        out.write(new byte[]{0, 0, 0, 13});
        out.write(type);
        out.write(data);
        out.write((int) (value >>> 24));
        out.write((int) (value >>> 16));
        out.write((int) (value >>> 8));
        out.write((int) value);
        Path file = dir.resolve(name);
        Files.write(file, out.toByteArray());
        return file;
    }

    @Test
    void loadRefusesOversizedPngFromItsHeader(@TempDir Path dir) throws Exception {
        // The 20000x20000 case from the bug report, plus one row over the cap.
        for (int[] size : List.of(new int[]{20000, 20000},
                new int[]{ImageConverter.MAX_SOURCE, ImageConverter.MAX_SOURCE + 1})) {
            Path big = pngHeader(dir, "big-" + size[0] + "x" + size[1] + ".png", size[0], size[1]);
            IOException e = assertThrows(IOException.class, () -> ImageConverter.load(big));
            assertTrue(e.getMessage().contains("too large"), e.getMessage());
            assertTrue(e.getMessage().contains(size[0] + "x" + size[1]), e.getMessage());
        }
    }

    @Test
    void loadPassesHeaderCheckAtThePixelCap(@TempDir Path dir) throws Exception {
        // Exactly at the cap is not refused for size; decoding then fails only because this
        // header-only file has no pixel data.
        Path atCap = pngHeader(dir, "at-cap.png", ImageConverter.MAX_SOURCE, ImageConverter.MAX_SOURCE);
        IOException e = assertThrows(IOException.class, () -> ImageConverter.load(atCap));
        assertFalse(e.getMessage().contains("too large"), e.getMessage());
    }

    @Test
    void loadStillReadsNormalPngJpgGifAndBmp(@TempDir Path dir) throws Exception {
        for (String format : List.of("png", "jpg", "gif", "bmp")) {
            int type = format.equals("jpg") || format.equals("bmp")
                    ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
            BufferedImage img = new BufferedImage(5, 3, type);
            for (int y = 0; y < img.getHeight(); y++)
                for (int x = 0; x < img.getWidth(); x++) img.setRGB(x, y, 0xFF336699);
            Path file = dir.resolve("small." + format);
            assertTrue(ImageIO.write(img, format, file.toFile()), format);
            Pixels p = ImageConverter.load(file);
            assertEquals(5, p.w(), format);
            assertEquals(3, p.h(), format);
            if (!format.equals("jpg")) assertEquals(0xFF336699, p.argb()[0], format);
        }
    }

    @Test
    void guiFitOnlyShrinks() {
        assertEquals(1f, GuiFit.scale(176, 120, 480, 270));
        assertEquals(1f, GuiFit.scale(512, 320, 512, 320));
        assertEquals(270f / 320f, GuiFit.scale(512, 320, 480, 270));
    }

    private static EditorState threeInARow() {
        GuiDefinition g = new GuiDefinition();
        g.id = "t";
        g.size = new GuiDefinition.Size(200, 100);
        g.elements.add(new Element("a", ElementType.PANEL, new Rect(0, 0, 10, 10)));
        g.elements.add(new Element("b", ElementType.PANEL, new Rect(13, 20, 10, 10)));
        g.elements.add(new Element("c", ElementType.PANEL, new Rect(90, 40, 10, 10)));
        return new EditorState(g);
    }

    @Test
    void distributeEvensGapsAndKeepsEnds() {
        EditorState s = threeInARow();
        s.selectAll();
        s.distribute(true);
        assertEquals(0, s.gui().find("a").orElseThrow().rect.x);
        assertEquals(45, s.gui().find("b").orElseThrow().rect.x);
        assertEquals(90, s.gui().find("c").orElseThrow().rect.x);
    }

    @Test
    void singleElementAlignsToGui() {
        EditorState s = threeInARow();
        s.select("a", false);
        s.align(2);
        assertEquals(190, s.gui().find("a").orElseThrow().rect.x);
    }

    @Test
    void pasteStyleKeepsOwnIcon() {
        EditorState s = threeInARow();
        s.gui().find("a").orElseThrow().style.color = "#FF112233";
        s.gui().find("b").orElseThrow().style.icon = "x";
        s.select("a", false);
        s.copyStyle();
        s.select("b", false);
        s.pasteStyle();
        Element b = s.gui().find("b").orElseThrow();
        assertEquals("#FF112233", b.style.color);
        assertEquals("x", b.style.icon);
    }

    @Test
    void reorderAndMoveToIndex() {
        EditorState s = threeInARow();
        s.select("a", false);
        s.reorderToEdge(true);
        assertEquals("a", s.gui().elements.getLast().id);
        s.moveToIndex("a", 0);
        assertEquals("a", s.gui().elements.getFirst().id);
    }

    @Test
    void lockedElementsCannotBePicked() {
        EditorState s = threeInARow();
        s.select("a", false);
        s.toggleLocked("a");
        assertTrue(s.selection().isEmpty());
        assertNull(s.elementAt(1, 1));
        s.selectAll();
        assertFalse(s.selection().contains("a"));
    }

    @Test
    void paletteSearchNeedsAllWords() {
        assertTrue(CommandSearch.matches("", "x"));
        assertTrue(CommandSearch.matches("rech aus", "Rechts ausrichten"));
        assertFalse(CommandSearch.matches("links aus", "Rechts ausrichten"));
    }

    @Test
    void emptyBaselineConfirmsEveryConsoleCommand() {
        EditorState s = threeInARow();
        io.zfzfg.mygui.common.model.Action a = new io.zfzfg.mygui.common.model.Action();
        a.type = io.zfzfg.mygui.common.model.ActionType.RUN_CONSOLE;
        a.command = "op x";
        s.gui().find("a").orElseThrow().action = a;
        assertEquals(List.of("op x"), EditorState.newConsoleCommands(s.gui(), java.util.Set.of()));
        assertTrue(EditorState.newConsoleCommands(s.gui(), EditorState.consoleCommands(s.gui())).isEmpty());
    }

    @Test
    void consolePreviewShowsShortListsUnchanged() {
        var shortList = List.of("op x", "say hi");
        assertEquals(new EditorState.ConsolePreview(shortList, 0), EditorState.previewConsoleCommands(shortList));
        assertEquals(new EditorState.ConsolePreview(List.of(), 0), EditorState.previewConsoleCommands(List.of()));
        String exact = "a".repeat(320);
        assertEquals(new EditorState.ConsolePreview(List.of(exact), 0), EditorState.previewConsoleCommands(List.of(exact)));
    }

    @Test
    void consolePreviewOmitsCommandsPastTheBudgetAndCountsThem() {
        List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) many.add("c" + i + " " + "a".repeat(97));
        var preview = EditorState.previewConsoleCommands(many);
        assertEquals(many.subList(0, 3), preview.shown());
        assertEquals(7, preview.omitted());
        assertTrue(String.join(", ", preview.shown()).length() <= 320);
        // A later command that no longer fits is omitted whole, the shown ones stay intact.
        var partial = EditorState.previewConsoleCommands(List.of("a".repeat(300), "b".repeat(100)));
        assertEquals(new EditorState.ConsolePreview(List.of("a".repeat(300)), 1), partial);
    }

    @Test
    void consolePreviewClipsASingleVeryLongCommandAndCountsTheRest() {
        var preview = EditorState.previewConsoleCommands(List.of("a".repeat(1024), "op x"));
        assertEquals(1, preview.shown().size());
        assertEquals(320, preview.shown().get(0).length());
        assertTrue(preview.shown().get(0).endsWith("…"));
        assertEquals(1, preview.omitted());
    }

    @Test
    void aspectKeepsOppositeCorner() {
        Rect r = Snapping.keepAspect(new Rect(10, 10, 20, 10), 4, 10, 10, 50, 20);
        assertEquals(10, r.x);
        assertEquals(40, r.w);
        assertEquals(20, r.h);
        Rect nw = Snapping.keepAspect(new Rect(10, 10, 20, 10), 0, 0, 10, 30, 20);
        assertEquals(30, nw.right());
        assertEquals(20, nw.bottom());
    }

    @Test
    void recentColorsDedupeAndStayBounded() {
        EditorSettings s = new EditorSettings();
        for (int i = 0; i < 12; i++) s.addRecentColor(0xFF000000 | i);
        s.addRecentColor(0xFF000005);
        assertEquals(EditorSettings.MAX_RECENT_COLORS, s.recentColors.size());
        assertEquals(0xFF000005, s.recentColors.getFirst());
        assertEquals(s.recentColors, EditorSettings.parse(s.toJson().toString()).recentColors);
    }

    @Test
    void groupSelectsTogetherAndPasteMakesANewGroup() {
        EditorState s = threeInARow();
        s.select("a", false);
        s.select("b", true);
        s.groupSelected();
        s.select(null, false);
        s.select("a", false);
        assertEquals(2, s.selection().size());
        assertEquals("a", s.primary().id);
        s.copy();
        s.paste();
        String original = s.gui().find("a").orElseThrow().group;
        assertEquals(2, s.selection().size());
        for (Element e : s.selected()) assertNotEquals(original, e.group);
    }

    @Test
    void imageFitKeepsProportions() {
        ImageFit contain = ImageFit.of("contain", 100, 50, 0, 0, 40, 40);
        assertEquals(40, contain.w());
        assertEquals(20, contain.h());
        assertEquals(10, contain.y());
        ImageFit cover = ImageFit.of("cover", 100, 50, 0, 0, 40, 40);
        assertEquals(40, cover.h());
        assertEquals(0.25f, cover.u0(), 0.001f);
        assertEquals(1f, ImageFit.of(null, 100, 50, 0, 0, 40, 40).u1());
    }

    @Test
    void animSettlesOnTheRealPlace() {
        io.zfzfg.mygui.common.model.Anim anim = new io.zfzfg.mygui.common.model.Anim();
        anim.preset = "slide_up";
        anim.delay = 100;
        assertEquals(0f, AnimFrame.of(anim, 50).alpha());
        assertEquals(12, AnimFrame.of(anim, 50).dy());
        assertEquals(AnimFrame.NONE, AnimFrame.of(anim, 100 + io.zfzfg.mygui.common.model.Anim.DEFAULT_DURATION));
        assertEquals(0.5f, AnimFrame.of(anim, 100 + io.zfzfg.mygui.common.model.Anim.DEFAULT_DURATION / 2).alpha(), 0.01f);
        assertEquals(AnimFrame.NONE, AnimFrame.of(null, 0));
    }

    @Test
    void animNegativeElapsedIsFinished() {
        io.zfzfg.mygui.common.model.Anim anim = new io.zfzfg.mygui.common.model.Anim();
        anim.preset = "slide_up";
        anim.delay = 100;
        assertEquals(AnimFrame.NONE, AnimFrame.of(anim, -1));
        assertEquals(AnimFrame.NONE, AnimFrame.of(anim, -3600000L));
    }

    @Test
    void deletingAScrollAreaFreesItsChildren() {
        EditorState s = threeInARow();
        Element scroll = new Element("sc", ElementType.SCROLL, new Rect(0, 0, 50, 50));
        s.gui().elements.add(scroll);
        Element child = s.gui().find("a").orElseThrow();
        s.setScrollParent(child, "sc");
        child.rect.y = 500;
        s.clamp(child);
        assertEquals(500, child.rect.y);
        assertEquals(500, s.contentBottom() - 10);
        s.select("sc", false);
        s.deleteSelected();
        assertNull(child.parent);
        assertEquals(90, child.rect.y);
    }

    @Test
    void guiPreviewExpandsSampleRowsAndPlaceholders() {
        GuiDefinition g = new GuiDefinition();
        g.title = "Server stats: {online}/{max_players}";
        Element scroll = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 80));
        scroll.list = new Element.ListConfig("top_kills", 10, 14);
        g.elements.add(scroll);

        Element rowLbl = new Element("lbl", ElementType.LABEL, new Rect(2, 2, 80, 10));
        rowLbl.parent = "list";
        rowLbl.text = "#{row.rank} {row.name}: {row.value}";
        g.elements.add(rowLbl);

        GuiDefinition sample = PreviewView.sample(g);
        assertEquals("Server stats: 12/50", sample.title);
        // Scroll container + 3 sample rows = 4 elements
        assertEquals(4, sample.elements.size());
        assertEquals("list", sample.elements.get(0).id);
        Element r0 = sample.find("lbl~0").orElseThrow();
        assertEquals("#1 Notch: 100", r0.text);
        assertEquals(2, r0.rect.y);
        Element r1 = sample.find("lbl~1").orElseThrow();
        assertEquals("#2 Jeb: 85", r1.text);
        assertEquals(2 + 14, r1.rect.y);
    }

    @Test
    void everyDesignHasAPalette() {
        for (String id : io.zfzfg.mygui.common.Skins.IDS) assertEquals(id, Skin.of(id).id());
        assertNull(Skin.of(io.zfzfg.mygui.common.Skins.FLAT));
        assertEquals(new HashSet<>(io.zfzfg.mygui.common.Skins.IDS), Skin.ids());
        assertEquals(io.zfzfg.mygui.common.Skins.IDS.size(), Skin.ids().size());
    }

    @Test
    void menuOffersEveryDesignOnce() {
        assertEquals(Skin.MENU.size(), Skin.MENU_GROUPS.size());
        var shown = new ArrayList<String>();
        for (List<String> group : Skin.MENU) shown.addAll(group);
        assertEquals(io.zfzfg.mygui.common.Skins.IDS.size(), shown.size());
        assertEquals(new HashSet<>(io.zfzfg.mygui.common.Skins.IDS), new HashSet<>(shown));
    }

    @Test
    void designTextStaysReadable() {
        // Oak, stone, prismarine and the vanilla buttons shipped below 4.5. Their shadow does part of
        // the work in game, and retinting them would restyle GUIs that are already saved.
        Set<String> strict = Set.of("blossom", "dusk", "lantern", "honey", "overgrown", "tide", "frost", "ink", "royal");
        for (String id : io.zfzfg.mygui.common.Skins.IDS) {
            Skin skin = Skin.of(id);
            double floor = strict.contains(id) ? 4.5 : 3.5;
            assertTrue(contrast(skin.text(), skin.panel()) >= floor, id + " panel " + contrast(skin.text(), skin.panel()));
            assertTrue(contrast(skin.buttonText(), skin.button()) >= floor, id + " button " + contrast(skin.buttonText(), skin.button()));
            assertTrue(contrast(skin.fieldText(), skin.field()) >= floor, id + " field " + contrast(skin.fieldText(), skin.field()));
            assertNotEquals(skin.accent(), skin.panel(), id);
            assertNotEquals(skin.accent(), skin.button(), id);
        }
    }

    @Test
    void applyingADesignResetsColorsAndFlatRestoresTheOldLook() {
        GuiDefinition gui = new GuiDefinition();
        gui.background.texture = "abc";
        Element b = new Element("b", ElementType.BUTTON, new Rect(0, 0, 40, 20));
        b.style.color = "#FF112233";
        gui.elements.add(b);
        Skin.apply(gui, "oak");
        assertEquals("oak", gui.background.skin);
        assertNull(gui.background.color);
        assertEquals("abc", gui.background.texture);
        assertEquals(Skin.of("oak").button(), StyleResolver.color(b, null, Skin.of(gui)));
        b.style.color = "#FF112233";
        assertEquals(0xFF112233, StyleResolver.color(b, null, Skin.of(gui)));
        Skin.apply(gui, null);
        assertNull(gui.background.skin);
        assertNotNull(gui.background.color);
    }

    @Test
    void templatesKeepTheirDesignColorsAfterACopy() {
        GuiDefinition copy = io.zfzfg.mygui.common.GuiCodec.copy(Templates.create("menu", "m", k -> k));
        assertEquals(Skin.DEFAULT, copy.background.skin);
        assertNull(copy.background.color);
        assertNull(copy.background.border);
    }

    @Test
    void aNewListGetsARowThatStaysOnChange() {
        EditorState doc = new EditorState(new GuiDefinition());
        Element scroll = doc.add(ElementType.SCROLL, 60, 50, "");
        doc.setListSource(scroll, "top_kills");
        doc.setListSource(scroll, "top_deaths");
        assertEquals(2, doc.gui().elements.size());
        Element row = doc.gui().elements.get(1);
        assertEquals(scroll.id, row.parent);
        assertTrue(row.rect.x >= scroll.rect.x && row.rect.bottom() <= scroll.rect.bottom());
        assertTrue(doc.issuesOf(row.id).isEmpty());
    }

    @Test
    void droppingOnAListJoinsItAndParentingMovesInside() {
        EditorState doc = new EditorState(new GuiDefinition());
        doc.gui().size = new GuiDefinition.Size(300, 200);
        Element scroll = doc.add(ElementType.SCROLL, 60, 50, "");
        Element outside = doc.add(ElementType.LABEL, 250, 180, "x");
        assertNull(outside.parent);
        doc.setScrollParent(outside, scroll.id);
        assertTrue(outside.rect.x < scroll.rect.right() && outside.rect.y < scroll.rect.bottom());
        doc.setListSource(scroll, "top_kills");
        assertEquals(scroll.id, doc.add(ElementType.LABEL, 60, 50, "y").parent);
    }

    @Test
    void elementDesignOverridesTheGui() {
        Element e = new Element("e", ElementType.PANEL, new Rect(0, 0, 10, 10));
        assertEquals("oak", Skin.of(Skin.of("oak"), e).id());
        e.style.skin = "end";
        assertEquals("end", Skin.of(Skin.of("oak"), e).id());
        e.style.skin = "flat";
        assertNull(Skin.of(Skin.of("oak"), e));
    }

    @Test
    void menuKeyWriteRemovesTheTempFileWhenTheMoveFails(@TempDir Path dir) throws Exception {
        String serverId = UUID.randomUUID().toString();
        Path target = dir.resolve(serverId + ".json");
        Files.createDirectory(target);
        Path child = target.resolve("keep.txt");
        Files.writeString(child, "keep");

        assertFalse(MenuKeyFile.write(dir, serverId, "name", "", Map.of(), Set.of()));

        assertTrue(Files.isDirectory(target));
        assertEquals("keep", Files.readString(child));
        assertFalse(Files.exists(dir.resolve(serverId + ".json.tmp")));
    }

    @Test
    void textureWriteRemovesTheTempFileWhenTheMoveFails(@TempDir Path dir) throws Exception {
        byte[] data = "png-data".getBytes(StandardCharsets.UTF_8);
        String hash = io.zfzfg.mygui.common.protocol.Chunks.sha256(data);
        Path target = dir.resolve(hash + ".png");
        Files.createDirectory(target);
        Path child = target.resolve("keep.txt");
        Files.writeString(child, "keep");

        assertFalse(new TextureCache(dir).write(hash, data));

        assertTrue(Files.isDirectory(target));
        assertEquals("keep", Files.readString(child));
        assertFalse(Files.exists(dir.resolve(hash + ".png.tmp")));
    }

    @Test
    void aFailedBlockMoveRemovesTheTempFileAndKeepsTheDirectory(@TempDir Path dir) throws Exception {
        // save() picks the first free name, so a blocked target cannot be set up through it. The move
        // it makes after writing the temp file is what must clean up, so that move is tested directly.
        Path target = dir.resolve("block.json");
        Files.createDirectory(target);
        Path child = target.resolve("keep.txt");
        Files.writeString(child, "keep");
        Path tmp = dir.resolve("block.json.tmp");
        Files.writeString(tmp, "content");

        assertThrows(java.io.IOException.class, () -> BlockStore.moveIntoPlace(tmp, target));

        assertTrue(Files.isDirectory(target));
        assertEquals("keep", Files.readString(child));
        assertFalse(Files.exists(tmp), "a failed move must not leave the temp file behind");

        Files.writeString(tmp, "content");
        BlockStore.moveIntoPlace(tmp, dir.resolve("other.json"));
        assertEquals("content", Files.readString(dir.resolve("other.json")));
        assertFalse(Files.exists(tmp));
    }

    @Test
    void textureCleanupRemovesTempLeftovers(@TempDir Path dir) throws Exception {
        TextureCache cache = new TextureCache(dir);
        byte[] data = "png-data".getBytes(StandardCharsets.UTF_8);
        String hash = io.zfzfg.mygui.common.protocol.Chunks.sha256(data);
        assertTrue(cache.write(hash, data));
        Files.writeString(dir.resolve(hash + ".png.tmp"), "leftover");
        Files.writeString(dir.resolve("other.png.tmp"), "leftover");
        Files.writeString(dir.resolve("note.txt"), "keep");

        cache.cleanup();

        assertFalse(Files.exists(dir.resolve(hash + ".png.tmp")));
        assertFalse(Files.exists(dir.resolve("other.png.tmp")));
        assertTrue(cache.has(hash));
        assertTrue(Files.exists(dir.resolve("note.txt")), "cleanup only touches PNGs and their temp files");
    }

    @Test
    void textureCleanupDoesNotLetAnUndeletablePngDirectoryBlockOldEntries(@TempDir Path dir) throws Exception {
        TextureCache cache = new TextureCache(dir);
        Path blocked = dir.resolve("a".repeat(64) + ".png");
        Files.createDirectories(blocked);
        Files.writeString(blocked.resolve("keep.txt"), "keep");
        Files.setLastModifiedTime(blocked, FileTime.from(Instant.now().minus(TextureCache.MAX_AGE).minusSeconds(3600)));
        Path empty = dir.resolve("b".repeat(64) + ".png");
        Files.createDirectory(empty);
        Files.setLastModifiedTime(empty, FileTime.from(Instant.now().minus(TextureCache.MAX_AGE).minusSeconds(1800)));

        List<String> oldHashes = new ArrayList<>();
        for (String content : List.of("old-one", "old-two")) {
            byte[] data = content.getBytes(StandardCharsets.UTF_8);
            String hash = io.zfzfg.mygui.common.protocol.Chunks.sha256(data);
            assertTrue(cache.write(hash, data));
            Files.setLastModifiedTime(dir.resolve(hash + ".png"), FileTime.from(Instant.now().minus(TextureCache.MAX_AGE).minusSeconds(60)));
            oldHashes.add(hash);
        }

        cache.cleanup();

        assertTrue(Files.isDirectory(blocked), "cleanup only deletes regular files");
        assertEquals("keep", Files.readString(blocked.resolve("keep.txt")));
        assertTrue(Files.isDirectory(empty), "cleanup only deletes regular files");
        for (String hash : oldHashes) {
            assertFalse(cache.has(hash), "one undeletable entry must not stop the rest of the cleanup");
            assertFalse(Files.exists(dir.resolve(hash + ".png")));
        }
    }

    @Test
    void patternTilesAreFixedAndOnlyOverlay() {
        for (SkinPattern pattern : SkinPattern.values()) {
            assertArrayEquals(pattern.tile(), pattern.tile());
            assertEquals(SkinPattern.TILE * SkinPattern.TILE, pattern.tile().length);
            boolean ink = false;
            for (int argb : pattern.tile()) {
                assertTrue((argb >>> 24) < 0x80);
                assertTrue(SkinPattern.overlay(argb), pattern + " " + Integer.toHexString(argb));
                if (argb != 0) ink = true;
            }
            assertEquals(pattern != SkinPattern.NONE, ink, pattern.name());
        }
    }
}
