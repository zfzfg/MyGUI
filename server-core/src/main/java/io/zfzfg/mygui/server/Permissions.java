package io.zfzfg.mygui.server;

/** Permission nodes. Every check runs on the server; the client flags only change what is drawn. */
public final class Permissions {
    public static final String CREATOR = "mygui.creator";
    public static final String ADMIN = "mygui.admin";
    public static final String MANAGE = "mygui.manage";
    /** Required to store a free-text console command. Operators have it by default. */
    public static final String COMMAND_CONSOLE = "mygui.command.console";
    /** View and preview old versions. Granted to creators and managers through plugin.yml. */
    public static final String VERSIONS = "mygui.versions";
    /**
     * Default click right for a console button set to "everyone with GUI access".
     * True for everyone, so a normal player needs no extra node.
     */
    public static final String PUBLIC = "mygui.public";
    public static final String USE_PREFIX = "mygui.use.";
    public static final String USE_ALL = "mygui.use.*";
    public static final String CUSTOMIZE = "mygui.customize";

    private Permissions() {}

    public static String use(String guiId) {
        return USE_PREFIX + guiId;
    }
}
