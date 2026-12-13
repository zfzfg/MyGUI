package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.ActionHandler;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.AsyncActionHandler;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.ValueContext;
import io.zfzfg.mygui.api.ValueSource;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.Placeholders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** What plugins registered, per namespace. Lists go into the {@link DataSourceRegistry}, so built-in and plugin lists read the same. */
public final class ExtensionRegistry {
    /** A handler or value source slower than this costs the server a noticeable part of a tick. */
    static final long SLOW_MS = 50;
    private static final long LOG_GAP_NANOS = 60_000_000_000L;
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_]{1,16}");
    private static final Pattern ACTION_ID = Pattern.compile("[a-z0-9_]{1,32}");

    /**
     * @param ref     {@code namespace:id}
     * @param handler null when {@code async} does the work
     */
    public record RegisteredAction(String owner, String ref, ActionInfo info, ActionHandler handler, AsyncActionHandler async) {
        /** Null when the action asks for none. Registration already stored the node normalized. */
        public String permission() {
            return CommandText.permission(info.permission());
        }
    }

    /** One plugin's registrations. {@link #active()} turns false when it is closed or replaced. */
    public static final class Extension {
        private final String owner, namespace;
        private final Map<String, RegisteredAction> actions = new LinkedHashMap<>();
        private final Set<String> lists = new LinkedHashSet<>();
        private ValueSource values;
        private boolean active = true;

        private final Map<String, String> fragments = new HashMap<>();

        private Extension(String owner, String namespace) {
            this.owner = owner;
            this.namespace = namespace;
        }

        public String owner() { return owner; }
        public Map<String, String> fragments() { return fragments; }
        public String namespace() { return namespace; }
        public boolean active() { return active; }
        public List<RegisteredAction> actions() { return List.copyOf(actions.values()); }
        public Set<String> lists() { return Collections.unmodifiableSet(lists); }
        /** Null until the plugin set one. */
        public ValueSource values() { return values; }
    }

    private final Map<String, Extension> extensions = new TreeMap<>();
    private final DataSourceRegistry lists;
    private final Logger logger;
    private final Runnable changed;
    private final Map<String, Long> lastLog = new HashMap<>();

    /** @param changed called after registrations went away, so open GUIs can show that */
    ExtensionRegistry(DataSourceRegistry lists, Logger logger, Runnable changed) {
        this.lists = lists;
        this.logger = logger;
        this.changed = changed;
    }

    /** @throws IllegalArgumentException when the namespace is malformed or another owner holds it */
    public Extension register(String owner, String namespace) {
        if (owner == null || owner.isBlank()) throw new IllegalArgumentException("Owner is missing");
        if (namespace == null || !NAMESPACE.matcher(namespace).matches())
            throw new IllegalArgumentException("Namespace must match [a-z0-9_]{1,16}: " + namespace);
        Extension existing = extensions.get(namespace);
        if (existing != null) {
            if (!existing.owner.equals(owner)) throw new IllegalArgumentException("Namespace " + namespace + " belongs to " + existing.owner);
            drop(existing);
        }
        Extension extension = new Extension(owner, namespace);
        extensions.put(namespace, extension);
        return extension;
    }

    void addAction(Extension extension, String id, ActionInfo info, ActionHandler handler) {
        if (handler == null) throw new IllegalArgumentException("Action " + id + " needs info and a handler");
        put(extension, id, info, handler, null);
    }

    void addAction(Extension extension, String id, ActionInfo info, AsyncActionHandler handler) {
        if (handler == null) throw new IllegalArgumentException("Action " + id + " needs info and a handler");
        put(extension, id, info, null, handler);
    }

    private void put(Extension extension, String id, ActionInfo info, ActionHandler handler, AsyncActionHandler async) {
        if (id == null || !ACTION_ID.matcher(id).matches()) throw new IllegalArgumentException("Action id must match [a-z0-9_]{1,32}: " + id);
        if (info == null) throw new IllegalArgumentException("Action " + id + " needs info and a handler");
        // Like every other permission entering the core: trim, lowercase, then demand a plain node.
        // Blank stays "no permission"; a wildcard or an over-length node would fail closed for everyone at click time.
        String permission = CommandText.permission(info.permission());
        if (permission != null && !CommandText.isPermission(permission))
            throw new IllegalArgumentException("Action " + id + " permission must match [a-z0-9._-]{1," + Limits.MAX_PERMISSION_LENGTH + "} after trimming and lowercasing: " + info.permission());
        if (extension.actions.containsKey(id)) throw new IllegalArgumentException("Action already registered: " + id);
        ActionInfo stored = new ActionInfo(info.label(), info.description(), permission);
        extension.actions.put(id, new RegisteredAction(extension.owner, extension.namespace + ":" + id, stored, handler, async));
    }

    void setValues(Extension extension, ValueSource source) {
        extension.values = source;
    }

    void addList(Extension extension, DataSource source) {
        String name = source == null ? null : source.name();
        if (!Ids.isValid(name) || !name.startsWith(extension.namespace + "-"))
            throw new IllegalArgumentException("List name must be a valid id starting with " + extension.namespace + "-: " + name);
        lists.register(source);
        extension.lists.add(name);
    }

    /** Does nothing for an extension already closed or replaced, so a stale handle can't remove its successor. */
    void remove(Extension extension) {
        if (!extension.active) return;
        drop(extension);
        extensions.remove(extension.namespace);
        changed.run();
    }

    /** Everything of one plugin, for when it is disabled. */
    public void removeOwner(String owner) {
        for (Extension extension : new ArrayList<>(extensions.values()))
            if (extension.owner.equals(owner)) remove(extension);
    }

    private void drop(Extension extension) {
        extension.active = false;
        extension.lists.forEach(lists::unregister);
    }

    public List<Extension> all() {
        return List.copyOf(extensions.values());
    }

    /** What the extension of this namespace registered, for installing without a call from the plugin. */
    public Map<String, String> fragments(String namespace) {
        Extension extension = extensions.get(namespace);
        return extension == null ? Map.of() : extension.fragments();
    }

    public Optional<String> ownerOf(String namespace) {
        return Optional.ofNullable(extensions.get(namespace)).map(Extension::owner);
    }

    /** @param ref {@code namespace:id} from a stored GUI, may be anything */
    public Optional<RegisteredAction> action(String ref) {
        if (!Ids.isCallRef(ref)) return Optional.empty();
        int colon = ref.indexOf(':');
        Extension extension = extensions.get(ref.substring(0, colon));
        return extension == null ? Optional.empty() : Optional.ofNullable(extension.actions.get(ref.substring(colon + 1)));
    }

    public boolean hasAction(String ref) {
        return action(ref).isPresent();
    }

    /** Whether {@code {ext:<namespace>.…}} has someone to answer it. */
    public boolean hasValues(String namespace) {
        Extension extension = extensions.get(namespace);
        return extension != null && extension.values != null;
    }

    /** Null keeps the placeholder visible: no source, the source has no value or it failed. A failure never reaches the view. */
    String value(String key, ValueContext context) {
        Extension extension = extensions.get(Placeholders.extNamespace(key));
        if (extension == null || extension.values == null) return null;
        long start = System.nanoTime();
        try {
            String value = extension.values.value(Placeholders.extKey(key), context);
            return Placeholders.clip(value, Limits.MAX_TEXT_LENGTH);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            if (mayLog("fail " + extension.namespace)) logger.warning("Value source of " + extension.owner + " failed on " + key + ": " + e);
            return null;
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > SLOW_MS && mayLog("slow " + extension.namespace))
                logger.warning("Value source of " + extension.owner + " took " + ms + " ms on " + key + ". It runs on the main thread.");
        }
    }

    /** A source can fail for every player several times a second, one line a minute says the same. */
    private boolean mayLog(String what) {
        long now = System.nanoTime();
        Long last = lastLog.get(what);
        if (last != null && now - last < LOG_GAP_NANOS) return false;
        lastLog.put(what, now);
        return true;
    }
}
