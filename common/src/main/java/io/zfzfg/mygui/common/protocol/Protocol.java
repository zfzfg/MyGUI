package io.zfzfg.mygui.common.protocol;

/** Kanal, Version und Nachrichtentypen. Siehe docs/ARCHITEKTUR.md, Abschnitt Protokoll. */
public final class Protocol {
    public static final int VERSION = 7;
    public static final String NAMESPACE = "mygui";
    public static final String CHANNEL = NAMESPACE + ":main";

    // Handshake
    public static final String HELLO = "hello";
    public static final String WELCOME = "welcome";
    public static final String ERROR = "error";
    public static final String TOAST = "toast";

    // Spieler-Ansicht
    public static final String GUI_OPEN = "gui.open";
    public static final String GUI_CLOSE = "gui.close";
    /** Live update for an open GUI (values diff, row updates). */
    public static final String GUI_UPDATE = "gui.update";
    /** Asks the client to offer a link. The client always shows its confirm screen. */
    public static final String GUI_OPEN_URL = "gui.open_url";
    public static final String GUI_CLICK = "gui.click";
    public static final String GUI_CLOSED = "gui.closed";
    public static final String GUI_CUSTOM = "gui.custom";
    public static final String GUI_CUSTOM_RESULT = "gui.custom.result";
    /** Opens an old version as a preview. Clicks are ignored because the session's open GUI is not set. */
    public static final String GUI_VIEW = "gui.view";

    // Texturen
    public static final String TEXTURE_REQUEST = "texture.request";
    public static final String TEXTURE_CHUNK = "texture.chunk";

    // Editor (nur mit Creator-Recht)
    public static final String EDITOR_OPEN = "editor.open";
    public static final String EDITOR_LIST = "editor.list";
    public static final String EDITOR_LIST_RESULT = "editor.list.result";
    public static final String EDITOR_LOAD = "editor.load";
    public static final String EDITOR_LOAD_RESULT = "editor.load.result";
    public static final String EDITOR_DELETE = "editor.delete";
    public static final String EDITOR_CHUNK = "editor.chunk";
    public static final String EDITOR_COMMIT = "editor.commit";
    public static final String EDITOR_SAVED = "editor.saved";
    public static final String EDITOR_REJECTED = "editor.rejected";
    public static final String EDITOR_ACCESS = "editor.access";
    public static final String EDITOR_VERSIONS = "editor.versions";
    public static final String EDITOR_VERSIONS_RESULT = "editor.versions.result";
    public static final String EDITOR_RELEASE = "editor.release";
    public static final String EDITOR_VERSION_DELETE = "editor.version.delete";
    public static final String EDITOR_SUGGEST = "editor.suggest";
    public static final String EDITOR_SUGGEST_RESULT = "editor.suggest.result";
    public static final String EDITOR_TEST = "editor.test";
    /** Real values of placeholders for the creator asking, for a preview with their own numbers. */
    public static final String EDITOR_RESOLVE = "editor.resolve";
    public static final String EDITOR_RESOLVE_RESULT = "editor.resolve.result";
    /** Puts a plugin's GUI back to what the plugin ships, as a new released version. */
    public static final String EDITOR_RESET = "editor.reset";

    /** Menus the server bound to a key, and the id this client's personal keys are stored under. */
    public static final String KEYS_SYNC = "keys.sync";
    /** Asks for a fresh {@link #KEYS_SYNC}. No right beyond a completed handshake. */
    public static final String KEYS_LIST = "keys.list";
    /** Opens one published menu. The packet names the menu, never a key or a command. */
    public static final String KEYS_ACTIVATE = "keys.activate";
    /** Sets the server key. Needs {@code mygui.manage}. */
    public static final String KEYS_SET = "keys.set";
    /** Removes the server key. Needs {@code mygui.manage}. */
    public static final String KEYS_CLEAR = "keys.clear";

    /** Opens the design list. Not the editor. */
    public static final String LOOK_OPEN = "look.open";
    public static final String LOOK_LIST = "look.list";
    public static final String LOOK_LIST_RESULT = "look.list.result";
    /** Personal or server-default design. Does not write the GUI file. */
    public static final String LOOK_SET = "look.set";
    public static final String LOOK_GROUP = "look.group";
    public static final String LOOK_ALIAS = "look.alias";

    /** Upload kinds for {@link #EDITOR_COMMIT}, plus {@link #EDITOR_SAVED} kinds that are not uploads. */
    public static final String KIND_GUI = "gui";
    public static final String KIND_TEXTURE = "texture";
    public static final String KIND_ACCESS = "access";
    public static final String KIND_RELEASE = "release";
    public static final String KIND_VERSION_DELETE = "version_delete";
    public static final String KIND_TEST = "test";
    public static final String KIND_RESET = "reset";

    public static final String SERVER_PAPER = "paper";
    public static final String SERVER_FABRIC = "fabric";

    private Protocol() {}
}
