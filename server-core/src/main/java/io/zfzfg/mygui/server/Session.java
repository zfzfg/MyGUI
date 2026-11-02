package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;

import java.util.UUID;

/** Zustand eines verbundenen Spielers. */
final class Session {
    final UUID player;
    final RateLimiter limiter = new RateLimiter(20, 40);
    final ChunkAssembler uploads = new ChunkAssembler(Limits.MAX_OPEN_UPLOADS, Math.max(Limits.MAX_GUI_JSON_BYTES, Limits.MAX_TEXTURE_BYTES));
    /** true, sobald ein gültiges hello angekommen ist */
    boolean hasMod;
    String modVersion;
    String locale = "en_us";
    /** Die GUI, die der Server diesem Spieler gerade geöffnet hat; nur dafür werden Klicks angenommen */
    String openGui;
    int droppedPackets;

    Session(UUID player) {
        this.player = player;
    }
}
