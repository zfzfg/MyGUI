package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.server.RateLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
        PlayerDataStore store = new PlayerDataStore(dir);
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
    void brokenPlayerFileStartsEmpty() throws Exception {
        UUID player = UUID.randomUUID();
        for (String content : new String[]{"{ nope", "[]", "null", "{\"shop\":5}"}) {
            Files.writeString(dir.resolve(player + ".json"), content);
            PlayerDataStore store = new PlayerDataStore(dir);
            assertTrue(store.forGui(player, "shop").isEmpty(), content);
            store.set(player, "shop", "buy", "style.color", "#FF000000");
            assertFalse(store.forGui(player, "shop").isEmpty(), content);
        }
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
}
