package io.zfzfg.mygui.client.core;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.client.core.image.ImageConverter;
import io.zfzfg.mygui.client.core.image.ImageConverter.Pixels;
import io.zfzfg.mygui.client.core.image.ImageConverter.Settings;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.protocol.Chunks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ClientPiecesTest {
    @Test
    void aCutLineEndsInAnEllipsisInsideTheWidth() {
        assertEquals("abc…", TextFit.ellipsize("abcdef", String::length, 4));
        assertEquals("abcdef…", TextFit.ellipsize("abcdef", String::length, 40));
        assertEquals("ab…", TextFit.ellipsize("ab cd", String::length, 4), "no space before the dots");
        assertEquals("…", TextFit.ellipsize("abcdef", String::length, 0));
    }

    @Test
    void aShortDialogKeepsItsNaturalHeight() {
        assertEquals(56 + 30, DialogFit.height(30, 360));
        assertEquals(30, DialogFit.visibleBodyHeight(30, 360));
    }

    @Test
    void aLongBodyIsCappedSoTheDialogAndItsButtonsStayOnScreen() {
        int h = DialogFit.height(5000, 360);
        assertEquals(360 - 8, h);
        assertEquals(h - 56, DialogFit.visibleBodyHeight(5000, 360));
        // Buttons are drawn 22px above the dialog bottom with height 16, so they end 6px inside it.
        assertTrue(h - 6 <= 360);
    }

    @Test
    void aTinyScreenLeavesNoRoomForTheBodyButStillCapsTheDialog() {
        assertEquals(40 - 8, DialogFit.height(100, 40));
        assertEquals(0, DialogFit.visibleBodyHeight(100, 40));
        assertEquals(56, DialogFit.height(-5, 360));
        assertEquals(0, DialogFit.visibleBodyHeight(-5, 360));
    }

    @Test
    void aShortDialogStaysAtTheClassicWidth() {
        // Labels that fit the classic 108px buttons (102px of text) keep the classic dialog.
        DialogFit.Layout layout = DialogFit.layout(80, 60, 640);
        assertEquals(240, layout.width());
        assertFalse(layout.stacked());
        assertEquals(108, layout.buttonWidth());
        assertEquals(102, layout.textWidth());

        // The longest label that still fits the classic buttons exactly.
        layout = DialogFit.layout(96, 10, 640);
        assertEquals(240, layout.width());
        assertFalse(layout.stacked());
        assertTrue(layout.textWidth() >= 96);

        // Also on a narrow screen, as long as the classic width fits it.
        layout = DialogFit.layout(80, 60, 320);
        assertEquals(240, layout.width());
        assertFalse(layout.stacked());
    }

    @Test
    void aLongLabelWidensTheDialogSoNeitherButtonClips() {
        // German discard confirm is 117px at Minecraft font width; the classic buttons clip at 102px.
        DialogFit.Layout layout = DialogFit.layout(117, 90, 640);
        assertEquals(282, layout.width());
        assertFalse(layout.stacked());
        assertEquals(129, layout.buttonWidth());
        assertTrue(layout.textWidth() >= 117);
        assertTrue(layout.textWidth() >= 90);

        // German save-conflict confirm is 189px, English 154px.
        layout = DialogFit.layout(189, 48, 640);
        assertEquals(426, layout.width());
        assertFalse(layout.stacked());
        assertTrue(layout.textWidth() >= 189);

        layout = DialogFit.layout(154, 36, 480);
        assertEquals(356, layout.width());
        assertFalse(layout.stacked());
        assertTrue(layout.textWidth() >= 154);

        // Exactly as wide as the screen allows still counts as fitting side by side.
        layout = DialogFit.layout(189, 48, 446);
        assertEquals(426, layout.width());
        assertFalse(layout.stacked());
    }

    @Test
    void aLabelThatStillDoesNotFitStacksTheButtons() {
        // At scaled width 320 the widest dialog is 300px, too narrow for the conflict labels side by side.
        DialogFit.Layout layout = DialogFit.layout(189, 48, 320);
        assertEquals(300, layout.width());
        assertTrue(layout.stacked());
        assertEquals(284, layout.buttonWidth());
        assertTrue(layout.textWidth() >= 189);
        assertTrue(layout.textWidth() >= 48);

        layout = DialogFit.layout(154, 36, 320);
        assertEquals(300, layout.width());
        assertTrue(layout.stacked());
        assertTrue(layout.textWidth() >= 154);

        layout = DialogFit.layout(189, 48, 341);
        assertEquals(321, layout.width());
        assertTrue(layout.stacked());
        assertTrue(layout.textWidth() >= 189);

        // One pixel narrower than the exact side-by-side fit already stacks.
        layout = DialogFit.layout(189, 48, 445);
        assertEquals(425, layout.width());
        assertTrue(layout.stacked());

        // The German discard label still fits side by side at 320, widened.
        layout = DialogFit.layout(117, 90, 320);
        assertEquals(282, layout.width());
        assertFalse(layout.stacked());
        assertTrue(layout.textWidth() >= 117);
    }

    @Test
    void stackedButtonsAddOneRowToTheHeightOverhead() {
        assertEquals(76 + 30, DialogFit.height(30, 360, true));
        assertEquals(30, DialogFit.visibleBodyHeight(30, 360, true));

        int h = DialogFit.height(5000, 360, true);
        assertEquals(360 - 8, h);
        assertEquals(h - 76, DialogFit.visibleBodyHeight(5000, 360, true));

        assertEquals(40 - 8, DialogFit.height(100, 40, true));
        assertEquals(0, DialogFit.visibleBodyHeight(100, 40, true));
        assertEquals(76, DialogFit.height(-5, 360, true));
        assertEquals(0, DialogFit.visibleBodyHeight(-5, 360, true));
    }

    @Test
    void aDegenerateDialogWidthStillClamps() {
        DialogFit.Layout layout = DialogFit.layout(-1, -5, 640);
        assertEquals(240, layout.width());
        assertFalse(layout.stacked());

        layout = DialogFit.layout(50, 40, 0);
        assertEquals(1, layout.width());
        assertTrue(layout.stacked());
        assertEquals(0, layout.buttonWidth());
        assertEquals(0, layout.textWidth());
    }

    @Test
    void aShortLibraryStaysAtTheTop() {
        assertEquals(0, RowScroll.maxFirst(5, 20));
        assertEquals(0, RowScroll.clamp(10, 5, 20));
        assertEquals(0, RowScroll.scroll(0, 5, 20, 3));
    }

    @Test
    void aLongLibraryScrollsPastTheFirstScreenfulToTheLastRow() {
        assertEquals(180, RowScroll.maxFirst(200, 20));
        assertEquals(3, RowScroll.scroll(0, 200, 20, 3));
        assertEquals(180, RowScroll.scroll(179, 200, 20, 3));
        // The window never moves past the end, so the last rows end the list exactly.
        assertEquals(180, RowScroll.scroll(180, 200, 20, 3));
        assertEquals(200, RowScroll.scroll(180, 200, 20, 3) + 20);
    }

    @Test
    void scrollingBackUpStopsAtTheTopAndAShrunkWindowIsClamped() {
        assertEquals(0, RowScroll.scroll(2, 200, 20, -3));
        assertEquals(0, RowScroll.scroll(0, 200, 20, -1));
        assertEquals(0, RowScroll.clamp(-4, 200, 20));
        // Fewer files after a refresh, or a taller window, pull the window back into range.
        assertEquals(10, RowScroll.clamp(180, 30, 20));
        assertEquals(0, RowScroll.clamp(180, 10, 20));
        assertEquals(120, RowScroll.clamp(180, 200, 80));
    }

    @Test
    void aDegenerateWindowStillClamps() {
        assertEquals(2, RowScroll.maxFirst(3, 0));
        assertEquals(0, RowScroll.maxFirst(0, 20));
        assertEquals(0, RowScroll.clamp(5, 0, 20));
        assertEquals(0, RowScroll.clamp(5, -4, 20));
    }

    @Test
    void aStateWinsOverTheAuthoredFillButNotOverThePlayersChoice() {
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        button.style.color = "#FF000001";
        int authored = StyleResolver.color(button, null);
        button.style.variant = "danger";
        int danger = StyleResolver.color(button, null);
        assertNotEquals(authored, danger);
        button.selected = true;
        assertEquals(danger, StyleResolver.color(button, null), "no own colour: selected only marks the outline");
        button.style.selectedColor = "#FF000002";
        assertEquals(0xFF000002, StyleResolver.color(button, null));

        button.playerEditable = java.util.List.of("style.color");
        JsonObject own = new JsonObject();
        own.addProperty("style.color", "#FF000003");
        assertEquals(0xFF000003, StyleResolver.color(button, own));
    }

    @Test
    void aStatesHoverFollowsItsFillNotTheAuthoredHover() {
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        button.style.hoverColor = "#FF000001";
        assertEquals(0xFF000001, StyleResolver.hoverColor(button, null));
        button.style.variant = "success";
        assertNotEquals(0xFF000001, StyleResolver.hoverColor(button, null));
        Skin skin = Skin.of("stone");
        assertNotEquals(0xFF000001, StyleResolver.hoverColor(button, null, skin));
    }

    @Test
    void aSelectedElementShowsTheAccent() {
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        Skin skin = Skin.of("stone");
        int plain = StyleResolver.border(button, null, skin);
        button.selected = true;
        assertEquals(skin.accent(), StyleResolver.border(button, null, skin));
        assertNotEquals(plain, skin.accent());
        assertEquals(0xFF7BE0A3, StyleResolver.border(button, null));
    }

    @Test
    void aBarTakesItsColorThenTheVariantThenTheAccent() {
        Element bar = new Element("p", ElementType.PROGRESS, new Rect());
        Skin skin = Skin.of("stone");
        assertEquals(skin.accent(), StyleResolver.barColor(bar, skin));
        assertEquals(StyleResolver.accent(null), StyleResolver.barColor(bar, null));
        int background = StyleResolver.color(bar, null, skin);
        bar.style.variant = "danger";
        assertNotEquals(skin.accent(), StyleResolver.barColor(bar, skin));
        assertEquals(background, StyleResolver.color(bar, null, skin), "the variant colours the bar, not what it lies on");
        bar.style.barColor = "#FF000001";
        assertEquals(0xFF000001, StyleResolver.barColor(bar, skin));
        bar.style = null;
        assertEquals(skin.accent(), StyleResolver.barColor(bar, skin));
    }

    @Test
    void aLabelTakesTheVariantAsTextColor() {
        Element label = new Element("l", ElementType.LABEL, new Rect());
        int plain = StyleResolver.textColor(label, null);
        for (String variant : Style.VARIANTS) {
            label.style.variant = variant;
            assertNotEquals(plain, StyleResolver.textColor(label, null), variant);
            assertEquals(StyleResolver.textColor(label, null), StyleResolver.textColor(label, null, Skin.of("stone")), variant);
            assertEquals(0, StyleResolver.color(label, null) >>> 24, "a label stays without a fill");
        }
        label.style.variant = "unknown";
        assertEquals(plain, StyleResolver.textColor(label, null));
    }

    @Test
    void bindFieldsOfferStatesWhereTheyFit() {
        Element button = new Element("b", ElementType.BUTTON, new Rect());
        assertTrue(BindFields.fieldsFor(button).containsAll(java.util.List.of(BindFields.SELECTED, BindFields.SELECTED_VALUE, BindFields.ENABLED, BindFields.VARIANT)));
        Element label = new Element("l", ElementType.LABEL, new Rect());
        assertFalse(BindFields.fieldsFor(label).contains(BindFields.SELECTED));
        assertTrue(BindFields.fieldsFor(label).contains(BindFields.VARIANT));

        BindFields.set(button, BindFields.SELECTED_VALUE, "{literal}");
        assertEquals("{literal}", BindFields.get(button, BindFields.SELECTED_VALUE), "compared as written");
        BindFields.set(button, BindFields.SELECTED, "{gui.id}");
        assertEquals("gui.id", BindFields.get(button, BindFields.SELECTED));
        BindFields.set(button, BindFields.ENABLED, "param.a");
        assertEquals("param.a", BindFields.get(button, BindFields.ENABLED));
        BindFields.set(button, BindFields.VARIANT, "param.b");
        assertEquals("param.b", BindFields.get(button, BindFields.VARIANT));
        for (String field : java.util.List.of(BindFields.SELECTED, BindFields.SELECTED_VALUE, BindFields.ENABLED)) {
            BindFields.set(button, field, "");
            assertNotNull(button.bind, field);
        }
        BindFields.set(button, BindFields.VARIANT, "");
        assertNull(button.bind);
    }
    @TempDir
    Path dir;

    private static final byte[] DATA = "image".getBytes(StandardCharsets.UTF_8);
    private static final String HASH = Chunks.sha256(DATA);

    @Test
    void cacheStoresOnlyWhatMatchesItsHash() {
        TextureCache cache = new TextureCache(dir);
        assertFalse(cache.write("0".repeat(64), DATA));
        assertFalse(cache.write("../evil", DATA));
        assertFalse(cache.has(HASH));
        assertTrue(cache.write(HASH, DATA));
        assertArrayEquals(DATA, cache.read(HASH).orElseThrow());
    }

    @Test
    void aBlockedTempFileKeepsTheCachedTextureIntact() throws Exception {
        TextureCache cache = new TextureCache(dir);
        assertTrue(cache.write(HASH, DATA));
        Path tmp = dir.resolve(HASH + ".png.tmp");
        Files.createDirectory(tmp);
        assertFalse(cache.write(HASH, DATA));
        assertArrayEquals(DATA, cache.read(HASH).orElseThrow());
        Files.delete(tmp);
        assertTrue(cache.write(HASH, DATA));
        assertArrayEquals(DATA, cache.read(HASH).orElseThrow());
    }

    @Test
    void cacheDropsADamagedFileSoItIsRequestedAgain() throws Exception {
        TextureCache cache = new TextureCache(dir);
        cache.write(HASH, DATA);
        Files.writeString(dir.resolve(HASH + ".png"), "damaged");
        assertTrue(cache.read(HASH).isEmpty());
        assertFalse(cache.has(HASH));
    }

    @Test
    void cacheRefusesNamesThatAreNoHash() throws Exception {
        TextureCache cache = new TextureCache(dir);
        Files.writeString(dir.getParent().resolve("evil.png"), "x");
        for (String bad : new String[]{null, "", "../evil", "ABC", "A".repeat(64)}) {
            assertFalse(cache.has(bad), String.valueOf(bad));
            assertTrue(cache.read(bad).isEmpty(), String.valueOf(bad));
        }
    }

    @Test
    void cleanupRemovesOldFilesAndKeepsFreshOnes() throws Exception {
        TextureCache cache = new TextureCache(dir);
        cache.write(HASH, DATA);
        byte[] other = "old".getBytes(StandardCharsets.UTF_8);
        String oldHash = Chunks.sha256(other);
        cache.write(oldHash, other);
        Files.setLastModifiedTime(dir.resolve(oldHash + ".png"), FileTime.from(Instant.now().minus(TextureCache.MAX_AGE).minusSeconds(60)));
        Files.writeString(dir.resolve("note.txt"), "keep");

        cache.cleanup();

        assertTrue(cache.has(HASH));
        assertFalse(cache.has(oldHash));
        assertTrue(Files.exists(dir.resolve("note.txt")), "cleanup only touches PNGs");
        new TextureCache(dir.resolve("missing")).cleanup();
    }

    @Test
    void cleanupDeletesOldestFirstOverTheSizeLimit() throws Exception {
        TextureCache cache = new TextureCache(dir);
        byte[] big = new byte[(int) (TextureCache.MAX_BYTES / 2 + 1)];
        for (int i = 0; i < 3; i++) {
            big[0] = (byte) i;
            String hash = Chunks.sha256(big);
            cache.write(hash, big);
            Files.setLastModifiedTime(dir.resolve(hash + ".png"), FileTime.from(Instant.now().minusSeconds(1000 - i)));
        }
        big[0] = 2;
        String newest = Chunks.sha256(big);
        big[0] = 0;
        String oldest = Chunks.sha256(big);

        cache.cleanup();

        assertTrue(cache.has(newest));
        assertFalse(cache.has(oldest));
    }

    private static Element button() {
        return new Element("b", ElementType.BUTTON, new Rect(0, 0, 10, 10));
    }

    private static JsonObject override(String key, String value) {
        JsonObject overrides = new JsonObject();
        overrides.addProperty(key, value);
        return overrides;
    }

    @Test
    void colorsResolvePlayerThenStyleThenType() {
        Element e = button();
        int fallback = StyleResolver.defaultColor(ElementType.BUTTON);
        assertEquals(fallback, StyleResolver.color(e, null));
        e.style.color = "#FF010203";
        assertEquals(0xFF010203, StyleResolver.color(e, null));

        JsonObject player = override("style.color", "#FF0A0B0C");
        assertEquals(0xFF010203, StyleResolver.color(e, player), "only a released property may be changed");
        e.playerEditable.add("style.color");
        assertEquals(0xFF0A0B0C, StyleResolver.color(e, player));
        assertEquals(0xFF010203, StyleResolver.color(e, override("style.color", "not a color")));
    }

    @Test
    void missingStylePartsFallBack() {
        Element e = button();
        e.style = null;
        e.playerEditable = null;
        assertEquals(StyleResolver.defaultColor(ElementType.BUTTON), StyleResolver.color(e, new JsonObject()));
        assertEquals(StyleResolver.defaultBorder(ElementType.BUTTON), StyleResolver.border(e, null));
        assertEquals(0xFFFFFFFF, StyleResolver.textColor(e, null));
        assertEquals(0xFFFFFFFF, StyleResolver.hoverTextColor(e, null));
        assertEquals("center", StyleResolver.align(e));
        assertEquals(1, StyleResolver.scale(e));
        assertTrue(StyleResolver.shadow(e));
    }

    @Test
    void hoverLightensButtonsOnlyUnlessSet() {
        Element button = button();
        assertEquals(Colors.shade(StyleResolver.color(button, null), 0.18f), StyleResolver.hoverColor(button, null));
        Element panel = new Element("p", ElementType.PANEL, new Rect(0, 0, 1, 1));
        assertEquals(StyleResolver.color(panel, null), StyleResolver.hoverColor(panel, null));
        button.style.hoverColor = "#FF111111";
        assertEquals(0xFF111111, StyleResolver.hoverColor(button, null));
    }

    @Test
    void everyDesignGivesEveryTypeAColor() {
        for (String id : io.zfzfg.mygui.common.Skins.IDS) {
            Skin skin = Skin.of(id);
            assertNotNull(skin, id);
            for (ElementType type : ElementType.values()) {
                Element e = new Element("e", type, new Rect(0, 0, 1, 1));
                assertDoesNotThrow(() -> {
                    StyleResolver.color(e, null, skin);
                    StyleResolver.hoverColor(e, null, skin);
                    StyleResolver.textColor(e, null, skin);
                    StyleResolver.border(e, null, skin);
                }, id + " " + type);
            }
        }
    }

    /** Fixed input, fixed pixels: a change to the converter has to be a decision. Update the hashes only after looking at the result. */
    @Test
    void converterOutputIsStable() {
        int[] argb = new int[64 * 40];
        for (int y = 0; y < 40; y++) for (int x = 0; x < 64; x++)
            argb[y * 64 + x] = (x * y) % 11 == 0 ? 0x00FFFFFF : 0xFF000000 | (x * 4) << 16 | (y * 6) << 8 | (x + y);
        Pixels source = new Pixels(64, 40, argb);

        Settings plain = new Settings();
        assertEquals("6e398451cd2afa6c", digest(ImageConverter.render(source, plain)));

        Settings crop = new Settings();
        crop.size = 16;
        crop.mode = ImageConverter.Mode.CROP;
        crop.zoom = 1.5;
        crop.smooth = false;
        crop.colors = 4;
        crop.outline = ImageConverter.Outline.DARK;
        assertEquals("99b495c32e5a40b1", digest(ImageConverter.render(source, crop)));

        Settings key = new Settings();
        key.size = 64;
        key.mode = ImageConverter.Mode.STRETCH;
        key.key = true;
        key.keyColor = 0x000000;
        key.tolerance = 60;
        key.colors = 0;
        key.padding = 0;
        key.outline = ImageConverter.Outline.BLACK;
        assertEquals("2f17496c0fdbdb5e", digest(ImageConverter.render(source, key)));
    }

    private static String digest(int[] pixels) {
        ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4);
        bytes.asIntBuffer().put(pixels);
        return Chunks.sha256(bytes.array()).substring(0, 16);
    }
}
