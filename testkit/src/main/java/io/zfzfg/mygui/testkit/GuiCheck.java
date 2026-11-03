package io.zfzfg.mygui.testkit;

import io.zfzfg.mygui.common.GuiBundleCheck;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs a plugin's GUI file through the checks {@code installGui} runs, without a server, so a mistake fails a unit test.
 * Name what your plugin registers, and the check complains about everything else the file refers to.
 *
 * <pre>{@code
 * GuiCheck check = GuiCheck.forNamespace("companion").actions("stop").values().lists("companion-tasks");
 * check.assertValid(Files.readString(Path.of("src/main/resources/mygui/panel.json")));
 * }</pre>
 *
 * <p>Two things only the running server knows stay unchecked: {@code actions.yml} templates and whether a texture hash is stored.
 */
public final class GuiCheck {
    private final String namespace;
    private final Set<String> actions = new HashSet<>(), lists = new HashSet<>(), guis = new HashSet<>();
    private final Map<String, String> fragments = new HashMap<>();
    private boolean values;

    private GuiCheck(String namespace) {
        this.namespace = namespace;
    }

    public static GuiCheck forNamespace(String namespace) {
        return new GuiCheck(namespace);
    }

    /** Actions registered with {@code action(id, ...)}, without the namespace. */
    public GuiCheck actions(String... ids) {
        for (String id : ids) actions.add(namespace + ":" + id);
        return this;
    }

    /** The plugin registers a value source, so {@code {ext:<namespace>.x}} resolves. */
    public GuiCheck values() {
        values = true;
        return this;
    }

    public GuiCheck lists(String... names) {
        lists.addAll(List.of(names));
        return this;
    }

    /** GUIs of other plugins or the server that a button opens. Links inside the namespace always pass, pages install one after the other. */
    public GuiCheck guis(String... ids) {
        guis.addAll(List.of(ids));
        return this;
    }

    /** Same as {@code GuiExtension.fragment}. */
    public GuiCheck fragment(String name, String json) {
        fragments.put(name, json);
        return this;
    }

    /** @return readable problems, empty when the server would take the file */
    public List<String> check(String json) {
        GuiBundleCheck.Prepared prepared = GuiBundleCheck.prepare(json, namespace, fragments);
        if (!prepared.problems().isEmpty()) return prepared.problems();
        String self = prepared.gui().id;
        ValidationContext context = new ValidationContext(null, id -> guis.contains(id) || id.equals(self), null, null,
                lists::contains, actions::contains, known -> values && known.equals(namespace));
        List<ValidationIssue> issues = GuiValidator.validate(prepared.gui(), context);
        return new ArrayList<>(GuiBundleCheck.describe(GuiBundleCheck.withoutOwnLinks(issues, namespace)));
    }

    /** @throws AssertionError naming every problem */
    public void assertValid(String json) {
        List<String> problems = check(json);
        if (!problems.isEmpty()) throw new AssertionError("The GUI file has " + problems.size() + " problem(s):\n  " + String.join("\n  ", problems));
    }
}
