package io.zfzfg.mygui.api;

import java.util.Map;
import java.util.UUID;

/**
 * Entry point for other plugins. On Paper it comes from the Bukkit {@code ServicesManager}.
 * Every method must be called on the server main thread and throws {@link IllegalStateException} elsewhere,
 * except {@link #apiVersion()}, which is safe from any thread.
 */
public interface MyGuiApi {
    /**
     * The version a plugin was compiled against. Java copies this into the plugin, so it says nothing about the server: ask {@link #apiVersion()}.
     * Raised when the API changes in a way plugins have to know about.
     */
    int API_VERSION = 2;

    /** The version the server runs. Safe from any thread. */
    int apiVersion();

    /**
     * Starts the registrations of one plugin. Everything is removed again when {@code owner} is disabled.
     *
     * @param owner     plugin name
     * @param namespace {@code [a-z0-9_]{1,16}}. GUI ids must start with {@code <namespace>-}.
     * @throws IllegalArgumentException when the owner is null or blank (checked before namespace validation), or when the namespace is malformed or taken by another owner
     */
    GuiExtension register(String owner, String namespace);

    /**
     * Whether the player's client has a compatible MyGUI mod. Without it no GUI can open.
     *
     * @throws NullPointerException when {@code player} is null
     */
    boolean hasMod(UUID player);

    /**
     * Opens the released version of a GUI after the normal access check.
     *
     * @param params server-side context such as a selected object, readable through {@code {param.<key>}}.
     *               At most 8 entries, keys matching {@code [a-z0-9_-]{1,32}}, and non-null values of at most 64 characters.
     *               Never sent to or accepted from the client. A null map counts as empty.
     * @return an {@link OpenResult} saying whether the GUI opened and, when it did not, why.
     *         The results come in this order: {@code NO_MOD} first, then {@code NOT_FOUND}/{@code NOT_RELEASED},
     *         then {@code NO_PERMISSION}, then {@code OK}.
     *         {@code NOT_FOUND} also covers a released GUI the player may open whose {@code gui.open} packet exceeds the client-bound limits:
     *         nothing opens in that case, and the player has already received an error packet instead of the GUI.
     *         This call sends no chat message for any non-{@code OK} result other than that oversized {@code NOT_FOUND} case, so telling the player is otherwise the caller's job.
     *         A null or blank {@code guiId} does not throw: after the parameter check below it returns {@code NOT_FOUND} for a player with the mod (a player without the mod still gets {@code NO_MOD} first), unlike {@link ClickResult#open(String, Map)} where a null or blank id throws at construction
     * @throws IllegalArgumentException when keys or values break the limits. Parameters are validated
     *         first, so this throws before any {@link OpenResult} is returned, also when the result
     *         would otherwise be {@code NO_MOD}, {@code NOT_FOUND}, {@code NOT_RELEASED} or {@code NO_PERMISSION}
     * @throws NullPointerException when {@code player} is null. Parameters are validated first, so bad
     *         parameters throw {@link IllegalArgumentException} before this.
     */
    OpenResult open(UUID player, String guiId, Map<String, String> params);

    /**
     * Closes this player's open GUI.
     *
     * @throws NullPointerException when {@code player} is null
     */
    void close(UUID player);

    /**
     * Rebuilds this player's open GUI on the next tick and sends what changed. Several calls in one tick count once.
     *
     * @throws NullPointerException when {@code player} is null
     */
    void refresh(UUID player);

    /** Same as {@link #refresh} for everyone who has this GUI open. A null {@code guiId} is a no-op on the main thread, but still throws {@link IllegalStateException} off the main thread. */
    void refreshGui(String guiId);

    /**
     * Short message on the player's screen. The text is shown untranslated, but formatting
     * codes and control characters are removed first and the text is cut at 256 characters.
     * A null text shows nothing.
     * @throws NullPointerException when {@code player} is null
     */
    void toast(UUID player, String text);
}
