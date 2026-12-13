package io.zfzfg.mygui.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.api.ValueInfo;
import io.zfzfg.mygui.api.ClickContext;
import io.zfzfg.mygui.api.ClickResult;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.InstallResult;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.common.Colors;
import io.zfzfg.mygui.common.CommandText;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.GuiBundleCheck;
import io.zfzfg.mygui.common.GuiDiff;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.InputRules;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.ListExpander;
import io.zfzfg.mygui.common.Placeholders;
import io.zfzfg.mygui.common.PreviewView;
import io.zfzfg.mygui.common.ProvidedGuiMerge;
import io.zfzfg.mygui.common.SkinOverride;
import io.zfzfg.mygui.common.Skins;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.EditPolicy;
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
import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import io.zfzfg.mygui.server.storage.GroupStore;
import io.zfzfg.mygui.server.storage.GuiAccess;
import io.zfzfg.mygui.server.storage.ItemBindingStore;
import io.zfzfg.mygui.server.storage.KeyBindingStore;
import io.zfzfg.mygui.server.storage.ServerIdentity;
import io.zfzfg.mygui.server.storage.GuiMetaStore;
import io.zfzfg.mygui.server.storage.GuiStore;
import io.zfzfg.mygui.server.storage.LookStore;
import io.zfzfg.mygui.server.storage.PlayerDataStore;
import io.zfzfg.mygui.server.storage.ProviderStore;
import io.zfzfg.mygui.server.storage.TextureStore;
import io.zfzfg.mygui.server.storage.VersionStore;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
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
    private final LookStore looks;
    private final ItemBindingStore items;
    private final KeyBindingStore menuKeys;
    private final ServerIdentity identity;
    private final MenuKeyRequests menuKeyRequests;
    private String serverName = "";
    private volatile boolean playerBinds;
    private final GroupStore groups;
    private final ProviderStore providers;
    private volatile Set<String> skipInstall = Set.of();
    private final Path devDir;
    private static final long ASYNC_TIMEOUT_MS = 30_000;
    private final ActionWhitelist actions = new ActionWhitelist();
    /** Player names allowed in {row.name}: the only row value that may reach a command. */
    private static final String PLAYER_NAME = "[a-zA-Z0-9_]{1,16}";
    // serializeNulls: a copied template action keeps its null call args, so callClick can refuse them.
    private static final Gson ACTION_COPY = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().serializeNulls().create();
    private final DataSourceRegistry dataSources = new DataSourceRegistry();
    private final ExtensionRegistry extensions;
    private final MyGuiApi api;
    private final LookRequests lookRequests;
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
        this.looks = new LookStore(dataDir.resolve("look"), platform.logger());
        this.items = new ItemBindingStore(dataDir.resolve("items"), platform.logger());
        this.menuKeys = new KeyBindingStore(dataDir.resolve("keys"), platform.logger());
        this.identity = new ServerIdentity(dataDir.resolve("server.json"), platform.logger());
        this.menuKeyRequests = new MenuKeyRequests(this);
        this.groups = new GroupStore(dataDir.resolve("groups.json"), platform.logger());
        this.providers = new ProviderStore(dataDir.resolve("providers"), platform.logger());
        this.devDir = dataDir.resolve("dev");
        this.extensions = new ExtensionRegistry(dataSources, platform.logger(), this::markAllOpen);
        this.api = new ServerApi(this, platform, extensions);

        BuiltinDataSources.register(dataSources, platform);
        this.lookRequests = new LookRequests(this, platform, looks, groups);
    }

    /** What other plugins talk to. */
    public MyGuiApi api() {
        return api;
    }

    public ExtensionRegistry extensions() {
        return extensions;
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

    long now() {
        return clock.get().getAsLong();
    }

    /** Reloads GUIs, access files, item bindings, version history and the template list. */
    public List<String> reload(Map<String, ActionWhitelist.Entry> whitelist) throws IOException {
        List<String> problems = new ArrayList<>();
        load(problems, "guis", guis::loadAll);
        load(problems, "meta", meta::loadAll);
        load(problems, "look", looks::loadAll);
        load(problems, "items", items::loadAll);
        load(problems, "server.json", identity::load);
        load(problems, "keys", menuKeys::loadAll);
        load(problems, "groups", groups::loadAll);
        load(problems, "providers", providers::loadAll);
        load(problems, "versions", () -> versions.loadAndAdopt(guis));
        actions.replace(whitelist).forEach(name -> problems.add("actions: " + name));
        for (String warning : actions.consolePermissionWarnings()) {
            problems.add(warning);
            platform.logger().warning("Console template without a permission (" + warning + "). Set permission: " + Permissions.PUBLIC + " to allow every player.");
        }
        broadcastMenuKeys();
        return problems;
    }

    @FunctionalInterface
    private interface StoreLoad {
        List<String> run() throws IOException;
    }

    /**
     * One unreadable store must not stop the rest of a reload. The failed store keeps its
     * last-known memory, the other stores still load, and the whitelist and menu-key
     * broadcast after them still run. The problem names the store, so an admin can find
     * the directory a file replaced. A runtime failure counts too: version adoption, for
     * example, only catches {@code IOException} per GUI.
     */
    private void load(List<String> problems, String store, StoreLoad load) {
        try {
            problems.addAll(load.run());
        } catch (IOException | RuntimeException e) {
            problems.add(store);
            platform.logger().warning("Could not load " + store + " on reload, keeping the last-known state: " + e.getMessage());
        }
    }

    /** Shown on the keys screen. Empty means the client says "This server". At most {@link io.zfzfg.mygui.common.Limits#MAX_SERVER_NAME} characters. */
    public void setServerName(String name) {
        if (name == null) {
            serverName = "";
            return;
        }
        String cleaned = name.replaceAll("\\p{Cntrl}", "").trim();
        if (cleaned.length() > Limits.MAX_SERVER_NAME) cleaned = Placeholders.clip(cleaned, Limits.MAX_SERVER_NAME).trim();
        serverName = cleaned;
    }

    /**
     * {@code keys.allow-player-binds}: players may give their own key to a released GUI they can open.
     * Off by default, because the operator chooses which menus have keys. Players learn it with the next {@code keys.sync}.
     */
    public void setPlayerBinds(boolean allowed) {
        playerBinds = allowed;
    }

    boolean playerBinds() {
        return playerBinds;
    }

    public void onJoin(UUID player) {
        sessions.put(player, new Session(player, this::now));
    }

    public void onQuit(UUID player) {
        sessions.remove(player);
        playerData.unload(player);
    }

    public ProviderStore providers() {
        return providers;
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

    TextureStore textures() {
        return textures;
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

    /**
     * One page of {@code /mygui list}. The set is every GUI {@link #guiIds()} returns, in that order,
     * with the title {@link #describe} shows. {@code args} are the tokens after {@code list}.
     */
    public GuiList.Page listPage(List<String> args) {
        List<GuiList.Row> rows = new ArrayList<>();
        for (String id : guiIds()) {
            GuiInfo info = describe(id, null);
            rows.add(new GuiList.Row(id, info == null || info.title() == null ? "" : info.title()));
        }
        return GuiList.page(rows, args);
    }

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
        return openGui(player, guiId, checkPermission, Map.of());
    }

    /** Internal open result. {@code TOO_LARGE} means the error packet is already on its way, so packet callers send no second one. */
    enum OpenOutcome { OK, TOO_LARGE, NO_MOD, NOT_FOUND, NOT_RELEASED, NO_PERMISSION }

    /** @param params already checked by {@link #checkedParams}. Stay on the server, see {@code Session.params}. */
    OpenResult openGui(UUID player, String guiId, boolean checkPermission, Map<String, String> params) {
        // The public API has no result for a packet the client would refuse; the error packet already told the player.
        return switch (attemptOpen(player, guiId, checkPermission, params)) {
            case OK -> OpenResult.OK;
            case NO_MOD -> OpenResult.NO_MOD;
            case NOT_FOUND, TOO_LARGE -> OpenResult.NOT_FOUND;
            case NOT_RELEASED -> OpenResult.NOT_RELEASED;
            case NO_PERMISSION -> OpenResult.NO_PERMISSION;
        };
    }

    OpenOutcome attemptOpen(UUID player, String guiId, boolean checkPermission, Map<String, String> params) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) {
            platform.message(player, "no_mod");
            return OpenOutcome.NO_MOD;
        }
        GuiDefinition live = liveGui(guiId);
        if (live == null) {
            if (versions.has(guiId) && versions.releasedNumber(guiId) == null)
                return canVersions(player) ? OpenOutcome.NOT_RELEASED : OpenOutcome.NOT_FOUND;
            return OpenOutcome.NOT_FOUND;
        }
        if (checkPermission && !mayOpen(player, guiId)) return OpenOutcome.NO_PERMISSION;
        return sendOpen(session, live, true, !checkPermission, false, 0, params) ? OpenOutcome.OK : OpenOutcome.TOO_LARGE;
    }

    /**
     * The limits of {@link MyGuiApi#open}, as an unmodifiable copy.
     *
     * @throws IllegalArgumentException when a key or value breaks them
     */
    static Map<String, String> checkedParams(Map<String, String> params) {
        if (params == null) return Map.of();
        if (params.size() > Limits.MAX_PARAMS) throw new IllegalArgumentException("More than " + Limits.MAX_PARAMS + " params");
        for (var param : params.entrySet()) {
            if (!Ids.isValid(param.getKey())) throw new IllegalArgumentException("Bad param key: " + param.getKey());
            if (param.getValue() == null || param.getValue().length() > Limits.MAX_PARAM_VALUE)
                throw new IllegalArgumentException("Param " + param.getKey() + " needs a value of at most " + Limits.MAX_PARAM_VALUE + " characters");
        }
        return Map.copyOf(params);
    }

    void markRefresh(UUID player) {
        Session session = sessions.get(player);
        if (session != null && session.openGui != null) session.refreshMarked = true;
    }

    void markRefreshGui(String guiId) {
        for (Session session : sessions.values()) if (guiId != null && guiId.equals(session.openGui)) session.refreshMarked = true;
    }

    private void markAllOpen() {
        for (Session session : sessions.values()) if (session.openGui != null) session.refreshMarked = true;
    }

    void pluginToast(UUID player, String text) {
        Session session = sessions.get(player);
        if (session != null && session.hasMod && text != null) toast(player, "mygui.action.feedback", shownText(text));
    }

    /** Text from a plugin, on its way to a player. */
    private static String shownText(String text) {
        return Placeholders.clip(Placeholders.clean(text), Limits.MAX_TEXT_LENGTH);
    }

    /**
     * Feedback is display text. {@code %player%} is expanded first, then placeholders, so a value cannot
     * introduce another {@code %player%} or a second placeholder pass.
     */
    private String shownFeedback(Session session, String feedback, Map<String, String> row) {
        String named = ActionWhitelist.expand(feedback, platform.name(session.player));
        Map<String, String> data = row == null ? Map.of() : row;
        return Placeholders.replace(named, key -> {
            if (Placeholders.isRow(key)) return data.getOrDefault(key.substring(4), "");
            return PlayerView.resolveScalar(session.player, key, platform, session.params, extensions);
        });
    }

    /**
     * A GUI title as {@code viewer} sees it outside an open GUI, in the design list and on the keys screen:
     * built-in, stat, allow-listed PlaceholderAPI and extension values resolve like in {@link PlayerView},
     * the gui.id placeholder is this GUI, and unknown keys stay as written. There are no open-GUI parameters here,
     * so param placeholders stay literal, and a console viewer (null) gets the player-less defaults.
     */
    String shownTitle(UUID viewer, String guiId, String title) {
        if (title == null || !Placeholders.hasPlaceholders(title)) return title;
        return Placeholders.replace(title, key -> {
            if (Placeholders.GUI_ID.equals(key)) return guiId;
            if (Placeholders.isParam(key)) return null;
            return PlayerView.resolveScalar(viewer, key, platform, Map.of(), extensions);
        });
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
        // A plugin GUI with nothing released has no editor. The design list is what a creator gets instead.
        if (guiId != null && Ids.isValid(guiId) && isCreator(player) && editorLocked(guiId)) {
            send(player, Envelope.of(Protocol.LOOK_OPEN, body));
            return true;
        }
        send(player, Envelope.of(Protocol.EDITOR_OPEN, body));
        return true;
    }

    /** Opens the design list for anyone who may customize. {@code guiId} only scrolls that row into view. */
    public boolean openLook(UUID player, String guiId) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod) {
            platform.message(player, "no_mod");
            return false;
        }
        if (!platform.hasPermission(player, Permissions.CUSTOMIZE)) return false;
        JsonObject body = new JsonObject();
        if (guiId != null && Ids.isValid(guiId)) body.addProperty("gui", guiId);
        send(player, Envelope.of(Protocol.LOOK_OPEN, body));
        return true;
    }

    /**
     * An id, or the GUI an alias names. The id wins when both exist, so a button's {@code open_gui} ref is never an alias.
     * Commands call this. {@link #openGui} does not.
     */
    public String resolveGuiId(String token) {
        if (token == null) return null;
        String id = token.toLowerCase(java.util.Locale.ROOT);
        if (!Ids.isValid(id)) return null;
        if (exists(id)) return id;
        String owner = looks.aliasOwner(id);
        return owner != null && exists(owner) ? owner : null;
    }

    public List<String> aliases() {
        return looks.aliases();
    }

    /** Canonical item name, or null when the platform does not know it as a vanilla item. */
    public String itemKey(String token) {
        String key = platform.itemMaterial(token);
        return ItemBindingStore.validMaterial(key) ? key : null;
    }

    /** Items that currently open a GUI, in name order. A broken binding file is not listed. */
    public List<String> boundItems() {
        return items.materials();
    }

    /**
     * Binds one vanilla item to one released GUI. A later bind of the same item replaces the GUI.
     * The console ({@code actor} null and {@code console} true) may do this; a player needs {@code mygui.manage}.
     */
    public CallResult bindItem(UUID actor, boolean console, String material, String guiId) throws IOException {
        if (!console && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
        String key = itemKey(material);
        if (key == null) return CallResult.of("mygui.item.unknown", material == null ? "" : material);
        if (!exists(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        if (liveGui(guiId) == null) return CallResult.of("mygui.error.gui_not_released", guiId);
        if (items.isBroken(key)) return CallResult.of("mygui.error.storage", key);
        items.bind(key, guiId);
        platform.logger().info(name(actor) + " bound " + key + " to " + guiId);
        return null;
    }

    /** Removes the binding for one item. Does not delete a broken binding file. */
    public CallResult clearItem(UUID actor, boolean console, String material) throws IOException {
        if (!console && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
        String key = itemKey(material);
        if (key == null) return CallResult.of("mygui.item.unknown", material == null ? "" : material);
        if (items.isBroken(key)) return CallResult.of("mygui.error.storage", key);
        if (!items.clear(key)) return CallResult.of("mygui.item.unbound", key);
        platform.logger().info(name(actor) + " cleared the item binding " + key);
        return null;
    }

    /**
     * Opens the released GUI bound to this main-hand item, with the same rules as {@code /mygui open}.
     * Null when the material is unknown or unbound, so the vanilla use continues.
     */
    public OpenResult useItem(UUID player, String material) {
        String key = itemKey(material);
        if (key == null) return null;
        String guiId = items.guiOf(key);
        if (guiId == null) return null;
        return openGui(player, guiId, true);
    }

    /**
     * GUI ids and aliases a command sender may learn through tab completion. {@code null} is the console.
     * A player without editor rights only learns released GUIs they may open.
     */
    public List<String> completableGuis(UUID player) {
        boolean all = player == null || isCreator(player) || isManage(player) || canVersions(player)
                || platform.hasPermission(player, Permissions.ADMIN);
        List<String> out = new ArrayList<>();
        for (String id : guiIds()) {
            if (!all && (guis.get(id).isEmpty() || !mayOpen(player, id))) continue;
            out.add(id);
            String alias = looks.get(id).alias();
            if (alias != null) out.add(alias);
        }
        return out;
    }

    /** Console or a creator. An empty alias clears it. */
    public CallResult assignAlias(UUID actor, boolean console, String guiId, String alias) throws IOException {
        if (!console && !isCreator(actor)) return CallResult.of("mygui.error.no_permission");
        if (!Ids.isValid(guiId) || !exists(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        if (looks.isBroken(guiId)) return CallResult.of("mygui.error.storage", guiId);
        String next = alias == null || alias.isBlank() ? null : alias.toLowerCase(java.util.Locale.ROOT);
        if (next != null && !Ids.isValid(next)) return CallResult.of("mygui.look.usage");
        if (next != null && !aliasFree(guiId, next)) return CallResult.of("mygui.look.alias_taken", next);
        looks.save(guiId, looks.get(guiId).withAlias(next));
        platform.logger().info(name(actor) + (next == null ? " cleared the alias of " : " set the alias of ") + guiId
                + (next == null ? "" : " to " + next));
        return null;
    }

    /**
     * The GUI a list row describes: the newest version, read from its file, except when the newest
     * version is the released one. That copy is already in memory, so a list must not re-read and
     * re-parse its file for every row (a broken file would log an unreadable warning on every
     * list). Without a released copy in memory the latest file is read as before, as it is when
     * a draft is ahead of the released version.
     */
    private GuiDefinition latestForList(String guiId) {
        Integer released = versions.releasedNumber(guiId);
        if (released != null && released == versions.latestNumber(guiId)) {
            Optional<GuiDefinition> live = guis.get(guiId);
            if (live.isPresent()) return live.get();
        }
        return versions.latest(guiId).orElseGet(() -> guis.get(guiId).orElse(null));
    }

    public GuiInfo describe(String guiId, UUID subject) {
        if (!exists(guiId)) return null;
        GuiDefinition gui = latestForList(guiId);
        GuiAccess access = meta.access(guiId);
        List<ButtonInfo> buttons = new ArrayList<>();
        if (gui != null && gui.elements != null) {
            for (Element element : gui.elements) {
                if (element == null || element.action == null || element.action.type == null || !(element.action.type.isRun() || element.action.type.isCall())) continue;
                Action action = element.action;
                String mode = action.type.isCall() ? "call" : action.type == ActionType.RUN_CONSOLE ? "console" : "player";
                String permission = action.permission;
                if (action.type.isCall()) {
                    if (permission == null) permission = extensions.action(action.ref).map(ExtensionRegistry.RegisteredAction::permission).orElse(null);
                } else if (action.ref != null && (action.command == null || action.command.isBlank())) {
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
        if (actor != null && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
        if (!exists(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        if (meta.isBroken(guiId)) return CallResult.of("mygui.error.storage", guiId);
        GuiAccess access = GuiAccess.parse(mode, permission);
        if (access == null) return CallResult.of("mygui.validation.permission");
        meta.save(guiId, access);
        platform.logger().info(name(actor) + " set access of " + guiId + " to " + access.mode().wire()
                + (access.permission() == null ? "" : " " + access.permission()));
        refreshOpen(guiId);
        return null;
    }

    public CallResult release(UUID actor, boolean console, String guiId, int version) throws IOException {
        if (actor != null && !isCreator(actor)) return CallResult.of("mygui.error.no_permission");
        Optional<GuiDefinition> gui = versions.get(guiId, version);
        if (gui.isEmpty()) return CallResult.of("mygui.error.gui_not_found", guiId);
        if (providers.isBroken(guiId)) return CallResult.of("mygui.error.provider_broken", guiId);
        ProviderStore.Entry provider = providers.get(guiId).orElse(null);
        // Its handlers may be gone. A hand-edited version has no hash: it never passed the checks below.
        if (provider != null && !provider.sha256().equals(versions.meta(guiId, version).baseHash)) return CallResult.of("mygui.error.version_old_base", version);
        normalize(gui.get());
        List<ValidationIssue> issues = validate(gui.get());
        // A version saved while the plugin was away could change anything
        if (locked(guiId)) issues.addAll(ProvidedGuiMerge.violations(baseOf(provider), provider.base().editPolicy, gui.get()));
        if (!console) issues.addAll(checkRights(actor, gui.get(), knownTuples(guiId, true)));
        if (!issues.isEmpty()) return CallResult.invalid(issues);
        VersionStore.Outcome outcome = versions.release(guiId, version, guis::save);
        if (outcome.status() == VersionStore.Status.NOT_FOUND) return CallResult.of("mygui.error.gui_not_found", guiId);
        platform.logger().info(name(actor) + " released " + guiId + " version " + version);
        refreshOpen(guiId);
        return null;
    }

    public CallResult deleteVersions(UUID actor, String guiId, List<Integer> which, boolean old) throws IOException {
        if (actor != null && !isCreator(actor) && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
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
        sendOpen(session, gui.get(), false, false, true, resolved, Map.of());
        return null;
    }

    public boolean deleteGui(UUID actor, String guiId) throws IOException {
        return removeGui(actor, guiId) == null;
    }

    /** Refuses a GUI whose plugin is running. Without it the GUI is the admin's. If the plugin returns, it installs its file again. */
    public CallResult removeGui(UUID actor, String guiId) throws IOException {
        if (actor != null && !isCreator(actor) && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
        if (!exists(guiId)) return CallResult.of("mygui.error.gui_not_found", guiId);
        String owner = providers.owner(guiId);
        if (owner != null && ownerActive(owner)) return CallResult.of("mygui.error.gui_provided", owner);
        int count = versions.versionCount(guiId);
        // One blocked file must not stop the rest: a retry cannot resume once the GUI itself is gone.
        // Finish every step, refresh clients, then report the first failure.
        IOException failure = null;
        failure = attempt(failure, () -> versions.deleteGui(guiId));
        // GUI file before its access rule, in one step: if the GUI file cannot be
        // removed, the rule must stay, or the GUI would be open to everyone after
        // a restart. GuiStore also removes the meta file; meta.delete then only
        // drops the cached rule.
        failure = attempt(failure, () -> {
            guis.delete(guiId);
            meta.delete(guiId);
        });
        failure = attempt(failure, () -> providers.delete(guiId));
        // A later GUI with this id must not inherit the alias, group or default, not even from a broken file.
        failure = attempt(failure, () -> looks.delete(guiId));
        failure = attempt(failure, () -> items.removeGui(guiId));
        failure = attempt(failure, () -> menuKeys.removeGui(guiId));
        if (failure == null) platform.logger().info(name(actor) + " deleted GUI " + guiId + " (" + count + " versions)");
        refreshOpen(guiId);
        // Without this, clients keep showing and firing the deleted GUI's key until they rejoin
        broadcastMenuKeys();
        if (failure != null) throw failure;
        return null;
    }

    private interface Cleanup {
        void run() throws IOException;
    }

    private static IOException attempt(IOException failure, Cleanup step) {
        try {
            step.run();
        } catch (IOException e) {
            if (failure == null) return e;
            failure.addSuppressed(e);
        }
        return failure;
    }

    /** Back to what the plugin ships, as a new released version. Who may open the GUI stays as it is. */
    public CallResult resetGui(UUID actor, String guiId) throws IOException {
        if (actor != null && !isCreator(actor) && !isManage(actor)) return CallResult.of("mygui.error.no_permission");
        if (providers.isBroken(guiId)) return CallResult.of("mygui.error.provider_broken", guiId);
        ProviderStore.Entry provider = providers.get(guiId).orElse(null);
        if (provider == null) return CallResult.of("mygui.error.gui_not_provided", String.valueOf(guiId));
        GuiDefinition base = baseOf(provider);
        List<ValidationIssue> issues = validate(base);
        if (!issues.isEmpty()) return CallResult.invalid(issues);
        VersionStore.Outcome outcome = versions.save(base, "Reset to the plugin's version", actor == null ? null : actor.toString(), name(actor), true,
                versions.latest(guiId).orElse(null), provider.sha256(), guis::save);
        if (outcome.status() == VersionStore.Status.TOO_MANY) return CallResult.of("mygui.error.too_many_versions", Limits.MAX_VERSIONS_PER_GUI);
        platform.logger().info(name(actor) + " reset " + guiId + " to the version of " + provider.owner());
        refreshOpen(guiId);
        return null;
    }

    /** @param names plugins whose GUIs stay out, see {@code providers.skip-install} */
    public void setSkipInstall(List<String> names) {
        skipInstall = Set.copyOf(names);
    }

    /** Never throws: a plugin calls this while starting, and a bad file must not stop it. */
    InstallResult installGui(String owner, String namespace, String json, String pluginVersion, Map<String, String> fragments) {
        if (skipInstall.contains(owner)) return new InstallResult(InstallResult.Status.SKIPPED, 0, List.of());
        try {
            return install(owner, namespace, json, pluginVersion, fragments, null);
        } catch (IOException | GuiCodec.CodecException | RuntimeException e) {
            platform.logger().log(Level.WARNING, "Installing a GUI of " + owner + " failed", e);
            return new InstallResult(InstallResult.Status.REJECTED, 0, List.of("Could not store the GUI: " + e.getMessage()));
        }
    }

    private InstallResult refuse(InstallResult.Status status, String owner, List<String> problems) {
        platform.logger().warning("GUI of " + owner + " not installed: " + problems);
        return new InstallResult(status, 0, problems);
    }

    private InstallResult install(String owner, String namespace, String source, String pluginVersion, Map<String, String> fragments, String expectedId) throws IOException, GuiCodec.CodecException {
        InstallResult.Status rejected = InstallResult.Status.REJECTED, conflict = InstallResult.Status.CONFLICT;
        GuiBundleCheck.Prepared prepared = GuiBundleCheck.prepare(source, namespace, fragments);
        if (!prepared.problems().isEmpty()) return refuse(rejected, owner, prepared.problems());
        String json = prepared.json();
        GuiDefinition base = prepared.gui();
        if (expectedId != null && !expectedId.equals(base.id))
            return refuse(rejected, owner, List.of("The id in dev/" + expectedId + ".json is " + base.id + ", not " + expectedId));
        String id = base.id;

        GuiAccess access = null;
        JsonElement accessJson = JsonParser.parseString(json).getAsJsonObject().get("access");
        if (accessJson != null) {
            access = parseAccess(accessJson);
            if (access == null) return refuse(rejected, owner, List.of("Invalid access: " + accessJson));
        }

        if (providers.isBroken(id)) return refuse(conflict, owner, List.of("The provider files of " + id + " are broken. Fix or remove them in the providers folder"));
        ProviderStore.Entry known = providers.get(id).orElse(null);
        boolean present = exists(id);
        if (present && known == null) return refuse(conflict, owner, List.of("A GUI called " + id + " exists and belongs to no plugin"));
        if (known != null && !known.owner().equals(owner)) return refuse(conflict, owner, List.of(id + " belongs to " + known.owner()));
        String hash = Chunks.sha256(json);
        Integer live = versions.releasedNumber(id);
        if (present && hash.equals(known.sha256())) return new InstallResult(InstallResult.Status.UNCHANGED, live == null ? 0 : live, List.of());

        // Prepared already normalized what the file alone decides. Templates need the server.
        normalizeElements(base);
        List<ValidationIssue> issues = validateProvided(base, namespace);
        if (!issues.isEmpty()) return refuse(rejected, owner, describe(issues));
        String version = pluginVersion == null || CommandText.hasControl(pluginVersion) ? "?" : pluginVersion;
        String message = shortMessage(owner + " " + version);

        if (!present) return installNew(owner, id, json, version, base, hash, access, message);

        GuiDefinition oldBase = baseOf(known);
        GuiDefinition current = versions.released(id).or(() -> guis.get(id)).orElse(oldBase);
        int latest = versions.latestNumber(id);
        GuiDefinition draft = live != null && latest != live ? versions.get(id, latest).orElse(null) : null;

        ProvidedGuiMerge.Result merged = ProvidedGuiMerge.merge(oldBase, current, base);
        List<ProvidedGuiMerge.Note> notes = new ArrayList<>(merged.notes());
        GuiDefinition next = merged.gui();
        normalizeElements(next);
        List<ValidationIssue> mergedIssues = validateProvided(next, namespace);
        boolean fellBack = !mergedIssues.isEmpty();
        if (fellBack) {
            next = base;
            notes.add(ProvidedGuiMerge.Note.of("mygui.update.fell_back", "The admin's version doesn't fit the new file, the plugin's file went live: " + describe(mergedIssues)));
            platform.logger().warning("Update of " + id + " by " + owner + " dropped the admin's changes, they stay in the history: " + describe(mergedIssues));
        }
        String by = "plugin:" + owner;
        VersionStore.Outcome outcome = versions.save(next, message, by, owner, true, current, hash, guis::save);
        if (outcome.status() == VersionStore.Status.TOO_MANY) {
            List<String> full = List.of(id + " holds too many versions with a message. Delete some, the update comes with the next start");
            platform.logger().warning("Update of " + id + " by " + owner + " not installed: " + full);
            return new InstallResult(rejected, live == null ? 0 : live, full);
        }
        if (draft != null) saveDraftMerge(id, oldBase, draft, base, namespace, message, by, owner, hash, notes);
        providers.save(id, json, owner, version, notes);
        List<String> noteTexts = notes.stream().map(ProvidedGuiMerge.Note::text).toList();
        if (!notes.isEmpty()) platform.logger().info("Update of " + id + " by " + owner + ": " + noteTexts);
        refreshOpen(id);
        return new InstallResult(fellBack ? InstallResult.Status.UPDATED_WITHOUT_CHANGES : InstallResult.Status.UPDATED, outcome.version(), noteTexts);
    }

    /** Provider files first: if the rest fails, the next start sees no GUI and installs again instead of reporting a conflict. */
    private InstallResult installNew(String owner, String id, String json, String version, GuiDefinition base, String hash, GuiAccess access, String message)
            throws IOException, GuiCodec.CodecException {
        if (guiIds().size() >= Limits.MAX_GUIS) return refuse(InstallResult.Status.REJECTED, owner, List.of("The server holds the maximum of " + Limits.MAX_GUIS + " GUIs"));
        providers.save(id, json, owner, version);
        VersionStore.Outcome outcome = versions.save(base, message, "plugin:" + owner, owner, true, null, hash, guis::save);
        if (access != null && !meta.has(id)) meta.save(id, access);
        platform.logger().info(owner + " installed GUI " + id);
        refreshOpen(id);
        return new InstallResult(InstallResult.Status.INSTALLED, outcome.version(), List.of());
    }

    /** An invalid draft stays where it is. It can be looked at, and its old hash keeps it from being released. */
    private void saveDraftMerge(String id, GuiDefinition oldBase, GuiDefinition draft, GuiDefinition base, String namespace,
                                String message, String by, String owner, String hash, List<ProvidedGuiMerge.Note> notes) throws IOException {
        GuiDefinition merged = ProvidedGuiMerge.merge(oldBase, draft, base).gui();
        normalizeElements(merged);
        boolean valid = validateProvided(merged, namespace).isEmpty();
        if (valid && versions.save(merged, message, by, owner, false, null, hash, gui -> { }).status() != VersionStore.Status.TOO_MANY) return;
        notes.add(ProvidedGuiMerge.Note.of("mygui.update.draft_kept", "The draft could not be carried over, it stays in the history"));
        platform.logger().warning("Draft of " + id + " could not be carried over to the update by " + owner);
    }

    private List<ValidationIssue> validateProvided(GuiDefinition gui, String namespace) {
        return GuiBundleCheck.withoutOwnLinks(validate(gui), namespace);
    }

    private static List<String> describe(List<ValidationIssue> issues) {
        return GuiBundleCheck.describe(issues);
    }

    /**
     * Installs {@code dev/<id>.json} as if the plugin had shipped it, so a layout can be tried without restarting. Open GUIs update at once.
     * The plugin's own file comes back on the next start.
     */
    public InstallResult installDevFile(String id) {
        InstallResult.Status rejected = InstallResult.Status.REJECTED;
        if (!Ids.isValid(id)) return new InstallResult(rejected, 0, List.of("Invalid GUI id: " + id));
        int dash = id.indexOf('-');
        String namespace = dash > 0 ? id.substring(0, dash) : "";
        String owner = extensions.ownerOf(namespace).orElse(null);
        if (owner == null) return new InstallResult(rejected, 0, List.of("No plugin registered the namespace of " + id));
        Path file = devDir.resolve(id + ".json");
        try {
            if (!Files.isRegularFile(file)) return new InstallResult(rejected, 0, List.of("No file at dev/" + id + ".json"));
            if (Files.size(file) > Limits.MAX_GUI_JSON_BYTES) return new InstallResult(rejected, 0, List.of("The file is too large"));
            return install(owner, namespace, Files.readString(file, StandardCharsets.UTF_8), "dev", extensions.fragments(namespace), id);
        } catch (IOException | GuiCodec.CodecException | RuntimeException e) {
            platform.logger().log(Level.WARNING, "Installing dev/" + id + ".json failed", e);
            return new InstallResult(rejected, 0, List.of("Could not store the GUI: " + e.getMessage()));
        }
    }

    private static String shortMessage(String source) {
        String text = "Update from " + source;
        return Placeholders.clip(text, Limits.MAX_VERSION_MESSAGE);
    }

    private static GuiAccess parseAccess(JsonElement json) {
        if (!json.isJsonObject()) return null;
        JsonObject object = json.getAsJsonObject();
        return GuiAccess.parse(textOf(object, "mode"), textOf(object, "permission"));
    }

    private static String textOf(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private boolean ownerActive(String owner) {
        return extensions.all().stream().anyMatch(extension -> extension.owner().equals(owner));
    }

    /** Whether the plugin's rules apply right now: it shipped this GUI and is running. */
    private boolean locked(String guiId) {
        return providers.get(guiId).filter(entry -> ownerActive(entry.owner())).isPresent();
    }

    /** The plugin's file in the form a submitted GUI has, so the two compare field by field. */
    private GuiDefinition baseOf(ProviderStore.Entry entry) {
        GuiDefinition base = entry.base();
        normalizeElements(base);
        return base;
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
                     Protocol.EDITOR_SUGGEST, Protocol.EDITOR_TEST, Protocol.EDITOR_RESOLVE, Protocol.EDITOR_RESET -> onEditor(session, env);
                case Protocol.LOOK_LIST, Protocol.LOOK_SET, Protocol.LOOK_GROUP, Protocol.LOOK_ALIAS -> lookRequests.handle(session, env);
                case Protocol.KEYS_LIST, Protocol.KEYS_ACTIVATE, Protocol.KEYS_SET, Protocol.KEYS_CLEAR -> menuKeyRequests.handle(session, env);
                default -> { }
            }
        } catch (IOException e) {
            platform.logger().warning("Storage error: " + e.getMessage());
            error(player, env, "mygui.error.storage");
        } catch (RuntimeException | StackOverflowError e) {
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
        if (identity.id() != null) {
            body.addProperty("serverId", identity.id());
            if (!serverName.isBlank()) body.addProperty("serverName", serverName);
        }
        send(session.player, Envelope.reply(env, Protocol.WELCOME, body));
        menuKeyRequests.sync(session.player, null, false);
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

        // The client flips a toggle at click. Whatever happens from here, also a refusal, the true state goes back to it.
        if (action.type.isCall() && bindOf(gui.get(), elementToRun) != null) {
            session.lastSent.remove(elementId);
            session.refreshMarked = true;
        }
        long now = now();
        // Row copies key by their template, so every copy shares one button's gap, cooldown and pending state
        String clickKey = guiId + "\0" + clicked.buttonId();
        Long previous = session.lastAttempt.get(clickKey);
        // A clock that went back counts as elapsed time, or every click waits for it to catch up
        if (previous != null && now >= previous && now - previous < Limits.MIN_CLICK_GAP_MS) return;
        session.lastAttempt.put(clickKey, now);
        // A handler usually changes what the GUI shows
        if (action.type.isCall()) session.refreshMarked = true;
        savePersisted(session, gui.get(), env.obj("persist"));
        if (action.cooldown != null && action.cooldown > 0) {
            Long ran = session.lastRun.get(clickKey);
            if (ran != null) {
                // A clock that went back restarts the wait from the stepped-back time
                if (now < ran) {
                    session.lastRun.put(clickKey, now);
                    ran = now;
                }
                long remain = ran + action.cooldown * 1000L - now;
                if (remain > 0) {
                    error(session.player, env, "mygui.error.cooldown", (remain + 999) / 1000);
                    return;
                }
            }
        }

        // A hand-edited file skips the validator. Such a value must not reach a command, whatever it holds.
        if (action.type.isRun() && action.commands().stream().anyMatch(Placeholders::hasContextToken)) {
            logClick(session, elementToRun, "command", action.command, "refused");
            brokenButton(session, env, "mygui.error.command_context", CommandText.firstToken(action.command));
            return;
        }
        if (action.type.isRun()) {
            action = withInputs(session, env, gui.get(), action);
            if (action == null) return;
        }
        // The filled free text gets the same check as on save, because a hand-edited file loads despite
        // validator problems. A template button has no free text, and its command was checked when actions.yml loaded.
        if (action.type.isRun() && action.command != null && !action.command.isBlank()) {
            if (action.commands().size() > Limits.MAX_CHAIN_COMMANDS) {
                logClick(session, elementToRun, "command", action.command, "refused");
                brokenButton(session, env, "mygui.validation.chain_length", String.valueOf(Limits.MAX_CHAIN_COMMANDS));
                return;
            }
            for (String next : action.commands()) {
                String problem = CommandText.validate(CommandText.normalize(next));
                if (problem != null) {
                    logClick(session, elementToRun, "command", next, "refused");
                    brokenButton(session, env, problem, String.valueOf(Limits.MAX_COMMAND_LENGTH));
                    return;
                }
            }
        }
        switch (action.type) {
            case CLOSE -> {
                session.lastRun.put(clickKey, now);
                closeGui(session.player);
            }
            case OPEN_GUI -> {
                if (!mayClick(session.player, action.permission)) {
                    denyClick(session, env, elementToRun, "gui", action.ref == null ? "" : action.ref);
                    return;
                }
                // Parameters stay, so tabs of one object just work
                if (openFromClick(session, env, action.ref, session.params)) session.lastRun.put(clickKey, now);
            }
            case OPEN_URL -> {
                if (!mayClick(session.player, action.permission)) {
                    denyClick(session, env, elementToRun, "url", String.valueOf(action.url));
                    return;
                }
                if (!CommandText.isWebUrl(action.url)) {
                    brokenButton(session, env, "mygui.validation.url", "");
                    return;
                }
                session.lastRun.put(clickKey, now);
                logClick(session, elementToRun, "url", action.url, "ok");
                JsonObject body = new JsonObject();
                body.addProperty("url", action.url);
                send(session.player, Envelope.of(Protocol.GUI_OPEN_URL, body));
            }
            case RUN_PLAYER, RUN_CONSOLE -> runClick(session, env, elementToRun, action, clicked.row(), clickKey, now);
            case CALL -> callClick(session, env, gui.get(), clicked, clickKey, now);
        }
    }

    /** A view element lost its bind, so it comes from the stored element or row template. */
    private static Element.Bindings bindOf(GuiDefinition gui, Element shown) {
        String id = shown.rowTemplate != null ? shown.rowTemplate : shown.id;
        return gui.find(id).map(e -> e.bind).orElse(null);
    }

    /** Opens a GUI for a click and tells the player when that fails. */
    private boolean openFromClick(Session session, Envelope env, String target, Map<String, String> params) {
        OpenOutcome outcome = attemptOpen(session.player, target, true, params);
        switch (outcome) {
            case NO_PERMISSION -> error(session.player, env, "mygui.error.no_permission");
            case NOT_RELEASED -> error(session.player, env, "mygui.error.gui_not_released", target);
            case NOT_FOUND -> error(session.player, env, "mygui.error.gui_not_found", target == null ? "" : target);
            default -> { }
        }
        return outcome == OpenOutcome.OK;
    }

    /** A plugin function. Everything the click path checks has passed already, the handler still checks its own objects. */
    private void callClick(Session session, Envelope env, GuiDefinition gui, Clicked clicked, String clickKey, long now) {
        Element element = clicked.element();
        Action action = clicked.action();
        String ref = action.ref == null ? "" : action.ref;
        ExtensionRegistry.RegisteredAction target = extensions.action(action.ref).orElse(null);
        if (target == null) {
            logClick(session, element, "call", ref, "missing");
            brokenButton(session, env, "mygui.error.call_missing", ref);
            return;
        }
        if (!mayCall(session.player, action, target)) {
            denyClick(session, env, element, "call", ref);
            return;
        }
        Map<String, String> inputs = readInputs(session, env, gui, action);
        if (inputs == null) return;
        Map<String, String> row = clicked.row();
        Map<String, String> params = session.params;
        Function<String, String> data = key -> Placeholders.isRow(key) ? row.get(key.substring(4))
                : Placeholders.isParam(key) ? params.get(Placeholders.paramKey(key))
                : Placeholders.isInput(key) ? inputs.get(Placeholders.inputId(key)) : null;

        Map<String, String> args = new LinkedHashMap<>();
        if (action.args != null) {
            // A hand-edited file skips the validator, so the stored args get its call check again here,
            // before anything reaches the handler. Only creators read which rule failed.
            if (action.args.size() > Limits.MAX_CALL_ARGS) {
                logClick(session, element, "call", ref, "refused");
                brokenButton(session, env, "mygui.validation.call_args", Limits.MAX_CALL_ARGS, Limits.MAX_TEXT_LENGTH);
                return;
            }
            Element stored = gui.find(clicked.buttonId()).orElse(element);
            for (var arg : action.args.entrySet()) {
                String value = arg.getValue();
                if (!Ids.isValid(arg.getKey()) || value == null || value.length() > Limits.MAX_TEXT_LENGTH || CommandText.hasControl(value)) {
                    logClick(session, element, "call", ref, "refused");
                    brokenButton(session, env, "mygui.validation.call_args", Limits.MAX_CALL_ARGS, Limits.MAX_TEXT_LENGTH);
                    return;
                }
                for (String key : Placeholders.extract(value)) {
                    if (Placeholders.isRow(key)) {
                        if (!GuiValidator.inList(stored, gui)) {
                            logClick(session, element, "call", ref, "refused");
                            brokenButton(session, env, "mygui.validation.placeholder_row_outside", key);
                            return;
                        }
                    } else if (Placeholders.isParam(key) ? !Ids.isValid(Placeholders.paramKey(key)) : !Placeholders.isInput(key)) {
                        logClick(session, element, "call", ref, "refused");
                        brokenButton(session, env, "mygui.validation.call_arg_placeholder", key);
                        return;
                    }
                }
                if (hasBrokenInput(value, inputs)) {
                    brokenButton(session, env, "mygui.error.input_broken", "?");
                    return;
                }
                args.put(arg.getKey(), Placeholders.fillData(value, data));
            }
        }
        if (hasBrokenInput(action.feedback, inputs)) {
            brokenButton(session, env, "mygui.error.input_broken", "?");
            return;
        }
        ClickContext context = new ClickContext(session.player, gui.id, element.id, params, Map.copyOf(row), Map.copyOf(inputs), java.util.Collections.unmodifiableMap(args));
        if (target.async() != null) {
            startAsync(session, env, gui, clicked, target, context, data, clickKey);
            return;
        }
        ClickResult result;
        long start = System.nanoTime();
        try {
            result = target.handler().handle(context);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            // Plugin code: it must not take the packet handling down with it
            platform.logger().log(Level.WARNING, "Action " + ref + " of " + target.owner() + " failed on " + gui.id + "/" + element.id + " for " + platform.name(session.player), e);
            logClick(session, element, "call", ref, "error");
            error(session.player, env, "mygui.error.command_failed");
            return;
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > ExtensionRegistry.SLOW_MS)
                platform.logger().warning("Action " + ref + " of " + target.owner() + " took " + ms + " ms on the main thread. Long work belongs on another thread.");
        }
        finishCall(session, env, gui, clicked, target, data, clickKey, result);
    }

    /** What follows a handler's answer, whenever it comes. */
    private void finishCall(Session session, Envelope env, GuiDefinition gui, Clicked clicked, ExtensionRegistry.RegisteredAction target,
                            Function<String, String> data, String clickKey, ClickResult result) {
        Element element = clicked.element();
        Action action = clicked.action();
        if (!applyResult(session, env, element, action, String.valueOf(action.ref), target, result)) return;
        session.lastRun.put(clickKey, now());
        if (action.feedback != null && !action.feedback.isBlank()) {
            // The name goes in first: a value inserted after it is never read again
            String named = ActionWhitelist.expand(action.feedback, platform.name(session.player));
            toast(session.player, "mygui.action.feedback", Placeholders.replace(named, key -> {
                if (Placeholders.isRow(key) || Placeholders.isParam(key) || Placeholders.isInput(key)) {
                    String value = data.apply(key);
                    return value == null ? "" : value;
                }
                return PlayerView.resolveScalar(session.player, key, platform, session.params, extensions);
            }));
        }
        boolean stillOpen = gui.id.equals(session.openGui);
        if (Boolean.TRUE.equals(action.closeAfter) && stillOpen && !(result instanceof ClickResult.Open)) closeGui(session.player);
    }

    /** The button goes grey with the next refresh and stays so until the answer. */
    private void startAsync(Session session, Envelope env, GuiDefinition gui, Clicked clicked, ExtensionRegistry.RegisteredAction target,
                            ClickContext context, Function<String, String> data, String clickKey) {
        if (session.pending.containsKey(clickKey)) return;
        Element element = clicked.element();
        String ref = String.valueOf(clicked.action().ref);
        CompletableFuture<ClickResult> future;
        long start = System.nanoTime();
        try {
            future = target.async().handle(context);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            callFailed(session, env, gui, element, ref, target, e);
            return;
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms > ExtensionRegistry.SLOW_MS)
                platform.logger().warning("Action " + ref + " of " + target.owner() + " took " + ms + " ms on the main thread before it handed off its work.");
        }
        if (future == null) {
            finishCall(session, env, gui, clicked, target, data, clickKey, null);
            return;
        }
        Session.Pending pending = new Session.Pending(now(), env);
        session.pending.put(clickKey, pending);
        session.refreshMarked = true;
        future.whenComplete((result, thrown) -> platform.runOnMain(() -> {
            // Timed out already, and the player was told
            if (session.pending.get(clickKey) != pending) return;
            session.pending.remove(clickKey);
            session.refreshMarked = true;
            if (sessions.get(session.player) != session || !gui.id.equals(session.openGui)) return;
            if (thrown != null) callFailed(session, env, gui, element, ref, target, thrown);
            else finishCall(session, env, gui, clicked, target, data, clickKey, result);
        }));
    }

    private void callFailed(Session session, Envelope env, GuiDefinition gui, Element element, String ref, ExtensionRegistry.RegisteredAction target, Throwable thrown) {
        platform.logger().log(Level.WARNING, "Action " + ref + " of " + target.owner() + " failed on " + gui.id + "/" + element.id + " for " + platform.name(session.player), thrown);
        logClick(session, element, "call", ref, "error");
        error(session.player, env, "mygui.error.command_failed");
    }

    private void expirePending(Session session, long currentNow) {
        session.pending.entrySet().removeIf(entry -> {
            Session.Pending pending = entry.getValue();
            // A clock that went back restarts the wait from the stepped-back time, or the button stays greyed until the clock catches up
            if (currentNow < pending.startedAt) {
                pending.startedAt = currentNow;
                return false;
            }
            if (currentNow - pending.startedAt < ASYNC_TIMEOUT_MS) return false;
            session.refreshMarked = true;
            error(session.player, pending.request, "mygui.error.plugin_timeout");
            return true;
        });
    }

    /** What is still running looks disabled, also when the view was built anew meanwhile. Row copies grey with their template. */
    private static void markPending(Session session, GuiDefinition view) {
        if (session.pending.isEmpty() || view.elements == null) return;
        for (Element e : view.elements) {
            String buttonId = e.rowTemplate != null ? e.rowTemplate : e.id;
            if (session.pending.containsKey(view.id + "\0" + buttonId)) e.disabled = true;
        }
    }

    /** A reference no value was read for, or an unclosed one. Must not reach the handler as literal text. */
    private static boolean hasBrokenInput(String text, Map<String, String> inputs) {
        return Placeholders.hasInputToken(Placeholders.fillInputs(text, id -> inputs.containsKey(id) ? "" : null));
    }

    /** @return false when the action did not happen, so no cooldown or feedback follows */
    private boolean applyResult(Session session, Envelope env, Element element, Action action, String ref, ExtensionRegistry.RegisteredAction target, ClickResult result) {
        logClick(session, element, "call", ref, result instanceof ClickResult.Error || result instanceof ClickResult.FieldError ? "refused" : "ok");
        switch (result) {
            case null -> { }
            case ClickResult.Ok _ -> { }
            case ClickResult.Toast toast -> pluginToast(session.player, toast.text());
            case ClickResult.Error failed -> {
                error(session.player, env, "mygui.error.plugin", failed.text() == null ? "" : shownText(failed.text()));
                return false;
            }
            case ClickResult.FieldError failed -> {
                String text = failed.text() == null ? "" : shownText(failed.text());
                JsonObject body = new JsonObject();
                body.addProperty("key", "mygui.error.plugin");
                body.add("args", toArray(new Object[]{text}));
                // Only a field the action read: the client has no use for any other id, and it comes from plugin code.
                // Use the resolved action, not the element's: a row copy carries the stripped player view, whose action has no args or commands left to read.
                if (failed.elementId() != null && action != null && action.inputIds().contains(failed.elementId())) body.addProperty("field", failed.elementId());
                send(session.player, Envelope.reply(env, Protocol.ERROR, body));
                return false;
            }
            case ClickResult.Close _ -> closeGui(session.player);
            case ClickResult.Open open -> {
                Map<String, String> checked;
                try {
                    checked = checkedParams(open.params());
                } catch (IllegalArgumentException e) {
                    platform.logger().warning("Action " + ref + " of " + target.owner() + " returned bad params: " + e.getMessage());
                    error(session.player, env, "mygui.error.command_failed");
                    return false;
                }
                return openFromClick(session, env, open.guiId(), checked);
            }
        }
        return true;
    }

    private boolean mayCall(UUID player, Action action, ExtensionRegistry.RegisteredAction target) {
        return mayClick(player, target.permission()) && mayClick(player, action.permission);
    }

    private boolean mayClick(UUID player, String permission) {
        return permission == null || permission.isBlank() || platform.hasPermission(player, permission);
    }

    /**
     * Copies an action with the player's values filled in, or returns null after telling the player why it can't run.
     * Rules come from the stored GUI and are checked here as well, because a hand-edited file can skip the validator.
     */
    private Action withInputs(Session session, Envelope env, GuiDefinition gui, Action action) {
        Map<String, String> filled = readInputs(session, env, gui, action);
        if (filled == null) return null;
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

    /** The checked values of the fields an action reads, or null after telling the player why not. Free text only ever goes to a plugin call. */
    private Map<String, String> readInputs(Session session, Envelope env, GuiDefinition gui, Action action) {
        Map<String, String> filled = new HashMap<>();
        JsonObject values = env.obj("values");
        for (String id : action.inputIds()) {
            Element input = gui.find(id).orElse(null);
            boolean usable = action.type.isCall() ? InputRules.isInput(input) : InputRules.usableInCommand(input);
            // A field the player can't see or that bind.enabled greys out holds no value of theirs, whatever a modified client sends
            boolean shown = session.currentView != null && session.currentView.find(id).isPresent();
            if (!usable || !shown || session.bindDisabled.contains(id) || GuiValidator.inList(input, gui)) {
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
        return filled;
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

    /**
     * What a click refers to: the element, the action with row data in its commands, and the row a call receives.
     * {@code buttonId} is the element's own id, or for a row copy its template's id, so all copies of one
     * template count as one button for the click gap, the cooldown and a running async action.
     */
    private record Clicked(Element element, Action action, Map<String, String> row, String buttonId) {}

    /**
     * Finds the target of a click. A row template is never clickable by its own id: only the row copy
     * the player was shown, and its data from the snapshot that view was built from.
     */
    private Clicked resolveClick(Session session, GuiDefinition gui, String elementId) {
        Set<String> hidden = ListExpander.hiddenIds(gui.elements);
        Optional<Element> stored = gui.find(elementId);
        if (stored.isPresent()) {
            Element element = stored.get();
            if (isRowTemplate(gui, element) || hasRowPlaceholder(element.action) || hidden.contains(element.id)) return null;
            // bind.visible and whenDenied decide per player, so only what this player was shown counts
            if (session.currentView == null || session.currentView.find(elementId).filter(shown -> clickable(session, shown)).isEmpty()) return null;
            return new Clicked(element, element.action, Map.of(), elementId);
        }
        if (session.currentView == null) return null;
        Optional<Element> row = session.currentView.find(elementId);
        // A free slot has no action, and its row has no data to run one with
        if (row.isEmpty() || row.get().rowIndex == null || row.get().rowTemplate == null || row.get().action == null || !clickable(session, row.get())) return null;
        Optional<Element> template = gui.find(row.get().rowTemplate);
        if (template.isEmpty() || template.get().action == null || hidden.contains(template.get().id)) return null;
        Map<String, String> data = rowData(session, template.get().parent, row.get().rowIndex);
        if (data == null) return null;
        Action action = rowAction(template.get().action, data);
        return action == null ? null : new Clicked(row.get(), action, data, row.get().rowTemplate);
    }

    /**
     * {@code bind.enabled} greys out what must not run, whatever a modified client sends. A button greyed out by
     * {@code whenDenied} goes on, because the checks behind this one tell the player why it didn't work.
     */
    private static boolean clickable(Session session, Element shown) {
        return !Boolean.TRUE.equals(shown.disabled) || !session.bindDisabled.contains(shown.id);
    }

    private static boolean isRowTemplate(GuiDefinition gui, Element element) {
        return element.parent != null && gui.find(element.parent).map(ListExpander::isList).orElse(false);
    }

    private static boolean hasRowPlaceholder(Action action) {
        if (action == null) return false;
        if (action.command != null && action.command.contains("{row.")) return true;
        if (action.args != null && action.args.values().stream().anyMatch(v -> v != null && v.contains("{row."))) return true;
        return action.more != null && action.more.stream().anyMatch(c -> c != null && c.contains("{row."));
    }

    private static Map<String, String> rowData(Session session, String scrollId, int index) {
        List<Map<String, String>> rows = session.lastListData.get(scrollId);
        return rows != null && index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    /** Copies a template action and fills its row placeholders. Null if the row data cannot be used safely. */
    private Action rowAction(Action template, Map<String, String> row) {
        Action action = ACTION_COPY.fromJson(ACTION_COPY.toJsonTree(template), Action.class);
        String name = row.get("name");
        String rank = row.get("rank");
        if (action.command != null) {
            action.command = fillRow(action.command, name, rank);
            if (action.command == null) return null;
        }
        if (action.more != null) {
            List<String> filled = new ArrayList<>();
            for (String next : action.more) {
                // A hand-edited file can hold null entries; Action.commands() skips them too
                if (next == null) continue;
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

    private void runClick(Session session, Envelope env, Element element, Action action, Map<String, String> row, String clickKey, long now) {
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
                brokenButton(session, env, "mygui.error.action_missing", action.ref == null ? "" : action.ref);
                return;
            }
            ActionWhitelist.Entry template = entry.get();
            if (!mayClick(session.player, template.permission()) || !mayClick(session.player, action.permission)) {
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
            toast(session.player, "mygui.action.feedback", shownFeedback(session, action.feedback, row));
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
    private void brokenButton(Session session, Envelope env, String key, Object... details) {
        if (isCreator(session.player)) error(session.player, env, key, details);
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
        // A missing or explicit null value resets; a wrong-typed one must not act as that reset
        JsonElement rawValue = env.body().get("value");
        boolean wrongTypedValue = rawValue != null && !rawValue.isJsonNull()
                && !(rawValue.isJsonPrimitive() && rawValue.getAsJsonPrimitive().isString());
        if (element.isEmpty() || path == null || element.get().playerEditable == null
                || !element.get().playerEditable.contains(path) || !Style.PLAYER_EDITABLE.contains(path)
                || wrongTypedValue || (value != null && !Colors.isValid(value))) {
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
        long now = now();
        int n = 0;
        for (var hash : hashes) {
            if (n++ >= MAX_TEXTURE_REQUEST) break;
            if (!hash.isJsonPrimitive()) continue;
            String value = hash.getAsString();
            Long sentAt = session.texturesSent.get(value);
            // A clock that went back counts as elapsed time, or the texture waits for it to catch up
            if (sentAt != null && now >= sentAt && now - sentAt < Limits.TEXTURE_RESEND_MS) continue;
            Optional<byte[]> png = textures.read(value);
            if (png.isEmpty()) continue;
            session.texturesSent.put(value, now);
            for (JsonObject chunk : Chunks.split(value, png.get())) send(session.player, Envelope.of(Protocol.TEXTURE_CHUNK, chunk));
        }
        // Only textures that exist get an entry, this just drops the ones that may be sent again anyway
        if (session.texturesSent.size() > 1024) session.texturesSent.values().removeIf(at -> now < at || now - at >= Limits.TEXTURE_RESEND_MS);
    }

    private void onView(Session session, Envelope env) {
        if (!canVersions(session.player)) {
            error(session.player, env, "mygui.error.no_permission");
            return;
        }
        // env.str is null for a missing or wrong-typed gui; naming it would send a literal "null".
        // gui_not_found has one %s, so pass an empty name instead of no argument or the raw %s shows.
        String id = env.str("gui");
        if (id == null) {
            error(session.player, env, "mygui.error.gui_not_found", "");
            return;
        }
        CallResult result = view(session.player, id, env.integer("version", 0));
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
                if (id == null) {
                    reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
                    return;
                }
                CallResult refused = removeGui(session.player, id);
                if (refused != null) {
                    reject(session.player, env, refused.key, refused.issues, refused.args);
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
            case Protocol.EDITOR_RESET -> onReset(session, env);
            default -> { }
        }
    }

    private void onReset(Session session, Envelope env) throws IOException {
        String id = env.str("gui");
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
        CallResult result = resetGui(session.player, id);
        if (result != null) {
            reject(session.player, env, result.key, result.issues, result.args);
            return;
        }
        send(session.player, Envelope.reply(env, Protocol.EDITOR_SAVED, savedBody(Protocol.KIND_RESET, id, versions.latestNumber(id), true, false)));
    }

    /** Absent on a GUI no plugin ships. */
    void addProvider(JsonObject body, String id) {
        if (!providers.known(id)) return;
        String owner = providers.owner(id);
        body.addProperty("provider", owner == null ? "?" : owner);
        body.addProperty("providerActive", owner != null && ownerActive(owner));
    }

    private void sendList(Session session, Envelope env) {
        JsonObject body = new JsonObject();
        rights(session.player, body);
        JsonArray list = new JsonArray();
        for (String id : guiIds()) list.add(guiSummary(session.player, id));
        body.add("guis", list);
        body.add("groups", groupList());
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
        body.add("catalog", catalog(session.player));
        if (isCreator(session.player)) {
            JsonArray commands = new JsonArray();
            platform.runnableCommands(session.player).forEach(commands::add);
            body.add("commands", commands);
        }
        send(session.player, Envelope.reply(env, Protocol.EDITOR_LIST_RESULT, body));
    }

    /** What only the server knows about insertable values. Part of the list reply, so it is current whenever the editor opens. */
    private JsonObject catalog(UUID viewer) {
        JsonObject sources = new JsonObject();
        for (String name : dataSources.names()) {
            JsonArray columns = new JsonArray();
            dataSources.get(name).ifPresent(source -> {
                try {
                    source.columns().stream().filter(Placeholders::isValidSyntax).forEach(columns::add);
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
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
        catalog.add("actions", catalogActions(viewer));
        catalog.add("values", catalogValues());
        return catalog;
    }

    /** {@code hasPermission} uses the same rule as saving, so the editor only offers what the save would accept. */
    private JsonArray catalogActions(UUID viewer) {
        JsonArray out = new JsonArray();
        for (ExtensionRegistry.Extension extension : extensions.all()) {
            for (ExtensionRegistry.RegisteredAction action : extension.actions()) {
                JsonObject row = new JsonObject();
                row.addProperty("ref", action.ref());
                row.addProperty("label", action.info().label() == null ? action.ref() : Placeholders.clip(action.info().label(), Limits.MAX_TEXT_LENGTH));
                if (action.info().description() != null) row.addProperty("description", Placeholders.clip(action.info().description(), Limits.MAX_TEXT_LENGTH));
                String needed = action.permission() == null ? Permissions.COMMAND_CONSOLE : action.permission();
                row.addProperty("hasPermission", platform.hasPermission(viewer, needed));
                out.add(row);
            }
        }
        return out;
    }

    private JsonArray catalogValues() {
        JsonArray out = new JsonArray();
        for (ExtensionRegistry.Extension extension : extensions.all()) {
            if (extension.values() == null) continue;
            try {
                for (ValueInfo info : extension.values().catalog()) {
                    if (info == null || info.key() == null) continue;
                    String key = info.key().startsWith("ext:") ? info.key() : "ext:" + extension.namespace() + "." + info.key();
                    if (!Placeholders.isExt(key) || !Placeholders.isValidSyntax(key) || !extension.namespace().equals(Placeholders.extNamespace(key))) continue;
                    JsonObject row = new JsonObject();
                    row.addProperty("key", key);
                    row.addProperty("label", info.label() == null ? key : Placeholders.clip(info.label(), Limits.MAX_TEXT_LENGTH));
                    if (info.sample() != null) row.addProperty("sample", Placeholders.clip(info.sample(), Limits.MAX_TEXT_LENGTH));
                    out.add(row);
                }
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // A foreign source must not take the editor down
                platform.logger().warning("Value source of " + extension.owner() + " failed to list its values: " + e);
            }
        }
        return out;
    }

    private JsonObject guiSummary(UUID viewer, String id) {
        JsonObject row = new JsonObject();
        row.addProperty("id", id);
        GuiDefinition latest = latestForList(id);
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
        addProvider(row, id);
        row.addProperty("editorOpen", !editorLocked(id));
        String group = looks.get(id).group();
        if (group != null) row.addProperty("group", group);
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
            } else if (action.type.isCall()) {
                if (!extensions.hasAction(action.ref)) warn(out, element.id, "mygui.validation.call_missing", action.ref == null ? "" : action.ref);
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
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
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
        // Only the plugin's file says what is released, whatever a stored version or a hand edit holds
        ProviderStore.Entry provider = providers.get(id).orElse(null);
        if (provider != null) gui.get().editPolicy = provider.base().editPolicy;
        else if (!providers.known(id)) gui.get().editPolicy = null;
        // Duplicating only reads the GUI. The copy is the creator's own and has no policy.
        if (editorLocked(id) && !env.bool("copy")) {
            reject(session.player, env, "mygui.look.editor_locked", List.of(), id);
            return;
        }
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(gui.get()));
        addProvider(body, id);
        if (provider != null && version > 0) body.addProperty("oldBase", isOldBase(provider, id, version));
        body.addProperty("version", version);
        body.addProperty("latest", versions.latestNumber(id));
        Integer released = versions.releasedNumber(id);
        body.addProperty("released", released == null ? 0 : released);
        providers.get(id).filter(entry -> !entry.notes().isEmpty()).ifPresent(entry -> {
            JsonArray notes = new JsonArray();
            entry.notes().forEach(note -> notes.add(ProviderStore.noteTree(note)));
            body.add("updateNotes", notes);
            body.addProperty("updateId", entry.sha256());
        });
        send(session.player, Envelope.reply(env, Protocol.EDITOR_LOAD_RESULT, body));
    }

    private boolean isOldBase(ProviderStore.Entry provider, String id, int version) {
        VersionStore.VersionMeta row = versions.meta(id, version);
        return row == null || !provider.sha256().equals(row.baseHash);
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
        if (providers.isBroken(gui.id)) {
            // Without the file there is no saying what the plugin allows
            reject(session.player, env, "mygui.error.provider_broken", List.of(), gui.id);
            return;
        }
        ProviderStore.Entry provider = providers.get(gui.id).orElse(null);
        if (provider != null) gui.editPolicy = provider.base().editPolicy;
        if (editorLocked(gui.id)) {
            reject(session.player, env, "mygui.look.editor_locked", List.of(), gui.id);
            return;
        }
        boolean isNew = !exists(gui.id);
        if (isNew && guiIds().size() >= Limits.MAX_GUIS) {
            reject(session.player, env, "mygui.error.too_many_guis", List.of(), Limits.MAX_GUIS);
            return;
        }
        // A missing or explicit null message means no note; a wrong-typed one must not act as that
        JsonElement rawMessage = env.body().get("message");
        if (rawMessage != null && !rawMessage.isJsonNull()
                && !(rawMessage.isJsonPrimitive() && rawMessage.getAsJsonPrimitive().isString())) {
            reject(session.player, env, "mygui.validation.version_message", List.of(), Limits.MAX_VERSION_MESSAGE);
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
        if (locked(gui.id)) issues.addAll(ProvidedGuiMerge.violations(baseOf(provider), provider.base().editPolicy, gui));
        if (!issues.isEmpty()) {
            reject(session.player, env, "mygui.error.validation_failed", issues, issues.size());
            return;
        }
        // On release the released-only set covers the latest set, so one check never reports a problem twice.
        Set<String> known = knownTuples(gui.id, release);
        if (!versions.has(gui.id)) guis.get(gui.id).ifPresent(stored -> collectTuples(known, stored));
        List<ValidationIssue> rights = checkRights(session.player, gui, known);
        if (!rights.isEmpty()) {
            reject(session.player, env, "mygui.error.validation_failed", rights, rights.size());
            return;
        }
        GuiDefinition before = versions.latest(gui.id).orElse(guis.get(gui.id).orElse(null));
        VersionStore.Outcome outcome = versions.save(gui, message, session.player.toString(), platform.name(session.player), release, before,
                provider == null ? null : provider.sha256(), guis::save);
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
        String id = env.str("gui");
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
        CallResult result = setAccess(session.player, id, env.str("mode"), env.str("permission"));
        if (result != null) {
            reject(session.player, env, result.key, result.issues, result.args);
            return;
        }
        saved(session, env, Protocol.KIND_ACCESS, id, null);
    }

    private void sendHistory(Session session, Envelope env) {
        String id = env.str("gui");
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
        if (!versions.has(id)) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("gui", id);
        body.addProperty("latest", versions.latestNumber(id));
        Integer released = versions.releasedNumber(id);
        if (released != null) body.addProperty("released", released);
        ProviderStore.Entry provider = providers.get(id).orElse(null);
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
            if (provider != null) row.addProperty("oldBase", !provider.sha256().equals(metaRow.baseHash));
            rows.add(row);
        }
        body.add("versions", rows);
        send(session.player, Envelope.reply(env, Protocol.EDITOR_VERSIONS_RESULT, body));
    }

    private void onRelease(Session session, Envelope env) throws IOException {
        String id = env.str("gui");
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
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
        if (id == null) {
            reject(session.player, env, "mygui.error.gui_not_found", List.of(), "");
            return;
        }
        List<Integer> which = new ArrayList<>();
        for (var value : env.arr("versions")) {
            // Only an integral JSON number in int range names a version: getAsInt would parse "1" and truncate 1.9.
            if (!(value instanceof JsonPrimitive number) || !number.isNumber()) {
                reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
                return;
            }
            try {
                var parsed = new BigDecimal(number.getAsNumber().toString());
                if (parsed.stripTrailingZeros().scale() > 0) throw new ArithmeticException("fractional version");
                which.add(parsed.intValueExact());
            } catch (NumberFormatException | ArithmeticException ignored) {
                reject(session.player, env, "mygui.error.gui_not_found", List.of(), id);
                return;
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
            // Parameters only exist in an open GUI, so the editor keeps its sample for them
            if (Placeholders.isParam(key)) continue;
            String value = PlayerView.resolveScalar(session.player, key, platform, Map.of(), extensions);
            if (value == null) continue;
            String clean = Placeholders.clean(value);
            values.addProperty(key, Placeholders.clip(clean, Limits.MAX_TEXT_LENGTH));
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
        partial = Placeholders.clip(partial, Limits.MAX_COMMAND_LENGTH);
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
            case Protocol.EDITOR_DELETE, Protocol.EDITOR_VERSION_DELETE, Protocol.EDITOR_RESET -> isCreator(player) || isManage(player);
            case Protocol.EDITOR_ACCESS -> isManage(player);
            case Protocol.EDITOR_VERSIONS -> canVersions(player);
            default -> false;
        };
    }

    private void normalize(GuiDefinition gui) {
        // Only a plugin's file can set this, and storeGui puts that one back
        if (!providers.known(gui.id)) gui.editPolicy = null;
        normalizeElements(gui);
    }

    private void normalizeElements(GuiDefinition gui) {
        GuiBundleCheck.normalize(gui);
        if (gui.elements == null) return;
        for (Element element : gui.elements) {
            if (element == null || element.action == null) continue;
            Action action = element.action;
            if (action.type != null && action.type.isRun() && action.ref != null && action.command == null)
                actions.get(action.ref).ifPresent(entry -> action.type = entry.asConsole() ? ActionType.RUN_CONSOLE : ActionType.RUN_PLAYER);
        }
    }

    private List<ValidationIssue> validate(GuiDefinition gui) {
        String self = gui.id;
        List<ValidationIssue> issues = new ArrayList<>(GuiValidator.validate(gui, new ValidationContext(actions::has, id -> exists(id) || id.equals(self),
                platform::isPapiAvailable, platform::isPapiAllowed, dataSources::has, extensions::hasAction, extensions::hasValues)));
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

    /**
     * Tuples that skip the rights check. On a plugin's running GUI only the admin's own elements count:
     * copying a plugin's button into a zone must not hand out what that button can do.
     */
    private Set<String> knownTuples(String id, boolean releasedOnly) {
        if (!locked(id)) return releasedOnly ? versions.releasedTuples(id) : versions.knownTuples(id);
        Set<String> out = new HashSet<>();
        if (!releasedOnly) versions.latest(id).ifPresent(gui -> collectCustomTuples(out, gui));
        versions.released(id).ifPresent(gui -> collectCustomTuples(out, gui));
        return out;
    }

    private static void collectCustomTuples(Set<String> into, GuiDefinition gui) {
        if (gui.elements == null) return;
        for (Element element : gui.elements) {
            if (!isCustom(element)) continue;
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple != null) into.add(tuple);
        }
    }

    private static boolean isCustom(Element element) {
        return element != null && element.id != null && element.id.startsWith(EditPolicy.CUSTOM_PREFIX);
    }

    private List<ValidationIssue> checkRights(UUID creator, GuiDefinition gui, Set<String> known) {
        List<ValidationIssue> out = new ArrayList<>();
        if (gui.elements == null) return out;
        // The plugin's own elements can't differ from its file here, violations made sure of that. Its tuples count as known.
        boolean onlyCustom = locked(gui.id);
        for (Element element : gui.elements) {
            if (onlyCustom && !isCustom(element)) continue;
            String tuple = GuiDiff.tuple(gui, element);
            if (tuple == null || known.contains(tuple)) continue;
            Action action = element.action;
            if (action.type.isCall()) {
                // An unknown handler is a validation issue already. Without an own permission the call can do anything, like the console.
                String needed = extensions.action(action.ref).map(ExtensionRegistry.RegisteredAction::permission).orElse(Permissions.COMMAND_CONSOLE);
                if (!platform.hasPermission(creator, needed)) out.add(new ValidationIssue(element.id, "mygui.validation.call_no_permission", action.ref == null ? "" : action.ref));
                continue;
            }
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
        if (action != null && action.type != null && action.type.isCall())
            return extensions.action(action.ref).filter(target -> mayCall(player, action, target)).isPresent();
        if (action == null || action.type == null || !action.type.isRun()) return true;
        if (action.command != null && !action.command.isBlank()) {
            if (action.type == ActionType.RUN_CONSOLE)
                return action.permission != null && !action.permission.isBlank() && platform.hasPermission(player, action.permission);
            for (String next : action.commands()) if (platform.checkCommand(player, next) != CommandAccess.OK) return false;
            return action.permission == null || action.permission.isBlank() || platform.hasPermission(player, action.permission);
        }
        Optional<ActionWhitelist.Entry> entry = actions.get(action.ref);
        if (entry.isEmpty()) return false;
        return mayClick(player, entry.get().permission()) && mayClick(player, action.permission);
    }

    private boolean blocked(UUID player, Element element) {
        Action action = element.action;
        if (action == null || action.type == null) return false;
        return switch (action.type) {
            case CLOSE -> false;
            case OPEN_URL -> !mayClick(player, action.permission);
            case OPEN_GUI -> !mayClick(player, action.permission) || (action.ref != null && !mayOpen(player, action.ref));
            case RUN_PLAYER, RUN_CONSOLE, CALL -> !allowedToRun(player, action);
        };
    }

    /** The copy players receive. Drafts are invisible: only a released file, or a GUI stored without history, qualifies. */
    GuiDefinition liveGui(String guiId) {
        if (guiId == null) return null;
        if (versions.has(guiId)) {
            if (versions.releasedNumber(guiId) == null) return null;
            return guis.get(guiId).orElse(null);
        }
        return guis.get(guiId).orElse(null);
    }

    /** @return whether the client received the GUI. A packet over the clientbound limits is refused before the session changes. */
    private boolean sendOpen(Session session, GuiDefinition full, boolean assign, boolean byServer, boolean preview, int version, Map<String, String> params) {
        Map<String, List<Map<String, String>>> listData = new HashMap<>();
        Set<String> bindDisabled = preview ? null : new HashSet<>();
        GuiDefinition view = preview
                ? PreviewView.sample(full)
                : PlayerView.of(full, session.player, element -> blocked(session.player, element), platform, dataSources, extensions, params, listData, bindDisabled);
        String skinFrom = preview ? null : dress(session.player, full.id, view);
        JsonObject body = new JsonObject();
        body.add("gui", GuiCodec.toTree(view));
        body.add("player", playerData.forGui(session.player, full.id));
        body.addProperty("customize", !preview && platform.hasPermission(session.player, Permissions.CUSTOMIZE));
        if (skinFrom != null) body.addProperty("skinFrom", skinFrom);
        if (preview) {
            body.addProperty("preview", true);
            body.addProperty("version", version);
        }
        byte[] wire;
        try {
            wire = EnvelopeCodec.encode(Envelope.of(Protocol.GUI_OPEN, body), Limits.MAX_INFLATED_BYTES, Limits.MAX_CLIENTBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            platform.logger().warning("GUI " + full.id + " for " + platform.name(session.player)
                    + " is too large to send (" + e.getMessage() + "), not opening");
            JsonObject errorBody = new JsonObject();
            errorBody.addProperty("key", "mygui.error.internal");
            errorBody.add("args", new JsonArray());
            send(session.player, Envelope.of(Protocol.ERROR, errorBody));
            return false;
        }
        if (!trySend(session.player, wire, Protocol.GUI_OPEN)) return false;
        if (assign) {
            session.openGui = full.id;
            session.params = params;
            session.refreshMarked = false;
            session.openedByServer = byServer;
            session.currentView = view;
            session.bindDisabled.clear();
            if (bindDisabled != null) session.bindDisabled.addAll(bindDisabled);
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
        return true;
    }

    /**
     * Called every server tick by the platform. Rebuilds only GUIs a plugin marked for refresh or due by their interval, and sends diffs.
     */
    public void tick() {
        long currentNow = now();
        for (Session session : sessions.values()) {
            if (!session.pending.isEmpty()) expirePending(session, currentNow);
            // A clock that went back restarts the wait from the stepped-back time, or the refresh stays unreachable until the clock catches up to the old deadline
            if (session.openGui != null && session.refreshInterval > 0
                    && currentNow < session.nextRefreshTime - session.refreshInterval * 1000L) {
                session.nextRefreshTime = currentNow + (session.refreshInterval * 1000L);
            }
            boolean due = session.openGui != null && session.refreshInterval > 0 && currentNow >= session.nextRefreshTime;
            boolean marked = session.refreshMarked;
            session.refreshMarked = false;
            if (session.openGui == null || (!due && !marked)) continue;
            if (due) session.nextRefreshTime = currentNow + (session.refreshInterval * 1000L);
            // One broken GUI or data source must not stop the refresh for every other player
            try {
                if (!refreshSession(session))
                    platform.logger().warning("Live refresh failed for " + session.openGui + ": could not send update");
            } catch (RuntimeException | StackOverflowError e) {
                platform.logger().warning("Live refresh failed for " + session.openGui + ": " + e);
            }
        }
    }

    /** Sends only what changed since the last packet: element texts, tooltips, disabled state, bound fields, title, or the element list. False when the platform send failed and nothing was adopted. */
    private boolean refreshSession(Session session) {
        GuiDefinition live = liveGui(session.openGui);
        // Access can be revoked and the file deleted by hand since the open. Like refreshOpen, close instead of refreshing a forbidden or dead screen.
        if (live == null || (!session.openedByServer && !mayOpen(session.player, session.openGui))) {
            closeGui(session.player);
            return true;
        }

        Map<String, List<Map<String, String>>> newListData = new HashMap<>();
        Set<String> bindDisabled = new HashSet<>();
        GuiDefinition newView = PlayerView.of(live, session.player, element -> blocked(session.player, element), platform, dataSources, extensions, session.params, newListData, bindDisabled);
        String skinFrom = dress(session.player, live.id, newView);
        markPending(session, newView);

        JsonObject values = new JsonObject();
        for (Element e : newView.elements) {
            String signature = signature(e);
            if (signature.equals(session.lastSent.get(e.id))) continue;
            JsonObject elObj = new JsonObject();
            elObj.addProperty("text", e.text != null ? e.text : "");
            if (e.tooltip != null) elObj.addProperty("tooltip", e.tooltip);
            elObj.addProperty("disabled", Boolean.TRUE.equals(e.disabled));
            addLiveFields(elObj, e, bindOf(live, e));
            values.add(e.id, elObj);
        }

        String title = newView.title != null ? newView.title : "";
        boolean titleChanged = !title.equals(session.lastSentTitle);
        boolean structureChanged = session.currentView == null || !sameIds(session.currentView, newView);

        if (values.size() == 0 && !titleChanged && !structureChanged) {
            adoptRefreshedView(session, newView, title, bindDisabled, newListData);
            return true;
        }
        JsonObject body = new JsonObject();
        body.addProperty("gui", session.openGui);
        body.addProperty("skinFrom", skinFrom);
        body.add("values", values);
        if (titleChanged) body.addProperty("title", title);
        if (structureChanged) body.add("elements", GuiCodec.GSON.toJsonTree(newView.elements));
        // Encode before adopting the new view, like sendOpen: a dropped update must not leave
        // the session on a view and row data the client never received, or a click on the row
        // the client shows would run the new row's command. Close, so both sides agree.
        byte[] wire;
        try {
            wire = EnvelopeCodec.encode(Envelope.of(Protocol.GUI_UPDATE, body), Limits.MAX_INFLATED_BYTES, Limits.MAX_CLIENTBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            platform.logger().warning("GUI update for " + platform.name(session.player) + " (" + session.openGui
                    + ") is too large to send (" + e.getMessage() + "), closing");
            closeGui(session.player);
            return true;
        }
        if (!trySend(session.player, wire, Protocol.GUI_UPDATE)) return false;
        adoptRefreshedView(session, newView, title, bindDisabled, newListData);
        return true;
    }

    private static void adoptRefreshedView(Session session, GuiDefinition newView, String title, Set<String> bindDisabled, Map<String, List<Map<String, String>>> newListData) {
        session.lastSent = signatures(newView);
        session.lastSentTitle = title;
        session.currentView = newView;
        session.bindDisabled.clear();
        session.bindDisabled.addAll(bindDisabled);
        session.lastListData.clear();
        session.lastListData.putAll(newListData);
    }

    /** Only bound fields: anything else on a slider or toggle is the player's own input, and an update must not reset it. */
    private static void addLiveFields(JsonObject out, Element e, Element.Bindings bind) {
        if (e.type == ElementType.ITEM) out.addProperty("item", e.item == null ? "" : e.item);
        if (bind == null) return;
        if (bind.icon != null) out.addProperty("icon", e.style == null || e.style.icon == null ? "" : e.style.icon);
        if (bind.selected != null) out.addProperty("selected", Boolean.TRUE.equals(e.selected));
        if (bind.variant != null) out.addProperty("variant", e.style == null || e.style.variant == null ? "" : e.style.variant);
        if (bind.count != null) out.addProperty("count", e.count == null ? "" : e.count);
        if (bind.min != null && e.min != null) out.addProperty("min", e.min);
        if (bind.max != null && e.max != null) out.addProperty("max", e.max);
        if (bind.value == null) return;
        switch (e.type) {
            case SLIDER, PROGRESS -> {
                if (e.value != null) out.addProperty("value", e.value);
            }
            case TOGGLE -> out.addProperty("checked", Boolean.TRUE.equals(e.checked));
            case TEXT_INPUT -> out.addProperty("input", e.text == null ? "" : e.text);
            default -> { }
        }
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
        return (e.text == null ? "" : e.text) + '\0' + (e.tooltip == null ? "" : e.tooltip) + '\0' + Boolean.TRUE.equals(e.disabled)
                + '\0' + e.item + '\0' + e.value + '\0' + e.checked + '\0' + e.min + '\0' + e.max + '\0' + (e.style == null ? null : e.style.icon)
                + '\0' + e.selected + '\0' + (e.style == null ? null : e.style.variant) + '\0' + e.count;
    }

    void refreshOpen(String guiId) {
        for (Session session : sessions.values()) {
            if (!guiId.equals(session.openGui)) continue;
            // One broken GUI or data source must not stop the refresh for every other player, like in tick()
            try {
                GuiDefinition live = liveGui(guiId);
                if (live == null || (!session.openedByServer && !mayOpen(session.player, guiId))) {
                    closeGui(session.player);
                } else if (!sendOpen(session, live, true, session.openedByServer, false, 0, session.params)) {
                    platform.logger().warning("Refresh failed for " + guiId + " player " + session.player + ": could not send refreshed GUI");
                }
            } catch (RuntimeException | StackOverflowError e) {
                platform.logger().warning("Refresh failed for " + guiId + " player " + session.player + ": " + e);
            }
        }
    }

    boolean exists(String id) {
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

    public boolean canCustomize(UUID player) {
        return platform.hasPermission(player, Permissions.CUSTOMIZE);
    }

    String serverId() {
        return identity.id();
    }

    String serverName() {
        return serverName;
    }

    KeyBindingStore menuKeys() {
        return menuKeys;
    }

    void platformLog(String message) {
        platform.logger().info(message);
    }

    void broadcastMenuKeys() {
        for (Session session : sessions.values()) if (session.hasMod) menuKeyRequests.sync(session.player, null, false);
    }

    /** Opens the keys screen for a player who has the mod. False when the mod or {@code server.json} is missing. */
    public boolean openMenuKeys(UUID player) {
        Session session = sessions.get(player);
        if (session == null || !session.hasMod || identity.id() == null) return false;
        menuKeyRequests.sync(player, null, true);
        return true;
    }

    /**
     * Server keys as a short list, for a player without the mod: only menus {@code viewer} may open. The console
     * ({@code null}) sees all. The two names come in the viewer's language. Empty when there is nothing to list.
     */
    public String menuKeySummary(UUID viewer, String editorName, String lookName) {
        return menuKeyRequests.summary(viewer, editorName, lookName);
    }

    public boolean menuKeysReady() {
        return identity.id() != null;
    }

    /** Sets one server key. {@code kind} is {@code gui} or {@code builtin}. The console passes {@code console} true. */
    public CallResult setMenuKey(UUID actor, boolean console, String kind, String id, String token) throws IOException {
        return menuKeyRequests.setKey(actor, console, kind, id, token);
    }

    public CallResult clearMenuKey(UUID actor, boolean console, String kind, String id) throws IOException {
        return menuKeyRequests.clearKey(actor, console, kind, id);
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

    String name(UUID player) {
        return player == null ? "console" : platform.name(player);
    }

    void send(UUID player, Envelope env) {
        byte[] wire;
        try {
            wire = EnvelopeCodec.encode(env, Limits.MAX_INFLATED_BYTES, Limits.MAX_CLIENTBOUND_PACKET);
        } catch (EnvelopeCodec.ProtocolException e) {
            platform.logger().warning("Dropped oversized packet for " + platform.name(player) + " (" + env.type() + "): " + e.getMessage());
            return;
        }
        trySend(player, wire, env.type());
    }

    /** @return whether the platform took the packet. A failing send is logged here and never thrown to the caller. */
    private boolean trySend(UUID player, byte[] wire, String type) {
        try {
            platform.send(player, wire);
            return true;
        } catch (RuntimeException | StackOverflowError e) {
            // A failing platform send must not escape packet handling or stop the session: the next packet can still work.
            platform.logger().warning("Failed to send " + type + " to " + player + ": " + e);
            return false;
        }
    }

    void error(UUID player, Envelope request, String key, Object... args) {
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("args", toArray(args));
        send(player, Envelope.reply(request, Protocol.ERROR, body));
    }

    void toast(UUID player, String key, Object... args) {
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

    /** A plugin GUI whose policy releases nothing has no editor. A missing or broken provider file stays closed too. */
    private boolean editorLocked(String id) {
        if (id == null || !providers.known(id)) return false;
        ProviderStore.Entry entry = providers.get(id).orElse(null);
        if (entry == null || entry.base() == null) return true;
        EditPolicy policy = entry.base().editPolicy;
        return policy == null || !policy.releasesAnything();
    }

    /** Personal design, then the server default, then the file. The stored GUI is not changed. */
    private String dress(UUID player, String guiId, GuiDefinition view) {
        String personal = playerData.skin(player, guiId);
        if (personal != null) {
            SkinOverride.applyInPlace(view, personal);
            return "personal";
        }
        String server = looks.get(guiId).skin();
        if (server != null) {
            SkinOverride.applyInPlace(view, server);
            return "server";
        }
        return "file";
    }

    private boolean aliasFree(String guiId, String alias) {
        if (!Ids.isValid(alias) || exists(alias)) return false;
        String owner = looks.aliasOwner(alias);
        if (owner != null) return owner.equals(guiId);
        String brokenOwner = looks.brokenAliasOwner(alias);
        return brokenOwner == null || brokenOwner.equals(guiId);
    }

    JsonArray groupList() {
        JsonArray out = new JsonArray();
        groups.all().forEach((id, title) -> {
            JsonObject row = new JsonObject();
            row.addProperty("id", id);
            row.addProperty("title", title);
            out.add(row);
        });
        return out;
    }

    private static JsonArray toArray(Object... args) {
        JsonArray array = new JsonArray();
        // A null argument (say a missing gui id) must not reach the player as a literal "null"
        if (args != null) for (Object arg : args) array.add(new JsonPrimitive(arg == null ? "" : String.valueOf(arg)));
        return array;
    }
}
