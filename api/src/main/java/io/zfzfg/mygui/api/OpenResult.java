package io.zfzfg.mygui.api;

/** What {@link MyGuiApi#open} did, so the caller can react instead of guessing. */
public enum OpenResult {
    /** The released GUI was sent to the player and is now open. */
    OK,
    /**
     * The player's client has no compatible MyGUI mod, so the GUI was not opened.
     * {@code open} sends no chat message for this result, so telling the player is the caller's job.
     */
    NO_MOD,
    /**
     * No released GUI with that id exists to open.
     * This includes a GUI that exists in the versions but was never released
     * when the player does not hold {@code mygui.versions}. A player with that right gets {@link #NOT_RELEASED} for the same GUI instead.
     * It also covers a released GUI the player may open whose {@code gui.open} packet exceeds the client-bound limits:
     * nothing opens in that case, and the player has already received an error packet instead of the GUI.
     */
    NOT_FOUND,
    /** A released GUI with that id exists, but the player fails its access check and may not open it. */
    NO_PERMISSION,
    /**
     * The GUI exists in the versions but was never released, so {@code open} does not open it.
     * Only a player who holds {@code mygui.versions} gets this result;
     * the same unreleased GUI returns {@link #NOT_FOUND} to everyone else.
     */
    NOT_RELEASED
}
