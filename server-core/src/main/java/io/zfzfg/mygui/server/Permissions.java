package io.zfzfg.mygui.server;

/** Permission-Knoten. Alle Prüfungen laufen auf dem Server, der Client zeigt nur an. */
public final class Permissions {
    public static final String CREATOR = "mygui.creator";
    public static final String ADMIN = "mygui.admin";
    public static final String USE_PREFIX = "mygui.use.";
    public static final String USE_ALL = "mygui.use.*";
    public static final String CUSTOMIZE = "mygui.customize";

    private Permissions() {}

    public static String use(String guiId) {
        return USE_PREFIX + guiId;
    }
}
