package io.zfzfg.mygui.common.model;

import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a click does. A button runs either a template ({@link #ref}) from the server's
 * {@code actions.yml} or a command typed by a creator ({@link #command}). Players never
 * receive {@link #command}, {@link #ref} or {@link #permission}; the server strips them
 * before {@code gui.open}.
 */
public class Action {
    public ActionType type = ActionType.CLOSE;
    /** Template name, the target GUI for {@link ActionType#OPEN_GUI}, or {@code namespace:action} for {@link ActionType#CALL}. */
    public String ref;
    /** Free-text command without a leading slash. Exactly one of {@link #command} and {@link #ref} for {@code run_*}. */
    public String command;
    /** Further commands after {@link #command}, same mode and permission. Not for templates. Stripped from the player view. */
    public List<String> more;
    /** Target of {@link ActionType#OPEN_URL}, http or https. Stripped from the player view. */
    public String url;
    /** Extra permission required to click. Console commands must set one; {@code mygui.public} means everyone. */
    public String permission;
    /** Close the GUI after the command runs. Ignored for {@link ActionType#OPEN_GUI}. */
    public Boolean closeAfter;
    /** Seconds the same player must wait before this button runs again. 0–3600. Lost on relog. */
    public Integer cooldown;
    /** Optional confirm text. The client asks; the server does not treat it as a security check. */
    public String confirm;
    /** Shows the confirm button as dangerous, for things that can't be undone. */
    public Boolean confirmDanger;
    /** Own texts for the confirm dialog's buttons. Without them the button's text and a neutral "keep" text are used. */
    public String confirmYes, confirmNo;
    /** Toast after the command was found. Shown even when the command itself reports failure. */
    public String feedback;
    /**
     * What a player sees when they may open the GUI but may not run this button:
     * {@code null} or {@code normal}, {@code disabled}, {@code hidden}.
     */
    public String whenDenied;
    /** {@link ActionType#CALL}: values for the handler, may hold {row.x}, {param.x} and {input.x}. Stripped from the player view. */
    public java.util.Map<String, String> args;
    /** Set by the server on the player view: the fields the client sends with a click. Not authored. */
    public List<String> inputs;

    public Action() {}

    /** What a player's client gets: the kind, the confirm text and which fields to send. The server keeps the rest for the click. */
    public Action forPlayer() {
        Action view = new Action();
        view.type = type;
        // The client names the menu key on an open_gui button. The id is not a command.
        if (type == ActionType.OPEN_GUI && Ids.isValid(ref)) view.ref = ref;
        view.confirm = confirm;
        view.confirmDanger = confirmDanger;
        view.confirmYes = confirmYes;
        view.confirmNo = confirmNo;
        List<String> needed = inputIds();
        view.inputs = needed.isEmpty() ? null : needed;
        return view;
    }

    /** Elements this action reads through {@code {input.<id>}}. Capped, so a hand-edited file can't make the click packet too large. */
    public List<String> inputIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (String text : commands()) ids.addAll(Placeholders.inputIds(text));
        if (feedback != null) ids.addAll(Placeholders.inputIds(feedback));
        if (type == ActionType.CALL && args != null) for (String value : args.values()) ids.addAll(Placeholders.inputIds(value));
        return ids.stream().limit(Limits.MAX_INPUTS_PER_ACTION).toList();
    }

    /** All free-text commands in run order. */
    public List<String> commands() {
        List<String> out = new ArrayList<>();
        if (command != null && !command.isBlank()) out.add(command);
        if (more != null) for (String next : more) if (next != null && !next.isBlank()) out.add(next);
        return out;
    }

    public Action(ActionType type, String ref) {
        this.type = type;
        this.ref = ref;
    }
}
