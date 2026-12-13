package io.zfzfg.mygui.api;

/**
 * The registrations of one plugin. Ids are local: action {@code stop} in namespace {@code companion} is {@code companion:stop} in a GUI.
 *
 * <p>Every method except {@link #namespace()} must be called on the server main thread and throws
 * {@link IllegalStateException} elsewhere. The registration methods ({@code action}, {@code asyncAction},
 * {@code values}, {@code list}, {@code texture}, {@code fragment} and {@code installGui}) throw the same
 * exception while this handle is stale, that is after it was closed or replaced. {@link #namespace()}
 * may be called from any thread, also on a stale handle. {@link #close()} still requires the main
 * thread, but closing a stale handle on it is a no-op and never removes its successor.
 */
public interface GuiExtension extends AutoCloseable {
    /** The namespace. Safe from any thread, also on a stale (closed or replaced) handle. */
    String namespace();

    /**
     * Makes a function available to {@code call} buttons.
     *
     * @param id {@code [a-z0-9_]{1,32}}
     * @throws IllegalArgumentException when the id is null or malformed or already registered here, or when {@code info} or {@code handler} is null
     */
    void action(String id, ActionInfo info, ActionHandler handler);

    /**
     * Like {@link #action}, for work that takes longer than a tick.
     *
     * @param id {@code [a-z0-9_]{1,32}}
     * @throws IllegalArgumentException when the id is null or malformed or already registered here, or when {@code info} or {@code handler} is null
     */
    void asyncAction(String id, ActionInfo info, AsyncActionHandler handler);

    /**
     * Answers {@code {ext:<namespace>.<key>}}. A later call replaces the source.
     * Passing {@code null} replaces the source with none: {@code {ext:…}} values
     * show as their placeholders again and the editor catalog no longer lists this namespace.
     */
    void values(ValueSource source);

    /**
     * Makes a list available to scroll elements. Registering the same name again
     * replaces the previous {@link DataSource} instead of throwing.
     *
     * @throws IllegalArgumentException when {@code source} or {@link DataSource#name()} is null, or the name is not a valid id or does not start with {@code <namespace>-}
     */
    void list(DataSource source);

    /**
     * Stores a picture and returns its hash for {@code style.icon}, {@code background.texture} or {@code bind.icon}. Same picture, same hash.
     * The PNG is decoded and re-encoded, so it passes the same checks as an upload.
     * Store the picture before {@link #installGui(String, String)} when {@code style.icon} or {@code background.texture} uses its hash:
     * installGui rejects a file whose hash is not stored yet ({@code texture_missing}). A {@code bind.icon} hash resolves only when a
     * player opens the GUI, so that texture only needs to be stored before then.
     *
     * @throws IllegalArgumentException when the PNG is rejected
     * @throws java.io.UncheckedIOException when storing the picture fails
     */
    String texture(byte[] png);

    /**
     * Installs or updates a GUI shipped with the plugin. Admin changes the file's {@code editPolicy} allows survive updates.
     * Never throws for a bad file: the result and the log name the problem — except for
     * {@link InstallResult.Status#SKIPPED}, which is returned without checking or logging the file
     * while the plugin is listed in {@code providers.skip-install}.
     *
     * @param pluginVersion your plugin's version (for example {@code getPluginMeta().getVersion()} on Paper), stored
     *     in {@code providers/<id>.meta.json} when a new provider version is saved. A {@code null} version or one
     *     containing a control character (below U+0020 or U+007F) is replaced by {@code "?"} before it is stored.
     *     The version history message {@code "Update from <owner> <version>"} is clipped to 100 characters, so the
     *     end of a long version can be cut off there; the stored provider version keeps the full sanitized text.
     */
    InstallResult installGui(String json, String pluginVersion);

    /**
     * A piece several GUI files share, such as a header with tabs: {@code {"elements": [...], "editPolicy": {...}}}.
     * A GUI file names it in {@code "include": [{"fragment": "nav", "dx": 0, "dy": 0}]}. It is put in place when the GUI installs,
     * so call this first. An admin's change to the result stays on that one GUI.
     * Registering the same name again replaces the previous text.
     *
     * @param name {@code [a-z0-9_-]{1,32}}
     * @throws IllegalArgumentException when the name is null or malformed or the text is null or too large; a refused call stores nothing
     */
    void fragment(String name, String json);

    /**
     * Removes the registrations. Installed GUIs stay, their buttons report as broken until the plugin is back.
     * Must be called on the server main thread and throws {@link IllegalStateException} elsewhere. On the
     * main thread, closing a stale handle (already closed or replaced) is a no-op and does not remove its successor.
     */
    @Override
    void close();
}
