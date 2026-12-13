package io.zfzfg.mygui.common.validation;

import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.StackLayout;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Validates a GUI completely. The client uses this for direct element errors,
 * the server rejects any GUI with validation issues on save.
 */
public final class GuiValidator {
    private static final Set<String> ALIGNS = Set.of("left", "center", "right");
    private static final Set<String> FITS = Set.of("stretch", "contain", "cover");

    private GuiValidator() {}

    /** Validates with checks for referenced templates and target GUIs only. */
    public static List<ValidationIssue> validate(GuiDefinition gui, Predicate<String> actionExists, Predicate<String> guiExists) {
        return validate(gui, ValidationContext.of(actionExists, guiExists));
    }

    public static List<ValidationIssue> validate(GuiDefinition gui, ValidationContext context) {
        List<ValidationIssue> out = new ArrayList<>();
        if (gui.schema != GuiDefinition.SCHEMA) out.add(new ValidationIssue(null, "mygui.validation.schema"));
        if (!Ids.isValid(gui.id)) out.add(new ValidationIssue(null, "mygui.validation.gui_id"));
        if (gui.title == null || gui.title.length() > Limits.MAX_TITLE_LENGTH)
            out.add(new ValidationIssue(null, "mygui.validation.title_length", Limits.MAX_TITLE_LENGTH));
        checkPlaceholders(out, null, gui.title, null, gui, context, false);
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
            // "flat" opts one element out of the GUI design; the GUI itself uses null for the plain look
            if (gui.background.skin != null && !Skins.IDS.contains(gui.background.skin)) out.add(new ValidationIssue(null, "mygui.validation.skin"));
        }
        if (gui.elements == null) return out;
        if (gui.elements.size() > Limits.MAX_ELEMENTS) {
            out.add(new ValidationIssue(null, "mygui.validation.too_many_elements", Limits.MAX_ELEMENTS));
            return out;
        }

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
            // Long arithmetic: x + w can overflow int and wrap to a negative edge that looks inside
            if (e.rect == null || e.rect.w < 1 || e.rect.h < 1 || e.rect.x < 0 || e.rect.y < 0
                    || (long) e.rect.x + e.rect.w > gui.size.w || (long) e.rect.y + e.rect.h > (e.parent != null ? Limits.MAX_SCROLL_BOTTOM : gui.size.h))
                out.add(new ValidationIssue(id, "mygui.validation.outside"));
            if (e.text != null && e.text.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            if (e.placeholder != null && e.placeholder.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            checkPlaceholders(out, id, e.text, e, gui, context, e.type != ElementType.TEXT_INPUT);
            checkPlaceholders(out, id, e.tooltip, e, gui, context, true);
            checkPlaceholders(out, id, e.placeholder, e, gui, context, false);
            if (e.list != null) {
                if (e.type != ElementType.SCROLL) {
                    out.add(new ValidationIssue(id, "mygui.validation.list_not_scroll"));
                } else {
                    if (e.list.source == null || e.list.source.isBlank() || !Ids.isValid(e.list.source)) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_source", e.list.source == null ? "" : e.list.source));
                    } else if (context.sourceExists() != null && !context.sourceExists().test(e.list.source)) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_source", e.list.source));
                    }
                    if (e.list.emptyText != null && e.list.emptyText.length() > Limits.MAX_TEXT_LENGTH)
                        out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
                    checkPlaceholders(out, id, e.list.emptyText, e, gui, context, false);
                    if (e.list.slots != null && (e.list.slots < 1 || e.list.limit == null || e.list.slots > e.list.limit))
                        out.add(new ValidationIssue(id, "mygui.validation.list_slots"));
                    if (e.list.limit == null || e.list.limit < 1 || e.list.limit > Limits.MAX_LIST_LIMIT) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_limit", Limits.MAX_LIST_LIMIT));
                    }
                    if (e.list.rowHeight == null || e.list.rowHeight < Limits.MIN_ROW_HEIGHT || e.list.rowHeight > Limits.MAX_ROW_HEIGHT) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_row_height", Limits.MIN_ROW_HEIGHT, Limits.MAX_ROW_HEIGHT));
                    }
                    if (e.list.columns != null && (e.list.columns < 1 || e.list.columns > Limits.MAX_LIST_COLUMNS)) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_columns", Limits.MAX_LIST_COLUMNS));
                    }
                    boolean grid = e.list.columns != null && e.list.columns > 1;
                    if ((grid && e.list.columnWidth == null) || (e.list.columnWidth != null && (e.list.columnWidth < 1 || e.list.columnWidth > Limits.MAX_GUI_WIDTH))) {
                        out.add(new ValidationIssue(id, "mygui.validation.list_column_width", Limits.MAX_GUI_WIDTH));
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
                color(out, id, s.selectedColor);
                color(out, id, s.barColor);
                if (s.variant != null && !Style.VARIANTS.contains(s.variant)) out.add(new ValidationIssue(id, "mygui.validation.variant"));
                if (s.fit != null && !FITS.contains(s.fit)) out.add(new ValidationIssue(id, "mygui.validation.fit"));
                texture(out, id, s.icon);
                if (s.skin != null && !Skins.isValid(s.skin)) out.add(new ValidationIssue(id, "mygui.validation.skin"));
                if (s.scale != null && s.scale != 1 && s.scale != 2) out.add(new ValidationIssue(id, "mygui.validation.scale"));
                if (s.align != null && !ALIGNS.contains(s.align)) out.add(new ValidationIssue(id, "mygui.validation.align"));
            }
            if (e.tooltip != null && e.tooltip.length() > Limits.MAX_TEXT_LENGTH)
                out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
            if (e.type == ElementType.ITEM ? !itemOk(e, gui) : e.item != null) out.add(new ValidationIssue(id, "mygui.validation.item"));
            bindings(out, id, e, gui, context);
            if ((e.hoverSound != null && !Ids.isResource(e.hoverSound)) || (e.clickSound != null && !Ids.isResource(e.clickSound)))
                out.add(new ValidationIssue(id, "mygui.validation.sound"));
            if (e.parent != null) {
                boolean ok = e.type != ElementType.SCROLL && gui.find(e.parent).filter(p -> p.type == ElementType.SCROLL).isPresent();
                if (!ok) out.add(new ValidationIssue(id, "mygui.validation.scroll_parent"));
            }
            if (e.anim != null && (e.anim.preset == null || !Anim.PRESETS.contains(e.anim.preset) || outOfRange(e.anim.duration) || outOfRange(e.anim.delay)))
                out.add(new ValidationIssue(id, "mygui.validation.anim", Limits.MAX_ANIM_MS));
            if (e.group != null && !Ids.isValid(e.group)) out.add(new ValidationIssue(id, "mygui.validation.group"));
            input(out, id, e);
            stack(out, id, e, gui);
            if (e.playerEditable != null) {
                for (String p : e.playerEditable)
                    if (p == null || !Style.PLAYER_EDITABLE.contains(p)) out.add(new ValidationIssue(id, "mygui.validation.player_editable"));
            }
            action(out, id, e, gui, context);
            if (e.action != null) inputRefs(out, id, e.action, gui);
        }
        return out;
    }

    /** A fixed id, a row value on a row template, or nothing when {@code bind.item} supplies it. */
    private static boolean itemOk(Element e, GuiDefinition gui) {
        if (e.item == null) return e.bind != null && e.bind.item != null;
        return Ids.isResource(e.item) || (Placeholders.isRowToken(e.item) && inList(e, gui));
    }

    private static void bindings(List<ValidationIssue> out, String id, Element e, GuiDefinition gui, ValidationContext context) {
        Element.Bindings b = e.bind;
        if (b == null) return;
        boolean progress = e.type == ElementType.PROGRESS;
        boolean input = progress || e.type == ElementType.SLIDER || e.type == ElementType.TOGGLE || e.type == ElementType.TEXT_INPUT;
        boolean ranged = progress || e.type == ElementType.SLIDER || (e.type == ElementType.TEXT_INPUT && InputRules.INTEGER.equals(e.inputType));
        boolean icon = e.type == ElementType.BUTTON || e.type == ElementType.IMAGE;
        bindKey(out, id, b.value, input, e, gui, context);
        bindKey(out, id, b.min, ranged, e, gui, context);
        bindKey(out, id, b.max, ranged, e, gui, context);
        bindKey(out, id, b.visible, true, e, gui, context);
        bindKey(out, id, b.item, e.type == ElementType.ITEM, e, gui, context);
        bindKey(out, id, b.icon, icon, e, gui, context);
        boolean mark = e.type == ElementType.BUTTON || e.type == ElementType.PANEL || e.type == ElementType.IMAGE || e.type == ElementType.ITEM;
        boolean tinted = progress || e.type == ElementType.BUTTON || e.type == ElementType.PANEL || e.type == ElementType.LABEL;
        bindKey(out, id, b.selected, mark, e, gui, context);
        bindKey(out, id, b.enabled, e.type.isClickable(), e, gui, context);
        bindKey(out, id, b.variant, tinted, e, gui, context);
        bindKey(out, id, b.count, e.type == ElementType.ITEM, e, gui, context);
        if (b.selectedValue != null && (b.selected == null || b.selectedValue.length() > Limits.MAX_TEXT_LENGTH))
            out.add(new ValidationIssue(id, "mygui.validation.bind_selected_value", Limits.MAX_TEXT_LENGTH));
    }

    private static void bindKey(List<ValidationIssue> out, String id, String key, boolean fits, Element e, GuiDefinition gui, ValidationContext context) {
        if (key == null) return;
        if (!fits) out.add(new ValidationIssue(id, "mygui.validation.bind_type", key));
        // The placeholder pattern wouldn't even find a key with other characters
        if (!Placeholders.isValidSyntax(key)) out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
        else checkPlaceholders(out, id, "{" + key + "}", e, gui, context, false);
    }

    private static void input(List<ValidationIssue> out, String id, Element e) {
        boolean slider = e.type == ElementType.SLIDER;
        boolean field = e.type == ElementType.TEXT_INPUT;
        if (field ? !InputRules.isKnownType(e.inputType) : e.inputType != null) out.add(new ValidationIssue(id, "mygui.validation.input_type"));
        boolean number = field && InputRules.INTEGER.equals(e.inputType);
        if (number && (e.min == null || e.max == null)) out.add(new ValidationIssue(id, "mygui.validation.input_range_required"));
        if (outsideBounds(e.min) || outsideBounds(e.max) || outsideBounds(e.value))
            out.add(new ValidationIssue(id, "mygui.validation.input_bounds", InputRules.MAX_BOUND));
        // A slider without values falls back to the defaults, so one value alone can already conflict with them
        boolean ranged = slider || e.type == ElementType.PROGRESS || (number && e.min != null && e.max != null);
        if ((e.min != null && e.max != null && e.min >= e.max) || (ranged && InputRules.min(e) >= InputRules.max(e)))
            out.add(new ValidationIssue(id, "mygui.validation.slider_range"));
        else if (ranged && e.step != null && (e.step < 1 || e.step > InputRules.max(e) - InputRules.min(e)))
            out.add(new ValidationIssue(id, "mygui.validation.input_step"));
        if ((slider || e.type == ElementType.PROGRESS) && e.value != null && (e.value < InputRules.min(e) || e.value > InputRules.max(e)))
            out.add(new ValidationIssue(id, "mygui.validation.input_value"));
        if (e.maxLength != null && (e.maxLength < 1 || e.maxLength > Limits.MAX_TEXT_LENGTH))
            out.add(new ValidationIssue(id, "mygui.validation.input_length", Limits.MAX_TEXT_LENGTH));
        // An untouched field sends its start text on click, so it has to pass the same check there
        if (field && e.text != null && !e.text.isEmpty() && InputRules.isKnownType(e.inputType)) {
            InputRules.Result start = InputRules.check(e, new JsonPrimitive(e.text));
            if (!start.isOk()) {
                switch (start.error()) {
                    case "mygui.error.input_length" -> out.add(new ValidationIssue(id, "mygui.validation.input_length", start.args()[0]));
                    case "mygui.error.input_step" -> out.add(new ValidationIssue(id, "mygui.validation.input_step"));
                    default -> out.add(new ValidationIssue(id, "mygui.validation.input_value"));
                }
            }
        }
        if (Boolean.TRUE.equals(e.persist) && !InputRules.canPersist(e)) out.add(new ValidationIssue(id, "mygui.validation.input_persist"));
    }

    private static void stack(List<ValidationIssue> out, String id, Element e, GuiDefinition gui) {
        if (e.stack != null) {
            boolean fits = e.type == ElementType.PANEL || (e.type == ElementType.SCROLL && e.list == null);
            if (!fits) out.add(new ValidationIssue(id, "mygui.validation.stack_type"));
            boolean known = e.stack.dir == null || StackLayout.COLUMN.equals(e.stack.dir) || StackLayout.ROW.equals(e.stack.dir);
            if (!known || outsideSpacing(e.stack.gap) || outsideSpacing(e.stack.padding)) out.add(new ValidationIssue(id, "mygui.validation.stack_values", StackLayout.MAX_SPACING));
            // A scroll grows downward, so only its width can run out
            boolean row = StackLayout.ROW.equals(e.stack.dir);
            if (fits && e.rect != null && (e.type == ElementType.PANEL || row) && StackLayout.extent(e, gui.elements) > (row ? e.rect.w : e.rect.h))
                out.add(new ValidationIssue(id, "mygui.validation.stack_overflow"));
        }
        if (e.stackIn == null) return;
        Element container = gui.find(e.stackIn).orElse(null);
        boolean scroll = container != null && container.type == ElementType.SCROLL;
        // A scroll's members have to be its children to scroll along, a panel has no children
        boolean placed = container != null && container.stack != null && e.stack == null && (scroll ? e.stackIn.equals(e.parent) : e.parent == null);
        if (!placed) out.add(new ValidationIssue(id, "mygui.validation.stack_target", e.stackIn));
    }

    private static boolean outsideSpacing(Integer value) {
        return value != null && (value < 0 || value > StackLayout.MAX_SPACING);
    }

    private static boolean outsideBounds(Double value) {
        return value != null && (value.isNaN() || Math.abs(value) > InputRules.MAX_BOUND);
    }

    /** Fields a command or feedback text reads. The server repeats this on every click, because files can be edited by hand. */
    private static void inputRefs(List<ValidationIssue> out, String id, Action a, GuiDefinition gui) {
        List<String> texts = new ArrayList<>(a.commands());
        if (a.feedback != null) texts.add(a.feedback);
        // A plugin function takes free text as data, a command never does
        boolean call = a.type == ActionType.CALL;
        if (call && a.args != null) a.args.values().stream().filter(Objects::nonNull).forEach(texts::add);
        Set<String> ids = new LinkedHashSet<>();
        for (String text : texts) {
            ids.addAll(Placeholders.inputIds(text));
            if (Placeholders.hasInputToken(Placeholders.fillInputs(text, any -> "")))
                out.add(new ValidationIssue(id, "mygui.validation.input_unknown", text));
        }
        if (ids.size() > Limits.MAX_INPUTS_PER_ACTION) out.add(new ValidationIssue(id, "mygui.validation.input_too_many", Limits.MAX_INPUTS_PER_ACTION));
        for (String ref : ids) inputRef(out, id, ref, gui, !call);
        // Only shown, so it may read any field. Other placeholders were never resolved here and stay plain text.
        Set<String> shown = new LinkedHashSet<>();
        shown.addAll(Placeholders.inputIds(a.confirm));
        shown.addAll(Placeholders.inputIds(a.confirmYes));
        shown.addAll(Placeholders.inputIds(a.confirmNo));
        for (String ref : shown) inputRef(out, id, ref, gui, false);
    }

    private static void inputRef(List<ValidationIssue> out, String id, String ref, GuiDefinition gui, boolean inCommand) {
        Element target = gui.find(ref).orElse(null);
        if (!InputRules.isInput(target)) out.add(new ValidationIssue(id, "mygui.validation.input_unknown", ref));
        else if (inList(target, gui)) out.add(new ValidationIssue(id, "mygui.validation.input_in_list", ref));
        else if (inCommand && !InputRules.usableInCommand(target)) out.add(new ValidationIssue(id, "mygui.validation.input_text_in_command", ref));
    }

    /** Each row gets its own copy, so a field in a row template has no single value to read. */
    public static boolean inList(Element e, GuiDefinition gui) {
        return e != null && e.parent != null && gui.find(e.parent).filter(p -> p.type == ElementType.SCROLL && p.list != null).isPresent();
    }

    private static void checkPlaceholders(List<ValidationIssue> out, String id, String text, Element e, GuiDefinition gui,
                                          ValidationContext context, boolean inputs) {
        checkPlaceholders(out, id, text, e, gui, context, inputs, false);
    }

    private static void checkPlaceholders(List<ValidationIssue> out, String id, String text, Element e, GuiDefinition gui,
                                          ValidationContext context, boolean inputs, boolean inputAndRowElsewhere) {
        if (!Placeholders.hasPlaceholders(text)) return;
        for (String key : Placeholders.extract(text)) {
            // In a dialog or feedback text, inputRefs and rowPlaceholders already check these
            if (inputAndRowElsewhere && (key.startsWith("input.") || key.startsWith("row."))) continue;
            if (!Placeholders.isValidSyntax(key)) {
                out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
                continue;
            }
            if (Placeholders.isInput(key)) {
                if (inputs) inputRef(out, id, Placeholders.inputId(key), gui, false);
                else out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
            } else if (Placeholders.isRow(key)) {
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
                if (context.papiAvailable() != null && !context.papiAvailable().getAsBoolean()) {
                    out.add(new ValidationIssue(id, "mygui.validation.papi_missing", ident));
                } else if (context.papiAllowed() != null && !context.papiAllowed().test(ident)) {
                    out.add(new ValidationIssue(id, "mygui.validation.papi_not_allowed", ident));
                }
            } else if (Placeholders.isParam(key)) {
                if (!Ids.isValid(Placeholders.paramKey(key))) out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
            } else if (Placeholders.isExtLike(key)) {
                if (!Placeholders.isExt(key)) out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
                else if (context.extKnown() != null && !context.extKnown().test(Placeholders.extNamespace(key)))
                    out.add(new ValidationIssue(id, "mygui.validation.ext_unknown", key));
            } else if (!Placeholders.isBuiltIn(key) && !Placeholders.isSupportedStat(key)) {
                String meant = Placeholders.closestKnown(key);
                out.add(meant == null ? new ValidationIssue(id, "mygui.validation.placeholder_unknown", key)
                        : new ValidationIssue(id, "mygui.validation.placeholder_meant", key, "{" + meant + "}"));
            }
        }
    }

    private static boolean outOfRange(Integer ms) {
        return ms != null && (ms < 0 || ms > Limits.MAX_ANIM_MS);
    }

    public static boolean isValid(GuiDefinition gui) {
        return validate(gui, null, null).isEmpty();
    }

    private static void action(List<ValidationIssue> out, String id, Element e, GuiDefinition gui, ValidationContext context) {
        Action a = e.action;
        if (a == null) return;
        if (a.type == null) {
            out.add(new ValidationIssue(id, "mygui.validation.action_type"));
            return;
        }
        if (a.confirm != null && a.confirm.length() > Limits.MAX_TEXT_LENGTH)
            out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
        if (a.feedback != null && a.feedback.length() > Limits.MAX_TEXT_LENGTH)
            out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
        if ((a.confirmYes != null && a.confirmYes.length() > Limits.MAX_TEXT_LENGTH) || (a.confirmNo != null && a.confirmNo.length() > Limits.MAX_TEXT_LENGTH))
            out.add(new ValidationIssue(id, "mygui.validation.text_length", Limits.MAX_TEXT_LENGTH));
        // Shown like a label, so the same placeholders resolve here, except {input.…} and {row.…} which are checked elsewhere
        for (String text : new String[]{a.confirm, a.confirmYes, a.confirmNo, a.feedback})
            checkPlaceholders(out, id, text, e, gui, context, true, true);
        if (a.cooldown != null && (a.cooldown < 0 || a.cooldown > Limits.MAX_COOLDOWN_SECONDS))
            out.add(new ValidationIssue(id, "mygui.validation.cooldown", Limits.MAX_COOLDOWN_SECONDS));
        if (!CommandText.whenDeniedOk(a.whenDenied)) out.add(new ValidationIssue(id, "mygui.validation.when_denied"));
        // Parameters and plugin values are untrusted data. The server refuses this on click as well, files can be edited by hand.
        for (String command : a.commands()) {
            if (Placeholders.hasContextToken(command)) {
                out.add(new ValidationIssue(id, "mygui.validation.command_context"));
                break;
            }
        }
        commandPlaceholders(out, id, a, context);
        rowPlaceholders(out, id, e, gui, a);
        switch (a.type) {
            case CLOSE -> {
                if (a.permission != null && !a.permission.isBlank() && !CommandText.isPermission(CommandText.permission(a.permission)))
                    out.add(new ValidationIssue(id, "mygui.validation.permission"));
            }
            case OPEN_URL -> {
                if (!CommandText.isWebUrl(a.url)) out.add(new ValidationIssue(id, "mygui.validation.url"));
                if (a.permission != null && !a.permission.isBlank() && !CommandText.isPermission(CommandText.permission(a.permission)))
                    out.add(new ValidationIssue(id, "mygui.validation.permission"));
            }
            case OPEN_GUI -> {
                if (!Ids.isValid(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.action_ref"));
                else if (context.guiExists() != null && !context.guiExists().test(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.gui_missing", a.ref));
                if (a.permission != null && !a.permission.isBlank() && !CommandText.isPermission(CommandText.permission(a.permission)))
                    out.add(new ValidationIssue(id, "mygui.validation.permission"));
            }
            case RUN_PLAYER, RUN_CONSOLE -> run(out, id, a, context.actionExists());
            case CALL -> call(out, id, e, gui, context);
        }
    }

    /**
     * A command only ever fills {@code %player%}, the {@code {input.x}} it reads and, on a list template,
     * {@code {row.name}}/{@code {row.rank}}. Those are checked elsewhere, so every other {@code {...}}
     * placeholder would run as literal text. Report it on save with the keys a label gets.
     * {@code {param.…}}/{@code {ext:…}} are already refused above as {@code command_context}.
     */
    private static void commandPlaceholders(List<ValidationIssue> out, String id, Action a, ValidationContext context) {
        for (String command : a.commands()) {
            for (String key : Placeholders.extract(command)) {
                if (key.startsWith("input.") || key.startsWith("row.")
                        || key.startsWith("param.") || key.startsWith("ext:")) continue;
                if (Placeholders.isPapi(key)) {
                    String ident = key.substring(5);
                    if (context.papiAvailable() != null && !context.papiAvailable().getAsBoolean()) {
                        out.add(new ValidationIssue(id, "mygui.validation.papi_missing", ident));
                    } else if (context.papiAllowed() != null && !context.papiAllowed().test(ident)) {
                        out.add(new ValidationIssue(id, "mygui.validation.papi_not_allowed", ident));
                    } else {
                        out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
                    }
                } else {
                    out.add(new ValidationIssue(id, "mygui.validation.placeholder_unknown", key));
                }
            }
        }
    }

    /**
     * A row value only fills on a list template click, and a command there only ever reads the name and the rank.
     * Anything else would be saved but could never run, because the server drops such a click, so it is reported here.
     * Feedback and the confirm texts only show a value, so there any row field is fine inside a list.
     */
    private static void rowPlaceholders(List<ValidationIssue> out, String id, Element e, GuiDefinition gui, Action a) {
        boolean inList = inList(e, gui);
        if (a.type == ActionType.RUN_PLAYER || a.type == ActionType.RUN_CONSOLE) {
            for (String command : a.commands()) {
                String bad = badRow(command, inList);
                if (bad != null) out.add(new ValidationIssue(id, "mygui.validation.placeholder_row_outside", bad));
            }
        }
        if (!inList) {
            for (String text : new String[]{a.feedback, a.confirm, a.confirmYes, a.confirmNo}) {
                String bad = badRow(text, false);
                if (bad != null) out.add(new ValidationIssue(id, "mygui.validation.placeholder_row_outside", bad));
            }
        }
    }

    /** The first row key the server could not fill, or null when every row placeholder in the text fills. */
    private static String badRow(String text, boolean inList) {
        if (text == null) return null;
        String rest = inList ? text.replace("{row.name}", "").replace("{row.rank}", "") : text;
        int at = rest.indexOf("{row.");
        if (at < 0) return null;
        int end = rest.indexOf('}', at);
        return end > at ? rest.substring(at + 1, end) : rest.substring(at + 1);
    }

    private static void call(List<ValidationIssue> out, String id, Element e, GuiDefinition gui, ValidationContext context) {
        Action a = e.action;
        if (!Ids.isCallRef(a.ref)) out.add(new ValidationIssue(id, "mygui.validation.call_ref"));
        else if (context.handlerExists() != null && !context.handlerExists().test(a.ref))
            out.add(new ValidationIssue(id, "mygui.validation.call_missing", a.ref));
        if (!a.commands().isEmpty()) out.add(new ValidationIssue(id, "mygui.validation.command_one"));
        if (a.permission != null && !a.permission.isBlank() && !CommandText.isPermission(CommandText.permission(a.permission)))
            out.add(new ValidationIssue(id, "mygui.validation.permission"));
        if (a.args == null) return;
        boolean bad = a.args.size() > Limits.MAX_CALL_ARGS;
        for (var arg : a.args.entrySet()) {
            String value = arg.getValue();
            bad |= !Ids.isValid(arg.getKey()) || value == null || value.length() > Limits.MAX_TEXT_LENGTH || CommandText.hasControl(value);
            for (String key : Placeholders.extract(value)) {
                if (Placeholders.isRow(key)) {
                    if (!inList(e, gui)) out.add(new ValidationIssue(id, "mygui.validation.placeholder_row_outside", key));
                } else if (Placeholders.isParam(key) ? !Ids.isValid(Placeholders.paramKey(key)) : !Placeholders.isInput(key)) {
                    out.add(new ValidationIssue(id, "mygui.validation.call_arg_placeholder", key));
                }
            }
        }
        if (bad) out.add(new ValidationIssue(id, "mygui.validation.call_args", Limits.MAX_CALL_ARGS, Limits.MAX_TEXT_LENGTH));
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
