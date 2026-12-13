package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.validation.ValidationContext;
import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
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
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CommonTest {

    static GuiDefinition sample() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        gui.title = "Shop";
        Element b = new Element("btn_buy", ElementType.BUTTON, new Rect(10, 10, 60, 20));
        b.text = "Kaufen";
        b.style.color = "#FF28523D";
        b.action = new Action(ActionType.RUN_CONSOLE, "shop_buy");
        b.playerEditable.add("style.color");
        gui.elements.add(b);
        return gui;
    }

    @Test
    void codecRoundTrip() throws Exception {
        GuiDefinition gui = sample();
        GuiDefinition back = GuiCodec.fromJson(GuiCodec.toJson(gui));
        assertEquals("shop", back.id);
        assertEquals(ActionType.RUN_CONSOLE, back.elements.get(0).action.type);
        assertTrue(GuiCodec.toJson(gui).contains("\"run_console\""));
        assertEquals(GuiCodec.toJson(gui), GuiCodec.toJson(back));
    }

    @Test
    void codecRejectsNewerSchemaAndGarbage() {
        var e = assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("{\"schema\":99}"));
        assertEquals("mygui.error.schema_newer", e.key);
        assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("[1,2]"));
        assertThrows(GuiCodec.CodecException.class, () -> GuiCodec.fromJson("{\"elements\":5}"));
    }

    @Test
    void clearedBackgroundColorsSurviveARoundTrip() throws Exception {
        GuiDefinition gui = new GuiDefinition();
        gui.background.skin = "oak";
        gui.background.color = null;
        gui.background.border = null;
        GuiDefinition back = GuiCodec.fromJson(GuiCodec.toJson(gui));
        assertNull(back.background.color);
        assertNull(back.background.border);
        assertNull(GuiCodec.copy(gui).background.color);
    }

    @Test
    void schema5LosesDefaultColorsOverADesignOnly() throws Exception {
        GuiDefinition skinned = GuiCodec.fromJson("{\"schema\":5,\"background\":{\"skin\":\"oak\",\"color\":\"#F01A222D\",\"border\":\"#FF112233\"}}");
        assertNull(skinned.background.color);
        assertEquals("#FF112233", skinned.background.border);
        GuiDefinition plain = GuiCodec.fromJson("{\"schema\":5,\"background\":{\"color\":\"#F01A222D\"}}");
        assertEquals("#F01A222D", plain.background.color);
        assertEquals(GuiDefinition.Background.DEFAULT_BORDER, plain.background.border);
    }

    @Test
    void codecMigratesSchemaZero() throws Exception {
        GuiDefinition gui = GuiCodec.fromJson("{\"id\":\"x\",\"size\":{\"w\":50,\"h\":50}}");
        assertEquals(GuiDefinition.SCHEMA, gui.schema);
    }

    @Test
    void validatorAcceptsSample() {
        assertEquals(List.of(), GuiValidator.validate(sample(), "shop_buy"::equals, id -> true));
    }

    @Test
    void validatorFindsProblems() {
        GuiDefinition gui = sample();
        Element e = gui.elements.get(0);
        e.rect.x = 500;
        e.style.color = "red";
        e.action.ref = "../etc";
        e.playerEditable.add("action.ref");
        Element dup = new Element("btn_buy", ElementType.LABEL, new Rect(0, 0, 5, 5));
        gui.elements.add(dup);
        List<String> keys = GuiValidator.validate(gui, null, null).stream().map(ValidationIssue::key).toList();
        assertTrue(keys.contains("mygui.validation.outside"));
        assertTrue(keys.contains("mygui.validation.color"));
        assertTrue(keys.contains("mygui.validation.action_ref"));
        assertTrue(keys.contains("mygui.validation.player_editable"));
        assertTrue(keys.contains("mygui.validation.element_id_duplicate"));
    }

    @Test
    void validatorChecksWhitelist() {
        List<ValidationIssue> issues = GuiValidator.validate(sample(), ref -> false, id -> true);
        assertEquals("mygui.validation.action_missing", issues.get(0).key());
    }

    @Test
    void liveDataValidationAndPlaceholders() {
        GuiDefinition gui = sample();
        gui.refresh = 5;
        Element scroll = new Element("list_box", ElementType.SCROLL, new Rect(10, 10, 100, 60));
        scroll.list = new Element.ListConfig("top_kills", 20, 14);
        gui.elements.add(scroll);

        Element rowChild = new Element("row_lbl", ElementType.LABEL, new Rect(10, 12, 80, 10));
        rowChild.parent = "list_box";
        rowChild.text = "#{row.rank} {row.name}: {row.value} ({papi:vault_eco_balance})";
        gui.elements.add(rowChild);

        List<ValidationIssue> ok = GuiValidator.validate(gui, new ValidationContext("shop_buy"::equals, id -> true, null, "vault_eco_balance"::equals, "top_kills"::equals, null, null));
        assertTrue(ok.isEmpty(), "Expected no issues, got: " + ok);

        // Row placeholder outside of a list
        Element badRow = new Element("bad_lbl", ElementType.LABEL, new Rect(0, 0, 10, 10));
        badRow.text = "Rank: {row.rank}";
        gui.elements.add(badRow);
        List<String> keys = GuiValidator.validate(gui, new ValidationContext("shop_buy"::equals, id -> true, null, "vault_eco_balance"::equals, "top_kills"::equals, null, null))
                .stream().map(ValidationIssue::key).toList();
        assertTrue(keys.contains("mygui.validation.placeholder_row_outside"));

        // Disallowed PAPI placeholder with restricted allowlist
        rowChild.text = "{papi:secret_token}";
        List<String> papiKeys = GuiValidator.validate(gui, new ValidationContext("shop_buy"::equals, id -> true, null, "vault_eco_balance"::equals, "top_kills"::equals, null, null))
                .stream().map(ValidationIssue::key).toList();
        assertTrue(papiKeys.contains("mygui.validation.papi_not_allowed"));

        // By default, no allowlist predicate means all are allowed
        List<String> defaultPapiKeys = GuiValidator.validate(gui, new ValidationContext("shop_buy"::equals, id -> true, null, null, "top_kills"::equals, null, null))
                .stream().map(ValidationIssue::key).toList();
        assertFalse(defaultPapiKeys.contains("mygui.validation.papi_not_allowed"));

        // Missing PAPI plugin produces papi_missing
        List<String> missingPapiKeys = GuiValidator.validate(gui, new ValidationContext("shop_buy"::equals, id -> true, () -> false, id -> true, "top_kills"::equals, null, null))
                .stream().map(ValidationIssue::key).toList();
        assertTrue(missingPapiKeys.contains("mygui.validation.papi_missing"));

        // Invalid refresh interval
        gui.refresh = 99999;
        List<String> refreshKeys = GuiValidator.validate(gui, "shop_buy"::equals, id -> true).stream().map(ValidationIssue::key).toList();
        assertTrue(refreshKeys.contains("mygui.validation.refresh"));
    }

    @Test
    void placeholdersExtractionAndReplacement() {
        String text = "Online: {online}/{max_players} · Welt: {world} · {papi:vault_eco_balance}";
        List<String> extracted = Placeholders.extract(text);
        assertEquals(List.of("online", "max_players", "world", "papi:vault_eco_balance"), extracted);

        String resolved = Placeholders.replace(text, key -> switch (key) {
            case "online" -> "15";
            case "max_players" -> "50";
            case "world" -> "lobby";
            case "papi:vault_eco_balance" -> "500$§c";
            default -> null;
        });
        assertEquals("Online: 15/50 · Welt: lobby · 500$", resolved);

        String preview = Placeholders.preview(text);
        assertEquals("Online: 12/50 · Welt: world · 1,250.00", preview);
    }

    @Test
    void placeholdersAfterAStrayClosingBraceAreHandled() {
        assertTrue(Placeholders.hasPlaceholders("} {online}"));
        assertEquals(List.of("online", "row.name"), Placeholders.extract("} {online} {row.name}"));
        assertEquals("} 5", Placeholders.replace("} {online}", key -> "online".equals(key) ? "5" : null));
        assertEquals("} Alex", Placeholders.fillData("} {row.name}", key -> "row.name".equals(key) ? "Alex" : null));
        assertEquals("} 12", Placeholders.preview("} {online}"));
        assertFalse(Placeholders.hasPlaceholders("} {"));
        assertFalse(Placeholders.hasPlaceholders("} no placeholder"));
        assertEquals("} {", Placeholders.replace("} {", key -> "5"));
    }

    @Test
    void unresolvedPlaceholdersStayAsWrittenAndStatsAreChecked() {
        assertEquals("{foo} 5", Placeholders.replace("{foo} {online}", key -> "online".equals(key) ? "5" : null));

        GuiDefinition gui = new GuiDefinition();
        gui.id = "stat_check";
        Element lbl = new Element("lbl", ElementType.LABEL, new Rect(0, 0, 50, 10));
        lbl.text = "{stat:deaths} {stat:bogus}";
        gui.elements.add(lbl);
        long unknown = GuiValidator.validate(gui, null, null).stream()
                .filter(i -> "mygui.validation.placeholder_unknown".equals(i.key())).count();
        assertEquals(1, unknown);
    }

    @Test
    void idsAndColors() {
        assertTrue(Ids.isValid("shop_1"));
        assertFalse(Ids.isValid("Shop"));
        assertFalse(Ids.isValid("../x"));
        assertEquals("grune_wiese", Ids.sanitize("Grüne Wiese!"));
        assertEquals(0xFF112233, Colors.parse("#112233", 0));
        assertEquals(0x80112233, Colors.parse("#80112233", 0));
        assertEquals("#80112233", Colors.format(0x80112233));
        assertEquals(7, Colors.parse("nope", 7));
    }

    @Test
    void envelopeRoundTripSmallAndGzip() throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        Envelope env = new Envelope(1, Protocol.GUI_CLICK, "r1", body);
        Envelope back = EnvelopeCodec.decode(EnvelopeCodec.encode(env), Limits.MAX_SERVERBOUND_PACKET);
        assertEquals("shop", back.str("gui"));
        assertEquals("r1", back.id());

        JsonObject big = new JsonObject();
        big.addProperty("text", "a".repeat(100_000));
        byte[] encoded = EnvelopeCodec.encode(Envelope.of(Protocol.GUI_OPEN, big));
        assertEquals(EnvelopeCodec.FLAG_GZIP, encoded[0]);
        assertTrue(encoded.length < 2000);
        assertEquals(100_000, EnvelopeCodec.decode(encoded, Limits.MAX_CLIENTBOUND_PACKET).str("text").length());
    }

    @Test
    void boundedEncodeRefusesByInflatedAndByWireSize() throws Exception {
        JsonObject big = new JsonObject();
        big.addProperty("text", "a".repeat(100_000));
        Envelope env = Envelope.of(Protocol.GUI_OPEN, big);
        // The wire stays tiny under gzip, but the inflated JSON is over the limit.
        assertThrows(EnvelopeCodec.ProtocolException.class,
                () -> EnvelopeCodec.encode(env, 1000, Limits.MAX_CLIENTBOUND_PACKET));
        assertThrows(EnvelopeCodec.ProtocolException.class,
                () -> EnvelopeCodec.encode(env, Limits.MAX_INFLATED_BYTES, 100));
        Envelope back = EnvelopeCodec.decode(
                EnvelopeCodec.encode(env, Limits.MAX_INFLATED_BYTES, Limits.MAX_CLIENTBOUND_PACKET),
                Limits.MAX_CLIENTBOUND_PACKET);
        assertEquals(100_000, back.str("text").length());
    }

    @Test
    void envelopeReadersRefuseWrongTypes() {
        JsonObject body = new JsonObject();
        body.addProperty("name", "shop");
        body.addProperty("num", 123);
        body.addProperty("flag", true);
        body.addProperty("textnum", "5");
        body.addProperty("frac", 1.9);
        body.addProperty("whole", 12.0);
        body.addProperty("huge", 9_999_999_999L);
        body.add("list", new com.google.gson.JsonArray());
        body.add("nothing", com.google.gson.JsonNull.INSTANCE);
        Envelope env = new Envelope(1, "t", null, body);
        assertEquals("shop", env.str("name"));
        assertNull(env.str("num"));
        assertNull(env.str("flag"));
        assertNull(env.str("list"));
        assertNull(env.str("nothing"));
        assertNull(env.str("missing"));
        assertEquals(123, env.integer("num", -1));
        assertEquals(12, env.integer("whole", -1));
        assertEquals(-1, env.integer("textnum", -1));
        assertEquals(-1, env.integer("frac", -1));
        assertEquals(-1, env.integer("flag", -1));
        assertEquals(-1, env.integer("name", -1));
        assertEquals(-1, env.integer("huge", -1));
        assertEquals(-1, env.integer("list", -1));
        assertEquals(-1, env.integer("nothing", -1));
        assertEquals(-1, env.integer("missing", -1));
        assertEquals("r9", Envelope.reply(env.withId("r9"), "t2", body).id());
        assertEquals("t2", Envelope.reply(env.withId("r9"), "t2", body).type());
    }

    @Test
    void envelopeRejectsBadPackets() {
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{0}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{4, '{', '}'}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[]{0, 'x', 'y'}, 100));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(new byte[200], 100));
        // Zip-Bombe: 4 MB Nullen komprimieren sich auf wenige KB
        JsonObject huge = new JsonObject();
        huge.addProperty("x", "0".repeat(4 * 1024 * 1024));
        byte[] bomb = EnvelopeCodec.encode(Envelope.of("x", huge));
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(bomb, Limits.MAX_SERVERBOUND_PACKET));
        // zu tief verschachtelt
        String deep = "{\"p\":1,\"t\":\"x\",\"body\":" + "{\"a\":".repeat(40) + "1" + "}".repeat(40) + "}";
        byte[] deepBytes = new byte[deep.length() + 1];
        System.arraycopy(deep.getBytes(), 0, deepBytes, 1, deep.length());
        assertThrows(EnvelopeCodec.ProtocolException.class, () -> EnvelopeCodec.decode(deepBytes, 10_000));
    }

    @Test
    void chunksRoundTripFitsIntoServerboundLimit() throws Exception {
        byte[] data = new byte[100_000];
        new Random(1).nextBytes(data);
        List<JsonObject> parts = Chunks.split("u1", data);
        ChunkAssembler asm = new ChunkAssembler(2, 1_000_000);
        for (int i = parts.size() - 1; i >= 0; i--) { // Reihenfolge egal
            JsonObject p = parts.get(i);
            byte[] packet = EnvelopeCodec.encode(Envelope.of(Protocol.EDITOR_CHUNK, p));
            assertTrue(packet.length < Limits.MAX_SERVERBOUND_PACKET, "chunk packet " + packet.length);
            asm.accept("u1", p.get("seq").getAsInt(), p.get("total").getAsInt(), p.get("data").getAsString());
        }
        assertArrayEquals(data, asm.complete("u1"));
        assertEquals(Chunks.sha256(data), Chunks.sha256(data.clone()));
    }

    @Test
    void schema1KeepsTemplateRef() throws Exception {
        String json = "{\"schema\":1,\"id\":\"shop\",\"title\":\"Shop\",\"size\":{\"w\":40,\"h\":40},"
                + "\"elements\":[{\"id\":\"b\",\"type\":\"button\",\"rect\":{\"x\":1,\"y\":1,\"w\":10,\"h\":10},"
                + "\"action\":{\"type\":\"run_console\",\"ref\":\"shop_buy\"}}]}";
        GuiDefinition gui = GuiCodec.fromJson(json);
        assertEquals(GuiDefinition.SCHEMA, gui.schema);
        assertEquals("shop_buy", gui.elements.get(0).action.ref);
        assertNull(gui.elements.get(0).action.command);
    }

    @Test
    void commandTextAllowsPercentAndRejectsPlaceholders() {
        assertNull(CommandText.validate(CommandText.normalize("/warp spawn")));
        assertEquals("warp", CommandText.firstToken("/warp spawn"));
        assertNull(CommandText.validate("say 100% done"));
        assertEquals("mygui.validation.command_placeholder", CommandText.validate("warp %name%"));
        assertEquals("mygui.validation.command", CommandText.validate("warp\nok"));
        assertTrue(CommandText.isPermission("shop.vip"));
        assertFalse(CommandText.isPermission("shop.*"));
        assertFalse(CommandText.isPermission("Shop"));
    }

    @Test
    void validatorAcceptsFreeTextAndRequiresConsolePermission() {
        GuiDefinition gui = sample();
        Element run = gui.elements.get(0);
        run.action = new Action(ActionType.RUN_PLAYER, null);
        run.action.command = "warp spawn";
        assertEquals(List.of(), GuiValidator.validate(gui, null, null));
        run.action.type = ActionType.RUN_CONSOLE;
        assertEquals("mygui.validation.permission_required", GuiValidator.validate(gui, null, null).get(0).key());
        run.action.permission = "mygui.public";
        assertEquals(List.of(), GuiValidator.validate(gui, null, null));
        run.action.command = "warp %coins%";
        assertEquals("mygui.validation.command_placeholder", GuiValidator.validate(gui, null, null).get(0).key());
    }

    @Test
    void guiDiffCountsElementsAndCommands() {
        GuiDefinition before = sample();
        GuiDefinition after = GuiCodec.copy(before);
        after.elements.get(0).rect.x = 12;
        assertEquals(new GuiDiff.Changes(0, 0, 1, 0), GuiDiff.between(before, after));
        after.elements.get(0).action.command = "warp spawn";
        after.elements.get(0).action.ref = null;
        assertEquals(1, GuiDiff.between(before, after).commands());
        Element extra = new Element("extra", ElementType.LABEL, new Rect(0, 0, 8, 8));
        after.elements.add(extra);
        GuiDiff.Changes added = GuiDiff.between(before, after);
        assertEquals(1, added.added());
        assertEquals(1, GuiDiff.between(after, before).removed());
    }

    @Test
    void chunkAssemblerEnforcesLimits() throws Exception {
        AtomicLong now = new AtomicLong();
        ChunkAssembler asm = new ChunkAssembler(1, 20_000, now::get);
        asm.accept("a", 0, 2, "AAAA");
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("b", 0, 1, "AAAA"));
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("a", 0, 2, "AAAA")); // doppelt → verworfen
        assertEquals(0, asm.openUploads());
        assertThrows(ChunkAssembler.ChunkException.class, () -> asm.accept("c", 0, 999, "AAAA"));
        asm.accept("d", 0, 2, "AAAA");
        now.addAndGet(Limits.UPLOAD_TIMEOUT_MS + 1);
        assertEquals(0, asm.openUploads());
    }

    @Test
    void itemAndSoundIdsAreChecked() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "g";
        io.zfzfg.mygui.common.model.Element item = new io.zfzfg.mygui.common.model.Element("i", io.zfzfg.mygui.common.model.ElementType.ITEM,
                new io.zfzfg.mygui.common.model.Rect(0, 0, 16, 16));
        gui.elements.add(item);
        assertFalse(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
        item.item = "minecraft:diamond";
        assertTrue(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
        item.clickSound = "../../evil";
        assertFalse(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
    }

    @Test
    void onlyWebLinksPass() {
        assertTrue(CommandText.isWebUrl("https://example.com/a?b=1"));
        assertFalse(CommandText.isWebUrl("file:///C:/x"));
        assertFalse(CommandText.isWebUrl("javascript:alert(1)"));
        assertFalse(CommandText.isWebUrl("https://"));
        assertFalse(CommandText.isWebUrl(null));
    }

    @Test
    void scrollChildMayReachBelowTheGuiOnlyInsideAScrollArea() {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "g";
        gui.size = new GuiDefinition.Size(100, 100);
        var scroll = new io.zfzfg.mygui.common.model.Element("sc", io.zfzfg.mygui.common.model.ElementType.SCROLL, new io.zfzfg.mygui.common.model.Rect(0, 0, 50, 50));
        var child = new io.zfzfg.mygui.common.model.Element("c", io.zfzfg.mygui.common.model.ElementType.PANEL, new io.zfzfg.mygui.common.model.Rect(0, 200, 10, 10));
        gui.elements.add(scroll);
        gui.elements.add(child);
        assertFalse(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
        child.parent = "sc";
        assertTrue(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
        assertEquals(160, gui.scrollMax(scroll));
        child.parent = "nope";
        assertFalse(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
        child.parent = "sc";
        child.rect.y = Limits.MAX_SCROLL_BOTTOM;
        assertFalse(io.zfzfg.mygui.common.validation.GuiValidator.isValid(gui));
    }

    @Test
    void chainChangesTheCommandTuple() {
        var e = new io.zfzfg.mygui.common.model.Element("b", io.zfzfg.mygui.common.model.ElementType.BUTTON, new io.zfzfg.mygui.common.model.Rect(0, 0, 10, 10));
        e.action = new io.zfzfg.mygui.common.model.Action(io.zfzfg.mygui.common.model.ActionType.RUN_PLAYER, null);
        e.action.command = "warp a";
        String before = GuiDiff.tuple(null, e);
        e.action.more = new java.util.ArrayList<>(java.util.List.of("op me"));
        assertNotEquals(before, GuiDiff.tuple(null, e));
    }
}
