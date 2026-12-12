package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.server.RateLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SmallStoresTest {
    @TempDir
    Path dir;

    @Test
    void brokenAccessFileClosesItsGuiAndStaysOnDisk() throws Exception {
        Files.writeString(dir.resolve("bad.meta.json"), "{ nope");
        Files.writeString(dir.resolve("nomode.meta.json"), "{\"open\":{}}");
        Files.writeString(dir.resolve("badmode.meta.json"), "{\"open\":{\"mode\":\"nonsense\"}}");
        Files.writeString(dir.resolve("array.meta.json"), "[]");
        Files.writeString(dir.resolve("BAD ID.meta.json"), "{}");
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));

        List<String> problems = store.loadAll();

        assertEquals(5, problems.size(), problems.toString());
        for (String id : List.of("bad", "nomode", "badmode", "array")) assertEquals(GuiAccess.ADMIN, store.access(id), id);
        assertEquals("{ nope", Files.readString(dir.resolve("bad.meta.json")));
    }

    @Test
    void accessWithoutAFileIsOpenAndInvalidIdsAreClosed() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));
        store.loadAll();
        assertEquals(GuiAccess.ALL, store.access("shop"));
        assertEquals(GuiAccess.ADMIN, store.access(null));
        assertEquals(GuiAccess.ADMIN, store.access("../shop"));
        assertThrows(IllegalArgumentException.class, () -> store.save("../shop", GuiAccess.ALL));
    }

    @Test
    void accessSurvivesARestart() throws Exception {
        GuiMetaStore store = new GuiMetaStore(dir, Logger.getLogger("test"));
        store.loadAll();
        store.save("shop", GuiAccess.ADMIN);
        GuiMetaStore again = new GuiMetaStore(dir, Logger.getLogger("test"));
        assertEquals(List.of(), again.loadAll());
        assertEquals(GuiAccess.ADMIN, again.access("shop"));
        again.delete("shop");
        assertEquals(GuiAccess.ALL, again.access("shop"));
    }

    @Test
    void playerDataRoundTripAndReset() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        store.unload(player);
        assertEquals("#FF000000", store.forGui(player, "shop").getAsJsonObject("buy").get("style.color").getAsString());
        assertTrue(store.forGui(player, "other").isEmpty());

        store.set(player, "shop", "buy", "style.color", null);
        assertFalse(Files.exists(dir.resolve(player + ".json")), "an empty file is not kept");

        store.set(player, "shop", "buy", "style.color", "#FF000000");
        store.reset(player, null);
        assertTrue(store.forGui(player, "shop").isEmpty());
    }

    @Test
    void brokenPlayerFileIsReadAsEmptyAndLeftInPlace() throws Exception {
        UUID player = UUID.randomUUID();
        Path file = dir.resolve(player + ".json");
        for (String content : new String[]{"{ nope", "[]", "null"}) {
            Files.writeString(file, content);
            PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
            assertTrue(store.forGui(player, "shop").isEmpty(), content);
            assertThrows(IOException.class, () -> store.set(player, "shop", "buy", "style.color", "#FF000000"), content);
            assertThrows(IOException.class, () -> store.reset(player, null), content);
            assertEquals(content, Files.readString(file), "the admin can still repair it");
            assertTrue(store.forGui(player, "shop").isEmpty(), content);

            // Repaired while the player is away
            store.unload(player);
            Files.writeString(file, "{}");
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty(), content);
        }
    }

    @Test
    void aWrongShapeInsideAReadableFileIsReplaced() throws Exception {
        UUID player = UUID.randomUUID();
        Files.writeString(dir.resolve(player + ".json"), "{\"shop\":5}");
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        assertTrue(store.forGui(player, "shop").isEmpty());
        store.set(player, "shop", "buy", "style.color", "#FF000000");
        assertFalse(store.forGui(player, "shop").isEmpty());
    }

    @Test
    void aKeptValueIsWrittenOnlyWhenItChanges() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerDataStore store = new PlayerDataStore(dir, Logger.getAnonymousLogger());
        store.setValue(player, "shop", "volume", "5");
        Path file = dir.resolve(player + ".json");
        Files.writeString(file, "{\"changed\":{}}");
        store.setValue(player, "shop", "volume", "5");
        assertEquals("{\"changed\":{}}", Files.readString(file), "same value, no write");
        store.setValue(player, "shop", "volume", "6");
        assertEquals("6", store.forGui(player, "shop").getAsJsonObject("volume").get(PlayerDataStore.VALUE).getAsString());
    }

    @Test
    void aFailedGroupWriteLeavesMemoryAtTheOldState() throws Exception {
        Path file = dir.resolve("groups.json");
        GroupStore store = new GroupStore(file, Logger.getAnonymousLogger());
        assertTrue(store.loadAll().isEmpty());
        store.create("economy", "Shop");

        Files.createDirectory(dir.resolve("groups.json.tmp"));
        assertThrows(IOException.class, () -> store.create("other", "Other"));
        assertFalse(store.known("other"), "a failed create must not show up in memory");
        assertThrows(IOException.class, () -> store.rename("economy", "Shoppe"));
        assertEquals("Shop", store.title("economy"), "a failed rename keeps the old title");
        assertThrows(IOException.class, () -> store.delete("economy"));
        assertTrue(store.known("economy"), "a failed delete keeps the group");

        Files.delete(dir.resolve("groups.json.tmp"));
        store.create("other", "Other");
        GroupStore again = new GroupStore(file, Logger.getAnonymousLogger());
        assertTrue(again.loadAll().isEmpty());
        assertEquals("Shop", again.title("economy"), "the failed rename and delete never reached the file");
        assertEquals("Other", again.title("other"));
    }

    @Test
    void rateLimiterRefillsOverTimeAndStopsAtTheBurst() {
        AtomicLong clock = new AtomicLong(1000);
        RateLimiter limiter = new RateLimiter(10, 3, clock::get);
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.addAndGet(100);
        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.addAndGet(60_000);
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire(), "a long pause does not save up more than the burst");
    }

    @Test
    void aClockStepBackwardsDoesNotCreateATokenDebt() {
        AtomicLong clock = new AtomicLong(3_600_000);
        RateLimiter limiter = new RateLimiter(10, 1, clock::get);
        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
        clock.set(0);
        assertFalse(limiter.tryAcquire(), "the step itself grants nothing");
        clock.addAndGet(100);
        assertTrue(limiter.tryAcquire(), "refill starts from zero, not from the skipped hour");
    }
}
