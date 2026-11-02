package io.zfzfg.mygui.server.storage;

import io.zfzfg.mygui.common.CommandText;

/** Who may open one GUI. Missing meta means {@link #ALL}. A broken meta file means {@link #ADMIN}. */
public final class GuiAccess {
    public enum Mode {
        ALL("all"),
        PERMISSION("permission"),
        ADMIN("admin");

        private final String wire;

        Mode(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public static final GuiAccess ALL = new GuiAccess(Mode.ALL, null);
    public static final GuiAccess ADMIN = new GuiAccess(Mode.ADMIN, null);

    private final Mode mode;
    private final String permission;

    private GuiAccess(Mode mode, String permission) {
        this.mode = mode;
        this.permission = permission;
    }

    public Mode mode() {
        return mode;
    }

    public String permission() {
        return permission;
    }

    /** {@code null} when the mode or the node is not usable. */
    public static GuiAccess parse(String mode, String permission) {
        if (mode == null) return null;
        return switch (mode) {
            case "all" -> ALL;
            case "admin" -> ADMIN;
            case "permission" -> {
                String node = CommandText.permission(permission);
                if (!CommandText.isPermission(node)) yield null;
                yield new GuiAccess(Mode.PERMISSION, node);
            }
            default -> null;
        };
    }
}
