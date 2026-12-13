package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.MenuKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Personal rows, the server key, and a vanilla clash. No Minecraft types. */
class MenuKeyPlanTest {
    private static MenuKey.Chord key(String token) {
        return MenuKey.parse(token).chord();
    }

    private static MenuKeyPlan.Published menu(String kind, String id, String title, String token) {
        return new MenuKeyPlan.Published(kind, id, title, key(token));
    }

    private static MenuKeyPlan.Tick tick(List<MenuKeyPlan.Row> rows, Set<String> held, Set<String> downKeys,
                                         boolean shift, boolean ctrl, boolean alt, boolean firing) {
        return MenuKeyPlan.tick(rows, held, downKeys::contains, shift, ctrl, alt, firing);
    }

    private static List<MenuKeyPlan.Row> rowsOf(MenuKeyPlan.Published... published) {
        return MenuKeyPlan.merge(List.of(published), Map.of(), Map.of());
    }

    @Test
    void noRowFollowsTheServerAndASavedKeyWinsLater() {
        var shop = menu("gui", "shop", "Shop", "r");
        List<MenuKeyPlan.Row> plain = MenuKeyPlan.merge(List.of(shop), Map.of(), Map.of());
        assertEquals("key.keyboard.r", plain.get(0).effective().key());
        assertTrue(plain.get(0).fires());
        assertNull(plain.get(0).personal());

        Map<String, MenuKey.Chord> saved = Map.of("gui:shop", key("g"));
        var changed = menu("gui", "shop", "Shop", "f6");
        MenuKeyPlan.Row row = MenuKeyPlan.merge(List.of(changed), saved, Map.of()).get(0);
        assertEquals("key.keyboard.g", row.effective().key());
        assertEquals("key.keyboard.f6", row.server().key());
        assertTrue(row.fires());
    }

    @Test
    void offStaysOffAndUseServerKeyDropsTheRow() {
        var shop = menu("gui", "shop", "Shop", "r");
        MenuKey.Chord off = MenuKey.chord(null, List.of(), false);
        MenuKeyPlan.Row row = MenuKeyPlan.merge(List.of(shop), Map.of("gui:shop", off), Map.of()).get(0);
        assertTrue(row.effective().off());
        assertFalse(row.fires());

        Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
        overrides.put("gui:shop", key("g"));
        overrides.remove("gui:shop");
        MenuKeyPlan.Row again = MenuKeyPlan.merge(List.of(shop), overrides, Map.of()).get(0);
        assertNull(again.personal());
        assertEquals("key.keyboard.r", again.effective().key());
    }

    @Test
    void aVanillaClashDoesNotFireUnlessForced() {
        var shop = menu("gui", "shop", "Shop", "e");
        Map<String, String> inventory = Map.of("key.keyboard.e", "Inventory");
        MenuKeyPlan.Row blocked = MenuKeyPlan.merge(List.of(shop), Map.of(), inventory).get(0);
        assertFalse(blocked.fires());
        assertEquals("Inventory", blocked.conflict());
        assertFalse(blocked.replaced());

        MenuKey.Chord forced = MenuKey.chord("key.keyboard.e", List.of(), true);
        MenuKeyPlan.Row allowed = MenuKeyPlan.merge(List.of(shop), Map.of("gui:shop", forced), inventory).get(0);
        assertTrue(allowed.fires());
        assertNull(allowed.conflict());

        MenuKeyPlan.Row moved = MenuKeyPlan.merge(List.of(shop), Map.of("gui:shop", key("g")), inventory).get(0);
        assertTrue(moved.fires());
        assertEquals("key.keyboard.g", moved.effective().key());
    }

    @Test
    void staleRowsPastTheCapAreDroppedAndCurrentRowsStay() {
        Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
        overrides.put("gui:shop", key("g"));
        overrides.put("builtin:editor", key("f6"));
        for (int i = 0; i < Limits.MAX_PERSONAL_KEY_ROWS + 8; i++) overrides.put("gui:old" + i, key("r"));
        Map<String, MenuKey.Chord> kept = MenuKeyPlan.prune(overrides, Set.of("gui:shop", "builtin:editor"));
        assertEquals(Limits.MAX_PERSONAL_KEY_ROWS, kept.size());
        assertTrue(kept.containsKey("gui:shop"));
        assertTrue(kept.containsKey("builtin:editor"));
        assertFalse(kept.containsKey("gui:old" + (Limits.MAX_PERSONAL_KEY_ROWS + 7)));
    }

    private static MenuKeyPlan.Hint hint(String previous, List<MenuKeyPlan.Published> published) {
        return MenuKeyPlan.hint(previous, published, MenuKeyPlan.merge(published, Map.of(), Map.of()));
    }

    @Test
    void theHintNamesANewSetOnceAndStaysQuietWhenNothingWasAdded() {
        var shop = menu("gui", "shop", "Shop", "r");
        var editor = menu("builtin", "editor", "", "f6");
        assertNull(hint("builtin:editor|gui:shop", List.of()));
        assertNull(hint("builtin:editor|gui:shop", List.of(editor, shop)));
        MenuKeyPlan.Hint first = hint(null, List.of(shop, editor));
        assertTrue(first.fresh());
        assertEquals(2, first.shown().size());
        assertEquals(0, first.more());
        assertFalse(first.blocked());
        assertEquals("builtin:editor|gui:shop", first.hash());

        var warps = menu("gui", "warps", "Warps", "g");
        MenuKeyPlan.Hint added = hint(first.hash(), List.of(shop, editor, warps));
        assertFalse(added.fresh());
        assertEquals(List.of("gui:warps"), added.shown().stream().map(MenuKeyPlan.Row::ref).toList());

        List<MenuKeyPlan.Published> many = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) many.add(menu("gui", "m" + i, "M" + i, "f" + (i + 1)));
        MenuKeyPlan.Hint capped = hint("", many);
        assertEquals(3, capped.shown().size());
        assertEquals(2, capped.more());
    }

    /** A hand-edited file with repeats in its hash made Set.of throw on every keys.sync, and the client lost the connection. */
    @Test
    void repeatsInTheStoredHashAreFine() {
        var shop = menu("gui", "shop", "Shop", "r");
        var warps = menu("gui", "warps", "Warps", "g");
        MenuKeyPlan.Hint hint = hint("gui:shop|gui:shop||", List.of(shop, warps));
        assertEquals(List.of("gui:warps"), hint.shown().stream().map(MenuKeyPlan.Row::ref).toList());
    }

    @Test
    void theHintNamesTheKeyThatReallyFires() {
        var shop = menu("gui", "shop", "Shop", "e");
        var warps = menu("gui", "warps", "Warps", "g");
        List<MenuKeyPlan.Published> published = List.of(shop, warps);
        Map<String, String> inventory = Map.of("key.keyboard.e", "Inventory");

        MenuKeyPlan.Hint clash = MenuKeyPlan.hint(null, published, MenuKeyPlan.merge(published, Map.of(), inventory));
        assertEquals(List.of("gui:warps"), clash.shown().stream().map(MenuKeyPlan.Row::ref).toList(), "E opens the inventory, not the shop");
        assertEquals(0, clash.more());

        MenuKeyPlan.Hint personal = MenuKeyPlan.hint(null, published, MenuKeyPlan.merge(published, Map.of("gui:shop", key("h")), inventory));
        assertEquals("key.keyboard.h", personal.shown().get(0).effective().key());

        MenuKeyPlan.Hint blocked = MenuKeyPlan.hint(null, List.of(shop), MenuKeyPlan.merge(List.of(shop), Map.of(), inventory));
        assertTrue(blocked.blocked());
        assertTrue(blocked.shown().isEmpty());
        assertEquals("gui:shop", blocked.hash(), "stored, so the same set doesn't hint again");
        assertTrue(MenuKeyPlan.hint(null, List.of(shop), null).blocked());
        assertNull(MenuKeyPlan.hint(null, null, null));
    }

    @Test
    void prunedFilesKeepPublishedMenusBeforeOwnOnesAndAFullFileRefusesANewRow() {
        Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
        overrides.put("gui:shop", key("h"));
        for (int i = 0; i < Limits.MAX_PERSONAL_KEY_ROWS; i++) overrides.put("gui:a" + i, key("g"));
        Set<String> live = new java.util.LinkedHashSet<>();
        live.add("gui:shop");
        for (int i = 0; i < Limits.MAX_PERSONAL_KEY_ROWS; i++) live.add("gui:a" + i);
        Map<String, MenuKey.Chord> kept = MenuKeyPlan.prune(overrides, live);
        assertEquals(Limits.MAX_PERSONAL_KEY_ROWS, kept.size());
        assertTrue(kept.containsKey("gui:shop"), "a published menu sorts after a0 but stays");
        assertFalse(kept.containsKey("gui:a" + (Limits.MAX_PERSONAL_KEY_ROWS - 1)));

        assertTrue(MenuKeyPlan.full(overrides, live, null));
        assertTrue(MenuKeyPlan.full(overrides, live, "gui:new"));
        assertFalse(MenuKeyPlan.full(overrides, live, "gui:shop"), "a row that exists is only replaced");
        assertFalse(MenuKeyPlan.full(overrides, Set.of("gui:shop"), null));
        assertFalse(MenuKeyPlan.full(null, live, null));
        assertFalse(MenuKeyPlan.full(overrides, null, null));
        assertFalse(MenuKeyPlan.full(overrides, java.util.Collections.singleton(null), null));
    }

    @Test
    void aPersonalFileRoundTripsAndABrokenFileIsLeftAlone(@TempDir Path dir) throws Exception {
        String id = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f20";
        assertFalse(MenuKeyFile.validServerId("not-a-uuid"));
        assertFalse(MenuKeyFile.validServerId("../" + id));
        assertNull(MenuKeyFile.file(dir, "NOT-A-UUID"));

        Map<String, MenuKey.Chord> rows = new LinkedHashMap<>();
        rows.put("gui:shop", key("g"));
        rows.put("builtin:editor", MenuKey.chord(null, List.of(), false));
        assertTrue(MenuKeyFile.write(dir, id, "My Server", "gui:shop", rows, Set.of("gui:shop", "builtin:editor")));
        MenuKeyFile.Data back = MenuKeyFile.read(MenuKeyFile.file(dir, id));
        assertFalse(back.broken());
        assertEquals("My Server", back.name());
        assertEquals("gui:shop", back.hintHash());
        assertEquals("key.keyboard.g", back.overrides().get("gui:shop").key());
        assertTrue(back.overrides().get("builtin:editor").off());

        Path file = MenuKeyFile.file(dir, id);
        Files.writeString(file, "{not json");
        MenuKeyFile.Data broken = MenuKeyFile.read(file);
        assertTrue(broken.broken());
        assertFalse(MenuKeyFile.write(dir, id, "Other", "x", Map.of(), Set.of()));
        assertEquals("{not json", Files.readString(file));
        assertFalse(MenuKeyFile.write(dir, "not-a-uuid", "A", "", Map.of(), Set.of()));
        assertFalse(MenuKeyFile.write(null, id, null, null, null, null));
        assertFalse(MenuKeyFile.validServerId(null));
        assertFalse(MenuKeyFile.validServerId(" "));
        assertNull(MenuKeyFile.file(null, id));
        assertFalse(MenuKeyFile.read(null).broken());
        assertEquals("", MenuKeyFile.read(dir.resolve("missing.json")).name());

        Path other = dir.resolve("6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f21.json");
        Files.writeString(other, "{\"schema\":2,\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":{\"a\":1},\"hintHash\":\"\",\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":\"A\",\"hintHash\":1,\"overrides\":[]}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"overrides\":{\"nope\":{\"key\":\"key.keyboard.r\",\"modifiers\":[]}}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"overrides\":{\"gui:shop\":\"r\"}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"overrides\":{\"gui:shop\":{\"key\":\"key.mouse.left\",\"modifiers\":[]}}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"schema\":\"no\"}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"schema\":null,\"name\":\"A\",\"hintHash\":\"\",\"overrides\":null}");
        MenuKeyFile.Data empty = MenuKeyFile.read(other);
        assertFalse(empty.broken());
        assertTrue(empty.overrides().isEmpty());
        Files.writeString(other, "{\"schema\":1,\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}");
        assertFalse(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}");
        assertFalse(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"schema\":\"1\",\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"schema\":1.9,\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());

        String stringSchema = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f23";
        Path stringSchemaFile = MenuKeyFile.file(dir, stringSchema);
        String stringSchemaJson = "{\"schema\":\"1\",\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}";
        Files.writeString(stringSchemaFile, stringSchemaJson);
        assertTrue(MenuKeyFile.read(stringSchemaFile).broken());
        assertFalse(MenuKeyFile.write(dir, stringSchema, "Other", "x", Map.of(), Set.of()));
        assertEquals(stringSchemaJson, Files.readString(stringSchemaFile));

        String fractionalSchema = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f24";
        Path fractionalSchemaFile = MenuKeyFile.file(dir, fractionalSchema);
        String fractionalSchemaJson = "{\"schema\":1.9,\"name\":\"A\",\"hintHash\":\"\",\"overrides\":{}}";
        Files.writeString(fractionalSchemaFile, fractionalSchemaJson);
        assertTrue(MenuKeyFile.read(fractionalSchemaFile).broken());
        assertFalse(MenuKeyFile.write(dir, fractionalSchema, "Other", "x", Map.of(), Set.of()));
        assertEquals(fractionalSchemaJson, Files.readString(fractionalSchemaFile));
        Files.writeString(other, "{\"name\":123,\"hintHash\":\"\",\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":\"A\",\"hintHash\":true,\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":true,\"hintHash\":123,\"overrides\":{}}");
        assertTrue(MenuKeyFile.read(other).broken());
        Files.writeString(other, "{\"name\":null,\"hintHash\":null,\"overrides\":{}}");
        MenuKeyFile.Data nullText = MenuKeyFile.read(other);
        assertFalse(nullText.broken());
        assertEquals("", nullText.name());
        assertEquals("", nullText.hintHash());
        Files.writeString(other, "{\"overrides\":{}}");
        MenuKeyFile.Data missingText = MenuKeyFile.read(other);
        assertFalse(missingText.broken());
        assertEquals("", missingText.name());
        assertEquals("", missingText.hintHash());

        String numericName = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f25";
        Path numericNameFile = MenuKeyFile.file(dir, numericName);
        String numericNameJson = "{\"name\":123,\"hintHash\":\"\",\"overrides\":{}}";
        Files.writeString(numericNameFile, numericNameJson);
        assertTrue(MenuKeyFile.read(numericNameFile).broken());
        assertFalse(MenuKeyFile.write(dir, numericName, "Other", "x", Map.of(), Set.of()));
        assertEquals(numericNameJson, Files.readString(numericNameFile));

        String booleanHint = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f26";
        Path booleanHintFile = MenuKeyFile.file(dir, booleanHint);
        String booleanHintJson = "{\"name\":\"A\",\"hintHash\":true,\"overrides\":{}}";
        Files.writeString(booleanHintFile, booleanHintJson);
        assertTrue(MenuKeyFile.read(booleanHintFile).broken());
        assertFalse(MenuKeyFile.write(dir, booleanHint, "Other", "x", Map.of(), Set.of()));
        assertEquals(booleanHintJson, Files.readString(booleanHintFile));
        String fresh = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f22";
        assertTrue(MenuKeyFile.write(dir, fresh, null, null, null, null));
        assertEquals("", MenuKeyFile.read(MenuKeyFile.file(dir, fresh)).hintHash());
    }

    @Test
    void ownMenusFireOnlyWhileTheServerAllowsThem() {
        var shop = menu("gui", "shop", "Shop", "r");
        Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
        overrides.put("gui:warps", key("g"));
        overrides.put("gui:shop", key("h"));
        overrides.put("gui:gone", MenuKey.chord(null, List.of(), false));
        overrides.put("builtin:look", key("f7"));
        overrides.put("gui:chest", key("e"));

        assertEquals(List.of("gui:shop"), MenuKeyPlan.merge(List.of(shop), overrides, Map.of()).stream().map(MenuKeyPlan.Row::ref).toList());
        List<MenuKeyPlan.Row> rows = MenuKeyPlan.merge(List.of(shop), overrides, Map.of("key.keyboard.e", "Inventory"), true, Map.of("warps", "Warps"));
        assertEquals(List.of("gui:shop", "gui:chest", "gui:warps"), rows.stream().map(MenuKeyPlan.Row::ref).toList());
        assertFalse(rows.get(0).own());
        assertEquals("key.keyboard.h", rows.get(0).effective().key());

        MenuKeyPlan.Row warps = rows.get(2);
        assertTrue(warps.own());
        assertNull(warps.server());
        assertEquals("Warps", warps.title());
        assertEquals("warps", warps.id());
        assertEquals("key.keyboard.g", warps.effective().key());
        assertTrue(warps.fires());

        MenuKeyPlan.Row chest = rows.get(1);
        assertEquals("", chest.title());
        assertFalse(chest.fires());
        assertEquals("Inventory", chest.conflict());
        overrides.put("gui:chest", MenuKey.chord("key.keyboard.e", List.of(), true));
        assertTrue(MenuKeyPlan.merge(List.of(), overrides, Map.of("key.keyboard.e", "Inventory"), true, null).get(0).fires());
        assertTrue(MenuKeyPlan.merge(List.of(), null, Map.of(), true, Map.of()).isEmpty());
    }

    @Test
    void aChordTakenByAnotherMenuOrAVanillaKeyIsNamed() {
        var shop = menu("gui", "shop", "Shop", "r");
        var vault = menu("gui", "vault", "Vault", "shift+g");
        MenuKey.Chord off = MenuKey.chord(null, List.of(), false);
        List<MenuKeyPlan.Row> rows = MenuKeyPlan.merge(List.of(shop, vault), Map.of("gui:vault", off), Map.of());
        assertEquals("gui:shop", MenuKeyPlan.taken(rows, "gui:warps", key("r")).ref());
        assertNull(MenuKeyPlan.taken(rows, "gui:shop", key("r")), "its own key is not taken");
        assertNull(MenuKeyPlan.taken(rows, "gui:warps", key("shift+g")), "an off row uses no key");
        assertNull(MenuKeyPlan.taken(rows, "gui:warps", key("shift+r")), "modifiers make another chord");
        assertNull(MenuKeyPlan.taken(rows, "gui:warps", off));
        assertNull(MenuKeyPlan.taken(null, "gui:warps", key("r")));
        assertNull(MenuKeyPlan.taken(java.util.Arrays.asList(null, rows.get(0)), "gui:shop", key("r")));

        Map<String, String> vanilla = Map.of("key.keyboard.q", "Drop");
        assertEquals("Drop", MenuKeyPlan.vanilla(key("q"), vanilla));
        assertEquals("Drop", MenuKeyPlan.vanilla(key("ctrl+q"), vanilla), "vanilla reads the key without modifiers");
        assertNull(MenuKeyPlan.vanilla(key("g"), vanilla));
        assertNull(MenuKeyPlan.vanilla(off, vanilla));
        assertNull(MenuKeyPlan.vanilla(key("q"), null));
        assertNull(MenuKeyPlan.vanilla(null, vanilla));
    }

    @Test
    void choicesLeaveOutMenusThatAlreadyHaveARow() {
        var shop = menu("gui", "shop", "Shop", "r");
        List<MenuKeyPlan.Row> rows = MenuKeyPlan.merge(List.of(shop), Map.of("gui:warps", key("g")), Map.of(), true, Map.of());
        List<MenuKeyPlan.Addable> addable = java.util.Arrays.asList(new MenuKeyPlan.Addable("warps", "Warps"), new MenuKeyPlan.Addable("zoo", "aviary"),
                null, new MenuKeyPlan.Addable("NOT valid", "x"), new MenuKeyPlan.Addable("bank", ""), new MenuKeyPlan.Addable("shop", "Shop"),
                new MenuKeyPlan.Addable("arena", null));
        List<MenuKeyPlan.Addable> choices = MenuKeyPlan.choices(addable, rows);
        assertEquals(List.of("arena", "zoo", "bank"), choices.stream().map(MenuKeyPlan.Addable::id).toList());
        assertEquals("bank", MenuKeyPlan.label(choices.get(2)));
        assertEquals("aviary", MenuKeyPlan.label(choices.get(1)));
        assertTrue(MenuKeyPlan.choices(null, null).isEmpty());
        assertEquals(1, MenuKeyPlan.choices(List.of(new MenuKeyPlan.Addable("shop", "Shop")), java.util.Arrays.asList((MenuKeyPlan.Row) null)).size());
    }

    @Test
    void ownRowsCountAsLiveOnlyWhileAllowed() {
        var shop = menu("gui", "shop", "Shop", "r");
        Map<String, MenuKey.Chord> overrides = new LinkedHashMap<>();
        overrides.put("gui:warps", key("g"));
        overrides.put("gui:old", MenuKey.chord(null, List.of(), false));
        overrides.put("builtin:look", key("f7"));
        assertEquals(Set.of("gui:shop", "gui:warps"), MenuKeyPlan.live(java.util.Arrays.asList(shop, null), overrides, true));
        assertEquals(Set.of("gui:shop"), MenuKeyPlan.live(List.of(shop), overrides, false));
        assertTrue(MenuKeyPlan.live(null, null, true).isEmpty());

        Map<String, MenuKey.Chord> crowded = new LinkedHashMap<>(overrides);
        for (int i = 0; i < Limits.MAX_PERSONAL_KEY_ROWS; i++) crowded.put("gui:a" + i, MenuKey.chord(null, List.of(), false));
        Map<String, MenuKey.Chord> kept = MenuKeyPlan.prune(crowded, MenuKeyPlan.live(List.of(shop), crowded, true));
        assertTrue(kept.containsKey("gui:warps"), "the player's own menu stays while leftovers go");
    }

    @Test
    void theCloseLineComesOnceForAMenuAKeyJustOpened() {
        long at = 1_000_000;
        assertTrue(MenuKeyPlan.closeHint("gui:shop", at, at + 300, "gui:shop", List.of()));
        assertTrue(MenuKeyPlan.closeHint("gui:shop", at, at, "gui:shop", null));
        assertFalse(MenuKeyPlan.closeHint("gui:shop", at, at + 300, "gui:shop", List.of("gui:shop")), "seen before");
        assertFalse(MenuKeyPlan.closeHint("gui:shop", at, at + 300, "gui:vault", List.of()), "another GUI opened");
        assertFalse(MenuKeyPlan.closeHint("gui:shop", at, at + MenuKeyPlan.KEY_OPEN_WINDOW_MS + 1, "gui:shop", List.of()), "too late");
        assertFalse(MenuKeyPlan.closeHint("gui:shop", at, at - 1, "gui:shop", List.of()), "the clock went back");
        assertFalse(MenuKeyPlan.closeHint(null, at, at, "gui:shop", List.of()), "no key was pressed");
        assertFalse(MenuKeyPlan.closeHint("gui:shop", at, at, null, List.of()));

        assertEquals(List.of("gui:a", "gui:b"), MenuKeyPlan.seen(java.util.Arrays.asList("gui:b", "gui:a", "nope", null), "gui:b"));
        assertEquals(List.of("gui:a"), MenuKeyPlan.seen(List.of("gui:a"), "not a ref"));
        assertEquals(List.of("builtin:editor"), MenuKeyPlan.seen(null, "builtin:editor"));
        List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < Limits.MAX_SEEN_KEY_HINTS + 5; i++) many.add("gui:m" + i);
        List<String> capped = MenuKeyPlan.seen(many, "gui:new");
        assertEquals(Limits.MAX_SEEN_KEY_HINTS, capped.size());
        assertEquals("gui:new", capped.getLast());
        assertFalse(capped.contains("gui:m0"), "the oldest go first");
    }

    @Test
    void seenHintsRoundTripAndABadListMarksTheFileBroken(@TempDir Path dir) throws Exception {
        String id = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f20";
        assertTrue(MenuKeyFile.write(dir, id, "S", "", Map.of(), Set.of(), List.of("gui:shop", "gui:shop", "builtin:look")));
        assertEquals(List.of("gui:shop", "builtin:look"), MenuKeyFile.read(MenuKeyFile.file(dir, id)).seen());
        assertTrue(MenuKeyFile.write(dir, id, "S", "", Map.of(), Set.of()));
        assertEquals(List.of(), MenuKeyFile.read(MenuKeyFile.file(dir, id)).seen());

        Path file = MenuKeyFile.file(dir, id);
        Files.writeString(file, "{\"name\":\"S\",\"hintHash\":\"\",\"overrides\":{},\"seen\":null}");
        assertEquals(List.of(), MenuKeyFile.read(file).seen());
        Files.writeString(file, "{\"seen\":\"gui:shop\"}");
        assertTrue(MenuKeyFile.read(file).broken());
        Files.writeString(file, "{\"seen\":[{\"a\":1}]}");
        assertTrue(MenuKeyFile.read(file).broken());
        Files.writeString(file, "{\"seen\":[\"nope\"]}");
        assertTrue(MenuKeyFile.read(file).broken());
        assertFalse(MenuKeyFile.write(dir, id, "S", "", Map.of(), Set.of(), List.of("gui:shop")));
        assertEquals("{\"seen\":[\"nope\"]}", Files.readString(file));
    }

    @Test
    void mergeSkipsWhatIsNotAMenuAndPruneDropsInvalidRows() {
        assertTrue(MenuKeyPlan.merge(null, null, null).isEmpty());
        var shop = menu("gui", "shop", null, "r");
        var off = new MenuKeyPlan.Published("gui", "gone", "Gone", MenuKey.chord(null, List.of(), false));
        List<MenuKeyPlan.Row> rows = MenuKeyPlan.merge(java.util.Arrays.asList(null, off, shop), null, null);
        assertEquals(1, rows.size());
        assertEquals("", rows.get(0).title());
        assertFalse(rows.get(0).replaced());
        assertTrue(MenuKeyPlan.merge(List.of(shop), Map.of("gui:shop", key("g")), null).get(0).replaced());

        assertEquals("", MenuKeyPlan.hash(null));
        assertEquals("gui:shop", MenuKeyPlan.hash(java.util.Arrays.asList(null, shop, new MenuKeyPlan.Published("nope", "x", "", key("r")))));
        assertNull(hint(null, null));
        assertNull(hint("gui:shop|extra", List.of(shop)));

        Map<String, MenuKey.Chord> messy = new LinkedHashMap<>();
        messy.put(null, key("r"));
        messy.put("nope", key("r"));
        messy.put("gui:shop", null);
        messy.put("gui:keep", key("g"));
        assertEquals(List.of("gui:keep"), List.copyOf(MenuKeyPlan.prune(messy, null).keySet()));
        assertTrue(MenuKeyPlan.prune(null, Set.of()).isEmpty());

        Map<String, MenuKey.Chord> crowded = new LinkedHashMap<>();
        Set<String> published = new java.util.LinkedHashSet<>();
        for (int i = 0; i < Limits.MAX_PERSONAL_KEY_ROWS + 2; i++) {
            String ref = "gui:c" + i;
            crowded.put(ref, key("r"));
            published.add(ref);
        }
        assertEquals(Limits.MAX_PERSONAL_KEY_ROWS, MenuKeyPlan.prune(crowded, published).size());
    }

    /** Tapping a modifier while holding the menu key must not forget it, or letting go of the modifier would fire it again. */
    @Test
    void heldMenuKeyStaysHeldWhileItsMainKeyStaysDownEvenWhenModifiersChange() {
        List<MenuKeyPlan.Row> rows = rowsOf(menu("gui", "shop", "Shop", "g"));
        Set<String> g = Set.of("key.keyboard.g");

        MenuKeyPlan.Tick fired = tick(rows, Set.of(), g, false, false, false, true);
        assertEquals("gui:shop", fired.fire().ref());
        assertEquals(Set.of("gui:shop"), fired.held());

        for (boolean[] mods : new boolean[][]{{true, false, false}, {false, true, false}, {false, false, true}}) {
            MenuKeyPlan.Tick tapped = tick(rows, fired.held(), g, mods[0], mods[1], mods[2], true);
            assertNull(tapped.fire(), "a modifier tap while holding G must not fire");
            assertEquals(Set.of("gui:shop"), tapped.held(), "holding G stays held whatever the modifiers are");
        }

        MenuKeyPlan.Tick stillHeld = tick(rows, Set.of("gui:shop"), g, false, false, false, true);
        assertNull(stillHeld.fire(), "releasing the modifier while G is still down must not fire again");
        assertEquals(Set.of("gui:shop"), stillHeld.held());

        MenuKeyPlan.Tick released = tick(rows, Set.of("gui:shop"), Set.of(), false, false, false, true);
        assertNull(released.fire());
        assertTrue(released.held().isEmpty(), "only releasing the main key re-arms it");

        MenuKeyPlan.Tick refired = tick(rows, released.held(), g, false, false, false, true);
        assertEquals("gui:shop", refired.fire().ref(), "a fresh press after releasing G fires again");
    }

    @Test
    void aChordFiresOnceWhenItsModifiersCompleteItAndStaysHeldAfterTheyLetGo() {
        List<MenuKeyPlan.Row> rows = rowsOf(menu("gui", "shop", "Shop", "shift+r"));
        Set<String> r = Set.of("key.keyboard.r");

        // The main key alone is down, but the chord is not complete, and nothing becomes held yet.
        MenuKeyPlan.Tick incomplete = tick(rows, Set.of(), r, false, false, false, true);
        assertNull(incomplete.fire());
        assertTrue(incomplete.held().isEmpty());

        MenuKeyPlan.Tick fired = tick(rows, incomplete.held(), r, true, false, false, true);
        assertEquals("gui:shop", fired.fire().ref(), "pressing Shift while R is held completes the chord");
        assertEquals(Set.of("gui:shop"), fired.held());

        MenuKeyPlan.Tick modifierLetGo = tick(rows, fired.held(), r, false, false, false, true);
        assertNull(modifierLetGo.fire(), "letting go of Shift while R is held must not fire again");
        assertEquals(Set.of("gui:shop"), modifierLetGo.held());

        MenuKeyPlan.Tick modifierPressedAgain = tick(rows, modifierLetGo.held(), r, true, false, false, true);
        assertNull(modifierPressedAgain.fire(), "pressing Shift again while R is still held must not refire");
        assertEquals(Set.of("gui:shop"), modifierPressedAgain.held());

        MenuKeyPlan.Tick released = tick(rows, modifierPressedAgain.held(), Set.of(), false, false, false, true);
        assertTrue(released.held().isEmpty());

        MenuKeyPlan.Tick refired = tick(rows, released.held(), r, true, false, false, true);
        assertEquals("gui:shop", refired.fire().ref());
    }

    @Test
    void withoutFiringTheTickOnlyPrunesHeldKeys() {
        List<MenuKeyPlan.Row> rows = rowsOf(menu("builtin", "editor", "", "f6"));
        Set<String> f6 = Set.of("key.keyboard.f6");

        MenuKeyPlan.Tick tapped = tick(rows, Set.of("builtin:editor"), f6, true, false, false, false);
        assertNull(tapped.fire());
        assertEquals(Set.of("builtin:editor"), tapped.held(),
                "in the editor the opening press stays held even after a modifier tap, so its repeat is ignored");

        MenuKeyPlan.Tick repeat = tick(rows, Set.of("builtin:editor"), f6, false, false, false, false);
        assertNull(repeat.fire());
        assertEquals(Set.of("builtin:editor"), repeat.held());

        MenuKeyPlan.Tick fresh = tick(rows, Set.of(), f6, false, false, false, false);
        assertNull(fresh.fire(), "the tick adds nothing in the editor; pressed() records the press");
        assertTrue(fresh.held().isEmpty());

        assertTrue(tick(rows, Set.of("builtin:editor"), Set.of(), false, false, false, false).held().isEmpty(),
                "releasing the main key re-arms it in the editor too");
    }

    /** Reachable when a server key equals a player's own-menu key: the server duplicate check covers server bindings only. */
    @Test
    void onePressFiresOnlyTheFirstOfTwoRowsOnTheSameChord() {
        List<MenuKeyPlan.Row> rows = rowsOf(menu("gui", "shop", "Shop", "g"), menu("gui", "warps", "Warps", "g"));
        Set<String> g = Set.of("key.keyboard.g");

        MenuKeyPlan.Tick first = tick(rows, Set.of(), g, false, false, false, true);
        assertEquals("gui:shop", first.fire().ref());
        assertEquals(Set.of("gui:shop", "gui:warps"), first.held(), "the row on the same chord counts as held by this press");

        MenuKeyPlan.Tick stillHeld = tick(rows, first.held(), g, false, false, false, true);
        assertNull(stillHeld.fire(), "one press must not fire the second menu on the same chord on the next tick");
        assertEquals(Set.of("gui:shop", "gui:warps"), stillHeld.held());

        MenuKeyPlan.Tick released = tick(rows, stillHeld.held(), Set.of(), false, false, false, true);
        assertNull(released.fire());
        assertTrue(released.held().isEmpty(), "releasing the key re-arms both rows");

        MenuKeyPlan.Tick refired = tick(rows, released.held(), g, false, false, false, true);
        assertEquals("gui:shop", refired.fire().ref(), "a fresh press fires the first row again, and only it");
    }

    @Test
    void onlyTheFirstMatchingRowFiresAndBadRowsAreSkipped() {
        List<MenuKeyPlan.Row> rows = rowsOf(menu("gui", "shop", "Shop", "g"), menu("gui", "warps", "Warps", "r"));
        Set<String> both = Set.of("key.keyboard.g", "key.keyboard.r");

        MenuKeyPlan.Tick first = tick(rows, Set.of(), both, false, false, false, true);
        assertEquals("gui:shop", first.fire().ref());
        assertEquals(Set.of("gui:shop"), first.held(), "the second key pressed together is not held yet");

        MenuKeyPlan.Tick second = tick(rows, first.held(), both, false, false, false, true);
        assertEquals("gui:warps", second.fire().ref(), "its own press fires on the next tick, as before");
        assertEquals(Set.of("gui:shop", "gui:warps"), second.held());

        assertNull(MenuKeyPlan.tick(null, Set.of("gui:shop"), keyId -> true, false, false, false, true).fire());
        assertTrue(MenuKeyPlan.tick(null, Set.of("gui:shop"), keyId -> true, false, false, false, true).held().isEmpty());
        assertEquals("gui:shop", MenuKeyPlan.tick(rows, null, both::contains, false, false, false, true).fire().ref(),
                "a null held set counts as nothing held");
        MenuKeyPlan.Tick noKeys = MenuKeyPlan.tick(rows, Set.of("gui:shop"), null, false, false, false, true);
        assertNull(noKeys.fire());
        assertTrue(noKeys.held().isEmpty(), "without a way to read the keys nothing is still down");

        MenuKey.Chord off = MenuKey.chord(null, List.of(), false);
        List<MenuKeyPlan.Row> messy = java.util.Arrays.asList(null,
                new MenuKeyPlan.Row("gui:noeffect", "gui", "noeffect", "", key("g"), null, null, true, null, false),
                new MenuKeyPlan.Row("gui:off", "gui", "off", "", key("g"), null, off, true, null, false),
                rows.get(0));
        MenuKeyPlan.Tick onlyShop = tick(messy, Set.of(), Set.of("key.keyboard.g"), false, false, false, true);
        assertEquals("gui:shop", onlyShop.fire().ref(), "null, effect-less and off rows are skipped");
        assertEquals(Set.of("gui:shop"), onlyShop.held());
    }
}
