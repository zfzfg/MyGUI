# MyGUI plugin API

Your Paper plugin can ship finished GUIs in its jar and add its own values, lists and button functions to them. You decide which parts an admin may change in the editor, and your plugin's updates keep those changes and replace everything else.

A complete, short example is [`test-env/sample-plugin`](../test-env/sample-plugin). `.\test-env\run.ps1 release-check` runs it on a real server, so it stays correct.

## Setup

MyGUI doesn't publish to a public repository yet. Build the API into your local Maven repository:

```
./gradlew :api:publishToMavenLocal
```

Compile against it, but don't bundle it. The MyGUI plugin provides these classes at runtime:

```groovy
repositories { mavenLocal() }
dependencies { compileOnly 'io.zfzfg.mygui:mygui-api:0.1.0' }
```

For Maven, use `<scope>provided</scope>`.

`MyGuiApi.API_VERSION` is the version you compiled against, because Java copies the constant into your plugin. `api.apiVersion()` says what the server runs.

In `plugin.yml`, a soft dependency makes your plugin load after MyGUI and lets it see the API classes:

```yaml
softdepend: [MyGUI]
```

## Keep running without MyGUI

Put everything that names an API class into its own class, and load that class only when MyGUI is enabled. Otherwise your plugin fails with `NoClassDefFoundError` on servers without MyGUI.

```java
// SamplePlugin: safe to load without MyGUI
if (getServer().getPluginManager().isPluginEnabled("MyGUI")) {
    gui = new DemoGui(this);
    gui.start();
}
```

```java
// DemoGui: only loaded when MyGUI is enabled
var registration = plugin.getServer().getServicesManager().getRegistration(MyGuiApi.class);
if (registration == null) return;
MyGuiApi api = registration.getProvider();
```

## Register first, install last

```java
GuiExtension extension = api.register(plugin.getName(), "demo");
extension.action("bump", new ActionInfo("Open crate", "Counts a click", null), this::bump);
extension.values(new Values());
extension.list(new Items());
InstallResult result = extension.installGui(json, plugin.getPluginMeta().getVersion());
```

`extension.texture(png)` stores an image and returns its hash for `style.icon`, `background.texture` or `bind.icon`. Store the texture before `installGui` when `style.icon` or `background.texture` uses its hash: `installGui` rejects the file with `texture_missing` while the hash is not stored yet. A `bind.icon` hash resolves only when a player opens the GUI, so that texture only needs to be stored before then. `texture` throws `IllegalArgumentException` for a rejected PNG and `UncheckedIOException` when storing fails.

`installGui` validates the file against what is registered at that moment. A GUI that uses `demo:bump` or `{ext:demo.clicks}` is rejected if the action or values aren't registered yet. Only links to other GUIs in your namespace may point at pages you install afterwards.

`pluginVersion` (the second argument, usually `plugin.getPluginMeta().getVersion()`) is stored as `pluginVersion` in `providers/<id>.meta.json` when a new provider version is saved, and it names the version in the version history message `Update from <owner> <version>`. A null version or one containing a control character (below U+0020 or U+007F) is replaced by `?` before it is stored. That history message is clipped to 100 characters, so the end of a long version can be cut off there; the stored provider version keeps the full sanitized text.

One exception: reinstalling the identical file returns `UNCHANGED` without the registration check. The bundle and `access` checks still run first, but validation against the actions, values, lists and stored textures registered now is skipped. A plugin that re-registers without an action or value and reinstalls the same file therefore keeps the old GUI live: its `call` buttons report the action missing and its `{ext:…}` values show as placeholders. `GuiCheck` has no stored file to compare against, so it still names the missing declaration for such a file. `SKIPPED` goes further: while `providers.skip-install` names your plugin, `installGui` returns `SKIPPED` without checking the file at all — before the bundle, `access` and validation checks — so even a null, invalid or access-broken file returns `SKIPPED` silently.

- **Owner:** pass your plugin's exact name. A null or blank owner throws `IllegalArgumentException` before namespace validation. MyGUI removes the registrations when the plugin with that name is disabled, and `providers.skip-install` matches it too.
- **Namespace:** `[a-z0-9_]{1,16}`, and another owner can't take it. Registering the same namespace again with the same owner replaces the earlier registration. On the stale (replaced or closed) handle, `namespace()` still returns the namespace from any thread, and `close()` on the main thread is a no-op that can't remove its successor; the other handle methods (`action`, `asyncAction`, `values`, `list`, `texture`, `fragment` and `installGui`) throw `IllegalStateException`.
- **Disabling:** you don't have to clean up. Installed GUIs stay. Plugin values show as their placeholder again, lists are empty, and `call` buttons report that the action is missing until the plugin is back. Players without `mygui.creator` see a generic error.

### Actions

A button with `"type": "call"` and `"ref": "demo:bump"` runs your handler. The id matches `[a-z0-9_]{1,32}`. Ids are unique per extension across `action()` and `asyncAction()`: registering the same id twice, in either order, throws `IllegalArgumentException`, and the first registration stays. A null `ActionInfo` or a null handler throws `IllegalArgumentException` for `action()` and `asyncAction()` alike. A null or malformed id also throws `IllegalArgumentException` for both.

`ActionInfo(label, description, permission)` is what the editor shows. A null `label` is shown as the action ref, and a null `description` is omitted in the editor. The `label` and `description` are editor catalog texts: each non-null text is cut at 256 characters before it is sent, so keep them short. The null handling above is unchanged: a null `label` falls back to the action ref and a null `description` is omitted. The whole catalog travels in the editor list packet; a catalog with very many entries can still exceed that packet, and if it exceeds the client-bound limits, it is dropped with a warning. A click runs the handler only when the clicker has both permissions that are set: the `ActionInfo` permission and the button's own `permission` from the GUI file. A null or blank `ActionInfo` permission counts as none, so anyone with access to the GUI may click unless the button sets its own permission. The button's own `permission` is trimmed and lowercased before it is stored, must then match `[a-z0-9._-]{1,128}` with no wildcards, and a blank node counts as none, so `" Demo.Use "` counts as `demo.use` while `demo.*` or a 129-character node is rejected by `installGui` and named by `GuiCheck` as `mygui.validation.permission`. A creator who adds the action to a button needs the `ActionInfo` permission or, when that permission is null or blank, `mygui.command.console`; the creator does not need the button's own permission.

A `call` button that the clicker may not run — because the action is not registered, or because the clicker lacks the `ActionInfo` permission or the button's own `permission` — is denied. Its `whenDenied` field decides what that player sees: by default (or with `"normal"`) the button stays visible and clickable, so the click explains why it was refused; `"disabled"` greys it out and the click is refused, so your handler does not run; `"hidden"` removes it from the player's view entirely. Only `normal`, `disabled` and `hidden` are valid (an omitted or blank field counts as `normal`); matching trims whitespace and ignores case, so `" HIDDEN "` counts as `hidden`; any other value fails `installGui` and is named by `GuiCheck`.

```java
private ClickResult bump(ClickContext click) {
    String crate = click.args().get("crate");
    if (crate == null || !CRATES.containsKey(crate)) return ClickResult.error("This crate doesn't exist.");
    count(click.player(), crate);
    api.refresh(click.player());
    return ClickResult.ok();
}
```

`ClickContext` holds `player`, `guiId`, `elementId`, `params`, `row`, `inputs` and `args`. All four maps are unmodifiable copies of the maps passed in, so `put` on any of them throws `UnsupportedOperationException`; the same holds for `ValueContext.params`. `elementId` is the clicked element's id from the GUI file outside a list; for a list-row click it is the generated id of the row copy the player saw, not the row template's element id. All four maps use bare keys, without the placeholder prefix: `params` keys are the bare parameter names (no `param.` prefix), `row` keys are the bare column names (no `row.` prefix), `inputs` keys are the bare element ids (no `input.` prefix), and `args` keys are the bare argument names. The button's `args` may read `{row.x}`, `{param.x}` and `{input.x}`, nothing else. An `args` map holds at most 16 entries. Each key must match `[a-z0-9_-]{1,32}`, and each value must be non-null, at most 256 characters and without control characters. `arg(name)`, `requireArg(name)` and `intArg(name)` read `args`. `requireArg` throws when the value is missing or empty, which is a mistake in the GUI file: the player sees a generic error and the log names the button.

`args` values have placement limits. `{row.x}` is allowed only on a button in a list row template; anywhere else the file is rejected (`mygui.validation.placeholder_row_outside`). `{input.x}` may name only a `slider`, `toggle` or `text_input` outside a list: an unknown field is rejected (`mygui.validation.input_unknown`) and a field inside a list is rejected (`mygui.validation.input_in_list`). A `call` may read a free-text `text_input` (`inputType: text`), unlike a command; it still receives only the checked value below.

`ClickContext.inputs` holds only the fields the clicked action reads through its commands, its `feedback` or its `call` `args` — at most eight distinct fields. A field named only in `confirm`, `confirmYes` or `confirmNo` is display-only: the client fills it into the dialog itself, the server does not send its value with the click, it is not in `inputs`, and it does not count toward the eight. If an `args` value reads the same field, it counts and is sent like any other read field.

The values are canonical `InputRules` results, not the raw strings the client sent: `007` arrives as `7`, a toggle as exactly `true` or `false`, free text cleaned of formatting codes and control characters. A player field (`text_input` with `inputType: player`) is accepted only when the name matches `^[a-zA-Z0-9_]{1,16}$` and that player is online; otherwise the click is refused and the handler does not run. A read field that is inside a list, not in the player's last sent view (hidden or removed by `bind.visible`), or greyed out by `bind.enabled` breaks the click before the handler runs, whatever a modified client sends. A missing `{row.x}` column or `{param.x}` key in an `args` value fills as empty text; a missing or unknown `{input.x}` breaks the click instead, because no checked value was read for it.

| Result | Effect |
|---|---|
| `ok()` or `null` | Nothing more. The button's `feedback`, `cooldown` and `closeAfter` apply. |
| `toast(text)` | Shows the text, and the button's `feedback`, `cooldown` and `closeAfter` also apply. |
| `error(text)` | The action counts as not done: the text shows, with no cooldown and no feedback. |
| `fieldError(elementId, text)` | Like `error` (no cooldown and no feedback), and it also marks that field when the action reads it. The field keeps what the player typed. `elementId` must not be null (`NullPointerException`) or blank (`IllegalArgumentException`); both throw at construction. |
| `close()` | Closes the GUI, and the button's `feedback` and `cooldown` also apply. `closeAfter` adds nothing, because the GUI is already closed. |
| `open(guiId, params)` | Opens that GUI after its normal access check. On success the button's `feedback` and `cooldown` also apply, but `closeAfter` does not close the GUI just opened. Params that break the limits show a generic error and go to the log. A null `params` map counts as empty. `guiId` must not be null (`NullPointerException`) or blank (`IllegalArgumentException`); both throw at construction. |

An `error`, a `fieldError`, bad params for `open` and a failed `open` start neither feedback nor cooldown.

MyGUI doesn't translate your texts. GUI texts are also a single language. Plugin texts — the `toast`, `error` and `fieldError` texts of a `ClickResult` and `api.toast` — are shown untranslated, but formatting codes (`§` and `&` colours) and control characters are removed first and the result is cut at 256 characters, so Bukkit colour codes never reach the player. A null toast text shows nothing; a null `error` or `fieldError` text shows as empty.

For work that takes longer than a tick, register with `asyncAction(id, info, handler)`. The handler starts on the main thread and returns a `CompletableFuture<ClickResult>`, which may complete on any thread. Returning `null` instead of a future counts as `ok()` at once, with no greyed button and no waiting: the button's `feedback`, `cooldown` and `closeAfter` apply right away. If you need an immediate answer, return a completed future instead of `null`, for example `CompletableFuture.completedFuture(ClickResult.ok())`. Until a returned future completes or times out, a second click is refused, also after the GUI was closed and opened again. The pending button is greyed out, but a GUI reopened in the meantime is not greyed at first; the greying is applied by the next refresh rebuild. After 30 seconds the player is told it failed. A later answer is dropped, and so is one that arrives when the player has left the GUI. Your work runs on regardless, so don't rely on the answer to finish it.

### Values

`{ext:demo.clicks}` asks your `ValueSource` with the key `clicks`. The player in the context may be null when the server resolves a title without a viewer, for example in the console menu-key summary, so your source must tolerate a null player. `ValueContext.params` is an unmodifiable copy of the map passed in, so `put` on it throws `UnsupportedOperationException`. Returning `null` keeps the placeholder visible, and so does a `RuntimeException`, a `LinkageError` or a `StackOverflowError`, which is logged at most once a minute. Other `Error`s, such as an `AssertionError`, are not caught and propagate. `catalog()` lists what the editor offers, with a label and a sample for the preview. Those `label` and `sample` texts are catalog texts too: each non-null text is cut at 256 characters before it is sent, so keep them short (see Actions above). If `catalog()` returns `null` or throws a `RuntimeException`, fails with a `LinkageError` or throws a `StackOverflowError`, the editor offers no values for your namespace and the server logs a warning; other namespaces are unaffected. An entry's key is the bare key (`clicks`) or the full form for your own namespace (`ext:demo.clicks`); a bare key is offered as `ext:demo.clicks`. Null entries, entries with a null key, another namespace such as `ext:other.clicks`, or bad syntax are silently left out, while a null label falls back to the full key and a null sample is omitted. Writing `demo.clicks` is neither form: the server treats it as a bare key and offers `ext:demo.demo.clicks`. A later `values(...)` call replaces the source, and `values(null)` replaces it with none: `{ext:…}` values then show as their placeholders again, and the editor catalog entries for this namespace disappear.

The GUI `title`, an element's `text`, `tooltip` and `placeholder`, a list's `emptyText`, a button's `confirm`, `confirmYes`, `confirmNo` and `feedback`, and `bind` can read `{ext:…}` and `{param.…}` values. Commands can't read `{ext:…}` or `{param.…}`: saving rejects that, and the click refuses it for hand-edited files. `{papi:…}` in a `run_player` or `run_console` command or in its `more` chain is likewise rejected at install and by `GuiCheck`: `GuiCheck` names it `mygui.validation.placeholder_unknown`, and on a server it is `mygui.validation.papi_missing` when PlaceholderAPI is unavailable, `mygui.validation.papi_not_allowed` when `papi.allow` disallows it, and `placeholder_unknown` even when allowed, because a command never fills a `{papi:…}` value. `{papi:…}` in `feedback` and other display texts passes instead, subject on a server to PlaceholderAPI availability and `papi.allow`. The `{ext:…}` and `{param.…}` names inside `confirm`, `confirmYes`, `confirmNo` and `feedback` are checked at install like in a label: an `{ext:…}` whose namespace is not known (in `GuiCheck`: not your own namespace, declared with `values()`) is named (`ext_unknown`), and a malformed `{param.…}` key is named (`placeholder_unknown`), as is a bogus generic key. What still passes to runtime is an unknown key inside a known namespace — `{ext:demo.nope}` stays literal when your source returns nothing for it — and a well-formed `{param.…}`, which resolves to empty when the GUI was opened without that parameter.

### Lists

`"list": { "emptyText": "No tasks yet" }` shows a text while the list has no rows. The text may read values, but no `{row.x}`.

Row template elements belong to their `scroll` through `parent`. When an element sets `parent`, it must name an existing `scroll` element, and a `scroll` element itself must carry no `parent`. Any other target — another element type or a missing element — or a `parent` on a `scroll` element makes `installGui` return `REJECTED` and is named by `GuiCheck` as `mygui.validation.scroll_parent`.

`"slots": 36` makes a fixed grid: always that many rows, and each data row goes to the position in its `slot` column. Free slots stay empty and can't be clicked. `slots` can't exceed `limit`. A row without a usable or free slot is left out and logged at most once a minute per source and kind.

A list's `limit` must be 1 to 100, its `rowHeight` 6 to 120, and its `columns`, when set, 1 to 32. When `columns` exceed 1, `columnWidth` is required and must be within 1 to 512; a `columnWidth` given otherwise must also be within 1 to 512. Install rejects values outside these ranges.

A `DataSource` name must start with `<namespace>-`. A null `DataSource`, or a source whose `name()` is null, throws `IllegalArgumentException`. A name that is not a valid id (`[a-z0-9_-]{1,32}`) or does not start with `<namespace>-`, so a foreign name, also throws `IllegalArgumentException`. Registering the same list name again replaces the previous `DataSource` instead of throwing. Override `fetch(ValueContext, limit)` when rows depend on the GUI's parameters. Otherwise `fetch(UUID, limit)` is enough, but it must exist either way. `columns()` tells the editor which `{row.x}` to offer. By default it returns `rank`, `name` and `value`. If `columns()` returns `null` or throws a `RuntimeException`, fails with a `LinkageError` or throws a `StackOverflowError`, the editor offers no row keys for that source and the server logs a warning; other sources are unaffected. Invalid column names are dropped. A `null` entry in `columns()` is filtered out individually, like an invalid name, without a warning, and the other columns are still offered. If `fetch` returns `null` or throws a `RuntimeException`, fails with a `LinkageError` or throws a `StackOverflowError`, the player sees an empty list — the list's `emptyText` if one is set — and the GUI stays whole. Other `Error`s are not caught and propagate. A throw also logs a warning naming the source (`Data source <name> failed: …`), at most once a minute per source and kind; returning `null` shows the empty list without that warning. A `null` row in the returned list is skipped and the remaining rows shift up (in a `slots` grid each remaining row still goes to its `slot` column). Inside a row, entries with a `null` key or a `null` value are dropped and the other entries are kept. Either way the GUI stays whole.

The server itself provides `online_players`, `top_kills`, `top_deaths`, `top_play_time` and `top_jumps`. A GUI may use those names without your plugin registering them, and `GuiCheck` accepts them without a `lists(...)` declaration. Your own sources still need the declaration in `GuiCheck`, and unknown sources are still named.

MyGUI copies the rows when it builds a view. A click reads that copy, so `ClickContext.row` holds what the player saw.

### Parameters and opening

```java
OpenResult result = api.open(player, "demo-panel", Map.of("crate", "alpha"));
```

Parameters live only on the server, and no client packet can set or change them. Texts read them with `{param.crate}`, and an unknown key is empty. `open_gui` buttons pass the current parameters on, so tabs work without extra code. `hasMod(player)` says whether the player's client has a compatible MyGUI mod; without it, no GUI can open. A null `params` map counts as empty, for `api.open` and for `ClickResult.open` alike. `ClickResult.open` copies the map when it is created, so changing your map afterwards does not change what opens. `open` validates the parameters first: when they break the limits it throws `IllegalArgumentException` before any `OpenResult` is returned, also when the result would otherwise be `NO_MOD`, `NOT_FOUND`, `NOT_RELEASED` or `NO_PERMISSION`. Otherwise the result follows this order: `NO_MOD` → `NOT_FOUND`/`NOT_RELEASED` → `NO_PERMISSION` → `OK`. It sends no chat message for any non-`OK` result, so telling the player is the caller's job — except for the oversized `NOT_FOUND` case below, where the player has already received an error packet. `NOT_FOUND` also covers a GUI that exists in the versions but was never released when the player does not hold `mygui.versions`; only a player with that right gets `NOT_RELEASED` for the same GUI. It also covers a released GUI the player may open whose `gui.open` packet exceeds the client-bound limits: nothing opens in that case, and the player has already received an error packet instead of the GUI. A null or blank `guiId` does not throw either: after the parameter check it returns `NOT_FOUND` for a player with the mod (a player without the mod still gets `NO_MOD` first), unlike `ClickResult.open`, where a null or blank id throws at construction.

`refresh(player)` and `refreshGui(guiId)` rebuild open GUIs on the next tick and send only what changed. `refreshGui(null)` is a no-op on the main thread, but still throws `IllegalStateException` off the main thread. `close` and `toast` do what they say. A null `player` throws `NullPointerException` for `hasMod`, `open`, `close`, `refresh` and `toast`; for `open` that happens after the parameter check, so parameters that break the limits throw `IllegalArgumentException` first.

## The GUI file

It's the normal GUI JSON, with `editPolicy` and the optional `access` at the top level:

```json
{
  "schema": 9,
  "id": "demo-panel",
  "title": "Crate {param.crate}",
  "size": { "w": 220, "h": 150 },
  "access": { "mode": "all" },
  "editPolicy": {
    "gui": ["title", "background"],
    "defaults": ["style"],
    "elements": { "crate_label": ["text", "style", "layout"] },
    "zones": ["admin_area"]
  },
  "elements": [
    { "id": "crate_label", "type": "label", "text": "Crate: {param.crate}", "rect": { "x": 8, "y": 8, "w": 100, "h": 10 } },
    { "id": "admin_area", "type": "panel", "rect": { "x": 8, "y": 82, "w": 204, "h": 60 } }
  ]
}
```

- **`id`** must start with `<namespace>-`.
- **`schema`:** Exported files carry `"schema": 9`, so ship `9` in new files. A missing `schema` counts as a schema 0 draft, and a missing or older schema (`1` to `8`) is migrated to `9` on install. A newer schema makes `installGui` return `REJECTED` with `The file needs a newer MyGUI: this server reads schema 9 and older`, and `GuiCheck` names the same problem.
- **`$schema`:** `docs/mygui-gui.schema.json` gives you completion and checks in your editor. It is generated from the model, for the current schema.
- **`include`** puts shared pieces in place, see [Fragments](#fragments).
- **`access`** is applied only on the first install and only if no access rule exists yet. Modes are `all`, `admin` and `permission` (with `"permission": "your.node"`). The mode must match exactly `all`, `admin` or `permission`, with no trimming or case-folding, so `"ALL"` or `" all"` is rejected. For `permission`, the node is trimmed and lowercased and must then be a valid node of at most 128 characters (`[a-z0-9._-]{1,128}`), so `" Demo.Use "` counts as `demo.use`. `all` and `admin` ignore a `permission` field. A non-object or null `access`, an unknown or missing mode, and `permission` without a usable node make `installGui` return `REJECTED` (`Invalid access`) and make `testkit` name the same problem. Adding or changing it in later file versions has no effect on the stored rule, even when the first version had no `access` block: an update never touches it. Afterwards the only later change is the admin rule set by `/mygui access` or `editor.access`. Without `access` on the first install, the default applies: `mygui.use.<gui>` or `mygui.use.*`.
- **`type`** on an element must be one of `panel`, `label`, `button`, `image`, `toggle`, `slider`, `text_input`, `item`, `scroll`, `progress`. An unknown value is refused at decode (`mygui.error.json_invalid: type`) by `installGui` and by `GuiCheck`. A missing type — a `null` type in the decoded GUI, for example `"type": null` — is named `mygui.validation.element_type` by `installGui` and by `GuiCheck`.
- **`action.type`** on a button must be one of `open_gui`, `close`, `open_url`, `run_player`, `run_console`, `call`. An unknown value is refused at decode (`mygui.error.json_invalid: type`) by `installGui` and by `GuiCheck`. A missing type — a `null` type in the decoded GUI, for example `"type": null` inside `action` — is named `mygui.validation.action_type` by `installGui` and by `GuiCheck`.
- **`ref` and `command` on a `run_player` or `run_console` button:** set exactly one of them — `ref` for an `actions.yml` template or `command` for free text (a blank value counts as unset). Both together makes `installGui` return `REJECTED` and is named by `GuiCheck` as `mygui.validation.command_one`; neither is named `mygui.validation.action_ref`. A `call` button must carry no free-text command in `command` or `more` at all, otherwise the same `mygui.validation.command_one` is named. A template (`ref`) can't carry a `more` chain (`mygui.validation.chain_template`); `more` chains only free-text `command`s. In a free-text `command` and in each `more` entry, `%player%` is the only allowed `%word%` placeholder: any other, such as `%name%`, is named `mygui.validation.command_placeholder` (a bare `%` as in `100%` is fine). A free-text `run_console` also needs a non-blank button `permission`; without one it is named `mygui.validation.permission_required`. A `run_console` that uses a `ref` template needs no `permission` for this check, because the template brings its own rules from `actions.yml`.
- **`rect`** is required on every element: `w` and `h` at least 1, `x` and `y` at least 0, the right edge (`x + w`) within the GUI width and the bottom (`y + h`) within the GUI height. The only exception is the bottom of a child of a `scroll`: it may reach a bottom of 1024 instead of the GUI height, while its right edge still stays within the GUI width. Anything else makes `installGui` return `REJECTED` and is named by `GuiCheck` as `mygui.validation.outside`.

### `editPolicy`

Without an `editPolicy`, or with empty lists, the server refuses every change an admin tries to save, and the editor does not open. Creators can still set the pixel design for themselves or as the server default. That choice is stored beside the GUI, so an update of your file does not clear it and you do not have to release `background` or `style` for it. You do not need to ship an empty `editPolicy` for that: if you omit it, the server fills in an empty one, which behaves like empty release lists. Ship an `editPolicy` only to release groups or zones.

| Field | Meaning |
|---|---|
| `gui` | GUI properties: `title`, `background` |
| `defaults` | Groups for every element without its own entry |
| `elements` | Element id to groups. An entry **replaces** `defaults` for that element, it doesn't add to them. |
| `zones` | Elements whose rectangle may receive elements an admin adds |

| Group | Fields |
|---|---|
| `text` | `text`, `tooltip`, `placeholder` |
| `style` | `style` |
| `layout` | `rect` |
| `sounds` | `hoverSound`, `clickSound` |
| `anim` | `anim` |
| `hide` | `hidden` |

Everything else can't be released: `action`, `bind`, `list`, `stack`, `stackIn`, `type`, `id`, `parent`, element order, GUI `size` and `refresh`. The function stays with your plugin. The server ignores an `editPolicy` a client sends and always uses the one from your file.

Group names and element references in `editPolicy` are bundle-checked. `gui` may hold only `title` and `background`. `defaults` and every `elements` entry may hold only `text`, `style`, `layout`, `sounds`, `anim` and `hide`. Every `elements` key and every `zones` entry must name an element of the GUI. An unknown or null group, or a name with no matching element, makes `installGui` return `REJECTED` and is named in the result's problems, for example `editPolicy.gui names an unknown group: bogus` or `editPolicy.zones names an unknown element: nope`. `GuiCheck` names the same problem.

An element's `group` needs no release: admins can always change it without any `editPolicy` release for it, because it only groups elements for selection in the editor. Players never see it: the player view strips `group` before sending. A GUI that releases nothing at all still has no editor, as above.

### Zones

- An admin's elements must lie completely inside a zone's rectangle.
- Their ids start with `custom_`, which your own elements can't use. A later version of your file therefore can't collide with them.
- A zone must not release `layout`, neither through its own entry nor through `defaults`. `installGui` rejects that. The server checks against your rectangle, so a moved zone would let the editor accept elements the save then rejects. If `defaults` holds `layout`, give the zone its own entry without it.
- An admin's button goes through the normal rights check on save, unlike your own elements.
- An admin's element can't be a child of one of your lists, because it would become part of the row template.

### `bind`

`bind` takes placeholder keys, without braces, and sets live state from them.

| Field | Applies to | Effect |
|---|---|---|
| `value` | slider, toggle, `text_input`, `progress` | The current value. Wins over `persist`. A toggle takes `true` or `false`. |
| `min`, `max` | slider, integer `text_input`, `progress` | The range shown to the player. |
| `visible` | any element | Shown only when the value is exactly `true` in any case. |
| `item` | `item` | Item id such as `minecraft:diamond`. |
| `icon` | `button`, `image` | A texture hash from `extension.texture(png)`. |
| `count` | `item` | Shown on the slot like in an inventory. Only whole numbers above 1 with up to 4 digits. |
| `selected`, `selectedValue` | `button`, `panel`, `image`, `item` | Marks the element as chosen when the value equals `selectedValue`, or is `true` without one. A button looks held down, with the design's accent as its edge. `style.selectedColor` adds a fill. |
| `enabled` | `button`, `image`, `toggle`, `item` | Greyed out unless the value is exactly `true`. The server refuses the click too. |
| `variant` | `button`, `panel`, `label`, `progress` | `danger`, `warning` or `success`, over `style.variant`. It colours the fill, a label's text and a bar. Anything else removes the variant. |

A `bind` field on an element type outside its Applies-to column is rejected: `installGui` returns `REJECTED` and names `mygui.validation.bind_type` with the field, and `GuiCheck` names the same problem. `selectedValue` is comparison text, not a key: it needs `selected` on the same element and at most 256 characters, otherwise both checks name `mygui.validation.bind_selected_value`.

`visible` and `enabled` fail closed: anything other than `true`, also empty or a failed source, removes or greys out the element, and it can't be clicked either. With no answer, the other fields keep what the file says. A present but invalid answer differs by field: `bind.item` is cleared when it is not a valid item id, and `bind.variant` is removed when it is not `danger`, `warning` or `success`. `bind.value` and `bind.icon` keep the authored state in that case. `bind.count` shows nothing for an invalid or missing answer; a count written in the file is never shown. `bind.min` and `bind.max` work as a pair: an unusable answer for one bound falls back to the bound written in the file for that side, and a single usable bound applies together with the authored other bound only while the resulting range stays valid (`min` below `max`). If the resulting pair is inverted or equal, or no bound is usable, both authored bounds stay in place.

One value can drive every mode button, and `gui.id` tells a tab the page it is on:

```json
{ "id": "mode_follow", "type": "button", "text": "Follow", "bind": { "selected": "ext:companion.mode", "selectedValue": "follow" } }
{ "id": "tab_tasks", "type": "button", "text": "Tasks", "bind": { "selected": "gui.id", "selectedValue": "companion-tasks" } }
```

`bind.min` and `bind.max` are for display. `{input.x}` is still checked against the range stored in the GUI, so check the value in your handler when your real limits differ.

`scroll` lists also take `columns` (1 to 32) and `columnWidth` for grids — `columnWidth` is required within 1 to 512 when columns exceed 1 — and an `item` in a row may use `{row.x}` as its id.

### Unsaved input

A live update doesn't overwrite a field the player changed and hasn't sent yet. A field the player left alone keeps following the server, and after a click that reads the field the server's value counts again. `"style": { "highlightDirty": true }` marks a button while a field it reads holds unsent input.

### Texts and dialogs

A label wraps by itself, and its rectangle's height decides how many lines fit. What doesn't fit ends in an ellipsis.

`confirm` asks before a click. `confirmDanger` shows the confirm button as dangerous. `confirmYes` and `confirmNo` replace the button texts. Without them the element's text and a neutral text are used.

### Progress bars

`{ "type": "progress", "min": 0, "max": 20, "bind": { "value": "ext:demo.health" } }`. A value outside the range is drawn empty or full. The authored `"value"` in the file (for example `"value": 15` with `"min": 0, "max": 20`) is the bar's initial fill: a valid `bind.value` answer overrides it, and with no answer or an invalid number the authored value stands. Unlike `selected` and `count`, whose file values are stripped and never shown, an authored progress value stays in the stored GUI, is checked against `min` and `max` on save, and is what the bar draws until `bind.value` answers. The bar's colour comes from `style.barColor`, then the variant, then the design's accent. `text` is shown on top.

### Stacks

A `panel` or a `scroll` without a list arranges its members one after the other: `"stack": { "dir": "column", "gap": 2, "padding": 4 }`, with `"dir": "row"` for side by side. Members name it with `"stackIn": "<id>"`, and their order is the element order. Only the position along the stack comes from there, the rest of their `rect` stays yours.

An element `bind.visible` or `whenDenied` removes leaves no gap. The server places the members for each player, so clients only get finished rectangles. Members of a `scroll` must also be its children. The file is rejected when the members don't fit a panel with all of them shown. Stacks can't be nested, and elements in a list row can't be members.

### Fragments

Pieces several GUIs share, such as a header with tabs, go into a fragment:

```java
extension.fragment("nav", readResource("mygui/nav.json"));
extension.installGui(readResource("mygui/tasks.json"), version);
```

```json
{ "elements": [ { "id": "tab_tasks", "type": "button", "text": "Tasks", "rect": { "x": 8, "y": 8, "w": 96, "h": 14 } } ], "editPolicy": { "elements": { "tab_tasks": ["text"] } } }
```

The page names it with `"include": [{ "fragment": "nav", "dx": 0, "dy": 0 }]`, up to 16 times. Fragment elements lie below the page's own and move by `dx` and `dy`. Every fragment element needs a `rect` object; `dx` and `dy` are added to the `x` and `y` of that rect, and a missing `x` or `y` counts as 0. `dx` and `dy` must be whole numbers within plus or minus 1024 (`-1024` to `1024`; an omitted one counts as 0): install rejects fractional values and absolute values above 1024. A fragment's `editPolicy` can name `elements` and `zones`; only those two are carried over, and any other fields in it are ignored. For `elements`, an entry on the page wins per element, so a fragment entry for an element the page already names is dropped. For `zones`, the fragment's zones are added to the page's zones — duplicates kept — rather than replacing them. Fragments can't include each other. Calling `fragment` again with a name you already used replaces the previous text for that name, so only the latest text is used at install; `GuiCheck.fragment` does the same in unit tests. A null or malformed fragment name, a null fragment text, or a text larger than 512 KiB throws `IllegalArgumentException`, and a refused call stores nothing.

Everything is put in place at install, so a changed fragment counts as an update of each page, and what is stored is a normal GUI. An admin's change to a piece stays on that one page.

## Updates

`installGui` compares the hash of the file text, so any change to the file counts as an update.

| Status | What happened | `version()` |
|---|---|---|
| `INSTALLED` | New GUI, stored and released as a version. | New released version. |
| `UNCHANGED` | Same file as last time. | Currently released version (0 if none is released yet). |
| `UPDATED` | Merged with the admin's changes and released as a new version. `problems` lists what was dropped. | New released version. |
| `UPDATED_WITHOUT_CHANGES` | The merged result was invalid, so your file went live. The admin's version stays in the history. | New released version. |
| `CONFLICT` | The id exists and belongs to no plugin or another plugin, or its provider files are damaged. Nothing was touched. | 0, even if a released GUI with this id is live. |
| `REJECTED` | The file is invalid, too large or lacks the namespace. Also when the GUI holds its maximum of versions with a message, in which case the update comes with a later start; when the server already holds the maximum of 512 GUIs and a new GUI is installed (`The server holds the maximum of 512 GUIs`); or when the GUI could not be stored (`Could not store the GUI: ...`). | 0, except for too many versions: currently released version (0 if none is released yet). The store-failure and maximum-GUIs causes return 0. |
| `SKIPPED` | `providers.skip-install` names your plugin. The skip check runs first, before every file check (bundle, `access` and validation), so even a null, invalid or access-broken file returns `SKIPPED` with no problems named. | 0. |

Do not read `version()` 0 as "no GUI is live": for `CONFLICT` and most `REJECTED` results a released GUI with that id can still be shown to players.

`installGui` doesn't throw for a bad file: the result and the log name the problem — except for `SKIPPED`, which is returned without checking the file at all while your plugin is listed in `providers.skip-install`, so a bad file is neither named nor logged then. `GuiCheck` has no skip-install concept, so it still reports the file problems that a skipped `installGui` never names.

What an update dropped is also shown in the editor when an admin opens the GUI, until the next update.

The merge starts from your new file. A change by an admin survives only if your new `editPolicy` releases that group and the admin really changed it compared to your previous file. Elements with `custom_` stay while they fit a zone of the new file, behind your elements. A draft is merged the same way and stays a draft, but it becomes a new draft version only when the merged draft is valid and can be stored. Otherwise the previous draft stays unchanged in the history and the update note (`mygui.update.draft_kept`) says so. Hand-edited files count as the admin's version, so only released fields survive there too. `group` is not carried over, and no update note says so: the new file's `group` wins silently on an update, even though an admin could change it freely before.

While your plugin runs:

- Admins can't delete the GUI. They can reset it to your file, which creates a new version.
- Versions built on an older file of yours can be viewed but not released, because their handlers may be gone.
- A duplicate becomes a normal GUI without a policy and shows all elements: `EditLocks.detach` clears `hidden` on every element of the copy, while the original stays unchanged.

When your plugin is gone, the locks end: admins can delete the GUI, and the server no longer checks saved changes against your `editPolicy`, so a GUI whose policy releases something can be edited again. One lock stays: a GUI whose `editPolicy` releases nothing has no editor even then. Duplicate it instead — the duplicate is a normal GUI without a policy, shows all elements because `detach` clears `hidden` in the copy, and can be edited and deleted like any other, while the original stays unchanged.

## Rules for handlers and sources

- **Main thread:** every API method except `apiVersion` and `GuiExtension.namespace()` must run on the server's main thread and throws `IllegalStateException` elsewhere. `namespace()` is callable on any thread and on a stale handle (one whose registration was closed or replaced). `close()` on a stale handle is a no-op on the main thread, but still throws `IllegalStateException` off the main thread; the other handle methods throw `IllegalStateException` when the handle is stale or the call is off the main thread. Handlers, values and lists are called there too. Do long work on another thread, in an `asyncAction` or by coming back through the scheduler to call `refresh` or `toast`. Handler calls, list fetches (`fetch`) and value calls (`value`) over 50 ms are logged: handlers with your plugin's name are logged on each slow call, list fetches by source name only are throttled to at most once a minute per source and kind, and slow value calls are throttled to at most once per minute per namespace (still with your plugin's name). `catalog()` and `columns()` calls are not timed, so a slow call there is not logged for its duration.
- **Check your own objects:** MyGUI checks that the GUI is open, the access rule, `ActionInfo.permission`, the button's own `permission` from the file, the time between clicks and the cooldown. Only you know whether this player may touch the object in `params` or `args`, so check that in every handler. Values and lists must not reveal another player's objects.
- **Free text is untrusted:** `inputs` and the `{input.x}` parts filled into `args` hold canonical checked values, not the raw text the player typed (see Actions above). Treat them as data anyway, and never build a command or a file name from them.
- **Hand-edited files:** an admin can change `guis/<id>.json` directly and such a GUI still loads, so `args` may differ from what your file says.
- **Exceptions:** a `RuntimeException`, a `LinkageError` or a `StackOverflowError` thrown by a sync handler is caught and logged, and the player sees a generic error. The same catch applies when an `asyncAction` handler throws before returning its future. A future that fails while the GUI is still open and before the 30-second timeout has expired it is the exception: any `Throwable` it fails with is caught and logged, and the player sees a generic error. If it fails after that timeout, which has already been reported to the player, or while the player no longer has the GUI open, the failure is dropped without logging and without a new message to the player. Other `Error`s, such as an `AssertionError`, are not caught for sync handlers and propagate, because the packet handling backstop catches only a `RuntimeException` and a `StackOverflowError`. Don't use exceptions for expected refusals, return `ClickResult.error` instead.

## Limits

| What | Limit |
|---|---|
| Namespace | `[a-z0-9_]{1,16}` |
| Action id | `[a-z0-9_]{1,32}` |
| GUI id, list name, parameter key | `[a-z0-9_-]{1,32}` |
| Parameters | 8 per GUI, values up to 64 characters |
| `args` | 16 per button. Keys `[a-z0-9_-]{1,32}`, values non-null, at most 256 characters and without control characters. |
| GUI title in the file | 64 characters. Longer is rejected at install. |
| Texts in the file (elements, tooltips, confirmations, feedback) | 256 characters. Longer is rejected at install. |
| `selectedValue` | Needs `selected`, at most 256 characters. Longer, or without `selected`, is rejected at install. |
| Runtime values from plugin sources and handler texts | 256 characters. Longer values are cut. |
| Editor catalog texts (`ActionInfo` label and description, `ValueInfo` label and sample) | Cut at 256 characters each before sending. A null label falls back to the action ref or the full value key, and a null description or sample is omitted. A catalog with very many entries can still exceed the editor-list packet. Keep them and the catalog size short. |
| Tooltip lines after filling in values | 16 |
| List `limit` | 1 to 100 |
| List `slots` | 1 to `limit` |
| List `rowHeight` | 6 to 120 |
| List `columns` | 1 to 32 |
| List `columnWidth` | Required within 1 to 512 when columns exceed 1 |
| Fragment `dx` and `dy` | Whole numbers within plus or minus 1024 |
| Fields one button reads | 8; fields named only in confirm texts are display-only and do not count |
| Text input `maxLength` | 1 to 256 |
| Input `step` (slider, progress, integer `text_input`) | At least 1 and at most `max` − `min` |
| Integer `text_input` range | `min` and `max` are both required in the file |
| Authored slider `value` | Within its `min` and `max` |
| Input `min`, `max` and `value` | Between -2147483647 and 2147483647 (`mygui.validation.input_bounds`) |
| Input range | `min` below `max` (`mygui.validation.slider_range`); an omitted slider or progress `min` counts as 0 and an omitted `max` as 100 |
| `text_input` start text | A non-empty `text` must pass the field's own rules (`mygui.validation.input_value`, `mygui.validation.input_step` or `mygui.validation.input_length`, see below) |
| `persist: true` | Only on a `slider`, `toggle` or integer `text_input` (`mygui.validation.input_persist`) |
| Fragments one GUI includes | 16 |
| `stack` gap and padding | 0 to 64 |
| `anim` `preset`, `duration` and `delay` | `preset` is required and must be one of `fade`, `slide_up`, `slide_down`, `slide_left`, `slide_right`, `scale`; a null or unknown preset is rejected at install and by `GuiCheck` (`mygui.validation.anim`). `duration` and `delay` 0 to 2000 ms. |
| `style.scale` | 1 or 2 |
| `style.align` | `left`, `center` or `right` only; an omitted or null value uses the element type's default (`center` for buttons, `left` otherwise). Any other value is rejected at install and named by `GuiCheck` (`mygui.validation.align`). |
| `style.fit` | `stretch`, `contain` or `cover` only; an omitted value counts as `stretch`. Any other value is rejected at install and named by `GuiCheck` (`mygui.validation.fit`). |
| Colors | `#RRGGBB` or `#AARRGGBB` hex only on `background.color`, `background.border` and `background.color2` and on style `color`, `hoverColor`, `textColor`, `hoverTextColor`, `border`, `color2`, `selectedColor` and `barColor`; the 6-digit form is read as opaque. Any other value (a color name or 3-digit hex like `#F00`) is rejected at install and named by `GuiCheck` (`mygui.validation.color`). |
| `background.skin` | One of `vanilla`, `deepslate`, `stone`, `oak`, `parchment`, `nether`, `end`, `prismarine`, `blossom`, `dusk`, `lantern`, `honey`, `overgrown`, `tide`, `frost`, `ink`, `royal` only; omitted or null is the plain look. `flat` is element-only (`style.skin`) and is never valid here. Any other value is rejected at install and named by `GuiCheck` (`mygui.validation.skin`). |
| `style.skin` | One of the 17 `background.skin` ids above, plus `flat` for the plain look on this element only; omitted or null follows the GUI design. `flat` is never valid for `background.skin`. Any other value is rejected at install and named by `GuiCheck` (`mygui.validation.skin`). |
| Element `playerEditable` | The style properties a player may change for themselves on that element, with `mygui.customize`; the server stores the player's own value per element, and an omitted or empty list releases nothing. Only `style.color`, `style.hoverColor`, `style.textColor` and `style.border` are allowed; any other entry, and a `null` entry, is rejected at install and named by `GuiCheck` (`mygui.validation.player_editable`). |
| Button `cooldown` | 0 to 3600 seconds |
| Button `permission` | Trimmed and lowercased first, then `[a-z0-9._-]{1,128}` with no wildcards; blank counts as none. Others are rejected at install (`mygui.validation.permission`) and named by `GuiCheck`. |
| GUI `refresh` | 0 or omitted is off, else 1 to 3600 seconds |
| Command text | At most 1024 characters |
| `open_url` url | At most 512 characters, http/https with host |
| Chained commands per button | At most 8 including the first |
| An `asyncAction` until it counts as failed | 30 seconds |
| GUI file | 512 KiB, 256 elements, width 16 to 512 and height 16 to 320 |
| Element `rect` | Required; `w` and `h` at least 1, `x` and `y` at least 0, right edge within the GUI width and bottom within the GUI height, except a child of a `scroll` may reach a bottom of 1024 (`mygui.validation.outside`) |
| GUIs on a server | 512 |
| Versions per GUI | 50 |
| PNG | 16 to 256 px, square, power of two, up to 256 KiB. It's decoded and re-encoded. |

The authored input rules above are checked like the other file limits: a violation makes `installGui` return `REJECTED`, and `GuiCheck` names it (`mygui.validation.input_step`, `mygui.validation.input_range_required`, `mygui.validation.input_value`, `mygui.validation.input_bounds`, `mygui.validation.slider_range`, `mygui.validation.input_persist` or `mygui.validation.input_length`). For a slider (and a progress bar), an omitted `min` counts as 0 and an omitted `max` as 100, so the step, value and range checks use that range — a single authored bound can already conflict with the default other bound (`slider_range`); an integer `text_input` has no such fallback and needs both bounds in the file. `min`, `max` and `value` must also stay between -2147483647 and 2147483647 (`input_bounds`). `persist: true` is allowed only on a slider, a toggle or an integer `text_input` (`input_persist`). A `text_input`'s non-empty start text must pass that field's own rules, because an untouched field sends it on click: a malformed or out-of-range integer or player name is named `mygui.validation.input_value`, a step mismatch `mygui.validation.input_step`, and an over-long free text `mygui.validation.input_length`.

## Building a GUI

1. Add your plugin to the MyGUI `config.yml`, then restart or run `/mygui reload`:

   ```yaml
   providers:
     skip-install: [YourPlugin]
   ```

   A single plugin name as a plain scalar counts as that one plugin (trimmed), for example `skip-install: YourPlugin`. A missing entry, a blank scalar (`''`) or an empty list (`[]`) skips nothing. A non-string scalar such as `123` warns in the log and is ignored, so it skips nothing; in a list, each non-string entry likewise warns and is ignored while the string entries still count. `installGui` now returns `SKIPPED` without checking the file at all while your plugin is listed there, so even a null, invalid or access-broken file returns `SKIPPED` silently and ids such as `demo-panel` stay free to edit. Your plugin still has to be running, because the editor needs its actions and values.
2. Build the GUI in the editor and export it. The file lands in `.minecraft/mygui-exports/`.
3. Add `editPolicy` and `access`, then put the file into your jar, for example under `resources/mygui/`.
4. Delete the GUI you built on the server and remove the skip entry. Otherwise `installGui` reports `CONFLICT`, because a GUI with that id exists and belongs to no plugin.
5. Restart. `installGui` should report `INSTALLED`.

### Trying changes

- **In a unit test:** `testkit` runs the bundle, `access` and validator checks of `installGui` without a server, against the sets you declare below. An empty result means only that those three checks pass. Publish it with `./gradlew :testkit:publishToMavenLocal`, then use `testImplementation 'io.zfzfg.mygui:mygui-testkit:0.1.0'`:

  ```java
  GuiCheck.forNamespace("demo").actions("bump").values().lists("demo-items")
          .fragment("nav", nav)
          .assertValid(json);
  ```

  It names every call, value, list and link your plugin didn't declare, except the built-in sources above (`online_players`, `top_kills`, `top_deaths`, `top_play_time`, `top_jumps`), which need no `lists(...)` declaration, and an invalid `access` block like `installGui` rejects. The declarations themselves are validated eagerly, like registration on the server: a malformed or null namespace (`[a-z0-9_]{1,16}`), action id (`[a-z0-9_]{1,32}`), list or GUI name or fragment name (`[a-z0-9_-]{1,32}`), a null or oversize fragment text, and a duplicate action id all throw `IllegalArgumentException` at declaration time. A refused `actions(...)`, `lists(...)` or `guis(...)` batch adds nothing, not even the valid entries before the bad or duplicate one, and a refused `fragment(...)` stores nothing. Declare an `asyncAction` id with `actions(...)` just like a sync `action` id: the server stores both in one map. `actions(...)` and `values()` cover only your own namespace, so a call (`other:act`) or value (`{ext:other.hp}`) from another plugin cannot be declared there and is named, even though the server accepts it when that plugin is registered. `lists(...)` and `guis(...)`, by contrast, take full names, so another plugin's list or GUI can be declared. The declarations are trusted assertions, not proof: `GuiCheck` tests the sets you declared with `actions(...)`, `values()`, `lists(...)` and `guis(...)`, while the server tests the real registrations. A declared but unregistered action, value, list or GUI therefore passes `GuiCheck` and fails `installGui` on the server — unless the reinstall is unchanged, where `installGui` returns `UNCHANGED` without the registration check but `GuiCheck` still names the missing declaration — so the declarations must mirror exactly what you register. An empty result therefore does not mean the server would take the file: the real registrations behind your declarations and the checks that need the running server are still pending at `installGui` — `actions.yml` templates, whether a texture used by `style.icon` or `background.texture` is stored, and PlaceholderAPI availability and the `papi.allow` list for `{papi:...}` placeholders; an empty result also does not predict `installGui` returning `CONFLICT` (broken provider files, or a GUI that exists and belongs to no plugin or to another owner), `REJECTED` because the server already holds the maximum of 512 GUIs on a new install, `REJECTED` because the GUI already holds too many versions on an update, or `REJECTED` when storing the GUI fails. The `{ext:…}` and `{param.…}` names inside `confirm`, `confirmYes`, `confirmNo` and `feedback` are checked here as in labels: an ext namespace that is not your own declared one and a malformed param key are named, as is a bogus generic key, while an unknown key in your own namespace and a well-formed param name pass to runtime.
- **On a server:** put the file at `plugins/MyGUI/dev/<id>.json` and run `/mygui dev <id>` (needs `mygui.manage`). It installs through the normal path with the fragments your plugin registered, and open GUIs update at once. `skip-install` doesn't apply to this command, and the dev file becomes the stored base (`providers/<id>.base.json`), as if your plugin had shipped it. So the next start does not restore your jar's file unconditionally: `installGui` runs as a normal update merge against that base, and a released change to the dev version survives only if your new file's `editPolicy` releases it. If `skip-install` names your plugin, it applies again on that start instead: `installGui` returns `SKIPPED` without checking the file at all while your plugin is listed there, and the dev version stays live.
- **As a picture:** from a MyGUI checkout, `.\test-env\run.ps1 render -File panel.json [-Values values.json]` starts the game with a test world, draws the file with the real painter and writes a PNG to `test-env\render`. It needs no server, and the picture carries the preview banner. `values.json` is a flat map such as `{ "ext:demo.clicks": "3" }`, and a fragment is read from `<name>.json` next to the file. List rows show sample data.
