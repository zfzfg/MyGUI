# Plan: Make MyGUI easier to use

Status: implemented on branch `intuitive-menu-keys`. Sections 1 and 2 are done. From section 3, "Menus the player adds" and "A quiet hint on the menu itself" are done; "Editor shortcuts" and "A key suggested by a plugin" were weighed and left out, see there. Section 4 stays out of scope.

Added on top of the plan while finishing section 3 (2026-12-06):

- The capture waits for the main key: Shift, Ctrl and Alt alone no longer show an error.
- A personal key that a protected vanilla control or another menu already uses is refused with a toast that names it, and the screen keeps waiting. Picking the server key again drops the personal row, so the menu follows the operator again.
- The operator page shows "Saved" only once the next `keys.sync` contains the key. A refused key shows only the server's error.
- Operators get `all` in `keys.sync`: every server key, also on GUIs they may not open, so the operator page no longer shows such a key as free.

Fixed after a review of the whole feature (2026-12-06):

- F25 is gone from the allowed keys. Minecraft 26.3 names F1 to F24, and `InputConstants.getKey` threw for `key.keyboard.f25` on every client tick, which crashed every player shown that key. The client also catches a name it can't look up.
- In the editor, its GUI list and Designs, only that screen's own key counts, and only after the screen's shortcuts (G on the canvas toggled the grid and opened a menu in one press). The toggle closes the normal way: the editor asks before unsaved changes go, Designs return to the GUI behind and keep its session. Previews ignore menu keys.
- Keys are named as the keyboard layout prints them; the German Y is no longer "Z". The join hint names the key that really fires and skips a clashing one. A blank GUI title shows the id instead of "Designs".
- A stored hint hash with repeats no longer throws (`Set.of`), the server name follows the server the client is on, deleting a GUI sends every player a new `keys.sync`, `/mygui keys` without the mod lists only menus that player may open (names translated), and a denied `open_gui` button no longer names its target.
- A full personal file refuses a new row instead of dropping one when it is pruned, and pruning keeps published menus before the player's own. The key of the controls-menu entry counts as taken.
- From the text table below, `key.categories.mygui` and `mygui.keys.need_mod` were not needed: Minecraft names the category `key.category.mygui.mygui`, and the line for players without the mod comes from the server's message files.

The first change is menu keys. The server operator chooses which menus exist and which key each one starts on. Each player can move those keys on their own client, per server, and the client keeps using that choice on later joins.

Protocol stays at 7. The GUI schema does not change. There is no new permission. Item bindings stay as they are.

## What is awkward today

A player opens a menu by typing `/mygui open <gui>`, by right-clicking an item the operator bound, or because a plugin or another button opened it. None of those is a key. A creator opens the editor by typing `/mygui edit`. The design list is `/mygui look`.

The editor already has fixed shortcuts (Ctrl+S, Ctrl+Z, F1, Ctrl+K). They work only while the editor is open, they are the same on every server, and the player cannot change them. That is a different problem from menu keys and stays out of the first change.

Personal design choices already follow the right rule: the operator sets a server default, the player can choose something else for themselves, and the personal choice wins. Menu keys should feel the same. Editor colours and scale stay global, in `.minecraft/config/mygui-editor.json`, because they describe the editor on this computer, not a menu on one server.

## Rules

- The server decides which menus a key may open. A key never grants access. Opening still goes through `mayOpen` for a GUI, `mygui.creator` or `mygui.manage` for the editor, and `mygui.customize` for the design list.
- The client decides only which physical key it will send for a menu the server already published. The packet names the menu. It does not name a key, a command, or a GUI the server did not publish.
- A saved personal key is used again whenever that player joins that same server. A player who never changed a key follows the operator's key, including after the operator changes it.
- Players without the mod are unchanged. Keys need the mod. Items and commands remain the path for everyone else.
- One broken file is reported and left in place. It does not hide the other keys, and it is never overwritten.
- Files are written through `AtomicFiles` on the server and the same temp-file pattern as `DraftStore` on the client.
- Every visible sentence goes through the lang files and `messages_de.properties` / `messages_en.properties`. German uses "du". Buttons start with a verb.
- Core modules stay free of Minecraft, Fabric, and Bukkit.

## 1. Menu keys

### What a key opens

Three kinds, and nothing else:

| Kind | Opens | Same rules as |
|---|---|---|
| `gui` plus a GUI id | The released GUI, for the player who pressed the key | `/mygui open <gui>` for yourself |
| `editor` | The editor, on the GUI list | `/mygui edit` |
| `look` | The design list | `/mygui look` |

A key does not open a GUI for someone else, does not run a command, and does not open an old version. A GUI that is not released cannot have a key. One GUI has at most one key. `editor` and `look` exist once each.

The operator opts in. A new GUI has no key until someone sets one. Installing or updating a plugin GUI does not create a key.

### Who sets the default, who may move it

Setting, replacing, and clearing a server key needs `mygui.manage`, the same right as `/mygui bind`. The console may do it. No new permission node. Update the `mygui.manage` description so it mentions menu keys as well as item bindings.

Any player may change the key on their own client for menus the server currently offers them. They may also turn one menu's key off. They cannot add a menu the operator did not publish. That extra list is a later, off-by-default option in section 3.

### Which key wins

For one menu on one server:

1. If the player saved "off", the key does nothing.
2. If the player saved a key, that key is used.
3. Otherwise the operator's key is used.

"Use the server key" deletes the personal row, so the next change the operator makes applies again. The client writes a row only when the player changes something. Seeing the server key is not a save.

If the operator removes a menu, the client stops offering it. The personal row stays in the file. If that same menu comes back, the saved key is used again. The file keeps at most 64 personal rows; rows for menus that are no longer published are dropped first.

### How the client knows the server

`welcome` does not identify the server today. The address is a poor key: it changes behind a proxy, a new port, or a new DNS name.

On first start the plugin creates `plugins/MyGUI/server.json` with a random UUID, if that file is missing:

```json
{ "schema": 1, "id": "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f20" }
```

The id is a label for client storage, not a secret. Copying the plugin folder copies the id, so players would keep their keys on the copy. Deleting `server.json` mints a new id and every personal key on that copy starts over. A broken `server.json` is reported and left in place. Keys stay off until the file is valid again, so a damaged id cannot attach this server's menus to someone else's saved keys.

`config.yml` gains an optional `server-name` (max 48 characters, the same cap as a group title). It is the name shown on the keys screen. When it is empty, the client shows "This server". The name is not the storage key.

Both values ride on `welcome` as optional fields `serverId` and `serverName`. Old clients ignore fields they do not read. Missing or invalid `serverId` means this server has no menu keys.

### What is stored

Server, one file per menu, so one bad file does not hide the others. This matches `items/<material>.json`.

- `plugins/MyGUI/keys/gui/<guiId>.json`
- `plugins/MyGUI/keys/builtin/editor.json`
- `plugins/MyGUI/keys/builtin/look.json`

```json
{ "schema": 1, "key": "key.keyboard.r", "modifiers": ["shift"] }
```

The directory and the file name are the kind and the id. The file does not repeat them. `<guiId>` must pass `Ids.isValid`. Builtin file names are only `editor` and `look`. A GUI that is itself named `editor` still lives under `keys/gui/`, so the two cannot collide.

`key` is a Minecraft key id such as `key.keyboard.r`, `key.keyboard.f6`, or `key.mouse.4`. `modifiers` is a subset of `shift`, `ctrl`, and `alt`, with no duplicates. The main key is never itself a modifier. Mouse left and mouse right are rejected, because they are attack and use. The scroll wheel is not a key.

Deleting a GUI deletes `keys/gui/<id>.json` in the same way item bindings are removed. Saving or releasing a design does not touch the key. A new version does not touch it. `look/<id>.json` stays the place for alias, group, and server design.

The client stores one file per server under the config directory:

`.minecraft/config/mygui-keys/<serverId>.json`

`<serverId>` is a UUID. Anything else is not a file name.

```json
{
  "name": "My Server",
  "hintHash": "builtin:editor|gui:shop",
  "overrides": {
    "gui:shop": { "key": "key.keyboard.g", "modifiers": [] },
    "builtin:editor": { "key": null }
  }
}
```

`gui:shop` means kind `gui`, id `shop`. `builtin:editor` and `builtin:look` are the other two. `key: null` means the player turned that menu off. A missing row means "use the server key". `name` is the last `serverName` the server sent; it is informative only, the client labels the server with what the current `keys.sync` says. `hintHash` is how the client avoids repeating the join hint. The merge of server list plus this file lives in `client-common`, so the rules have unit tests and do not need Minecraft.

### Messages

No `Protocol.VERSION` bump. An old client ignores `keys.sync`. An old server ignores the new client messages. A new client on an old server simply has no menu keys. Document the messages in `docs/ARCHITEKTUR.md` in the same change.

`keys.sync`, server to client, after a compatible `welcome`, and again whenever the operator changes a key, on `/mygui reload`, and as the answer to `keys.list`:

```json
{
  "serverId": "6f1c0e3a-7b14-4d2a-9c31-0a6e5d8b4f20",
  "serverName": "My Server",
  "binds": [
    { "kind": "gui", "id": "shop", "title": "Shop", "key": "key.keyboard.r", "modifiers": [] },
    { "kind": "builtin", "id": "editor", "title": "", "key": "key.keyboard.f6", "modifiers": [] }
  ]
}
```

The list contains only menus this player may open right now, at most 32. `title` is the released GUI title for `gui`, and empty for builtin screens (the client has its own translation). The key fields are the operator's key, never the player's. The client already knows the player's key.

`keys.list`, client to server, when the keys screen opens. The server answers with a fresh `keys.sync`. This picks up a permission change without a reconnect.

`keys.activate`, client to server:

```json
{ "kind": "gui", "id": "shop" }
```

The server loads the published menu, checks the right again, and opens it through the existing path (`openGui` for a GUI, the same open it uses for `/mygui edit` and `/mygui look` for the builtin screens). A kind or id that is not published is an error toast, not an open. Extra fields, including any key or command the client added, are ignored.

Every client packet already passes the session rate limit (20 per second, burst 40). That is enough. A failed activate still spends that budget because the limit runs before the handler.

Add both client messages to `ProtocolFuzzTest.SERVERBOUND` and to `PermissionMatrixTest`. `keys.list` and `keys.activate` need no special right beyond a completed handshake: the menu check is inside `keys.activate`. An incompatible session is rejected like the other gameplay messages.

### Commands

The screen is the normal way. The commands exist for the console and for operators who already use `/mygui bind`.

| Command | Who | Effect |
|---|---|---|
| `/mygui key <gui> <key>` | `mygui.manage` | Sets that GUI's server key. A later use replaces it. |
| `/mygui key clear <gui>` | `mygui.manage` | Removes it. |
| `/mygui key editor <key>` | `mygui.manage` | Sets the editor key. |
| `/mygui key look <key>` | `mygui.manage` | Sets the design-list key. |
| `/mygui key clear editor` and `key clear look` | `mygui.manage` | Removes that builtin key. |
| `/mygui keys` | everyone | With the mod, opens the keys screen. Without the mod, prints the server keys and says the mod is required to use them. |

`<key>` is a short token, parsed in `common`: `r`, `f6`, `mouse4`, `shift+r`, `ctrl+alt+g`. Letter tokens are the Minecraft key id (`key.keyboard.r`), not a character from the current layout. `shift` alone is an error. An unknown token says what to type instead. The same parser rejects a second menu that would use the exact same key and modifiers. The operator moves or clears the other one first.

`/mygui keys` in chat does not print the player's personal keys. The server does not know them. Only the screen shows the effective key.

Tab completion offers released GUI ids and aliases the sender may see, then `editor`, `look`, and `clear`, following `completableGuis`.

### Screens

Both screens use `EditorLook`, `Theme`, and the existing popup and toast widgets. The keys screen is not the editor: a player without `mygui.creator` must be able to open it. It does not use `EditorState`.

**Player screen**, opened by `/mygui keys`, by the client key below, or from the operator screen.

One row per menu from the latest `keys.sync`:

- The menu name (GUI title, or the translation for Editor / Designs).
- "Server: R" and, when different, "Yours: G" or "Yours: off".
- "Change key", "Use server key", "Turn off".

"Change key" waits for the next press. Esc cancels. Backspace is not a menu key; it is "Turn off" while waiting. The press that is being recorded does not also open the menu. Saving writes the file at once and shows a toast that names the server: "Saved for My Server." "Use server key" removes the row. "Turn off" stores `key: null`.

A row whose server key clashes with a protected vanilla key, and which the player has not replaced, shows "Conflicts with Inventory" and does not fire. The buttons are "Change key" and "Use this key anyway". "Use this key anyway" stores the server key as a personal row with a `force` flag, so a later server change to a different clashing key does not start firing on its own.

**Operator screen**, a second page of that screen, visible only when `welcome` said `manage`. The client hides it otherwise. The server still checks `mygui.manage` on every change.

The page lists released GUIs plus Editor and Designs. "Set key" uses the same press-to-record control, then sends a new message `keys.set`:

```json
{ "kind": "gui", "id": "shop", "key": "key.keyboard.r", "modifiers": ["shift"] }
```

`keys.clear` is `{ "kind": "gui", "id": "shop" }`. Both need `mygui.manage` in `PermissionMatrixTest`. The server validates the key with the same rules as the command, rejects duplicates, writes the file, and sends `keys.sync` to every compatible player online. A player who lost access to that GUI gets a list without it.

**A way to open the screen without remembering a command.** Register one Fabric key binding in the Minecraft controls menu, category `key.categories.mygui`, id `key.mygui.menu_keys`, default unbound. It is stored by Minecraft with the other controls, not in `mygui-keys.json`, and it is the same on every server. Pressing it while no screen is open opens the player keys screen. The operator cannot move or disable this entry. It is the escape hatch for changing the server keys.

If the 26.3 pause screen can take a button without a fragile mixin, add "Menu keys" there too. Check the screen with `javap` before writing that. If it cannot, ship the controls entry and `/mygui keys` only.

### When a key fires

The client resolves the effective key in `client-common`, then `client-mc26` listens on the client tick.

The key fires only when all of these are true:

- The session is welcomed and compatible, and a `keys.sync` for this `serverId` has arrived.
- No screen is open, or the only screen is the MyGUI screen this key toggles.
- No text field and no popup in that screen is active. Typed text wins.
- The player is not on the "press a key" capture.
- The resolved key is not a protected vanilla binding, unless this row has `force`.
- Chat, inventory, chests, signs, and any other non-MyGUI screen are open: the key does nothing.

Protected vanilla bindings are inventory, drop, swap hands, chat, command, attack, use, sneak, sprint, jump, the four movement keys, the hotbar slots, screenshot, and fullscreen. Read them from the live options, so a player who already moved inventory away from E is not blocked from using E.

Pressing the key for the GUI that is already open closes it. Pressing a different menu's key replaces it, which is what `openGui` already does. Editor and Designs close the same way when their own key is pressed and no field is focused. Closing sends the usual `gui.closed` only when the open screen is a player GUI that the server opened.

Do not animate the key press. A toast is only for errors and for the first hint.

On join, once per published set, the client shows one chat line (not a toast, because no MyGUI screen is open): "This server uses menu keys. R opens Shop. Change them with /mygui keys." The line lists at most three keys and then a count. `hintHash` is the sorted ids, so a later new menu hints once more ("New menu key: G opens Warps.") and an unchanged list stays quiet. An empty list never hints.

### Players without the mod

Nothing is sent, because the key lives in the mod. Do not chat on a key the server cannot see. `/mygui keys` from a player without the mod prints the server defaults and the existing hint that the mod is required. Item bindings keep working, including their current "mod missing" message.

### Security

- `keys.activate` looks up the menu in the server store. A client cannot open an unpublished GUI through this packet, and cannot keep a key the operator just removed. Exception, by design: with `keys.allow-player-binds` a personal key for that GUI stays as the player's own menu and opens what `/mygui open` would.
- Rights are checked again at activate time, not from the list that was synced earlier.
- The client copy of the key is not trusted and is not sent back.
- Key files are not GUI files. A hand edit is validated on load. A bad key name, a mouse button that is attack or use, a repeated modifier, or a second menu on the same chord marks that file broken and leaves it on disk.
- File names come only from a validated GUI id or from the two builtin names.
- `server.json` is world data. Do not commit it, and add it to the data list in `AGENTS.md` together with `keys/`.
- The feature does not weaken the rule that the client never chooses what a click runs.

### Limits

Add these to `Limits` and enforce them in the store and the parser:

| Limit | Value |
|---|---|
| Menus with a key | 32 |
| Modifiers on one key | 3 |
| Personal rows kept per server | 64 |
| `server-name` length | 48 |

32 is the cap on keys a person can learn, not on GUIs. The other GUIs stay on commands, items, and `open_gui` buttons.

### Modules

| Piece | Where |
|---|---|
| Key token parser, allowed key ids, modifier rules | `common` |
| `KeyBindingStore`, activate, sync payload, welcome fields | `server-core` |
| Commands, `config.yml` `server-name`, messages, `plugin.yml` text | `server-paper` |
| Merge of server list and personal file, hint hash, conflict decision given the vanilla key set as strings | `client-common` |
| Tick listener, capture, screens, the one controls-menu binding, lang files | `client-mc26` |

`PlatformBridge` does not need a new method if the paper adapter keeps reading `server-name` and the UUID the same way it already passes config into the server. If the core has to load `server.json` itself, pass the plugin data folder it already uses for the other stores.

### Tests

- Parser: `r`, `shift+r`, `mouse4`, rejected `shift`, rejected `mouse.left`, rejected duplicates, German and English letters that are not key ids.
- Store: bind, replace, clear, broken file left in place, second menu on the same chord rejected, GUI delete removes the key file, 33rd menu rejected, builtin names cannot be overwritten by a GUI path.
- `keys.activate` opens when `mayOpen` allows it, refuses when it does not, refuses a removed menu, refuses an unreleased GUI, and does not open the editor without creator or manage.
- `keys.set` and `keys.clear` refuse a player without `mygui.manage`.
- Both new client messages are in the fuzz list and the permission matrix. A compatible welcome can carry `serverId`. An incompatible handshake still returns before any key list.
- Client merge: no row follows the server key; a saved key wins over a later server change; `null` stays off; "use server key" drops the row; stale rows past 64 are dropped, saved rows for current menus are kept; a clashing vanilla key does not fire unless `force` is set.
- A regression test for each of those rules, in the module that owns the rule.

`./gradlew build` has to be green. Coverage floors stay where they are, and they rise if the new tests push a measured value up. Do not lower them.

The tick listener, the capture widget, and the controls-menu binding need an in-game check on a dedicated client joined to a server that has the plugin. Singleplayer has no plugin. Say that clearly if that check was not run. Do not start or modify `../Plugins/server`. Use `test-env/` only when a release check is actually wanted.

### Texts to add

Keys, in both lang files, arguments in the same order:

| Key | English | German |
|---|---|---|
| `mygui.keys.title` | Menu keys | Menütasten |
| `mygui.keys.server` | Server: %s | Server: %s |
| `mygui.keys.yours` | Yours: %s | Deine Taste: %s |
| `mygui.keys.yours_off` | Yours: off | Bei dir: aus |
| `mygui.keys.change` | Change key | Taste ändern |
| `mygui.keys.use_server` | Use server key | Servertaste nutzen |
| `mygui.keys.turn_off` | Turn off | Ausschalten |
| `mygui.keys.press` | Press a key. Esc cancels. | Drück eine Taste. Esc bricht ab. |
| `mygui.keys.saved` | Saved for %s. | Für %s gespeichert. |
| `mygui.keys.conflict` | Conflicts with %s | Kollidiert mit %s |
| `mygui.keys.force` | Use this key anyway | Diese Taste trotzdem nutzen |
| `mygui.keys.hint` | This server uses menu keys. %s. Change them with /mygui keys. | Dieser Server nutzt Menütasten. %s. Du änderst sie mit /mygui keys. |
| `mygui.keys.hint_new` | New menu key: %s. | Neue Menütaste: %s. |
| `mygui.keys.need_mod` | Menu keys need the MyGUI mod. This server uses %s. | Menütasten brauchen den MyGUI-Mod. Dieser Server nutzt %s. |
| `key.mygui.menu_keys` | MyGUI menu keys | MyGUI-Menütasten |
| `key.categories.mygui` | MyGUI | MyGUI |

Paper messages for the command errors follow the existing `mygui.error.*` and `mygui.key.*` style: what happened, and what to do (`mygui.key.duplicate`, `mygui.key.bad_key`, `mygui.key.limit`, `mygui.key.not_released`).

### Docs in the same change

- `docs/ARCHITEKTUR.md`: the three messages, `server.json`, `keys/`, the precedence rule, and that unknown messages stay compatible so the protocol version stays 7.
- `README.md`: the commands, in the same table style as item bind.
- `docs/TESTING.md`: which test covers the store, the merge, and the permission rows, and that the key capture is a manual check.
- `AGENTS.md`: the data paragraph gains `server.json` and `keys/`.

## 2. Small things that belong with the keys

These are part of the first change because a key nobody can find is not more intuitive.

- The join hint in section 1, once per published set.
- `/mygui keys` and the unbound controls-menu entry.
- The player screen shows the effective key, not only the server key.
- While a player GUI is open, an `open_gui` button whose target has an effective key gets that key name added to its tooltip by the client ("Also G"). The GUI file does not change. Skip the tooltip when the key is off or clashing.

## 3. Later, and not in the first change

### Editor shortcuts

Let the player remap the editor chords in `EditorSettingsScreen`, stored in `mygui-editor.json`. They stay global and client-only. The server does not see them, and they are not per server. Defaults stay the chords the editor uses now. Record a new chord the same way as a menu key. Refuse a chord that the editor needs for typing. This waits until menu keys are in use, so the two settings screens do not get designed at the same time.

**Left out (2026-12-06).** The chords are the usual ones (Ctrl+Z, Ctrl+S, Ctrl+C), and `KeyEvent.shortcutKey()` already follows the keyboard layout, so a QWERTZ or AZERTY user gets them where they expect them. Remapping would add a settings page, conflict rules and a help screen that changes per user, for a problem nobody has reported. Revisit when someone asks.

### Menus the player adds

Off unless `config.yml` contains `keys.allow-player-binds: true`. When it is on, the keys screen can add a released GUI the player may open that has no server key. Activate still calls `mayOpen`. The default stays off, because the operator chooses the menu list.

**Done.** `keys.sync` says `playerBinds: true`. Only the answer to `keys.list`, which the keys screen sends when it opens, carries `addable`, so the join and every broadcast stay small. A session gets that list at most every three seconds, because up to 512 rows answer one small packet; the client keeps the last one. "Add menu" opens a searchable list. Own rows show "added by you", "Change key" and "Remove", and "You can't open this menu right now" when the GUI left that list. Editor and Designs still need a server key. Turning the option off stops own keys at once; their rows stay in the file and go first when it is full.

### A key suggested by a plugin

A plugin GUI may ship a suggested key in its own metadata. The operator screen shows "Plugin suggests R" and a button "Use this key". Nothing is written until the operator presses it. A plugin update never changes a key the operator already set.

**Left out (2026-12-06).** It saves the operator one key press on a screen that already records a key with one press, but it adds a field to the plugin API that has to stay stable, a provider-meta field, and a second operator flow. Revisit when a plugin author asks for it.

### A quiet hint on the menu itself

The first time a key opens a particular GUI on this server, a corner line "G closes" for about four seconds, then never again for that GUI. Store the seen ids next to the overrides. No animation.

**Done.** The client remembers which menu its last `keys.activate` asked for; a `gui.open` of that GUI within five seconds counts as opened by the key. The seen refs are `seen` in the personal file, at most 128.

## 4. Out of scope

- Binding a command, a click, or a URL to a key.
- Opening a menu for another player from a key.
- Replacing item bindings, or making keys work without the mod.
- Putting the key inside `guis/<id>.json`, a version, or `look/<id>.json`.
- A protocol or schema bump.
- A new permission node.
- One personal key layout forced onto every server. Personal keys are per `serverId`. The single controls-menu entry that opens the keys screen is the only global key, and it does not open a menu.
- NPC triggers, block triggers, the Fabric server adapter, web views, and the MCP server. Those already have their own notes.
- Remaking the editor, the design picker, or the skin rules.

## 5. Order of work

1. Parser and client merge in `common` and `client-common`, with tests. No packets yet.
2. `server.json`, `KeyBindingStore`, welcome fields, `keys.sync`, `keys.list`, `keys.activate`, commands, permission and fuzz rows.
3. Client tick, both screens, hint, tooltip suffix, lang files, the controls-menu binding.
4. The docs listed above, in the same change as the behaviour they describe.
5. In-game pass: set a key in the operator screen, rejoin and confirm it still opens, remap it, rejoin and confirm the personal key survived, turn it off, conflict with inventory and "use anyway", press it while a text field is focused, press it again to close, and run `/mygui keys` with the mod removed.

Each step should leave `./gradlew build` green before the next starts.
