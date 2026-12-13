package io.zfzfg.mygui.sample;

import io.zfzfg.mygui.testkit.GuiCheck;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the shipped panel through the same checks {@code installGui} runs, without a server.
 * The declarations below mirror exactly what {@code DemoGui.start()} registers before it installs,
 * so keep them in sync when DemoGui or the panel files change.
 */
class DemoGuiGuiCheckTest {

    private static GuiCheck demoCheck() {
        return GuiCheck.forNamespace("demo")
                .actions("bump", "slow")
                .values()
                .lists("demo-items", "demo-none", "demo-slots")
                .fragment("demo-nav", resource("demo-nav"));
    }

    @Test
    void demoGuiDeclarationsAcceptTheShippedPanel() {
        GuiCheck check = demoCheck();
        String panel = resource("demo-panel");
        assertEquals(List.of(), check.check(panel));
        assertDoesNotThrow(() -> check.assertValid(panel));
    }

    @Test
    void undeclaredFragmentIsNamed() {
        // The panel includes demo-nav, so without fragment("demo-nav", ...) the check must name it
        GuiCheck withoutFragment = GuiCheck.forNamespace("demo")
                .actions("bump", "slow")
                .values()
                .lists("demo-items", "demo-none", "demo-slots");
        String problems = withoutFragment.check(resource("demo-panel")).toString();
        assertTrue(problems.contains("Unknown fragment"), problems);
        assertTrue(problems.contains("demo-nav"), problems);
    }

    @Test
    void undeclaredActionIsNamed() {
        // DemoGui declares no action called undeclared, so a call to it must be named
        String panel = resource("demo-panel").replace("demo:slow", "demo:undeclared");
        assertTrue(panel.contains("demo:undeclared"), panel);
        String problems = demoCheck().check(panel).toString();
        assertTrue(problems.contains("mygui.validation.call_missing"), problems);
        assertTrue(problems.contains("demo:undeclared"), problems);
    }

    private static String resource(String name) {
        try (InputStream in = DemoGuiGuiCheckTest.class.getResourceAsStream("/mygui/" + name + ".json")) {
            assertNotNull(in, "The jar lacks mygui/" + name + ".json");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("Can't read mygui/" + name + ".json", e);
        }
    }
}
