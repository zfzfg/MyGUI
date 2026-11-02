package io.zfzfg.mygui.common.protocol;

/** Kanal, Version und Nachrichtentypen. Siehe docs/ARCHITEKTUR.md, Abschnitt Protokoll. */
public final class Protocol {
    public static final int VERSION = 1;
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
    public static final String GUI_CLICK = "gui.click";
    public static final String GUI_CLOSED = "gui.closed";
    public static final String GUI_CUSTOM = "gui.custom";
    public static final String GUI_CUSTOM_RESULT = "gui.custom.result";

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

    /** Upload-Arten für {@link #EDITOR_COMMIT} */
    public static final String KIND_GUI = "gui";
    public static final String KIND_TEXTURE = "texture";

    public static final String SERVER_PAPER = "paper";
    public static final String SERVER_FABRIC = "fabric";

    private Protocol() {}
}
