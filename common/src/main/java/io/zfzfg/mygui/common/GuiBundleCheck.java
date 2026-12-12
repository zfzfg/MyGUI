package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The checks a plugin's GUI file passes. The server's install and the testkit both run these, so a test says what the server will say. */
public final class GuiBundleCheck {
    /**
     * @param json     the file with its fragments in place, null when something is wrong
     * @param gui      the same as a model, null when something is wrong
     * @param problems readable reasons
     */
    public record Prepared(String json, GuiDefinition gui, List<String> problems) {
        private static Prepared refused(String... problems) {
            return refused(List.of(problems));
        }

        private static Prepared refused(List<String> problems) {
            return new Prepared(null, null, problems);
        }
    }

    private static final String SCHEMA_NEWER = "mygui.error.schema_newer";

    private GuiBundleCheck() {}

    /** A plugin's file without a policy releases nothing. Never null afterwards, so it can't read as a GUI without a plugin. */
    public static GuiDefinition decode(String raw) throws GuiCodec.CodecException {
        GuiDefinition gui = GuiCodec.fromJson(raw);
        if (gui.editPolicy == null) gui.editPolicy = new EditPolicy();
        return gui;
    }

    /** What can be said from the file alone, before asking what the server knows. */
    public static Prepared prepare(String source, String namespace, Map<String, String> fragments) {
        if (source == null) return Prepared.refused("No file");
        if (tooLarge(source)) return Prepared.refused("The file is too large");
        String json;
        try {
            // Before anything reads it, so a changed fragment counts as a changed file
            json = GuiFragments.resolve(source, fragments);
        } catch (GuiFragments.Problem e) {
            return Prepared.refused(e.getMessage());
        }
        if (tooLarge(json)) return Prepared.refused("The file is too large with its fragments");
        GuiDefinition gui;
        try {
            gui = decode(json);
        } catch (GuiCodec.CodecException e) {
            // Saying which key failed wouldn't tell a plugin author what to do about this one
            if (SCHEMA_NEWER.equals(e.key)) return Prepared.refused("The file needs a newer MyGUI: this server reads schema " + GuiDefinition.SCHEMA + " and older");
            return Prepared.refused(e.getMessage());
        }
        List<String> problems = ProvidedGuiMerge.checkBundle(gui, namespace);
        if (!problems.isEmpty()) return Prepared.refused(problems);
        if (!Ids.isValid(gui.id)) return Prepared.refused("Invalid GUI id: " + gui.id);
        normalize(gui);
        return new Prepared(json, gui, List.of());
    }

    private static boolean tooLarge(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length > Limits.MAX_GUI_JSON_BYTES;
    }

    /** Brings fields into the form they are stored in, so a later comparison isn't fooled by spelling. */
    public static void normalize(GuiDefinition gui) {
        if (gui.elements == null) return;
        for (Element element : gui.elements) {
            if (element == null) continue;
            // Generated fields exist only in player views, never in a stored GUI
            element.disabled = null;
            element.selected = null;
            element.count = null;
            element.rowIndex = null;
            element.rowTemplate = null;
            if (element.action == null) continue;
            Action action = element.action;
            action.inputs = null;
            if (action.command != null) {
                action.command = CommandText.normalize(action.command);
                if (action.command.isBlank()) action.command = null;
            }
            if (action.more != null) {
                List<String> chain = new ArrayList<>();
                for (String next : action.more) {
                    String clean = CommandText.normalize(next);
                    if (clean != null && !clean.isBlank()) chain.add(clean);
                }
                action.more = chain.isEmpty() ? null : chain;
            }
            if (action.ref != null && action.ref.isBlank()) action.ref = null;
            if (action.args != null && action.args.isEmpty()) action.args = null;
            action.permission = CommandText.permission(action.permission);
            String denied = CommandText.whenDenied(action.whenDenied);
            action.whenDenied = CommandText.whenDeniedOk(action.whenDenied) ? denied : action.whenDenied;
            if (action.confirm != null && action.confirm.isBlank()) action.confirm = null;
            if (action.feedback != null && action.feedback.isBlank()) action.feedback = null;
        }
    }

    /** Linked pages of one plugin arrive one after the other, so a link inside its namespace may not resolve yet. */
    public static List<ValidationIssue> withoutOwnLinks(List<ValidationIssue> issues, String namespace) {
        List<ValidationIssue> out = new ArrayList<>(issues);
        out.removeIf(issue -> "mygui.validation.gui_missing".equals(issue.key()) && issue.args().length > 0
                && String.valueOf(issue.args()[0]).startsWith(namespace + "-"));
        return out;
    }

    public static List<String> describe(List<ValidationIssue> issues) {
        return issues.stream().map(issue -> issue + " " + Arrays.toString(issue.args())).toList();
    }
}
