package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Limits and odd inputs of the small building blocks. */
class EdgeCaseTest {
    private static List<Element> list(int limit, int rowHeight, int templates) {
        List<Element> elements = new ArrayList<>();
        Element scroll = new Element("list", ElementType.SCROLL, new Rect(0, 0, 100, 50));
        scroll.list = new Element.ListConfig("src", limit, rowHeight);
        elements.add(scroll);
        for (int i = 0; i < templates; i++) {
            Element child = new Element("t" + i, ElementType.LABEL, new Rect(1, 2, 10, 10));
            child.parent = "list";
            child.text = "{row.name} {online}";
            elements.add(child);
        }
        return elements;
    }

    private static List<Map<String, String>> rows(int n) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) rows.add(Map.of("name", "n" + i));
        return rows;
    }

    @Test
    void expanderReplacesTemplatesWithRows() {
        List<Element> out = ListExpander.expand(list(10, 12, 1), e -> rows(2), key -> "7");
        assertEquals(List.of("list", "t0~0", "t0~1"), out.stream().map(e -> e.id).toList());
        assertEquals("n1 7", out.get(2).text);
        assertEquals(14, out.get(2).rect.y);
        assertEquals(1, out.get(2).rowIndex);
        assertEquals("t0", out.get(2).rowTemplate);
    }

    @Test
    void expanderStopsAtTheLimit() {
        assertEquals(1 + 3, ListExpander.expand(list(3, 12, 1), e -> rows(50), key -> null).size());
        assertEquals(1 + Limits.MAX_LIST_LIMIT, ListExpander.expand(list(100_000, 12, 1), e -> rows(5000), key -> null).size());
        assertEquals(1, ListExpander.expand(list(10, 12, 1), e -> List.of(), key -> null).size());
    }

    @Test
    void expanderKeepsOtherElementsPastTheViewCap() {
        List<Element> elements = list(Limits.MAX_LIST_LIMIT, 12, Limits.MAX_ELEMENTS - 2);
        elements.add(new Element("after", ElementType.PANEL, new Rect(0, 0, 1, 1)));
        List<Element> out = ListExpander.expand(elements, e -> rows(Limits.MAX_LIST_LIMIT), key -> null);
        assertTrue(out.size() <= Limits.MAX_VIEW_ELEMENTS + 1, "size " + out.size());
        assertTrue(out.stream().anyMatch(e -> "after".equals(e.id)));
    }

    @Test
    void rowIdsStayShortUniqueAndOutsideTheStoredIdFormat() {
        Set<String> seen = new HashSet<>();
        String longId = "a".repeat(32);
        for (int row = 0; row < Limits.MAX_LIST_LIMIT; row++) {
            String id = ListExpander.rowId(longId, row);
            assertTrue(id.length() <= 32, id);
            assertTrue(seen.add(id), id);
            assertFalse(Ids.isValid(id), id);
        }
        assertEquals("r~0", ListExpander.rowId(null, 0));
        assertEquals("r~0", ListExpander.rowId("", 0));
    }

    @Test
    void chunksArriveInAnyOrder() throws Exception {
        byte[] data = new byte[Limits.CHUNK_RAW_BYTES * 3 + 5];
        new Random(1).nextBytes(data);
        List<JsonObject> chunks = new ArrayList<>(Chunks.split("u", data));
        java.util.Collections.reverse(chunks);
        ChunkAssembler assembler = new ChunkAssembler(1, data.length);
        for (JsonObject c : chunks) {
            assertNull(assembler.complete("u"));
            assembler.accept(c.get("upload").getAsString(), c.get("seq").getAsInt(), c.get("total").getAsInt(), c.get("data").getAsString());
        }
        assertTrue(assembler.isComplete("u"));
        assertArrayEquals(data, assembler.complete("u"));
        assertEquals(0, assembler.openUploads(), "a finished upload frees its slot");
    }

    @Test
    void emptyDataStillMakesOneChunk() throws Exception {
        List<JsonObject> chunks = Chunks.split("u", new byte[0]);
        assertEquals(1, chunks.size());
        ChunkAssembler assembler = new ChunkAssembler(1, 10);
        assembler.accept("u", 0, 1, chunks.getFirst().get("data").getAsString());
        assertArrayEquals(new byte[0], assembler.complete("u"));
    }

    @Test
    void hashUploadIdRoundTrips() throws Exception {
        // Texture chunks carry the 64-char SHA-256 hash as upload id (server Chunks.split(hash, png), client TextureLoader).
        byte[] png = new byte[Limits.CHUNK_RAW_BYTES * 2 + 7];
        new Random(2).nextBytes(png);
        String hash = Chunks.sha256(png);
        assertEquals(64, hash.length());
        List<JsonObject> chunks = new ArrayList<>(Chunks.split(hash, png));
        java.util.Collections.reverse(chunks);
        ChunkAssembler assembler = new ChunkAssembler(1, png.length);
        for (JsonObject c : chunks) {
            assembler.accept(c.get("upload").getAsString(), c.get("seq").getAsInt(), c.get("total").getAsInt(), c.get("data").getAsString());
        }
        assertTrue(assembler.isComplete(hash));
        assertArrayEquals(png, assembler.complete(hash));
    }

    @Test
    void uploadsAreSeparateAndExpire() throws Exception {
        AtomicLong clock = new AtomicLong();
        ChunkAssembler assembler = new ChunkAssembler(2, 100, clock::get);
        String a = Base64.getEncoder().encodeToString(new byte[]{1});
        assembler.accept("a", 0, 2, a);
        assembler.accept("b", 0, 1, a);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("c", 0, 1, a), "only two at once");
        assertTrue(assembler.isComplete("b"));
        assertFalse(assembler.isComplete("a"));

        clock.addAndGet(Limits.UPLOAD_TIMEOUT_MS + 1);
        assertEquals(0, assembler.openUploads());
        assembler.accept("c", 0, 1, a);
        assertTrue(assembler.isComplete("c"), "expired uploads free their slots");
    }

    @Test
    void completeAndIsCompleteExpireTimedOutUploads() throws Exception {
        AtomicLong clock = new AtomicLong();
        ChunkAssembler assembler = new ChunkAssembler(2, 100, clock::get);
        String a = Base64.getEncoder().encodeToString(new byte[]{1});

        assembler.accept("within", 0, 1, a);
        clock.addAndGet(Limits.UPLOAD_TIMEOUT_MS);
        assertTrue(assembler.isComplete("within"), "still alive at the timeout");
        assertArrayEquals(new byte[]{1}, assembler.complete("within"), "within the timeout it completes");

        assembler.accept("late", 0, 1, a);
        clock.addAndGet(Limits.UPLOAD_TIMEOUT_MS + 1);
        assertFalse(assembler.isComplete("late"), "a timed-out upload is not complete without another accept first");
        assertNull(assembler.complete("late"), "a timed-out upload cannot complete");
        assertEquals(0, assembler.openUploads());
    }

    @Test
    void backwardsClockRestartsUploadWait() throws Exception {
        AtomicLong clock = new AtomicLong(1_000_000);
        ChunkAssembler assembler = new ChunkAssembler(2, 100, clock::get);
        String a = Base64.getEncoder().encodeToString(new byte[]{1});
        assembler.accept("old", 0, 2, a);
        assembler.accept("other", 0, 2, a);

        clock.set(0);
        assertEquals(2, assembler.openUploads(), "a step backwards restarts the wait instead of expiring the uploads");
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("new", 0, 1, a), "both slots are still held");

        clock.addAndGet(Limits.UPLOAD_TIMEOUT_MS);
        assertEquals(2, assembler.openUploads(), "still alive one timeout after the stepped-back time");
        clock.addAndGet(1);
        assertEquals(0, assembler.openUploads(), "expires past the timeout after the stepped-back time, not when the clock catches up to the original start");
        assembler.accept("new", 0, 1, a);
        assertTrue(assembler.isComplete("new"), "expired uploads free their slots for a new upload");
    }

    @Test
    void aBrokenChunkDropsTheWholeUpload() throws Exception {
        ChunkAssembler assembler = new ChunkAssembler(2, 100);
        String a = Base64.getEncoder().encodeToString(new byte[]{1});
        assembler.accept("a", 0, 3, a);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("a", 1, 3, "not base64!"));
        assertEquals(0, assembler.openUploads());
        assembler.accept("a", 0, 3, a);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("a", 0, 3, a), "duplicate");
        assertEquals(0, assembler.openUploads());
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept(null, 0, 1, a));
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("x".repeat(65), 0, 1, a));
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("a", 0, Limits.MAX_CHUNKS + 1, a));
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("a", -1, 1, a));
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("a", 1, 1, a));
    }

    @Test
    void nullBase64ChunkIsRejectedLikeInvalidBase64() throws Exception {
        ChunkAssembler assembler = new ChunkAssembler(2, 100);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("u1", 0, 1, null));
        assertEquals(0, assembler.openUploads());
        assertNull(assembler.complete("u1"));

        String a = Base64.getEncoder().encodeToString(new byte[]{1});
        assembler.accept("u2", 0, 2, a);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("u2", 1, 2, null));
        assertEquals(0, assembler.openUploads(), "a null chunk drops the whole upload");
        assertNull(assembler.complete("u2"));

        assembler.accept("empty", 0, 1, "");
        assertArrayEquals(new byte[0], assembler.complete("empty"), "an empty string still completes a zero-length upload");
    }

    @Test
    void commandTextHandlesSlashesControlsAndUnicode() {
        assertEquals("warp a", CommandText.normalize("  // / warp a "));
        assertEquals("", CommandText.normalize(" / "));
        assertNull(CommandText.normalize(null));
        assertNull(CommandText.validate("warp ä € 日本語 %player%"));
        for (String bad : new String[]{null, "", "  ", "a\nb", "a\u0000", "a\u007f", "x".repeat(Limits.MAX_COMMAND_LENGTH + 1)})
            assertEquals("mygui.validation.command", CommandText.validate(bad), String.valueOf(bad));
        assertEquals("mygui.validation.command_placeholder", CommandText.validate("warp %uuid%"));
        assertNull(CommandText.validate("give 100%"), "a lone percent sign is no placeholder");
    }

    @Test
    void normalizeStaysLinearWithLongSlashSpacePrefix() {
        // Near the upload limit: copying the rest of the string per slash took quadratically long.
        String slashes = "/ ".repeat(Limits.MAX_GUI_JSON_BYTES / 2);
        assertEquals("warp a", assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> CommandText.normalize(slashes + "warp a")));
        assertEquals("", assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> CommandText.normalize("/".repeat(Limits.MAX_GUI_JSON_BYTES))));
    }

    @Test
    void linksMustBeWeb() {
        assertTrue(CommandText.isWebUrl("https://example.com/a?b=c"));
        assertTrue(CommandText.isWebUrl("HTTP://example.com"));
        for (String bad : new String[]{null, "", "file:///c:/x", "javascript:alert(1)", "ftp://a.b", "https://", "//example.com", "https://exa mple.com",
                "https://a.b/\n", "https://a.b/" + "x".repeat(Limits.MAX_URL_LENGTH)})
            assertFalse(CommandText.isWebUrl(bad), String.valueOf(bad));
        // Non-decimal and shorthand numeric IP forms of 127.0.0.1 stay out; canonical dotted decimal stays allowed.
        for (String bad : new String[]{"http://2130706433/", "http://0x7f000001/", "http://0X7F000001/", "http://0177.0.0.1/",
                "http://017700000001/", "http://127.0.0.01/", "http://0x7f.0.0.1/", "http://0x7f.1/", "http://0177.1/",
                "http://127.1/", "http://127.0.1/", "http://0x7f000001./", "http://0x/", "http://0X/", "http://0x./",
                "http://0X./", "http://0x.0.0.1/"})
            assertFalse(CommandText.isWebUrl(bad), bad);
        // Bracketed IP literals stay out too, even with a canonical IPv4 tail or a port.
        for (String bad : new String[]{"http://[::1]/", "http://[::ffff:127.0.0.1]/", "https://[2001:db8::1]/",
                "http://[::1]:8080/"})
            assertFalse(CommandText.isWebUrl(bad), bad);
        // Ports must be in 1..65535: 0 and anything above the maximum stay out, absent and boundary ports stay allowed.
        for (String bad : new String[]{"https://example.com:0/", "https://example.com:65536/", "https://example.com:99999/",
                "http://127.0.0.1:70000/", "https://example.com:0/a:b"})
            assertFalse(CommandText.isWebUrl(bad), bad);
        assertTrue(CommandText.isWebUrl("https://example.com:1/"));
        assertTrue(CommandText.isWebUrl("https://example.com:65535/"));
        assertTrue(CommandText.isWebUrl("https://example.com:8080/a:b"), "a port and a colon in the path stay allowed");
        assertTrue(CommandText.isWebUrl("https://example.com/"));
        assertTrue(CommandText.isWebUrl("http://127.0.0.1/"));
        assertTrue(CommandText.isWebUrl("http://123.example.com/"));
    }

    @Test
    void permissionNodesAreLowercaseWithoutWildcards() {
        assertEquals("a.b", CommandText.permission("  A.B "));
        assertNull(CommandText.permission("  "));
        assertTrue(CommandText.isPermission("a.b-c_d"));
        for (String bad : new String[]{null, "", "a.*", "a b", "A", "x".repeat(Limits.MAX_PERMISSION_LENGTH + 1)})
            assertFalse(CommandText.isPermission(bad), String.valueOf(bad));
    }

    @Test
    void envelopeGettersTolerateWrongTypes() {
        JsonObject body = new JsonObject();
        body.add("list", new com.google.gson.JsonArray());
        body.addProperty("text", "abc");
        body.addProperty("num", 12);
        body.addProperty("flag", true);
        body.add("nothing", com.google.gson.JsonNull.INSTANCE);
        Envelope env = new Envelope(1, "t", null, body);
        assertNull(env.str("list"));
        assertNull(env.str("missing"));
        assertNull(env.str("nothing"));
        assertNull(env.str("num"));
        assertEquals(12, env.integer("num", -1));
        assertEquals(-1, env.integer("text", -1));
        assertEquals(-1, env.integer("list", -1));
        assertEquals(-1, env.integer("nothing", -1));
        assertTrue(env.bool("flag"));
        assertFalse(env.bool("text"));
        assertFalse(env.bool("num"));
        assertNull(env.obj("text"));
        assertEquals(0, env.arr("text").size());
    }


    @Test
    void uploadLimitsHoldExactly() throws Exception {
        AtomicLong clock = new AtomicLong();
        ChunkAssembler assembler = new ChunkAssembler(1, 2, clock::get);
        String one = Base64.getEncoder().encodeToString(new byte[]{1});
        assembler.accept("x".repeat(32), 0, 2, one);
        assembler.accept("x".repeat(32), 1, 2, one);
        assertEquals(2, assembler.complete("x".repeat(32)).length, "exactly the limit fits");

        assembler.accept("y", 0, 3, one);
        assembler.accept("y", 1, 3, one);
        assertThrows(ChunkAssembler.ChunkException.class, () -> assembler.accept("y", 2, 3, one), "one byte over");
        assertEquals(0, assembler.openUploads());

        assembler.accept("z", Limits.MAX_CHUNKS - 1, Limits.MAX_CHUNKS, one);
        assertEquals(1, assembler.openUploads(), "the largest total is allowed");
        clock.addAndGet(Limits.UPLOAD_TIMEOUT_MS);
        assertEquals(1, assembler.openUploads(), "still alive at the limit");
        clock.addAndGet(1);
        // Accepting anything first clears what expired, so a full assembler never blocks a new upload
        assembler.accept("new", 0, 1, one);
        assertTrue(assembler.isComplete("new"));
        assertFalse(assembler.isComplete("z"));

        assertThrows(ChunkAssembler.ChunkException.class, () -> new ChunkAssembler(1, Limits.MAX_CHUNKS * Limits.CHUNK_RAW_BYTES * 2)
                .accept("big", 0, 1, Base64.getEncoder().encodeToString(new byte[Limits.CHUNK_RAW_BYTES + 1])));
        new ChunkAssembler(1, Limits.MAX_CHUNKS * Limits.CHUNK_RAW_BYTES * 2)
                .accept("fits", 0, 1, Base64.getEncoder().encodeToString(new byte[Limits.CHUNK_RAW_BYTES]));
    }

    @Test
    void commandLimitsAndHelpers() {
        assertNull(CommandText.validate("x".repeat(Limits.MAX_COMMAND_LENGTH)));
        assertTrue(CommandText.hasControl("\u001f"));
        assertFalse(CommandText.hasControl(" "));
        assertTrue(CommandText.hasControl("\u007f"));
        assertFalse(CommandText.isWebUrl("https://trusted.example@evil.example"));
        assertTrue(CommandText.isWebUrl("https://example.com/@user"));
        assertTrue(CommandText.isWebUrl("https://example.com/?q=a@b.com"));
        assertFalse(CommandText.isWebUrl("http://2130706433/"));
        assertFalse(CommandText.isWebUrl("https://example.com\\evil"));
        assertTrue(CommandText.isWebUrl("http://localhost/menu"));
        assertTrue(CommandText.isWebUrl("http://127.0.0.1/"));
        assertTrue(CommandText.isWebUrl("https://a.b/" + "x".repeat(Limits.MAX_URL_LENGTH - 12)));
        assertFalse(CommandText.isWebUrl("https://a.b/" + "x".repeat(Limits.MAX_URL_LENGTH - 11)));
        assertTrue(CommandText.isPermission("x".repeat(Limits.MAX_PERMISSION_LENGTH)));
        assertTrue(CommandText.whenDeniedOk(null));
        assertTrue(CommandText.whenDeniedOk(" "));
        assertFalse(CommandText.whenDeniedOk("nope"));
    }

    @Test
    void clipKeepsTheCutOnACharacterBoundary() {
        assertNull(Placeholders.clip(null, 4));
        assertEquals("ab", Placeholders.clip("ab", 4));
        assertEquals("ab", Placeholders.clip("abcd", 2));
        String emoji = "\uD83D\uDE00";
        assertEquals("a", Placeholders.clip("a" + emoji, 2));
        assertEquals(emoji, Placeholders.clip(emoji, 2));
        assertEquals("", Placeholders.clip(emoji, 1));
        assertEquals("", Placeholders.clip("ab", 0));
    }

    @Test
    void previewUsesTheSampleForEveryKnownKind() {
        assertEquals("0 42 10h 250 100", Placeholders.preview("{stat:deaths} {stat:mob_kills} {stat:play_time} {stat:jump} {stat:player_kills}"));
        assertEquals("1 Alex 1,000 20ms minecraft:diamond Sample",
                Placeholders.preview("{row.rank} {row.name} {row.value} {row.ping} {row.item} {row.world}"));
        assertEquals("1,250.00 VIP 100", Placeholders.preview("{papi:vault_eco_balance} {papi:luckperms_rank} {papi:points}"));
        assertEquals("my-gui 12 50 Steve world 20.0 15ms",
                Placeholders.preview("{gui.id} {online} {max_players} {player} {world} {tps} {ping}"));
    }

    @Test
    void aZeroRowHeightStillSeparatesRows() {
        List<Element> out = ListExpander.expand(list(10, 0, 1), e -> rows(2), key -> null);
        assertTrue(out.get(2).rect.y >= out.get(1).rect.y + Limits.MIN_ROW_HEIGHT);
    }

    @Test
    void slotRowsPastTheLimitStayVisible() {
        List<Element> elements = list(2, 12, 1);
        elements.getFirst().list.slots = 5;
        List<Map<String, String>> padded = new ArrayList<>();
        for (int i = 0; i < 5; i++) padded.add(i == 4 ? Map.of("name", "last") : Map.of());
        List<Element> out = ListExpander.expand(elements, e -> padded, key -> null);
        assertEquals("last {online}", out.get(5).text);
    }

    @Test
    void rowCopiesResolveTextTooltipAndPlaceholder() {
        List<Element> elements = list(10, 12, 1);
        Element template = elements.get(1);
        template.tooltip = "{row.name}";
        template.placeholder = "{row.name}";
        List<Element> out = ListExpander.expand(elements, e -> rows(1), key -> null);
        assertEquals("n0", out.get(1).tooltip);
        assertEquals("n0", out.get(1).placeholder);
        assertEquals("{row.name}", template.tooltip, "the template itself stays as written");
        assertEquals(32, ListExpander.rowId("a".repeat(32), 5).length());
        assertEquals("a".repeat(30) + "~5", ListExpander.rowId("a".repeat(32), 5));
    }

    private static String sliderGui(String fields) {
        return "{\"schema\":" + GuiDefinition.SCHEMA + ",\"id\":\"probe\",\"size\":{\"w\":176,\"h\":120},"
                + "\"elements\":[{\"id\":\"s1\",\"type\":\"slider\",\"rect\":{\"x\":0,\"y\":0,\"w\":100,\"h\":12}," + fields + "}]}";
    }

    private static boolean inputBounds(GuiDefinition gui) {
        return GuiValidator.validate(gui, a -> false, g -> false).stream()
                .anyMatch(issue -> "mygui.validation.input_bounds".equals(issue.key()));
    }

    @Test
    void nonFiniteSliderValuesSurviveTheCodec() throws Exception {
        // 1e999 parses to Infinity and bare NaN to NaN. Serialization must not throw:
        // the save hash and GuiCodec.copy run before validation, which rejects them with input_bounds.
        for (String literal : new String[]{"1e999", "-1e999", "NaN"}) {
            GuiDefinition gui = GuiCodec.fromJson(sliderGui("\"value\":" + literal));
            Double value = gui.elements.get(0).value;
            if ("NaN".equals(literal)) assertTrue(value.isNaN(), literal);
            else assertTrue((literal.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY) == value, literal);
            assertDoesNotThrow(() -> GuiCodec.toJson(gui), literal);
            assertDoesNotThrow(() -> GuiCodec.toTree(gui), literal);
            assertDoesNotThrow(() -> GuiCodec.toPrettyJson(gui), literal);
            assertTrue(value.equals(GuiCodec.copy(gui).elements.get(0).value), literal);
            assertTrue(value.equals(GuiCodec.fromJson(GuiCodec.toJson(gui)).elements.get(0).value), literal);
            assertTrue(value.equals(GuiCodec.fromTree(GuiCodec.toTree(gui)).elements.get(0).value), literal);
            assertTrue(inputBounds(gui), literal);
        }
        GuiDefinition min = GuiCodec.fromJson(sliderGui("\"min\":1e999,\"value\":50"));
        assertTrue(Double.POSITIVE_INFINITY == min.elements.get(0).min);
        assertDoesNotThrow(() -> GuiCodec.copy(min));
        assertTrue(inputBounds(min));
        GuiDefinition max = GuiCodec.fromJson(sliderGui("\"max\":NaN,\"value\":50"));
        assertTrue(max.elements.get(0).max.isNaN());
        assertDoesNotThrow(() -> GuiCodec.toJson(max));
        assertTrue(inputBounds(max));
    }

    @Test
    void nonFiniteValuesSurviveTheEnvelope() throws Exception {
        // A hand-edited released GUI reaches gui.open without validation; encoding the packet must not throw.
        GuiDefinition gui = GuiCodec.fromJson(sliderGui("\"value\":1e999"));
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(gui));
        Envelope decoded = EnvelopeCodec.decode(
                EnvelopeCodec.encode(Envelope.of(Protocol.GUI_OPEN, body)), Limits.MAX_CLIENTBOUND_PACKET);
        assertEquals(Protocol.GUI_OPEN, decoded.type());
        assertTrue(Double.POSITIVE_INFINITY == GuiCodec.fromTree(decoded.body().getAsJsonObject("gui")).elements.get(0).value);
    }
}
