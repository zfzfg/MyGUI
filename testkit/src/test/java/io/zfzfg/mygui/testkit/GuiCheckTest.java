package io.zfzfg.mygui.testkit;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GuiCheckTest {
    private static String gui(String elements) {
        return "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"elements\":[" + elements + "]}";
    }

    private static String guiWithAccess(String access) {
        return "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"access\":" + access + ",\"elements\":[]}";
    }

    private static String button(String action) {
        return "{\"id\":\"b\",\"type\":\"button\",\"rect\":{\"x\":0,\"y\":0,\"w\":10,\"h\":10},\"action\":" + action + "}";
    }

    private static final String CALL = button("{\"type\":\"call\",\"ref\":\"demo:go\"}");
    private static final String VALUE = "{\"id\":\"l\",\"type\":\"label\",\"text\":\"{ext:demo.x}\",\"rect\":{\"x\":0,\"y\":20,\"w\":10,\"h\":10}}";
    private static final String LIST = "{\"id\":\"s\",\"type\":\"scroll\",\"rect\":{\"x\":0,\"y\":40,\"w\":10,\"h\":10},\"list\":{\"source\":\"demo-rows\",\"limit\":5,\"rowHeight\":12}}";

    private static String scroll(String source) {
        return "{\"id\":\"s\",\"type\":\"scroll\",\"rect\":{\"x\":0,\"y\":40,\"w\":10,\"h\":10},\"list\":{\"source\":\"" + source + "\",\"limit\":5,\"rowHeight\":12}}";
    }

    @Test
    void whatThePluginRegistersPasses() {
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go").values().lists("demo-rows");
        assertEquals(List.of(), check.check(gui(CALL + "," + VALUE + "," + LIST)));
        check.assertValid(gui(CALL));
    }

    @Test
    void invalidNamespacesAreRejectedLikeRegister() {
        // register() only accepts [a-z0-9_]{1,16}, so forNamespace must refuse the rest at once
        String[] invalid = {null, "", "   ", "Demo", "demo-ns", "demo ns", "demo!",
                "Demo_Namespace_Too_Long!!", "abcdefghijklmnopq"};
        for (String namespace : invalid) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GuiCheck.forNamespace(namespace), String.valueOf(namespace));
            assertTrue(error.getMessage().contains("[a-z0-9_]{1,16}"), error.getMessage());
        }
        // Boundaries of the same pattern stay valid
        assertNotNull(GuiCheck.forNamespace("a"));
        assertNotNull(GuiCheck.forNamespace("a1_b2"));
        assertNotNull(GuiCheck.forNamespace("abcdefghijklmnop"));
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
    void builtInSourcesPassWithoutDeclarationAndUnknownOnesAreNamed() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        // The server registers these itself, so a plugin GUI may use them undeclared
        for (String source : List.of("online_players", "top_kills", "top_deaths", "top_play_time", "top_jumps")) {
            assertEquals(List.of(), check.check(gui(scroll(source))), source);
        }
        // An unknown source is still named, and a plugin source still needs its declaration
        String unknown = check.check(gui(scroll("nope-rows"))).toString();
        assertTrue(unknown.contains("mygui.validation.list_source"), unknown);
        assertTrue(unknown.contains("nope-rows"), unknown);
        assertTrue(check.check(gui(scroll("demo-rows"))).toString().contains("mygui.validation.list_source"));
        assertEquals(List.of(), check.lists("demo-rows").check(gui(scroll("demo-rows"))));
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
    void invalidAccessIsNamedLikeOnTheServer() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        // Non-object and null access
        assertTrue(check.check(guiWithAccess("\"all\"")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("null")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("[]")).toString().contains("Invalid access"));
        // Unknown or missing mode
        assertTrue(check.check(guiWithAccess("{\"mode\":\"bogus\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"permission\":\"demo.use\"}")).toString().contains("Invalid access"));
        // Permission mode without a usable node
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"demo.*\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"not a node!\"}")).toString().contains("Invalid access"));
    }

    @Test
    void validAccessPassesAndAllAndAdminIgnoreThePermissionField() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"all\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"admin\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"demo.use\"}")));
        // GuiAccess.parse ignores the permission field for all and admin
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"all\",\"permission\":\"not a node!\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"admin\",\"permission\":\"\"}")));
        // No access at all stays valid, the default applies on the server
        assertEquals(List.of(), check.check(gui("")));
    }

    @Test
    void asyncActionsAreDeclaredLikeSyncOnes() {
        // The server stores sync and async actions in one map, so GuiCheck declares both via actions()
        String calls = button("{\"type\":\"call\",\"ref\":\"demo:bump\"}") + ","
                + button("{\"type\":\"call\",\"ref\":\"demo:slow\"}").replace("\"b\"", "\"b2\"");
        assertEquals(List.of(), GuiCheck.forNamespace("demo").actions("bump", "slow").check(gui(calls)));
        String missing = GuiCheck.forNamespace("demo").actions("bump").check(gui(calls)).toString();
        assertTrue(missing.contains("mygui.validation.call_missing"), missing);
        assertTrue(missing.contains("demo:slow"), missing);
    }

    @Test
    void otherNamespacesActionsAndValuesCannotBeDeclared() {
        // actions() prefixes the own namespace and values() covers only it, so other namespaces are named
        String otherCall = button("{\"type\":\"call\",\"ref\":\"other:act\"}");
        String otherValue = "{\"id\":\"l2\",\"type\":\"label\",\"text\":\"{ext:other.hp}\",\"rect\":{\"x\":0,\"y\":20,\"w\":10,\"h\":10}}";
        GuiCheck check = GuiCheck.forNamespace("demo").actions("other:act", "act").values();
        String callProblems = check.check(gui(otherCall)).toString();
        assertTrue(callProblems.contains("mygui.validation.call_missing"), callProblems);
        assertTrue(callProblems.contains("other:act"), callProblems);
        String valueProblems = check.check(gui(otherValue)).toString();
        assertTrue(valueProblems.contains("mygui.validation.ext_unknown"), valueProblems);
        assertTrue(valueProblems.contains("other.hp"), valueProblems);
        // Unlike actions()/values(), lists() and guis() take full names
        assertEquals(List.of(), GuiCheck.forNamespace("demo").lists("other-rows").check(gui(scroll("other-rows"))));
        assertEquals(List.of(), GuiCheck.forNamespace("demo").guis("other-panel").check(gui(button("{\"type\":\"open_gui\",\"ref\":\"other-panel\"}"))));
    }

    @Test
    void fragmentsResolveLikeOnTheServer() {
        String page = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"include\":[{\"fragment\":\"nav\"}]}";
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        assertTrue(check.check(page).getFirst().contains("Unknown fragment"));
        assertEquals(List.of(), check.fragment("nav", "{\"elements\":[" + CALL + "]}").check(page));
    }
}
