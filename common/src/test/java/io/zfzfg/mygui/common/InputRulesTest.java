package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Values that reach a command pass through here, so every hostile form has to be refused or rewritten. */
class InputRulesTest {
    private static Element slider(double min, double max, Integer step) {
        Element e = new Element("s", ElementType.SLIDER, new Rect(0, 0, 10, 10));
        e.min = min;
        e.max = max;
        e.step = step;
        return e;
    }

    private static Element field(String type) {
        Element e = new Element("f", ElementType.TEXT_INPUT, new Rect(0, 0, 10, 10));
        e.inputType = type;
        return e;
    }

    private static InputRules.Result check(Element e, String value) {
        return InputRules.check(e, new JsonPrimitive(value));
    }

    @Test
    void numbersComeBackRewrittenNotAsSent() {
        Element number = field(InputRules.INTEGER);
        number.min = -5.0;
        number.max = 64.0;
        assertEquals("7", check(number, "007").value());
        assertEquals("-5", check(number, "-5").value());
        assertEquals("0", check(number, "-0").value());
    }

    @Test
    void anythingButPlainDigitsIsRefused() {
        Element number = field(InputRules.INTEGER);
        number.min = 0.0;
        number.max = 1_000_000.0;
        for (String bad : List.of("+5", "1.5", "1e3", " 5", "5 ", "٣", "５", "0x10", "5;op me", "99999999999999999999", "NaN", "-"))
            assertEquals("mygui.error.input_number", check(number, bad).error(), bad);
    }

    @Test
    void rangeAndStepAreChecked() {
        Element s = slider(1, 11, 5);
        assertTrue(check(s, "1").isOk());
        assertTrue(check(s, "6").isOk());
        assertEquals("mygui.error.input_step", check(s, "5").error());
        assertEquals("mygui.error.input_range", check(s, "0").error());
        assertEquals("mygui.error.input_range", check(s, "12").error());
        assertArrayEquals(new Object[]{1L, 11L}, check(s, "12").args());
    }

    @Test
    void onlyAStringCountsAsAValue() {
        Element s = slider(0, 10, null);
        for (JsonElement bad : List.of(JsonNull.INSTANCE, new JsonArray(), new JsonPrimitive(5), new JsonPrimitive(true), new JsonPrimitive("")))
            assertEquals("mygui.error.input_missing", InputRules.check(s, bad).error(), bad.toString());
        assertEquals("mygui.error.input_missing", InputRules.check(s, null).error());
    }

    @Test
    void playerNamesFollowTheMojangFormat() {
        Element name = field(InputRules.PLAYER);
        assertEquals("Alex_1", check(name, "Alex_1").value());
        for (String bad : List.of("@a", "@p", "Alex 1", "Alex;op", "ä", "x".repeat(17), "../x"))
            assertEquals("mygui.error.input_player", check(name, bad).error(), bad);
    }

    @Test
    void togglesKnowOnlyTwoValues() {
        Element toggle = new Element("t", ElementType.TOGGLE, new Rect(0, 0, 10, 10));
        assertEquals("true", check(toggle, "true").value());
        assertEquals("false", check(toggle, "false").value());
        assertEquals("mygui.error.input_invalid", check(toggle, "TRUE").error());
    }

    @Test
    void freeTextIsLimitedAndNeverUsableInACommand() {
        Element text = field(null);
        text.maxLength = 3;
        assertEquals("abc", check(text, "abc").value());
        assertEquals("mygui.error.input_length", check(text, "abcd").error());
        text.maxLength = null;
        assertEquals("a b", check(text, "§ca\nb").value());
        assertEquals("Hello", check(text, "§x§F§F§0§0§0§0Hello").value());
        assertEquals("Hello", check(text, "&x&F&F&0&0&0&0Hello").value());
        assertEquals("example text x", check(text, "example text x").value());
        assertFalse(InputRules.usableInCommand(text));
        assertFalse(InputRules.usableInCommand(field(InputRules.TEXT)));
        assertFalse(InputRules.usableInCommand(field("nonsense")));
        assertEquals("mygui.error.input_invalid", check(field("nonsense"), "x").error());
        assertTrue(InputRules.usableInCommand(field(InputRules.PLAYER)));
        assertTrue(InputRules.usableInCommand(slider(0, 1, null)));
        assertFalse(InputRules.usableInCommand(new Element("b", ElementType.BUTTON, new Rect(0, 0, 1, 1))));
        assertFalse(InputRules.usableInCommand(null));
        assertEquals("mygui.error.input_invalid", check(new Element("b", ElementType.BUTTON, new Rect(0, 0, 1, 1)), "x").error());
    }

    @Test
    void snapStaysInsideTheRangeAndOnASteps() {
        Element s = slider(1, 10, 4);
        assertEquals(1, InputRules.snap(s, -100));
        assertEquals(5, InputRules.snap(s, 4));
        assertEquals(9, InputRules.snap(s, 10), "13 would be the next step, above max");
        assertEquals(1, InputRules.snap(s, Double.NaN));
        assertEquals(1, InputRules.snap(slider(1, 1, null), 5), "an empty range has one value");
        assertEquals(3, InputRules.snap(slider(0, 10, null), 2.6));
    }

    @Test
    void handEditedBoundsAreSafe() {
        Element wild = slider(Double.NaN, Double.POSITIVE_INFINITY, -3);
        assertEquals(InputRules.DEFAULT_MIN, InputRules.min(wild));
        assertEquals(InputRules.MAX_BOUND, InputRules.max(wild));
        assertEquals(1, InputRules.step(wild));
        assertEquals(InputRules.DEFAULT_MAX, InputRules.max(null));
        assertEquals("", InputRules.startValue(null));
        assertEquals(InputRules.TEXT, InputRules.inputType(null));
    }

    @Test
    void startValuesMatchTheField() {
        Element s = slider(0, 10, 2);
        s.value = 2.9;
        assertEquals("2", InputRules.startValue(s));
        assertEquals("0", InputRules.startValue(slider(0, 10, null)));
        Element toggle = new Element("t", ElementType.TOGGLE, new Rect(0, 0, 1, 1));
        assertEquals("false", InputRules.startValue(toggle));
        toggle.checked = true;
        assertEquals("true", InputRules.startValue(toggle));
        Element text = field(null);
        assertEquals("", InputRules.startValue(text));
        text.text = "hi";
        assertEquals("hi", InputRules.startValue(text));
    }

    @Test
    void typingHelpFollowsTheFormat() {
        Element number = field(InputRules.INTEGER);
        number.min = 0.0;
        assertTrue(InputRules.accepts(number, '5'));
        assertFalse(InputRules.accepts(number, '-'), "no negative numbers in this range");
        assertFalse(InputRules.accepts(number, '٣'));
        number.min = -1.0;
        assertTrue(InputRules.accepts(number, '-'));
        Element name = field(InputRules.PLAYER);
        assertTrue(InputRules.accepts(name, '_'));
        assertTrue(InputRules.accepts(name, 'Z'));
        assertFalse(InputRules.accepts(name, ' '));
        assertTrue(InputRules.accepts(field(null), 'ä'));
        assertEquals(InputRules.MAX_NAME_LENGTH, InputRules.maxLength(name));
        assertEquals(Limits.MAX_TEXT_LENGTH, InputRules.maxLength(field(null)));
    }

    @Test
    void onlyFixedFormatsCanBeKept() {
        assertTrue(InputRules.canPersist(slider(0, 1, null)));
        assertTrue(InputRules.canPersist(field(InputRules.INTEGER)));
        assertFalse(InputRules.canPersist(field(InputRules.PLAYER)));
        assertFalse(InputRules.canPersist(field(null)));
    }

    // ── Placeholders ─────────────────────────────────────────────────────────

    @Test
    void fillingIsOnePassSoAValueIsNeverReadAgain() {
        assertEquals("{input.b} 2", Placeholders.fillInputs("{input.a} {input.b}", id -> id.equals("a") ? "{input.b}" : "2"));
        assertEquals("{input.x} %player% {online}", Placeholders.fillInputs("{input.x} %player% {online}", id -> null));
        assertNull(Placeholders.fillInputs(null, id -> "x"));
    }

    @Test
    void brokenReferencesStayDetectable() {
        assertEquals(List.of("a", "B c", ""), Placeholders.inputIds("{input.a} {input.B c} {input.}"));
        assertTrue(Placeholders.hasInputToken("say {input.open"));
        assertEquals(List.of(), Placeholders.inputIds("no reference"));
        assertTrue(Placeholders.isInput("input.a"));
        assertFalse(Placeholders.isInput("input."));
        assertEquals("a", Placeholders.inputId("input.a"));
    }

    @Test
    void theClientLearnsOnlyWhichFieldsToSend() {
        Action action = new Action(ActionType.RUN_CONSOLE, null);
        action.command = "eco give {input.who} {input.amount}";
        action.more = List.of("say {input.who}");
        action.feedback = "{input.flag}";
        Action view = action.forPlayer();
        assertEquals(List.of("who", "amount", "flag"), view.inputs);
        assertNull(view.command);
        assertNull(view.more);
        assertNull(view.feedback);
        assertNull(new Action(ActionType.CLOSE, null).forPlayer().inputs);
    }

    @Test
    void aHandEditedFileCannotInflateTheClick() {
        Action action = new Action(ActionType.RUN_PLAYER, null);
        StringBuilder many = new StringBuilder("x");
        for (int i = 0; i < 100; i++) many.append(" {input.f").append(i).append('}');
        action.command = many.toString();
        assertEquals(Limits.MAX_INPUTS_PER_ACTION, action.inputIds().size());
    }

    // ── Rights ───────────────────────────────────────────────────────────────

    private static GuiDefinition guiWithButton(String command) {
        GuiDefinition gui = new GuiDefinition();
        gui.id = "g";
        gui.size = new GuiDefinition.Size(100, 100);
        gui.elements.add(slider(1, 10, null));
        Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
        button.action = new Action(ActionType.RUN_CONSOLE, null);
        button.action.command = command;
        button.action.permission = "mygui.public";
        gui.elements.add(button);
        return gui;
    }

    /** Regression: a wider field widens what an approved command can do, even though its text stays the same. */
    @Test
    void widerFieldMeansANewCommandTuple() {
        GuiDefinition before = guiWithButton("eco give %player% {input.s}");
        GuiDefinition after = GuiCodec.copy(before);
        Element button = before.find("b").orElseThrow();
        String tuple = GuiDiff.tuple(before, button);

        after.find("s").orElseThrow().max = 1_000_000.0;
        assertNotEquals(tuple, GuiDiff.tuple(after, after.find("b").orElseThrow()));
        assertEquals(1, GuiDiff.between(before, after).commands(), "the button counts even though it looks the same");
        assertEquals(1, GuiDiff.between(before, after).changed());

        after = GuiCodec.copy(before);
        after.find("s").orElseThrow().step = 2;
        assertNotEquals(tuple, GuiDiff.tuple(after, after.find("b").orElseThrow()));

        after = GuiCodec.copy(before);
        after.elements.removeFirst();
        assertNotEquals(tuple, GuiDiff.tuple(after, after.find("b").orElseThrow()), "a missing field also counts");

        after = GuiCodec.copy(before);
        after.find("s").orElseThrow().rect.x = 5;
        assertEquals(tuple, GuiDiff.tuple(after, after.find("b").orElseThrow()), "moving a field changes nothing about the command");
    }

    @Test
    void tuplesWithoutFieldsStayWhatTheyWere() {
        GuiDefinition gui = guiWithButton("warp a");
        assertEquals("RUN_CONSOLE\0warp a\0\0mygui.public", GuiDiff.tuple(gui, gui.find("b").orElseThrow()));
    }
}
