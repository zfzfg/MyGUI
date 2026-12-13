package io.zfzfg.mygui.testkit;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The GUI example in the plugin guide is copy-paste material for plugin authors, so a reader must be able
 * to ship it verbatim: {@code GuiCheck} for its namespace has to accept it. An earlier version named
 * {@code crate_label} and {@code admin_area} in {@code editPolicy} while shipping an empty element list,
 * which the bundle check rejects as unknown elements.
 */
class GuideExampleTest {

    @Test
    void guideExamplePassesGuiCheckAndStillShowsAccessAndEditPolicy() throws IOException {
        String json = guideExample();
        var root = JsonParser.parseString(json).getAsJsonObject();
        assertTrue(root.has("access"), "The guide example must still show access:\n" + json);
        assertTrue(root.has("editPolicy"), "The guide example must still show editPolicy:\n" + json);
        List<String> problems = GuiCheck.forNamespace("demo").check(json);
        assertEquals(List.of(), problems,
                () -> "The guide example must pass GuiCheck for namespace demo, but got: " + problems + "\n" + json);
    }

    @Test
    void guideFragmentExampleSuppliesItsTabElement() throws IOException {
        String fragment = guideFragmentExample();
        var root = JsonParser.parseString(fragment).getAsJsonObject();
        boolean suppliesTab = root.has("elements") && root.get("elements").isJsonArray()
                && root.getAsJsonArray("elements").asList().stream()
                        .filter(element -> element.isJsonObject())
                        .map(element -> element.getAsJsonObject())
                        .anyMatch(element -> "tab_tasks".equals(element.has("id") ? element.get("id").getAsString() : null)
                                && element.has("rect") && element.get("rect").isJsonObject());
        // A page that only includes the fragment, as the guide shows it
        String page = "{\"schema\":9,\"id\":\"demo-tasks\",\"title\":\"Tasks\",\"size\":{\"w\":220,\"h\":150},"
                + "\"include\":[{\"fragment\":\"nav\",\"dx\":0,\"dy\":0}]}";
        List<String> problems = GuiCheck.forNamespace("demo").fragment("nav", fragment).check(page);
        assertEquals(List.of(), problems,
                () -> "A page that only includes the guide fragment must pass GuiCheck for namespace demo, but got: "
                        + problems + "\n" + fragment);
        assertTrue(suppliesTab, "The guide fragment example must contain a tab_tasks element with a rect:\n" + fragment);
    }

    /** The fenced {@code json} block for the fragment in {@code docs/PLUGIN_API.md}, exactly as written. */
    private static String guideFragmentExample() throws IOException {
        Path guide = locateGuide();
        String markdown = Files.readString(guide, StandardCharsets.UTF_8);
        int from = 0;
        while (true) {
            int start = markdown.indexOf("```json", from);
            if (start < 0) fail("No fragment example with tab_tasks in " + guide);
            int contentStart = markdown.indexOf('\n', start) + 1;
            int end = markdown.indexOf("```", contentStart);
            if (end < 0) fail("Unclosed json block in " + guide);
            String block = markdown.substring(contentStart, end);
            if (block.contains("\"tab_tasks\"") && block.contains("\"editPolicy\"")) return block;
            from = end + 3;
        }
    }

    /** The fenced {@code json} block for {@code demo-panel} in {@code docs/PLUGIN_API.md}, exactly as written. */
    private static String guideExample() throws IOException {
        Path guide = locateGuide();
        String markdown = Files.readString(guide, StandardCharsets.UTF_8);
        int from = 0;
        while (true) {
            int start = markdown.indexOf("```json", from);
            if (start < 0) fail("No GUI example for demo-panel found in " + guide);
            int contentStart = markdown.indexOf('\n', start) + 1;
            int end = markdown.indexOf("```", contentStart);
            if (end < 0) fail("Unclosed json block in " + guide);
            String block = markdown.substring(contentStart, end);
            if (block.contains("\"demo-panel\"") && block.contains("\"editPolicy\"")) return block;
            from = end + 3;
        }
    }

    /** Gradle runs tests from the module directory, an IDE from the repository root: walk up to {@code docs/}. */
    private static Path locateGuide() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("docs/PLUGIN_API.md");
            if (Files.isRegularFile(candidate)) return candidate;
        }
        return fail("docs/PLUGIN_API.md not found from " + Path.of("").toAbsolutePath());
    }
}
