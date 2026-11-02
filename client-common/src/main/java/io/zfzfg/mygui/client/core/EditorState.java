package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    private List<Element> clipboard = List.of();
    private String savedSnapshot;
    private Map<String, List<ValidationIssue>> issues = Map.of();
    private List<ValidationIssue> guiIssues = List.of();

    public EditorState(GuiDefinition gui) {
        load(gui);
    }

    /** Ersetzt das Dokument (z. B. nach dem Laden vom Server) und leert die Historie. */
    public void load(GuiDefinition gui) {
        this.gui = gui;
        selection.clear();
        undo.clear();
        redo.clear();
        savedSnapshot = GuiCodec.toJson(gui);
        revalidate();
    }

    public GuiDefinition gui() {
        return gui;
    }

    // ── Historie ────────────────────────────────────────────────────────────────

    public void checkpoint() {
        undo.push(GuiCodec.toJson(gui));
        if (undo.size() > MAX_HISTORY) undo.removeLast();
        redo.clear();
    }

    /** Verwirft den letzten Checkpoint, wenn sich nichts geändert hat (z. B. Klick ohne Ziehen). */
    public void dropCheckpointIfUnchanged() {
        if (!undo.isEmpty() && undo.peek().equals(GuiCodec.toJson(gui))) undo.pop();
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        redo.push(GuiCodec.toJson(gui));
        restore(undo.pop());
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.push(GuiCodec.toJson(gui));
        restore(redo.pop());
    }

    private void restore(String json) {
        gui = GuiCodec.GSON.fromJson(json, GuiDefinition.class);
        selection.removeIf(id -> gui.find(id).isEmpty());
        revalidate();
    }

    public boolean isDirty() {
        return !GuiCodec.toJson(gui).equals(savedSnapshot);
    }

    public void markSaved() {
        savedSnapshot = GuiCodec.toJson(gui);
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
        if (additive && selection.contains(id)) selection.remove(id);
        else selection.add(id);
    }

    public void selectAll() {
        selection.clear();
        for (Element e : gui.elements) selection.add(e.id);
    }

    /** Oberstes Element unter dem Punkt (GUI-Koordinaten). */
    public Element elementAt(double x, double y) {
        for (int i = gui.elements.size() - 1; i >= 0; i--) {
            Element e = gui.elements.get(i);
            if (e.rect.contains(x, y)) return e;
        }
        return null;
    }

    // ── Änderungen (Aufrufer setzt vorher checkpoint()) ─────────────────────────

    public boolean canAdd() {
        return gui.elements.size() < Limits.MAX_ELEMENTS;
    }

    /** Legt ein Element mit Standardwerten an, zentriert auf (cx, cy), und wählt es aus. */
    public Element add(ElementType type, int cx, int cy, String defaultText) {
        Element e = new Element(uniqueId(type.id()), type, new Rect(cx - type.defaultWidth / 2, cy - type.defaultHeight / 2, type.defaultWidth, type.defaultHeight));
        if (type.hasText()) e.text = defaultText;
        if (type == ElementType.SLIDER) {
            e.min = 0.0;
            e.max = 100.0;
            e.value = 50.0;
        }
        if (type == ElementType.TOGGLE) e.checked = false;
        clamp(e.rect);
        gui.elements.add(e);
        selection.clear();
        selection.add(e.id);
        revalidate();
        return e;
    }

    public void deleteSelected() {
        gui.elements.removeIf(e -> selection.contains(e.id));
        selection.clear();
        revalidate();
    }

    public void duplicateSelected() {
        copy();
        paste();
    }

    public void copy() {
        clipboard = selected().stream().map(e -> GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(e), Element.class)).toList();
    }

    public boolean hasClipboard() {
        return !clipboard.isEmpty();
    }

    public void paste() {
        if (clipboard.isEmpty()) return;
        selection.clear();
        for (Element src : clipboard) {
            if (!canAdd()) break;
            Element e = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(src), Element.class);
            e.id = uniqueId(baseOf(src.id));
            e.rect.x += PASTE_OFFSET;
            e.rect.y += PASTE_OFFSET;
            clamp(e.rect);
            gui.elements.add(e);
            selection.add(e.id);
        }
        revalidate();
    }

    /** Verschiebt die Auswahl; bleibt innerhalb der GUI. */
    public void moveSelected(int dx, int dy) {
        for (Element e : selected()) {
            e.rect.x += dx;
            e.rect.y += dy;
            clamp(e.rect);
        }
        revalidate();
    }

    /** Ebene ändern: +1 = nach vorne, -1 = nach hinten. */
    public void reorderSelected(int dir) {
        List<Element> list = gui.elements;
        if (dir > 0) {
            for (int i = list.size() - 2; i >= 0; i--)
                if (selection.contains(list.get(i).id) && !selection.contains(list.get(i + 1).id)) java.util.Collections.swap(list, i, i + 1);
        } else {
            for (int i = 1; i < list.size(); i++)
                if (selection.contains(list.get(i).id) && !selection.contains(list.get(i - 1).id)) java.util.Collections.swap(list, i, i - 1);
        }
    }

    /** Ändert die GUI-Größe und zieht Elemente mit, die sonst herausragen würden. */
    public void resizeGui(int w, int h) {
        gui.size.w = Math.max(Limits.MIN_GUI_SIZE, Math.min(Limits.MAX_GUI_WIDTH, w));
        gui.size.h = Math.max(Limits.MIN_GUI_SIZE, Math.min(Limits.MAX_GUI_HEIGHT, h));
        for (Element e : gui.elements) clamp(e.rect);
        revalidate();
    }

    /** Ändert die ID eines Elements. Gibt false zurück, wenn sie ungültig oder vergeben ist. */
    public boolean rename(Element e, String newId) {
        if (!io.zfzfg.mygui.common.Ids.isValid(newId) || (gui.find(newId).isPresent() && !newId.equals(e.id))) return false;
        boolean wasSelected = selection.remove(e.id);
        e.id = newId;
        if (wasSelected) selection.add(newId);
        revalidate();
        return true;
    }

    public void clamp(Rect r) {
        r.w = Math.max(1, Math.min(gui.size.w, r.w));
        r.h = Math.max(1, Math.min(gui.size.h, r.h));
        r.x = Math.max(0, Math.min(gui.size.w - r.w, r.x));
        r.y = Math.max(0, Math.min(gui.size.h - r.h, r.y));
    }

    // ── Validierung ─────────────────────────────────────────────────────────────

    public void revalidate() {
        Map<String, List<ValidationIssue>> map = new HashMap<>();
        List<ValidationIssue> global = new ArrayList<>();
        for (ValidationIssue i : GuiValidator.validate(gui, null, null)) {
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
        for (int n = 1; ; n++) {
            String id = base + "_" + n;
            if (gui.find(id).isEmpty()) return id;
        }
    }

    private static String baseOf(String id) {
        return id.replaceAll("_\\d+$", "");
    }
}
