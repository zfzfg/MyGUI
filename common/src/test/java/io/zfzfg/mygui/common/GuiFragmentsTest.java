package io.zfzfg.mygui.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GuiFragmentsTest {
    private static final String NAV = """
            {"elements":[{"id":"tab","type":"button","rect":{"x":1,"y":2,"w":10,"h":10}}],
             "editPolicy":{"elements":{"tab":["text"],"own":["text"]},"zones":["nav_zone"]}}""";

    private static JsonObject resolved(String page, Map<String, String> fragments) throws Exception {
        return JsonParser.parseString(GuiFragments.resolve(page, fragments)).getAsJsonObject();
    }

    private static void refused(String page, Map<String, String> fragments, String part) {
        GuiFragments.Problem problem = assertThrows(GuiFragments.Problem.class, () -> GuiFragments.resolve(page, fragments));
        assertTrue(problem.getMessage().contains(part), problem.getMessage());
    }

    @Test
    void aFileWithoutIncludesStaysTheSameText() throws Exception {
        String page = "{ \"id\" : \"x\" }";
        assertSame(page, GuiFragments.resolve(page, Map.of()));
    }

    @Test
    void elementsComeFirstAndMoved() throws Exception {
        JsonObject out = resolved("""
                {"include":[{"fragment":"nav","dx":5,"dy":7}],"elements":[{"id":"mine","type":"label","rect":{"x":0,"y":0,"w":1,"h":1}}]}""", Map.of("nav", NAV));
        assertFalse(out.has("include"));
        var elements = out.getAsJsonArray("elements");
        assertEquals("tab", elements.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("mine", elements.get(1).getAsJsonObject().get("id").getAsString());
        JsonObject rect = elements.get(0).getAsJsonObject().getAsJsonObject("rect");
        assertEquals(6, rect.get("x").getAsInt());
        assertEquals(9, rect.get("y").getAsInt());
    }

    @Test
    void aPageKeepsItsOwnPolicyForAnElement() throws Exception {
        JsonObject out = resolved("""
                {"include":[{"fragment":"nav"}],"editPolicy":{"defaults":["style"],"elements":{"own":["hide"]},"zones":["page_zone"]}}""", Map.of("nav", NAV));
        JsonObject policy = out.getAsJsonObject("editPolicy");
        assertEquals("style", policy.getAsJsonArray("defaults").get(0).getAsString());
        assertEquals("hide", policy.getAsJsonObject("elements").getAsJsonArray("own").get(0).getAsString());
        assertEquals("text", policy.getAsJsonObject("elements").getAsJsonArray("tab").get(0).getAsString());
        assertEquals(2, policy.getAsJsonArray("zones").size());
    }

    @Test
    void aFragmentWithoutAPolicyLeavesThePageAlone() throws Exception {
        JsonObject out = resolved("{\"include\":[{\"fragment\":\"a\"}]}", Map.of("a", "{}"));
        assertFalse(out.has("editPolicy"));
        assertEquals(0, out.getAsJsonArray("elements").size());
    }

    @Test
    void fractionalOffsetsAreRefusedInsteadOfTruncated() {
        Map<String, String> nav = Map.of("nav", NAV);
        refused("{\"include\":[{\"fragment\":\"nav\",\"dx\":1.9}]}", nav, "dx must be a whole number");
        refused("{\"include\":[{\"fragment\":\"nav\",\"dy\":-0.5}]}", nav, "dy must be a whole number");
        String badX = "{\"elements\":[{\"id\":\"tab\",\"type\":\"button\",\"rect\":{\"x\":1.9,\"y\":2,\"w\":10,\"h\":10}}]}";
        refused("{\"include\":[{\"fragment\":\"f\"}]}", Map.of("f", badX), "x must be a whole number");
        String badY = "{\"elements\":[{\"id\":\"tab\",\"type\":\"button\",\"rect\":{\"x\":1,\"y\":-0.5,\"w\":10,\"h\":10}}]}";
        refused("{\"include\":[{\"fragment\":\"f\"}]}", Map.of("f", badY), "y must be a whole number");
    }

    @Test
    void integralOffsetsIncludingTwoPointZeroStillResolve() throws Exception {
        JsonObject out = resolved("""
                {"include":[{"fragment":"nav","dx":2.0,"dy":-1.0}]}""", Map.of("nav", NAV));
        JsonObject rect = out.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rect");
        assertEquals(3, rect.get("x").getAsInt());
        assertEquals(1, rect.get("y").getAsInt());

        String whole = "{\"elements\":[{\"id\":\"tab\",\"type\":\"button\",\"rect\":{\"x\":1.0,\"y\":2.0,\"w\":10,\"h\":10}}]}";
        JsonObject plain = resolved("{\"include\":[{\"fragment\":\"f\"}]}", Map.of("f", whole));
        JsonObject plainRect = plain.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rect");
        assertEquals(1, plainRect.get("x").getAsInt());
        assertEquals(2, plainRect.get("y").getAsInt());
    }

    @Test
    void deepNestingIsAProblemNotAStackOverflow() {
        // Well under Limits.MAX_GUI_JSON_BYTES, but far past what the writer's recursion survives
        int depth = 80_000;
        String nested = "{\"a\":".repeat(depth) + "1" + "}".repeat(depth);
        String page = "{\"include\":[{\"fragment\":\"f\"}],\"elements\":[" + nested + "]}";
        refused(page, Map.of("f", "{\"elements\":[]}"), "too deeply");
    }

    @Test
    void badFilesAreRefusedWithAReason() {
        Map<String, String> nav = Map.of("nav", NAV);
        refused("not json {", nav, "The file");
        refused("[]", nav, "must be a JSON object");
        refused("{\"include\":1}", nav, "must be a list");
        refused("{\"include\":[1]}", nav, "object");
        refused("{\"include\":[{\"fragment\":\"none\"}]}", nav, "Unknown fragment: none");
        refused("{\"include\":[{}]}", nav, "Unknown fragment");
        refused("{\"include\":[{\"fragment\":\"nav\"}]}", null, "Unknown fragment");
        refused("{\"include\":[{\"fragment\":\"nav\",\"dx\":\"a\"}]}", nav, "dx must be a number");
        refused("{\"include\":[{\"fragment\":\"nav\",\"dx\":99999}]}", nav, "out of range");
        refused("{\"include\":[{\"fragment\":\"nav\"}],\"elements\":1}", nav, "elements must be a list");
        refused("{\"include\":[" + "{\"fragment\":\"nav\"},".repeat(Limits.MAX_INCLUDES) + "{\"fragment\":\"nav\"}]}", nav, "at most");
        String one = "{\"include\":[{\"fragment\":\"f\"}]}";
        refused(one, Map.of("f", "broken {"), "Fragment f");
        refused(one, Map.of("f", "{\"include\":[]}"), "can't include");
        refused(one, Map.of("f", "{\"elements\":1}"), "elements must be a list");
        refused(one, Map.of("f", "{\"elements\":[1]}"), "needs a rect");
        refused(one, Map.of("f", "{\"elements\":[{\"id\":\"a\"}]}"), "needs a rect");
        refused(one, Map.of("f", "{\"editPolicy\":1}"), "editPolicy");
    }
}
