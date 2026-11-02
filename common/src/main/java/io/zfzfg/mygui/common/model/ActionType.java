package io.zfzfg.mygui.common.model;

import com.google.gson.annotations.SerializedName;

public enum ActionType {
    /** ref = ID der Ziel-GUI */
    @SerializedName("open_gui") OPEN_GUI,
    @SerializedName("close") CLOSE,
    /** ref = Eintrag in der serverseitigen Whitelist */
    @SerializedName("run_player") RUN_PLAYER,
    /** ref = Eintrag in der serverseitigen Whitelist */
    @SerializedName("run_console") RUN_CONSOLE;

    public boolean needsRef() {
        return this != CLOSE;
    }
}
