package io.zfzfg.mygui.common;

/** Gemeinsame Grenzwerte. Client und Server prüfen gegen dieselben Zahlen. */
public final class Limits {
    public static final int MAX_ELEMENTS = 256;
    public static final int MAX_TEXT_LENGTH = 256;
    public static final int MAX_TITLE_LENGTH = 64;
    public static final int MIN_GUI_SIZE = 16;
    public static final int MAX_GUI_WIDTH = 512;
    public static final int MAX_GUI_HEIGHT = 320;
    public static final int MAX_GUIS = 512;
    public static final int MAX_ACTIONS = 256;
    /** Long enough for a tellraw line. */
    public static final int MAX_COMMAND_LENGTH = 1024;
    public static final int MAX_PERMISSION_LENGTH = 128;
    public static final int MAX_COOLDOWN_SECONDS = 3600;
    public static final int MAX_URL_LENGTH = 512;
    /** Commands per button, including the first. */
    public static final int MAX_CHAIN_COMMANDS = 8;
    /** Fields one button can read through {@code {input.<id>}}. Keeps the click far below the packet limit. */
    public static final int MAX_INPUTS_PER_ACTION = 8;
    /** Values one click or close can store. Fields of a GUI are limited anyway, this bounds a forged packet. */
    public static final int MAX_PERSISTED_PER_MESSAGE = 32;
    /** Placeholders one {@code editor.resolve} can ask for. */
    public static final int MAX_RESOLVE_KEYS = 64;
    /** Server-side context of one open GUI. */
    public static final int MAX_PARAMS = 8;
    public static final int MAX_PARAM_VALUE = 64;
    /** Values one {@code call} button hands to its handler. */
    public static final int MAX_CALL_ARGS = 16;
    /** Lowest y a child of a scroll element may reach. */
    public static final int MAX_SCROLL_BOTTOM = 1024;
    public static final int MAX_ANIM_MS = 2000;
    /** Always on, not configurable. Drops extra clicks from a modified client. */
    public static final int MIN_CLICK_GAP_MS = 250;
    public static final int MAX_VERSIONS_PER_GUI = 50;
    public static final int MAX_VERSION_MESSAGE = 100;

    /** Live refresh bounds in seconds (0 = off). */
    public static final int MIN_REFRESH_SECONDS = 1;
    public static final int MAX_REFRESH_SECONDS = 3600;
    /** Dynamic list limits. */
    public static final int MAX_LIST_LIMIT = 100;
    public static final int MIN_ROW_HEIGHT = 6;
    public static final int MAX_ROW_HEIGHT = 120;
    public static final int MAX_LIST_COLUMNS = 32;
    /** Tooltip lines the server sends after filling in values. */
    public static final int MAX_TOOLTIP_LINES = 16;
    /** Upper bound for elements in a player view after list expansion (rows times template size). */
    public static final int MAX_VIEW_ELEMENTS = 1024;

    public static final int MIN_TEXTURE_SIZE = 16;
    public static final int MAX_TEXTURE_SIZE = 256;
    public static final int MAX_TEXTURE_BYTES = 256 * 1024;
    public static final int MAX_GUI_JSON_BYTES = 512 * 1024;
    /** Fragments one plugin GUI can pull in. */
    public static final int MAX_INCLUDES = 16;
    /** Creator-made GUI groups. They only organise the list and apply a design in one step. */
    public static final int MAX_GROUPS = 64;
    public static final int MAX_GROUP_TITLE = 48;

    /** Vanilla begrenzt Custom Payloads vom Client auf 32767 Bytes. */
    public static final int MAX_SERVERBOUND_PACKET = 32_000;
    public static final int MAX_CLIENTBOUND_PACKET = 1024 * 1024;
    /** Schutz gegen Zip-Bomben beim Entpacken. */
    public static final int MAX_INFLATED_BYTES = 1024 * 1024;
    /** Rohdaten pro Chunk; Base64 macht daraus ~24 KiB. */
    public static final int CHUNK_RAW_BYTES = 18 * 1024;
    public static final int MAX_CHUNKS = 64;
    public static final int MAX_OPEN_UPLOADS = 2;
    public static final long UPLOAD_TIMEOUT_MS = 30_000;
    /** A session gets the same texture again only after this long. A real client asks once. */
    public static final long TEXTURE_RESEND_MS = 30_000;

    /** Menus the server may bind to a key. The other GUIs stay on commands, items and buttons. */
    public static final int MAX_MENU_KEYS = 32;
    /** shift, ctrl and alt. The main key is never one of these. */
    public static final int MAX_KEY_MODIFIERS = 3;
    /** Personal rows kept for one server. Rows for menus that are no longer published go first. */
    public static final int MAX_PERSONAL_KEY_ROWS = 64;
    /** Shown name of a server on the keys screen. Same cap as a group title. Not the storage key. */
    public static final int MAX_SERVER_NAME = 48;
    /** Menus whose "G closes" line a client remembers per server. The oldest go first; a forgotten one only hints once more. */
    public static final int MAX_SEEN_KEY_HINTS = 128;
    /**
     * A session gets the list of GUIs it could give its own key again only after this long. The keys screen asks once
     * when it opens, and the client keeps the last list, so a repeated {@code keys.list} can't turn into a stream of rows.
     */
    public static final long ADDABLE_RESEND_MS = 3_000;

    private Limits() {}
}
