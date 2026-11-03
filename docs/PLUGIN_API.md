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

`installGui` validates the file against what is registered at that moment. A GUI that uses `demo:bump` or `{ext:demo.clicks}` is rejected if the action or values aren't registered yet. Only links to other GUIs in your namespace may point at pages you install afterwards.

- **Owner:** pass your plugin's exact name. MyGUI removes the registrations when the plugin with that name is disabled, and `providers.skip-install` matches it too.
- **Namespace:** `[a-z0-9_]{1,16}`, and another owner can't take it. Registering the same namespace again with the same owner replaces the earlier registration, and the old handle then throws `IllegalStateException`.
- **Disabling:** you don't have to clean up. Installed GUIs stay. Plugin values show as their placeholder again, lists are empty, and `call` buttons report that the action is missing until the plugin is back. Players without `mygui.creator` see a generic error.

### Actions

A button with `"type": "call"` and `"ref": "demo:bump"` runs your handler. The id matches `[a-z0-9_]{1,32}`.

`ActionInfo(label, description, permission)` is what the editor shows. If `permission` is set, the clicker needs it, and so does a creator who adds the action to a button. Without one, anyone with access to the GUI may click, and adding the action to a button needs `mygui.command.console`.

```java
private ClickResult bump(ClickContext click) {
    String crate = click.args().get("crate");
    if (!CRATES.containsKey(crate)) return ClickResult.error("This crate doesn't exist.");
    count(click.player(), crate);
    api.refresh(click.player());
    return ClickResult.ok();
}
```

`ClickContext` holds `player`, `guiId`, `elementId`, `params`, `row`, `inputs` and `args`. The button's `args` may read `{row.x}`, `{param.x}` and `{input.x}`, nothing else.

| Result | Effect |
|---|---|
| `ok()` or `null` | Nothing more. The button's `feedback`, `cooldown` and `closeAfter` apply. |
| `toast(text)` | Shows the text. |
| `error(text)` | The action counts as not done: the text shows, with no cooldown and no feedback. |
| `close()` | Closes the GUI. |
| `open(guiId, params)` | Opens that GUI after its normal access check. Params that break the limits show a generic error and go to the log. |

MyGUI doesn't translate your texts. GUI texts are also a single language.

### Values

`{ext:demo.clicks}` asks your `ValueSource` with the key `clicks`. Returning `null` keeps the placeholder visible, and so does an exception, which is logged at most once a minute. `catalog()` lists what the editor offers, with a label and a sample for the preview.

Only texts, tooltips, titles and `bind` can read values. Commands can't read `{ext:…}` or `{param.…}`: saving rejects that, and the click refuses it for hand-edited files.

### Lists

A `DataSource` name must start with `<namespace>-`. Override `fetch(ValueContext, limit)` when rows depend on the GUI's parameters. Otherwise `fetch(UUID, limit)` is enough, but it must exist either way. `columns()` tells the editor which `{row.x}` to offer.

MyGUI copies the rows when it builds a view. A click reads that copy, so `ClickContext.row` holds what the player saw.

### Parameters and opening

```java
OpenResult result = api.open(player, "demo-panel", Map.of("crate", "alpha"));
```

Parameters live only on the server, and no client packet can set or change them. Texts read them with `{param.crate}`, and an unknown key is empty. `open_gui` buttons pass the current parameters on, so tabs work without extra code. `open` throws `IllegalArgumentException` when parameters break the limits. It returns `NO_MOD`, `NOT_FOUND`, `NO_PERMISSION`, `NOT_RELEASED` or `OK`, and sends no chat message for `NO_MOD`, so that message is yours to write.

`refresh(player)` and `refreshGui(guiId)` rebuild open GUIs on the next tick and send only what changed. `close` and `toast` do what they say. `texture(png)` stores an image, returns its hash for `style.icon` or `bind.icon`, and throws `IllegalArgumentException` for a rejected PNG.

## The GUI file

It's the normal GUI JSON, with `editPolicy` and the optional `access` at the top level:

```json
{
  "schema": 8,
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
  "elements": [ ]
}
```

- **`id`** must start with `<namespace>-`.
- **`access`** applies only when the GUI has no access rule yet. Modes are `all`, `admin` and `permission` (with `"permission": "your.node"`). After that, admins own this setting and your file never changes it. Without `access`, the default applies: `mygui.use.<gui>` or `mygui.use.*`.

### `editPolicy`

Without an `editPolicy`, or with empty lists, the server refuses every change an admin tries to save. Ship at least an empty `editPolicy`: the editor only shows locks when the GUI has one.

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

Everything else can't be released: `action`, `bind`, `list`, `type`, `id`, `parent`, element order, GUI `size` and `refresh`. The function stays with your plugin. The server ignores an `editPolicy` a client sends and always uses the one from your file.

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
| `value` | slider, toggle, `text_input` | The current value. Wins over `persist`. A toggle takes `true` or `false`. |
| `min`, `max` | slider, integer `text_input` | The range shown to the player. |
| `visible` | any element | Shown only when the value is exactly `true` in any case. |
| `item` | `item` | Item id such as `minecraft:diamond`. |
| `icon` | `button`, `image` | A texture hash from `texture()`. |

`visible` fails closed: anything other than `true`, also empty or a failed source, removes the element, and it can't be clicked either. The other fields keep what the file says when no usable value arrives.

`bind.min` and `bind.max` are for display. `{input.x}` is still checked against the range stored in the GUI, so check the value in your handler when your real limits differ.

`scroll` lists also take `columns` and `columnWidth` for grids, and an `item` in a row may use `{row.x}` as its id.

## Updates

`installGui` compares the hash of the file text, so any change to the file counts as an update.

| Status | What happened |
|---|---|
| `INSTALLED` | New GUI, stored and released as a version. |
| `UNCHANGED` | Same file as last time. |
| `UPDATED` | Merged with the admin's changes and released as a new version. `problems` lists what was dropped. |
| `UPDATED_WITHOUT_CHANGES` | The merged result was invalid, so your file went live. The admin's version stays in the history. |
| `CONFLICT` | The id exists and belongs to no plugin or another plugin, or its provider files are damaged. Nothing was touched. |
| `REJECTED` | The file is invalid, too large or lacks the namespace. Also when the GUI holds its maximum of versions with a message, in which case the update comes with a later start. |
| `SKIPPED` | `providers.skip-install` names your plugin. |

`installGui` doesn't throw for a bad file: the result and the log name the problem.

The merge starts from your new file. A change by an admin survives only if your new `editPolicy` releases that group and the admin really changed it compared to your previous file. Elements with `custom_` stay while they fit a zone of the new file, behind your elements. A draft is merged the same way and stays a draft. Hand-edited files count as the admin's version, so only released fields survive there too.

While your plugin runs:

- Admins can't delete the GUI. They can reset it to your file, which creates a new version.
- Versions built on an older file of yours can be viewed but not released, because their handlers may be gone.
- A duplicate becomes a normal GUI without a policy.

When your plugin is gone, the locks end and the GUI can be edited and deleted like any other.

## Rules for handlers and sources

- **Main thread:** every API method must run on the server's main thread and throws `IllegalStateException` elsewhere. Handlers, values and lists are called there too. Do long work on another thread, then come back through the scheduler to call `refresh` or `toast`. Anything over 50 ms is logged with your plugin's name.
- **Check your own objects:** MyGUI checks that the GUI is open, the access rule, `ActionInfo.permission`, the time between clicks and the cooldown. Only you know whether this player may touch the object in `params` or `args`, so check that in every handler. Values and lists must not reveal another player's objects.
- **Free text is untrusted:** `inputs` and `args` may hold anything a player typed into a text field. The field's rules have been checked, but treat the text as data, and never build a command or file name from it.
- **Hand-edited files:** an admin can change `guis/<id>.json` directly and such a GUI still loads, so `args` may differ from what your file says.
- **Exceptions:** an exception in a handler is caught and logged, and the player sees a generic error. Don't use exceptions for expected refusals, return `ClickResult.error` instead.

## Limits

| What | Limit |
|---|---|
| Namespace | `[a-z0-9_]{1,16}` |
| Action id | `[a-z0-9_]{1,32}` |
| GUI id, list name, parameter key | `[a-z0-9_-]{1,32}` |
| Parameters | 8 per GUI, values up to 64 characters |
| `args` | 16 per button |
| Texts and values | 256 characters. Longer values are cut. |
| Tooltip lines after filling in values | 16 |
| Rows per list | 100 |
| Fields one button reads | 8 |
| GUI file | 512 KiB, 256 elements, up to 512 × 320 |
| GUIs on a server | 512 |
| Versions per GUI | 50 |
| PNG | 16 to 256 px, square, power of two, up to 256 KiB. It's decoded and re-encoded. |

## Building a GUI

1. Add your plugin to the MyGUI `config.yml`, then restart or run `/mygui reload`:

   ```yaml
   providers:
     skip-install: [YourPlugin]
   ```

   `installGui` now returns `SKIPPED`, so ids such as `demo-panel` stay free to edit. Your plugin still has to be running, because the editor needs its actions and values.
2. Build the GUI in the editor and export it. The file lands in `.minecraft/mygui-exports/`.
3. Add `editPolicy` and `access`, then put the file into your jar, for example under `resources/mygui/`.
4. Delete the GUI you built on the server and remove the skip entry. Otherwise `installGui` reports `CONFLICT`, because a GUI with that id exists and belongs to no plugin.
5. Restart. `installGui` should report `INSTALLED`.
