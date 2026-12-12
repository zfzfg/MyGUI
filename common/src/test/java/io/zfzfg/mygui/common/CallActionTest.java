package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Plugin calls, {@code {param.x}} and {@code {ext:ns.key}} in the shared model and validator. */
class CallActionTest {
    private static Element button(ActionType type, String ref) {
        Element e = new Element("go", ElementType.BUTTON, new Rect(0, 30, 20, 10));
        e.action = new Action(type, ref);
        return e;
    }

    private static GuiDefinition gui(Element... elements) {
        GuiDefinition g = new GuiDefinition();
        g.id = "g";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.addAll(List.of(elements));
        return g;
    }

    private static List<String> keys(GuiDefinition g) {
        return GuiValidator.validate(g, null, null).stream().map(ValidationIssue::key).toList();
    }

    private static Element label(String text) {
        Element e = new Element("label", ElementType.LABEL, new Rect(0, 0, 20, 10));
        e.text = text;
        return e;
    }

    @Test
    void helpersReadTheKeys() {
        assertTrue(Placeholders.isParam("param.bot"));
        assertFalse(Placeholders.isParam("param."));
        assertFalse(Placeholders.isParam(null));
        assertEquals("bot", Placeholders.paramKey("param.bot"));
        assertTrue(Placeholders.isExt("ext:companion.bot_health"));
        for (String bad : List.of("ext:x", "ext:UP.x", "ext:.x", "ext:a.", "ext", "x")) assertFalse(Placeholders.isExt(bad), bad);
        assertFalse(Placeholders.isExt(null));
        assertTrue(Placeholders.isExtLike("ext:x"));
        assertFalse(Placeholders.isExtLike(null));
        assertEquals("companion", Placeholders.extNamespace("ext:companion.a.b"));
        assertEquals("a.b", Placeholders.extKey("ext:companion.a.b"));
        assertEquals("Sample", Placeholders.previewValue("param.bot"));
        assertEquals("Sample", Placeholders.previewValue("ext:a.b"));
        assertEquals("{ext:a}", Placeholders.previewValue("ext:a"));
        assertTrue(Placeholders.hasContextToken("x {param.a}"));
        assertTrue(Placeholders.hasContextToken("x {ext:a"));
        assertFalse(Placeholders.hasContextToken("x {input.a}"));
        assertFalse(Placeholders.hasContextToken(null));
    }

    @Test
    void fillDataIsOnePass() {
        Map<String, String> values = Map.of("row.a", "{param.b}", "param.b", "$1\\", "input.c", "{row.a}");
        assertEquals("{param.b} $1\\ {row.a} [] {other}", Placeholders.fillData("{row.a} {param.b} {input.c} [{row.none}] {other}", values::get));
        assertEquals("plain", Placeholders.fillData("plain", values::get));
        assertNull(Placeholders.fillData(null, values::get));
    }

    @Test
    void forPlayerStripsArgsButNamesTheirFields() {
        Element e = button(ActionType.CALL, "demo:stop");
        e.action.args = new HashMap<>(Map.of("a", "{input.one}", "b", "{param.secret} {input.two}"));
        e.action.args.put("c", null);
        Action view = e.action.forPlayer();
        assertNull(view.args);
        assertNull(view.ref);
        assertEquals(ActionType.CALL, view.type);
        assertEquals(java.util.Set.of("one", "two"), java.util.Set.copyOf(view.inputs));
        assertFalse(GuiCodec.toJson(gui(label("x"))).contains("secret"));

        // Only a call reads its values
        e.action.type = ActionType.CLOSE;
        assertNull(e.action.forPlayer().inputs);

        Element open = button(ActionType.OPEN_GUI, "shop");
        assertEquals("shop", open.action.forPlayer().ref);
        open.action.ref = "Not An Id";
        assertNull(open.action.forPlayer().ref);
        Element run = button(ActionType.RUN_PLAYER, "secretref");
        assertNull(run.action.forPlayer().ref);
    }

    @Test
    void callIsNoRun() {
        assertTrue(ActionType.CALL.isCall());
        assertFalse(ActionType.CALL.isRun());
        assertFalse(ActionType.RUN_PLAYER.isCall());
        assertTrue(GuiCodec.toJson(gui(button(ActionType.CALL, "a:b"))).contains("\"type\":\"call\""));
    }

    @Test
    void placeholdersInDisplayTexts() {
        assertEquals(List.of(), keys(gui(label("{param.bot} {ext:demo.health}"))));
        assertEquals(List.of("mygui.validation.placeholder_unknown"), keys(gui(label("{param.Bad.Key}"))));
        assertEquals(List.of("mygui.validation.placeholder_unknown"), keys(gui(label("{ext:nodot}"))));
        GuiDefinition g = gui(label("{ext:demo.health} {ext:other.x}"));
        ValidationContext known = new ValidationContext(null, null, null, null, null, null, "demo"::equals);
        List<ValidationIssue> issues = GuiValidator.validate(g, known);
        assertEquals(1, issues.size());
        assertEquals("mygui.validation.ext_unknown", issues.getFirst().key());
        assertEquals("ext:other.x", issues.getFirst().args()[0]);
    }

    @Test
    void commandsNeverReadContext() {
        for (String command : List.of("give {param.bot}", "give {ext:demo.x}", "give {param.unclosed", "give {ext:")) {
            Element first = button(ActionType.RUN_PLAYER, null);
            first.action.command = command;
            assertTrue(keys(gui(first)).contains("mygui.validation.command_context"), command);
            Element chained = button(ActionType.RUN_PLAYER, null);
            chained.action.command = "ok";
            chained.action.more = List.of(command);
            assertTrue(keys(gui(chained)).contains("mygui.validation.command_context"), command);
        }
    }

    @Test
    void aCallIsChecked() {
        assertEquals(List.of(), keys(gui(button(ActionType.CALL, "demo:stop"))));
        for (String bad : new String[]{null, "", "stop", "UP:x", "a:B", "a:b:c", "x".repeat(17) + ":a"})
            assertEquals(List.of("mygui.validation.call_ref"), keys(gui(button(ActionType.CALL, bad))), bad);

        ValidationContext handlers = new ValidationContext(null, null, null, null, null, "demo:stop"::equals, null);
        assertEquals(List.of(), GuiValidator.validate(gui(button(ActionType.CALL, "demo:stop")), handlers));
        assertEquals("mygui.validation.call_missing", GuiValidator.validate(gui(button(ActionType.CALL, "demo:gone")), handlers).getFirst().key());

        Element command = button(ActionType.CALL, "demo:stop");
        command.action.command = "give";
        assertEquals(List.of("mygui.validation.command_one"), keys(gui(command)));
        Element permission = button(ActionType.CALL, "demo:stop");
        permission.action.permission = "Not A Node!";
        assertEquals(List.of("mygui.validation.permission"), keys(gui(permission)));
    }

    private static List<String> argKeys(Map<String, String> args, Element... more) {
        Element e = button(ActionType.CALL, "demo:stop");
        e.action.args = args;
        GuiDefinition g = gui(more);
        g.elements.add(e);
        return keys(g);
    }

    @Test
    void argsAreChecked() {
        assertEquals(List.of(), argKeys(Map.of("a", "fixed {param.bot}")));
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("Bad Key", "x")));
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("a", "x".repeat(Limits.MAX_TEXT_LENGTH + 1))));
        // Control characters would let one value pose as the separator before the next pair in the rights tuple
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("a", "1\0b=2")));
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("a", "line\nbreak")));
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("a", "tab\there")));
        assertEquals(List.of("mygui.validation.call_args"), argKeys(Map.of("a", "del\u007fhere")));
        Map<String, String> nothing = new HashMap<>();
        nothing.put("a", null);
        assertEquals(List.of("mygui.validation.call_args"), argKeys(nothing));
        Map<String, String> many = new HashMap<>();
        for (int i = 0; i <= Limits.MAX_CALL_ARGS; i++) many.put("k" + i, "v");
        assertEquals(List.of("mygui.validation.call_args"), argKeys(many));

        assertEquals(List.of("mygui.validation.placeholder_row_outside"), argKeys(Map.of("a", "{row.id}")));
        assertEquals(List.of("mygui.validation.call_arg_placeholder"), argKeys(Map.of("a", "{ext:demo.x}")));
        assertEquals(List.of("mygui.validation.call_arg_placeholder"), argKeys(Map.of("a", "{player}")));
        assertEquals(List.of("mygui.validation.call_arg_placeholder"), argKeys(Map.of("a", "{param.Bad.Key}")));
    }

    @Test
    void rowAndInputRulesInArgs() {
        Element scroll = new Element("box", ElementType.SCROLL, new Rect(0, 0, 50, 50));
        scroll.list = new Element.ListConfig("src", 5, 16);
        Element row = button(ActionType.CALL, "demo:stop");
        row.parent = "box";
        row.action.args = Map.of("a", "{row.id}");
        assertEquals(List.of(), keys(gui(scroll, row)));

        Element text = new Element("field", ElementType.TEXT_INPUT, new Rect(0, 12, 20, 10));
        assertEquals(List.of(), argKeys(Map.of("a", "{input.field}"), text), "free text is fine for a call");
        Element feedback = button(ActionType.CALL, "demo:stop");
        feedback.action.feedback = "{input.field}";
        assertEquals(List.of(), keys(gui(text, feedback)));
        assertEquals(List.of("mygui.validation.input_unknown"), argKeys(Map.of("a", "{input.nope}")));
        assertEquals(List.of("mygui.validation.input_unknown"), argKeys(Map.of("a", "{input.field"), text));
        Element inner = new Element("inner", ElementType.TEXT_INPUT, new Rect(0, 12, 20, 10));
        inner.parent = "box";
        assertEquals(List.of("mygui.validation.input_in_list"), argKeys(Map.of("a", "{input.inner}"), scroll, inner));

        // A command still refuses free text
        Element command = button(ActionType.RUN_PLAYER, null);
        command.action.command = "give {input.field}";
        assertEquals(List.of("mygui.validation.input_text_in_command"), keys(gui(text, command)));
    }

    @Test
    void theTupleCoversTheWholeCall() {
        Element text = new Element("field", ElementType.TEXT_INPUT, new Rect(0, 12, 20, 10));
        text.maxLength = 5;
        Element e = button(ActionType.CALL, "demo:stop");
        e.action.args = Map.of("a", "1", "b", "{input.field}");
        GuiDefinition g = gui(text, e);
        String base = GuiDiff.tuple(g, e);
        assertNotNull(base);

        Element reordered = button(ActionType.CALL, "demo:stop");
        Map<String, String> other = new java.util.LinkedHashMap<>();
        other.put("b", "{input.field}");
        other.put("a", "1");
        reordered.action.args = other;
        assertEquals(base, GuiDiff.tuple(g, reordered), "order says nothing");

        Element changedRef = button(ActionType.CALL, "demo:other");
        changedRef.action.args = e.action.args;
        assertNotEquals(base, GuiDiff.tuple(g, changedRef));
        Element changedArgs = button(ActionType.CALL, "demo:stop");
        changedArgs.action.args = Map.of("a", "2", "b", "{input.field}");
        assertNotEquals(base, GuiDiff.tuple(g, changedArgs));

        // A value holding the pair separator must not read as two pairs, e.g. after a hand-edited file
        Element split = button(ActionType.CALL, "demo:stop");
        split.action.args = Map.of("a", "1", "b", "2");
        Element joined = button(ActionType.CALL, "demo:stop");
        joined.action.args = Map.of("a", "1\0b=2");
        assertNotEquals(GuiDiff.tuple(g, split), GuiDiff.tuple(g, joined), "a NUL inside a value is no pair separator");
        Element forged = button(ActionType.CALL, "demo:stop");
        forged.action.args = Map.of("a", "1\0b=2", "c", "3");
        Element plain = button(ActionType.CALL, "demo:stop");
        plain.action.args = Map.of("a", "1", "b", "2\0c=3");
        assertNotEquals(GuiDiff.tuple(g, forged), GuiDiff.tuple(g, plain));
        e.action.permission = "a.b";
        assertNotEquals(base, GuiDiff.tuple(g, e));
        e.action.permission = null;

        text.maxLength = 50;
        assertNotEquals(base, GuiDiff.tuple(g, e), "a longer field is a wider call");

        assertNull(GuiDiff.tuple(g, button(ActionType.CALL, " ")));
        assertNotNull(GuiDiff.tuple(g, button(ActionType.CALL, "demo:stop")));
        assertEquals(1, GuiDiff.between(gui(), gui(button(ActionType.CALL, "demo:stop"))).commands());
    }

    @Test
    void previewsShowTheTargetButNothingElse() {
        Element e = button(ActionType.CALL, "demo:stop");
        e.action.args = Map.of("secret", "x");
        Element gone = label("{param.bot}");
        gone.id = "gone";
        gone.hidden = true;
        Element shown = label("{param.bot}");
        shown.bind = new Element.Bindings();
        GuiDefinition g = gui(e, gone, shown);
        g.editPolicy = new io.zfzfg.mygui.common.model.EditPolicy();
        GuiDefinition view = PreviewView.sample(g);
        assertEquals("demo:stop", view.find("go").orElseThrow().action.ref);
        assertNull(view.find("go").orElseThrow().action.args);
        assertEquals("Sample", view.find("label").orElseThrow().text);
        assertNull(view.find("label").orElseThrow().bind);
        assertTrue(view.find("gone").isEmpty());
        assertNull(view.editPolicy);
    }
}
