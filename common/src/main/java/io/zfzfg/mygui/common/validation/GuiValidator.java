package io.zfzfg.mygui.common.validation;

import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Validates a GUI completely. The client uses this for direct element errors,
 * the server rejects any GUI with validation issues on save.
 */
public final class GuiValidator {
    private static final Set<String> ALIGNS = Set.of("left", "center", "right");
    private static final Set<String> FITS = Set.of("stretch", "contain", "cover");

    private GuiValidator() {}

    /**
     * Validates a GUI with checks for referenced actions and target GUIs.
     */
    public static List<ValidationIssue> validate(GuiDefinition gui, Predicate<String> actionExists, Predicate<String> guiExists) {
        return validate(gui, actionExists, guiExists, null, null, null);
    }

    /**
     * Full validation with allowlists/checkers for actions, GUIs, PAPI and data sources.
     */
    public static List<ValidationIssue> validate(GuiDefinition gui, Predicate<String> actionExists, Predicate<String> guiExists,
                                                 Predicate<String> papiAllowed, Predicate<String> sourceExists) {
        return validate(gui, actionExists, guiExists, null, papiAllowed, sourceExists);
    }

    /**
     * Full validation with allowlists/checkers for actions, GUIs, PAPI availability, PAPI allowlist, and data sources.
     */
    public static List<ValidationIssue> validate(GuiDefinition gui, Predicate<String> actionExists, Predicate<String> guiExists,
                                                 BooleanSupplier papiAvailable, Predicate<String> papiAllowed, Predicate<String> sourceExists) {
        List<ValidationIssue> out = new ArrayList<>();
        if (gui.schema != GuiDefinition.SCHEMA) out.add(new ValidationIssue(null, "mygui.validation.schema"));
        if (!Ids.isValid(gui.id)) out.add(new ValidationIssue(null, "mygui.validation.gui_id"));
        if (gui.title == null || gui.title.length() > Limits.MAX_TITLE_LENGTH)
            out.add(new ValidationIssue(null, "mygui.validation.title_length", Limits.MAX_TITLE_LENGTH));
        checkPlaceholders(out, null, gui.title, null, gui, papiAvailable, papiAllowed);
        if (gui.refresh != null && gui.refresh != 0 && (gui.refresh < Limits.MIN_REFRESH_SECONDS || gui.refresh > Limits.MAX_REFRESH_SECONDS))
            out.add(new ValidationIssue(null, "mygui.validation.refresh", Limits.MIN_REFRESH_SECONDS, Limits.MAX_REFRESH_SECONDS));
        if (gui.size == null || gui.size.w < Limits.MIN_GUI_SIZE || gui.size.h < Limits.MIN_GUI_SIZE
                || gui.size.w > Limits.MAX_GUI_WIDTH || gui.size.h > Limits.MAX_GUI_HEIGHT) {
            out.add(new ValidationIssue(null, "mygui.validation.gui_size", Limits.MAX_GUI_WIDTH, Limits.MAX_GUI_HEIGHT));
            return out;
        }
        if (gui.background != null) {
            color(out, null, gui.background.color);
            color(out, null, gui.background.border);
            color(out, null, gui.background.color2);
            texture(out, null, gui.background.texture);
            if (gui.background.skin != null && !Skins.isValid(gui.background.skin)) out.add(new ValidationIssue(null, "mygui.validation.skin"));
        }
        if (gui.elements == null) return out;
        if (gui.elements.size() > Limits.MAX_ELEMENTS)
            out.add(new ValidationIssue(null, "mygui.validation.too_many_elements", Limits.MAX_ELEMENTS));

        Set<String> ids = new HashSet<>();
        for (Element e : gui.elements) {
            if (e == null) {
                out.add(new ValidationIssue(null, "mygui.validation.element_null"));
                continue;
            }
            String id = e.id;
            if (!Ids.isValid(id)) out.add(new ValidationIssue(id, "mygui.validation.element_id"));
            else if (!ids.add(id)) out.add(new ValidationIssue(id, "mygui.validation.element_id_duplicate"));
            if (e.type == null) {
                out.add(new ValidationIssue(id, "mygui.validation.element_type"));
                continue;
            }
            if (e.rect == null || e.rect.w < 1 || e.rect.h < 1 || e.rect.x < 0 || e.rect.y < 0
                    || e.rect.right() > gui.size.w || e.rect.bottom() > (e.parent != null ? Limits.MAX_SCROLL_BOTTOM : gui.size.h))
                out.add(new ValidationIssue(id, "mygui.validation.outside"));
            if (e.text != null && e.text.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            if (e.placeholder != null && e.placeholder.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            checkPlaceholders(out, id, e.text, e, gui, papiAvailable, papiAllowed);
            checkPlaceholders(out, id, e.tooltip, e, gui, papiAvailable, papiAllowed);
            checkPlaceholders(out, id, e.placeholder, e, gui, papiAvailable, papiAllowed);
            if (e.list != null) {
                if (e.type != ElementType.SCROLL) {
                    out.add(new ValidationIssue(id, "mygui.validation.list_not_scroll"));
                } else {
                    if (e.list.source == null || e.list.source.isBlank() || !Ids.isValid(e.list.source)) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_source", String.valueOf(e.list.source)));
                    } else if (sourceExists != null && !sourceExists.test(e.list.source)) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_source", e.list.source));
                    }
                    if (e.list.limit == null || e.list.limit < 1 || e.list.limit > Limits.MAX_LIST_LIMIT) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_limit", Limits.MAX_LIST_LIMIT));
                    }
                    if (e.list.rowHeight == null || e.list.rowHeight < Limits.MIN_ROW_HEIGHT || e.list.rowHeight > Limits.MAX_ROW_HEIGHT) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_row_height", Limits.MIN_ROW_HEIGHT, Limits.MAX_ROW_HEIGHT));
                    }
                }
            }
            Style s = e.style;
            if (s != null) {
                color(out, id, s.color);
                color(out, id, s.hoverColor);
                color(out, id, s.textColor);
                color(out, id, s.hoverTextColor);
                color(out, id, s.border);
                color(out, id, s.color2);
                if (s.fit != null && !FITS.contains(s.fit)) out.add(new ValidationIssue(id, "mygui.validation.fit"));
                texture(out, id, s.icon);
                if (s.skin != null && !Skins.isValid(s.skin)) out.add(new ValidationIssue(id, "mygui.validation.skin"));
                if (s.scale != null && s.scale != 1 && s.scale != 2) out.add(new ValidationIssue(id, "mygui.validation.scale"));
                if (s.align != null && !ALIGNS.contains(s.align)) out.add(new ValidationIssue(id, "mygui.validation.align"));
            }
            if (e.tooltip != null && e.tooltip.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            if (e.type == ElementType.ITEM ? !Ids.isResource(e.item) : e.item != null) out.add(new ValidationIssue(id, "mygui.validation.item"));
            if ((e.hoverSound != null && !Ids.isResource(e.hoverSound)) || (e.clickSound != null && !Ids.isResource(e.clickSound)))
                out.add(new ValidationIssue(id, "mygui.validation.sound"));
            if (e.parent != null) {
                boolean ok = e.type != ElementType.SCROLL && gui.find(e.parent).filter(p -> p.type == ElementType.SCROLL).isPresent();
                if (!ok) out.add(new ValidationIssue(id, "mygui.validation.scroll_parent"));
            }
            if (e.anim != null && (e.anim.preset == null || !Anim.PRESETS.contains(e.anim.preset) || outOfRange(e.anim.duration) || outOfRange(e.anim.delay)))
                out.add(new ValidationIssue(id, "mygui.validation.anim", Limits.MAX_ANIM_MS));
            if (e.group != null && !Ids.isValid(e.group)) out.add(new ValidationIssue(id, "mygui.validation.group"));
            if (e.min != null && e.max != null && e.min >= e.max) out.add(new ValidationIssue(id, "mygui.validation.slider_range"));
            if (e.playerEditable != null) {
                for (String p : e.playerEditable)
                    if (p == null || !Style.PLAYER_EDITABLE.contains(p)) out.add(new ValidationIssue(id, "mygui.validation.player_editable"));
            }
            action(out, id, e.action, actionExists, guiExists);
        }
        return out;
    }

    private static void checkPlaceholders(List<ValidationIssue> out, String id, String text, Element e, GuiDefinition gui,
                                          BooleanSupplier papiAvailable, Predicate<String> papiAllowed) {
        if (!Placeholders.hasPlaceholders(text)) return;
        for (String key : Placeholders.extract(text)) {
            if (!Placeholders.isValidSyntax(key)) {
                out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
                continue;
            }
            if (Placeholders.isRow(key)) {
                boolean inList = false;
                if (e != null && e.parent != null) {
                    var parent = gui.find(e.parent);
                    inList = parent.isPresent() && parent.get().type == ElementType.SCROLL && parent.get().list != null;
                }
                if (!inList) {
                    out.add(new ValidationIssue(id, "mygui.validation.placeholder_row_outside", key));
                }
            } else if (Placeholders.isPapi(key)) {
                String ident = key.substring(5);
                if (papiAvailable != null && !papiAvailable.getAsBoolean()) {
                    out.add(new ValidationIssue(id, "mygui.validation.papi_missing", ident));
                } else if (papiAllowed != null && !papiAllowed.test(ident)) {
                    out.add(new ValidationIssue(id, "mygui.validation.papi_not_allowed", ident));
                }
            } else if (!Placeholders.isBuiltIn(key) && !Placeholders.isSupportedStat(key)) {
                out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
            }
        }
    }

    private static boolean outOfRange(Integer ms) {
        return ms != null && (ms < 0 || ms > Limits.MAX_ANIM_MS);
    }

    public static boolean isValid(GuiDefinition gui) {
        return validate(gui, null, null).isEmpty();
    }

    private static void action(List<ValidationIssue> out, String id, Action a, Predicate<String> actionExists, Predicate<String> guiExists) {
        if (a == null) return;
        if (a.type == null) {
            out.add(new ValidationIssue(id, "mygui.validation.action_type"));
            return;
        }
        if (a.confirm != null && a.confirm.length() > Limits.MAX_TEXT_LENGTH)
            out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
        if (a.feedback != null && a.feedback.length() > Limits.MAX_TEXT_LENGTH)
            out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
        if (a.cooldown != null && (a.cooldown < 0 || a.cooldown > Limits.MAX_COOLDOWN_SECONDS))
            out.add(new ValidationIssue(id, "mygui.validation.cooldown", Limits.MAX_COOLDOWN_SECONDS));
        if (!CommandText.whenDeniedOk(a.whenDenied)) out.add(new ValidationIssue(id, "mygui.validation.when_denied"));
        switch (a.type) {
            case CLOSE -> {}
            case OPEN_URL -> {
                if (!CommandText.isWebUrl(a.url)) out.add(new ValidationIssue(id, "mygui.validation.url"));
            }
            case OPEN_GUI -> {
                if (!Ids.isValid(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.action_ref"));
                else if (guiExists != null && !guiExists.test(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.gui_missing", a.ref));
            }
            case RUN_PLAYER, RUN_CONSOLE -> run(out, id, a, actionExists);
        }
    }

    private static void run(List<ValidationIssue> out, String id, Action a, Predicate<String> actionExists) {
        boolean hasRef = a.ref != null && !a.ref.isBlank();
        boolean hasCommand = a.command != null && !a.command.isBlank();
        if (hasRef == hasCommand) {
            out.add(new ValidationIssue(id, hasRef ? "mygui.validation.command_one" : "mygui.validation.action_ref"));
            return;
        }
        if (hasRef) {
            if (a.more != null && !a.more.isEmpty()) out.add(new ValidationIssue(id, "mygui.validation.chain_template"));
            if (!Ids.isValid(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.action_ref"));
            else if (actionExists != null && !actionExists.test(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.action_missing", a.ref));
        } else {
            String key = CommandText.validate(CommandText.normalize(a.command));
            if (key != null) out.add(new ValidationIssue(id, key, Limits.MAX_COMMAND_LENGTH));
            if (a.more != null) {
                if (a.more.size() + 1 > Limits.MAX_CHAIN_COMMANDS) out.add(new ValidationIssue(id, "mygui.validation.chain_length", Limits.MAX_CHAIN_COMMANDS));
                for (String next : a.more) {
                    String nextKey = CommandText.validate(CommandText.normalize(next));
                    if (nextKey != null) out.add(new ValidationIssue(id, nextKey, Limits.MAX_COMMAND_LENGTH));
                }
            }
            if (a.type == ActionType.RUN_CONSOLE && (a.permission == null || a.permission.isBlank()))
                out.add(new ValidationIssue(id, "mygui.validation.permission_required"));
        }
        if (a.permission != null && !a.permission.isBlank()) {
            String node = CommandText.permission(a.permission);
            if (!CommandText.isPermission(node)) out.add(new ValidationIssue(id, "mygui.validation.permission"));
        }
    }

    private static void color(List<ValidationIssue> out, String id, String c) {
        if (c != null && !Colors.isValid(c)) out.add(new ValidationIssue(id, "mygui.validation.color", c));
    }

    private static void texture(List<ValidationIssue> out, String id, String hash) {
        if (hash != null && !Ids.isHash(hash)) out.add(new ValidationIssue(id, "mygui.validation.texture"));
    }
}
