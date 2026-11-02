# Plan: Befehle an Buttons und GUI-Zugriff im GUI-Creator

Status: Planung, noch nichts umgesetzt. `AGENTS.md` ist bereits angepasst (siehe Abschnitt 9).
Basis: Analyse des Repos durch vier Lese-Subagents und Stichproben im Code.

## 0. Entscheidungen des Maintainers (Stand)

- Der Creator ist ein Admin. Er darf Befehle frei eintragen (Freitext), also alle Befehle, die er selbst ausführen darf.
- Freitext-Befehle darf nur eingeben, wer `mygui.creator` hat (also wer GUIs erstellt). Wer nur `mygui.manage` hat, ändert Zugriffsregeln, aber keine Befehle.
- Jeder Button hat eine Ausführungsart, die der Creator wählt: **Spieler-Befehl** (der Klicker führt ihn aus) oder **Konsolen-Befehl** (Ausführung mit Konsolenrechten).
- Der Server prüft die Rechte **beim Speichern** (Creator) und **beim Klick** (Klicker), je nach Ausführungsart.
- Konsolen-Freitext bleibt möglich.
- Pro GUI ist einstellbar, wer sie öffnen darf und mit welchen Rechten. Das sieht man in der GUI-Liste. Bearbeiten darf es, wer Admin ist oder das Recht zur GUI-Verwaltung hat.
- `AGENTS.md` darf angepasst werden. Das ist erledigt (Abschnitt 9).

## 1. Ausgangslage

- Buttons können heute Befehle aus `actions.yml` ausführen: `Element.action` mit `RUN_PLAYER` / `RUN_CONSOLE` und `ref` (`common/.../model/ActionType.java`, `Element.java`).
- Der Client schickt `gui` + `element`. Der Server holt die Aktion aus seiner GUI-Kopie und den Befehl aus `ActionWhitelist` (`MyGuiServer.java:202-234`).
- Öffnen einer GUI prüft `mygui.use.<gui>` oder `mygui.use.*` (`MyGuiServer.java:403`). `mygui.use.*` ist per Default `true` (`plugin.yml:19-21`). Es gibt keine Möglichkeit, die Sichtbarkeit einer GUI im Editor festzulegen.
- Der Creator kann keinen Befehl frei eintragen und sieht keine Beschreibung oder Ausführungsart.

## 2. Phase 0: Härtung (vor allen Features)

| # | Stelle | Problem | Vorschlag |
|---|---|---|---|
| 0.1 | `server-paper/.../MyGuiPlugin.java:72` | `as` wird fail-open geparst: alles außer `player` wird Konsole. | Strikt parsen (`player` / `console`), sonst Fehler beim Laden und Eintrag verwerfen. |
| 0.2 | `plugin.yml:19-21`, `Permissions.java` | Ohne `permission` darf jeder mit `mygui.use.*` einen Konsolenbefehl auslösen. | Konsolenbefehle brauchen eine Permission, siehe 4.2. Ohne Angabe Warnung beim Laden. |
| 0.3 | `MyGuiServer.java:210` | Unbekannter oder fehlender `type` ergibt NPE im `switch`. Der Validator läuft beim Laden nicht (`GuiStore.java:41`). | Null-Guard, beim Laden validieren, ungültige Elemente loggen. |
| 0.4 | `GuiStore.java:54` | Fehlendes `ref` führt zu `TreeMap.get(null)`-NPE. | Ref-Prüfung vor Lookup. |
| 0.5 | `ActionWhitelist`, `Limits` | Keine Grenzen für Einträge, Befehlslänge, Aktionen pro GUI. | `Limits.MAX_ACTIONS`, `MAX_COMMAND_LENGTH`, `MAX_PERMISSION_LENGTH`. |
| 0.6 | `MyGuiServer.onClick`, `PaperBridge` | Kein Log bei Ausführung, kein Cooldown. | Logging auf Info-Level. Cooldown optional (6.9). |
| 0.7 | `docs/ARCHITEKTUR.md:44` | Nennt `editor.save`, der Code verwendet `editor.commit`. | Doku korrigieren. |
| 0.8 | `plugin.yml:4` | `api-version: '26.1'`, Build gegen Paper-API `26.3`. | Prüfen, ob `26.3` gesetzt werden soll. |

## 3. Feature A: Befehle an Buttons

### 3.1 Im Creator

Der Button-Inspector bekommt:

1. **Befehlsfeld** mit Freitext (ohne führendes `/`). Alternativ eine Vorlage aus `actions.yml` (Name, Beschreibung).
2. **Ausführungsart**, auswählbar: `Als Spieler` oder `Als Konsole`. Standard ist `Als Spieler`.
3. **Erforderliche Permission** (Feld, Pflicht bei Konsole, optional bei Spieler). Vorschlag beim Konsolen-Modus: `mygui.button.<gui>.<element>`, der Creator darf ihn ändern.
4. Warnhinweis bei `Als Konsole`: „Alle Spieler mit dieser Permission erhalten die Rechte des Befehls.“

### 3.2 Datenmodell

```json
{ "action": { "type": "run_player", "command": "warp spawn", "permission": "mygui.button.shop.buy" } }
```

- `type`: `run_player` oder `run_console`. Die Ausführungsart wird durch den Typ bestimmt.
- `command`: Freitext (max. `Limits.MAX_COMMAND_LENGTH`). Ein Element hat entweder `ref` (Vorlage aus `actions.yml`) oder `command`, nicht beides.
- `permission`: optional bei `run_player`, Pflicht bei `run_console`.
- `GuiDefinition.SCHEMA` 1 → 2 mit Migrationsschritt (`SchemaMigrator`). Alte GUIs bleiben gültig.

### 3.3 Protokoll

- `editor.list.result`: additive Felder `commands` (Befehlsnamen, die der Creator ausführen darf) und `actionInfo` (Vorlagen mit Name, `as`, Beschreibung). Kein `VERSION`-Bump.
- Nie der Befehlstext einer Vorlage an den Client senden.
- Der Befehlstext kommt nur über `editor.commit` (GUI-JSON) zum Server.

## 4. Prüfregeln

### 4.1 Beim Speichern (`editor.commit`, Creator)

1. Nur `mygui.creator` darf Befehlstext speichern. Ohne dieses Recht wird ein Befehl abgelehnt (`mygui.error.no_permission`), auch wenn der Absender `mygui.manage` oder `mygui.admin` hat.
2. Befehl: Länge, keine Zeilenumbrüche oder Steuerzeichen, führendes `/` entfernt, nur `%player%` als Platzhalter.
3. Befehlsname existiert in der CommandMap (`Bukkit.getCommandMap()`), und der Creator darf ihn ausführen (`Command.testPermissionSilent(creator)`). Sonst `mygui.validation.command_unknown` / `command_no_permission`.
4. Konsolen-Modus: `permission` muss gesetzt und gültig sein. Sonst `mygui.validation.permission_required`.
5. Permission-Format: `[a-z0-9._-]{1,64}`. Keine Wildcards.

### 4.2 Beim Klick (`gui.click`, Klicker)

Der Server prüft vor jeder Ausführung:

| Ausführungsart | Prüfung | Bei Fehler |
|---|---|---|
| `run_player` | Klicker darf den Befehl ausführen: neue Bridge-Methode `canRunCommand(player, command)` (Paper: `CommandMap` + `testPermissionSilent(player)`). Wenn `permission` gesetzt, zusätzlich `hasPermission(player, permission)`. | `mygui.error.no_permission`, nichts ausführen |
| `run_console` | `permission` vorhanden und `hasPermission(player, permission)`. | `mygui.error.no_permission`, nichts ausführen |

- Danach `performCommand` (Spieler) bzw. `dispatchCommand` (Konsole). Ausführung wird immer geloggt: wer, welche GUI, welcher Button, welcher Befehl, welche Ausführungsart.
- Die Prüfung ist zusätzlich zu der von Paper (`performCommand` prüft ohnehin), damit der Fehler klar gemeldet wird.

### 4.3 Bridge-Erweiterung

`PlatformBridge` (`server-core`) bekommt `canRunCommand(UUID player, String command)`. Die Methode ist platformneutral in der Signatur; die Paper-Implementierung nutzt die CommandMap. `MyGuiServerTest` bekommt einen Fake dazu.

## 5. Feature B: GUI-Zugriff und GUI-Liste

### 5.1 Öffnen-Regel pro GUI

Drei Modi, im Editor pro GUI einstellbar:

| Modus | Bedeutung | Entspricht heute |
|---|---|---|
| `all` (Standard) | Jeder darf öffnen, sofern `mygui.use.<gui>` oder `mygui.use.*` vorhanden ist. | ja |
| `permission` | Nur Spieler mit dem angegebenen Node (z. B. `shop.vip`). | neu |
| `admin` | Nur über `/mygui open` durch Admin. Spieler dürfen die GUI nicht öffnen, auch nicht per Button. | neu |

- Gespeichert in `plugins/MyGUI/guis/<id>.meta.json`, z. B. `{"open": {"mode": "permission", "permission": "shop.vip"}}`.
- Die Regel wird beim Öffnen **und** beim Klick auf einen `open_gui`-Button geprüft (`MyGuiServer.java:403`, `mayUse`).
- Das Meta-File ist getrennt von der GUI-JSON, damit ein Creator beim Speichern des Designs keine Zugriffsregeln ändern kann.

### 5.2 Rechte

| Recht | Bedeutung | Default |
|---|---|---|
| `mygui.creator` | Editor öffnen, GUIs gestalten (wie bisher) | op |
| `mygui.manage` (neu) | GUI-Liste bearbeiten, Öffnen-Regeln ändern, GUIs anlegen/löschen | op |
| `mygui.admin` | alles, schließt `mygui.manage` ein | op |

- Freitext-Befehle eingeben: nur `mygui.creator`. `mygui.manage` erlaubt Zugriffsregeln, aber keine Befehle.
- `mygui.manage` ist die „Berechtigung zur GUI-Verwaltung“ aus der Anforderung. Name ist ein Vorschlag, siehe 6.4.
- Jede Änderung der Zugriffsregeln wird am Server mit `mygui.manage` geprüft.

### 5.3 GUI-Liste im Editor

- Tabelle mit: Name, ID, Öffnen-Regel (Text, z. B. „Jeder“, „Nur mit `shop.vip`“, „Nur Admin“), Anzahl Befehle, davon Konsole (Warnfarbe).
- Button „Sichtbarkeit ändern“ nur sichtbar mit `mygui.manage`.
- Wer nur `mygui.creator` hat, sieht die Liste, aber ohne Bearbeitungsbuttons.
- Fehlerhafte Befehle (z. B. Permission fehlt) als Warnsymbol in der Zeile.

### 5.4 Protokoll

- `editor.list.result`: pro GUI zusätzlich `access` (Modus und Node) und `commandCount`, `consoleCount`.
- Neu C→S `editor.access`: `{gui, mode, permission}`. Server prüft `mygui.manage`, validiert den Node, schreibt `<id>.meta.json`.
- Neu S→C `editor.access.result`: `{gui, ok}` oder Fehlerschlüssel.
- Beide Nachrichten sind neue Typen, also kein `VERSION`-Bump nötig (alte Clients ignorieren sie).

## 6. Entscheidungen

| # | Frage | Entscheidung / Empfehlung |
|---|---|---|
| 6.1 | Konsolen-Freitext erlauben | **Ja** (Maintainer). Nur mit Pflicht-Permission (4.1), Warnhinweis im Editor, Log beim Klick. |
| 6.2 | Standard-Ausführungsart | Als Spieler. |
| 6.3 | Klicker-Prüfung bei Spieler-Befehlen | Befehlsrecht über CommandMap (4.2) plus optional Button-Permission. |
| 6.4 | Name des GUI-Verwaltungsrechts | Vorschlag: `mygui.manage`. Alternative: `mygui.guilist`. |
| 6.5 | Speicherort der Zugriffsregeln | Getrennte Datei `guis/<id>.meta.json`, Änderung nur über `editor.access`. |
| 6.6 | Öffnen-Modi | `all`, `permission`, `admin` (5.1). |
| 6.7 | Vorschläge beim Tippen | Phase 1: Befehlsnamen aus der CommandMap, gefiltert nach Creator-Recht. Phase 3: Argumente über `CommandMap.tabComplete` (Haupt-Thread). |
| 6.8 | Vorlagen in `actions.yml` | Bleiben als optionaler, sicherer Weg bestehen. |
| 6.9 | Cooldown pro Button | Später, nicht in Phase 1. |

## 7. Umsetzungsphasen

**Phase 0: Härtung** (Abschnitt 2)
- `as` strikt, Null-Guards, Limits, Logging, Doku-Korrektur.
- Tests: fake `PlatformBridge`, unbekannter `as`-Wert, fehlendes `ref`, NPE-Fälle.

**Phase 1: Befehle an Buttons**
- Datenmodell `command`/`permission`, `SCHEMA` 2, Migration.
- Prüfung beim Speichern (4.1) in `editor.commit`, Prüfung beim Klick (4.2), `canRunCommand` in `PlatformBridge` und `PaperBridge`.
- Client: Befehlsfeld, Ausführungsart, Permission-Feld, Warnhinweis, Fehler am Element.
- Vorschläge für Befehlsnamen mit Tastatur (Popup-Hook, Tab/Pfeile/Enter/Esc).
- Tests: Prüfregeln, Migration, Parser, `expand`.

**Phase 2: GUI-Zugriff und GUI-Liste**
- `guis/<id>.meta.json`, Öffnen-Modi bei `open` und `open_gui` prüfen.
- `editor.access` und `editor.access.result`, Prüfung `mygui.manage`.
- GUI-Liste im Editor mit Zugriffsspalte, Warnungen und Bearbeiten-Dialog.
- `plugin.yml`: `mygui.manage` anlegen, `mygui.admin` als Kind.
- Tests: Modi, Rechteprüfung der Zugriffsänderung (fake Bridge), Meta-Datei lesen und schreiben.

**Phase 3: Argument-Vorschläge und Warnungen**
- `editor.suggest` (C→S), `CommandMap.tabComplete` auf dem Haupt-Thread, Antwort `editor.suggest.result`.
- Warnungen für Konsolen-Befehle in der Vorschau.

**Phase 4 (optional):** Befehlsvorlagen mit Argumenten.

## 8. Betroffene Dateien

| Bereich | Datei | Änderung |
|---|---|---|
| Modell | `common/.../model/Action.java`, `GuiDefinition.java` | `command`, `permission`, `SCHEMA` 2 |
| Migration | `common/.../SchemaMigrator.java` | Schritt 1 → 2 |
| Validator | `common/.../validation/GuiValidator.java:95-115` | Befehls- und Permission-Regeln |
| Protokoll | `common/.../protocol/Protocol.java` | `editor.access`, `editor.access.result`, Phase 3 `editor.suggest` |
| Limits | `common/.../Limits.java` | `MAX_ACTIONS`, `MAX_COMMAND_LENGTH`, `MAX_PERMISSION_LENGTH` |
| Server-Kern | `server-core/.../MyGuiServer.java` (Router 140-172, `onClick` 202-234, `onEditor` 277-298, `mayUse` 403) | Prüfungen, Zugriffsänderung, `open`-Modi |
| Stores | `server-core/.../GuiStore.java` | `meta.json` lesen und schreiben |
| Whitelist | `server-core/.../ActionWhitelist.java` | `description`, `permission` |
| Bridge | `server-core/.../PlatformBridge.java`, `server-paper/.../PaperBridge.java` | `canRunCommand`, Logging |
| Paper | `server-paper/.../MyGuiPlugin.java:63-75`, `plugin.yml` | strikter `as`-Parser, `mygui.manage` |
| Beispiel | `server-paper/src/main/resources/actions.yml` | `description`, `permission` |
| Client Inspector | `client-mc26/.../screen/EditorScreen.java` (`actionInspector` 935-967, `Insp` 1098, 1199-1242, `keyPressed` 1495-1521) | Befehlsfeld, Modus, Permission, Vorschläge |
| Client GUI-Liste | `client-mc26/.../screen/EditorScreen.java` bzw. eigener Screen | Zugriffsspalte, Bearbeiten |
| Client UI | `client-mc26/.../ui/Popup.java`, `ListPopup.java` | `keyPressed`, Theme-Farben |
| Theme | `client-common/.../Theme.java` | Tokens für Liste und Warnungen |
| Lang | `de_de.json`, `en_us.json` | neue Keys |
| Tests | `common` / `server-core` Tests | Prüfregeln, Migration, Zugriffsmodi |
| Doku | `docs/ARCHITEKTUR.md`, `README.md` | Aktionen, Rechte-Tabelle, Protokoll |

## 9. Änderungen an `AGENTS.md`

Erledigt:
- Regel „Actions“: Freitext-Befehle sind erlaubt. Der Client sendet den Befehl nur beim Speichern, der Server prüft beim Speichern und beim Klick, der Server führt nur gespeicherte Befehle aus.
- Neue Regel „GUI access“: Zugriffsregeln in `guis/<id>.meta.json`, Änderung nur über `editor.access` mit `mygui.manage`.
- Datenpfad: `<id>.meta.json` erwähnt.

Noch offen (bei der Umsetzung): `docs/ARCHITEKTUR.md` (Abschnitt Aktionen, Rechte-Tabelle, Protokoll-Tabelle), `README.md` (Rechte-Tabelle, `mygui.manage`).

## 10. Prüfung

- `./gradlew build` muss grün sein (inkl. `checkLang`).
- Unit-Tests: Prüfregeln beim Speichern und beim Klick (fake Bridge), Zugriffsmodi, Migration, Parser, Limits.
- **In-Game (noch offen, keine Tests für Screens):**
  - Befehl als Spieler: Klicker ohne Recht wird abgewiesen, mit Recht wird ausgeführt.
  - Befehl als Konsole: ohne Permission-Node abgewiesen, mit Node ausgeführt, Log prüfen.
  - Creator ohne Recht auf einen Befehl: Speichern wird abgelehnt.
  - GUI-Liste: Zugriffsregel ändern, Spieler ohne Recht kann nicht öffnen, `/mygui open` als Admin klappt.
  - Nur `mygui.creator` ohne `mygui.manage`: keine Bearbeitungsbuttons.
  - Lange deutsche Texte auf Überlauf prüfen (`Ui.clip`).
- Test-Server nur über Kopie in `../Plugins/server`.

## 11. Risiken

- Konsolen-Befehle: jeder Klicker mit der Permission erhält die Rechte des Befehls. Daher Pflicht-Permission und Log.
- Befehlsname wird geprüft, Argumente nicht. Der Creator ist Admin, deshalb akzeptiert; Klicker geben keine Argumente ein.
- Permission-Nodes werden nicht geprüft, ob sie existieren. Ein Tippfehler im Node sperrt alle Spieler aus. Die GUI-Liste zeigt deshalb den Node, und die Einstellung ist nur für `mygui.manage` änderbar.
- Vorschlagsliste blockiert Tastatur: Popup-Slot und Tastenreihenfolge beachten.
- Inspector-Zweipass-Regel: `suggestField` muss in beiden Pässen gleich layouten.
- `EditBox`-Suggestion in MC 26.3 ungeprüft.
- `CommandMap.tabComplete` nur auf dem Haupt-Thread.
