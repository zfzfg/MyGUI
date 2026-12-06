# Prompt: MyGUI – Embedded Web Views in GUIs

> **Status: concept, not started.**
> - **Assessment (2026-12-06): do not build.** It costs 28–38 working days after a spike, a 150–300 MB
>   companion per platform, and a permanent duty to ship Chromium security updates; this plan itself says
>   not to release without someone committed to that. The use cases it names (shop, rules, news, maps)
>   are covered by `open_url` with its confirmation or by an in-game GUI with live data and lists. The
>   risk, remote code on players' PCs from any server they join, is far larger than the gain. Keep
>   `open_url`. Revisit only with a concrete page a native GUI cannot show and an owner for the updates.
> - This is the most expensive feature in `docs/Future_Plans/`. It turns the client mod into a
>   partial browser and is only worth starting after a successful feasibility spike (step 0).
> - Effort estimates are rough and assume one experienced developer who knows the codebase.
> - `AGENTS.md` and `docs/ARCHITEKTUR.md` take precedence over this text. Check the current
>   Minecraft 26.x APIs with `javap` before writing version-specific code.
> - Do not start this without the maintainer's explicit request.

## Goal

A creator can place a **website element** in a GUI. A player opens the GUI and, after agreeing, gets
a live, interactive page inside the MyGUI screen: scrolling, clicking links, filling forms, keyboard
input, back/forward/reload. It must feel like a small browser, not like a static screenshot.

A page may also send named events back to the server, so a web page can trigger the same actions as
a button (`actions.yml` template, cooldown). The server stays authoritative; the page never runs
commands directly.

## Two trust boundaries

Every decision below follows from these two rules. Check new ideas against them.

1. **The server does not trust the client or the page.** Events can be forged by a modified client,
   so an event is never proof of anything, in particular not of a payment.
2. **The player does not trust the server.** Unlike GUI JSON, this feature lets any server the player
   joins run remote code in a Chromium on the player's PC. Server-side settings and admin approval
   do not protect the player on a malicious server. Protection for the player must live in the client
   and must not be switchable by the server.

## Non-goals

- A full tabbed browser, bookmarks, history, or an address bar the player can type into.
- Downloads, file uploads, printing, PDFs, DRM video, games, WebGL-heavy pages, browser extensions.
- Logging in with Minecraft credentials, or any credential handling by MyGUI.
- Payment logic in MyGUI. A shop confirms purchases to the server through its own channel (see
  [section 6](#6-page-to-server-events-js-bridge)).
- Vanilla clients. A player needs the MyGUI client mod, and for this feature the optional web
  companion mod. Everyone else gets a fallback button that opens the URL externally.
- Mobile, console, or Bedrock clients.

## Starting point

Checked against the code; the references name the places that have to change.

- `open_url` already exists: a button sends `gui.open_url` after a click, the client shows
  `ConfirmLinkScreen`. `PlayerGuiScreen.keepSessionOnce()` keeps the session while that screen covers
  the GUI. It is a good fallback, not an embed.
- `CommandText.isWebUrl` accepts http and https. The web feature needs a stricter, separate policy.
- `MyGuiServer.onClick` looks up the **stored** element and drops anything whose type is not
  `isClickable()`. A fallback button shown only in the player view therefore needs its own path
  ([section 2](#2-protocol)).
- `PlayerView.of` has no notion of client capabilities yet, and `PreviewView` has its own copy of the
  stripping logic. Both must handle web elements.
- `ElementType.hasText()` is true by default, so `WEB` must be added to its exclusions.
- `gui.update` can update values and rows of an open GUI. It must never recreate a running surface.
- `gui.view` previews old versions without setting `session.openGui`, so `web.request` is dropped
  there by design. Those previews and the editor always show the placeholder.
- `onPayload` has one token bucket per player. Page events that flood it would also drop the player's
  normal GUI clicks, so the client throttles events before sending.
- `Session` holds per-player state; `clearOpenGui()` is the single place to also end a web session.
- Gametests exist in `client-mc26/src/gametest`, and `test-env/` provides a scripted environment.
- `config.yml` currently only holds `papi`. Paper values reach `server-core` through `PlatformBridge`,
  which keeps the later Fabric server adapter possible. Web settings follow the same route.
- Protocol is version 4, schema is version 4. Both need a bump plus migration.

## The hard part: a browser engine

There is no browser in Java or Minecraft. The options:

| Option | Reality | Verdict |
|---|---|---|
| External browser (`open_url`) | Already works, zero risk, leaves the game | Keep as fallback, not the feature |
| **JCEF (Chromium Embedded Framework), off-screen rendering** | Real Chromium, modern JS/CSS, per-OS natives, 150–300 MB RAM per client (measure in step 0), sandbox and packaging work | **Recommended target** |
| MCEF (ready-made JCEF mod) | Solves natives, message pump and textures for Minecraft, but downloads binaries at runtime from its own host, and its Chromium may lag behind | Read its source for the spike. Do not depend on it unless it supports 26.x with a current Chromium and fixed hashes |
| JavaFX WebView | Old WebKit, poor modern site support, extra ~50 MB natives, awkward input/rendering integration | Only if a much smaller download matters more than compatibility |
| Server-side headless Chromium, stream frames | Any client mod can show it, but every click is a round trip, bandwidth and CPU cost per player, server-side cookies/SSRF, one Chromium per session | Rejected for now; see appendix |
| Pure Java HTML/CSS renderer (no JS) | Cannot run real websites, forms or shops | Not a browser; not this feature |

**Recommendation:** JCEF with off-screen rendering (OSR). Chromium renders into a pixel buffer; the
mod uploads that buffer as a Minecraft texture and forwards mouse/keyboard events to CEF. No native
window, works in fullscreen, no focus fights with the game window.

**Choosing a build** (state on 2026-11-02, check again at the start): the original `jcefbuild` project
is archived. `jcefmaven` showed a build on Chromium 146, MCEF's README still named Chromium 116, and
MCEF's newest version found was for MC 1.21.4. The deciding criterion is how fast a build follows
Chromium security releases, because a stale engine is the largest long-term risk. Pin the exact version
and SHA-256. JCEF and CEF are BSD-licensed; ship the third-party notices of CEF and Chromium.

### What step 0 must answer

These decide feasibility and cannot be settled on paper:

- **Message pump and threads.** CEF expects its pump on a defined thread, and macOS is strict about
  the main thread. Check how that fits 26.x's SDL3 window loop, and whether
  `CefApp.doMessageLoopWork` must run from the render thread with `external_message_pump`. The rule
  "the render thread never blocks on CEF" stays; a short non-blocking pump call may be necessary.
- **JVM environment.** JCEF on Java 25 may want `--add-opens` or native-access flags, but a mod cannot
  set JVM arguments for the launcher. Check whether it works without them. Check AWT use too, because
  Minecraft may run headless, and Fabric's class loader with JCEF's native loading.
- **Single start.** CEF cannot be initialized twice in one process. Start it lazily on the first load,
  on a background thread with a loading indicator, and shut it down only at game exit. Check that exit
  does not hang.
- **Subprocess.** The helper executable must be extracted and run. Antivirus software is a known
  problem for MCEF. Test with Windows Defender.

**Pass criteria** (adjust if the maintainer prefers others). Fail any one and the feature stops:

| Measure | Target |
|---|---|
| Added render-thread time at 1280 × 720, 30 fps | ≤ 2 ms per frame on a mid-range PC |
| Stall on first load | No visible game freeze; page visible within 5 s |
| Added RAM with one page open | ≤ 400 MB |
| Input to visible reaction | Typing feels immediate; ≤ 50 ms goal |
| Open/close 50 times | No leak, no crash, no growth in helper processes |
| Platforms | Windows x64 and Linux x64 pass; macOS result is known |

## Architecture

```text
Creator editor ──> server stores web app (URL + origins + events), admin approves
                              │
Player opens GUI ──> gui.open (placeholder: title and host, no URL)
        │
        ├── client asks the player (consent, per server + host, client-side only)
        │
        └── web.request ─────> server checks access and approval, creates a session
                              │
        <── web.open (sid, URL, origins, event names) ──
        │
        ├── client-web module (JCEF OSR) ──> texture ──> GuiPainter
        │        │
        │        └── page calls window.mygui.send("buy") ──> web.event ──> server
        │                 ▲                                               │
        │                 └────────── web.event.result ── access, cooldown, action
        │
        └── navigation outside origins ──> player click + confirm ──> external browser
```

Module split:

| Module | Contents |
|---|---|
| `common` | `ElementType.WEB`, `Element.web`, `WebApp` model, limits, `WebUrlPolicy` (pure, used by client and server), protocol constants, validation |
| `server-core` | `WebAppStore`, approval hash, launch tokens, `PlayerView`/fallback, `web.*` and editor routing, tests |
| `server-paper` | `/mygui web …` commands, config keys, messages, logs |
| `client-common` | `WebSurface` and `WebProvider` interfaces, coordinate mapping, focus state machine, consent store logic, event throttle, tests |
| `client-web` (new, published as companion mod `mygui-web`) | JCEF adapter, OSR surface, input translation, filtering proxy, lifecycle. Fabric entrypoint only; no Minecraft rendering code |
| `client-mc26` | Element rendering, texture upload, screen input routing, chrome, editor UI, capability handshake |

`client-mc26` compiles only against the interfaces and has no JCEF dependency. The companion registers
a `WebProvider` through a Fabric custom entrypoint (`mygui:web`) and states which interface version it
implements. On a missing or mismatched companion, `client-mc26` still works and reports `web = false`
in `hello`.

## 1. Data model

New element type `web`, default size about 200 × 120:

```json
{
  "id": "shop_web",
  "type": "web",
  "rect": { "x": 8, "y": 24, "w": 300, "h": 200 },
  "web": { "app": "shop", "input": true }
}
```

- `web.app` references a server-side web app by validated id `[a-z0-9_-]{1,32}`.
- `input`: `false` renders read-only (display-only dashboards, less risk, no bridge).
- There is no `auto` load mode in the first version. Every page needs a click, or remembered consent
  ([section 5](#5-consent-browser-chrome-and-navigation)). The server cannot start a page on its own.
- A web element must not have `action`, `parent`, `list`, or be a list row template. The page
  handles its own clicks; GUI-level actions would conflict with page input.
- **At most one web element per GUI** in the first version, matching one surface per player.
- **Minimum size** about 160 × 100, so the chrome and the host always fit.
- **No overlap.** The validator rejects any element that intersects the web element's rect, and the
  surface draws last. Otherwise a creator could cover the host label or lay transparent content over
  the page for clickjacking.
- The chrome is not creator-styled: it ignores `StyleResolver` so it cannot imitate or hide anything.
- `tooltip`, `hoverSound`, `clickSound` and `anim` work on the placeholder only.

Web apps are stored separately, so they can be reused and approved once:

`plugins/MyGUI/web/<app>.json`

```json
{
  "title": "Server shop",
  "url": "https://shop.example.com/embed",
  "navigate": ["https://shop.example.com"],
  "resources": ["https://cdn.example.com"],
  "identity": "none",
  "events": {
    "open_vip_gui": { "ref": "open_vip", "cooldown": 2 }
  },
  "approvedHash": "9f2c…",
  "approvedBy": "uuid",
  "createdBy": "uuid"
}
```

- `navigate` lists origins (scheme + host + optional port) the page may navigate to. The bridge only
  works on these. `resources` lists additional origins for subresources only. A CDN should load
  scripts, but a page on it must not count as the app. No wildcards across hosts, no bare `*`.
- The URL has **no placeholders**. A `{player}` in a URL is unusable as identity, because anyone can
  type another name. It also leaks through logs and `Referer`. Use `identity` instead.
- `identity`: `none` (default) or `signed`, see below.
- `events` maps page events to existing `actions.yml` templates, with an optional `cooldown` and
  `confirm`. Free-text commands are **not** allowed. The mapping goes through the same right checks as
  storing a button with that template (`CommandAccess`).
- No per-event permission nodes in the normal flow: access to the GUI is enough, as with a button. A
  template's own permission still applies. This keeps permission upkeep small.
- **Approval is bound to content.** `approvedHash` is a SHA-256 over the canonical `url`, `navigate`,
  `resources`, `identity` and `events`. Any edit changes the hash, so the app is unapproved until an
  admin confirms it again. A plain `approved: true` would let a creator get a harmless URL approved
  and then swap it. Stores all changes atomically through `AtomicFiles`.
- `web.open` sends only `sid`, `url`, the origins, event names and flags. It never sends `events.*.ref`,
  `createdBy`, or approval data. `editor.load` also carries only the app id, because apps are separate.

### Signed identity

So a page can know who is playing without an ID in the URL:

- With `identity: signed`, the server creates a token for each `web.request`: HMAC-SHA256 over
  `{uuid, name, app, iat, exp, jti}`, valid for 60 s, using only the JDK.
- The per-app secret is stored in `plugins/MyGUI/web/secrets/<app>.key`, created once, shown once in
  the admin's console output, and never sent to any client, including creators.
- The token goes in the URL **fragment** (`#mygui_token=…`), which is not sent in HTTP requests, logs or
  `Referer`. The page's script reads it and passes it to its backend, which verifies it and rejects a
  reused `jti`. Never log the token. Document this with a short verification example in Node and PHP.
- Sending a player's identity to a third party is an explicit choice, so the consent screen says so.

Schema 5 adds the element type and the `web` field. The `SchemaMigrator` step only bumps the number;
old GUIs are unchanged. Old clients are turned away by the protocol check in `hello`.

Storing a GUI checks structure in the shared validator. Checks needing the app store (app exists, is
approved) run on the server at save and release, because `GuiValidator` cannot see the store. Saving
is allowed with an unapproved app, so a draft can wait for approval; releasing is not. If an app is
removed or unapproved later, players see the placeholder with a clear error, and the rest of the GUI
keeps working.

## 2. Protocol

Bump `Protocol.VERSION` to 5. Add a capability flag to the handshake so the server can fall back
per player:

- `hello`: `"web": { "api": 1 }` when the companion provider is present. Store it in `Session`.
- `welcome`: `"web": true` when the server enables the feature **and** the client can render it.

Player messages:

| Message | Direction | Purpose |
|---|---|---|
| `web.request` | C → S | `{gui, element}`: player agreed and wants to load the page |
| `web.open` | S → C | `{sid, gui, element, url, navigate, resources, events, flags}` |
| `web.event` | C → S | `{sid, event}`: page called `window.mygui.send` |
| `web.event.result` | S → C | Reply with `status`: `ok`, `denied`, `cooldown`, `unavailable` |
| `web.close` | S → C | `{sid}`: server closes the page |
| `web.fallback` | C → S | `{gui, element}`: player clicked the fallback button |
| `web.error` | S → C | Translated key + args when the app is unavailable or not approved |

Editor messages (none of this exists yet, and the creator flow needs it):

| Message | Direction | Purpose |
|---|---|---|
| `editor.web.list` / `.result` | C ↔ S | Apps with title, host, approval state |
| `editor.web.load` / `.result` | C ↔ S | One app, without secret |
| `editor.web.save` | C → S | Create or edit an app; needs `mygui.creator`; clears approval when the hash changes |
| `editor.web.approve` | C → S | Approve the current hash; needs `mygui.manage` |
| `editor.web.delete` | C → S | Delete; needs `mygui.manage` |

Example:

```jsonc
// C -> S
{ "gui": "shop", "element": "shop_web" }

// S -> C
{
  "sid": "b1f4…",
  "gui": "shop",
  "element": "shop_web",
  "url": "https://shop.example.com/embed",
  "navigate": ["https://shop.example.com"],
  "resources": ["https://cdn.example.com"],
  "events": ["open_vip_gui"],
  "flags": { "input": true }
}
```

- The client names only GUI and element. The app is always derived from the stored element; a
  client-supplied app id would be a way to open other apps.
- `web.request` is valid only if `session.openGui` matches, the same `openedByServer`/`mayOpen` check as
  `onClick` passes, and the element really is a web element. Otherwise drop silently and log.
- `sid` is a random session id. `web.event` with an old or unknown `sid` is dropped, so a late event
  from a closed page can never reach a newly opened GUI.
- `web.event` has its own limiter per player and app. Its cooldown key is `gui\0element\0event`, so it
  cannot collide with `session.lastRun` entries of buttons. It does not go through `resolveClick`.
- Close the surface on `gui.close`, `gui.closed`, `clearOpenGui()` and disconnect. No page may survive
  a GUI close. The covering `ConfirmLinkScreen` is not a close: the surface pauses while covered, and
  the page and typed form data survive it, via the existing `keepSessionOnce()`.
- If a released app changes or loses approval while open, the server sends `web.close`.
- **Fallback.** If web is unavailable to this client, `PlayerView` replaces the element with a button
  whose action type is `open_url`, without the URL. The stored GUI is not changed. Because `onClick`
  would drop that click, the client sends `web.fallback`; the server checks access and approval and
  answers with the existing `gui.open_url`. No identity token is ever included.

## 3. Client rendering

Pipeline:

1. `GuiPainter` draws a placeholder (browser glyph, app title, host, "Load" button) or the live
   surface texture inside `element.rect`, clipped to the GUI and to the element.
2. The surface size follows the real framebuffer pixels of the page area after `GuiFit` scaling,
   capped at 1280 × 720, so text stays sharp on any GUI scale. Device pixel ratio stays 1. Resizes are
   debounced by about 200 ms.
3. JCEF's `onPaint` buffer is only valid during the callback, so copy it there into a spare buffer. The
   newest frame wins and older ones are dropped. The render thread uploads only dirty rectangles and
   never waits on a CEF lock.
4. Cap at 30 fps while visible, 5 fps when idle, 0 when the screen is covered or minimized. For scale:
   720p BGRA at 30 fps is about 110 MB/s of copying, so partial uploads matter. Hardware-shared textures
   are a later optimization, only if step 0 shows the need.
5. Dispose the browser when the GUI closes. CEF itself and its helper processes stay alive until game
   exit, because CEF cannot restart in one process. An optional warm cache can come later.
6. Handle a renderer crash (`onRenderProcessTerminated`): show a translated message with "Reload" in
   the page area. The game continues.

Texture details: use the 26.3 dynamic texture API (`NativeImage` + `DynamicTexture` or the current
equivalent). Check the exact class and method names with `javap`; 26.x renamed several rendering
types. CEF delivers BGRA, so check the required channel swap. Upload on the render thread only.

The editor canvas always draws the placeholder in the first version. A live page in the editor is a
later optional feature.

## 4. Input

The web element has a **focus state**. Without focus, the GUI behaves normally. Clicking the page
focuses it and forwards that click. `Esc` releases focus; a second `Esc` closes the GUI. A small
translated hint appears while the page is focused. A page cannot receive `Esc`, so it can never
trap the player.

- Mouse: position in GUI pixels mapped to page pixels (`client-common`, unit-tested with `GuiFit`
  scales), left/right/middle buttons, drag, wheel. 26.x uses SDL3 (`MOUSE_BUTTON_LEFT = 1`,
  `RIGHT = 3`) and CEF uses 0/1/2. Send mouse leave when the pointer exits the rect.
- Keyboard: `KeyEvent.shortcutKey()` for layout-aware printable keys, plus `charTyped` for text.
  Forward only while focused. Do not trigger Minecraft keybinds, inventory keys or chat while the
  page has focus. Test German layouts, including AltGr for `@`.
- Text composition/IME is the weak spot. Start with Latin input and a clear warning; then test CJK
  and compose events. If IME cannot be made reliable, document it as a known limitation.
- Clipboard: `Ctrl+C`, `Ctrl+X` and `Ctrl+V` work as player actions in the focused page. Page scripts
  are denied clipboard reading. This is not server-configurable.
- Block devtools keys (`F12`, `Ctrl+Shift+I/J`), `F11`, `Ctrl+R`, `Ctrl+P`, `Ctrl+S` and browser
  shortcuts that escape the element. `Alt+Left/Right` can map to back/forward.
- Cursor: use the normal Minecraft cursor; do not capture the mouse and do not hide it.
- Release focus and stop forwarding when the game window loses focus, to avoid stuck keys.
- Controllers and touch are not supported in the first version.

## 5. Consent, browser chrome and navigation

**Consent** is client-side and comes before any network request to the page:

- The placeholder shows the app title and the real host. Nothing loads before the player clicks.
- The first click shows a mod-owned screen: this server wants to show a page from this host; the site
  sees your IP address; with `identity: signed` also "the site learns your player name". Actions:
  "Seite laden" / "Nicht laden", plus an optional "Für diesen Server und diese Seite merken".
- Choices are saved per server address + host in `config/mygui-web.json`. A client setting offers
  "always ask" (default), "ask once per site", or "never load pages". Any setting that weakens this
  is the player's alone; no message from the server can change it.
- A new host in `navigate` for the same app asks again.

Draw a small chrome around the page, owned by the mod (the page cannot cover it):

- Back, forward, reload.
- Read-only address label with the real current host and a lock icon for HTTPS.
- "Open in browser" (existing confirm flow) and "Close page".
- A permanent one-line notice: "This page is provided by the server. Do not enter passwords."
  Translated, and non-dismissible in the first version.

Navigation rules:

- The top-level page must match `navigate`; subresources must match `navigate` or `resources`.
- Links inside `navigate` navigate in place.
- Links outside are cancelled and offered through `ConfirmLinkScreen`, showing the full URL, and only
  after a real player click in the page. Script-started navigation without a click is dropped with a
  toast, so a page cannot spam dialogs. Never load them in the embedded surface.
- Redirects are checked after every hop, not only for the first URL.
- `window.open`, `target=_blank`, downloads and JS dialogs (`alert`, `confirm`, `prompt`) are
  blocked. Show a toast for blocked popups/downloads.
- Certificate errors are never bypassed.
- HTTP is rejected; HTTPS only. No mixed content.
- Send `Accept-Language` from the player's locale, and add `MyGUI/<version>` to the user agent so
  site owners can tell the traffic apart.

## 6. Page-to-server events (JS bridge)

After `web.open`, the client provides this API:

```js
const result = await window.mygui.send("open_vip_gui"); // { status: "ok" }
```

- **Only in the top-level frame on a `navigate` origin**, checked by the native side against the
  frame's real URL at call time. Iframes and pages on `resources` origins get no bridge. An ad or
  embedded widget must not be able to trigger actions.
- Use CEF's message router rather than a script that posts into a global channel. Page scripts must not
  be able to read or fake the origin.
- Only names in the app's `events` are accepted. Unknown names are dropped and logged.
- **No payload in the first version.** The first design allowed a string map "for logging only", but
  that creates a misleading API and a path for personal data into server logs. If parameters are
  needed later, reuse the rules of `rowAction` (strict value check before filling a template).
- **A real player click within the last 2 s is required** (native check, `input: true` only). Scripts
  cannot then run actions in the background. Client throttle: at most 2 events per second.
- The server maps the event to a template action and re-checks GUI access, cooldown, approval hash and
  that the GUI is open. If the event has `confirm`, the mod-owned dialog is shown, not a page dialog.
- A modified client can send any listed event at any time. Nothing in the event grants more rights than
  the equivalent button. **Therefore never map an event to something that must be paid for.** Give
  purchases over a server-to-server path: the shop's backend calls its usual delivery plugin (for
  example over RCON or a shop plugin's own webhook). Put this warning in the editor and README.
- No bridge for read-only (`input: false`) pages.

## 7. Creator and admin experience

Creator (`mygui.creator`, no new permission node):

1. Add the "Website" element from the palette.
2. Pick an existing web app or create one: title, HTTPS URL. The host is proposed as `navigate`.
   Extra origins are under "Erweitert". Errors appear next to the field and say what to do.
3. If approval is needed, the element shows "Wartet auf Freigabe". The GUI can be saved but not released.
4. Save and release as usual. The URL is checked at save and again at load.
5. Optional event mapping: pick a template from `actions.yml` for each page event.

The inspector shows app, input toggle, resolved host, approval state and a "Test in browser" button
(external, existing confirm flow). Add a Website template to `Templates`.

A common failure deserves its own help: many sites forbid embedding with `X-Frame-Options` or CSP
`frame-ancestors`. These do not apply to a top-level page in CEF, so this usually works; but pages may
load resources from origins not in the list. The page's blocked hosts should be shown to the creator
in the editor test flow, because otherwise they just get a broken page. Log them for creators too.

Admin (`mygui.manage`, covered by the `mygui.*` bundle):

- `web.require-approval: true` (default) means a creator cannot publish a new or changed app silently.
- In-game approval: an editor list of pending apps, showing every origin and event, with
  "Freigeben" / "Ablehnen"; plus `/mygui web list|info|approve|deny|remove <app>` for the console.
  `info` shows the same data, because approval without seeing it is worthless.
- A notice to online admins when an app starts waiting, so a creator doesn't wait silently.
- Every load, blocked navigation, blocked request and event is logged with player UUID, app and
  host. Do not log query strings, fragments or tokens.
- The planned MCP access must not create, change or approve web apps.

Translations: `mygui.element.web`, `mygui.prop.web_app`, `mygui.prop.web_input`, `mygui.web.load`,
`mygui.web.loading`, `mygui.web.blocked`, `mygui.web.error`, `mygui.web.notice`,
`mygui.web.focus_hint`, `mygui.web.crashed`, `mygui.web.consent.*`, `mygui.web.pending`, plus validation
keys `mygui.validation.web_app`, `web_app_missing`, `web_app_not_approved`, `web_disabled`,
`web_domain`, `web_events`, `web_overlap`, `web_too_small`, `web_multiple`. Both `en_us.json` and
`de_de.json`, plus the Paper message files for the command output. German uses "du", and long texts
must fit the placeholder.

## 8. Security model

This feature runs untrusted remote code on the player's machine. Security is the main cost.

| Threat | Mitigation |
|---|---|
| Malicious server pushes a page at players | Click to load, client-side consent per server + host, client setting "never", no server override |
| Phishing / credential theft | Permanent notice, real host in mod-owned chrome, no frameless mode, no overlapping elements, no password manager, admin approval |
| Bait and switch after approval | Approval bound to a content hash; any edit requires new approval |
| Identity forgery at the site | No player names in URLs; short-lived signed token with one-time `jti` |
| Malicious/compromised website | Chromium sandbox on, kept up to date, no devtools, no downloads, no popups, no file access, no OS integration |
| Stale Chromium with known holes | Show the build age; after 90 days warn, after 180 days refuse to load pages until updated (external browser still works) |
| Private-network scanning from the player's PC | Reject IP literals and `localhost`/`.local`; resolve and reject loopback, RFC1918, CGNAT, link-local, multicast, ULA, IPv4-mapped IPv6; apply to every request |
| DNS rebinding | Filtering proxy resolves, checks, and connects to the checked address |
| Tracking / IP disclosure | Disclosed on the consent screen; only approved hosts; server-side relay is the only real fix and is out of scope |
| Cookie/session leakage between servers or apps | Isolated in-memory request context per server + app, no `cache_path`; never share the OS browser profile |
| Cross-app data leaks | No shared cache, no localStorage reuse across apps, no `file://`, no custom schemes |
| Download / upload / clipboard exfiltration | Downloads and uploads blocked, page clipboard reads denied |
| Permissions (camera, mic, geolocation, notifications, MIDI, USB) | Deny all; no permission UI in the first version |
| WebRTC leaks | Disable WebRTC or set a policy of proxied traffic only; check the switch names against CEF |
| JS bridge abuse | Top frame + `navigate` origin only, click required, listed names, no payload, no command text, rate limit |
| Forged events from a modified client | Same trust model as `gui.click`; never map to anything that must be paid |
| Spoofed Minecraft or MyGUI UI inside the page | Chrome is outside the page; page never gets fullscreen; consent screens appear only outside the page area |
| Resource exhaustion | One surface per player, 30 fps cap, 1280 × 720 internal cap, idle throttling, request/event limits |
| Certificate errors / mixed content | Never bypass, HTTPS only, block HTTP subresources |
| Supply-chain risk in JCEF natives | Pin version and SHA-256, optional companion mod, no runtime download, verify hashes before each extract and run |
| Linux sandbox failures | Do not silently add `--no-sandbox`; detect failure and fall back with a translated message |

Additional rules:

- `WebUrlPolicy` lives in `common` as a pure class and is applied by **both** client and server. The
  client also applies its own hard blocks, because it does not trust the server's lists. DNS checks only
  happen on the client: the server never fetches these URLs.
- **The local proxy is required for any public release**, not an optional extra. CEF starts with
  `--proxy-server=127.0.0.1:<ephemeral>`. For HTTPS the proxy sees only host and port from `CONNECT`, so
  it enforces origins (port 443 or listed port), and CEF's request handler enforces paths and schemes.
  Use both layers:
  - Chromium implicitly bypasses proxies for loopback, so the request handler must still block those.
  - Disable QUIC (`--disable-quic`) and built-in secure DNS, because they can route around the proxy.
  - Test service workers and WebSockets; if a service worker escapes the handler, disable service workers.
  - Accept connections from loopback only. Stop it at game exit.
- A page can never trigger a MyGUI action that the player could not trigger with a visible button.
- Native files live in a version- and hash-named folder under the game directory. Never load natives
  from a world or server-provided path.
- Privacy: the player's IP and possibly name reach third parties. Server operators in the EU likely have
  duties here (GDPR). Add a README note that points this out; it is not legal advice.

## 9. Limits and configuration

Add to `Limits`:

```java
public static final int MAX_WEB_APPS = 64;
public static final int MAX_WEB_ORIGINS = 8;
public static final int MAX_WEB_ORIGIN_LENGTH = 256;
public static final int MAX_WEB_URL_LENGTH = 1024;
public static final int MAX_WEB_EVENTS = 16;
public static final int MAX_WEB_EVENT_NAME = 32;
public static final int MAX_WEB_INTERNAL_WIDTH = 1280;
public static final int MAX_WEB_INTERNAL_HEIGHT = 720;
public static final int MIN_WEB_WIDTH = 160;
public static final int MIN_WEB_HEIGHT = 100;
public static final int MAX_WEB_FPS = 30;
public static final int WEB_IDLE_FPS = 5;
public static final int MAX_WEB_REQUESTS_PER_MINUTE = 10;
public static final int WEB_TOKEN_SECONDS = 60;
```

A visible page is never auto-disposed on idle, because that would lose typed form data; it only drops
to the idle frame rate.

Server configuration (`config.yml`):

```yaml
web:
  enabled: false                 # opt-in, like MCP
  require-approval: true
  allowed-domains: []            # empty = any approved app; entries are an extra filter
  log-events: true
```

Client settings (`config/mygui-web.json`, in the editor settings screen and on the consent screen):
consent mode, audio (default off, `--mute-audio`), saved consents with a "Forget" button. Audio and
clipboard are deliberately **not** server settings, because the player decides them.

Disabling `web` does not break already released GUIs: `PlayerView` turns web elements into fallback
buttons. Saving a new web element while disabled is rejected with `mygui.validation.web_disabled`.

## 10. Packaging

- Ship the JCEF integration as a **separate optional companion mod** (`mygui-web`), not inside the
  main mod jar. The main mod stays small and works without it.
- Provide one companion jar per OS/arch (Windows x64 and arm64 if available, macOS x64/arm64, Linux
  x64/arm64) instead of a multi-hundred-MB universal jar. Check the host's file-size limit and rules on
  native binaries in step 7; the Modrinth limit could not be confirmed during planning. If jars don't
  fit, the fallback is a verified download started by an explicit player action, never a silent one.
- The main mod shows a translated hint with a link when a GUI needs the companion; no silent
  download and no auto-execution of natives.
- Pin the exact JCEF build, publish its SHA-256, and verify the native extraction directory.
- `build_all.bat` and `deploy.ps1` must not bundle or copy the companion unless asked, so normal builds
  stay fast. Keep it out of the default `./gradlew build` if native downloads would slow it down.
- **Update duty:** every stable Chromium security release with exploited holes should lead to a
  companion update. This is a standing obligation. Decide before release who does that (question 1).
- Document that Chromium needs 150–300 MB RAM (replace with measured numbers) and that some Linux
  setups (Flatpak, Steam Deck, missing sandbox helpers) may not work.

## 11. Staging and effort

| Step | Content | Days |
|---|---|---|
| 0 | **Feasibility spike (gate):** JCEF OSR in a dev client, one HTTPS page, mouse + keyboard, texture, close/reopen, all questions and pass criteria above, on Windows, Linux, macOS | 4–6 |
| 1 | Model: `web` element, `WebApp`, `WebUrlPolicy`, schema 5, limits, validator, `PlayerView`/`PreviewView` handling, protocol 5, handshake, tests | 2–3 |
| 2 | Server: app store, approval hash, tokens, `web.*` and `editor.web.*`, fallback path, config, `/mygui web`, messages, tests | 4–5 |
| 3 | Client: provider interfaces, `client-web` surface, lifecycle, crash handling, texture upload, `GuiPainter` branch, input/focus, chrome, consent | 6–8 |
| 4 | Filtering proxy, CEF hardening (downloads, popups, permissions, certificates, QUIC, WebRTC), engine age check, security tests | 4–5 |
| 5 | Editor: palette entry, inspector, app dialog, approval list, validation messages, translations | 3–4 |
| 6 | JS bridge `window.mygui.send`, click requirement, template mapping, result reply, rate limits | 2–3 |
| 7 | Packaging: companion mod, per-platform jars, checksums, install docs, fallback UX | 3–4 |
| 8 | Manual testing on all target OSes, performance, privacy text, docs | 4–6 |

Total roughly **28–38 working days** after the spike, plus ongoing Chromium update maintenance. If
step 0 fails, stop and keep `open_url`.

**Release gates:**

- **Internal (steps 1–3):** dev builds only, the feature can only be enabled in a dev environment.
- **Display beta (+ step 4, 5, 7):** `input: true` without bridge. Already covers rules, maps, news and
  dashboards, and shows whether anybody wants it. **Reassess here whether step 6 is worth doing.**
- **Full release (+ step 6, 8):** only with a passed security checklist and an accepted update duty.

Do not implement all steps in one change. Step 0 is a throwaway prototype and should not be merged
as production code.

## 12. Testing

Unit tests (pure, no Minecraft):

- `common`: `WebUrlPolicy` (HTTPS only, userinfo, ports, IP literals, decimal/octal/hex IPv4 forms,
  IPv4/IPv6 private ranges, IPv4-mapped IPv6, trailing dot, punycode/IDN look-alikes), schema
  migration, validator rules (overlap, size, count, forbidden fields), limits, protocol round-trip.
- `client-common`: coordinate mapping, focus state machine, consent decisions, event throttle.
- `server-core` with fake bridge: web data absent from `PlayerView`, `PreviewView` and `gui.open`;
  fallback for clients without web; `web.fallback` access checks; `web.request` rejected for unopened
  GUIs, for `gui.view`, for unapproved apps, and for non-web elements; a changed app loses approval;
  old `sid` dropped after close; `web.event` access, cooldown and rate limit; button and event cooldowns
  stay separate; token signature, expiry, and that secrets appear in no outgoing message or log.

Gametest (`client-mc26/src/gametest`): use a fake `WebSurface` provider so CI needs no Chromium.
Verify the element renders, input reaches the surface, consent is required before `web.request`,
`web.event` is sent, `web.close` disposes it, and the fallback button appears without the provider.

Manual testing needs a local page, but the policy blocks `localhost`. Allow loopback only when
`FabricLoader.isDevelopmentEnvironment()` is true, with a visible warning; add a unit-tested guard so it
can never be on in a release. Put a small hostile test page in `test-env/`.

Manual, with the real companion:

1. Load a simple static page, scroll, follow an in-site link.
2. Submit a form; check text input, German layout, paste, shortcuts and focus release with `Esc`.
3. Try a page outside the allowlist; confirm it opens externally after confirmation. Then trigger it
   from a script in a loop and confirm no dialog appears.
4. Try `http://127.0.0.1`, `http://192.168.1.1`, `file:///`, `data:`, a redirect to a private IP,
   `nip.io` rebinding, `javascript:` link, download, `window.open`, devtools key, camera prompt, a
   service worker, a WebSocket, and WebRTC.
5. Call `mygui.send` from an iframe, a `resources` origin, and a timer without click: all must fail.
6. Close and reopen the GUI; check that the renderer process is gone and the helper count does not grow
   (CEF itself remains until game exit, by design). Quit the game; check that no process remains.
7. Disconnect while loading; kill the renderer process; check no orphan process or crash.
8. Measure frame time and RAM at 512 × 320 and 1280 × 720, 30 fps, with the game at normal render
   distance. Compare with the pass criteria.
9. Open the external-link confirmation and cancel; typed form data must still be there.
10. Repeat on Windows (with Defender on), macOS and Linux; test a client without the companion.

## 13. Documentation to update

- `docs/ARCHITEKTUR.md`: protocol 5, schema 5, element type, web app store, security table, limits,
  changelog/roadmap section.
- `README.md`: feature, companion install, config, `/mygui web`, creator workflow, signed identity,
  payment warning, privacy note.
- `AGENTS.md`: repository layout (`client-web`, `mygui-web`), build note, the two trust boundaries, and
  the fact that this is optional.
- This file: mark status and adjust estimates after the spike.

## 14. Risks

| Risk | Impact |
|---|---|
| JCEF compatibility with MC 26.3's render loop and SDL3 | High; step 0 decides |
| Memory/CPU on low-end PCs | High; click-to-load and caps help, but Chromium is heavy |
| Native packaging and OS coverage | Medium–high; per-platform jars, Linux sandbox issues |
| Antivirus false alarms from extracted helpers | Medium; test early, document, use a stable location |
| Chromium security updates | Ongoing, permanent; a stale engine is a real risk, hence the age limit |
| Malicious servers using it against players | High; client-side consent, companion is opt-in |
| Reputation damage from a security incident | High; a mod that runs Chromium for any server attracts attention; display beta limits exposure |
| Phishing and player IP disclosure | High; approval, chrome, notice, consent; server-side relay is out of scope |
| Admins map a paid item to a page event | High for that server; warnings in editor and README |
| Low adoption after high cost | Medium–high; few players install a 200+ MB companion; assess at the display beta |
| Creator expectations ("it's a browser, so everything works") | Medium; document unsupported media/WebGL/popups early |
| Protocol/schema bump breaks old clients | Expected; announce the update |
| Scope creep into a full browser | High; keep non-goals explicit |

## 15. Open questions for the maintainer

1. **Who publishes Chromium updates, and how quickly?** This is a permanent duty. If nobody can commit
   to it, recommendation: don't release this feature.
2. Is there a real use case that `open_url` and in-game GUIs can't cover? Recommendation: name one or
   two concrete pages before step 0.
3. Is the companion mod acceptable, or must the main mod be self-contained even at ~300 MB?
   Recommendation: companion.
4. Which OS/arch must be supported first? Recommendation: Windows x64 and Linux x64, with macOS as a
   later stage if step 0 shows problems.
5. Is it acceptable that a page sees the player's IP address? If not, the server-side relay becomes a
   hard requirement and the cost roughly doubles. Recommendation: accept, with disclosure.
6. Should the first release stop at the display beta? Recommendation: decide there, using real demand.
7. Are the spike pass criteria right? Recommendation: use the table above.

Decided in this plan, unless the maintainer objects: click to load with client-side consent, approval
of every app version on by default, no audio by default, in-memory sessions only, templates only (no
free-text commands) and no event payload in the first version, current 26.x only per project policy.

## Appendix: rejected alternative — server-side rendering

The Paper plugin runs a headless Chromium and streams frames to the client (`web.frame`, chunked,
JPEG/WebP, 10–20 fps), while `web.input` sends mouse/keyboard events back.

Pros: no companion mod, the page never sees the player's IP, no remote code on the player's PC, one
browser version to maintain, works on any MyGUI client.

Cons: every interaction is a network round trip (bad for typing and dragging), bandwidth scales
with players × frame rate, CPU cost per session, server-side cookies and SSRF, a headless browser
is a large dependency on a game server, and a browser crash affects all sessions on that server.
It also weakens the "real local browser" feel. Revisit only if the companion-mod approach is
rejected or if a read-only dashboard mode is wanted for players without the companion.

## Appendix: sources for the engine state

Checked 2026-11-02; check again before step 0.

- [MCEF on GitHub](https://github.com/Ruinscraft/mcef/) and [MCEF versions](https://moddex.gg/mod/mcef)
- [jcefmaven build 146.0.10](https://github.com/jcefmaven/jcefsampleapp/releases/tag/146.0.10)
- [Archived jcefbuild](https://Www.GitHub.com/jcefbuild/jcefbuild/releases)
- [RFC 8828: WebRTC IP handling](https://www.rfc-editor.org/rfc/rfc8828.html)
