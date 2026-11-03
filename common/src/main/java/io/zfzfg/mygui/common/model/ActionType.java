package io.zfzfg.mygui.common.model;

import com.google.gson.annotations.SerializedName;

public enum ActionType {
    /** {@code ref} is the target GUI id. */
    @SerializedName("open_gui") OPEN_GUI,
    @SerializedName("close") CLOSE,
    /** {@code url} opens after the player confirmed it on their client. */
    @SerializedName("open_url") OPEN_URL,
    /** The clicker runs {@code command}, or the template named by {@code ref}. */
    @SerializedName("run_player") RUN_PLAYER,
    /** Console runs {@code command}, or the template named by {@code ref}. For a template the file's {@code as} wins. */
    @SerializedName("run_console") RUN_CONSOLE,
    /** A plugin function. {@code ref} is {@code namespace:action}. Runs no command, so {@link #isRun()} is false. */
    @SerializedName("call") CALL;

    public boolean isCall() {
        return this == CALL;
    }

    public boolean isRun() {
        return this == RUN_PLAYER || this == RUN_CONSOLE;
    }
}
