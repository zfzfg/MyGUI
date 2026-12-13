package io.zfzfg.mygui.api;

/**
 * How the editor offers an action.
 *
 * @param label       shown to creators. Null is shown as the action ref ({@code <namespace>:<id>}).
 * @param description what the button does. Null is omitted in the editor, so no description is sent for this
 *                    action.
 * @param permission  needed by the clicker, and by a creator who stores the action. Null or blank: anyone with
 *                    access to the GUI may click, and storing it needs {@code mygui.command.console}.
 */
public record ActionInfo(String label, String description, String permission) {
    public static ActionInfo of(String label) {
        return new ActionInfo(label, null, null);
    }
}
