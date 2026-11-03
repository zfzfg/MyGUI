package io.zfzfg.mygui.testkit;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GuiCheckTest {
    private static String gui(String elements) {
        return "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"elements\":[" + elements + "]}";
    }

    private static String button(String action) {
        return "{\"id\":\"b\",\"type\":\"button\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10},\"action\":" + action + "}";
    }

    private static final String CALL = button("{\"type\":\"call\",\"ref\":\"demo:go\"}");
    private static final String VALUE = "{\"id\":\"l\",\"type\":\"label\",\"text\":\"{ext:demo.x}\",\"rect\":{\"x\":0,\"y\":20,\"w\":10,\"h\":10}}";
    private static final String LIST = "{\"id\":\"s\",\"type\":\"scroll\",\"rect\":{\"x\":0,\"y\":40,\"w\":10,\"h\":10},\"list\":{\"source\":\"demo-rows\",\"limit\":5,\"rowHeight\":12}}";

    @Test
    void whatThePluginRegistersPasses() {
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go").values().lists("demo-rows");
        assertEquals(List.of(), check.check(gui(CALL + "," + VALUE + "," + LIST)));
        check.assertValid(gui(CALL));
    }

    @Test
    void whatItDoesntRegisterIsNamed() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertTrue(check.check(gui(CALL)).toString().contains("mygui.validation.call_missing"));
        assertTrue(check.check(gui(VALUE)).toString().contains("mygui.validation.ext_unknown"));
        assertTrue(check.check(gui(LIST)).toString().contains("mygui.validation.list_source"));
        AssertionError error = assertThrows(AssertionError.class, () -> check.assertValid(gui(CALL)));
        assertTrue(error.getMessage().contains("demo:go"), error.getMessage());
    }

    @Test
    void linksPassInsideTheNamespaceOrWhenNamed() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertEquals(List.of(), check.check(gui(button("{\"type\":\"open_gui\",\"ref\":\"demo-b\"}"))));
        String other = gui(button("{\"type\":\"open_gui\",\"ref\":\"other\"}"));
        assertTrue(check.check(other).toString().contains("mygui.validation.gui_missing"));
        assertEquals(List.of(), check.guis("other").check(other));
    }

    @Test
    void theFileItselfIsCheckedLikeOnTheServer() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertEquals(List.of("No file"), check.check(null));
        assertFalse(check.check("{ nope").isEmpty());
        assertTrue(check.check(gui("").replace("demo-a", "other-a")).getFirst().contains("must start with demo-"));
    }

    @Test
    void fragmentsResolveLikeOnTheServer() {
        String page = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"include\":[{\"fragment\":\"nav\"}]}";
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        assertTrue(check.check(page).getFirst().contains("Unknown fragment"));
        assertEquals(List.of(), check.fragment("nav", "{\"elements\":[" + CALL + "]}").check(page));
    }
}
