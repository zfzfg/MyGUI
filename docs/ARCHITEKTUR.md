# MyGUI – Architektur und Fahrplan

Server-Admins gestalten GUIs direkt im Spiel und zeigen sie Spielern an. Das System besteht aus einem Fabric-Client-Mod und einem Paper-Plugin, die dasselbe Protokoll und dieselbe Kernlogik nutzen.

**Prioritäten:**
- Hauptziel sind die aktuellen und kommenden Minecraft-Versionen (derzeit 26.3). Ältere Versionen wie 1.21.x werden nicht mehr unterstützt.
- Java 25 gilt überall.
- Ein Fabric-Server-Adapter ist zurückgestellt: niedrige Priorität, aber durch den plattformunabhängigen Kern später weiterhin möglich.

Die Editor-Oberfläche und alle Systemmeldungen sind zweisprachig (Deutsch/Englisch) über Minecraft-i18n. Die Inhalte der erstellten GUIs gibt der Admin in einer Sprache ein.

---

## 1. Gesamtarchitektur

```
┌──────────────────────── Client (Fabric-Mod, MC 26.3, Java 25) ────────────────────┐
│  client-mc26                         client-common (ohne MC)                      │
│  ├─ McBridge (Zeichnen, Texturen,    ├─ EditorState, Undo/Redo-Commands           │
│  │  Pakete, Sprache)                 ├─ Snapping, Auswahl, Vorlagen               │
│  ├─ GuiScreen (Renderer)             ├─ ImageConverter (Port des Texture Studio)  │
│  ├─ EditorScreen (Creator)           └─ TextureCache-Logik                        │
│  └─ Netzwerk (CustomPacketPayload)                                                │
│                         common (ohne MC, Gson)                                    │
│                         Modell · Codec · Validator · Protokoll · Limits           │
└───────────────────────────────────────┬───────────────────────────────────────────┘
                                        │  Custom Payloads  mygui:main  (JSON-Umschlag)
┌───────────────────────────────────────┴───────────────────────────────────────────┐
│                         common (dasselbe Modul wie im Client)                     │
│  server-core (ohne MC): Storage · Permissions (abstrakt) · ActionWhitelist ·      │
│                         Handshake · ChunkAssembler · RateLimit · MessageRouter    │
│  ┌─ server-paper ───────────────────┐     ┌─ server-fabric (zurückgestellt) ───┐  │
│  │ Plugin-Messenger, Bukkit-Befehle,│     │ später möglich: Fabric-Networking, │  │
│  │ Bukkit-Permissions / LuckPerms   │     │ Brigadier, Fabric-Permissions      │  │
│  └──────────────────────────────────┘     └────────────────────────────────────┘  │
└───────────────────────────────────────────────────────────────────────────────────┘
```

### Datenfluss

1. **Join:** Der Client sendet `hello`. Der Server antwortet mit `welcome` (Protokoll, Serverart, Creator-Recht, Limits). Erst ein gültiges `hello` seit dem Join setzt `hasMod` für diese Sitzung; das verfällt nicht. Öffnet jemand eine GUI, bevor ein gültiges `hello` kam, antwortet der Server sofort mit `NO_MOD` und schickt die Chat-Meldung in der Sprache des Spielers.
2. **GUI öffnen:** Der Server sendet `gui.open` mit der Spielersicht (`PlayerView`) und den Spielerwerten. Befehlstext, Vorlagenname und Permission-Node stehen darin nicht. Der Client fragt fehlende Texturen per `texture.request` an. Der Server antwortet mit `texture.chunk`-Paketen. Der Client speichert sie nach SHA-256 im Cache. Geöffnet wird immer die freigegebene Version.
3. **Klick:** Der Client sendet `gui.click{gui, element, values}`. Der Server sucht die Aktion in seiner freigegebenen Kopie, prüft Öffnen-Regel, Abstand, Eingabewerte und Rechte und führt den gespeicherten Befehl aus.
4. **Editor:** `welcome` meldet `creator`, `manage`, `console` und `versions`. Der Client lädt per `editor.list`/`editor.load`, speichert per `editor.commit` (in Chunks). Speichern legt eine neue Version an und ändert für Spieler nichts. Erst Freigeben schreibt `guis/<id>.json`. Der Server prüft jede Anfrage erneut gegen das passende Recht.

### Protokoll

Ein Kanal: `mygui:main`. Jedes Paket ist ein Umschlag:

| Byte | Inhalt |
|---|---|
| 0 | Flags (Bit 0 = gzip) |
| 1… | UTF-8-JSON (ggf. gzip-komprimiert) |

```json
{ "p": 7, "t": "gui.open", "id": "a1b2", "body": { … } }
```

`p` = Protokollversion, `t` = Nachrichtentyp, `id` = Anfrage-ID für Antworten.

**Beispiel `gui.open`:**
```json
{
  "p": 7, "t": "gui.open", "id": "s-17",
  "body": {
    "gui": { "schema": 9, "id": "shop", "title": "Shop", "size": {"w": 220, "h": 140}, "elements": [ … ] },
    "player": { "btn_buy": { "style.color": "#FF3A7BD5" } }
  }
}
```

**Grenzen:** Pakete vom Client zum Server dürfen höchstens 32 KiB groß sein. Größere Daten (GUI-Speicherung, Textur-Upload) gehen in Chunks:

```json
{ "p": 7, "t": "editor.chunk", "id": "c-3",
  "body": { "upload": "u9", "seq": 0, "total": 3, "data": "<base64, ≤ 24 KiB>" } }
```

Das letzte Paket `editor.commit{upload, kind, sha256, message, release, baseVersion, force}` schließt den Upload ab. Der Server setzt die Teile zusammen, prüft den Hash und verarbeitet erst danach.

**Nachrichtentypen (Protokoll 7):**

| Richtung | Typ | Zweck |
|---|---|---|
| C→S | `hello` | Protokoll, Mod-Version, MC-Version, Sprache |
| S→C | `welcome` | Protokoll, `serverType`, `serverVersion`, `compatible`. Bei `compatible: false` enthält die Antwort nur diese Felder, keine Rechte, Limits oder weiteren Angaben. Sonst: `creator`, `manage`, `console`, `versions`, Limits, `papiEnabled`. Nur an Creator und Verwalter: `allowedPapi`, `dataSources`. Optional `serverId` und `serverName` für Menütasten. Fehlt `serverId` oder ist es ungültig, hat dieser Server keine Menütasten |
| S→C | `error` / `toast` | Übersetzungsschlüssel + Argumente |
| S→C | `gui.open` / `gui.close` | Spielersicht anzeigen / schließen. `preview` markiert eine alte Version. `skinFrom` (`personal`, `server`, `file`) nennt die Herkunft des Designs: Der Client legt sein globales `guiSkin` nur bei `server` und `file` darüber. Ändert sich ein Design, bekommen offene GUIs ein neues `gui.open`, weil `gui.update` den Hintergrund nicht trägt |
| S→C | `gui.update` | Live-Aktualisierung bei offener GUI: pro Element `text`, `tooltip`, `disabled`, `item` und aus `bind` `icon`, `selected`, `variant`, `count`, `min`, `max`, `value`, `checked`, `input`, außerdem `title` und die Element-Liste. Ein Regler, den der Spieler gerade zieht, wird nicht überschrieben |
| S→C | `gui.open_url` | Bittet den Client nach einem Klick auf einen `open_url`-Knopf, einen Link anzubieten. Der Client fragt immer nach |
| C→S | `gui.click` | Element angeklickt. `values` trägt die Felder aus `action.inputs`, `persist` die Felder, die der Server behalten soll |
| C→S | `gui.closed` | GUI geschlossen, optional mit `persist` |
| C→S | `gui.view` | Alte Version nur ansehen, führt nichts aus |
| C→S | `gui.custom` | Spieleranpassung setzen |
| S→C | `gui.custom.result` | Antwort auf `gui.custom`: die gespeicherten Spieleranpassungen dieser GUI in `player` |
| C→S | `texture.request` | fehlende Hashes |
| S→C | `texture.chunk` | Texturdaten |
| C→S | `editor.list` / `editor.load` / `editor.delete` | Editor-Verwaltung. `load` kann eine Version nennen |
| S→C | `editor.list.result` / `editor.load.result` / `editor.saved` | Antworten, inklusive Rechte-Flags und Versionsstand. `editor.list.result` trägt `catalog`: Spalten pro Datenquelle, Einträge aus `papi.allow`, `papiEnabled`, `actions` und `values` aus Plugins. Zeilen in `guis` und `editor.load.result` tragen bei Plugin-GUIs `provider` und `providerActive`, Zeilen außerdem `group` und `editorOpen`, die Antwort `groups`. `editor.load` mit `copy` liest auch eine Plugin-GUI ohne Freigabe, nur fürs Duplizieren, Verlauf und geladene Versionen `oldBase` |
| S→C | `editor.open` | Öffnet den Editor, optional mit `gui`. Der Server schickt es erst nach der Rechteprüfung von `/mygui edit` |
| S→C | `editor.rejected` | Abgelehnte Editor-Anfrage: `key`, `args` und `issues` (je Problem `element`, `key`, `args`) |
| C→S | `editor.chunk` / `editor.commit` | Upload von GUI-JSON oder PNG |
| C→S | `editor.access` | Öffnen-Regel ändern (`mygui.manage`) |
| C→S | `editor.reset` | Plugin-GUI auf den Stand des Plugins zurücksetzen, als neue freigegebene Version (`mygui.creator` oder `mygui.manage`) |
| C→S | `editor.versions` / `editor.release` / `editor.version.delete` | Verlauf, Freigeben, Löschen |
| S→C | `editor.versions.result` | Antwort auf `editor.versions`: `gui`, `latest`, optional `released` und `versions` mit einer Zeile je Version (`v`, optional `message`/`byName`/`at`/`title`, `changes` mit `added`, `removed`, `changed`, `commands`, dazu `commandCount`, `consoleCount` und `released`; bei Plugin-GUIs zusätzlich `oldBase`) |
| C→S | `editor.suggest` / `editor.test` | Befehlsvorschläge und ein echter Testlauf |
| S→C | `editor.suggest.result` | Antwort auf `editor.suggest`: `suggestions` mit bis zu 32 Befehlsvorschlägen zum Teiltext `partial` |
| C→S | `editor.resolve` | Echte Werte von bis zu 64 Platzhaltern für den fragenden Creator, Antwort `editor.resolve.result` |
| S→C | `look.open` | Öffnet die Design-Liste. Kein Editor |
| C→S | `look.list` / `look.set` / `look.group` / `look.alias` | Design wählen, Gruppen und Aliase. `look.list` und `look.set` brauchen `mygui.customize`, Gruppen und Aliase `mygui.creator`. `scope: all` setzt den Server-Standard und schreibt die GUI-Datei nicht. `skin: null` entfernt die Wahl. `scope: self` auf Gruppe oder Pack trifft nur GUIs, die der Spieler öffnen darf. `scope: self` auf eine einzelne GUI, die noch nicht freigegeben ist, antwortet wie eine fehlende GUI (`gui_not_found`) und speichert kein persönliches Design; eine freigegebene, aber gesperrte GUI bleibt `look.not_open` |
| S→C | `look.list.result` | Antwort auf `look.list` und frische Liste nach `look.set`, `look.group` und `look.alias`: `creator`, `groups` (`id`, `title`) und `guis` je GUI (`id`, `title`, optional `group`, nur für Creator `alias`, `serverSkin`, `fileSkin`, `skinFrom`, `skin`, bei Plugin-GUIs `provider` und `providerActive`). Für Nicht-Creator nur freigegebene GUIs, die der Spieler öffnen darf. `title` ist für den fragenden Spieler aufgelöst wie in `gui.open` (eingebaute, `stat:`, erlaubte `papi:`- und `ext:`-Werte sowie `{gui.id}`; Unbekanntes und `{param.…}` bleiben stehen). Die Editor-Liste (`editor.list.result`) behält den gespeicherten Titel |
| S→C | `keys.sync` | Nach einem passenden `welcome`, nach `/mygui reload`, nach jeder Änderung und als Antwort auf `keys.list`. `serverId`, `serverName`, `binds` (nur Menüs, die dieser Spieler jetzt öffnen darf, höchstens 32). `title` ist der für diesen Spieler aufgelöste GUI-Titel (wie in `gui.open`, siehe `look.list.result`), bei Editor und Designs leer. `key` und `modifiers` sind die Taste des Servers, nie die des Spielers. `open: true` öffnet den Tasten-Bildschirm (`/mygui keys`). Nur an Verwalter: `all` mit jeder Servertaste ohne Titel, auch auf GUIs, die sie nicht öffnen dürfen. Mit `keys.allow-player-binds`: `playerBinds: true`, und nur in der Antwort auf `keys.list`, höchstens alle drei Sekunden (`Limits.ADDABLE_RESEND_MS`), zusätzlich `addable` (freigegebene GUIs ohne Servertaste, die dieser Spieler öffnen darf, je `id` und `title`). Der Client behält die letzte Liste |
| C→S | `keys.list` | Fordert ein frisches `keys.sync`. Kein Sonderrecht, nur ein abgeschlossener Handshake |
| C→S | `keys.activate` | `{kind, id}` öffnet ein veröffentlichtes Menü. Mit `keys.allow-player-binds` auch eine GUI ohne Servertaste, wie `/mygui open` für sich selbst. Eine Taste, ein Befehl oder eine nicht veröffentlichte GUI im Paket werden ignoriert. Eine Servertaste auf einem Menü, das dieser Spieler nicht öffnen darf, das nicht freigegeben ist oder fehlt, und auf Editor und Designs ohne das nötige Recht, antwortet wie eine GUI ohne Servertaste (`key.not_published`). Das Recht prüft der Server beim Öffnen erneut |
| C→S | `keys.set` / `keys.clear` | Setzt oder entfernt die Servertaste. Beides braucht `mygui.manage` |

Unbekannte Nachrichtentypen ignorieren beide Seiten. Darum bleiben die `keys`-Nachrichten und die optionalen Felder in `welcome` bei Protokoll 7: ein alter Client liest sie nicht, ein alter Server schickt sie nicht. Ein neuer Client an einem alten Server hat einfach keine Menütasten.

### Editor-Einstellungen (nur Client)

`EditorSettings` und `ThemePalette` (client-common) beschreiben persönliche Einstellungen, gespeichert in `.minecraft/config/mygui-editor.json`. `guiSkin` ist dort das Pixel-Design, das dieser Client auf jedem Server sieht, solange er für die einzelne GUI nichts Persönliches gespeichert hat. Fehlt es, gilt der Server-Standard. Das ist nicht das Farbschema des Editors. `EditorLook` (client-mc26) setzt beim Öffnen eines Editor-Screens die `Theme`-Tokens und die ganzzahlige GUI-Skalierung des Fensters und nimmt beides beim Verlassen zurück, damit Spieleransicht und Vorschau unverändert bleiben. Mod Menu ist optional (Entrypoint `modmenu`, nicht in der Jar).

### Texturverteilung ohne Resource Pack

Texturen werden über das Protokoll übertragen und im Client unter `.minecraft/mygui-cache/<sha256>.png` gespeichert.

**Begründung:**
- Admins sollen Bilder im Spiel ändern und sofort sehen können, ohne ein Pack neu zu bauen, hochzuladen und alle Spieler neu laden zu lassen.
- Der Cache nach Hash überträgt jede Textur pro Spieler nur einmal, auch über mehrere Server hinweg.
- Das Server-Resource-Pack bleibt frei für andere Zwecke.

**Bilder von einem anderen Server:** Lehnt der Server ein Speichern mit `mygui.validation.texture_missing` ab, und der Client hat das Bild noch im Cache (Import, Baustein oder Kopie von einem anderen Server), lädt der Editor es als normale Textur hoch und speichert danach noch einmal. Der Server prüft und kodiert es wie jeden Upload neu. Ändert sich dabei der Hash, zieht der Editor die Verweise in der GUI nach (`TextureCarry`). Höchstens ein Bild pro Sekunde, damit das Rate-Limit nicht greift, und nur ein solcher Versuch pro Speichern. Ein Bild, das nicht im Cache liegt, bleibt am Element markiert.

**Nachteile:**
- Beim ersten Öffnen kann eine GUI kurz Platzhalter zeigen, bis die Texturen da sind.
- Der Cache wächst und braucht eine Aufräumregel (Standard: Dateien, die 30 Tage nicht genutzt wurden, werden gelöscht; Obergrenze 64 MB).
- Texturen sind nur in MyGUI-Oberflächen nutzbar, nicht für Vanilla-Items oder Blöcke.
- Die Server-Bandbreite beim Join liegt nicht mehr bei einem CDN.

---

## 2. Modulstruktur und Build

```
MyGUI/
├─ settings.gradle, build.gradle, gradle.properties
├─ api/             ohne MC · Schnittstelle für andere Plugins, steckt in der Paper-Jar
├─ common/          ohne MC · Gson (compileOnly, kommt von MC/Paper)
├─ server-core/     ohne MC · hängt an common
├─ server-paper/    paper-api (compileOnly) · bündelt common + server-core
├─ client-common/   ohne MC · hängt an common
├─ client-mc26/     Fabric Loom · bündelt common + client-common
├─ testkit/         ohne MC · `GuiCheck` für Plugin-Autoren, bündelt common
├─ test-env/        Wegwerf-Server, Dev-Client und das Beispiel-Plugin (sample-plugin)
└─ docs/
```

- **Java 25 in allen Modulen.**
- **Neue Minecraft-Versionen:** Versionsabhängiger Code liegt nur in `client-mc26` und im Paper-Adapter. Bricht ein neues Release die API, wird dort angepasst oder ein Nachbarmodul ergänzt (z. B. `client-mc27`). Die Kernmodule bleiben unverändert.
- **Gradle 9.8.2, Groovy-DSL**, wie bei den bestehenden Mods.
- **Kein Shadow/Relocation nötig:** Eigener Code liegt unter `io.zfzfg.mygui.*`. Gson stellen Minecraft und Paper bereits bereit. Die Ausgabe von `common`/`server-core`/`client-common` wird direkt in die Jars kopiert.
- **Minecraft 26.x ist nicht obfuskiert.** Deshalb braucht es keine Mappings und Loom arbeitet mit Mojang-Namen.
- **`checkLang`:** Ein Gradle-Task vergleicht die Schlüssel und Platzhalter-Argumente (`%s`/`%d` bzw. `{0}`) von `en_us.json` und `de_de.json` (Client) und `messages_en.properties`/`messages_de.properties` (Paper) und lässt den Build bei Unterschieden fehlschlagen. Er lässt den Build auch fehlschlagen, wenn ein Schlüssel in `en_us.json`, `de_de.json`, `messages_en.properties` oder `messages_de.properties` doppelt vorkommt; die Meldung nennt Datei und Schlüssel, weil `JsonSlurper` und `Properties` doppelte Schlüssel sonst still überschreiben würden. Er prüft außerdem, dass jeder wörtliche `mygui.*`-Schlüssel im Code in `en_us.json` steht (und jeder im Server-Code verwendete Chat-Schlüssel in `messages_en.properties`), dass die zur Laufzeit gebauten Schlüsselfamilien `mygui.help.<row>`/`mygui.help.<row>.keys`, `mygui.look.from.<from>`, `mygui.source.<source>`, `mygui.prop.<suffix>` und `mygui.placeholder.<key>` in beiden Sprachdateien vorhanden sind, dass alle Texte in `messages_en.properties` und `messages_de.properties` gültige `MessageFormat`-Muster sind, dass jede Berechtigungskonstante aus `Permissions.java` (ohne die auf einen Punkt endenden Familienpräfixe) in `plugin.yml` deklariert ist und dass jede Vorlage in `actions.yml` ein `command:` sowie ein `as: player` oder `as: console` hat. Er lässt den Build außerdem fehlschlagen, wenn `actions.yml` keine Einträge hat (`actions.yml: no entries`), wenn `client-mc26/src/main/resources/fabric.mod.json` kein gültiges JSON ist und wenn ein Ableitungsort für die zur Laufzeit gebauten Schlüsselfamilien nicht gefunden wird (z. B. `HelpPopup.ROWS`, die `skinFrom`-Werte aus `LookRequests`, die Namen aus `BuiltinDataSources`, `ValueCatalog.BUILT_IN` oder `MyGuiCommand.messageKey`).
- Fertige Jars werden nach dem Build nach `dist/` kopiert.

---

## 3. Datenmodell

### GUI-Definition (Schema 9)

```json
{
  "schema": 9,
  "id": "shop",
  "title": "Shop ({online}/{max_players})",
  "size": { "w": 220, "h": 140 },
  "background": { "color": "#E01A222D", "texture": null },
  "refresh": 5,
  "elements": [
    {
      "id": "title",
      "type": "label",
      "rect": { "x": 10, "y": 8, "w": 200, "h": 12 },
      "text": "Willkommen im Shop · Geld: {papi:vault_eco_balance}",
      "style": { "textColor": "#FFEDF4FF", "align": "center", "scale": 1, "shadow": true }
    },
    {
      "id": "top_list",
      "type": "scroll",
      "rect": { "x": 10, "y": 25, "w": 200, "h": 70 },
      "list": { "source": "top_kills", "limit": 20, "rowHeight": 14 }
    },
    {
      "id": "row_label",
      "type": "label",
      "parent": "top_list",
      "rect": { "x": 12, "y": 27, "w": 130, "h": 10 },
      "text": "#{row.rank} {row.name}: {row.value}"
    },
    {
      "id": "btn_buy",
      "type": "button",
      "rect": { "x": 10, "y": 100, "w": 95, "h": 20 },
      "text": "Kaufen",
      "style": { "color": "#FF28523D", "hoverColor": "#FF35704F", "textColor": "#FFFFFFFF", "border": "#FF437858", "icon": "9f86d081…" },
      "action": { "type": "run_console", "ref": "shop_buy" },
      "playerEditable": ["style.color"]
    }
  ]
}
```

- **Elementtypen:** `panel`, `label`, `button`, `image`, `toggle`, `slider`, `text_input`, `item`, `scroll`, `progress`.
- **Schema 9 ergänzt optional:** `bind.selected` mit `selectedValue`, `bind.enabled`, `bind.variant`, `bind.count`; `style.variant` (`danger`, `warning`, `success`), `style.selectedColor`, `style.barColor`, `style.highlightDirty`; `list.emptyText` und `list.slots`; `confirmDanger`, `confirmYes`, `confirmNo` an Aktionen; `stack` und `stackIn` am Element; der Typ `progress` und der eingebaute Wert `{gui.id}`. Die Farbe löst sich jetzt so auf: Spielerwert → ausgewählt → Variante → Element-Style → Standard. Siehe [Plugin-Schnittstelle](#plugin-schnittstelle).
- **Schema 8 ergänzt optional:** Aktionsart `call` mit `args`, `bind` und `hidden` am Element, `columns` und `columnWidth` in `list`, `item` in Zeilen darf `{row.x}` sein, `editPolicy` an der GUI und die Platzhalter `{param.x}` und `{ext:ns.key}`. `bind` und `editPolicy` bekommen Spieler nie. Siehe [Plugin-Schnittstelle](#plugin-schnittstelle).
- **Schema 7 ergänzt optional:** `step`, `inputType` (`text`, `integer`, `player`), `maxLength` und `persist` an Eingabefeldern, dazu den Platzhalter `{input.<id>}`. In Texten und Tooltips zeigt ihn der Client mit dem aktuellen Wert, in Befehlen und `feedback` setzt ihn der Server nach der Prüfung ein. `text` ist bei `text_input` der Startwert. Regeln und Ablauf stehen unter [Eingaben](#eingaben).
- **Schema 6:** Fehlt `background.color` oder `background.border`, heißt das jetzt "keine Farbe" bzw. unter einem Design "Farbe der Palette". Vorher setzte das Laden still die Standardfarbe ein und überdeckte so jedes Design. Die Migration trägt bei GUIs ohne Design die Standardfarbe ein und entfernt sie bei GUIs mit Design.
- **Schema 5 ergänzt optional:** `background.skin` und `style.skin` (Pixel-Designs, Ids in `Skins`: `vanilla`, `deepslate`, `stone`, `oak`, `parchment`, `nether`, `end`, `prismarine`, `blossom`, `dusk`, `lantern`, `honey`, `overgrown`, `tide`, `frost`, `ink`, `royal`; bei Elementen zusätzlich `flat`). Eine weitere Id ändert das Schema nicht, der Server prüft nur die Liste. Ohne Design bleibt das alte flache Aussehen, ein Element ohne eigenes Design folgt der GUI. Eigene Farben überschreiben die Palette, die Kanten werden daraus abgeleitet. Die Paletten liegen im Client (`Skin`), der Server prüft nur die IDs (`Skins`).
- **Schema 4 ergänzt:**
  - `gui.refresh`: Intervall in Sekunden (1–3600, 0 oder `null` = aus) für Live-Aktualisierungen per `gui.update`. Sendet bei offener GUI nur geänderte Texte, Tooltips und Sperrzustände, dazu Titel oder die Elementliste, wenn sich etwas davon ändert.
  - `list` auf `scroll`: Dynamische Listen-Konfiguration (`source`, `limit`, `rowHeight`). Kinder des Scroll-Bereichs definieren die Zeilenvorlage und werden vom Server vervielfacht. Der Editor legt beim ersten Wählen einer Quelle eine Startzeile an, setzt auf eine Liste gezogene Elemente in die Zeile und zeigt Wiederholungen blass an. `online_players` liefert `{row.value}` als Ping.
  - Platzhalter `{…}` in Texten und Tooltips: Eingebaute Werte (`{online}`, `{max_players}`, `{player}`, `{world}`, `{tps}`, `{ping}`, `{stat:<name>}`), Zeilenwerte in Listen (`{row.rank}`, `{row.name}`, `{row.value}`, `{row.ping}`, `{row.world}`) sowie PlaceholderAPI (`{papi:<identifier_param>}`, standardmäßig alle erlaubt, optional einschränkbar über `config.yml`). Bewusste Entscheidung des Betreibers: Mit der Standardfreigabe darf jeder Creator jeden Platzhalter nutzen, auch Varianten mit Spielerparameter (z. B. fremde Kontostände) und Erweiterungen, die Code auswerten. Wer das nicht will, setzt `papi.allow`. Unbekannte Schlüssel und `{stat:…}` mit nicht unterstütztem Namen werden beim Speichern gemeldet, bleiben aber als Text erhalten.
  - Zeilenklicks: Bei Klick auf einen Button in einer generierten Liste schickt der Client nur die Element-ID (`<id>~<zeile>`, das `~` kommt in gespeicherten IDs nicht vor). Der Server liest den Wert aus der Liste, die zur gesendeten Ansicht gehört, und prüft Spielernamen streng gegen `^[a-zA-Z0-9_]{1,16}$`. Fehlt die Zeile oder ein Wert, läuft nichts. Die Vorlage selbst ist nicht klickbar, und in Befehlen dürfen nur `{row.name}` und `{row.rank}` stehen.
- **Schema 3 ergänzt optional:** `style.color2` und `background.color2` (vertikaler Verlauf), `style.fit` (`stretch`, `contain`, `cover`), `item` (Item-ID ohne Daten), `tooltip`, `hoverSound` und `clickSound` (Vanilla-Ton-IDs, nur beim Client), `group` (nur Editor, `PlayerView` entfernt es).
- **Farben** werden als `#AARRGGBB` gespeichert.
- **Koordinaten** sind GUI-Pixel relativ zur linken oberen Ecke der GUI. Die GUI wird auf dem Bildschirm zentriert.
- **Scroll-Bereich:** Element vom Typ `scroll`. Kinder verweisen über `parent` darauf und bleiben flach in der Liste. Ihr `rect` nutzt GUI-Koordinaten und darf bis y = 1024 reichen. Der Editor zeigt sie an Ort und Stelle (auch unter der GUI), die Spieler-Ansicht beschneidet und verschiebt sie.
- **Einblend-Effekt:** `anim` mit `preset` (`fade`, `slide_up`, `slide_down`, `slide_left`, `slide_right`, `scale`), `duration` und `delay` bis 2000 ms. Läuft nur beim Client, dort abschaltbar. Items haben keine Deckkraft und erscheinen deshalb nach der halben Einblendung.
- **Aktionen:** `open_gui` (ref = GUI-ID), `close`, `open_url` (`url`, nur http/https mit Host, ohne Nutzerinfo `user@host`, ein `@` im Pfad oder in der Query bleibt erlaubt, und ohne numerischen IP-Host außerhalb der punkgetrennten Dezimalschreibweise (kein reines Zahlen-, Hex- oder Oktal- oder Kurzformat wie `2130706433`, `0x7f000001` oder `0177.0.0.1`) und ohne eingeklammerte IP-Literale wie `http://[::1]/` (DNS-Namen, kanonisches IPv4 in punkgetrennter Dezimalschreibweise, Ports von 1 bis 65535 und Doppelpunkte im Pfad bleiben erlaubt; ein fehlender Port bleibt erlaubt, Port 0 oder über 65535 wird abgelehnt); der Server schickt `gui.open_url` erst nach dem Klick, der Client fragt immer nach), `run_player`/`run_console`, `call` (ref = `namespace:action`, Plugin-Funktion; siehe [Plugin-Schnittstelle](#plugin-schnittstelle)). Bei `run_*` steht entweder `command` (Freitext) oder `ref` (Vorlage). Zu `command` kann `more` bis zu 7 weitere Befehle mit demselben Modus ergänzen: Der Server prüft vor dem Start alle Rechte und stoppt beim ersten Fehler. Dazu optional `permission`, `closeAfter`, `cooldown`, `confirm`, `feedback`, `whenDenied`. Die `permission` prüft der Server auch bei `open_url` und `open_gui` beim Klick (ohne Recht `mygui.error.no_permission`, kein `gui.open_url` beziehungsweise kein Öffnen der Ziel-GUI und kein Start des Cooldowns), und `blocked`/`whenDenied` greifen dort wie bei `run_*` und `call`.
- **Versionierung:** `schema` wird beim Laden geprüft. Ältere Schemata laufen durch `SchemaMigrator`, neuere werden abgelehnt. Ältere Schemata bleiben gültig: die Schritte setzen meist nur die Nummer. Ganzzahl-, Wahrheits-, Text- und Zahlenfelder werden beim Laden ebenfalls streng geprüft: Ein vorhandener Wert muss schon im JSON eine ganze Zahl (Nachkommastellen nur null, im `int`-Bereich), ein `true`/`false`, ein Text beziehungsweise eine Zahl (`min`, `max`, `value`; bei diesen bleiben die Sonderwerte `NaN` und `Infinity` ladbar, weil der Validator sie als `input_bounds` meldet) sein, und `type` an Element und Aktion muss eine gültige Enum-Id nennen (geschriebene Id oder Konstantenname, wie Gson sie liest); sonst gilt die Datei als `mygui.error.json_invalid`; fehlende und `null`-Werte laden wie bisher. Auch Einträge in Textlisten (`more`, `playerEditable`, `inputs`, die EditPolicy-Listen) und Werte in `args` müssen Texte sein. Gson würde sonst Zahlen und Wahrheitswerte still als Text lesen, Texte als Zahl oder `false`, Nachkommastellen abschneiden, zu große Zahlen umbrechen und unbekannte Enum-Werte als `null` lesen, das eine spätere Kopie als Standardelement oder -aktion füllt.
- **Spieler sehen keine Befehle.** `gui.open` geht durch `PlayerView` und enthält bei jeder Aktion nur `type`, `confirm`, `confirmDanger`, `confirmYes`, `confirmNo` und `inputs` (IDs der Felder, die der Knopf liest) sowie bei `open_gui` `ref` (die Ziel-Id), wenn der Spieler das Ziel öffnen darf und die Permission am Knopf hat. Kann ein Knopf nicht laufen, nennt die Fehlermeldung den Befehl oder die Vorlage nur Spielern mit `mygui.creator`, alle anderen bekommen `mygui.error.button_broken`.

### Befehls-Vorlagen (`plugins/MyGUI/actions.yml`)

```yaml
shop_buy:
  command: "eco take %player% 100"
  as: console          # console | player
  permission: mygui.public            # bei Konsole empfohlen; ohne Permission gibt es eine Warnung
  description: "100 Coins abziehen"   # nur Anzeige, nie der Befehlstext
```

Vorlagen sind optional. Ein Creator mit `mygui.creator` kann den Befehl auch direkt am Button eintragen. Bei einer Vorlage entscheidet `as` in dieser Datei, nicht der Button. Konsolen-Freitext braucht zusätzlich `mygui.command.console` und immer eine Permission (`mygui.public` heißt: jeder mit GUI-Zugriff). Die Permission am Knopf selbst gilt bei Vorlagen genauso: Der Server prüft sie beim Klick zusätzlich zur Permission der Vorlage, und dieselbe Regel entscheidet über `blocked` und `whenDenied` in der Spieleransicht.

### Eingaben

Ein Slider, Schalter oder Textfeld löst nie selbst einen Befehl aus. Ein Knopf liest den Wert über `{input.<Element-ID>}`.

| Feld | Wert im Befehl | Prüfung beim Klick |
|---|---|---|
| Slider, Zahlenfeld (`inputType: integer`) | Zahl, neu geschrieben (`007` wird `7`) | nur ASCII-Ziffern, `min`, `max` (höchstens ±2147483647), `step` |
| Schalter | `true` oder `false` | genau diese Werte |
| Spielername (`inputType: player`) | Name | `^[a-zA-Z0-9_]{1,16}$` und der Spieler ist online |
| Freier Text (`inputType: text`) | nicht erlaubt | Klick wird abgelehnt |

**Ablauf:** `gui.open` nennt pro Knopf in `action.inputs` die Felder, die er liest, höchstens 8. Der Client prüft sie mit denselben Regeln (`InputRules`) und markiert ein falsches Feld, das ist nur Hilfe. `gui.click` trägt die Werte als Strings in `values`. Der Server nimmt Regeln und Befehl aus seiner gespeicherten GUI, prüft jeden Wert und setzt ihn ein. Danach laufen die üblichen Rechteprüfungen auf dem fertigen Text. Ein ungültiger oder fehlender Wert lehnt den Klick ab und startet keinen Cooldown. Bleibt ein `{input.` übrig, läuft nichts.

**Regeln:**
- Felder in einer Listenzeile sind nicht lesbar, weil jede Zeile eine eigene Kopie hat. Ein Knopf in einer Zeile darf ein Feld außerhalb der Liste lesen.
- Ein Feld, das in der zuletzt gesendeten Ansicht nicht steht (`hidden` oder per `bind.visible` entfernt) oder das `bind.enabled` sperrt (bei Eingaben nur der Schalter, weil `bind.enabled` nur für `button`, `image`, `toggle` und `item` gilt), bricht den Klick ab (`mygui.error.input_broken`), bevor ein Befehl läuft oder ein `call`-Handler aufgerufen wird — auch wenn ein veränderter Client einen Wert für dieses Feld schickt.
- `GuiDiff.tuple` enthält Typ, `min`, `max` und `step` jedes gelesenen Felds. Wer ein Feld eines freigegebenen Konsolenbefehls weitet, durchläuft die Rechteprüfung erneut.
- Der Klick hält alle Regeln selbst ein, weil von Hand geänderte Dateien auch mit Validator-Problemen laden.
- `actions.yml` lehnt `{input.…}` beim Laden ab. Eine Vorlage legt keine Grenzen fest, und jeder Creator könnte ein Feld mit beliebigem Bereich anhängen.
- Es gibt keine Regex vom Creator, weil sie im Haupt-Thread gegen Spielereingaben laufen würden.

**Werte behalten (`persist`):** Der Creator schaltet es pro Slider, Schalter oder Zahlenfeld ein, ein neues Recht gibt es nicht. `gui.click` und `gui.closed` tragen die Werte in `persist`, denn ein Schließen-Knopf lässt den Server schließen, und danach kommt kein `gui.closed`. Der Server prüft gegen die gespeicherte GUI und schreibt nur bei einer Änderung. Der Wert gilt nur in dieser GUI. Passt er nach einer GUI-Änderung nicht mehr, wird er beim Slider eingepasst, beim Zahlenfeld gilt wieder der Startwert.

**Noch nicht gebaut, jeweils eine eigene Entscheidung:** Formulare mit Freitext (neue Aktionsart, Ziel, Begrenzung, Moderation), Suche in Listen, Rechnungen wie eine Preisanzeige, Vorlagen mit eigenen Feldgrenzen, behaltene Werte in anderen GUIs.

### Einfügbare Werte im Editor

Der Picker und die Vorschläge beim Tippen von `{` nutzen `ValueCatalog`. Eingebaute Namen sind im Client übersetzt. `catalog` in `editor.list.result` ergänzt nur, was der Client nicht wissen kann: Spalten pro Datenquelle (`DataSource.columns`) und Einträge aus `papi.allow`. Der Katalog bietet nur an und ändert keine Rechte, jede Speicherung wird weiter geprüft. PlaceholderAPI kennt keine Liste aller Platzhalter, deshalb gibt es zusätzlich ein freies Eintippen.

`editor.resolve` schickt nur Schlüssel, höchstens 64, und braucht so keinen Upload eines unfertigen Entwurfs. Es verlangt `mygui.creator`, hält `papi.allow` ein und liefert Werte nur an den Fragenden. Bausteine liegen in `.minecraft/mygui-blocks` und bleiben im Client. Enthaltene Befehle durchlaufen beim Speichern der GUI die normale Rechteprüfung.

`catalog` enthält außerdem `actions` (`ref`, Label, Beschreibung, `hasPermission`) und `values` (`key`, Label, Beispielwert) aus den Plugins. `hasPermission` folgt derselben Regel wie das Speichern.

### Plugin-Schnittstelle

Plugins nutzen das Modul `api` (`MyGuiApi` über den Bukkit-`ServicesManager`, `softdepend: [MyGUI]`). Der Leitfaden für Plugin-Autoren steht in [PLUGIN_API.md](PLUGIN_API.md), ein Beispiel in `test-env/sample-plugin`. Der Kern liegt in `ExtensionRegistry` und `ServerApi` und bleibt ohne Bukkit testbar. Alle Aufrufe laufen im Haupt-Thread, andere Threads bekommen eine `IllegalStateException`. Ausnahmen: `apiVersion()` und `GuiExtension.namespace()` sind auf jedem Thread erlaubt, und `namespace()` geht auch auf einem alten (geschlossenen oder ersetzten) Handle. `close()` auf einem solchen Handle ist im Haupt-Thread ein No-op (es tut nichts und entfernt nicht den Nachfolger), wirft aber außerhalb des Haupt-Threads weiter eine `IllegalStateException`; die anderen Handle-Methoden (`action`, `asyncAction`, `values`, `list`, `texture`, `fragment`, `installGui`) werfen bei altem Handle oder falschem Thread eine `IllegalStateException`. Handler-Aufrufe, `fetch`-Aufrufe von Listenquellen und `value`-Aufrufe von Wertequellen über 50 ms werden geloggt: Handler mit dem Plugin-Namen (Owner) bei jedem langsamen Aufruf, langsame Listenquellen nur mit dem Quellennamen, aber auf höchstens einmal pro Minute je Quelle und Art gedrosselt; langsame Wertequellen mit dem Plugin-Namen, aber auf höchstens einmal pro Minute je Namensraum gedrosselt. Auch fehlgeschlagene Listenabrufe und Zeilen ohne freien Slot werden nur mit dem Quellennamen und je Quelle und Art höchstens einmal pro Minute geloggt. Aufrufe von `catalog()` und `columns()` werden nicht getimt, ein langsamer Aufruf dort wird also nicht wegen seiner Dauer geloggt. Beim `PluginDisableEvent` meldet der Paper-Adapter alles dieses Owners ab.

- **Parameter (`{param.x}`):** Sie liegen nur in `Session`, gesetzt durch `open()`. Kein Client-Paket kann sie setzen. `open_gui` gibt sie weiter.
- **Werte (`{ext:ns.key}`):** `PlayerView` fragt das Plugin im Haupt-Thread. `null`, eine `RuntimeException`, eine `LinkageError` oder eine `StackOverflowError` lässt den Platzhalter stehen; ein solcher Fehler wird höchstens einmal pro Minute je Namensraum geloggt. Andere `Error`s, etwa eine `AssertionError`, werden nicht gefangen und laufen weiter, sodass der Aufbau der Ansicht abbricht. Langsame Quellen landen ebenfalls im Log.
- **`call`:** `ref` ist `namespace:action`, `args` darf `{row.x}`, `{param.x}` und `{input.x}` lesen. Werte in `args` dürfen keine Steuerzeichen enthalten. Das `args`-Tupel in `GuiDiff` ist längen-prefixed, damit ein Wert mit Trennzeichen kein weiteres Paar vortäuschen kann und die Rechteprüfung dann nicht überspringt. Der Klick läuft durch die üblichen Prüfungen, danach prüft der Server `ActionInfo.permission` und die `permission` des Knopfs aus der Datei und ruft den Handler erst auf, wenn der Klicker beide hat, soweit sie gesetzt sind. Eine leere `ActionInfo.permission` (`null` oder nur Leerzeichen) zählt als kein Recht. Beim Speichern braucht der Creator, der die Aktion an einen Knopf hängt, die `ActionInfo.permission` oder, wenn sie leer ist, `mygui.command.console`, nicht die `permission` des Knopfs. Der Klick prüft die `args` wie der Validator (höchstens 16 Einträge, einfache Namen, Werte ohne `null` und Steuerzeichen und mit höchstens 256 Zeichen, Platzhalter nur `{row.…}`, `{param.…}` und `{input.…}`), damit eine von Hand geänderte Datei den Handler gar nicht erreicht; der Spieler sieht dann wie bei einem defekten Knopf nur den allgemeinen Fehler, ein Creator den konkreten. Exceptions landen im Log, der Spieler sieht `mygui.error.command_failed`.
- **`bind`:** Das Feld setzt `value`, `min`, `max`, `visible`, `item`, `icon`, `count`, `selected`, `enabled` und `variant` aus Platzhalter-Schlüsseln. `bind` hat Vorrang vor `persist`. Ohne Antwort bleiben `item`, `variant`, `value` und `icon`, wie in der Datei gespeichert. Eine vorhandene, ungültige Antwort löscht dagegen `bind.item` und entfernt `bind.variant`; `value` und `icon` behalten dann den gespeicherten Stand, während `bind.count` nichts zeigt. Nur `visible` und `enabled` schließen: Nur genau `true` (Groß- und Kleinschreibung egal) zeigt das Element oder lässt es aktiv. `bind.enabled` gilt nur für `button`, `image`, `toggle` und `item`; auf anderen Elementtypen lehnt der Validator es ab, und die Spieleransicht ignoriert es. `resolveClick` prüft das gegen die zuletzt gesendete Ansicht, ein veränderter Client kann also weder ein verstecktes noch ein mit `enabled` gesperrtes Element anklicken. Ein durch `whenDenied` gesperrter Knopf läuft weiter bis zur Rechteprüfung, damit die Meldung sagt, woran es liegt. `bind.min` und `bind.max` sind nur Anzeige, der Server prüft Eingaben gegen die gespeicherte GUI. `bind.min` und `bind.max` wirken als Paar: Eine unbrauchbare Antwort für eine Grenze fällt auf die in der Datei gespeicherte Grenze dieser Seite zurück, und eine einzelne brauchbare Grenze wird nur zusammen mit der gespeicherten anderen Grenze übernommen, solange der entstehende Bereich gültig bleibt (`min` unter `max`). Ist das entstehende Paar umgekehrt oder gleich, oder ist keine Grenze brauchbar, bleiben beide gespeicherten Grenzen stehen. `selected` und `count` stehen nur in der Ansicht: Ihre Werte aus einer Datei werden vorher entfernt und nie gezeigt. Der in der Datei angegebene Fortschrittswert ist dagegen die anfängliche Füllung des Balkens: Bleibt die `bind.value`-Antwort aus oder ist sie keine gültige Zahl, bleibt er stehen, eine gültige Antwort überschreibt ihn. Für den Wert eines Schiebereglers gilt dasselbe.
- **Ungespeicherte Eingaben:** Der Server schickt gebundene Werte bei jeder Änderung am Element, also auch wenn sich nur der Tooltip ändert. `FieldEdits` im Client merkt sich pro Feld den zuletzt bekannten Serverwert. Solange ein Feld davon abweicht, nimmt es neue Werte nicht an. Mit dem Klick, der das Feld liest, gilt wieder der Server. Ein `fieldError` macht das rückgängig.
- **Listen:** `emptyText` wird zu einem generierten Label `<id>~empty`. Generierte Zeilen-Ids bleiben im Limit von 32 Zeichen; bei langen Vorlagen-Ids bleiben Anfang und Ende der Id erhalten und zwischen ihnen steht ein kurzes Hash-Kürzel über die ganze Id, damit Vorlagen, die sich nur in der weggelassenen Mitte oder nur am Ende unterscheiden, nicht ohne Weiteres dieselbe Zeilen-Id bekommen; ausgeschlossen ist eine Kollision damit grundsätzlich nicht. `slots` ordnet die Zeilen in `PlayerView.fetchRows` nach der Spalte `slot` und füllt Lücken mit leeren Zeilen, damit `rowIndex` und der Klick dieselbe Zeile meinen. Kopien freier Slots haben keine Aktion, und `resolveClick` lehnt sie ab. Die `list`-Konfiguration inklusive des Quellennamens entfernt `PlayerView` nach dem Expandieren: Spieler bekommen nur die fertigen Zeilen und das leere Label.
- **Stapel:** `StackLayout` setzt die Rechtecke der Mitglieder in `PlayerView` nach allem, was Elemente entfernt, und entfernt danach `stack` und `stackIn`. Der Client bekommt also fertige Rechtecke, und eine geänderte Sichtbarkeit schickt schon heute die ganze Elementliste. Der Editor rechnet in `EditorState.revalidate` mit allen Mitgliedern, der Validator prüft diesen größten Fall. Ein verstecktes Panel nimmt seine Mitglieder mit, ob ausgeblendet oder per `bind.visible`: `ListExpander.hiddenIds` folgt dafür neben `parent` auch `stackIn`, weil Panelmitglieder kein `parent` haben. `PreviewView` markiert gebunden ausgeblendete Elemente wie `PlayerView` vor dem Expandieren als versteckt.
- **Fragmente:** `GuiFragments.resolve` setzt `include` vor dem Hash in den Dateitext ein. Danach sehen Merge, Policy, Versionen und Editor eine normale GUI, und ein geändertes Fragment zählt als Update jeder Seite.
- **Async-Aktionen:** `asyncAction` gibt ein `CompletableFuture` zurück. `Session.pending` hält den Knopf gesperrt (`markPending` beim Neuaufbau der Ansicht), `PlatformBridge.runOnMain` holt die Antwort in den Haupt-Thread. Nach 30 Sekunden meldet `tick` einen Fehler, eine spätere Antwort oder eine Antwort nach dem Schließen wird verworfen.
- **Prüfung ohne Server:** `GuiBundleCheck` hält, was `install` und das Modul `testkit` gemeinsam prüfen. `/mygui dev <id>` installiert `dev/<id>.json` auf demselben Weg.

**Plugin-GUIs:** `installGui` speichert die Datei aus dem Jar als `providers/<id>.base.json` und Owner, Hash und Plugin-Version in `providers/<id>.meta.json`. Die GUI selbst bleibt ein normaler Eintrag in `VersionStore`. `access` aus der Datei wird nur bei der ersten Installation angewendet, und nur wenn noch keine Öffnen-Regel existiert. Einen `access`-Block in späteren Dateiversionen hinzuzufügen oder zu ändern hat keine Wirkung auf die gespeicherte Regel, auch wenn die erste Fassung keinen hatte. Danach ist die einzige spätere Änderung die Regel, die ein Admin über `/mygui access` oder `editor.access` setzt. `editPolicy` legt fest, was ein Admin ändern darf: `gui`, `defaults`, `elements` und `zones`, mit den Gruppen `text`, `style`, `layout`, `sounds`, `anim` und `hide`. Funktion und Reihenfolge sind nie freigebbar. Die `group` eines Elements ist die Ausnahme: Ein Admin darf sie immer ändern, ganz ohne Freigabe in der `editPolicy`; sie gruppiert nur die Auswahl im Editor, und Spieler sehen sie nie, weil `PlayerView` sie entfernt.

- **Update:** Ist der Hash anders, baut `ProvidedGuiMerge.merge(alteBasis, adminStand, neueBasis)` die neue Fassung. Nur freigegebene, vom Admin geänderte Felder bleiben, dazu `custom_`-Elemente, die noch in eine Zone passen. Ein Entwurf wird genauso gemerged und wird nur dann als neue Entwurfsversion gespeichert, wenn das gemergte Ergebnis gültig ist und gespeichert werden kann. Andernfalls bleibt der frühere Entwurf unverändert im Verlauf, und der Update-Hinweis (`mygui.update.draft_kept`) sagt das. Ist das Ergebnis der freigegebenen Fassung ungültig, geht die neue Basis live, und die Admin-Fassung bleibt im Verlauf. Was dabei wegfällt, steht als Schlüssel mit Argumenten in `providers/<id>.meta.json` und kommt mit `editor.load.result` (`updateNotes`, `updateId`) zum Editor, der es einmal je Update und Spielsitzung zeigt. Die `group` eines Elements bleibt dabei nicht erhalten und wird nicht gemeldet: Stillschweigend gewinnt die `group` der neuen Datei, ohne Eintrag in den Update-Hinweisen.
- **Speichern:** Läuft das Plugin, prüft `ProvidedGuiMerge.violations` jede Fassung und meldet `mygui.validation.locked`. Der Server überschreibt ein mitgeschicktes `editPolicy` immer mit dem Stand des Plugins. Die Rechteprüfung für Befehle gilt nur für `custom_`-Elemente.
- **Zonen:** Eine Zone darf `layout` nicht freigeben, das lehnt `checkBundle` ab. Der Server prüft gegen das Rechteck des Plugins, sonst würde der Editor Elemente annehmen, die das Speichern ablehnt.
- **Weitere Regeln:** Löschen ist gesperrt, solange das Plugin läuft. `editor.reset` setzt auf die Basis zurück, als neue Version. Alte Versionen mit anderer Basis (`oldBase`) lassen sich ansehen, aber nicht freigeben. Ist das Plugin weg, fallen die Sperren weg: Die GUI lässt sich löschen, und der Server prüft gespeicherte Änderungen nicht mehr gegen die `editPolicy`, sodass eine GUI, die etwas freigibt, wieder bearbeitet werden kann. Gesperrt bleibt eine GUI, deren `editPolicy` nichts freigibt: Sie hat auch ohne das Plugin keinen Editor. Der Ausweg ist das Duplizieren (`copy`) — die Kopie ist eine normale GUI ohne Policy und zeigt alle Elemente, weil `EditLocks.detach` im Duplikat `hidden` bei jedem Element löscht; das Original bleibt unverändert. Defekte `providers/`-Dateien werden gemeldet und nicht überschrieben, die GUI bekommt dann keine Updates.

### Versionen und Zugriff

`guis/<id>.json` ist die freigegebene Fassung. GUIs aus Plugins haben zusätzlich `providers/<id>.base.json` und `providers/<id>.meta.json`. `guis/<id>.meta.json` enthält nur, wer öffnen darf (`all`, `permission`, `admin`). Der Verlauf liegt in `versions/<id>/`. Speichern erzeugt eine neue Version und ändert die freigegebene Datei nicht. `/mygui open` und `open_gui` öffnen immer die freigegebene Version. Alte Versionen sind reine Ansicht (`gui.view`, Recht `mygui.versions`).

Fällt ein Schritt beim Speichern aus, geht der Index im Speicher auf den Stand der Platte zurück. Versionsdateien werden erst gelöscht, wenn der neue Index geschrieben ist. Fehlt `index.json` oder ist sie defekt, wird sie beim Start aus den Versionsdateien neu aufgebaut: Nachrichten und Autoren fehlen dann, jede Fassung und jede Nummer bleibt. Die defekte Datei bleibt als `index.broken.<n>.json` liegen. Ein Schema-Schritt erzeugt keine neue Version. Wie das geprüft wird, steht in [TESTING.md](TESTING.md).

### Spieleranpassungen (`plugins/MyGUI/players/<uuid>.json`)

```json
{ "shop": { "$skin": "oak", "btn_buy": { "style.color": "#FF3A7BD5" }, "volume": { "value": "70" } } }
```

Die Werte werden **serverseitig** gespeichert, damit Admins sie einsehen und zurücksetzen können und sie auf jedem Gerät gelten. Gespeichert wird nur, was das Element in `playerEditable` freigibt, und unter `value` der letzte Wert eines Felds mit `persist`. `$skin` ist das Pixel-Design, das dieser Spieler für diese GUI auf diesem Server sieht. Es ist kein Elementname. Fehlt es, gilt der Server-Standard, und ohne den das Design aus der GUI-Datei. Eine defekte Datei wird gemeldet und nicht überschrieben: Der Spieler arbeitet ohne Anpassungen weiter, Änderungen schlagen fehl, bis ein Admin sie repariert hat und der Spieler neu joint.

Der Server-Standard, der Alias und die Gruppe liegen in `look/<id>.json`, die Gruppennamen in `groups.json`. Beides ist keine GUI-Datei: ein Plugin-Update und eine neue Version fassen es nicht an, und eine defekte Datei sperrt die GUI nicht. Eine Gruppe ordnet nur die Liste und setzt beim Anwenden das Design der aktuellen Mitglieder. `/mygui open` und die anderen Verwaltungsbefehle nehmen den Alias, ein `open_gui`-Knopf bleibt bei der Id. Spieler ohne `mygui.creator` öffnen den Editor nicht. `/mygui look` zeigt nur die Design-Liste. Eine Plugin-GUI, deren `editPolicy` nichts freigibt, hat auch für Creator keinen Editor, das Design lässt sich trotzdem setzen. Wird eine GUI gelöscht, geht ihre `look/<id>.json` mit, damit eine neue GUI mit derselben Id nichts erbt.

### Gegenstand öffnet eine GUI

Ein Gegenstand in der Haupthand kann eine freigegebene GUI öffnen. Die Bindung liegt in `items/<material>.json` (Schema 1, Feld `gui`) und nicht in der GUI-Datei. `/mygui bind <gegenstand> <gui>` setzt sie, `/mygui clear <gegenstand>` nimmt sie weg. Beides braucht `mygui.manage`, ein neues Recht gibt es dafür nicht. Ein späteres Binden desselben Gegenstands ersetzt die vorherige GUI. Ein Rechtsklick mit dem Gegenstand in der Haupthand öffnet die freigegebene Fassung mit denselben Regeln wie `/mygui open`, einschließlich der Chat-Meldung, wenn der Mod fehlt. Wer die GUI nicht öffnen darf, bekommt sie nicht, und ein ungebundener Gegenstand öffnet nichts. Die Nebenhand zählt nicht. Beim Löschen der GUI fallen ihre Bindungen weg. Auch eine defekte Bindungsdatei, deren `gui`-Feld noch lesbar ist und diese GUI nennt, wird dabei mitgelöscht, damit eine neue GUI mit derselben Id sie nicht erbt. Eine defekte Bindungsdatei ohne lesbares `gui`-Feld bleibt dagegen liegen: Sie wird gemeldet, nicht überschrieben, hält weder andere Bindungen noch andere GUIs auf und bleibt auch nach einem erneuten Laden defekt. Solange verweigert `bind` für dieses Material eine neue Bindung; erst wenn ein Admin die Datei entfernt und der Server neu lädt, lässt sich das Material wieder binden.

### Menütasten

Der Betreiber legt fest, welche Menüs eine Taste öffnen darf. Eine Taste vergibt kein Recht. `gui` öffnet die freigegebene GUI wie `/mygui open` für einen selbst, `editor` den Editor wie `/mygui edit`, `look` die Design-Liste wie `/mygui look`. Eine Taste öffnet niemanden sonst, führt keinen Befehl aus und öffnet keine alte Version. Eine nicht freigegebene GUI bekommt keine Taste. Eine GUI hat höchstens eine Taste, Editor und Designs je einmal. Eine neue GUI und ein Plugin-Update legen keine Taste an.

Für ein Menü auf einem Server gilt: hat der Spieler „aus“ gespeichert, passiert nichts; hat er eine Taste gespeichert, gilt die; sonst die des Betreibers. „Servertaste nutzen“ löscht die persönliche Zeile. Der Client schreibt nur, wenn der Spieler etwas ändert. Sieht er nur die Servertaste, ist das kein Speichern. Nimmt der Betreiber ein Menü weg, bietet der Client es nicht mehr an, die Zeile bleibt aber liegen und gilt wieder, wenn dasselbe Menü zurückkommt. Die Datei behält höchstens 64 Zeilen und wirft zuerst Zeilen für Menüs weg, die nicht mehr veröffentlicht sind.

`plugins/MyGUI/server.json` (Schema 1, Feld `id`) ist eine zufällige UUID, die der Client als Dateiname nutzt, kein Geheimnis. Fehlt die Datei, legt der Server sie an. Eine defekte Datei wird gemeldet und bleibt liegen, Menütasten bleiben aus, bis sie wieder gültig ist. `server-name` in `config.yml` (höchstens 48 Zeichen) ist nur der angezeigte Name. Leer heißt im Client „Dieser Server“.

Die Servertaste liegt je Menü in `keys/gui/<guiId>.json` oder `keys/builtin/editor.json` und `keys/builtin/look.json` (Schema 1, `key` wie `key.keyboard.r`, `modifiers` aus `shift`, `ctrl`, `alt`). Eine GUI namens `editor` liegt unter `keys/gui/`, nicht unter `builtin`; eine GUI namens `editor`, `look` oder `clear` bekommt ihre Taste über den Tasten-Bildschirm, weil `/mygui key` diese Wörter selbst nutzt. Linksklick und Rechtsklick sind keine Tasten, das Scrollrad auch nicht. Funktionstasten gehen bis F24: einen Namen, den Minecraft 26.3 nicht kennt, kann der Client nicht abfragen, ohne dass `InputConstants.getKey` wirft. Der Client fängt das zusätzlich ab. Dieselbe Taste mit denselben Modifikatoren an zwei Menüs lehnt der Server ab. Eine defekte Datei wird gemeldet, bleibt liegen und verdeckt die anderen nicht. Löschen der GUI löscht `keys/gui/<id>.json`. Speichern, Freigeben und eine neue Version fassen die Taste nicht an.

Persönliche Tasten liegen beim Client in `.minecraft/config/mygui-keys/<serverId>.json`. `key: null` heißt aus, eine fehlende Zeile heißt Servertaste. Ist die Datei voll (64 Zeilen für veröffentlichte und eigene Menüs), lehnt der Bildschirm eine neue Zeile mit einem Hinweis ab, statt beim Kürzen still eine andere zu verlieren; beim Kürzen bleiben veröffentlichte Menüs vor eigenen. `force` merkt sich, dass der Spieler eine Servertaste behält, die mit einer geschützten Vanilla-Taste kollidiert. Ohne `force` löst so eine Taste nicht aus. Die geschützten Tasten liest der Client aus den aktuellen Optionen, nicht aus den Standardtasten. `seen` listet die Menüs, für die der Hinweis „G schließt“ schon kam, höchstens 128, die ältesten fallen zuerst weg.

Ohne offenen Bildschirm löst jede Menütaste aus, über einer Spieler-GUI auch: die eigene Taste schließt sie, eine andere ersetzt sie. Im Editor, in seiner GUI-Liste und in den Designs zählt nur die eigene Taste, und erst nach allen Kürzeln dieses Bildschirms: G auf der Arbeitsfläche bleibt das Raster. Sie schließt den Bildschirm auf dem normalen Weg, der Editor fragt also vor ungespeicherten Änderungen, und die Designs kehren zur offenen GUI dahinter zurück. Das prüft der Bildschirm in `keyPressed`, darum schließt dort eine Maustaste nicht. Vorschauen aus Editor und Verlauf reagieren auf keine Menütaste, sie gehen mit Esc zurück. Der Client nennt Tasten so, wie die Tastaturbelegung sie zeigt (`getDisplayName`), wie die Steuerung von Minecraft: auf einer deutschen Tastatur heißt `key.keyboard.z` „Y“. Der Server kennt die Belegung nicht und nennt im Chat die US-Namen. Der Hinweis beim Join nennt die Taste, die wirklich auslöst, und lässt eine kollidierende weg. Löst keine aus, sagt er das und verweist auf `/mygui keys`. Die Taste des Steuerungs-Eintrags `key.mygui.menu_keys` zählt wie eine geschützte Vanilla-Taste. `/mygui keys` ohne Mod nennt nur Menüs, die der Spieler öffnen darf, die Konsole sieht alle. Wird eine GUI gelöscht, bekommen alle Spieler sofort ein neues `keys.sync`.

Beim Aufzeichnen einer persönlichen Taste wartet der Bildschirm auf die Haupttaste: Umschalt, Strg und Alt allein zählen nicht. Eine Taste, die eine geschützte Vanilla-Steuerung oder schon ein anderes Menü nutzt, lehnt er mit einem Hinweis ab und wartet weiter. Wählt der Spieler wieder die Servertaste, fällt seine Zeile weg, und das Menü folgt späteren Änderungen des Betreibers. Auf der Betreiber-Seite zeigt der Bildschirm „Gespeichert“ erst, wenn das nächste `keys.sync` die Taste enthält. Lehnt der Server ab, kommt nur dessen Fehlermeldung.

Öffnet eine Menütaste eine GUI zum ersten Mal auf diesem Server, steht unten links vier Sekunden lang „G schließt“, ohne Animation, danach nie wieder für diese GUI. Als „durch die Taste geöffnet“ gilt ein `gui.open` dieser GUI bis fünf Sekunden nach dem `keys.activate`.

**Eigene Menüs (Option):** Steht in `config.yml` `keys.allow-player-binds: true`, kann ein Spieler im Tasten-Bildschirm über „Menü hinzufügen“ einer freigegebenen GUI ohne Servertaste eine eigene Taste geben. Die Auswahl kommt aus `addable` und nennt nur GUIs, die er öffnen darf, wie die Tab-Vervollständigung von `/mygui open`. Die Zeile liegt wie jede persönliche Taste nur beim Client, ohne Servertaste. `keys.activate` nimmt dann auch so eine GUI an und öffnet sie über denselben Weg wie `/mygui open` für sich selbst, mit derselben Öffnen-Regel. Editor und Designs gehen nur mit einer Servertaste. Nimmt der Betreiber einer GUI die Servertaste, wird eine persönliche Taste dafür mit der Option zum eigenen Menü und gilt weiter. Standard ist aus, weil der Betreiber die Menüliste bestimmt. Schaltet er die Option wieder aus, lösen eigene Tasten nicht mehr aus, die Zeilen bleiben aber in der Datei, bis sie wegen der Obergrenze von 64 zuerst wegfallen. Ein neues Recht gibt es nicht.

`/mygui key` setzt und löscht die Servertaste (`mygui.manage`, die Konsole darf es). `/mygui keys` öffnet mit Mod den Bildschirm und schreibt ohne Mod die Servertasten und den Hinweis, dass der Mod nötig ist. Die persönliche Taste kennt der Server nicht. In den Steuerungen gibt es einen ungebundenen Eintrag `key.mygui.menu_keys`, der auf jedem Server nur diesen Bildschirm öffnet. Die Pausenansicht von 26.3 baut ihre Knöpfe in einem privaten Raster, darum gibt es dort keinen weiteren Knopf.

Bei einem `open_gui`-Knopf trägt die Spieleransicht die Ziel-Id, wenn der Spieler das Ziel öffnen darf und die Permission am Knopf hat; die GUI-Datei ändert sich nicht. Ein gesperrter Knopf verrät nicht, wohin er führt. Der Client hängt die wirksame Taste an den Tooltip („Auch G“), außer die Taste ist aus oder kollidiert.

Zurückgestellt und nicht umgesetzt bleiben: NPC-Auslöser, Block-Auslöser, eine Inventar-Ansicht für Spieler ohne Mod, der Fabric-Server-Adapter, eingebettete Web-Ansichten und der MCP-Server. Editor-Kürzel umbelegen und eine vom Plugin vorgeschlagene Taste sind bewusst nicht gebaut: Die Kürzel sind die üblichen und folgen schon der Tastaturbelegung, und der Vorschlag spart dem Betreiber nur einen Tastendruck, kostet aber dauerhaft Plugin-API. Beides kommt, wenn jemand danach fragt.

---

## 4. Sicherheitskonzept

| Schutz | Umsetzung |
|---|---|
| Rechte | Jede Editor-Anfrage prüft das passende Recht erneut: `mygui.creator` für Entwurf und Befehle, `mygui.command.console` für Konsolen-Freitext, `mygui.manage` für die Öffnen-Regel und das Löschen, `mygui.versions` für den Verlauf. `mygui.admin` darf jede GUI öffnen. Die Flags im Client steuern nur die Anzeige. |
| Befehle | Der Client sendet beim Klick `gui`, `element` und die Werte der Felder, die der Knopf liest. Der Server nimmt die Aktion aus der **freigegebenen** Kopie. Freitext wird beim Speichern geprüft (nur neue oder geänderte Tupel) und beim Klick noch einmal für den Klicker. Platzhalter sind `%player%` und `{input.<id>}`. Eingaben prüft `InputRules` bei jedem Klick gegen die gespeicherte GUI, und der Server setzt nur den neu geschriebenen Wert ein. Freitext erreicht nie einen Befehl. Das Tupel enthält die Regeln gelesener Felder, ein geweitetes Feld wird also neu geprüft. Konsolen-Freitext ohne Permission läuft nie. |
| Plugins | `{param.…}` und `{ext:…}` lehnt das Speichern in Befehlen ab, und der Klick prüft das bei von Hand geänderten Dateien erneut. Parameter setzt nur der Server. `call` verlangt vom Klicker `ActionInfo.permission` und die `permission` des Knopfs aus der Datei, soweit gesetzt; eine leere `ActionInfo.permission` zählt als kein Recht. Beim Speichern braucht der Creator dieses Recht oder, wenn die Aktion keines nennt, `mygui.command.console`, nicht die `permission` des Knopfs. `editPolicy` kommt immer aus der Plugin-Datei. Freitext erreicht einen Handler nur nach `InputRules`, das Plugin behandelt ihn als ungeprüfte Daten und prüft seine Objekte selbst. Fehler eines Plugins erreichen weder Paketablauf noch andere Spieler. |
| Offene GUI | Ein Klick zählt nur, wenn der Server diese GUI dem Spieler gerade geöffnet hat. |
| Validierung | `GuiValidator` prüft beim Speichern: IDs `[a-z0-9_-]{1,32}`, ≤ 256 Elemente, Texte ≤ 256 Zeichen, Rechtecke innerhalb der GUI, Größe ≤ 512 × 320, bekannte Typen, Farben im Format, Aktionsziel existiert. |
| Pakete | Größe ≤ 32 KiB vom Client, entpackt ≤ 1 MiB (gegen Zip-Bomben), JSON-Tiefe begrenzt, unbekannte Typen werden ignoriert. Der Server sendet kein Paket über den Client-Limits (≤ 1 MiB auf dem Draht und entpackt): Ein zu großes `gui.open` (etwa viele lange Platzhalter-Werte) lehnt er ab, die Sitzung bleibt ohne diese GUI offen und der Spieler bekommt stattdessen ein Fehlerpaket. |
| Chunks | Höchstens 2 offene Uploads pro Spieler, ≤ 64 Teile, Timeout 30 s, SHA-256 am Ende. |
| PNG | Der Server decodiert, prüft 16–256 px, quadratisch, Zweierpotenz, ≤ 256 KiB, und kodiert neu. Die Original-Bytes werden nie gespeichert. |
| Pfade | Dateinamen werden nur aus validierten IDs bzw. Hex-Hashes gebildet. |
| Missbrauch | Rate-Limit pro Spieler (Token-Bucket: 20 Pakete/s, Burst 40). Wer es überschreitet, dessen Pakete werden verworfen und protokolliert. Dieselbe Textur schickt der Server einem Spieler höchstens einmal in 30 Sekunden (`Limits.TEXTURE_RESEND_MS`), damit `texture.request` nicht als Verstärker taugt. Aus demselben Grund bekommt ein Spieler die Liste `addable` für eigene Menütasten höchstens alle drei Sekunden (`Limits.ADDABLE_RESEND_MS`). |

---

## 5. Begründung: gemeinsamer Kern statt Architectury/Multiloader

| Option | Bewertung |
|---|---|
| **Architectury** | Abstrahiert Fabric/NeoForge auf der Mod-Seite. Hier gibt es nur einen Mod-Loader (Fabric). Paper deckt Architectury gar nicht ab. Das brächte eine zusätzliche Laufzeit-Abhängigkeit ohne Nutzen. |
| **Multiloader-Template** | Gut für Fabric+NeoForge aus einem Quellbaum. Paper ist auch hier nicht vorgesehen, und die Struktur passt nicht zu einem Plugin. |
| **Gemeinsamer Kern (gewählt)** | Plattformunabhängiges Java ohne MC-Abhängigkeit. Testbar mit JUnit. Paper ist ein dünner Adapter, ein späterer Fabric-Server-Adapter wäre es ebenso. Client und Server teilen sich Modell und Protokoll, damit kann es keine Abweichung im Format geben. Neue Minecraft-Versionen betreffen nur die Adapter, nicht den Kern. |

---

## 6. Risiken

| Risiko | Gegenmaßnahme |
|---|---|
| API-Änderungen in neuen Minecraft-Versionen (Render-Pipeline, Screens, Eingabe, Payload-Registrierung, Texturen) – 26.x hat schon viel umbenannt | Alles Versionsabhängige liegt in `client-mc26` (Screens, Renderer, Netzwerk) und im Paper-Adapter. Bei jedem neuen Release dort anpassen oder ein Nachbarmodul ergänzen. Signaturen mit `javap` prüfen. |
| Ein späterer Fabric-Server-Adapter weicht von Paper ab (Befehle als Konsole, Permissions, Payload-API) | `PlatformBridge`-Interface in `server-core`. Plattformspezifisches bleibt im Adapter. |
| Rendering: MC-Schrift hat nur eine Größe, die GUI-Skalierung ist ganzzahlig | Textgrößen nur 1×/2×. Koordinaten in GUI-Pixeln. Vorschau in mehreren Skalierungen im Editor. |
| Performance | GUI-Definitionen werden einmal geparst, Texturen einmal hochgeladen. Kein Neuaufbau pro Frame. |
| Dateigrößen | Texturen ≤ 256 px und ≤ 256 KiB, gzip ab 8 KiB, Cache nach Hash, Aufräumregel. |
| Spieler ohne Mod | Klare Chat-Meldung. Eine Inventar-basierte Fallback-Ansicht ist als spätere Option offen. |
| Button-Befehle und Plugin-Hooks | `Player.performCommand` löst nach Bukkit-Vertrag kein `PlayerCommandPreprocessEvent` aus. Plugins, die sich dort einklinken (Sperren, Kosten), sehen den Klick nicht. Das ist am laufenden Paper-Build nicht noch einmal geprüft. |

---

## 7. Fahrplan

**Phase 1 – Core + Paper + Client 26.3 (umgesetzt)**

| Meilenstein | Inhalt |
|---|---|
| M0 | Dieses Dokument |
| M1 | Gradle-Gerüst, alle Module bauen, lang-Dateien, `checkLang` |
| M2 | `common`: Modell, Codec, Validator, Protokoll, JUnit-Tests |
| M3 | `server-core` + `server-paper`: Handshake, Storage, `/mygui`-Befehle, Whitelist, Permissions |
| M4 | `client-mc26`: Netzwerk, Handshake, GUI-Renderer, Textur-Cache |
| M5 | Editor: Arbeitsfläche, Palette, Ebenen, Eigenschaften, Undo/Redo, Speichern |
| M6 | Bild-Konverter (Java-Port), Chunk-Upload, Server-Prüfung |
| M7 | Spieleranpassungen, UX-Feinschliff, Barrierefreiheits- und Worst-Case-Prüfung |

**Phase 2 – Neue Minecraft-Versionen (Hauptziel):**
- Client und Paper-Plugin mit jedem neuen Minecraft-Release mitziehen.
- Den Editor anhand echter Nutzung weiter verbessern.

**Zurückgestellt – Fabric-Server-Adapter:**
- `server-fabric` mit derselben `server-core`-Logik. Niedrige Priorität, aber jederzeit möglich.
- Die Aufgabenbeschreibung liegt in [Future_Plans/PROMPT_FABRIC_SERVER.md](Future_Plans/PROMPT_FABRIC_SERVER.md).

**Gestrichen:** Unterstützung älterer Versionen (1.21.x).

---

## 8. UX- und Design-Grundsätze

- **Layout:**
  - Oben eine Werkzeugleiste.
  - Links die Palette und darunter die Ebenen.
  - In der Mitte die Arbeitsfläche mit Raster.
  - Rechts die Eigenschaften in Gruppen: Layout · Aussehen · Text · Aktion · Spieler.
- **Direkt bearbeiten:**
  - Elemente aus der Palette ziehen.
  - Verschieben per Maus und Größe über Ziehpunkte ändern.
  - Einrasten am Raster (Alt hält das Einrasten an).
- **Shortcuts:** Strg+Z/Y, Entf, Strg+D, Strg+C/V, Strg+Alt+C/V (Stil), Pfeiltasten (Umschalt = 10 px), Tab, Strg+S, Strg+K (Befehlspalette), F1 (Hilfe), Strg+0/1/2 (Zoom), Leertaste oder Mittelklick (Ansicht schieben), Esc (Auswahl aufheben).
- **Sperren/Ausblenden:** gilt nur für die Sitzung im Editor und wird nicht gespeichert.
- **JSON-Import/-Export:** Export nach `mygui-exports/`, Import per Drag & Drop. Beim Speichern eines Imports muss jeder Konsolenbefehl bestätigt werden; der Server prüft alles erneut.
- **Leerer Zustand:** Drei Vorlagen (Menü, Shop, Info) und „Leere GUI“.
- **Vorschau:** „Als Spieler ansehen“ zeigt die GUI genau so, wie der Spieler sie sieht.
- **Fehler:** Fehler werden direkt am Element markiert und im Eigenschaften-Bereich erklärt.
- **Bewegung:**
  - Keine Animation bei Tastatur-Aktionen und Auswahl.
  - Hover ohne Verzögerung, kurze Rückmeldung beim Klicken.
  - Toasts gleiten 150 ms mit ease-out ein.
  - Option „Bewegung reduzieren“.
- **Texte:**
  - Deutsch in Du-Form.
  - Buttons beginnen mit einem Verb.
  - Fehlermeldungen nennen, was passiert ist und was zu tun ist.
  - Bestätigungen nennen die Aktion („Element löschen“ / „Behalten“).
- **i18n-Schlüssel:** `mygui.<bereich>.<element>[.<zustand>]`.

---

## 9. Offene Fragen

1. **Mod-ID und Package:** Festgelegt sind `mygui` und `io.zfzfg.mygui`, passend zu den bestehenden Mods. Bitte bestätigen.
2. **LuckPerms:** Vorerst nur Bukkit-Permissions. LuckPerms funktioniert darüber automatisch. Eine direkte API-Anbindung ist nicht nötig.
3. **Öffnen der GUI:** Über `/mygui open <gui> [spieler]` und über einen gebundenen Gegenstand in der Haupthand. Zurückgestellt und nicht umgesetzt bleiben NPC-Auslöser, Block-Auslöser, eine Inventar-Ansicht für Spieler ohne Mod, der Fabric-Server-Adapter, eingebettete Web-Ansichten und der MCP-Server.
4. **Fallback ohne Mod:** Weiter nur die Chat-Meldung. Eine Inventar-Ansicht für Spieler ohne Mod ist zurückgestellt und nicht umgesetzt.
5. **Unterstützte Versionen:** Gebaut und getestet wird gegen die aktuelle Version (26.3). Ältere 26.x-Versionen werden nicht gezielt unterstützt.
