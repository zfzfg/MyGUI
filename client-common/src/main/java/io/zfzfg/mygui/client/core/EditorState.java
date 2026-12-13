package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.StackLayout;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.EditPolicy;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Das Dokument im Editor: GUI, Auswahl, Undo/Redo und Zwischenablage.
 * Undo arbeitet mit JSON-Schnappschüssen – robust und für ≤ 256 Elemente schnell genug.
 * Jede Änderung ruft vorher {@link #checkpoint()}; Ziehen ruft es nur einmal beim Start.
 */
public final class EditorState {
    private static final int MAX_HISTORY = 100;
    public static final int PASTE_OFFSET = 8;

    private GuiDefinition gui;
    private final Set<String> selection = new LinkedHashSet<>();
    private final Deque<String> undo = new ArrayDeque<>();
    private final Deque<String> redo = new ArrayDeque<>();
    // The redo branch cleared by the latest checkpoint, restored if that checkpoint is dropped as unchanged
    private List<String> redoAtCheckpoint;
    private List<Element> clipboard = List.of();
    private Style styleClipboard;
    // Editor-only and per session, so a designer's working state never reaches the saved GUI
    private final Set<String> locked = new HashSet<>();
    private final Set<String> hidden = new HashSet<>();
    private String savedSnapshot;
    private Map<String, List<ValidationIssue>> issues = Map.of();
    private List<ValidationIssue> guiIssues = List.of();

    public EditorState(GuiDefinition gui) {
        load(gui);
    }

    /** Ersetzt das Dokument (z. B. nach dem Laden vom Server) und leert die Historie. */
    public void load(GuiDefinition gui) {
        this.gui = gui;
        sanitize(gui);
        selection.clear();
        locked.clear();
        hidden.clear();
        undo.clear();
        redo.clear();
        redoAtCheckpoint = null;
        savedSnapshot = GuiCodec.toJson(gui);
        revalidate();
    }

    /**
     * Fills the holes a hand-edited or damaged file can carry. A null list entry cannot be shown or
     * edited, and saving must not bring it back. Explicit JSON nulls survive parsing, so they take the
     * model defaults instead of crashing later.
     */
    static void sanitize(GuiDefinition gui) {
        if (gui.elements == null) gui.elements = new ArrayList<>();
        if (gui.size == null) gui.size = new GuiDefinition.Size(176, 120);
        if (gui.background == null) gui.background = GuiDefinition.Background.plain();
        gui.elements.removeIf(java.util.Objects::isNull);
        Set<String> seenIds = new HashSet<>();
        for (Element e : gui.elements) {
            if (e.id == null) {
                e.id = uniqueId(gui, "element");
            } else if (seenIds.contains(e.id)) {
                // Selection, primary() and find() are keyed by id, so a repeated id would
                // make every later element unreachable. The first keeps its id, so
                // parent and input references still resolve to it.
                String base = e.id.isEmpty() ? "element" : e.id;
                if (base.length() > 28) base = base.substring(0, 28);
                e.id = uniqueId(gui, base);
            }
            seenIds.add(e.id);
            if (e.type == null) e.type = ElementType.BUTTON;
            if (e.rect == null) e.rect = new Rect();
            if (e.playerEditable == null) e.playerEditable = new ArrayList<>();
            else if (e.playerEditable.stream().anyMatch(java.util.Objects::isNull)) {
                e.playerEditable = new ArrayList<>(e.playerEditable);
                e.playerEditable.removeIf(java.util.Objects::isNull);
            }
            if (e.action != null && e.action.type == null) e.action.type = ActionType.CLOSE;
        }
    }

    /**
     * Takes a recovered draft over the open document as one undoable step. Size and refresh stay a
     * plugin's own, like everywhere else. The draft goes through the same cleanup as a loaded file, so
     * a damaged draft cannot crash the editor while rendering.
     */
    public void restoreDraft(GuiDefinition draft) {
        if (draft == null) return;
        checkpoint();
        gui.title = draft.title;
        if (EditLocks.guiFunctionEditable(gui)) gui.size = draft.size;
        gui.background = draft.background;
        if (EditLocks.guiFunctionEditable(gui)) gui.refresh = draft.refresh;
        gui.elements = draft.elements;
        sanitize(gui);
        selection.clear();
        dropMarksOfMissingElements();
        revalidate();
    }

    public GuiDefinition gui() {
        return gui;
    }

    // ── Historie ────────────────────────────────────────────────────────────────

    public void checkpoint() {
        // Tentatively drop the redo branch: a real change supersedes it, but a checkpoint
        // dropped as unchanged by dropCheckpointIfUnchanged() puts it back.
        redoAtCheckpoint = new ArrayList<>(redo);
        undo.push(GuiCodec.toJson(gui));
        if (undo.size() > MAX_HISTORY) undo.removeLast();
        redo.clear();
    }

    /** Drops the last checkpoint when nothing changed (e.g. a click without dragging); returns whether it dropped. */
    public boolean dropCheckpointIfUnchanged() {
        if (!undo.isEmpty() && undo.peek().equals(GuiCodec.toJson(gui))) {
            undo.pop();
            if (redoAtCheckpoint != null) {
                redo.clear();
                redo.addAll(redoAtCheckpoint);
                redoAtCheckpoint = null;
            }
            return true;
        }
        // The checkpoint is still pending, so keep the branch it cleared: a field run
        // drops after every keystroke and may end back at its start value. The next
        // checkpoint, undo, redo or load discards it when the run ends changed.
        return false;
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        redoAtCheckpoint = null;
        redo.push(GuiCodec.toJson(gui));
        restore(undo.pop());
    }

    public void redo() {
        if (redo.isEmpty()) return;
        redoAtCheckpoint = null;
        undo.push(GuiCodec.toJson(gui));
        restore(redo.pop());
    }

    private void restore(String json) {
        gui = GuiCodec.GSON.fromJson(json, GuiDefinition.class);
        selection.removeIf(id -> gui.find(id).isEmpty());
        dropMarksOfMissingElements();
        revalidate();
    }

    public boolean isDirty() {
        return !GuiCodec.toJson(gui).equals(savedSnapshot);
    }

    public void markSaved() {
        markSaved(GuiCodec.toJson(gui));
    }

    /**
     * Marks only the snapshot that was sent to the server as saved. Edits made while the upload
     * was in flight therefore stay dirty. The string must be the exact {@link GuiCodec#toJson}
     * output that was sent: {@link #isDirty()} compares by string, and a round-tripped copy can
     * regain omitted defaults and would never match. A null snapshot falls back to the current GUI.
     */
    public void markSaved(String sentJson) {
        savedSnapshot = sentJson != null ? sentJson : GuiCodec.toJson(gui);
    }

    /** Für neue GUIs, die es auf dem Server noch nicht gibt. */
    public void markUnsaved() {
        savedSnapshot = "";
    }

    // ── Auswahl ─────────────────────────────────────────────────────────────────

    public Set<String> selection() {
        return selection;
    }

    public List<Element> selected() {
        List<Element> out = new ArrayList<>();
        for (Element e : gui.elements) if (selection.contains(e.id)) out.add(e);
        return out;
    }

    /** Das zuletzt gewählte Element; der Eigenschaften-Bereich zeigt dieses. */
    public Element primary() {
        String last = null;
        for (String id : selection) last = id;
        return last == null ? null : gui.find(last).orElse(null);
    }

    public void select(String id, boolean additive) {
        if (!additive) selection.clear();
        if (id == null) return;
        List<String> members = groupMembers(id);
        if (additive && selection.contains(id)) {
            members.forEach(selection::remove);
            return;
        }
        // The clicked element goes last, so it becomes the primary one
        members.forEach(selection::remove);
        selection.addAll(members);
    }

    public void selectAll() {
        selection.clear();
        for (Element e : gui.elements) if (isPickable(e.id)) selection.add(e.id);
    }

    private List<String> groupMembers(String id) {
        List<String> out = new ArrayList<>();
        String group = gui.find(id).map(e -> e.group).orElse(null);
        if (group != null) {
            for (Element e : gui.elements)
                if (group.equals(e.group) && !e.id.equals(id) && isPickable(e.id)) out.add(e.id);
        }
        out.add(id);
        return out;
    }

    /** Joins the selection into one new group. */
    public void groupSelected() {
        List<Element> sel = selected();
        if (sel.size() < 2) return;
        String group = uniqueGroup();
        for (Element e : sel) e.group = group;
        revalidate();
    }

    public void ungroupSelected() {
        for (Element e : selected()) e.group = null;
        revalidate();
    }

    private String uniqueGroup() {
        for (int n = 1; ; n++) {
            String group = "group_" + n;
            if (gui.elements.stream().noneMatch(e -> group.equals(e.group))) return group;
        }
    }

    /** Moves the selection to the next or previous element, skipping locked and hidden ones. */
    public void cycleSelection(int dir) {
        List<Element> list = gui.elements.stream().filter(e -> isPickable(e.id)).toList();
        if (list.isEmpty()) return;
        Element current = primary();
        int index = current == null ? (dir > 0 ? -1 : 0) : list.indexOf(current);
        Element next = list.get(Math.floorMod(index + dir, list.size()));
        selection.clear();
        selection.add(next.id);
    }

    public boolean isPickable(String id) {
        return !locked.contains(id) && !hidden.contains(id);
    }

    public boolean isLocked(String id) {
        return locked.contains(id);
    }

    public boolean isHidden(String id) {
        return hidden.contains(id);
    }

    public void toggleLocked(String id) {
        if (!locked.remove(id)) {
            locked.add(id);
            selection.remove(id);
        }
    }

    public void toggleHidden(String id) {
        if (!hidden.remove(id)) {
            hidden.add(id);
            selection.remove(id);
        }
    }

    /**
     * Locked and hidden are keyed by element id, and a freed id is reused for the next element
     * of that type. Marks for elements that no longer exist must go, or the new element would
     * start out locked or hidden.
     */
    private void dropMarksOfMissingElements() {
        Set<String> ids = new HashSet<>();
        for (Element e : gui.elements) if (e != null && e.id != null) ids.add(e.id);
        locked.retainAll(ids);
        hidden.retainAll(ids);
    }

    /** Oberstes Element unter dem Punkt (GUI-Koordinaten). */
    public Element elementAt(double x, double y) {
        for (int i = gui.elements.size() - 1; i >= 0; i--) {
            Element e = gui.elements.get(i);
            if (isPickable(e.id) && e.rect.contains(x, y)) return e;
        }
        return null;
    }

    // ── Änderungen (Aufrufer setzt vorher checkpoint()) ─────────────────────────

    /** Labels the first source creates. A source can have more columns, they stay available through the value picker. */
    private static final int MAX_WIZARD_COLUMNS = 3;
    private static final String STARTER_ROW = "{row.rank}. {row.name}: {row.value}";

    public boolean canAdd() {
        return gui.elements.size() < Limits.MAX_ELEMENTS;
    }

    /** One of {@code EditPolicy.ELEMENT_GROUPS}. Always true on a GUI no plugin ships. */
    public boolean allows(Element e, String group) {
        return EditLocks.allows(gui, e, group);
    }

    /** Selected elements the plugin keeps from changing this group. The screen names them in a toast. */
    public List<Element> blockedBy(String group) {
        return selected().stream().filter(e -> !allows(e, group)).toList();
    }

    /** Selected elements that can't be deleted, duplicated or reordered. */
    public List<Element> blockedStructure() {
        return selected().stream().filter(e -> !EditLocks.structureEditable(gui, e)).toList();
    }

    private List<Element> selectedAllowing(String group) {
        return selected().stream().filter(e -> allows(e, group)).toList();
    }

    private String newId(String base) {
        if (gui.editPolicy == null) return uniqueId(base);
        // One prefix is the ownership mark. Strip any already there, so duplicating an own element does not grow it.
        String stripped = base;
        while (stripped.startsWith(EditPolicy.CUSTOM_PREFIX)) stripped = stripped.substring(EditPolicy.CUSTOM_PREFIX.length());
        return uniqueId(EditPolicy.CUSTOM_PREFIX + stripped);
    }

    /** A child of a plugin's list would become part of its row template, and the server refuses that. */
    public boolean mayParent(Element parent) {
        return gui.editPolicy == null || !ListExpander.isList(parent) || EditLocks.isCustom(parent);
    }

    /** Where a new element goes when it wasn't dropped anywhere in particular. */
    public int[] defaultDropPoint() {
        List<Rect> zones = EditLocks.zones(gui);
        if (gui.editPolicy == null || zones.isEmpty()) return new int[]{gui.size.w / 2, gui.size.h / 2};
        Rect zone = zones.getFirst();
        return new int[]{zone.x + zone.w / 2, zone.y + zone.h / 2};
    }

    /**
     * Legt ein Element mit Standardwerten an, zentriert auf (cx, cy), und wählt es aus.
     *
     * @return null on a plugin's GUI when the point lies outside every zone
     */
    public Element add(ElementType type, int cx, int cy, String defaultText) {
        if (gui.editPolicy != null && !EditLocks.pointInZone(gui, cx, cy)) return null;
        Element e = new Element(newId(type.id()), type, new Rect(cx - type.defaultWidth / 2, cy - type.defaultHeight / 2, type.defaultWidth, type.defaultHeight));
        if (type.hasText()) e.text = defaultText;
        if (type == ElementType.SLIDER) {
            e.min = 0.0;
            e.max = 100.0;
            e.value = 50.0;
        }
        if (type == ElementType.TOGGLE) e.checked = false;
        if (type == ElementType.ITEM) e.item = "minecraft:diamond";
        clamp(e.rect);
        // Dropped on a list, it becomes part of the row
        for (int i = gui.elements.size() - 1; i >= 0 && type != ElementType.SCROLL; i--) {
            Element o = gui.elements.get(i);
            if (ListExpander.isList(o) && mayParent(o) && o.rect.contains(cx, cy)) {
                e.parent = o.id;
                break;
            }
        }
        clamp(e);
        gui.elements.add(e);
        selection.clear();
        selection.add(e.id);
        revalidate();
        return e;
    }

    /** Leaves what a plugin keeps. */
    public void deleteSelected() {
        Set<String> gone = new HashSet<>();
        for (Element e : selected()) if (EditLocks.structureEditable(gui, e)) gone.add(e.id);
        gui.elements.removeIf(e -> gone.contains(e.id));
        for (Element e : gui.elements) {
            if (e.parent != null && gone.contains(e.parent)) {
                e.parent = null;
                clamp(e);
            }
            // A member of a deleted stack would otherwise fail validation on the missing id
            if (e.stackIn != null && gone.contains(e.stackIn)) e.stackIn = null;
        }
        selection.removeAll(gone);
        dropMarksOfMissingElements();
        revalidate();
    }

    /** Leaves what a plugin keeps. @return how many copies found no place */
    public int duplicateSelected() {
        List<Element> source = selected().stream().filter(e -> EditLocks.structureEditable(gui, e))
                .map(e -> GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(e), Element.class)).toList();
        return insert(source);
    }

    public void copy() {
        clipboard = selectionCopy();
    }

    public List<Element> selectionCopy() {
        return selected().stream().map(e -> GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(e), Element.class)).toList();
    }

    public boolean hasClipboard() {
        return !clipboard.isEmpty();
    }

    /** @return how many elements found no place, see {@link #insert} */
    public int paste() {
        return insert(clipboard);
    }

    /**
     * Adds copies of elements, from the clipboard or a saved block, and selects them.
     * On a plugin's GUI each copy gets the custom prefix and has to land in a zone.
     * When no copy can be added, the previous selection stays unchanged.
     *
     * @return how many were left out for lying outside every zone
     */
    public int insert(List<Element> source) {
        if (source.isEmpty()) return 0;
        int outside = 0;
        // The old selection gives way only once a copy is actually added, so a paste
        // that adds nothing (every copy outside a zone, or the element limit reached)
        // leaves it untouched instead of losing it with no undo step to restore it.
        boolean selectionReplaced = false;
        // A pasted group is a new group, or the copy would select together with its original
        Map<String, String> groups = new HashMap<>();
        Map<String, String> ids = new HashMap<>();
        List<Element> added = new ArrayList<>();
        for (Element src : source) {
            if (!canAdd()) break;
            Element e = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(src), Element.class);
            if (gui.editPolicy != null && !EditLocks.pointInZone(gui, e.rect.x + e.rect.w / 2.0 + PASTE_OFFSET, e.rect.y + e.rect.h / 2.0 + PASTE_OFFSET)) {
                outside++;
                continue;
            }
            e.id = newId(baseOf(src.id));
            // Only a plugin's own GUI can hide, and the copy starts out visible
            e.hidden = null;
            ids.put(src.id, e.id);
            if (src.group != null) e.group = groups.computeIfAbsent(src.group, g -> uniqueGroup());
            e.rect.x += PASTE_OFFSET;
            e.rect.y += PASTE_OFFSET;
            gui.elements.add(e);
            added.add(e);
            if (!selectionReplaced) {
                selection.clear();
                selectionReplaced = true;
            }
            selection.add(e.id);
        }
        // Copied together, a button keeps reading its own copy of the field, and a row its own list
        for (Element e : added) {
            if (ids.containsKey(e.parent)) e.parent = ids.get(e.parent);
            else if (e.parent != null && gui.find(e.parent).filter(this::mayParent).isEmpty()) e.parent = null;
            // Copied with its container, the member follows the copy. Alone, it stays in the original stack.
            if (e.stackIn != null && ids.containsKey(e.stackIn)) e.stackIn = ids.get(e.stackIn);
            rewriteInputReferences(e, ids);
            clamp(e);
        }
        revalidate();
        return outside;
    }

    /** Verschiebt die Auswahl; bleibt innerhalb der GUI. */
    public void moveSelected(int dx, int dy) {
        for (Element e : selectedAllowing(EditPolicy.LAYOUT)) {
            e.rect.x += dx;
            e.rect.y += dy;
            clamp(e);
        }
        revalidate();
    }

    /** Ebene ändern: +1 = nach vorne, -1 = nach hinten. */
    public void reorderSelected(int dir) {
        List<Element> list = gui.elements;
        Set<String> moved = new HashSet<>();
        for (Element e : selected()) if (EditLocks.structureEditable(gui, e)) moved.add(e.id);
        if (dir > 0) {
            for (int i = list.size() - 2; i >= 0; i--)
                if (moved.contains(list.get(i).id) && !moved.contains(list.get(i + 1).id)) java.util.Collections.swap(list, i, i + 1);
        } else {
            for (int i = 1; i < list.size(); i++)
                if (moved.contains(list.get(i).id) && !moved.contains(list.get(i - 1).id)) java.util.Collections.swap(list, i, i - 1);
        }
    }

    /** Moves the selection to the very front or back and keeps its order. */
    public void reorderToEdge(boolean front) {
        List<Element> moved = selected().stream().filter(e -> EditLocks.structureEditable(gui, e)).toList();
        gui.elements.removeAll(moved);
        if (front) gui.elements.addAll(moved);
        else gui.elements.addAll(0, moved);
    }

    /** Moves one element to a list index (0 = back). */
    public void moveToIndex(String id, int index) {
        Element e = gui.find(id).orElse(null);
        if (e == null || !EditLocks.structureEditable(gui, e)) return;
        gui.elements.remove(e);
        gui.elements.add(Math.clamp(index, 0, gui.elements.size()), e);
    }

    /**
     * 0 left, 1 center, 2 right, 3 top, 4 middle, 5 bottom. Several elements align to their
     * common box, a single one to the GUI.
     */
    public void align(int mode) {
        List<Element> sel = selected();
        if (sel.isEmpty()) return;
        int minX = 0, minY = 0, maxX = gui.size.w, maxY = gui.size.h;
        if (sel.size() > 1) {
            minX = minY = Integer.MAX_VALUE;
            maxX = maxY = Integer.MIN_VALUE;
            for (Element e : sel) {
                minX = Math.min(minX, e.rect.x);
                minY = Math.min(minY, e.rect.y);
                maxX = Math.max(maxX, e.rect.right());
                maxY = Math.max(maxY, e.rect.bottom());
            }
        }
        for (Element e : sel) {
            if (!allows(e, EditPolicy.LAYOUT)) continue;
            Rect r = e.rect;
            switch (mode) {
                case 0 -> r.x = minX;
                case 1 -> r.x = (minX + maxX) / 2 - r.w / 2;
                case 2 -> r.x = maxX - r.w;
                case 3 -> r.y = minY;
                case 4 -> r.y = (minY + maxY) / 2 - r.h / 2;
                default -> r.y = maxY - r.h;
            }
            // A box around a scrolled child can reach below the GUI, where other elements may not go
            clamp(e);
        }
        revalidate();
    }

    /** Equal gaps between three or more elements. The outermost two stay where they are. */
    public void distribute(boolean horizontal) {
        List<Element> sel = new ArrayList<>(selected());
        if (sel.size() < 3) return;
        sel.sort(java.util.Comparator.comparingInt(e -> horizontal ? e.rect.x : e.rect.y));
        int size = 0;
        for (Element e : sel) size += horizontal ? e.rect.w : e.rect.h;
        Rect first = sel.getFirst().rect, last = sel.getLast().rect;
        int start = horizontal ? first.x : first.y, end = horizontal ? last.right() : last.bottom();
        double gap = (end - start - size) / (double) (sel.size() - 1), pos = start;
        for (Element e : sel) {
            double at = pos;
            pos += (horizontal ? e.rect.w : e.rect.h) + gap;
            if (!allows(e, EditPolicy.LAYOUT)) continue;
            if (horizontal) e.rect.x = (int) Math.round(at);
            else e.rect.y = (int) Math.round(at);
            // Overlapping elements make the gap negative, and that can push one out of the GUI
            clamp(e);
        }
        revalidate();
    }

    public void copyStyle() {
        Element e = primary();
        if (e != null) styleClipboard = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(e.style()), Style.class);
    }

    public boolean hasStyleClipboard() {
        return styleClipboard != null;
    }

    /** Applies the copied look to the selection. Images and icons are content, so each element keeps its own. */
    public void pasteStyle() {
        if (styleClipboard == null) return;
        for (Element e : selectedAllowing(EditPolicy.STYLE)) {
            Style copy = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(styleClipboard), Style.class);
            copy.icon = e.style().icon;
            e.style = copy;
        }
        revalidate();
    }

    /** Joined length the console confirmation may show before it starts omitting commands. */
    private static final int MAX_CONSOLE_PREVIEW_CHARS = 320;

    /** The commands a confirmation shows, and how many complete commands it leaves out. */
    public record ConsolePreview(List<String> shown, int omitted) {}

    /**
     * Shortens a confirmation list without hiding the cut: commands are shown whole until the
     * budget is spent, then the rest counts as omitted. A single command longer than the budget
     * is shown clipped with an ellipsis, so at least its start stays visible.
     */
    public static ConsolePreview previewConsoleCommands(List<String> fresh) {
        List<String> shown = new ArrayList<>();
        int length = 0;
        for (int i = 0; i < fresh.size(); i++) {
            String command = fresh.get(i);
            int extra = command.length() + (shown.isEmpty() ? 0 : 2);
            if (length + extra <= MAX_CONSOLE_PREVIEW_CHARS) {
                shown.add(command);
                length += extra;
                continue;
            }
            boolean clipped = shown.isEmpty();
            if (clipped) {
                int points = Math.min(MAX_CONSOLE_PREVIEW_CHARS - 1, command.codePointCount(0, command.length()));
                shown.add(command.substring(0, command.offsetByCodePoints(0, points)) + "…");
            }
            return new ConsolePreview(List.copyOf(shown), fresh.size() - i - (clipped ? 1 : 0));
        }
        return new ConsolePreview(List.copyOf(shown), 0);
    }

    /** Console commands that are not in {@code baseline}. An imported GUI uses an empty baseline, so all of them need a confirmation. */
    public static List<String> newConsoleCommands(GuiDefinition gui, Set<String> baseline) {
        List<String> fresh = new ArrayList<>();
        for (String command : consoleCommands(gui)) if (!baseline.contains(command)) fresh.add(command);
        return fresh;
    }

    public static Set<String> consoleCommands(GuiDefinition gui) {
        Set<String> out = new LinkedHashSet<>();
        for (Element e : gui.elements) {
            if (e.action != null && e.action.type == ActionType.RUN_CONSOLE) out.addAll(e.action.commands());
        }
        return out;
    }

    /** Ändert die GUI-Größe und zieht Elemente mit, die sonst herausragen würden. */
    public void resizeGui(int w, int h) {
        if (gui.editPolicy != null) return;
        gui.size.w = Math.max(Limits.MIN_GUI_SIZE, Math.min(Limits.MAX_GUI_WIDTH, w));
        gui.size.h = Math.max(Limits.MIN_GUI_SIZE, Math.min(Limits.MAX_GUI_HEIGHT, h));
        for (Element e : gui.elements) clamp(e);
        revalidate();
    }

    /** Ändert die ID eines Elements. Gibt false zurück, wenn sie ungültig oder vergeben ist. */
    public boolean rename(Element e, String newId) {
        // On a plugin's GUI only own elements have a free id, and the prefix is what makes them own
        if (gui.editPolicy != null && (!EditLocks.isCustom(e) || newId == null || !newId.startsWith(EditPolicy.CUSTOM_PREFIX))) return false;
        if (!io.zfzfg.mygui.common.Ids.isValid(newId) || (gui.find(newId).isPresent() && !newId.equals(e.id))) return false;
        boolean wasSelected = selection.remove(e.id);
        if (locked.remove(e.id)) locked.add(newId);
        if (hidden.remove(e.id)) hidden.add(newId);
        for (Element child : gui.elements) {
            if (e.id.equals(child.parent)) child.parent = newId;
            if (e.id.equals(child.stackIn)) child.stackIn = newId;
        }
        for (Element o : gui.elements) rewriteInputReferences(o, Map.of(e.id, newId));
        e.id = newId;
        if (wasSelected) selection.add(newId);
        revalidate();
        return true;
    }

    /** Texts and commands read a field by its id, and a changed id must not silently break them. */
    private static void rewriteInputReferences(Element o, Map<String, String> ids) {
        java.util.function.UnaryOperator<String> rewrite = text -> Placeholders.fillInputs(text, id -> ids.containsKey(id) ? Placeholders.inputToken(ids.get(id)) : null);
        o.text = rewrite.apply(o.text);
        o.tooltip = rewrite.apply(o.tooltip);
        if (o.action == null) return;
        o.action.command = rewrite.apply(o.action.command);
        o.action.confirm = rewrite.apply(o.action.confirm);
        o.action.confirmYes = rewrite.apply(o.action.confirmYes);
        o.action.confirmNo = rewrite.apply(o.action.confirmNo);
        o.action.feedback = rewrite.apply(o.action.feedback);
        if (o.action.more != null) o.action.more = new ArrayList<>(o.action.more.stream().map(rewrite).toList());
        if (o.action.args != null) o.action.args.replaceAll((name, value) -> rewrite.apply(value));
    }

    /** Changes a field's format. Only a number has a range, only free text a length limit. */
    public void setInputType(Element e, String type) {
        e.inputType = InputRules.TEXT.equals(type) ? null : type;
        boolean number = InputRules.INTEGER.equals(type);
        if (number) {
            if (e.min == null) e.min = 1.0;
            if (e.max == null) e.max = 64.0;
        } else {
            e.min = null;
            e.max = null;
            e.step = null;
            e.persist = null;
        }
        if (!InputRules.TEXT.equals(type)) e.maxLength = null;
        revalidate();
    }

    /** Lowest y the element may reach. Children of a scroll element can go below the GUI. */
    public int maxBottom(Element e) {
        return e.parent != null ? Limits.MAX_SCROLL_BOTTOM : gui.size.h;
    }

    /** Lowest point of all content, for panning the canvas down to scrolled children. */
    public int contentBottom() {
        int bottom = gui.size.h;
        for (Element e : gui.elements) bottom = Math.max(bottom, e.rect.bottom());
        return bottom;
    }

    public void clamp(Element e) {
        Rect r = e.rect;
        int maxBottom = maxBottom(e);
        r.w = Math.max(1, Math.min(gui.size.w, r.w));
        r.h = Math.max(1, Math.min(maxBottom, r.h));
        r.x = Math.max(0, Math.min(gui.size.w - r.w, r.x));
        r.y = Math.max(0, Math.min(maxBottom - r.h, r.y));
        // The server only takes an admin's element inside a zone, so it can't be dragged out and fail on save
        if (gui.editPolicy != null && EditLocks.isCustom(e)) EditLocks.keepInZone(gui, r);
    }

    /** Puts an element into a scroll element, or back out with {@code null}. */
    public void setScrollParent(Element e, String parentId) {
        if (!EditLocks.functionEditable(gui, e)) return;
        e.parent = parentId;
        Element scroll = gui.find(parentId).orElse(null);
        // Players only see what lies inside the area, so an element elsewhere would just vanish
        if (scroll != null && !overlaps(e.rect, scroll.rect)) {
            e.rect.x = scroll.rect.x + 3;
            e.rect.y = scroll.rect.y + 3;
            e.rect.w = Math.min(e.rect.w, Math.max(1, scroll.rect.w - 6));
        }
        clamp(e);
        revalidate();
    }

    private static boolean overlaps(Rect a, Rect b) {
        return a.x < b.right() && b.x < a.right() && a.y < b.bottom() && b.y < a.bottom();
    }

    /** Makes a scroll element a list. A list without a row shows nothing, so the first source brings a starter row. */
    public void setListSource(Element scroll, String source) {
        if (scroll.list == null) scroll.list = new Element.ListConfig();
        scroll.list.source = source;
        boolean hasRow = gui.elements.stream().anyMatch(o -> scroll.id.equals(o.parent));
        if (!hasRow && canAdd()) {
            Rect r = scroll.rect;
            Element row = new Element(newId(ElementType.LABEL.id()), ElementType.LABEL, new Rect(r.x + 3, r.y + 3, Math.max(1, r.w - 6), 10));
            row.text = STARTER_ROW;
            row.parent = scroll.id;
            clamp(row);
            gui.elements.add(row);
        }
        revalidate();
    }

    /**
     * Same, but the first source brings one label per column, spread across the row, so the list shows its data
     * right away. Each label is a normal element the creator can move or delete afterwards.
     */
    public void setListSource(Element scroll, String source, List<String> columns) {
        boolean hasRow = gui.elements.stream().anyMatch(o -> scroll.id.equals(o.parent));
        List<String> shown = columns.stream().limit(MAX_WIZARD_COLUMNS).toList();
        if (hasRow || shown.isEmpty() || gui.elements.size() + shown.size() > Limits.MAX_ELEMENTS) {
            setListSource(scroll, source);
            return;
        }
        if (scroll.list == null) scroll.list = new Element.ListConfig();
        scroll.list.source = source;
        Rect r = scroll.rect;
        int inner = Math.max(shown.size(), r.w - 6);
        // The first column is usually a short rank, the others share what is left
        int first = shown.size() == 1 ? inner : Math.min(inner / shown.size(), 20);
        int rest = shown.size() == 1 ? 0 : (inner - first) / (shown.size() - 1);
        int x = r.x + 3;
        for (int i = 0; i < shown.size(); i++) {
            int w = Math.max(1, i == 0 ? first : rest);
            Element cell = new Element(newId(ElementType.LABEL.id()), ElementType.LABEL, new Rect(x, r.y + 3, w, 10));
            cell.text = "{row." + shown.get(i) + "}";
            cell.parent = scroll.id;
            clamp(cell);
            gui.elements.add(cell);
            x += w;
        }
        revalidate();
    }

    public void clamp(Rect r) {
        r.w = Math.max(1, Math.min(gui.size.w, r.w));
        r.h = Math.max(1, Math.min(gui.size.h, r.h));
        r.x = Math.max(0, Math.min(gui.size.w - r.w, r.x));
        r.y = Math.max(0, Math.min(gui.size.h - r.h, r.y));
    }

    // ── Validation ───────────────────────────────────────────────────────────────

    private BooleanSupplier papiAvailable;
    private Predicate<String> papiValidator;
    private Predicate<String> sourceValidator;

    public void setValidators(BooleanSupplier papiAvailable, Predicate<String> papiValidator, Predicate<String> sourceValidator) {
        this.papiAvailable = papiAvailable;
        this.papiValidator = papiValidator;
        this.sourceValidator = sourceValidator;
        revalidate();
    }

    public void revalidate() {
        // The canvas shows a stack with every member, which is also the most room it can ever need
        StackLayout.apply(gui.elements);
        Map<String, List<ValidationIssue>> map = new HashMap<>();
        List<ValidationIssue> global = new ArrayList<>();
        for (ValidationIssue i : GuiValidator.validate(gui, new ValidationContext(null, null, papiAvailable, papiValidator, sourceValidator, null, null))) {
            if (i.elementId() == null) global.add(i);
            else map.computeIfAbsent(i.elementId(), k -> new ArrayList<>()).add(i);
        }
        issues = map;
        guiIssues = global;
    }

    /** Fügt Probleme hinzu, die der Server beim Speichern gemeldet hat (z. B. unbekannte Aktion). */
    public void addServerIssues(List<ValidationIssue> server) {
        Map<String, List<ValidationIssue>> map = new HashMap<>(issues);
        List<ValidationIssue> global = new ArrayList<>(guiIssues);
        for (ValidationIssue i : server) {
            if (i.elementId() == null) global.add(i);
            else map.computeIfAbsent(i.elementId(), k -> new ArrayList<>()).add(i);
        }
        issues = map;
        guiIssues = global;
    }

    public List<ValidationIssue> issuesOf(String elementId) {
        return issues.getOrDefault(elementId, List.of());
    }

    public List<ValidationIssue> guiIssues() {
        return guiIssues;
    }

    public int issueCount() {
        int n = guiIssues.size();
        for (List<ValidationIssue> l : issues.values()) n += l.size();
        return n;
    }

    // ── IDs ─────────────────────────────────────────────────────────────────────

    public String uniqueId(String base) {
        base = io.zfzfg.mygui.common.Ids.sanitize(base);
        if (base.length() > 28) base = base.substring(0, 28);
        return uniqueId(gui, base);
    }

    private static String uniqueId(GuiDefinition gui, String base) {
        for (int n = 1; ; n++) {
            String id = base + "_" + n;
            if (gui.find(id).isEmpty()) return id;
        }
    }

    private static String baseOf(String id) {
        return id.replaceAll("_\\d+$", "");
    }
}
