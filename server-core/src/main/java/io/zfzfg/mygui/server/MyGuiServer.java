package io.zfzfg.mygui.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.GuiDiff;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.PreviewView;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Style;
import io.zfzfg.mygui.common.protocol.ChunkAssembler;
import io.zfzfg.mygui.common.protocol.Chunks;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.GuiMetaStore;
import io.zfzfg.mygui.server.storage.GuiStore;
import io.zfzfg.mygui.server.storage.PlayerDataStore;
import io.zfzfg.mygui.server.storage.TextureStore;
import io.zfzfg.mygui.server.storage.VersionStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Level;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Platform-independent server core. Adapters forward joins, packets and commands here.
 * Every request is checked against the player's permissions again.
 */
public final class MyGuiServer {
    private static final int MAX_TEXTURE_REQUEST = 32;
    private static final int MAX_SUGGESTIONS = 32;

    private final PlatformBridge platform;
    private final GuiStore guis;
    private final GuiMetaStore meta;
    private final VersionStore versions;
    private final TextureStore textures;
    private final PlayerDataStore playerData;
    private final ActionWhitelist actions = new ActionWhitelist();
    /** Player names allowed in {row.name}: the only row value that may reach a command. */
    private static final String PLAYER_NAME = "[a-zA-Z0-9_]{1,16}";
    private final DataSourceRegistry dataSources = new DataSourceRegistry();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicReference<LongSupplier> clock = new AtomicReference<>(System::currentTimeMillis);
    private final String modVersion;

    public MyGuiServer(PlatformBridge platform, Path dataDir, String modVersion) {
        this.platform = platform;
        this.modVersion = modVersion;
        this.guis = new GuiStore(dataDir.resolve("guis"), platform.logger());
        this.meta = new GuiMetaStore(dataDir.resolve("guis"), platform.logger());
        this.versions = new VersionStore(dataDir.resolve("versions"), platform.logger());
        this.textures = new TextureStore(dataDir.resolve("textures"));
        this.playerData = new PlayerDataStore(dataDir.resolve("players"), platform.logger());

        registerDefaultDataSources();
    }

    private void registerDefaultDataSources() {
        dataSources.register(new DataSource() {
            @Override
            public String name() { return "online_players"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.onlinePlayers(limit);
            }
            @Override
            public List<String> columns() { return List.of("rank", "name", "value", "ping", "world"); }
        });
        dataSources.register(new DataSource() {
            @Override
            public String name() { return "top_kills"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.topStatistic("mob_kills", limit);
            }
        });
        dataSources.register(new DataSource() {
            @Override
            public String name() { return "top_deaths"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.topStatistic("deaths", limit);
            }
        });
        dataSources.register(new DataSource() {
            @Override
            public String name() { return "top_play_time"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.topStatistic("play_time", limit);
            }
        });
        dataSources.register(new DataSource() {
            @Override
            public String name() { return "top_jumps"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.topStatistic("jump", limit);
            }
        });
    }

    public DataSourceRegistry dataSources() {
        return dataSources;
    }

    public void registerDataSource(DataSource source) {
        dataSources.register(source);
    }

    /** Test hook. Sessions read the clock through {@link #now()}, so this applies to sessions already created. */
    void setClock(LongSupplier clock) {
        this.clock.set(clock);
    }

    private long now() {
        return clock.get().getAsLong();
    }

    /** Reloads GUIs, access files, version history and the template list. */
    public List<String> reload(Map<String, ActionWhitelist.Entry> whitelist) throws IOException {
        List<String> problems = new ArrayList<>();
        problems.addAll(guis.loadAll());
        problems.addAll(meta.loadAll());
        problems.addAll(versions.loadAndAdopt(guis));
        actions.replace(whitelist).forEach(name -> problems.add("actions: " + name));
        for (String warning : actions.consolePermissionWarnings()) {
            problems.add(warning);
            platform.logger().warning("Console template without a permission (" + warning + "). Set permission: " + Permissions.PUBLIC + " to allow every player.");
        }
        return problems;
    }

    public void onJoin(UUID player) {
        sessions.put(player, new Session(player, this::now));
    }

    public void onQuit(UUID player) {
        sessions.remove(player);
        playerData.unload(player);
    }

    public GuiStore guis() {
        return guis;
    }

    public GuiMetaStore meta() {
        return meta;
    }

    public VersionStore versions() {
        return versions;
    }

    public ActionWhitelist actions() {
        return actions;
    }

    public PlayerDataStore playerData() {
        return playerData;
    }

    public boolean hasMod(UUID player) {
        Session session = sessions.get(player);
        return session != null && session.hasMod;
    }

    public Set<String> guiIds() {
        Set<String> ids = new TreeSet<>();
        ids.addAll(versions.ids());
        ids.addAll(guis.ids());
        return ids;
    }

    public enum OpenResult { OK, NO_MOD, NOT_FOUND, NO_PERMISSION, NOT_RELEASED }

    /** Failure of a command or an editor call. {@code issues} is empty when the problem is not a validation list. */
    public record CallResult(String key, List<ValidationIssue> issues, Object[] args) {
        public static CallResult of(String key, Object... args) {
            return new CallResult(key, List.of(), args);
        }

        public static CallResult invalid(List<ValidationIssue> issues) {
            return new CallResult("mygui.error.validation_failed", issues, new Object[]{issues.size()});
        }
    }

    /** One button line for {@code /mygui info}. {@code permission} is null when the button does not ask for one. */
    public record ButtonInfo(String element, String text, String mode, String permission, boolean blocked) {}

    /** Access rule, versions and buttons. {@code subjectOpen} is false when no subject was given. */
    public record GuiInfo(String id, String title, String mode, String permission, Integer released, int latest,
                          int versionCount, boolean subjectOpen, List<ButtonInfo> buttons) {}

    /**
     * Opens a GUI. {@code checkPermission} is false when an admin forces it open for someone;
     * the session then remembers that so clicks keep working.
     */
    public OpenResult openGui(UUID player, String guiId, boolean checkPermission) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) {
            platform.message(player, "no_mod");
            return OpenResult.NO_MOD;
        }
        GuiDefinition live = liveGui(guiId);
        if (live == null) {
            if (versions.has(guiId) && versions.releasedNumber(guiId) == null)
                return canVersions(player) ? OpenResult.NOT_RELEASED : OpenResult.NOT_FOUND;
            return OpenResult.NOT_FOUND;
        }
        if (checkPermission && !mayOpen(player, guiId)) return OpenResult.NO_PERMISSION;
        sendOpen(session, live, true, !checkPermission, false, 0);
        return OpenResult.OK;
    }

    public void closeGui(UUID player) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) return;
        session.clearOpenGui();
        send(player, Envelope.of(Protocol.GUI_CLOSE, new JsonObject()));
    }

    /** Opens the editor. Managers without {@code mygui.creator} get the list only. */
    public boolean openEditor(UUID player, String guiId) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) {
            platform.message(player, "no_mod");
            return false;
        }
        if (!isCreator(player) && !isManage(player)) return false;
        JsonObject body = new JsonObject();
        if (guiId != null && Ids.isValid(guiId)) body.addProperty("gui", guiId);
        send(player, Envelope.of(Protocol.EDITOR_OPEN, body));
        return true;
    }

    public GuiInfo describe(String guiId, UUID subject) {
        if (!exists(guiId)) return null;
        GuiDefinition gui = versions.latest(guiId).orElse(guis.get(guiId).orElse(null));
        GuiAccess access = meta.access(guiId);
        List<ButtonInfo> buttons = new ArrayList<>();
        if (gui != null && gui.elements != null) {
            for (Element element : gui.elements) {
                if (element == null || element.action == null || element.action.type == null || !element.action.type.isRun()) continue;
                Action action = element.action;
                String mode = action.type == ActionType.RUN_CONSOLE ? "console" : "player";
                String permission = action.permission;
                if (action.ref != null && (action.command == null || action.command.isBlank())) {
                    Optional<ActionWhitelist.Entry> entry = actions.get(action.ref);
                    if (entry.isPresent()) {
                        mode = entry.get().asConsole() ? "console" : "player";
                        if (permission == null) permission = entry.get().permission();
                    }
                }
                boolean blocked = subject != null && !allowedToRun(subject, action);
                buttons.add(new ButtonInfo(element.id, element.text == null ? "" : element.text, mode, permission, blocked));
            }
        }
        String title = gui == null || gui.title == null ? "" : gui.title;
        return new GuiInfo(guiId, title, access.mode().wire(), access.permission(), versions.releasedNumber(guiId),
                versions.latestNumber(guiId), versions.versionCount(guiId), subject != null && mayOpen(subject, guiId), buttons);
    }

    public CallResult setAccess(UUID actor, String guiId, String mode, String permission) throws IOException {
        if (!exists(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        GuiAccess access = GuiAccess.parse(mode, permission);
        if (access == null) return CallResult.of("mygui.validation.permission");
        meta.save(guiId, access);
        platform.logger().info(name(actor) + " set access of " + guiId + " to " + access.mode().wire()
                + (access.permission() == null ? "" : " " + access.permission()));
        refreshOpen(guiId);
        return null;
    }

    public CallResult release(UUID actor, boolean console, String guiId, int version) throws IOException {
        Optional<GuiDefinition> gui = versions.get(guiId, version);
        if (gui.isEmpty()) return CallResult.of("mygui.error.gui_not_found", guiId);
        normalize(gui.get());
        List<ValidationIssue> issues = validate(gui.get());
        if (!console) issues.addAll(checkRights(actor, gui.get(), versions.releasedTuples(guiId)));
        if (!issues.isEmpty()) return CallResult.invalid(issues);
        VersionStore.Outcome outcome = versions.release(guiId, version, guis::save);
        if (outcome.status() == VersionStore.Status.NOT_FOUND) return CallResult.of("mygui.error.gui_not_found", guiId);
        platform.logger().info(name(actor) + " released " + guiId + " version " + version);
        refreshOpen(guiId);
        return null;
    }

    public CallResult deleteVersions(UUID actor, String guiId, List<Integer> which, boolean old) throws IOException {
        if (!versions.has(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        if (old) {
            int removed = versions.deleteOld(guiId);
            platform.logger().info(name(actor) + " deleted " + removed + " old versions of " + guiId);
            return null;
        }
        if (which == null || which.isEmpty()) return CallResult.of("mygui.error.gui_not_found", guiId);
        for (int version : which) {
            VersionStore.Outcome outcome = versions.deleteOne(guiId, version);
            if (outcome.status() == VersionStore.Status.PROTECTED) return CallResult.of("mygui.error.version_released", version);
            if (outcome.status() == VersionStore.Status.NOT_FOUND) return CallResult.of("mygui.error.gui_not_found", version);
            platform.logger().info(name(actor) + " deleted " + guiId + " version " + version);
        }
        return null;
    }

    /** Shows an old version. Does not set the session's open GUI, so a click cannot run it. */
    public CallResult view(UUID player, String guiId, int version) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) {
            platform.message(player, "no_mod");
            return CallResult.of("mygui.error.no_mod");
        }
        if (!canVersions(player)) return CallResult.of("mygui.error.no_permission");
        int resolved = version > 0 ? version : versions.latestNumber(guiId);
        Optional<GuiDefinition> gui = versions.get(guiId, resolved);
        if (gui.isEmpty()) return CallResult.of("mygui.error.gui_not_found", guiId);
        sendOpen(session, gui.get(), false, false, true, resolved);
        return null;
    }

    public boolean deleteGui(UUID actor, String guiId) throws IOException {
        if (!exists(guiId)) return false;
        int count = versions.versionCount(guiId);
        versions.deleteGui(guiId);
        meta.delete(guiId);
        guis.delete(guiId);
        platform.logger().info(name(actor) + " deleted GUI " + guiId + " (" + count + " versions)");
        refreshOpen(guiId);
        return true;
    }

    public void onPayload(UUID player, byte[] data) {
        Session session = sessions.computeIfAbsent(player, id -> new Session(id, this::now));
        if (!session.limiter.tryAcquire()) {
            if (session.droppedPackets++ % 100 == 0)
                platform.logger().warning("Rate limit: dropped packets from " + platform.name(player));
            return;
        }
        Envelope env;
        try {
            env = EnvelopeCodec.decode(data, Limits.MAX_SERVERBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            platform.logger().warning("Bad packet from " + platform.name(player) + ": " + e.getMessage());
            return;
        }
        if (!Protocol.HELLO.equals(env.type()) && !session.hasMod) return;
        try {
            switch (env.type()) {
                case Protocol.HELLO -> onHello(session, env);
                case Protocol.GUI_CLICK -> onClick(session, env);
                case Protocol.GUI_CLOSED -> {
                    if (session.openGui != null && session.openGui.equals(env.str("gui"))) {
                        guis.get(session.openGui).ifPresent(gui -> savePersisted(session, gui, env.obj("persist")));
                        session.clearOpenGui();
                    }
                }
                case Protocol.GUI_CUSTOM -> onCustom(session, env);
                case Protocol.TEXTURE_REQUEST -> onTextureRequest(session, env);
                case Protocol.GUI_VIEW -> onView(session, env);
                case Protocol.EDITOR_LIST, Protocol.EDITOR_LOAD, Protocol.EDITOR_DELETE,
                     Protocol.EDITOR_CHUNK, Protocol.EDITOR_COMMIT, Protocol.EDITOR_ACCESS,
                     Protocol.EDITOR_VERSIONS, Protocol.EDITOR_RELEASE, Protocol.EDITOR_VERSION_DELETE,
                     Protocol.EDITOR_SUGGEST, Protocol.EDITOR_TEST, Protocol.EDITOR_RESOLVE -> onEditor(session, env);
                default -> { }
            }
        } catch (IOException e) {
            platform.logger().warning("Storage error: " + e.getMessage());
            error(player, env, "mygui.error.storage");
        } catch (RuntimeException e) {
            // Whatever a packet triggers stays here: the sender gets an answer and the next packet works
            platform.logger().log(Level.SEVERE, "Failed to handle " + env.type() + " from " + platform.name(player), e);
            error(player, env, "mygui.error.internal");
        }
    }

    private void onHello(Session session, Envelope env) {
        int protocol = env.integer("protocol", -1);
        String locale = env.str("locale");
        if (locale != null && locale.matches("[a-z]{2,3}_[a-z]{2,3}")) session.locale = locale;
        session.modVersion = env.str("modVersion");
        JsonObject body = new JsonObject();
        body.addProperty("protocol", Protocol.VERSION);
        body.addProperty("serverType", platform.serverType());
        body.addProperty("serverVersion", modVersion);
        if (protocol != Protocol.VERSION) {
            body.addProperty("compatible", false);
            send(session.player, Envelope.reply(env, Protocol.WELCOME, body));
            platform.logger().info(platform.name(session.player) + " speaks protocol " + protocol + ", server " + Protocol.VERSION);
            return;
        }
        session.hasMod = true;
        body.addProperty("compatible", true);
        rights(session.player, body);
        JsonObject limits = new JsonObject();
        limits.addProperty("maxElements", Limits.MAX_ELEMENTS);
        limits.addProperty("maxWidth", Limits.MAX_GUI_WIDTH);
        limits.addProperty("maxHeight", Limits.MAX_GUI_HEIGHT);
        limits.addProperty("maxTextureSize", Limits.MAX_TEXTURE_SIZE);
        limits.addProperty("maxTextureBytes", Limits.MAX_TEXTURE_BYTES);
        body.add("limits", limits);
        body.addProperty("papiEnabled", platform.isPapiAvailable());
        // Only the editor needs these, and a player has no reason to learn what the server allows
        if (isCreator(session.player) || isManage(session.player)) {
            JsonArray allowedPapi = new JsonArray();
            for (String p : platform.allowedPapi()) allowedPapi.add(p);
            body.add("allowedPapi", allowedPapi);
            JsonArray sources = new JsonArray();
            for (String s : dataSources.names()) sources.add(s);
            body.add("dataSources", sources);
        }
        send(session.player, Envelope.reply(env, Protocol.WELCOME, body));
    }

    private void onClick(Session session, Envelope env) {
        String guiId = env.str("gui");
        String elementId = env.str("element");
        if (guiId == null || !guiId.equals(session.openGui)) return;
        if (!session.openedByServer && !mayOpen(session.player, guiId)) {
            error(session.player, env, "mygui.error.no_permission");
            closeGui(session.player);
            return;
        }
        Optional<GuiDefinition> gui = guis.get(guiId);
        if (gui.isEmpty()) return;

        Clicked clicked = resolveClick(session, gui.get(), elementId);
        if (clicked == null || clicked.action() == null || clicked.action().type == null
                || clicked.element().type == null || !clicked.element().type.isClickable()) return;
        Element elementToRun = clicked.element();
        Action action = clicked.action();

        long now = now();
        String clickKey = guiId + "\0" + elementId;
        Long previous = session.lastAttempt.get(clickKey);
        if (previous != null && now - previous < Limits.MIN_CLICK_GAP_MS) return;
        session.lastAttempt.put(clickKey, now);
        savePersisted(session, gui.get(), env.obj("persist"));
        if (action.cooldown != null && action.cooldown > 0) {
            Long ran = session.lastRun.get(clickKey);
            if (ran != null) {
                long remain = ran + action.cooldown * 1000L - now;
                if (remain > 0) {
                    error(session.player, env, "mygui.error.cooldown", (remain + 999) / 1000);
                    return;
                }
            }
        }

        if (action.type.isRun()) {
            action = withInputs(session, env, gui.get(), action);
            if (action == null) return;
        }
        switch (action.type) {
            case CLOSE -> {
                session.lastRun.put(clickKey, now);
                closeGui(session.player);
            }
            case OPEN_GUI -> {
                OpenResult result = openGui(session.player, action.ref, true);
                if (result == OpenResult.NO_PERMISSION) error(session.player, env, "mygui.error.no_permission");
                else if (result == OpenResult.NOT_RELEASED) error(session.player, env, "mygui.error.gui_not_released", action.ref);
                else if (result == OpenResult.NOT_FOUND) error(session.player, env, "mygui.error.gui_not_found", String.valueOf(action.ref));
                else if (result == OpenResult.OK) session.lastRun.put(clickKey, now);
            }
            case OPEN_URL -> {
                if (!CommandText.isWebUrl(action.url)) return;
                session.lastRun.put(clickKey, now);
                logClick(session, elementToRun, "url", action.url, "ok");
                JsonObject body = new JsonObject();
                body.addProperty("url", action.url);
                send(session.player, Envelope.of(Protocol.GUI_OPEN_URL, body));
            }
            case RUN_PLAYER, RUN_CONSOLE -> runClick(session, env, elementToRun, action, clickKey, now);
        }
    }

    /**
     * Copies an action with the player's values filled in, or returns null after telling the player why it can't run.
     * Rules come from the stored GUI and are checked here as well, because a hand-edited file can skip the validator.
     */
    private Action withInputs(Session session, Envelope env, GuiDefinition gui, Action action) {
        List<String> ids = action.inputIds();
        Map<String, String> filled = new HashMap<>();
        JsonObject values = env.obj("values");
        for (String id : ids) {
            Element input = gui.find(id).orElse(null);
            if (!InputRules.usableInCommand(input) || GuiValidator.inList(input, gui)) {
                brokenButton(session, env, "mygui.error.input_broken", id);
                return null;
            }
            InputRules.Result result = InputRules.check(input, values == null ? null : values.get(id));
            if (!result.isOk()) {
                error(session.player, env, result.error(), result.args());
                return null;
            }
            if (InputRules.PLAYER.equals(InputRules.inputType(input)) && input.type == ElementType.TEXT_INPUT && !platform.isOnline(result.value())) {
                error(session.player, env, "mygui.error.input_offline", result.value());
                return null;
            }
            filled.put(id, result.value());
        }
        Action copy = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(action), Action.class);
        copy.command = Placeholders.fillInputs(copy.command, filled::get);
        if (copy.more != null) copy.more = copy.more.stream().map(next -> Placeholders.fillInputs(next, filled::get)).toList();
        copy.feedback = Placeholders.fillInputs(copy.feedback, filled::get);
        // Anything left is a broken reference, and it must not run as literal text
        boolean left = Placeholders.hasInputToken(copy.feedback) || copy.commands().stream().anyMatch(Placeholders::hasInputToken);
        if (left) {
            brokenButton(session, env, "mygui.error.input_broken", "?");
            return null;
        }
        return copy;
    }

    /** Stores what the player set in fields marked for it. Only their own file, and only values that pass the field's rules. */
    private void savePersisted(Session session, GuiDefinition gui, JsonObject values) {
        if (values == null) return;
        int n = 0;
        for (var entry : values.entrySet()) {
            if (n++ >= Limits.MAX_PERSISTED_PER_MESSAGE) return;
            Element input = gui.find(entry.getKey()).orElse(null);
            if (input == null || !Boolean.TRUE.equals(input.persist) || !InputRules.canPersist(input) || GuiValidator.inList(input, gui)) continue;
            InputRules.Result result = InputRules.check(input, entry.getValue());
            if (!result.isOk()) continue;
            try {
                playerData.setValue(session.player, gui.id, input.id, result.value());
            } catch (IOException e) {
                platform.logger().warning("Could not store a value for " + platform.name(session.player) + ": " + e.getMessage());
            }
        }
    }

    /** What a click refers to: the element and the action to run, with row data already filled in. */
    private record Clicked(Element element, Action action) {}

    /**
     * Finds the target of a click. A row template is never clickable by its own id: only the row copy
     * the player was shown, and its data from the snapshot that view was built from.
     */
    private Clicked resolveClick(Session session, GuiDefinition gui, String elementId) {
        Optional<Element> stored = gui.find(elementId);
        if (stored.isPresent()) {
            Element element = stored.get();
            if (isRowTemplate(gui, element) || hasRowPlaceholder(element.action)) return null;
            return new Clicked(element, element.action);
        }
        if (session.currentView == null) return null;
        Optional<Element> row = session.currentView.find(elementId);
        if (row.isEmpty() || row.get().rowIndex == null || row.get().rowTemplate == null) return null;
        Optional<Element> template = gui.find(row.get().rowTemplate);
        if (template.isEmpty() || template.get().action == null) return null;
        Map<String, String> data = rowData(session, template.get().parent, row.get().rowIndex);
        if (data == null) return null;
        Action action = rowAction(template.get().action, data);
        return action == null ? null : new Clicked(row.get(), action);
    }

    private static boolean isRowTemplate(GuiDefinition gui, Element element) {
        return element.parent != null && gui.find(element.parent).map(ListExpander::isList).orElse(false);
    }

    private static boolean hasRowPlaceholder(Action action) {
        if (action == null) return false;
        if (action.command != null && action.command.contains("{row.")) return true;
        return action.more != null && action.more.stream().anyMatch(c -> c != null && c.contains("{row."));
    }

    private static Map<String, String> rowData(Session session, String scrollId, int index) {
        List<Map<String, String>> rows = session.lastListData.get(scrollId);
        return rows != null && index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    /** Copies a template action and fills its row placeholders. Null if the row data cannot be used safely. */
    private Action rowAction(Action template, Map<String, String> row) {
        Action action = GuiCodec.GSON.fromJson(GuiCodec.GSON.toJsonTree(template), Action.class);
        String name = row.get("name");
        String rank = row.get("rank");
        if (action.command != null) {
            action.command = fillRow(action.command, name, rank);
            if (action.command == null) return null;
        }
        if (action.more != null) {
            List<String> filled = new ArrayList<>();
            for (String next : action.more) {
                String fill = fillRow(next, name, rank);
                if (fill == null) return null;
                filled.add(fill);
            }
            action.more = filled;
        }
        return action;
    }

    /** Fills {row.name} and {row.rank} in one command. Null if a value is missing or unsafe, or another row value is left. */
    private String fillRow(String command, String name, String rank) {
        String out = command;
        if (out.contains("{row.name}")) {
            if (name == null || !name.matches(PLAYER_NAME)) {
                platform.logger().warning("Rejected click on row with unsafe player name: " + name);
                return null;
            }
            out = out.replace("{row.name}", name);
        }
        if (out.contains("{row.rank}")) {
            if (rank == null || !rank.matches("[0-9]+")) return null;
            out = out.replace("{row.rank}", rank);
        }
        return out.contains("{row.") ? null : out;
    }

    private void runClick(Session session, Envelope env, Element element, Action action, String clickKey, long now) {
        List<String> commands;
        boolean console;
        String templateName = null;
        if (action.command != null && !action.command.isBlank()) {
            console = action.type == ActionType.RUN_CONSOLE;
            if (console) {
                if (action.permission == null || action.permission.isBlank() || !platform.hasPermission(session.player, action.permission)) {
                    denyClick(session, env, element, "console", String.join(" ; ", action.commands()));
                    return;
                }
            } else {
                // All links are checked first, so a chain never stops halfway over a missing right
                for (String next : action.commands()) {
                    switch (platform.checkCommand(session.player, next)) {
                        case UNKNOWN -> {
                            logClick(session, element, "player", next, "unknown");
                            brokenButton(session, env, "mygui.error.command_unknown", CommandText.firstToken(next));
                            return;
                        }
                        case DENIED -> {
                            denyClick(session, env, element, "player", next);
                            return;
                        }
                        case OK -> { }
                    }
                }
                if (action.permission != null && !action.permission.isBlank() && !platform.hasPermission(session.player, action.permission)) {
                    denyClick(session, env, element, "player", action.command);
                    return;
                }
            }
            commands = action.commands();
        } else {
            Optional<ActionWhitelist.Entry> entry = actions.get(action.ref);
            if (entry.isEmpty()) {
                brokenButton(session, env, "mygui.error.action_missing", String.valueOf(action.ref));
                return;
            }
            ActionWhitelist.Entry template = entry.get();
            if (template.permission() != null && !template.permission().isBlank() && !platform.hasPermission(session.player, template.permission())) {
                denyClick(session, env, element, template.asConsole() ? "console" : "player", template.command());
                return;
            }
            console = template.asConsole();
            commands = List.of(template.command());
            templateName = action.ref;
        }
        for (String command : commands) {
            String shown = templateName != null ? templateName : command;
            String expanded = ActionWhitelist.expand(command, platform.name(session.player));
            boolean found;
            try {
                found = console ? platform.runAsConsole(expanded) : platform.runAsPlayer(session.player, expanded);
            } catch (RuntimeException ex) {
                platform.logger().warning("Command failed for " + platform.name(session.player) + " on " + element.id + ": " + ex.getMessage());
                logClick(session, element, console ? "console" : "player", shown, "error");
                error(session.player, env, "mygui.error.command_failed");
                return;
            }
            if (!found) {
                logClick(session, element, console ? "console" : "player", shown, "unknown");
                brokenButton(session, env, "mygui.error.command_unknown", CommandText.firstToken(command));
                return;
            }
            logClick(session, element, console ? "console" : "player", shown, "ok");
        }
        session.lastRun.put(clickKey, now);
        if (action.feedback != null && !action.feedback.isBlank())
            toast(session.player, "mygui.action.feedback", ActionWhitelist.expand(action.feedback, platform.name(session.player)));
        if (Boolean.TRUE.equals(action.closeAfter)) closeGui(session.player);
    }

    private void denyClick(Session session, Envelope env, Element element, String mode, String shown) {
        logClick(session, element, mode, shown, "denied");
        error(session.player, env, "mygui.error.no_permission");
    }

    private void logClick(Session session, Element element, String mode, String shown, String result) {
        platform.logger().info(platform.name(session.player) + " clicked " + session.openGui + "/" + element.id
                + " [" + mode + "] " + shown + " -> " + result);
    }

    /** A button that cannot run. Only someone who can fix it reads which command or template is meant. */
    private void brokenButton(Session session, Envelope env, String key, String detail) {
        if (isCreator(session.player)) error(session.player, env, key, detail);
        else error(session.player, env, "mygui.error.button_broken");
    }

    private void onCustom(Session session, Envelope env) throws IOException {
        String guiId = env.str("gui");
        if (guiId == null || !guiId.equals(session.openGui)) return;
        if (!platform.hasPermission(session.player, Permissions.CUSTOMIZE)) {
            error(session.player, env, "mygui.error.no_permission");
            return;
        }
        Optional<GuiDefinition> gui = guis.get(guiId);
        Optional<Element> element = gui.flatMap(g -> g.find(env.str("element")));
        String path = env.str("path");
        String value = env.str("value");
        if (element.isEmpty() || path == null || element.get().playerEditable == null
                || !element.get().playerEditable.contains(path) || !Style.PLAYER_EDITABLE.contains(path)
                || (value != null && !Colors.isValid(value))) {
            error(session.player, env, "mygui.error.not_editable");
            return;
        }
        playerData.set(session.player, guiId, element.get().id, path, value);
        JsonObject body = new JsonObject();
        body.addProperty("gui", guiId);
        body.add("player", playerData.forGui(session.player, guiId));
        send(session.player, Envelope.reply(env, Protocol.GUI_CUSTOM_RESULT, body));
    }

    private void onTextureRequest(Session session, Envelope env) throws IOException {
        JsonArray hashes = env.arr("hashes");
        int n = 0;
        for (var hash : hashes) {
            if (n++ >= MAX_TEXTURE_REQUEST) break;
            if (!hash.isJsonPrimitive()) continue;
            String value = hash.getAsString();
            Optional<byte[]> png = textures.read(value);
            if (png.isEmpty()) continue;
            for (JsonObject chunk : Chunks.split(value, png.get())) send(session.player, Envelope.of(Protocol.TEXTURE_CHUNK, chunk));
        }
    }

    private void onView(Session session, Envelope env) {
        if (!canVersions(session.player)) {
            error(session.player, env, "mygui.error.no_permission");
            return;
        }
        CallResult result = view(session.player, env.str("gui"), env.integer("version", 0));
        if (result != null && !"mygui.error.no_mod".equals(result.key)) error(session.player, env, result.key, result.args);
    }

    private void onEditor(Session session, Envelope env) throws IOException {
        if (!editorAllowed(session.player, env.type())) {
            reject(session.player, env, "mygui.error.no_permission", List.of());
            return;
        }
        switch (env.type()) {
            case Protocol.EDITOR_LIST -> sendList(session, env);
            case Protocol.EDITOR_LOAD -> loadEditor(session, env);
            case Protocol.EDITOR_DELETE -> {
                String id = env.str("gui");
                if (!deleteGui(session.player, id)) {
                    reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
                    return;
                }
                saved(session, env, "delete", id, null);
            }
            case Protocol.EDITOR_CHUNK -> {
                try {
                    session.uploads.accept(env.str("upload"), env.integer("seq", -1), env.integer("total", -1), env.str("data"));
                } catch (ChunkAssembler.ChunkException e) {
                    reject(session.player, env, "mygui.error.upload_failed", List.of());
                }
            }
            case Protocol.EDITOR_COMMIT -> onCommit(session, env);
            case Protocol.EDITOR_ACCESS -> onAccess(session, env);
            case Protocol.EDITOR_VERSIONS -> sendHistory(session, env);
            case Protocol.EDITOR_RELEASE -> onRelease(session, env);
            case Protocol.EDITOR_VERSION_DELETE -> onDeleteVersions(session, env);
            case Protocol.EDITOR_SUGGEST -> onSuggest(session, env);
            case Protocol.EDITOR_RESOLVE -> onResolve(session, env);
            case Protocol.EDITOR_TEST -> onTest(session, env);
            default -> { }
        }
    }

    private void sendList(Session session, Envelope env) {
        JsonObject body = new JsonObject();
        rights(session.player, body);
        JsonArray list = new JsonArray();
        for (String id : guiIds()) list.add(guiSummary(session.player, id));
        body.add("guis", list);
        JsonArray info = new JsonArray();
        for (String name : actions.names()) {
            ActionWhitelist.Entry entry = actions.get(name).orElse(null);
            if (entry == null) continue;
            JsonObject row = new JsonObject();
            row.addProperty("name", name);
            row.addProperty("as", entry.asConsole() ? "console" : "player");
            if (entry.description() != null) row.addProperty("description", entry.description());
            info.add(row);
        }
        body.add("actionInfo", info);
        body.add("catalog", catalog());
        if (isCreator(session.player)) {
            JsonArray commands = new JsonArray();
            platform.runnableCommands(session.player).forEach(commands::add);
            body.add("commands", commands);
        }
        send(session.player, Envelope.reply(env, Protocol.EDITOR_LIST_RESULT, body));
    }

    /** What only the server knows about insertable values. Part of the list reply, so it is current whenever the editor opens. */
    private JsonObject catalog() {
        JsonObject sources = new JsonObject();
        for (String name : dataSources.names()) {
            JsonArray columns = new JsonArray();
            dataSources.get(name).ifPresent(source -> {
                try {
                    source.columns().stream().filter(Placeholders::isValidSyntax).forEach(columns::add);
                } catch (RuntimeException e) {
                    // A foreign source must not take the editor down
                    platform.logger().warning("Data source " + name + " failed to list its columns: " + e);
                }
            });
            sources.add(name, columns);
        }
        JsonArray papi = new JsonArray();
        platform.allowedPapi().forEach(papi::add);
        JsonObject catalog = new JsonObject();
        catalog.add("sources", sources);
        catalog.add("papi", papi);
        catalog.addProperty("papiEnabled", platform.isPapiAvailable());
        return catalog;
    }

    private JsonObject guiSummary(UUID viewer, String id) {
        JsonObject row = new JsonObject();
        row.addProperty("id", id);
        GuiDefinition latest = versions.latest(id).orElse(guis.get(id).orElse(null));
        row.addProperty("title", latest == null || latest.title == null ? "" : latest.title);
        GuiAccess access = meta.access(id);
        JsonObject accessJson = new JsonObject();
        accessJson.addProperty("mode", access.mode().wire());
        if (access.permission() != null) accessJson.addProperty("permission", access.permission());
        row.add("access", accessJson);
        VersionStore.VersionMeta metaRow = versions.meta(id, versions.latestNumber(id));
        int commands = metaRow != null ? metaRow.commandCount : countCommands(latest, false);
        int console = metaRow != null ? metaRow.consoleCount : countCommands(latest, true);
        row.addProperty("commandCount", commands);
        row.addProperty("consoleCount", console);
        row.addProperty("updatedBy", metaRow == null || metaRow.byName == null ? "" : metaRow.byName);
        row.addProperty("latest", versions.latestNumber(id));
        Integer released = versions.releasedNumber(id);
        if (released != null) row.addProperty("released", released);
        row.addProperty("versionCount", versions.versionCount(id));
        row.add("warnings", warnings(viewer, latest));
        return row;
    }

    private JsonArray warnings(UUID viewer, GuiDefinition gui) {
        JsonArray out = new JsonArray();
        if (gui == null || gui.elements == null) return out;
        for (Element element : gui.elements) {
            if (element == null || element.action == null || element.action.type == null) continue;
            Action action = element.action;
            if (action.type == ActionType.OPEN_GUI && action.ref != null) {
                if (!exists(action.ref)) warn(out, element.id, "mygui.validation.gui_missing", action.ref);
                else if (meta.access(action.ref).mode() == GuiAccess.Mode.ADMIN) warn(out, element.id, "mygui.validation.admin_gui", action.ref);
            } else if (action.type.isRun() && action.command != null && !action.command.isBlank()) {
                for (String next : action.commands()) {
                    if (platform.checkCommand(viewer, next) == CommandAccess.UNKNOWN)
                        warn(out, element.id, "mygui.validation.command_unknown", CommandText.firstToken(next));
                }
                if (action.type == ActionType.RUN_CONSOLE && (action.permission == null || action.permission.isBlank()))
                    warn(out, element.id, "mygui.validation.permission_required");
            }
        }
        return out;
    }

    private static void warn(JsonArray out, String element, String key, Object... args) {
        JsonObject row = new JsonObject();
        if (element != null) row.addProperty("element", element);
        row.addProperty("key", key);
        row.add("args", toArray(args));
        out.add(row);
    }

    private void loadEditor(Session session, Envelope env) {
        String id = env.str("gui");
        int requested = env.integer("version", 0);
        Optional<GuiDefinition> gui = requested > 0 ? versions.get(id, requested) : versions.latest(id);
        int version = requested > 0 ? requested : versions.latestNumber(id);
        if (gui.isEmpty() && requested <= 0) {
            gui = guis.get(id);
            version = 0;
        }
        if (gui.isEmpty()) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
            return;
        }
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(gui.get()));
        body.addProperty("version", version);
        body.addProperty("latest", versions.latestNumber(id));
        Integer released = versions.releasedNumber(id);
        body.addProperty("released", released == null ? 0 : released);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_LOAD_RESULT, body));
    }

    private void onCommit(Session session, Envelope env) throws IOException {
        String upload = env.str("upload");
        byte[] data = upload == null ? null : session.uploads.complete(upload);
        if (data == null) {
            if (upload != null) session.uploads.cancel(upload);
            reject(session.player, env, "mygui.error.upload_failed", List.of());
            return;
        }
        if (!Chunks.sha256(data).equals(env.str("sha256"))) {
            reject(session.player, env, "mygui.error.upload_failed", List.of());
            return;
        }
        String kind = env.str("kind");
        if (Protocol.KIND_TEXTURE.equals(kind)) {
            storeTexture(session, env, data);
        } else if (Protocol.KIND_GUI.equals(kind)) {
            storeGui(session, env, data);
        } else {
            reject(session.player, env, "mygui.error.upload_failed", List.of());
        }
    }

    private void storeTexture(Session session, Envelope env, byte[] data) throws IOException {
        try {
            String hash = textures.store(data);
            JsonObject body = new JsonObject();
            body.addProperty("kind", Protocol.KIND_TEXTURE);
            body.addProperty("hash", hash);
            send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
        } catch (TextureStore.RejectedException e) {
            reject(session.player, env, e.key, List.of(), e.args);
        }
    }

    private void storeGui(Session session, Envelope env, byte[] data) throws IOException {
        if (data.length > Limits.MAX_GUI_JSON_BYTES) {
            reject(session.player, env, "mygui.error.upload_too_large", List.of(), Limits.MAX_GUI_JSON_BYTES / 1024);
            return;
        }
        GuiDefinition gui;
        try {
            gui = GuiCodec.fromJson(new String(data, StandardCharsets.UTF_8));
        } catch (GuiCodec.CodecException e) {
            reject(session.player, env, e.key, List.of(), e.detail);
            return;
        }
        normalize(gui);
        if (!Ids.isValid(gui.id)) {
            reject(session.player, env, "mygui.error.validation_failed", List.of(new ValidationIssue(null, "mygui.validation.gui_id")), 1);
            return;
        }
        boolean isNew = !exists(gui.id);
        if (isNew && guiIds().size() >= Limits.MAX_GUIS) {
            reject(session.player, env, "mygui.error.too_many_guis", List.of(), Limits.MAX_GUIS);
            return;
        }
        String message = env.str("message");
        if (message != null) {
            message = message.strip();
            if (message.length() > Limits.MAX_VERSION_MESSAGE || CommandText.hasControl(message)) {
                reject(session.player, env, "mygui.validation.version_message", List.of(), Limits.MAX_VERSION_MESSAGE);
                return;
            }
            if (message.isEmpty()) message = null;
        }
        boolean release = env.bool("release");
        int latest = versions.latestNumber(gui.id);
        VersionStore.VersionMeta latestMeta = versions.meta(gui.id, latest);
        String hash = Chunks.sha256(GuiCodec.toJson(gui));
        boolean same = latestMeta != null && hash.equals(latestMeta.sha256);
        if (!same && latest > 0 && !env.bool("force") && env.integer("baseVersion", -1) != latest) {
            String who = latestMeta == null || latestMeta.byName == null || latestMeta.byName.isBlank() ? "?" : latestMeta.byName;
            reject(session.player, env, "mygui.error.gui_changed", List.of(), who, latest);
            return;
        }
        List<ValidationIssue> issues = validate(gui);
        if (!issues.isEmpty()) {
            reject(session.player, env, "mygui.error.validation_failed", issues, issues.size());
            return;
        }
        Set<String> known = versions.knownTuples(gui.id);
        if (!versions.has(gui.id)) guis.get(gui.id).ifPresent(stored -> collectTuples(known, stored));
        List<ValidationIssue> rights = checkRights(session.player, gui, known);
        if (release) rights.addAll(checkRights(session.player, gui, versions.releasedTuples(gui.id)));
        if (!rights.isEmpty()) {
            reject(session.player, env, "mygui.error.validation_failed", rights, rights.size());
            return;
        }
        GuiDefinition before = versions.latest(gui.id).orElse(guis.get(gui.id).orElse(null));
        VersionStore.Outcome outcome = versions.save(gui, message, session.player.toString(), platform.name(session.player), release, before, guis::save);
        if (outcome.status() == VersionStore.Status.TOO_MANY) {
            reject(session.player, env, "mygui.error.too_many_versions", List.of(), Limits.MAX_VERSIONS_PER_GUI);
            return;
        }
        if (outcome.status() == VersionStore.Status.UNCHANGED) {
            JsonObject body = savedBody(Protocol.KIND_GUI, gui.id, outcome.version(), outcome.published(), false);
            body.addProperty("unchanged", true);
            send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
            return;
        }
        logCommandDiff(session.player, gui.id, before, gui);
        platform.logger().info(platform.name(session.player) + (isNew ? " created " : " saved ") + gui.id + " version " + outcome.version()
                + (outcome.published() ? " (released)" : " (draft)"));
        if (outcome.published()) refreshOpen(gui.id);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, savedBody(Protocol.KIND_GUI, gui.id, outcome.version(), outcome.published(), isNew)));
    }

    private void onAccess(Session session, Envelope env) throws IOException {
        CallResult result = setAccess(session.player, env.str("gui"), env.str("mode"), env.str("permission"));
        if (result != null) {
            reject(session.player, env, result.key, result.issues, result.args);
            return;
        }
        saved(session, env, Protocol.KIND_ACCESS, env.str("gui"), null);
    }

    private void sendHistory(Session session, Envelope env) {
        String id = env.str("gui");
        if (!versions.has(id)) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("gui", id);
        body.addProperty("latest", versions.latestNumber(id));
        Integer released = versions.releasedNumber(id);
        if (released != null) body.addProperty("released", released);
        JsonArray rows = new JsonArray();
        for (VersionStore.VersionMeta metaRow : versions.history(id)) {
            JsonObject row = new JsonObject();
            row.addProperty("v", metaRow.v);
            if (metaRow.message != null) row.addProperty("message", metaRow.message);
            if (metaRow.byName != null) row.addProperty("byName", metaRow.byName);
            if (metaRow.at != null) row.addProperty("at", metaRow.at);
            if (metaRow.title != null) row.addProperty("title", metaRow.title);
            JsonObject changes = new JsonObject();
            changes.addProperty("added", metaRow.added);
            changes.addProperty("removed", metaRow.removed);
            changes.addProperty("changed", metaRow.changed);
            changes.addProperty("commands", metaRow.commands);
            row.add("changes", changes);
            row.addProperty("commandCount", metaRow.commandCount);
            row.addProperty("consoleCount", metaRow.consoleCount);
            row.addProperty("released", released != null && released == metaRow.v);
            rows.add(row);
        }
        body.add("versions", rows);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_VERSIONS_RESULT, body));
    }

    private void onRelease(Session session, Envelope env) throws IOException {
        String id = env.str("gui");
        CallResult result = release(session.player, false, id, env.integer("version", -1));
        if (result != null) {
            reject(session.player, env, result.key, result.issues, result.args);
            return;
        }
        JsonObject body = savedBody(Protocol.KIND_RELEASE, id, env.integer("version", -1), true, false);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
    }

    private void onDeleteVersions(Session session, Envelope env) throws IOException {
        String id = env.str("gui");
        List<Integer> which = new ArrayList<>();
        for (var value : env.arr("versions")) {
            if (value.isJsonPrimitive()) {
                try {
                    which.add(value.getAsInt());
                } catch (RuntimeException ignored) {
                    reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
                    return;
                }
            }
        }
        CallResult result = deleteVersions(session.player, id, which, env.bool("old"));
        if (result != null) {
            reject(session.player, env, result.key, result.issues, result.args);
            return;
        }
        saved(session, env, Protocol.KIND_VERSION_DELETE, id, null);
    }

    /** Values for the creator asking, resolved as for a player in a GUI. No draft is uploaded, and PlaceholderAPI's allow list still holds. */
    private void onResolve(Session session, Envelope env) {
        if (!session.suggests.tryAcquire()) return;
        JsonObject values = new JsonObject();
        int n = 0;
        for (var raw : env.arr("keys")) {
            if (n++ >= Limits.MAX_RESOLVE_KEYS) break;
            if (!raw.isJsonPrimitive()) continue;
            String key = raw.getAsString();
            if (!Placeholders.isValidSyntax(key)) continue;
            String value = PlayerView.resolveScalar(session.player, key, platform);
            if (value == null) continue;
            String clean = Placeholders.clean(value);
            values.addProperty(key, clean.length() > Limits.MAX_TEXT_LENGTH ? clean.substring(0, Limits.MAX_TEXT_LENGTH) : clean);
        }
        JsonObject body = new JsonObject();
        body.add("values", values);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_RESOLVE_RESULT, body));
    }

    private void onSuggest(Session session, Envelope env) {
        if (!session.suggests.tryAcquire()) return;
        String partial = env.str("partial");
        if (partial == null) partial = "";
        partial = CommandText.normalize(partial);
        if (partial.length() > Limits.MAX_COMMAND_LENGTH) partial = partial.substring(0, Limits.MAX_COMMAND_LENGTH);
        JsonArray list = new JsonArray();
        int n = 0;
        for (String suggestion : platform.suggestCommand(session.player, partial)) {
            if (suggestion == null || suggestion.isBlank() || suggestion.length() > Limits.MAX_COMMAND_LENGTH || CommandText.hasControl(suggestion))
                continue;
            list.add(suggestion);
            if (++n >= MAX_SUGGESTIONS) break;
        }
        JsonObject body = new JsonObject();
        body.add("suggestions", list);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_SUGGEST_RESULT, body));
    }

    private void onTest(Session session, Envelope env) {
        String command = CommandText.normalize(env.str("command"));
        String mode = env.str("mode");
        boolean console = "console".equalsIgnoreCase(mode);
        if (!console && !"player".equalsIgnoreCase(mode)) {
            reject(session.player, env, "mygui.validation.command", List.of(), Limits.MAX_COMMAND_LENGTH);
            return;
        }
        String problem = CommandText.validate(command);
        if (problem != null) {
            reject(session.player, env, problem, List.of(), Limits.MAX_COMMAND_LENGTH);
            return;
        }
        switch (platform.checkCommand(session.player, command)) {
            case UNKNOWN -> {
                reject(session.player, env, "mygui.validation.command_unknown", List.of(), CommandText.firstToken(command));
                return;
            }
            case DENIED -> {
                reject(session.player, env, "mygui.validation.command_no_permission", List.of(), CommandText.firstToken(command));
                return;
            }
            case OK -> { }
        }
        if (console && !platform.hasPermission(session.player, Permissions.COMMAND_CONSOLE)) {
            reject(session.player, env, "mygui.validation.console_no_permission", List.of());
            return;
        }
        String expanded = ActionWhitelist.expand(command, platform.name(session.player));
        platform.logger().info(platform.name(session.player) + " tested [" + (console ? "console" : "player") + "] " + command);
        boolean found;
        try {
            found = console ? platform.runAsConsole(expanded) : platform.runAsPlayer(session.player, expanded);
        } catch (RuntimeException ex) {
            platform.logger().warning("Test command failed: " + ex.getMessage());
            reject(session.player, env, "mygui.error.command_failed", List.of());
            return;
        }
        if (!found) {
            reject(session.player, env, "mygui.error.command_unknown", List.of(), CommandText.firstToken(command));
            return;
        }
        saved(session, env, Protocol.KIND_TEST, null, null);
    }

    private boolean editorAllowed(UUID player, String type) {
        return switch (type) {
            case Protocol.EDITOR_LIST -> isCreator(player) || isManage(player);
            case Protocol.EDITOR_LOAD, Protocol.EDITOR_CHUNK, Protocol.EDITOR_COMMIT,
                 Protocol.EDITOR_SUGGEST, Protocol.EDITOR_TEST, Protocol.EDITOR_RESOLVE, Protocol.EDITOR_RELEASE -> isCreator(player);
            case Protocol.EDITOR_DELETE, Protocol.EDITOR_VERSION_DELETE -> isCreator(player) || isManage(player);
            case Protocol.EDITOR_ACCESS -> isManage(player);
            case Protocol.EDITOR_VERSIONS -> canVersions(player);
            default -> false;
        };
    }

    private void normalize(GuiDefinition gui) {
        if (gui.elements == null) return;
        for (Element element : gui.elements) {
            if (element == null) continue;
            // Row fields exist only in generated player views, never in a stored GUI
            element.rowIndex = null;
            element.rowTemplate = null;
            if (element.action == null) continue;
            Action action = element.action;
            action.inputs = null;
            if (action.command != null) {
                action.command = CommandText.normalize(action.command);
                if (action.command.isBlank()) action.command = null;
            }
            if (action.more != null) {
                List<String> chain = new ArrayList<>();
                for (String next : action.more) {
                    String clean = CommandText.normalize(next);
                    if (clean != null && !clean.isBlank()) chain.add(clean);
                }
                action.more = chain.isEmpty() ? null : chain;
            }
            if (action.ref != null && action.ref.isBlank()) action.ref = null;
            action.permission = CommandText.permission(action.permission);
            String denied = CommandText.whenDenied(action.whenDenied);
            action.whenDenied = CommandText.whenDeniedOk(action.whenDenied) ? denied : action.whenDenied;
            if (action.confirm != null && action.confirm.isBlank()) action.confirm = null;
            if (action.feedback != null && action.feedback.isBlank()) action.feedback = null;
            if (action.type != null && action.type.isRun() && action.ref != null && action.command == null)
                actions.get(action.ref).ifPresent(entry -> action.type = entry.asConsole() ? ActionType.RUN_CONSOLE : ActionType.RUN_PLAYER);
        }
    }

    private List<ValidationIssue> validate(GuiDefinition gui) {
        String self = gui.id;
        List<ValidationIssue> issues = new ArrayList<>(GuiValidator.validate(gui, actions::has, id -> exists(id) || id.equals(self),
                platform::isPapiAvailable, platform::isPapiAllowed, dataSources::has));
        Set<String> missing = new HashSet<>();
        if (gui.background != null && gui.background.texture != null && !textures.has(gui.background.texture)) missing.add(null);
        if (gui.elements != null) {
            for (Element element : gui.elements)
                if (element != null && element.style != null && element.style.icon != null && !textures.has(element.style.icon))
                    missing.add(element.id);
        }
        for (String id : missing) {
            if (missing.contains(id)) issues.add(new ValidationIssue(id, "mygui.validation.texture_missing"));
        }
        return issues;
    }

    private List<ValidationIssue> checkRights(UUID creator, GuiDefinition gui, Set<String> known) {
        List<ValidationIssue> out = new ArrayList<>();
        if (gui.elements == null) return out;
        for (Element element : gui.elements) {
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple == null || known.contains(tuple)) continue;
            Action action = element.action;
            if (action.command == null || action.command.isBlank()) continue;
            for (String next : action.commands()) {
                String token = CommandText.firstToken(next);
                switch (platform.checkCommand(creator, next)) {
                    case UNKNOWN -> out.add(new ValidationIssue(element.id, "mygui.validation.command_unknown", token));
                    case DENIED -> out.add(new ValidationIssue(element.id, "mygui.validation.command_no_permission", token));
                    case OK -> { }
                }
            }
            if (action.type == ActionType.RUN_CONSOLE && !platform.hasPermission(creator, Permissions.COMMAND_CONSOLE))
                out.add(new ValidationIssue(element.id, "mygui.validation.console_no_permission"));
        }
        return out;
    }

    private void logCommandDiff(UUID actor, String guiId, GuiDefinition before, GuiDefinition after) {
        Map<String, String> older = tuplesByElement(before);
        Map<String, String> newer = tuplesByElement(after);
        Set<String> oldSet = new HashSet<>(older.values());
        Set<String> newSet = new HashSet<>(newer.values());
        for (var entry : newer.entrySet()) {
            if (!oldSet.contains(entry.getValue()))
                platform.logger().info(name(actor) + " added command on " + guiId + "/" + entry.getKey() + ": " + entry.getValue().replace('\0', ' '));
        }
        for (var entry : older.entrySet()) {
            if (!newSet.contains(entry.getValue()))
                platform.logger().info(name(actor) + " removed command from " + guiId + "/" + entry.getKey() + ": " + entry.getValue().replace('\0', ' '));
        }
    }

    private static Map<String, String> tuplesByElement(GuiDefinition gui) {
        Map<String, String> out = new LinkedHashMap<>();
        if (gui == null || gui.elements == null) return out;
        for (Element element : gui.elements) {
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple != null && element.id != null) out.put(element.id, tuple);
        }
        return out;
    }

    private static void collectTuples(Set<String> into, GuiDefinition gui) {
        if (gui == null || gui.elements == null) return;
        for (Element element : gui.elements) {
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple != null) into.add(tuple);
        }
    }

    private boolean allowedToRun(UUID player, Action action) {
        if (action == null || action.type == null || !action.type.isRun()) return true;
        if (action.command != null && !action.command.isBlank()) {
            if (action.type == ActionType.RUN_CONSOLE)
                return action.permission != null && !action.permission.isBlank() && platform.hasPermission(player, action.permission);
            for (String next : action.commands()) if (platform.checkCommand(player, next) != CommandAccess.OK) return false;
            return action.permission == null || action.permission.isBlank() || platform.hasPermission(player, action.permission);
        }
        Optional<ActionWhitelist.Entry> entry = actions.get(action.ref);
        if (entry.isEmpty()) return false;
        String permission = entry.get().permission();
        return permission == null || permission.isBlank() || platform.hasPermission(player, permission);
    }

    private boolean blocked(UUID player, Element element) {
        Action action = element.action;
        if (action == null || action.type == null) return false;
        return switch (action.type) {
            case CLOSE, OPEN_URL -> false;
            case OPEN_GUI -> action.ref != null && !mayOpen(player, action.ref);
            case RUN_PLAYER, RUN_CONSOLE -> !allowedToRun(player, action);
        };
    }

    /** The copy players receive. Drafts are invisible: only a released file, or a GUI stored without history, qualifies. */
    private GuiDefinition liveGui(String guiId) {
        if (guiId == null) return null;
        if (versions.has(guiId)) {
            if (versions.releasedNumber(guiId) == null) return null;
            return guis.get(guiId).orElse(null);
        }
        return guis.get(guiId).orElse(null);
    }

    private void sendOpen(Session session, GuiDefinition full, boolean assign, boolean byServer, boolean preview, int version) {
        Map<String, List<Map<String, String>>> listData = new HashMap<>();
        GuiDefinition view = preview
                ? PreviewView.sample(full)
                : PlayerView.of(full, session.player, element -> blocked(session.player, element), platform, dataSources, listData);
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(view));
        body.add("player", playerData.forGui(session.player, full.id));
        body.addProperty("customize", !preview && platform.hasPermission(session.player, Permissions.CUSTOMIZE));
        if (preview) {
            body.addProperty("preview", true);
            body.addProperty("version", version);
        }
        if (assign) {
            session.openGui = full.id;
            session.openedByServer = byServer;
            session.currentView = view;
            session.lastListData.clear();
            session.lastListData.putAll(listData);
            session.lastSent = signatures(view);
            session.lastSentTitle = view.title;
            if (full.refresh != null && full.refresh >= Limits.MIN_REFRESH_SECONDS) {
                session.refreshInterval = full.refresh;
                session.nextRefreshTime = now() + (full.refresh * 1000L);
            } else {
                session.refreshInterval = 0;
                session.nextRefreshTime = 0;
            }
        }
        send(session.player, Envelope.of(Protocol.GUI_OPEN, body));
    }

    /**
     * Periodic tick (called every second by the platform bridge).
     * Evaluates open GUIs with active refresh intervals and sends diffs.
     */
    public void tick() {
        long currentNow = now();
        for (Session session : sessions.values()) {
            if (session.openGui == null || session.refreshInterval <= 0 || currentNow < session.nextRefreshTime) continue;
            session.nextRefreshTime = currentNow + (session.refreshInterval * 1000L);
            // One broken GUI or data source must not stop the refresh for every other player
            try {
                refreshSession(session);
            } catch (RuntimeException e) {
                platform.logger().warning("Live refresh failed for " + session.openGui + ": " + e);
            }
        }
    }

    /** Sends only what changed since the last packet: element texts, tooltips, disabled state, title, or the element list. */
    private void refreshSession(Session session) {
        GuiDefinition live = liveGui(session.openGui);
        if (live == null) return;

        Map<String, List<Map<String, String>>> newListData = new HashMap<>();
        GuiDefinition newView = PlayerView.of(live, session.player, element -> blocked(session.player, element), platform, dataSources, newListData);

        JsonObject values = new JsonObject();
        for (Element e : newView.elements) {
            String signature = signature(e);
            if (signature.equals(session.lastSent.get(e.id))) continue;
            JsonObject elObj = new JsonObject();
            elObj.addProperty("text", e.text != null ? e.text : "");
            if (e.tooltip != null) elObj.addProperty("tooltip", e.tooltip);
            elObj.addProperty("disabled", Boolean.TRUE.equals(e.disabled));
            values.add(e.id, elObj);
        }

        String title = newView.title != null ? newView.title : "";
        boolean titleChanged = !title.equals(session.lastSentTitle);
        boolean structureChanged = session.currentView == null || !sameIds(session.currentView, newView);

        session.lastSent = signatures(newView);
        session.lastSentTitle = title;
        session.currentView = newView;
        session.lastListData.clear();
        session.lastListData.putAll(newListData);

        if (values.size() == 0 && !titleChanged && !structureChanged) return;
        JsonObject body = new JsonObject();
        body.addProperty("gui", session.openGui);
        body.add("values", values);
        if (titleChanged) body.addProperty("title", title);
        if (structureChanged) body.add("elements", GuiCodec.GSON.toJsonTree(newView.elements));
        send(session.player, Envelope.of(Protocol.GUI_UPDATE, body));
    }

    private static boolean sameIds(GuiDefinition a, GuiDefinition b) {
        if (a.elements.size() != b.elements.size()) return false;
        for (int i = 0; i < a.elements.size(); i++) {
            if (!a.elements.get(i).id.equals(b.elements.get(i).id)) return false;
        }
        return true;
    }

    /** What the player last got for each element. A change in any part of it is sent again. */
    private static Map<String, String> signatures(GuiDefinition view) {
        Map<String, String> out = new HashMap<>();
        for (Element e : view.elements) out.put(e.id, signature(e));
        return out;
    }

    private static String signature(Element e) {
        return (e.text == null ? "" : e.text) + '\0' + (e.tooltip == null ? "" : e.tooltip) + '\0' + Boolean.TRUE.equals(e.disabled);
    }

    private void refreshOpen(String guiId) {
        for (Session session : sessions.values()) {
            if (!guiId.equals(session.openGui)) continue;
            GuiDefinition live = liveGui(guiId);
            if (live == null || (!session.openedByServer && !mayOpen(session.player, guiId))) {
                closeGui(session.player);
            } else {
                sendOpen(session, live, true, session.openedByServer, false, 0);
            }
        }
    }

    private boolean exists(String id) {
        return versions.has(id) || guis.has(id);
    }

    private static int countCommands(GuiDefinition gui, boolean consoleOnly) {
        int n = 0;
        if (gui == null || gui.elements == null) return 0;
        for (Element element : gui.elements) {
            if (GuiDiff.tuple(gui, element) == null) continue;
            if (!consoleOnly || element.action.type == ActionType.RUN_CONSOLE) n++;
        }
        return n;
    }

    public boolean isCreator(UUID player) {
        return platform.hasPermission(player, Permissions.CREATOR);
    }

    public boolean isManage(UUID player) {
        return platform.hasPermission(player, Permissions.MANAGE);
    }

    public boolean canConsole(UUID player) {
        return platform.hasPermission(player, Permissions.COMMAND_CONSOLE);
    }

    public boolean canVersions(UUID player) {
        return platform.hasPermission(player, Permissions.VERSIONS);
    }

    /** Single place that decides who may open a GUI. */
    public boolean mayOpen(UUID player, String guiId) {
        if (platform.hasPermission(player, Permissions.ADMIN)) return true;
        return switch (meta.access(guiId).mode()) {
            case ADMIN -> false;
            case PERMISSION -> {
                String permission = meta.access(guiId).permission();
                yield permission != null && platform.hasPermission(player, permission);
            }
            case ALL -> platform.hasPermission(player, Permissions.USE_ALL) || platform.hasPermission(player, Permissions.use(guiId));
        };
    }

    private void rights(UUID player, JsonObject body) {
        body.addProperty("creator", isCreator(player));
        body.addProperty("manage", isManage(player));
        body.addProperty("console", canConsole(player));
        body.addProperty("versions", canVersions(player));
    }

    private String name(UUID player) {
        return player == null ? "console" : platform.name(player);
    }

    private void send(UUID player, Envelope env) {
        platform.send(player, EnvelopeCodec.encode(env));
    }

    private void error(UUID player, Envelope request, String key, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        send(player, Envelope.reply(request, Protocol.ERROR, body));
    }

    private void toast(UUID player, String key, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        send(player, Envelope.of(Protocol.TOAST, body));
    }

    private void reject(UUID player, Envelope request, String key, List<ValidationIssue> issues, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        JsonArray list = new JsonArray();
        if (issues != null) {
            for (ValidationIssue issue : issues) {
                JsonObject row = new JsonObject();
                if (issue.elementId() != null) row.addProperty("element", issue.elementId());
                row.addProperty("key", issue.key());
                row.add("args", toArray(issue.args()));
                list.add(row);
            }
        }
        body.add("issues", list);
        send(player, Envelope.reply(request, Protocol.EDITOR_REJECTED, body));
    }

    private void saved(Session session, Envelope env, String kind, String gui, JsonObject extra) {
        JsonObject body = extra == null ? new JsonObject() : extra;
        body.addProperty("kind", kind);
        if (gui != null) body.addProperty("gui", gui);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, body));
    }

    private JsonObject savedBody(String kind, String gui, int version, boolean released, boolean created) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind);
        body.addProperty("gui", gui);
        body.addProperty("version", version);
        body.addProperty("released", released);
        body.addProperty("created", created);
        Integer live = versions.releasedNumber(gui);
        body.addProperty("releasedVersion", live == null ? 0 : live);
        body.addProperty("latest", versions.latestNumber(gui));
        return body;
    }

    private static JsonArray toArray(Object... args) {
        JsonArray array = new JsonArray();
        if (args != null) for (Object arg : args) array.add(new JsonPrimitive(String.valueOf(arg)));
        return array;
    }
}
