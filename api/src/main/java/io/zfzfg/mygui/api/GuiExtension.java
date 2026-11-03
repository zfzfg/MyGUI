package io.zfzfg.mygui.api;

/** The registrations of one plugin. Ids are local: action {@code stop} in namespace {@code companion} is {@code companion:stop} in a GUI. */
public interface GuiExtension extends AutoCloseable {
    String namespace();

    /**
     * Makes a function available to {@code call} buttons.
     *
     * @param id {@code [a-z0-9_]{1,32}}
     * @throws IllegalArgumentException when the id is malformed or already registered here
     */
    void action(String id, ActionInfo info, ActionHandler handler);

    /** Answers {@code {ext:<namespace>.<key>}}. A later call replaces the source. */
    void values(ValueSource source);

    /**
     * Makes a list available to scroll elements.
     *
     * @throws IllegalArgumentException when {@link DataSource#name()} does not start with {@code <namespace>-}
     */
    void list(DataSource source);

    /**
     * Stores a picture and returns its hash for {@code style.icon} or {@code bind.icon}. Same picture, same hash.
     * The PNG is decoded and re-encoded, so it passes the same checks as an upload.
     *
     * @throws IllegalArgumentException when the PNG is rejected
     */
    String texture(byte[] png);

    /**
     * Installs or updates a GUI shipped with the plugin. Admin changes the file's {@code editPolicy} allows survive updates.
     * Never throws for a bad file: the result and the log name the problem.
     */
    InstallResult installGui(String json, String pluginVersion);

    /** Removes the registrations. Installed GUIs stay, their buttons report as broken until the plugin is back. */
    @Override
    void close();
}
