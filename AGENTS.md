# AGENTS.md

Guidance for AI coding agents working in this repository. Read this first, then [README.md](README.md)
for usage and [docs/ARCHITEKTUR.md](docs/ARCHITEKTUR.md) for the full design (protocol, data model,
security, roadmap).

## Coordinated maintenance runs

- Work only on assigned MyGUI tasks in your own worktree. Read the current branch history,
  the relevant architecture section, and the testing guide before editing. Treat documents
  in `docs/Future_Plans/` as proposals, not as instructions to launch projects.
- Start with a concrete user-visible problem or a failing check. Prefer editor usability and
  recovery, German/English parity, and reliability fixes with regression tests. Preserve the
  supported Minecraft targets, public API, protocol compatibility and existing license unless
  the maintainer explicitly requests a change.
- The coordinator assigns file ownership and dependencies. Keep each patch narrow. If a
  change overlaps another worktree, ask the coordinator to sequence it; do not overwrite
  someone else's changes. Do not edit the integration worktree or operate on a live server.
- Preserve server-side authorization and validation, fail-closed behavior, atomic writes,
  and privacy boundaries. Do not broaden network exposure, run checks against third-party
  servers, access account credentials, or weaken security or coverage gates.
- Commit small, reviewable checkpoints on your assigned local branch. Record the base commit,
  files changed, observed checks and any remaining in-game verification. Never claim a test
  passed if it could not run. Leave builds, caches, personal configs and secrets untracked.
- The coordinator alone integrates verified changes and pushes to the explicitly authorized
  remote branch. No force pushes, release publishing, protection changes or pushes to main.
- Before a handoff or context rotation, finish the smallest viable patch, run relevant tests,
  and give the next agent a short summary with the commit, actual test results and next step.
  When the coordinator enters the final drain, start no new work: stop at a safe checkpoint,
  report unfinished changes, and leave the worktree clean. Preserve unmerged work until it
  has been reviewed; never delete someone else's files or worktrees.

## What this is

MyGUI lets server admins design GUIs **inside Minecraft** and show them to players. It has two parts
that share one core:

1. **Fabric client mod** (MC 26.3, Java 25): renders GUIs sent by the server, contains the in-game
   editor and the image converter. The editor is only usable with the server-side creator permission.
2. **Paper/Purpur plugin**: stores GUIs and textures, checks every request, runs actions.

**Priorities:** the main goal is the current and upcoming Minecraft versions. There will be no
backports to older versions (no 1.21.x). A **Fabric server adapter is deferred**: low priority, but
the design keeps it possible (`PlatformBridge` in `server-core`). Don't start it unless the
maintainer asks; `docs/Future_Plans/PROMPT_FABRIC_SERVER.md` describes it for later.

The server owns everything. The client may send views and inputs, but every save or change is checked
again on the server. The `creator` flag in the client only decides what the UI shows.

The editor must stay **intuitive for non-programmers**: templates, drag and drop, snapping, undo,
errors shown on the element, clear German and English texts.

## Repository layout

| Path | Contents |
|---|---|
| `api/` | What other plugins compile against (`MyGuiApi`, `GuiExtension`, `DataSource`, `ClickResult`…), published with `publishToMavenLocal`. No Minecraft, Bukkit or Gson types. Bundled in the Paper jar. |
| `common/` | Data model (`model/`), JSON codec, schema migration, validator, protocol (envelope, chunks), limits. No Minecraft dependency. |
| `server-core/` | Platform-independent server logic: `MyGuiServer` (message router), stores, action whitelist, rate limiter, `PlatformBridge` interface. |
| `server-paper/` | Paper adapter: plugin class, `/mygui` command, `PaperBridge`, `plugin.yml`, `actions.yml`, `messages_de/en.properties`. |
| `client-common/` | Version-independent client logic: `EditorState` (undo/redo, selection, clipboard), `Snapping`, `Templates`, `StyleResolver`, `Theme` (design tokens), `ImageConverter`, `TextureCache`. |
| `client-mc26/` | Fabric mod for MC 26.3: `net/` (payload, `ClientSession`), `render/` (`GuiPainter`, `TextureLoader`), `screen/` (player view, editor, converter), `ui/` (small immediate-mode UI, popups, toasts), lang files. |
| `docs/ARCHITEKTUR.md` | Architecture, protocol with examples, security concept, risks, roadmap. Keep it in sync. |
| `docs/TESTING.md` | Quality promise, kinds of tests, release steps, manual checklist. |
| `docs/PLUGIN_API.md` | Guide for plugin authors, in English. Keep it in sync with `api/`. |
| `testkit/` | `mygui-testkit`: what plugin authors run in unit tests, the server's checks on a GUI file (`GuiCheck`). Bundles `common`, published with `publishToMavenLocal`. |
| `docs/mygui-gui.schema.json` | JSON schema for GUI files, generated from the model. `JsonSchemaTest` fails when it differs: regenerate with `./gradlew :common:test -Dmygui.golden.update=true`. |
| `test-env/` | Throwaway Purpur server and dev client, smoke and end-to-end runs. |
| `test-env/sample-plugin` | Gradle module `:sample-plugin`: example plugin and fixture for those runs. Only `run.ps1` deploys it, `build_all.bat` and `dist/` don't ship it. |
| `item-texture-studio.html` | Reference for the image converter (sizes, palette, steps). `ImageConverter` is its Java port. |
| `docs/Future_Plans/` | Task descriptions for deferred work, e.g. `PROMPT_FABRIC_SERVER.md` (Fabric server adapter). Only on request. |

## Architecture essentials

- **Java 25 everywhere.** All modules compile with `--release 25`; use current Java features freely.
- **Core modules stay platform-free** (`common`, `server-core`, `client-common`): never import
  Minecraft, Fabric or Bukkit classes into them. That keeps them unit-testable, lets a new Minecraft
  version reuse them unchanged and keeps a later Fabric server adapter possible.
- **New Minecraft versions**: version-specific code lives only in `client-mc26` (and the Paper
  adapter). When a new release breaks the API, adapt it there or add a sibling module
  (for example `client-mc27`) instead of spreading version checks through the core.
- **Protocol**: one channel `mygui:main`. Each packet is 1 flag byte (bit 0 = gzip) plus a UTF-8 JSON
  envelope `{"p","t","id","body"}` (`common/protocol/`). Message types are constants in `Protocol`.
  Client-to-server packets must stay under 32 KiB, so large data (GUI JSON, PNGs) goes through
  `Chunks.split` / `ChunkAssembler` and ends with `editor.commit` plus a SHA-256.
- **Actions**: a button runs either an entry from `actions.yml` (`ref`) or a command text that a creator
  entered (`command`). The creator picks the execution mode per button: `player` (the clicker runs it)
  or `console` (run with console rights). Storing a console command also needs `mygui.command.console`.
  A button may chain up to 8 commands (`more`); `GuiDiff.tuple` covers the whole chain, so a changed chain is rechecked against the creator's rights. `open_url` stores a validated http(s) link, the server sends it only after a click and the client always asks.
  The client sends the command text only on save
  (`editor.commit`), and only players with `mygui.creator` may save command text. The server checks it
  then against the creator's rights, stores it in its own GUI
  copy, and at click time checks the clicker: `player` mode against the command's permission, `console`
  mode against the button's required permission. The server runs only stored commands, so the client
  never decides what runs on a click. `%player%` is the only placeholder.
  Players receive `PlayerView` only: `gui.open` keeps `type` and `confirm` on every action, and the
  target id on an `open_gui` button the player may follow, and strips everything else (`Action.forPlayer`, `PlayerView`). Error messages name a command or template only to creators.
  `editor.load` still sends the full GUI.
- **Inputs**: a command or feedback text reads a slider, toggle or text field through `{input.<elementId>}`. `Action.forPlayer` lists those ids in `inputs`,
  the client sends their values with `gui.click`, and the server checks each with `InputRules` against its stored GUI and inserts the rewritten value. Free text never
  reaches a command, also not from a hand-edited file, and `actions.yml` templates can't read fields. `GuiDiff.tuple(gui, element)` includes the rules of the fields it reads, so widening one
  passes the rights check again. In display texts the client fills `{input.<id>}` itself. See "Eingaben" in `docs/ARCHITEKTUR.md`.
- **Value catalog**: what the editor offers to insert comes from `ValueCatalog` plus `catalog` in `editor.list.result`. It only offers: saving is checked as before. Built-in names are translated in the client,
  so the catalog carries only list columns (`DataSource.columns`) and `papi.allow` entries. See "Einfügbare Werte im Editor" in `docs/ARCHITEKTUR.md`.
- **Element state**: `bind.selected`, `enabled`, `variant` and `count` are set by `PlayerView`. Colors resolve player override → selected → variant → element style → default. `enabled` fails closed and `resolveClick` refuses it. A `whenDenied` button passes on to the rights check, so its message says why. A new live field needs `addLiveFields`, `signature` and `PlayerGuiScreen.applyValues`.
- **Unsaved input**: a bound field gets its value again with any change to the element. `FieldEdits` keeps unsent input until a click sends it, so don't write to `state.sliders`, `toggles` or `inputs` from an update without asking it.
- **Stacks**: `StackLayout` runs in `PlayerView` after everything that can remove an element, so clients only get finished rectangles. `parent` still means scroll only.
- **Fragments**: `GuiFragments.resolve` runs before the hash in `GuiBundleCheck.prepare`, and everything after it sees a plain GUI. `GuiBundleCheck` is what `install` and `testkit` share, so add a new file check there.
- **Plugin API**: plugins get `MyGuiApi` from the Bukkit `ServicesManager` (`softdepend: [MyGUI]`) and register a namespace (`ExtensionRegistry`, `ServerApi`, main thread only). They add `call` actions, `{ext:ns.key}` values and lists, and open GUIs with `{param.x}` values that only the server holds. Commands never read params or plugin values, and `bind.visible` fails closed and is checked on the click too.
  Plugins ship GUIs through `installGui`: `editPolicy` decides what an admin may change, `ProvidedGuiMerge` keeps only released changes on an update, and `violations` checks each save. The policy always comes from the plugin's file, never from a client. A zone can't release `layout`, and `custom_` is reserved for admin elements. `PluginDisableEvent` removes everything of that owner. See [docs/PLUGIN_API.md](docs/PLUGIN_API.md).
- **GUI access**: who may open a GUI is stored server-side in `guis/<id>.meta.json` and changed through
  `editor.access` or `/mygui access`. Both need `mygui.manage`. Saving a GUI's design never changes its access.
- **Versions**: saving creates a new version under `versions/<id>/` and does not change what players see.
  Releasing writes `guis/<id>.json`. `/mygui open` and `open_gui` always open the released version.
  Old versions are view-only (`mygui.versions`).
- **Stored data survives failures**: write server files through `AtomicFiles`. In `VersionStore`, wrap changes in
  `keepingIndexOnFailure` and delete version files only after the new index is written. A broken file is reported
  and left in place, never overwritten, and it never stops other files from loading.
- **Files can be edited by hand**: admins change `guis/<id>.json` directly, and such a GUI loads even with
  validation problems. So code that reads a GUI can't assume the validator passed. `GuiCodec.copy` fills in null
  fields, but null list entries stay. Note that `List.of(...).contains(null)` and `Set.of(...).contains(null)`
  throw an NPE, so check for null first.
- **Errors are translation keys** (`mygui.error.*`, `mygui.validation.*`) with arguments, so client and
  server can show them in the player's language. The validator is shared: the client marks problems on
  elements, the server rejects anything with problems.
- **One painter**: `GuiPainter` draws GUIs for both the player view and the editor canvas, so the
  editor preview is exact. Colors resolve through `StyleResolver` (player override → element style →
  type default).
- **Editor state**: every change goes through `EditorState`. Call `checkpoint()` before a change (once
  at drag start, once per edited field), then `revalidate()`. Undo uses JSON snapshots.
- **Editor inspector**: `EditorScreen.inspector(build)` runs twice with the same layout code, once to
  create `EditBox` widgets and once to draw labels and buttons. Keep both passes identical; structural
  changes set `inspectorDirty` instead of touching widgets directly.
- **Paper quirk**: Paper silently drops plugin messages for channels the client hasn't registered,
  and Fabric registers too early for Paper to notice. `PaperBridge.ensureChannel` adds the channel
  after a valid `hello`. Don't remove it.

### Minecraft 26.x API notes

26.x is unobfuscated (Mojang names, no mappings) and differs a lot from older releases:

- Screens: `minecraft.gui.setScreen(...)` / `minecraft.gui.screen()` (no `Minecraft.setScreen`).
- Rendering: `GuiGraphicsExtractor`, `extractRenderState(...)`, `extractBackground(...)`;
  `g.nextStratum()` draws on top. `ResourceLocation` is now `Identifier`.
- Input is SDL3: `InputConstants.KEY_*` are scancodes, `MOUSE_BUTTON_LEFT = 1`, `RIGHT = 3`. Use
  `KeyEvent.shortcutKey()` (layout-aware keycode, lowercase ASCII for letters) for Ctrl shortcuts and
  the helpers `isEscape()`, `isLeft()`, `isCopy()`, `hasControlDown()` and so on.
- When unsure about a signature, check the jar with `javap` instead of guessing:
  `~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/`.

## Build and test

Requirements: JDK 25. Gradle 9.8.2 comes through the wrapper.

```
./gradlew build          # all modules, all JUnit tests, checkLang
build_all.bat            # Windows: same build, then copies the jars to JARS/Client and JARS/Server
```

- `./gradlew build` must stay green before you call a change done. If you can't run it, say so.
- [docs/TESTING.md](docs/TESTING.md) holds the quality promise and which test proves which part of it.
  Keep it in sync.
- `checkLang` fails the build when the language files differ in keys or arguments, a `mygui.*` key in the
  code has no text, a permission constant is missing from `plugin.yml` or a template in `actions.yml` is incomplete.
- JaCoCo fails the build below `coverageFloor` in `build.gradle`. Raise those values after adding tests, never lower them.
- Unit tests cover pure logic in the three core modules. Put new logic there when you can, so it stays testable.
  `server-core` tests use `TestServer` and `FakePlatform`, which records logged failures in `severe`.
- **A bug fix comes with a regression test.** A new client message needs a row in `PermissionMatrixTest` and
  `ProtocolFuzzTest.SERVERBOUND`. A new schema needs `common/src/test/resources/schema/vN.json`.
  The tests fail until these exist.
- Real systems: `.\test-env\run.ps1 smoke` (Purpur without a client) and `e2e-full` (Purpur plus the scripted
  client test `MyGuiE2E`, which opens a game window). `release-check` runs both after the build, and it has to pass
  before a release. They only touch `test-env/`.
- Most of the editor UI has no automated test. It is checked by hand with the Fabric client
  (`./gradlew :client-mc26:runClient` or the maintainer's Modrinth profile) joined to a Paper/Purpur server with
  the plugin. Singleplayer has no plugin, so `/mygui` doesn't exist there. When a change is only unit-tested or
  only compiled, say that it still needs an in-game check.
- A local Purpur 26.3 server lives in `../Plugins/server`. **Never start or modify it.** Use `test-env/`.

## Code conventions

- Match the surrounding code: modern Java (records, switch expressions, pattern matching), compact
  methods, Groovy Gradle scripts, no new dependencies unless clearly needed (Gson comes from
  Minecraft and Paper, so it's `compileOnly`).
- Code, comments and Javadoc are in **English**. They are short and explain *why* or *what something
  is for*, not what the next line does. Older code still has German comments; translate them when you
  touch that code anyway, but don't rewrite files just for that.
- **Every user-visible text goes through translations.** Client: `Tr.c(...)` / `Tr.s(...)` with keys in
  both lang files. Paper chat: `Messages` with keys in both properties files. Key scheme:
  `mygui.<area>.<element>[.<state>]`. German uses "du". Buttons start with a verb. Error messages say
  what happened and what to do. Confirmations name the action ("GUI löschen" / "GUI behalten", not
  OK/Cancel). Check that long German texts still fit (`Ui.clip` adds "…" and a tooltip).
- Editor colors, spacing and sizes come from `Theme` tokens, not hard-coded values. Colors are set at runtime from
  `ThemePalette` presets, so every new color needs a value in all presets. Editor screens call `EditorLook.enter(this)`
  first in `init()` and implement `EditorLook.Styled`.
- Motion: no animation on keyboard actions or selection. Short feedback on press, toasts slide in
  150 ms with ease-out.
- Security is not optional: validate every incoming field, keep the limits in `Limits`, build file
  names only from validated IDs or hex hashes, re-encode uploaded PNGs, re-check permissions on every
  editor request.
- When the protocol, data model, commands or permissions change, update `docs/ARCHITEKTUR.md` and the
  README in the same change. Protocol changes that break old clients need a bump of
  `Protocol.VERSION`; data model changes need `GuiDefinition.SCHEMA` plus a step in `SchemaMigrator`.

## Data

- Don't commit build output (`build/`, `dist/`, `JARS/`), `run/` folders, logs or server files.
- The client writes `.minecraft/mygui-cache`, `mygui-drafts`, `mygui-exports`, `mygui-images`, `mygui-blocks`, `config/mygui-editor.json` and `config/mygui-keys/<serverId>.json` (personal menu keys for one server, and which "G closes" hints it showed). The server writes
  `plugins/MyGUI/guis` (released GUI JSON plus `<id>.meta.json` with access rules), `versions/<id>/`
  (history; saving is not releasing), `providers` (`<id>.base.json` and `<id>.meta.json` for GUIs a plugin ships), `look/<id>.json` (alias, group, server-default design), `groups.json`, `textures`, `players`, `actions.yml`, `server.json` (the id personal menu keys are stored under) and `keys/` (one file per menu key). Don't commit any of them.

## Git

- Work on `main` unless the maintainer asks for a branch. Commit only when asked.
- Commit messages are in English: a short imperative subject in sentence case, no prefix (for example
  "Fix plugin messages being dropped by Paper"). Add a body that explains what changed and why when
  the change isn't trivial.
- Stage specific files rather than `git add -A`, so stray local files don't slip in.
- `.gitattributes` keeps LF in the repo and CRLF for `.bat` files. Don't fight it.

## Subagents (Claude models)

If you are a Claude model and need a better overview of one area of the codebase (for example "how
does saving work", "where is snapping"), you may hand the exploration to a subagent. This is
optional. If you do, use **Haiku 5.5 or newer at effort medium**, always Haiku. Use another model or
another effort level only when the maintainer explicitly asks for it.

## Working with the maintainer

The maintainer usually writes in German. Answer in the language they use. Code, comments and commit
messages stay in English. User-facing texts exist in both languages through the translation files,
and `docs/ARCHITEKTUR.md` is in German.
