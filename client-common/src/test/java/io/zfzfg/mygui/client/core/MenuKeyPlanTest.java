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

    @Test
    void theHintNamesANewSetOnceAndStaysQuietWhenNothingWasAdded() {
        var shop = menu("gui", "shop", "Shop", "r");
        var editor = menu("builtin", "editor", "", "f6");
        assertNull(MenuKeyPlan.hint("builtin:editor|gui:shop", List.of()));
        assertNull(MenuKeyPlan.hint("builtin:editor|gui:shop", List.of(editor, shop)));
        MenuKeyPlan.Hint first = MenuKeyPlan.hint(null, List.of(shop, editor));
        assertTrue(first.fresh());
        assertEquals(2, first.shown().size());
        assertEquals(0, first.more());
        assertEquals("builtin:editor|gui:shop", first.hash());

        var warps = menu("gui", "warps", "Warps", "g");
        MenuKeyPlan.Hint added = MenuKeyPlan.hint(first.hash(), List.of(shop, editor, warps));
        assertFalse(added.fresh());
        assertEquals(List.of("gui:warps"), added.shown().stream().map(MenuKeyPlan.Published::ref).toList());

        List<MenuKeyPlan.Published> many = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) many.add(menu("gui", "m" + i, "M" + i, "f" + (i + 1)));
        MenuKeyPlan.Hint capped = MenuKeyPlan.hint("", many);
        assertEquals(3, capped.shown().size());
        assertEquals(2, capped.more());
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
        String fresh = "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f22";
        assertTrue(MenuKeyFile.write(dir, fresh, null, null, null, null));
        assertEquals("", MenuKeyFile.read(MenuKeyFile.file(dir, fresh)).hintHash());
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
        assertNull(MenuKeyPlan.hint(null, null));
        assertNull(MenuKeyPlan.hint("gui:shop|extra", List.of(shop)));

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
}
