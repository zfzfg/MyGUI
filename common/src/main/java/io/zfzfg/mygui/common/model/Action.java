package io.zfzfg.mygui.common.model;

/** Was ein Klick auslöst. Der Befehl selbst steht nie hier, nur der Name des Whitelist-Eintrags. */
public class Action {
    public ActionType type = ActionType.CLOSE;
    public String ref;

    public Action() {}

    public Action(ActionType type, String ref) {
        this.type = type;
        this.ref = ref;
    }
}
