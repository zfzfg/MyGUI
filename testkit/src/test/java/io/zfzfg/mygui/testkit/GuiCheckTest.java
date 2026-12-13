package io.zfzfg.mygui.testkit;

import io.zfzfg.mygui.common.Limits;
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

    private static String dialogButton(String field, String text) {
        return button("{\"type\":\"call\",\"ref\":\"demo:go\",\"" + field + "\":\"" + text + "\"}");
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
        // The mode must match exactly, with no trimming or case-folding, like on the server
        assertTrue(check.check(guiWithAccess("{\"mode\":\"ALL\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\" all\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"all \"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"ADMIN\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"Permission\",\"permission\":\"demo.use\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\" permission\",\"permission\":\"demo.use\"}")).toString().contains("Invalid access"));
        // Permission mode without a usable node
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"demo.*\"}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"not a node!\"}")).toString().contains("Invalid access"));
        // A non-string mode is no mode, like on the server
        assertTrue(check.check(guiWithAccess("{\"mode\":true}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":1}")).toString().contains("Invalid access"));
        // A non-string permission is not a node, like on the server: installGui rejects true, 123 and 4.2
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":true}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":123}")).toString().contains("Invalid access"));
        assertTrue(check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":4.2}")).toString().contains("Invalid access"));
    }

    @Test
    void validAccessPassesAndAllAndAdminIgnoreThePermissionField() {
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"all\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"admin\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"demo.use\"}")));
        // The permission node is trimmed and lowercased before validation, like on the server
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\" Demo.Use \"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\"DEMO.USE\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"permission\",\"permission\":\" demo.use \"}")));
        // GuiAccess.parse ignores the permission field for all and admin, even a non-string one
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"all\",\"permission\":\"not a node!\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"admin\",\"permission\":\"\"}")));
        assertEquals(List.of(), check.check(guiWithAccess("{\"mode\":\"all\",\"permission\":123}")));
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
        GuiCheck check = GuiCheck.forNamespace("demo").actions("act").values();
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
    void confirmAndFeedbackExtAndParamNamesAreCheckedLikeLabels() {
        // confirm/confirmYes/confirmNo/feedback resolve placeholders like a label, so GuiValidator checks them:
        // an unknown ext namespace and a malformed param key are named, an unknown key in the known
        // namespace and a well-formed param name pass to runtime (literal text / empty)
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go").values();
        for (String field : List.of("confirm", "confirmYes", "confirmNo", "feedback")) {
            String other = check.check(gui(dialogButton(field, "{ext:other.hp}"))).toString();
            assertTrue(other.contains("mygui.validation.ext_unknown"), field + ": " + other);
            assertTrue(other.contains("other.hp"), field + ": " + other);
            String badParam = check.check(gui(dialogButton(field, "{param.BAD}"))).toString();
            assertTrue(badParam.contains("mygui.validation.placeholder_unknown"), field + ": " + badParam);
            assertTrue(badParam.contains("param.BAD"), field + ": " + badParam);
            assertEquals(List.of(), check.check(gui(dialogButton(field, "{ext:demo.nope}"))), field);
            assertEquals(List.of(), check.check(gui(dialogButton(field, "{param.ok}"))), field);
        }
        // Without values(), even the own namespace is unknown to GuiCheck
        String own = GuiCheck.forNamespace("demo").actions("go")
                .check(gui(dialogButton("feedback", "{ext:demo.nope}"))).toString();
        assertTrue(own.contains("mygui.validation.ext_unknown"), own);
        assertTrue(own.contains("demo.nope"), own);
    }

    @Test
    void fragmentsResolveLikeOnTheServer() {
        String page = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"include\":[{\"fragment\":\"nav\"}]}";
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        assertTrue(check.check(page).getFirst().contains("Unknown fragment"));
        assertEquals(List.of(), check.fragment("nav", "{\"elements\":[" + CALL + "]}").check(page));
    }

    @Test
    void reRegisteringAFragmentReplacesItLikeOnTheServer() {
        // fragment() puts into a map on the server, so a second text for the same name replaces the first, and GuiCheck must do the same
        String page = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"include\":[{\"fragment\":\"nav\"}]}";
        String stop = button("{\"type\":\"call\",\"ref\":\"demo:stop\"}");
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        check.fragment("nav", "{\"elements\":[" + CALL + "]}");
        assertEquals(List.of(), check.check(page));
        // Only the second text decides now: its undeclared call is named
        check.fragment("nav", "{\"elements\":[" + stop + "]}");
        String problems = check.check(page).toString();
        assertTrue(problems.contains("mygui.validation.call_missing"), problems);
        assertTrue(problems.contains("demo:stop"), problems);
        // Replacing it with the valid text again clears the problem
        check.fragment("nav", "{\"elements\":[" + CALL + "]}");
        assertEquals(List.of(), check.check(page));
    }

    @Test
    void fragmentDeclarationsAreCheckedLikeOnTheServer() {
        // ServerApi.fragment refuses invalid names and null or oversize json at once, so GuiCheck must too
        String page = "{\"schema\":9,\"id\":\"demo-a\",\"title\":\"t\",\"size\":{\"w\":100,\"h\":100},\"include\":[{\"fragment\":\"nav\"}]}";
        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> check.fragment("nav", null));
        assertTrue(missing.getMessage().contains("Fragment nav is missing or too large"), missing.getMessage());
        // The refused fragment is not stored, so the page still names it as unknown
        assertTrue(check.check(page).getFirst().contains("Unknown fragment"));
        IllegalArgumentException oversize = assertThrows(IllegalArgumentException.class,
                () -> check.fragment("nav", "x".repeat(Limits.MAX_GUI_JSON_BYTES + 1)));
        assertTrue(oversize.getMessage().contains("Fragment nav is missing or too large"), oversize.getMessage());
        // Exactly the limit stays valid, like on the server
        assertNotNull(check.fragment("max", "x".repeat(Limits.MAX_GUI_JSON_BYTES)));

        String[] invalid = {null, "", "BAD NAME!", "Nav", "nav name", "nav!", "a".repeat(33)};
        for (String name : invalid) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GuiCheck.forNamespace("demo").fragment(name, "{}"), String.valueOf(name));
            assertTrue(error.getMessage().contains("Invalid fragment name: " + name), error.getMessage());
        }
        assertNotNull(GuiCheck.forNamespace("demo").fragment("nav-1_x", "{}"));
        assertNotNull(GuiCheck.forNamespace("demo").fragment("a".repeat(32), "{}"));
    }

    @Test
    void malformedActionIdsAreRejectedLikeOnTheServer() {
        // ExtensionRegistry only accepts [a-z0-9_]{1,32}, so a null or malformed id must not silently declare demo:null
        String[] invalid = {null, "", "Go", "go!", "go-now", "go now", "demo:go", "other:act", "a".repeat(33)};
        for (String id : invalid) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GuiCheck.forNamespace("demo").actions(id), String.valueOf(id));
            assertTrue(error.getMessage().contains("[a-z0-9_]{1,32}"), error.getMessage());
            assertTrue(error.getMessage().contains(String.valueOf(id)), error.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> GuiCheck.forNamespace("demo").actions((String[]) null));
        assertNotNull(GuiCheck.forNamespace("demo").actions("a", "a1_b2", "a".repeat(32)));
        // A refused batch declares nothing, not even the valid ids before the bad one
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertThrows(IllegalArgumentException.class, () -> check.actions("go", null));
        assertTrue(check.check(gui(CALL)).toString().contains("mygui.validation.call_missing"));
    }

    @Test
    void duplicateActionIdsAreRejectedLikeOnTheServer() {
        // ExtensionRegistry keeps sync and async actions in one map and refuses a second registration of the same id
        String stop = button("{\"type\":\"call\",\"ref\":\"demo:stop\"}");
        IllegalArgumentException within = assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").actions("go", "go"));
        assertTrue(within.getMessage().contains("already registered"), within.getMessage());
        assertTrue(within.getMessage().contains("demo:go"), within.getMessage());

        GuiCheck check = GuiCheck.forNamespace("demo").actions("go");
        IllegalArgumentException across = assertThrows(IllegalArgumentException.class,
                () -> check.actions("go"));
        assertTrue(across.getMessage().contains("already registered"), across.getMessage());
        assertTrue(across.getMessage().contains("demo:go"), across.getMessage());
        // The first declaration still stands, so the call still passes
        assertEquals(List.of(), check.check(gui(CALL)));

        // A refused batch declares nothing, not even distinct ids before the duplicate
        GuiCheck withinBatch = GuiCheck.forNamespace("demo");
        assertThrows(IllegalArgumentException.class, () -> withinBatch.actions("stop", "go", "go"));
        assertTrue(withinBatch.check(gui(stop)).toString().contains("mygui.validation.call_missing"));
        assertTrue(withinBatch.check(gui(CALL)).toString().contains("mygui.validation.call_missing"));
        assertEquals(List.of(), withinBatch.actions("go").check(gui(CALL)));

        GuiCheck acrossBatch = GuiCheck.forNamespace("demo").actions("go");
        assertThrows(IllegalArgumentException.class, () -> acrossBatch.actions("stop", "go"));
        assertTrue(acrossBatch.check(gui(stop)).toString().contains("mygui.validation.call_missing"));
        assertEquals(List.of(), acrossBatch.check(gui(CALL)));

        // Distinct ids within one call and across calls still pass
        GuiCheck distinct = GuiCheck.forNamespace("demo").actions("go").actions("stop");
        assertEquals(List.of(), distinct.check(gui(CALL)));
        assertEquals(List.of(), distinct.check(gui(stop)));
        assertEquals(List.of(), GuiCheck.forNamespace("demo").actions("go", "stop").check(gui(CALL)));
    }

    @Test
    void nullElementsInListsAndGuisAreRejected() {
        // These used to slip through (actions) or throw a bare NPE from List.of (lists, guis)
        IllegalArgumentException list = assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").lists((String) null));
        assertTrue(list.getMessage().contains("null"), list.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").lists("demo-rows", null));
        assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").lists((String[]) null));
        IllegalArgumentException gui = assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").guis((String) null));
        assertTrue(gui.getMessage().contains("null"), gui.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").guis("other-panel", null));
        assertThrows(IllegalArgumentException.class,
                () -> GuiCheck.forNamespace("demo").guis((String[]) null));
    }

    @Test
    void invalidListNamesAreRejectedLikeOnTheServer() {
        // ExtensionRegistry.addList requires Ids.isValid ([a-z0-9_-]{1,32}), so a malformed name must fail here at once
        String[] invalid = {null, "", "BAD!", "Demo-Rows", "demo rows", "demo!rows", "a".repeat(33)};
        for (String name : invalid) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GuiCheck.forNamespace("demo").lists(name), String.valueOf(name));
            assertTrue(error.getMessage().contains("[a-z0-9_-]{1,32}"), error.getMessage());
            assertTrue(error.getMessage().contains(String.valueOf(name)), error.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> GuiCheck.forNamespace("demo").lists((String[]) null));
        assertNotNull(GuiCheck.forNamespace("demo").lists("a", "a1_b-2", "a".repeat(32)));
        // A refused batch declares nothing, not even the valid names before the bad one
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertThrows(IllegalArgumentException.class, () -> check.lists("demo-rows", "BAD!"));
        assertTrue(check.check(gui(scroll("demo-rows"))).toString().contains("mygui.validation.list_source"));
    }

    @Test
    void invalidGuiNamesAreRejectedLikeOnTheServer() {
        // The validator requires a valid id for open_gui refs, so a malformed name must fail here at once
        String[] invalid = {null, "", "BAD!", "Other-Panel", "BAD GUI", "other panel", "other!", "a".repeat(33)};
        for (String id : invalid) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GuiCheck.forNamespace("demo").guis(id), String.valueOf(id));
            assertTrue(error.getMessage().contains("[a-z0-9_-]{1,32}"), error.getMessage());
            assertTrue(error.getMessage().contains(String.valueOf(id)), error.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> GuiCheck.forNamespace("demo").guis((String[]) null));
        assertNotNull(GuiCheck.forNamespace("demo").guis("a", "a1_b-2", "a".repeat(32)));
        // A refused batch declares nothing, not even the valid ids before the bad one
        GuiCheck check = GuiCheck.forNamespace("demo");
        assertThrows(IllegalArgumentException.class, () -> check.guis("other-panel", "BAD GUI"));
        assertTrue(check.check(gui(button("{\"type\":\"open_gui\",\"ref\":\"other-panel\"}")))
                .toString().contains("mygui.validation.gui_missing"));
    }

    @Test
    void validListAndGuiNamesStillPass() {
        // Own, other-plugin and built-in list names are valid ids and stay declarable
        GuiCheck lists = GuiCheck.forNamespace("demo").lists("demo-rows", "other-rows", "online_players");
        assertEquals(List.of(), lists.check(gui(scroll("demo-rows"))));
        assertEquals(List.of(), lists.check(gui(scroll("other-rows"))));
        assertEquals(List.of(), lists.check(gui(scroll("online_players"))));
        // Other-plugin GUI names stay declarable by their full name
        assertEquals(List.of(), GuiCheck.forNamespace("demo").guis("other-panel")
                .check(gui(button("{\"type\":\"open_gui\",\"ref\":\"other-panel\"}"))));
    }
}
