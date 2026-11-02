package io.zfzfg.mygui.server;

import java.util.UUID;
import java.util.logging.Logger;

/**
 * Everything that differs between server platforms (Paper today, a Fabric server adapter later).
 * Alle Aufrufe erfolgen auf dem Server-Hauptthread.
 */
public interface PlatformBridge {
    /** {@code paper} oder {@code fabric}, siehe Protocol.SERVER_* */
    String serverType();

    void send(UUID player, byte[] payload);

    boolean hasPermission(UUID player, String permission);

    String name(UUID player);

    void runAsPlayer(UUID player, String command);

    void runAsConsole(String command);

    /**
     * Chat-Meldung aus den Sprachdateien der Plattform (für Spieler ohne Mod und Befehlsausgaben).
     *
     * @param key Schlüssel ohne Präfix, z. B. {@code no_mod}
     */
    void message(UUID player, String key, Object... args);

    Logger logger();
}
