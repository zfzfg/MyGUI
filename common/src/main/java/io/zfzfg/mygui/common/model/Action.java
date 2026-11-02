package io.zfzfg.mygui.common.model;

/**
 * What a click does. A button runs either a template ({@link #ref}) from the server's
 * {@code actions.yml} or a command typed by a creator ({@link #command}). Players never
 * receive {@link #command}, {@link #ref} or {@link #permission}; the server strips them
 * before {@code gui.open}.
 */
public class Action {
    public ActionType type = ActionType.CLOSE;
    /** Template name, or the target GUI for {@link ActionType#OPEN_GUI}. */
    public String ref;
    /** Free-text command without a leading slash. Exactly one of {@link #command} and {@link #ref} for {@code run_*}. */
    public String command;
    /** Extra permission required to click. Console commands must set one; {@code mygui.public} means everyone. */
    public String permission;
    /** Close the GUI after the command runs. Ignored for {@link ActionType#OPEN_GUI}. */
    public Boolean closeAfter;
    /** Seconds the same player must wait before this button runs again. 0–3600. Lost on relog. */
    public Integer cooldown;
    /** Optional confirm text. The client asks; the server does not treat it as a security check. */
    public String confirm;
    /** Toast after the command was found. Shown even when the command itself reports failure. */
    public String feedback;
    /**
     * What a player sees when they may open the GUI but may not run this button:
     * {@code null} or {@code normal}, {@code disabled}, {@code hidden}.
     */
    public String whenDenied;

    public Action() {}

    public Action(ActionType type, String ref) {
        this.type = type;
        this.ref = ref;
    }
}
