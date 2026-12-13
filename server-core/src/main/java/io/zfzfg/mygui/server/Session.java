package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Envelope;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

/** State of one connected player. */
final class Session {
    final UUID player;
    final RateLimiter limiter;
    /** Separate bucket so suggestion traffic cannot starve clicks, and cannot exceed 5/s. */
    final RateLimiter suggests;
    final ChunkAssembler uploads = new ChunkAssembler(Limits.MAX_OPEN_UPLOADS, Math.max(Limits.MAX_GUI_JSON_BYTES, Limits.MAX_TEXTURE_BYTES));
    /** Last accepted click per button, for the fixed 250 ms gap. Row copies key by their template button. */
    final Map<String, Long> lastAttempt = new HashMap<>();
    /** Last successful run per button, for the optional cooldown. Row copies key by their template button. Cleared on quit. */
    final Map<String, Long> lastRun = new HashMap<>();
    /** An {@code asyncAction} still running, per button. Its button stays greyed out and refuses clicks, also in every row copy of its template. Stays when the GUI closes, the work goes on. */
    final Map<String, Pending> pending = new HashMap<>();
    /** When each texture last went to this player, so a repeated request cannot flood the connection. */
    final Map<String, Long> texturesSent = new HashMap<>();
    /** When this player last got the GUIs the keys screen can add, see {@link Limits#ADDABLE_RESEND_MS}. */
    long addableSentAt = Long.MIN_VALUE;

    /** One running async action. {@code startedAt} is not final: a clock that went back restarts its wait in place, so the answer still finds this same entry. */
    static final class Pending {
        long startedAt;
        final Envelope request;

        Pending(long startedAt, Envelope request) {
            this.startedAt = startedAt;
            this.request = request;
        }
    }

    /** True once a valid hello arrived. */
    boolean hasMod;
    String modVersion;
    String locale = "en_us";
    /** GUI this server currently has open for the player. Clicks for anything else are dropped. */
    String openGui;
    /** The GUI was opened with the permission check skipped, so clicks stay allowed. */
    boolean openedByServer;
    int droppedPackets;
    /** Context of the open GUI, for {@code {param.x}} and {@code call} buttons. Only {@code open} and a handler's result set it, no packet can. */
    Map<String, String> params = Map.of();
    /** A plugin asked for a rebuild. Several requests in one tick count once. */
    boolean refreshMarked;

    /** Live refresh interval in seconds, or 0 if disabled. */
    int refreshInterval;
    long nextRefreshTime;
    /** Per element of the open GUI: what the player last received (text, tooltip, disabled). Used for diffs. */
    Map<String, String> lastSent = new HashMap<>();
    String lastSentTitle;
    /** Remembered list data from the server: scrollId -> list of row maps (for clickable rows). */
    final Map<String, java.util.List<Map<String, String>>> lastListData = new HashMap<>();
    /** The player view sent to the client (for mapping clickable row elements to template). */
    io.zfzfg.mygui.common.model.GuiDefinition currentView;
    /** Elements of {@link #currentView} greyed out by {@code bind.enabled}. Their clicks are refused silently, unlike {@code whenDenied} ones. */
    final Set<String> bindDisabled = new HashSet<>();

    void clearOpenGui() {
        openGui = null;
        params = Map.of();
        refreshMarked = false;
        openedByServer = false;
        refreshInterval = 0;
        nextRefreshTime = 0;
        lastSent = new HashMap<>();
        lastSentTitle = null;
        lastListData.clear();
        currentView = null;
        bindDisabled.clear();
    }

    Session(UUID player, LongSupplier clock) {
        this.player = player;
        this.limiter = new RateLimiter(20, 40, clock);
        this.suggests = new RateLimiter(5, 5, clock);
    }
}
