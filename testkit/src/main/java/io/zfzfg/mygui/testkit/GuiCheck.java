package io.zfzfg.mygui.testkit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiBundleCheck;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.validation.ValidationIssue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Runs a plugin's GUI file through the checks {@code installGui} runs, without a server, so a mistake fails a unit test.
 * Name what your plugin registers, and the check complains about everything else the file refers to.
 *
 * <pre>{@code
 * GuiCheck check = GuiCheck.forNamespace("companion").actions("stop").values().lists("companion-tasks");
 * check.assertValid(Files.readString(Path.of("src/main/resources/mygui/panel.json")));
 * }</pre>
 *
 * <p>The declarations are trusted assertions, not proof: {@code GuiCheck} tests the sets you declared with
 * {@code actions(...)}, {@code values()}, {@code lists(...)} and {@code guis(...)}, while the server tests the real
 * registrations. A declared but unregistered action, value, list or GUI therefore passes {@code GuiCheck} and fails
 * {@code installGui} on the server, so the declarations must mirror exactly what {@code register(...)} installs.
 * One exception: when a plugin reinstalls a file whose text is unchanged since the last install, {@code installGui}
 * returns {@code UNCHANGED} after the bundle and {@code access} checks, without validating against the current
 * registrations. {@code GuiCheck} has no stored file to compare against, so it still names the missing declaration
 * for such a file.
 * Checks that need the running server also stay unchecked here: {@code actions.yml} templates, whether a texture
 * hash is stored, and PlaceholderAPI availability and the {@code papi.allow} list for {@code {papi:...}}
 * placeholders (the server checks those at install). The {@code {ext:...}} and {@code {param:...}} names inside
 * {@code confirm}, {@code confirmYes}, {@code confirmNo} and {@code feedback} texts are placeholder-checked here
 * like in a label: an {@code {ext:...}} namespace that is not this check's own declared namespace
 * ({@code values()}) and a malformed {@code {param:...}} key are named, as is a bogus generic key, while an
 * unknown key inside the known namespace and a well-formed {@code {param:...}} pass to runtime.
 *
 * <p>{@code actions(...)} declares {@code action(...)} and {@code asyncAction(...)} ids alike, because the server keeps
 * both in one map, and only for this namespace; {@code values()} likewise covers only this namespace. A call or
 * {@code {ext:...}} value from another namespace therefore cannot be declared here and is named, even though the
 * server accepts it when that plugin is registered. {@code lists(...)} and {@code guis(...)}, by contrast, take full names.
 */
public final class GuiCheck {
    // The namespace pattern of ExtensionRegistry.register in server-core. Keep the two in sync.
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_]{1,16}");
    // The action id pattern of ExtensionRegistry.addAction in server-core. Keep the two in sync.
    private static final Pattern ACTION_ID = Pattern.compile("[a-z0-9_]{1,32}");
    // The names the server registers itself, see BuiltinDataSources in server-core. Keep the two in sync.
    private static final Set<String> BUILTIN_SOURCES = Set.of(
            "online_players", "top_kills", "top_deaths", "top_play_time", "top_jumps");

    private final String namespace;
    private final Set<String> actions = new HashSet<>(), lists = new HashSet<>(), guis = new HashSet<>();
    private final Map<String, String> fragments = new HashMap<>();
    private boolean values;

    private GuiCheck(String namespace) {
        this.namespace = namespace;
    }

    /** @throws IllegalArgumentException when the namespace does not match [a-z0-9_]{1,16}, like {@code register()} on the server */
    public static GuiCheck forNamespace(String namespace) {
        if (namespace == null || !NAMESPACE.matcher(namespace).matches())
            throw new IllegalArgumentException("Namespace must match [a-z0-9_]{1,16}: " + namespace);
        return new GuiCheck(namespace);
    }

    /** Actions registered with {@code action(id, ...)} or {@code asyncAction(id, ...)}, without the namespace. Only this namespace's ids can be declared this way; a call to another namespace is named.
     * @throws IllegalArgumentException when an id does not match [a-z0-9_]{1,32} or was already declared, like {@code action()} on the server */
    public GuiCheck actions(String... ids) {
        if (ids == null) throw new IllegalArgumentException("Action ids must not be null");
        for (String id : ids) {
            if (id == null || !ACTION_ID.matcher(id).matches())
                throw new IllegalArgumentException("Action id must match [a-z0-9_]{1,32}: " + id);
        }
        Set<String> batch = new HashSet<>();
        for (String id : ids) {
            String ref = namespace + ":" + id;
            if (actions.contains(ref) || !batch.add(ref))
                throw new IllegalArgumentException("Action already registered: " + ref);
        }
        actions.addAll(batch);
        return this;
    }

    /** The plugin registers a value source, so {@code {ext:<namespace>.x}} resolves. Covers only this namespace; a value from another namespace is named. */
    public GuiCheck values() {
        values = true;
        return this;
    }

    /** Plugin list sources the GUI uses, by full name (also of other plugins). The built-in sources ({@code online_players}, {@code top_kills}, {@code top_deaths}, {@code top_play_time}, {@code top_jumps}) need no declaration.
     * @throws IllegalArgumentException when a name is not a valid id ([a-z0-9_-]{1,32}), like {@code addList()} on the server */
    public GuiCheck lists(String... names) {
        if (names == null) throw new IllegalArgumentException("List names must not be null");
        for (String name : names) {
            if (!Ids.isValid(name))
                throw new IllegalArgumentException("List name must match [a-z0-9_-]{1,32}: " + name);
        }
        lists.addAll(List.of(names));
        return this;
    }

    /** GUIs of other plugins or the server that a button opens, by full name. Links inside the namespace always pass, pages install one after the other.
     * @throws IllegalArgumentException when an id is not a valid id ([a-z0-9_-]{1,32}), like gui and list ids on the server */
    public GuiCheck guis(String... ids) {
        if (ids == null) throw new IllegalArgumentException("GUI ids must not be null");
        for (String id : ids) {
            if (!Ids.isValid(id))
                throw new IllegalArgumentException("GUI id must match [a-z0-9_-]{1,32}: " + id);
        }
        guis.addAll(List.of(ids));
        return this;
    }

    /** Same as {@code GuiExtension.fragment}: registering the same name again replaces the previous text.
     * @throws IllegalArgumentException when the name is not a valid id, or the json is null or larger than {@code Limits.MAX_GUI_JSON_BYTES}, like {@code fragment()} on the server */
    public GuiCheck fragment(String name, String json) {
        if (!Ids.isValid(name)) throw new IllegalArgumentException("Invalid fragment name: " + name);
        if (json == null || json.getBytes(StandardCharsets.UTF_8).length > Limits.MAX_GUI_JSON_BYTES)
            throw new IllegalArgumentException("Fragment " + name + " is missing or too large");
        fragments.put(name, json);
        return this;
    }

    /**
     * @return readable problems; empty only means the bundle, {@code access} and validator checks pass against
     *         the declared sets. Still pending on the server are whether the declared actions, values, lists
     *         and GUIs are actually registered, {@code actions.yml} templates, whether a texture used by
     *         {@code style.icon} or {@code background.texture} is stored, and PlaceholderAPI availability and
     *         the {@code papi.allow} list for {@code {papi:...}} placeholders. An empty result also does not
     *         predict {@code installGui} returning {@code CONFLICT} (broken provider files, or a GUI that exists
     *         and belongs to no plugin or to another owner), {@code REJECTED} because the server already holds
     *         the maximum number of GUIs ({@code Limits.MAX_GUIS}) on a new install, {@code REJECTED} because
     *         the GUI already holds too many versions on an update, or {@code REJECTED} when storing the GUI fails
     */
    public List<String> check(String json) {
        GuiBundleCheck.Prepared prepared = GuiBundleCheck.prepare(json, namespace, fragments);
        if (!prepared.problems().isEmpty()) return prepared.problems();
        List<String> access = accessProblem(prepared.json());
        if (!access.isEmpty()) return access;
        String self = prepared.gui().id;
        ValidationContext context = new ValidationContext(null, id -> guis.contains(id) || id.equals(self), null, null,
                source -> lists.contains(source) || (source != null && BUILTIN_SOURCES.contains(source)),
                actions::contains, known -> values && known.equals(namespace));
        List<ValidationIssue> issues = GuiValidator.validate(prepared.gui(), context);
        return new ArrayList<>(GuiBundleCheck.describe(GuiBundleCheck.withoutOwnLinks(issues, namespace)));
    }

    /**
     * The access block {@code installGui} reads from the prepared file, with the same semantics as the server's
     * {@code GuiAccess.parse}: {@code all} and {@code admin} ignore the permission field, {@code permission}
     * needs a usable node, anything else (a missing mode, a non-object or a null access) is rejected.
     */
    private static List<String> accessProblem(String json) {
        JsonElement accessJson;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (root == null || !root.isJsonObject()) return List.of("Invalid access: " + root);
            accessJson = root.getAsJsonObject().get("access");
        } catch (RuntimeException e) {
            return List.of("Invalid access: " + e.getMessage());
        }
        if (accessJson == null) return List.of();
        if (!accessOk(accessJson)) return List.of("Invalid access: " + accessJson);
        return List.of();
    }

    private static boolean accessOk(JsonElement json) {
        if (!json.isJsonObject()) return false;
        JsonObject object = json.getAsJsonObject();
        return switch (textOf(object, "mode")) {
            case null -> false;
            case "all", "admin" -> true;
            case "permission" -> CommandText.isPermission(CommandText.permission(textOf(object, "permission")));
            default -> false;
        };
    }

    private static String textOf(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    /** @throws AssertionError naming every problem */
    public void assertValid(String json) {
        List<String> problems = check(json);
        if (!problems.isEmpty()) throw new AssertionError("The GUI file has " + problems.size() + " problem(s):\n  " + String.join("\n  ", problems));
    }
}
