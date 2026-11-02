package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/** State of one connected player. */
final class Session {
    final UUID player;
    final RateLimiter limiter;
    /** Separate bucket so suggestion traffic cannot starve clicks, and cannot exceed 5/s. */
    final RateLimiter suggests;
    final ChunkAssembler uploads = new ChunkAssembler(Limits.MAX_OPEN_UPLOADS, Math.max(Limits.MAX_GUI_JSON_BYTES, Limits.MAX_TEXTURE_BYTES));
    /** Last accepted click per button, for the fixed 250 ms gap. */
    final Map<String, Long> lastAttempt = new HashMap<>();
    /** Last successful run per button, for the optional cooldown. Cleared on quit. */
    final Map<String, Long> lastRun = new HashMap<>();
    /** True once a valid hello arrived. */
    boolean hasMod;
    String modVersion;
    String locale = "en_us";
    /** GUI this server currently has open for the player. Clicks for anything else are dropped. */
    String openGui;
    /** The GUI was opened with the permission check skipped, so clicks stay allowed. */
    boolean openedByServer;
    int droppedPackets;

    Session(UUID player, LongSupplier clock) {
        this.player = player;
        this.limiter = new RateLimiter(20, 40, clock);
        this.suggests = new RateLimiter(5, 5, clock);
    }
}
