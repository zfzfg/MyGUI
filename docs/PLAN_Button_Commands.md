# Plan: Befehle an Buttons und GUI-Zugriff im GUI-Creator

Status: Planung, noch nichts umgesetzt. `AGENTS.md` ist teilweise angepasst (Abschnitt 13).
Basis: Code-Stand `ca19fad`. Zeilenangaben sind daran geprüft, Paper-Signaturen per `javap` an `paper-api` 26.3 (Build 231). Laufzeitverhalten von Paper ist damit noch nicht geprüft, siehe Abschnitt 12.

## 0. Entscheidungen

### 0.1 Vom Maintainer festgelegt

- Der Creator ist ein Admin. Er darf Befehle frei eintragen (Freitext), also alle Befehle, die er selbst ausführen darf.
- Freitext-Befehle darf nur eingeben, wer `mygui.creator` hat. Wer nur `mygui.manage` hat, ändert Zugriffsregeln, aber keine Befehle.
- Jeder Button hat eine Ausführungsart, die der Creator wählt: **Spieler-Befehl** (der Klicker führt ihn aus) oder **Konsolen-Befehl** (Ausführung mit Konsolenrechten).
- Der Server prüft die Rechte **beim Speichern** (Creator) und **beim Klick** (Klicker), je nach Ausführungsart.
- Konsolen-Freitext bleibt möglich.
- Pro GUI ist einstellbar, wer sie öffnen darf und mit welchen Rechten. Das sieht man in der GUI-Liste. Bearbeiten darf es, wer Admin ist oder `mygui.manage` hat.

### 0.2 Festgelegte Details

| Frage | Festlegung |
|---|---|
| Standard-Ausführungsart | Als Spieler. |
| Klicker-Prüfung bei Spieler-Befehlen | Befehlsrecht über die CommandMap plus optional Button-Permission. |
| Speicherort der Zugriffsregeln | `guis/<id>.meta.json`, getrennt vom GUI-JSON. |
| Öffnen-Modi | `all`, `permission`, `admin`. |
| Vorlagen in `actions.yml` | Bleiben als optionaler Weg bestehen. |
| Name des Verwaltungsrechts | `mygui.manage` (steht schon so in `AGENTS.md`). |

### 0.3 Vom Maintainer bestätigt (2026-11-02)

| # | Frage | Festlegung | Warum |
|---|---|---|---|
| D1 | Eigenes Recht für Konsolen-Befehle? | Ja: `mygui.command.console`, Standard OP. | `testPermissionSilent` ist für Befehle ohne hinterlegte Permission immer `true`. Viele Plugins prüfen erst in den Unterbefehlen. Ein Creator mit wenig Rechten könnte so einen solchen Befehl als Konsole speichern und sich selbst Rechte geben. Für OPs ändert sich nichts. |
| D2 | Wer darf GUIs löschen? | `mygui.creator` wie heute, zusätzlich `mygui.manage`. | Nur `mygui.manage` hätte Creatorn ein bestehendes Recht genommen. |
| D3 | Konsolen-Button für alle Spieler, etwa `tellraw %player% ...`? | Neues Recht `mygui.public` in `plugin.yml`, Standard `true`. Es ist bei Konsolen-Buttons vorausgewählt (D6). | Die Pflicht-Permission bleibt ohne Sonderfall im Code. |
| D4 | Zugriff auch per Befehl ändern (`/mygui access`)? | Ja, mit derselben Kernmethode und `mygui.manage`. | Admins ohne Mod und die Konsole kämen sonst nicht an die Regeln. Heißt: Die Regel in `AGENTS.md` („only through `editor.access`“) wird erweitert. |
| D5 | Unveränderte Befehle beim Speichern neu prüfen? | Nein, nur neue oder geänderte (Abschnitt 4.4). | Sonst kann ein zweiter Creator keinen Button mehr verschieben, sobald ein Admin darin einen Befehl gesetzt hat, den er selbst nicht ausführen darf. |
| D6 | Wie viel Rechte-Pflege ist zumutbar? | So wenig wie möglich: Im Normalfall wird kein einziges Recht eingetragen, und es gibt keine Nodes pro Button (0.4). | Wunsch des Maintainers. |
| D7 | Wo liegen GUI-Versionen? | Auf dem Server (7.2). | Wunsch des Maintainers. Alle Creator sehen sie von jedem PC, und sie laufen mit dem Server-Backup mit. |
| D8 | Was öffnet der Öffnen-Befehl? | Immer die neueste freigegebene Version. Speichern allein ändert für Spieler nichts. | Wunsch des Maintainers. |
| D9 | Wer sieht alte Versionen? | Nur mit Berechtigung: `mygui.versions`, Standard OP. Creator und `mygui.manage` haben sie automatisch (D6). | Wunsch des Maintainers. |
| D10 | Alte Versionen löschen? | Ja, einfach und auch gesammelt. Nur die freigegebene Version ist geschützt (7.3). | Wunsch des Maintainers. |

### 0.4 Grundsatz: wenig Rechte-Pflege

| Wer | Was einzutragen ist |
|---|---|
| OPs | Nichts, sie haben alles. |
| Normale Spieler | Nichts. `mygui.use.*`, `mygui.customize` und `mygui.public` sind Standard `true`. |
| Team-Mitglieder ohne OP | Genau ein Node: `mygui.*` (alle Editor- und Verwaltungsrechte). Die Einzelrechte aus Abschnitt 2 braucht nur, wer Rollen bewusst trennen will. |

- **Keine Nodes pro Button.** Der automatische Vorschlag `mygui.button.<gui>.<element>` entfällt.
- **Zugriff wird an einer Stelle gesteuert: pro GUI.** Wer eine GUI öffnen darf, darf ihre Buttons klicken. Soll ein Shop nur für VIPs sein, bekommt die GUI die Öffnen-Regel `shop.vip`, und das war's.
- **Ein eigenes Button-Recht bleibt möglich, aber nur als Ausnahme.** Etwa ein einzelner Admin-Button in einer sonst öffentlichen GUI.
- **Spieler-Befehle** laufen mit den Rechten des Klickers. Hat ein normaler Spieler das Recht für den Befehl nicht, hilft kein Eintrag bei MyGUI, sondern die Wahl „Als Konsole“. Der Inspector sagt das direkt am Feld.
- Neue Features folgen demselben Grundsatz: Ein neues Recht braucht einen brauchbaren Standardwert und muss im Normalfall nicht eingetragen werden.

### 0.5 Offen: braucht ein OK des Maintainers

Der Plan geht von der Empfehlung aus.

| # | Frage | Empfehlung | Warum |
|---|---|---|---|
| O1 | Laufen Befehle, wenn jemand eine alte Version öffnet? | Nein, alte Versionen sind reine Ansicht. Klicks führen nichts aus. | Eine alte Version kann einen Befehl enthalten, den ein Admin bewusst entfernt hat, etwa einen falschen Preis. Wer sie wirklich nutzen will, gibt sie frei. |
| O2 | Wer darf freigeben? | Jeder mit `mygui.creator`, mit Prüfung der Befehle (7.3). | Kein weiteres Recht (D6). Soll jede Freigabe durch eine zweite Person laufen, wäre `mygui.manage` die Alternative. |

## 1. Ausgangslage

- Buttons führen heute Einträge aus `actions.yml` aus: `Element.action` mit `RUN_PLAYER` / `RUN_CONSOLE` und `ref`. Es entscheidet das `as` des Eintrags, nicht der Typ (`MyGuiServer.java:229`).
- Der Client schickt `gui` + `element`. Der Server holt die Aktion aus seiner GUI-Kopie und den Befehl aus `ActionWhitelist` (`MyGuiServer.java:202-234`).
- `gui.open` schickt dem Spieler die **komplette** GUI-Definition (`MyGuiServer.java:109`). Das ist heute harmlos, weil dort nur Namen stehen.
- Öffnen prüft `mygui.use.<gui>` oder `mygui.use.*` (`MyGuiServer.java:403`), `mygui.use.*` ist per Default `true` (`plugin.yml:19-21`). Der Editor kann das nicht einstellen.
- Alle Editor-Nachrichten hängen an `mygui.creator` (`MyGuiServer.java:279`), auch das Öffnen des Editors (`:131`, `MyGuiCommand.java:63`).
- Slider- und Textfeld-Werte erreichen den Server nie, `gui.click` enthält nur `gui` + `element`.

## 2. Rollen und Rechte

| Aktion | Nötiges Recht |
|---|---|
| GUI öffnen | Öffnen-Regel der GUI (5.1) |
| Button klicken | Regeln beim Klick (4.5) |
| Editor nutzen, GUI laden und speichern, Texturen hochladen | `mygui.creator` |
| Spieler-Befehl eintragen | `mygui.creator`, und der Creator darf den Befehl selbst ausführen |
| Konsolen-Befehl eintragen | zusätzlich `mygui.command.console` (D1) |
| GUI-Liste ansehen | `mygui.creator` oder `mygui.manage` |
| Öffnen-Regel ändern | `mygui.manage` |
| GUI löschen | `mygui.creator` oder `mygui.manage` (D2) |
| Version speichern und freigeben | `mygui.creator` (O2) |
| Verlauf sehen, alte Version ansehen | `mygui.versions` (D9) |
| Alte Version löschen | `mygui.creator` oder `mygui.manage` |
| `/mygui open <gui> <spieler>`, `close <spieler>`, `reset`, `reload` | `mygui.admin` |

- `mygui.admin` schließt `mygui.manage` ein (`children` in `plugin.yml`), aber **nicht** `mygui.creator`. Das löst einen Widerspruch im alten Plan („admin: alles“ gegenüber „Befehle nur mit creator“).
- Alle neuen Rechte haben Standard OP, außer `mygui.public` (D3).
- `mygui.*` (Standard OP) bündelt über `children` `mygui.creator`, `mygui.command.console`, `mygui.manage` und `mygui.admin`. Damit reicht für Team-Mitglieder ein Eintrag (0.4).
- `mygui.creator` und `mygui.manage` schließen `mygui.versions` ein. Einzeln eingetragen erlaubt es nur das Ansehen, etwa für Moderatoren.

Änderungen am Gate:

- `onEditor` prüft nicht mehr pauschal `isCreator`, sondern pro Nachricht nach dieser Tabelle. Sonst kommt ein reiner `mygui.manage`-Nutzer nicht einmal an die Liste.
- `openEditor` und `/mygui edit` lassen `mygui.manage` durch. Ohne `mygui.creator` zeigt der Editor nur die Liste, ohne Vorlagen und ohne „Öffnen“.
- `welcome` und `editor.list.result` melden `creator`, `manage` und `console`. Das steuert nur die Anzeige. Die Liste liefert die Werte mit, damit Rechteänderungen ohne Reconnect ankommen.
- `editor.commit` bleibt komplett bei `mygui.creator`, damit ist die Freitext-Regel aus 0.1 automatisch erfüllt.

## 3. Härtung (vor allen Features)

| # | Stelle | Problem | Vorschlag |
|---|---|---|---|
| 3.1 | `MyGuiPlugin.java:72` | `as` wird fail-open geparst: alles außer `player` wird Konsole, auch ein fehlendes `as`. | Nur `player` / `console`. Alles andere: Eintrag verwerfen und in den Reload-Problemen melden. |
| 3.2 | `actions.yml`, `plugin.yml:19-21` | Konsolen-Vorlage ohne `permission` darf jeder mit `mygui.use.*` auslösen. | Warnung beim Laden, kein Verwerfen: Die Datei schreibt der Server-Admin selbst. `permission: mygui.public` sagt bewusst „für alle“ und nimmt die Warnung weg, auch im Beispiel `hello`. Die Pflicht gilt nur für Freitext. |
| 3.3 | `MyGuiServer.java:210`, `GuiStore.java:41` | Unbekannter `type` wird in Gson zu `null`, der `switch` wirft eine NPE. Beim Laden läuft kein Validator. | Null-Guard im Klick. `loadAll` validiert und meldet Probleme, lehnt die GUI aber nicht ab. Der Klick bleibt fail-closed. |
| 3.4 | `GuiStore.java:54`, `:59` | `TreeMap` wirft bei `null` eine NPE. Erreichbar über `MyGuiServer.java:213` (`ref` fehlt), `:300` (`gui` fehlt im Paket), `:368` (`id` fehlt im JSON, läuft vor dem Validator). | `get` und `has` liefern bei `null` leer bzw. `false`. Tests für alle drei Wege. |
| 3.5 | `MyGuiServer.java:168` | Nur `IOException` wird gefangen. `performCommand` und `dispatchCommand` können `CommandException` werfen. | Ausführung in `try/catch`, Fehler loggen, Key `mygui.error.command_failed` an den Klicker. |
| 3.6 | `ActionWhitelist`, `Limits` | Keine Grenzen für Einträge, Befehlslänge und Node-Länge. | `MAX_ACTIONS`, `MAX_COMMAND_LENGTH` (1024, `tellraw` wird lang), `MAX_PERMISSION_LENGTH` (128). |
| 3.7 | `MyGuiServer.onClick`, `Session.java:11` | Kein Log. 20 Pakete/s (Burst 40) heißt bis zu 20 Konsolenbefehle pro Sekunde durch einen Klicker. | Log auf Info-Level und Mindestabstand pro Button (6.2). |
| 3.8 | `docs/ARCHITEKTUR.md:44` | Nennt `editor.save`, der Code verwendet `editor.commit`. | Doku korrigieren. |
| 3.9 | `plugin.yml:4` | `api-version: '26.1'`, Build gegen Paper-API 26.3. | Auf `26.3` setzen und im Smoke-Test prüfen. |

## 4. Feature A: Befehle an Buttons

### 4.1 Im Creator

Das Dropdown „Aktion“ zeigt nur noch: Nichts tun, GUI schließen, Andere GUI öffnen, **Befehl ausführen**. Die Unterscheidung `run_player` / `run_console` wandert in ein eigenes Feld. Für Nicht-Programmierer ist das klarer als zwei fast gleich lautende Einträge.

```
Aktion            [ Befehl ausführen     v ]
Quelle            [ Eigener Befehl       v ]   (oder: Vorlage vom Server)
Befehl            / [ warp spawn           ]
Ausführen als     [ Spieler              v ]
Wer darf klicken  [ Alle mit GUI-Zugriff v ]   (oder: Nur mit bestimmtem Recht)
[ ] GUI danach schließen
> Mehr: Bestätigung, Wartezeit, Rückmeldung
```

- **Befehl**: Freitext, führendes `/` wird beim Tippen entfernt. Unter dem Feld steht `%player% = Name des Klickers`.
- **Ausführen als**: Nur mit `console`-Flag ist „Konsole“ wählbar. Sonst ausgegraut mit Tooltip, was fehlt.
- **Wer darf klicken**: Standard ist „Alle mit GUI-Zugriff“, der Creator muss also nichts eintragen. Bei Konsole speichert das intern `mygui.public`, bei Spieler lässt es `permission` weg. Erst „Nur mit bestimmtem Recht“ blendet ein Textfeld für den Node ein.
- **Warnhinweis** bei Konsole, in `Theme`-Warnfarbe: „Jeder, der klicken darf, führt diesen Befehl mit vollen Serverrechten aus.“
- **Hinweis** bei Spieler: „Der Klicker braucht das Recht für diesen Befehl selbst. Haben Spieler es nicht, wähle ‚Als Konsole‘.“
- **Vorlage**: Dropdown mit Name und Beschreibung, Ausführungsart nur als Anzeige (siehe 4.2).
- Wechselt der Creator den Aktionstyp, bleibt der Befehl bis zum Speichern erhalten. Heute verwirft `actionInspector` den `ref` beim Wechsel (`EditorScreen.java:944-945`).
- Die Zweipass-Regel des Inspectors gilt: Strukturwechsel setzen `inspectorDirty`. „Mehr“ ist ein Zustandswert, der beide Pässe gleich steuert.

### 4.2 Datenmodell (Schema 2)

```json
{ "action": {
    "type": "run_console",
    "command": "eco take %player% 100",
    "permission": "mygui.public",
    "closeAfter": true,
    "cooldown": 5,
    "confirm": "Wirklich für 100 Coins kaufen?",
    "feedback": "Gekauft!"
} }
```

| Feld | Regel |
|---|---|
| `type` | `run_player` oder `run_console` bestimmen bei `command` die Ausführungsart. |
| `command` | Freitext, höchstens `MAX_COMMAND_LENGTH`. Bei `run_*` genau eines von `command` und `ref`. |
| `ref` | Vorlage. Hier bleibt das `as` aus `actions.yml` maßgeblich, damit der Server-Admin nicht von einer GUI überstimmt wird. Der Server setzt `type` beim Speichern passend, damit Zähler und Anzeige stimmen. |
| `permission` | Pflicht bei `run_console` mit `command` (der Editor setzt von sich aus `mygui.public`), sonst optional. Wird kleingeschrieben gespeichert (Bukkit vergleicht ohnehin klein), Format `[a-z0-9._-]+`, höchstens `MAX_PERMISSION_LENGTH`, keine Wildcards. |
| `closeAfter`, `cooldown`, `confirm`, `feedback` | Abschnitt 6. |

- `GuiDefinition.SCHEMA` 1 → 2. Der Schritt in `SchemaMigrator` setzt nur die Nummer, alte GUIs bleiben gültig. Felder, die vor dem ersten Release dazukommen, bleiben in Schema 2.
- **`Protocol.VERSION` 1 → 2.** Der alte Plan sah keinen Bump vor, aber `GuiCodec.fromTree` lehnt neuere Schemata ab (`GuiCodec.java:47`). Ein alter Client könnte sonst keine GUI mehr öffnen und bekäme nur `schema_newer`. Mit Bump meldet der Handshake gleich klar, dass ein Update nötig ist.
- `ActionType.needsRef()` passt nicht mehr: `OPEN_GUI` braucht `ref`, `RUN_*` braucht `ref` oder `command`. Das betrifft auch `GuiValidator.java:101-105`, der sonst jeden Freitext-Befehl als `action_ref` ablehnt.
- Der gemeinsame Validator prüft alles, was ohne Server geht (Länge, Steuerzeichen, Format, Pflichtfeld), und bekommt zwei neue Keys. Rechte und Existenz prüft nur der Server (4.4).

### 4.3 Spieler bekommen keine Befehle zu sehen

Das ist die wichtigste Ergänzung: Heute schickt `gui.open` die komplette Definition. Mit Freitext stünden darin Befehlstexte und Permission-Nodes, sichtbar für jeden modifizierten Client. Dazu können Passwörter oder Token in Befehlsargumenten gehören.

- Neu in `server-core`: `PlayerView.of(gui, player)`. Bei `run_*` bleiben nur `type`, `confirm`. `command`, `ref`, `permission`, `cooldown`, `feedback`, `closeAfter` fliegen raus.
- `gui.open` nutzt nur noch diese Sicht. `editor.load` schickt weiter die volle Definition, weil der Creator sie bearbeiten muss.
- Pflichttest: Ein `gui.open` enthält den Befehlstext nirgends im Payload.
- Die Vorschau im Editor nutzt das lokale Dokument und zeigt im Toast weiter Aktion und Befehl (`PlayerGuiScreen.java:167`).

### 4.4 Beim Speichern (`editor.commit`, Creator)

1. **Format**: Länge, keine Zeilenumbrüche oder Steuerzeichen, führendes `/` entfernt. Andere Platzhalter der Form `%wort%` werden abgelehnt (`mygui.validation.command_placeholder`), `100%` bleibt erlaubt.
2. **Nur Neues prüfen (D5)**: Aus der gespeicherten Fassung dieser GUI (ab Phase 3: neueste und freigegebene Version, 7.3) wird die Menge der Tupel `(type, command, ref, permission)` gebildet. Steht ein Tupel dort schon, entfallen die Rechteprüfungen 3 und 4. Die Prüfung läuft bewusst nicht pro Element-ID, damit Verschieben, Umbenennen und Duplizieren nichts auslösen. Jede Änderung am Tupel, auch an `permission`, gilt als neu. Eine neue GUI oder eine neue ID prüft alles.
3. **Befehl**: Name ist in der CommandMap bekannt, und der Creator darf ihn ausführen. Sonst `mygui.validation.command_unknown` / `command_no_permission`.
4. **Konsole**: Creator hat `mygui.command.console` (sonst `mygui.validation.console_no_permission`), `permission` ist gesetzt (sonst `permission_required`).
5. **Log**: Jeder neue oder entfernte Befehl wird mit Creator, GUI, Element, Modus und Text geloggt.

Alle Probleme gehen wie bisher gesammelt über `editor.rejected` und erscheinen am Element.

### 4.5 Beim Klick (`gui.click`, Klicker)

Reihenfolge in `onClick`:

1. GUI ist die offene GUI des Spielers (wie bisher).
2. Darf er sie noch öffnen? `mayOpen` erneut prüfen, außer sie wurde ihm serverseitig geöffnet (5.1).
3. Mindestabstand und `cooldown` (6.2).
4. Rechte:

| Ausführungsart | Prüfung | Bei Fehler |
|---|---|---|
| `run_player` | Bridge: Befehl bekannt und erlaubt. Wenn `permission` gesetzt, zusätzlich `hasPermission`. | `mygui.error.no_permission` bzw. `command_unknown`, nichts ausführen |
| `run_console` mit `command` | `permission` vorhanden **und** `hasPermission`. Fehlt sie (Datei von Hand bearbeitet), wird nie ausgeführt. | `mygui.error.no_permission` |
| Vorlage | `permission` des Eintrags, wenn vorhanden (wie heute). | `mygui.error.no_permission` |

5. `%player%` ersetzen, ausführen, Ausnahmen fangen (3.5).
6. Immer loggen: wer, GUI, Button, Befehl, Art, Ergebnis.
7. `feedback` und `closeAfter` (6).

Die Prüfung ist zusätzlich zu der von Paper und liefert eine klare Meldung statt der Standard-Fehlermeldung im Chat.

### 4.6 Bridge-Erweiterung

Der alte Plan sah `boolean canRunCommand` vor. Damit lässt sich „unbekannt“ nicht von „kein Recht“ unterscheiden, und für die Vorschläge fehlte eine Methode.

```java
enum CommandAccess { OK, UNKNOWN, DENIED }

CommandAccess checkCommand(UUID player, String commandLine); // first token only
List<String> runnableCommands(UUID player);                  // for suggestions
List<String> suggestCommand(UUID player, String partial);    // phase 4
boolean runAsPlayer(UUID player, String command);            // now returns found/not found
boolean runAsConsole(String command);
```

Paper: `Bukkit.getCommandMap()` mit `getCommand`, `getKnownCommands`, `tabComplete` und `Command.testPermissionSilent`. Alle Signaturen sind im Jar vorhanden. `runnableCommands` blendet Einträge mit Namespace (`plugin:befehl`) aus, wenn es die Kurzform gibt. `MyGuiServerTest` bekommt die Methoden im Fake.

### 4.7 Protokoll

- `welcome`: zusätzlich `manage`, `console`.
- `editor.list.result`: zusätzlich `manage`, `console`, `commands` (Namen, nur für Creator), `actionInfo` (Name, `as`, Beschreibung, nie der Befehlstext).
- `ActionWhitelist.Entry` bekommt dafür `description`.
- Der Befehlstext kommt nur über `editor.commit` zum Server und nur über `editor.load` zu Creatorn zurück.

## 5. Feature B: GUI-Zugriff und GUI-Liste

### 5.1 Öffnen-Regel pro GUI

| Modus | Wer darf öffnen | Text in der Liste |
|---|---|---|
| `all` (Standard) | Wer `mygui.use.<gui>` oder `mygui.use.*` hat, wie heute. | „Alle Spieler“ |
| `permission` | Nur wer den Node hat (z. B. `shop.vip`). Der Node **ersetzt** `mygui.use.*`, sonst wäre er wegen des Defaults wirkungslos. | „Nur mit `shop.vip`“ |
| `admin` | Spieler nie selbst, auch nicht per Button. Für GUIs, die nur der Server öffnet. | „Nur durch Admin oder Server“ |

- `mygui.admin` darf jede GUI öffnen, auch im Modus `admin` und per `/mygui open <gui>` für sich selbst.
- Die Regel gilt bei `/mygui open`, bei `open_gui`-Buttons und bei jedem Klick (4.5). Sonst könnte jemand mit entzogenem Recht in einer offenen GUI weiter Befehle auslösen.
- Ausnahme: `Session` merkt sich `openedByServer`, wenn die GUI ohne Prüfung geöffnet wurde (`openGui(..., false)`). Sonst wären erzwungen geöffnete `admin`-GUIs nicht klickbar.
- `mayUse` wird dafür zu `mayOpen` und bleibt die einzige Stelle mit dieser Logik.
- Ein `open_gui`-Button auf eine `admin`-GUI ist für normale Spieler wirkungslos. Der Editor zeigt das als Warnung am Element.

### 5.2 Meta-Datei

`plugins/MyGUI/guis/<id>.meta.json`:

```json
{ "schema": 1,
  "open": { "mode": "permission", "permission": "shop.vip" } }
```

Eigener `GuiMetaStore` in `server-core/storage`, atomar geschrieben wie `GuiStore.save`.

- **`GuiStore.loadAll` muss die Datei überspringen.** Der Filter ist `endsWith(".json")` (`GuiStore.java:37`), also würde jede Meta-Datei als kaputte GUI gemeldet.
- `delete` entfernt auch die Meta-Datei (`GuiStore.java:91-95`). Sonst erbt eine neue GUI mit derselben ID alte Regeln.
- `/mygui reload` liest die Meta-Dateien neu. Damit lässt sich eine Fehlkonfiguration auch von Hand reparieren.
- Keine Datei: Modus `all`, damit bestehende GUIs unverändert bleiben. Kaputte Datei: Modus `admin` plus Warnung (fail-closed).
- Node-Format wie in 4.2.
- Die Datei enthält nur den Zugriff. Verlauf und Freigabe stehen in `versions/<id>/index.json` (7.2). Speichern und Freigeben schreiben sie nie, „Design speichern ändert nie den Zugriff“ bleibt damit wahr.

### 5.3 GUI-Liste im Editor

Die Liste auf der Startseite wird heute abgeschnitten („+N weitere“, `EditorScreen.java:430-434`). Sie kann nicht scrollen, und `MAX_GUIS` ist 512.

- **Eigene Ansicht** mit Scrollen und Suchfeld (ID und Titel).
- **Spalten**: Titel, ID, Öffnen-Regel, Befehle (davon Konsole in Warnfarbe), zuletzt geändert von. Ab Phase 3 auch der Stand, etwa „v6 freigegeben, v8 Entwurf“.
- **Filter**: „nur mit Konsolen-Befehlen“, „nur mit Warnungen“.
- **Aktionen**: Öffnen, Duplizieren, Löschen, „Zugriff ändern“ (nur mit `mygui.manage`). Die Buttons richten sich nach den Flags, geprüft wird auf dem Server.
- **Warnsymbol** mit Tooltip, wenn der Server Probleme findet: unbekannter Befehl, fehlende Permission, Ziel-GUI fehlt.
- **Duplizieren** läuft als normaler `editor.commit` mit neuer ID, damit alle Befehle als neu geprüft werden. Die Kopie startet ohne Verlauf und ist nicht freigegeben.
- **Zugriff ändern** ist ein Popup mit Modus und Node, Bestätigung „Zugriff speichern“ / „Abbrechen“.

### 5.4 Befehle für Admins ohne Mod

Neu in `MyGuiCommand`, auch von der Konsole nutzbar:

- `/mygui info <gui> [spieler]`: zeigt Regel, freigegebene und neueste Version und alle Buttons mit Modus und Node. Mit Spieler zusätzlich: Darf er öffnen, und welcher Button wäre für ihn gesperrt? Das beantwortet die häufigste Support-Frage und entschärft Tippfehler im Node.
- `/mygui access <gui> <all|admin|permission <node>>` (D4), Recht `mygui.manage`.

Beide Texte laufen über `Messages` mit Keys in beiden Properties-Dateien, Tab-Vervollständigung in `onTabComplete`.

### 5.5 Protokoll

- `editor.list.result`: pro GUI zusätzlich `access` (Modus, Node), `commandCount`, `consoleCount`, `updatedBy`, `warnings`.
- Neu C→S `editor.access`: `{gui, mode, permission}`. Muss in den Router (`MyGuiServer.java:164-165`), sonst wird die Nachricht still ignoriert.
- **Keine neue Antwort-Nachricht:** Erfolg ist `editor.saved{kind: "access", gui}`, Fehler `editor.rejected`, genau wie heute beim Löschen.

### 5.6 Offene GUIs

**Live-Aktualisierung**: Nach Speichern (ab Phase 3: Freigeben), Löschen oder Zugriffsänderung geht der Server alle Sessions mit `openGui == id` durch. Neuer Stand: GUI neu senden. Gelöscht oder kein Recht mehr: schließen. Heute bleibt nach dem Löschen eine tote GUI offen (`MyGuiServer.java:206`), und nach dem Speichern könnte ein alter Button-Klick eine neue Aktion treffen.

## 6. Feature C: Bessere Buttons

Kleine Ergänzungen, die Shops und Menüs erst benutzbar machen. Alle liegen im Schema-2-Schritt.

### 6.1 GUI danach schließen (`closeAfter`)

Heute kann ein Button entweder etwas ausführen oder schließen. Der Server schließt direkt nach der Ausführung. Bei `open_gui` nicht nötig.

### 6.2 Wartezeit (`cooldown`) und Mindestabstand

- **Mindestabstand** (immer an, nicht einstellbar): 250 ms pro Spieler und Button, still verworfen. Schutz gegen modifizierte Clients.
- **`cooldown`** in Sekunden, 0 bis 3600. Bei Verstoß Toast `mygui.error.cooldown` mit Restzeit.
- Liegt in `Session`, geht also beim Relog verloren. Das steht auch im Inspector-Hinweis, damit niemand damit Belohnungen absichert.
- Früher „später“ eingeplant. Durch Konsolen-Freitext gehört der Schutz aber zu Phase 1.

### 6.3 Bestätigung (`confirm`)

Optionaler Text, höchstens `MAX_TEXT_LENGTH`. Der Client zeigt `ConfirmDialog` und schickt erst danach `gui.click`. Der Dialog ist reiner Komfort und keine Sicherheitsgrenze. Bestätigungs-Button aus dem Button-Text („Kaufen“ / „Abbrechen“).

### 6.4 Rückmeldung (`feedback`)

- Optionaler Text als Toast nach der Ausführung. `Protocol.TOAST` erwartet Key + Argumente, also neuer Key `mygui.action.feedback` = `%s`.
- `dispatchCommand` liefert `true`, wenn der Befehl **gefunden** wurde, nicht wenn er inhaltlich geklappt hat. „Gekauft!“ erscheint also auch, wenn das Geld nicht reicht. Das steht im Inspector-Hinweis. Fehler-Toasts gibt es nur für „unbekannt“ und Ausnahmen.

## 7. Feature D: Versionen auf dem Server (Phase 3)

Jedes Speichern erzeugt eine Version auf dem Server. Spieler sehen immer nur die freigegebene.

### 7.1 Ablauf

| Schritt | Was passiert |
|---|---|
| **Speichern** (Strg+S) | Neue Version. Für Spieler ändert sich nichts. |
| **Speichern und freigeben** | Neue Version, die sofort live geht. Eine kurze Nachricht ist optional, etwa „Neue Preise“. |
| **Freigeben** aus dem Verlauf | Jede vorhandene Version kann live gehen. Das ist auch der schnelle Weg zurück auf einen alten Stand. |
| **Öffnen** | `/mygui open` und `open_gui`-Buttons öffnen immer die neueste freigegebene Version. Eine andere Version lässt sich damit nicht wählen. |
| **Wiederherstellen** | Lädt eine alte Version in den Editor. Speichern legt sie als neue Version oben drauf, nichts wird überschrieben. |
| **Löschen** | Einzeln oder gesammelt („Alte Versionen löschen“), siehe 7.3. |

- Eine neue GUI ist bis zur ersten Freigabe für Spieler nicht zu öffnen. Das behebt auch, dass halbfertige GUIs bisher beim ersten Speichern öffentlich wurden.
- `/mygui open` meldet dann `gui_not_found`. Wer `mygui.versions` hat, bekommt stattdessen `gui_not_released` mit dem Hinweis auf `/mygui view`.
- Die Werkzeugleiste zeigt den Stand, etwa „Entwurf v8 · freigegeben: v6“.

### 7.2 Speicherung

```
plugins/MyGUI/guis/shop.json              Kopie der freigegebenen Version
plugins/MyGUI/guis/shop.meta.json         nur der Zugriff (5.2)
plugins/MyGUI/versions/shop/index.json    Verlauf, Freigabe, nächste Nummer
plugins/MyGUI/versions/shop/8.json        eine Version
```

```json
{ "schema": 1, "next": 9, "released": 6,
  "versions": [
    { "v": 8, "message": "Neue Preise", "by": "<uuid>", "byName": "Alex",
      "at": "2026-11-02T14:02:00Z", "sha256": "...", "title": "Shop",
      "changes": { "added": 0, "removed": 0, "changed": 3, "commands": 1 },
      "commandCount": 4, "consoleCount": 1 } ] }
```

- **`guis/<id>.json` bleibt die Datei, die Spieler bekommen.** `GuiStore`, Öffnen und Klick ändern sich dadurch kaum, und ein Entwurf kann gar nicht zu Spielern gelangen.
- Neuer `VersionStore` in `server-core/storage`. Pfade entstehen nur aus validierter ID und Versionsnummer. Geschrieben wird atomar in der Reihenfolge Version, Index, `guis/<id>.json`.
- Nummern werden nie wiederverwendet, auch nicht nach dem Löschen. `v7` meint also immer denselben Stand.
- Speichern ohne Änderung (gleicher Hash über normalisiertes JSON) erzeugt keine Version und meldet „Keine Änderung“.
- **Bestehende GUIs:** Fehlt der Verlauf, entsteht beim Laden Version 1 als freigegeben. Damit bleibt alles öffenbar, was heute öffenbar ist.
- **Von Hand geänderte Datei:** Weicht `guis/<id>.json` beim Laden vom Hash der freigegebenen Version ab, entsteht eine neue freigegebene Version „Von Hand geändert“. So bleibt `/mygui reload` als Reparaturweg erhalten.
- **Limits:** `MAX_VERSIONS_PER_GUI` (50), `MAX_VERSION_MESSAGE` (100). Am Limit fällt die älteste Version ohne Nachricht weg, nie die freigegebene oder die neueste. Haben alle eine Nachricht, lehnt der Server mit `mygui.error.too_many_versions` ab, und die Meldung nennt „Alte Versionen löschen“.
- `MAX_GUIS` zählt auch unfreigegebene GUIs. `editor.list` und `guiExists` im Validator lesen deshalb aus dem `VersionStore`, nicht nur aus `GuiStore`.
- `TextureStore` löscht heute nichts, alte Versionen behalten also ihre Bilder. Eine spätere Aufräumregel muss alle Versionen berücksichtigen.

### 7.3 Regeln

**Speichern:** Regeln aus 4.4. Vergleichsstand für D5 sind die neueste und die freigegebene Version. Ältere Versionen zählen nicht, ein wiederhergestellter alter Befehl wird also neu geprüft.

**Freigeben:** Der Server prüft die Version noch einmal mit dem Validator, weil sich `actions.yml` und Ziel-GUIs geändert haben können. Befehle, die nicht in der aktuell freigegebenen Version stehen, prüft er gegen die Rechte der freigebenden Person. Sonst könnte jemand einen Konsolen-Befehl zurückholen, den ein Admin gerade entfernt hat. Die Konsole darf immer freigeben.

**Alte Versionen ansehen:**
- Jede Anfrage prüft `mygui.versions` neu.
- Es ist nur eine Ansicht (O1). Der Server schickt `gui.open` mit `preview: true` und setzt `Session.openGui` **nicht**. `onClick` und `onCustom` verwerfen damit alles ohne Sonderfall (`MyGuiServer.java:204`, `:238`). Auch ein modifizierter Client kann so keinen Befehl aus einer alten Version auslösen.
- Der Client zeigt ein Banner „Alte Version 3: nur Ansicht“ und schickt keine Klicks.
- Auch diese Ansicht läuft über `PlayerView`, Befehlstexte sieht also nur, wer als Creator die Version in den Editor lädt.
- Der Zugriff der GUI (5.1) gilt hier nicht, `mygui.versions` ist die ausdrückliche Erlaubnis.

**Löschen:**
- Die freigegebene Version ist nicht löschbar (`mygui.error.version_released`). Erst eine andere freigeben.
- „Alte Versionen löschen“ behält die freigegebene und die neueste.
- Wer die ganze GUI löscht, löscht auch `versions/<id>/`. Der Dialog nennt die Anzahl der Versionen.
- Jedes Löschen und Freigeben steht mit Name im Log.

**Konfliktschutz:** `editor.commit` schickt `baseVersion`. Ist sie nicht die neueste, lehnt der Server mit `mygui.error.gui_changed` ab (von wem, welche Version). Der Client bietet „Trotzdem als neue Version speichern“ / „Neu laden“ an, das erste schickt `force: true`. Dabei geht nichts verloren, weil die fremde Version im Verlauf bleibt.

### 7.4 Im Editor

Neuer Button „Versionen“ in der Werkzeugleiste und in der GUI-Liste:

```
Versionen von shop                              [ Alte Versionen löschen ]
v8  Neue Preise         Alex   14:02   3 geändert, 1 Befehl neu
    [Ansehen] [Wiederherstellen] [Freigeben] [Löschen]
v7  (ohne Nachricht)    Alex   13:40   1 geändert
    [Ansehen] [Wiederherstellen] [Freigeben] [Löschen]
v6  Sommer-Shop  * FREIGEGEBEN  Kim  gestern
    [Ansehen] [Wiederherstellen]
```

- Buttons richten sich nach den Flags, geprüft wird auf dem Server.
- Bestätigungen: „Version löschen“ / „Behalten“, „5 Versionen löschen“ / „Behalten“, „Version freigeben“ / „Abbrechen“ mit dem Satz „Spieler sehen diese Version sofort.“
- `changes` berechnet ein `GuiDiff` in `common` beim Speichern über die Element-IDs. So ist es testbar und braucht kein Laden alter Versionen beim Anzeigen.

### 7.5 Protokoll und Befehle

| Richtung | Nachricht | Inhalt |
|---|---|---|
| C→S | `editor.commit` | Zusätzlich `message`, `release`, `baseVersion`, `force` |
| S→C | `editor.saved` | Zusätzlich `version`, `released`. Neue `kind`-Werte: `release`, `version_delete` |
| C→S | `editor.load` | Optional `version`. Die Antwort nennt `version`, `latest`, `released`. Ohne Angabe: neueste Version, auch als Entwurf |
| C→S | `editor.versions{gui}` | Antwort `editor.versions.result` mit dem Verlauf, ohne GUI-Inhalt |
| C→S | `editor.release{gui, version}` | Freigeben |
| C→S | `editor.version.delete{gui, versions}` | Löschen, auch mehrere |
| C→S | `gui.view{gui, version}` | Antwort `gui.open` mit `preview: true` und `version` |

- Fehler laufen über `editor.rejected`. Alle neuen Typen müssen in den Router (`MyGuiServer.java:155-167`).
- `welcome` und `editor.list.result` melden zusätzlich `versions`.
- Wird Phase 3 getrennt von Phase 1 veröffentlicht, steigt `Protocol.VERSION` noch einmal, weil ein alter Client nicht freigeben könnte.

| Befehl | Recht |
|---|---|
| `/mygui versions <gui>` | `mygui.versions` |
| `/mygui view <gui> [version]` (Standard: neueste, braucht den Mod) | `mygui.versions` |
| `/mygui release <gui> <version>` | `mygui.creator` |
| `/mygui versions <gui> delete <version\|old>` | `mygui.creator` oder `mygui.manage` |

`/mygui open` bekommt bewusst keinen Versions-Parameter.

## 8. Feature E: Werkzeuge für Creator (Phase 4)

| Feature | Inhalt | Technik |
|---|---|---|
| Befehlsvorschläge | Namen aus `commands` lokal, Argumente vom Server. | `editor.suggest` → `editor.suggest.result`, `tabComplete` mit dem Creator als Sender. Eigener Limiter (höchstens 5/s). |
| Befehl testen | Button „Befehl testen“ im Inspector, mit Bestätigung, weil er wirklich ausgeführt wird. | `editor.test{command, mode}`, gleiche Regeln wie 4.4 ohne Tupel-Ausnahme. Ausgeführt wird als Creator bzw. Konsole, mit Log. |
| Sperrverhalten | Pro Button: bei fehlendem Recht normal / ausgegraut / ausgeblendet (`whenDenied`). | Baut auf `PlayerView` auf: Der Server entfernt das Element oder setzt `disabled`, der Klick prüft weiter. Neues Schema-Feld. Gilt für den Stand beim Öffnen. |
| Aktionen-Übersicht | Tabelle aller Befehle der GUI im Editor, Klick springt zum Element. | Nur Client, aus `EditorState`. |
| Konsolen-Hinweis beim Speichern | Wurden Konsolen-Befehle neu gesetzt, listet ein Dialog sie vor dem Hochladen auf („Speichern“ / „Weiter bearbeiten“). | Nur Client, Vergleich mit dem geladenen Stand. |

Client-Grundlage: `Popup` braucht `keyPressed` (Tab, Pfeile, Enter, Esc), `ListPopup` und `ColorPopup` nutzen statt `0xF8111B26` einen `Theme`-Token.

## 9. Ideen für später (nicht eingeplant)

| Idee | Nutzen | Knackpunkt |
|---|---|---|
| Eigene Öffnen-Befehle (`/shop`) pro GUI | Spieler müssen `/mygui open shop` nicht kennen. | Registrierung über CommandMap plus `updateCommands`, Kollisionen mit anderen Plugins. |
| Mehrere Befehle pro Button | Etwa Geld abziehen und Item geben. | Keine Transaktion: Der Rückgabewert sagt nicht, ob der erste Befehl inhaltlich klappte. Das Item käme auch ohne Geld. |
| Eingabewerte in Befehlen (`%input:<id>%`, `%value%`) | Formulare, Slider, Suche. | `gui.click` müsste Werte mitschicken. Klar der riskanteste Punkt: nur Spieler-Modus, nur Whitelist-Zeichen, nie Konsole. Erweitert die Regel „`%player%` ist der einzige Platzhalter“. |
| Toggle mit An-/Aus-Befehl | Schalter statt Button. | Toggle-Zustand kennt heute nur der Client (`PlayerGuiScreen.java:128-132`). Er braucht Serverzustand pro Spieler. |
| Audit-Datei | `plugins/MyGUI/audit.log` statt nur Server-Log. | Rotation. Das Log aus Phase 1 reicht zunächst. |
| Weitere Auslöser | NPC, Item, Block, beim Join. | Steht schon als offene Frage in `ARCHITEKTUR.md`. |
| Befehlsvorlagen mit Argumenten | Vorlage in `actions.yml` mit Parametern im Editor. | Lohnt wenig, seit es Freitext gibt. |

## 10. Umsetzungsphasen

Jede Phase ist einzeln lieferbar und lässt `./gradlew build` grün.

**Phase 0: Härtung** (Abschnitt 3)
- Tests: unbekannter `as`-Wert, fehlendes `ref`, `null`-Fälle aus 3.4, Exception beim Ausführen.

**Phase 1: Befehle an Buttons** (Abschnitte 2, 4, 6)
1. `common`: Modell, Schema 2, Migration, `Protocol.VERSION` 2, Limits, Validator.
2. `server-core`: `PlayerView` zuerst, dann Bridge, Speicher- und Klickprüfung, Mindestabstand, Log.
3. `server-paper`: Bridge, `plugin.yml` (`mygui.*`, `mygui.command.console`, `mygui.public`), `actions.yml`-Text.
4. Client: Inspector, Rechte-Flags, `confirm`, Fehler am Element.
- Einfache Namensvorschläge sind hier schon drin: Dropdown aus `commands`, das Tastatur-Popup folgt in Phase 4.
- Tests: Abschnitt 12.

**Phase 2: GUI-Zugriff und GUI-Liste** (Abschnitt 5)
1. `GuiMetaStore`, `loadAll`-Filter, Löschen.
2. `mayOpen`, `openedByServer`, Gate aus Abschnitt 2, `editor.access`.
3. `/mygui info` und `/mygui access`.
4. GUI-Liste, Zugriffs-Popup, Live-Aktualisierung.

**Phase 3: Versionen** (Abschnitt 7)
1. `common`: `GuiDiff`, Limits, neue Nachrichten.
2. `server-core`: `VersionStore` mit Übernahme bestehender GUIs, `editor.commit` umstellen, Freigeben, Löschen, `gui.view`, Konfliktschutz.
3. `server-paper`: `mygui.versions`, `/mygui versions`, `view`, `release`.
4. Client: Werkzeugleiste (Stand, „Speichern und freigeben“), Versions-Ansicht, Banner für die Ansicht alter Versionen, Konfliktdialog.

**Phase 4: Werkzeuge** (Abschnitt 8)

**Danach:** Auswahl aus Abschnitt 9 nach Bedarf.

## 11. Betroffene Dateien

| Bereich | Datei | Änderung |
|---|---|---|
| Modell | `common/.../model/Action.java`, `ActionType.java`, `GuiDefinition.java` | Neue Felder, `needsRef` ersetzen, `SCHEMA` 2, Javadoc („Der Befehl steht nie hier“ stimmt nicht mehr) |
| Migration | `common/.../SchemaMigrator.java` | Schritt 1 → 2 |
| Validator | `common/.../validation/GuiValidator.java:95-115` | Befehls- und Permission-Regeln |
| Protokoll | `common/.../protocol/Protocol.java` | `VERSION` 2, `editor.access`, `KIND_ACCESS`, Phase 3 Versions-Nachrichten, Phase 4 `editor.suggest`, `editor.test` |
| Limits | `common/.../Limits.java` | `MAX_ACTIONS`, `MAX_COMMAND_LENGTH`, `MAX_PERMISSION_LENGTH`, `MAX_VERSIONS_PER_GUI`, `MAX_VERSION_MESSAGE` |
| Vergleich | `common/.../GuiDiff.java` (neu) | Änderungen zwischen zwei Versionen |
| Server-Kern | `server-core/.../MyGuiServer.java` (`openGui` 99-115, Router 164-165, `onHello` 191, `onClick` 202-234, `onEditor` 277-331, `onCommit` 333-394, `mayUse` 402-404) | Prüfungen, Gate, Zugriff, Live-Aktualisierung |
| Spielersicht | `server-core/.../PlayerView.java` (neu) | Entfernt Befehle aus `gui.open` |
| Session | `server-core/.../Session.java` | `openedByServer`, Klickzeiten |
| Stores | `server-core/.../storage/GuiStore.java`, `GuiMetaStore.java` (neu), `VersionStore.java` (neu) | Null-Schutz, Filter, Löschen, Meta, Verlauf |
| Whitelist | `server-core/.../ActionWhitelist.java` | `description`, Javadoc („Die einzigen Befehle“ stimmt nicht mehr) |
| Rechte | `server-core/.../Permissions.java`, `server-paper/.../plugin.yml` | `MANAGE`, `COMMAND_CONSOLE`, `PUBLIC`, `VERSIONS`, Sammelrecht `mygui.*` (nur `plugin.yml`), `api-version` |
| Bridge | `server-core/.../PlatformBridge.java`, `server-paper/.../PaperBridge.java` | Abschnitt 4.6 |
| Paper | `server-paper/.../MyGuiPlugin.java:63-75`, `MyGuiCommand.java` | Strikter `as`-Parser, `info`, `access`, `versions`, `view`, `release`, Gate bei `edit` |
| Paper-Texte | `messages_de.properties`, `messages_en.properties`, `actions.yml` | Neue Keys, Kopfkommentar der `actions.yml` („NUR Befehle aus dieser Datei“ stimmt nicht mehr), `description` |
| Client Inspector | `client-mc26/.../screen/EditorScreen.java` (`actionInspector` 935-967, `keyPressed`) | Abschnitt 4.1 und 6 |
| Client Liste | Eigener Screen statt `EditorScreen.java:430-448` | Abschnitt 5.3, entlastet die 1600 Zeilen von `EditorScreen` |
| Client Versionen | Neuer Screen, Werkzeugleiste in `EditorScreen.java`, Speichern-Antwort ab `:205` | Abschnitt 7.1 und 7.4, Konfliktdialog |
| Client Spieler | `client-mc26/.../screen/PlayerGuiScreen.java` (`click` 163-174) | `confirm`, Vorschau-Toast, Banner und keine Klicks bei `preview` |
| Client Netz | `client-mc26/.../net/ClientSession.java` (`GUI_OPEN`, `onWelcome`) | `manage`, `console`, `versions`, `preview` |
| Client UI | `client-mc26/.../ui/Popup.java`, `ListPopup.java`, `ColorPopup.java` | `keyPressed`, `Theme`-Token |
| Theme | `client-common/.../Theme.java` | Tokens für Liste, Warnungen, Popup-Hintergrund |
| Lang | `de_de.json`, `en_us.json` | Neue Keys. `mygui.inspector.command.hint` („nie den Befehl“) und `mygui.action.run_*` neu formulieren |
| Tests | `CommonTest`, `MyGuiServerTest`, `ClientCoreTest` | Abschnitt 12 |
| Doku | `docs/ARCHITEKTUR.md`, `README.md`, `AGENTS.md` | Abschnitt 13 |

## 12. Prüfung

`./gradlew build` muss grün sein (inkl. `checkLang`).

**Unit-Tests:**

| Bereich | Fälle |
|---|---|
| Spielersicht | `gui.open` enthält weder Befehlstext noch Node. `editor.load` enthält beides. |
| Speichern | Unbekannter Befehl, kein Recht, Konsole ohne `mygui.command.console`, ohne `permission`, falscher Platzhalter. |
| Tupel-Regel | Unverändert speichern klappt ohne Recht. Verschieben und Duplizieren klappen. Geänderter Text oder geänderte `permission` wird geprüft. Neue GUI prüft alles. |
| Klick | Alle Zeilen aus 4.5, Konsole ohne `permission` führt nie aus, Exception wird abgefangen, Cooldown und Mindestabstand (über die Clock wie bei `RateLimiter`). |
| Vorlagen | `as` schlägt `type`. |
| Zugriff | Alle Modi, `mygui.admin`-Ausnahme, entzogenes Recht beim Klick, `openedByServer`. |
| Rollen | `mygui.manage` ohne `creator`: Liste und Zugriff ja, `load` und `commit` nein. `mygui.admin` ohne `creator`: kein `commit`. |
| Meta | Lesen, Schreiben, kaputte Datei → `admin`, fehlende Datei → `all`, `loadAll` überspringt sie, `delete` entfernt sie, `commit` ändert `open` nicht. |
| Versionen | Speichern ohne Freigabe lässt `gui.open` beim alten Stand. Freigeben schaltet um. Neue GUI ist vor der Freigabe nicht öffenbar. Gleicher Inhalt erzeugt keine Version. Nummern werden nicht wiederverwendet. |
| Alte Versionen | Ohne `mygui.versions` abgelehnt. `gui.view` setzt `openGui` nicht, ein Klick führt nichts aus. Payload ohne Befehlstext. |
| Freigeben | Befehl, der nicht in der freigegebenen Version steht, wird gegen die freigebende Person geprüft. Validator läuft erneut. |
| Löschen | Freigegebene Version geschützt. „Alte löschen“ behält freigegebene und neueste. GUI löschen entfernt den Verlauf. Limit-Regel. |
| Übernahme | GUI ohne Verlauf wird Version 1 und freigegeben. Von Hand geänderte Datei wird neue Version. Zweimal laden ändert nichts. |
| Konflikt | Falsche `baseVersion` wird abgelehnt, `force` geht durch und überschreibt nichts. |
| Vergleich | `GuiDiff`: neu, entfernt, geändert, Befehle. |
| Migration | Schema-1-GUI lädt, `ref` bleibt erhalten. |

**Vor Phase 1 am Testserver klären** (nur Kopie aus `../Plugins/server`, nie das Original):
- Liefert `testPermissionSilent` bei Vanilla-Befehlen und bei Brigadier-Befehlen von Plugins das Erwartete?
- Findet `getCommand` auch `minecraft:give` und Aliase?
- Löst `performCommand` `PlayerCommandPreprocessEvent` aus? Nach Bukkit-Stand nein. Dann umgehen Button-Befehle Plugins, die sich dort einklinken (Befehlssperren, Kosten). Falls ja: als Risiko dokumentieren oder `player.chat("/...")` abwägen.

**In-Game (noch offen, keine Tests für Screens):**
- Befehl als Spieler: Klicker ohne Recht wird abgewiesen, mit Recht wird ausgeführt.
- Befehl als Konsole: Standard „Alle mit GUI-Zugriff“ klappt für einen normalen Spieler ohne jeden Eintrag. Mit eigenem Recht: ohne Node abgewiesen, mit Node ausgeführt. Log prüfen.
- Nicht-OP mit nur `mygui.*`: Editor, Konsolen-Befehl, Zugriff ändern und `/mygui reload` klappen.
- Creator ohne Recht auf einen Befehl: Speichern abgelehnt, Fehler am Element.
- Zweiter Creator ohne dieses Recht: GUI verschieben und speichern klappt.
- Paketmitschnitt oder Log im Client: Kein Befehlstext bei `gui.open`.
- `confirm`, `closeAfter`, `cooldown`, `feedback` in Vorschau und echt.
- GUI-Liste mit vielen GUIs: scrollen, suchen, Regel ändern. Spieler ohne Recht kann nicht öffnen, `/mygui open` als Admin klappt.
- Nur `mygui.creator`: keine Zugriff-Buttons. Nur `mygui.manage`: nur die Liste.
- Zwei Creator speichern dieselbe GUI: Konfliktdialog, beide Stände stehen im Verlauf.
- Speichern ohne Freigabe: Spieler sieht weiter den alten Stand, auch per `/mygui open` und `open_gui`-Button. Nach der Freigabe wird eine offene GUI aktualisiert.
- Spieler hat eine GUI offen, die gelöscht wird oder für die er kein Recht mehr hat: wird geschlossen.
- Alte Version: Spieler ohne `mygui.versions` wird abgewiesen. Mit dem Recht: Banner sichtbar, Klicks tun nichts.
- Versionen einzeln und gesammelt löschen, freigegebene Version zeigt keinen Löschen-Button.
- Upgrade mit bestehenden GUIs auf der Server-Kopie: Alles bleibt öffenbar, Verlauf startet bei Version 1.
- `/mygui info` und `/mygui access` von der Konsole.
- Lange deutsche Texte auf Überlauf prüfen (`Ui.clip`).

## 13. Doku und `AGENTS.md`

Schon erledigt in `AGENTS.md`: Regel „Actions“ (Freitext, Prüfung beim Speichern und beim Klick), Regel „GUI access“, Datenpfad `<id>.meta.json`.

Noch offen, jeweils in der Phase der Änderung:

| Datei | Änderung |
|---|---|
| `AGENTS.md` | Spieler bekommen nur `PlayerView`. Regel „GUI access“ um `/mygui access` erweitern (D4). `mygui.command.console` ergänzen (D1). Abschnitt Data um `versions/` ergänzen, Regel „Speichern ist nicht Freigeben“ aufnehmen. |
| `docs/ARCHITEKTUR.md` | Protokoll-Tabelle, Abschnitt Whitelist (`:175-184`), Sicherheitskonzept (`:196-211`, Zeile „Befehle“ stimmt nicht mehr), Schema-Überschrift, `editor.save` (3.8). |
| `README.md` | Schritt 1 unter „Benutzen“ („die einzigen Befehle“), Schritt 2 (Freigeben nach dem Speichern), Rechte-Tabelle, neue Befehle. |

## 14. Risiken

| Risiko | Umgang |
|---|---|
| **Konsolen-Befehle laufen standardmäßig für jeden mit GUI-Zugriff** (D6). Ein unbedacht gesetzter Befehl trifft also sofort alle Spieler. | Setzen darf das nur, wer `mygui.command.console` hat (D1). Dazu Warnhinweis am Feld, Log, Mindestabstand, ab Phase 4 Hinweis beim Speichern. Einschränken geht über die Öffnen-Regel oder ein eigenes Button-Recht. |
| **Nur der Befehlsname wird geprüft.** Mit `execute` oder `sudo` lässt sich alles dahinter ausführen. | Bei Spieler-Befehlen unkritisch (eigene Rechte des Klickers), bei Konsole durch D1 auf vertrauenswürdige Personen begrenzt. Keine Sperrliste, sie wäre nie vollständig. |
| **Bedeutung geändert, Befehl gleich:** Ein Creator gibt einem fremden Konsolen-Button einen harmlos klingenden Text. | Akzeptiert, Creator sind Vertrauenspersonen. Änderungen stehen mit Name im Log und im Verlauf. |
| **Geheimnisse in Befehlen:** Creator sehen beim Laden alle Befehle, auch in ihren lokalen Entwürfen (`mygui-drafts`). | Akzeptiert und im Inspector-Hinweis genannt. Spieler sehen nichts (4.3). |
| **Tippfehler im Node** sperrt alle aus. | Liste zeigt den Node, `/mygui info <gui> <spieler>` erklärt die Ursache. |
| **Speichern ist nicht mehr live** (D8). Wer es gewohnt ist, wundert sich, dass Spieler nichts sehen. | Toast nach dem Speichern: „Als v8 gespeichert, noch nicht freigegeben“, mit Stand in der Werkzeugleiste und dem Button „Speichern und freigeben“ daneben. |
| **Speicherplatz:** Im schlimmsten Fall 512 KiB × 50 Versionen × 512 GUIs. | Üblich sind wenige KiB pro Version. Limit, Aufräumen und gleicher Inhalt ohne neue Version halten es klein. |
| **Alte Versionen enthalten Geheimnisse oder alte Befehle.** | Ansicht ohne Befehlstext und ohne Ausführung (O1). Löschen entfernt die Datei wirklich, Server-Backups bleiben davon unberührt. |
| **Button-Befehle umgehen eventuell Plugin-Hooks** (`performCommand`). | Vor Phase 1 prüfen (Abschnitt 12). |
| **`feedback` täuscht Erfolg vor.** | Hinweis im Inspector (6.4). Mehrere Befehle pro Button bewusst verschoben. |
| **Vorschlagsliste blockiert die Tastatur.** | Popup-Slot und Tastenreihenfolge beachten. |
| **Inspector-Zweipass-Regel:** Neue Felder müssen in beiden Pässen gleich layouten. | Nur über `Insp`, Strukturwechsel über `inspectorDirty`. |
| **`EditBox`-Suggestion in MC 26.3 ungeprüft.** | Vor Phase 4 mit `javap` prüfen, sonst eigener Popup-Weg. |
| **`tabComplete` nur auf dem Haupt-Thread.** | Der Listener läuft dort schon (`MyGuiPlugin.java:41-42`). Nicht in einen Worker verlagern. |
