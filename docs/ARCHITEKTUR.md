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

1. **Join:** Der Client sendet `hello`. Der Server antwortet mit `welcome` (Protokoll, Serverart, Creator-Recht, Limits). Kommt nach 5 Sekunden kein `hello`, gilt der Spieler als „ohne Mod“ und erhält beim Öffnen einer GUI eine Chat-Meldung in seiner Sprache.
2. **GUI öffnen:** Der Server sendet `gui.open` mit der Spielersicht (`PlayerView`) und den Spielerwerten. Befehlstext, Vorlagenname und Permission-Node stehen darin nicht. Der Client fragt fehlende Texturen per `texture.request` an. Der Server antwortet mit `texture.chunk`-Paketen. Der Client speichert sie nach SHA-256 im Cache. Geöffnet wird immer die freigegebene Version.
3. **Klick:** Der Client sendet `gui.click{gui, element}`. Der Server sucht die Aktion in seiner freigegebenen Kopie, prüft Öffnen-Regel, Abstand, Rechte und führt den gespeicherten Befehl aus.
4. **Editor:** `welcome` meldet `creator`, `manage`, `console` und `versions`. Der Client lädt per `editor.list`/`editor.load`, speichert per `editor.commit` (in Chunks). Speichern legt eine neue Version an und ändert für Spieler nichts. Erst Freigeben schreibt `guis/<id>.json`. Der Server prüft jede Anfrage erneut gegen das passende Recht.

### Protokoll

Ein Kanal: `mygui:main`. Jedes Paket ist ein Umschlag:

| Byte | Inhalt |
|---|---|
| 0 | Flags (Bit 0 = gzip) |
| 1… | UTF-8-JSON (ggf. gzip-komprimiert) |

```json
{ "p": 4, "t": "gui.open", "id": "a1b2", "body": { … } }
```

`p` = Protokollversion, `t` = Nachrichtentyp, `id` = Anfrage-ID für Antworten.

**Beispiel `gui.open`:**
```json
{
  "p": 4, "t": "gui.open", "id": "s-17",
  "body": {
    "gui": { "schema": 6, "id": "shop", "title": "Shop", "size": {"w": 220, "h": 140}, "elements": [ … ] },
    "player": { "btn_buy": { "style.color": "#FF3A7BD5" } }
  }
}
```

**Grenzen:** Pakete vom Client zum Server dürfen höchstens 32 KiB groß sein. Größere Daten (GUI-Speicherung, Textur-Upload) gehen in Chunks:

```json
{ "p": 4, "t": "editor.chunk", "id": "c-3",
  "body": { "upload": "u9", "seq": 0, "total": 3, "data": "<base64, ≤ 24 KiB>" } }
```

Das letzte Paket `editor.commit{upload, kind, sha256, message, release, baseVersion, force}` schließt den Upload ab. Der Server setzt die Teile zusammen, prüft den Hash und verarbeitet erst danach.

**Nachrichtentypen (Protokoll 4):**

| Richtung | Typ | Zweck |
|---|---|---|
| C→S | `hello` | Protokoll, Mod-Version, MC-Version, Sprache |
| S→C | `welcome` | Protokoll, `serverType`, `creator`, `manage`, `console`, `versions`, Limits, `papiEnabled`, `allowedPapi`, `dataSources` |
| S→C | `error` / `toast` | Übersetzungsschlüssel + Argumente |
| S→C | `gui.open` / `gui.close` | Spielersicht anzeigen / schließen. `preview` markiert eine alte Version |
| S→C | `gui.update` | Live-Aktualisierung geänderter Textwerte oder Listen-Elemente bei offener GUI |
| C→S | `gui.click` | Element angeklickt |
| C→S | `gui.view` | Alte Version nur ansehen, führt nichts aus |
| C→S | `gui.custom` | Spieleranpassung setzen |
| C→S | `texture.request` | fehlende Hashes |
| S→C | `texture.chunk` | Texturdaten |
| C→S | `editor.list` / `editor.load` / `editor.delete` | Editor-Verwaltung. `load` kann eine Version nennen |
| S→C | `editor.list.result` / `editor.load.result` / `editor.saved` | Antworten, inklusive Rechte-Flags und Versionsstand |
| C→S | `editor.chunk` / `editor.commit` | Upload von GUI-JSON oder PNG |
| C→S | `editor.access` | Öffnen-Regel ändern (`mygui.manage`) |
| C→S | `editor.versions` / `editor.release` / `editor.version.delete` | Verlauf, Freigeben, Löschen |
| C→S | `editor.suggest` / `editor.test` | Befehlsvorschläge und ein echter Testlauf |

### Editor-Einstellungen (nur Client)

`EditorSettings` und `ThemePalette` (client-common) beschreiben persönliche Einstellungen, gespeichert in `.minecraft/config/mygui-editor.json`. `EditorLook` (client-mc26) setzt beim Öffnen eines Editor-Screens die `Theme`-Tokens und die ganzzahlige GUI-Skalierung des Fensters und nimmt beides beim Verlassen zurück, damit Spieleransicht und Vorschau unverändert bleiben. Mod Menu ist optional (Entrypoint `modmenu`, nicht in der Jar). Protokoll und Server sind nicht betroffen.

### Texturverteilung ohne Resource Pack

Texturen werden über das Protokoll übertragen und im Client unter `.minecraft/mygui-cache/<sha256>.png` gespeichert.

**Begründung:**
- Admins sollen Bilder im Spiel ändern und sofort sehen können, ohne ein Pack neu zu bauen, hochzuladen und alle Spieler neu laden zu lassen.
- Der Cache nach Hash überträgt jede Textur pro Spieler nur einmal, auch über mehrere Server hinweg.
- Das Server-Resource-Pack bleibt frei für andere Zwecke.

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
├─ common/          ohne MC · Gson (compileOnly, kommt von MC/Paper)
├─ server-core/     ohne MC · hängt an common
├─ server-paper/    paper-api (compileOnly) · bündelt common + server-core
├─ client-common/   ohne MC · hängt an common
├─ client-mc26/     Fabric Loom · bündelt common + client-common
└─ docs/
```

- **Java 25 in allen Modulen.**
- **Neue Minecraft-Versionen:** Versionsabhängiger Code liegt nur in `client-mc26` und im Paper-Adapter. Bricht ein neues Release die API, wird dort angepasst oder ein Nachbarmodul ergänzt (z. B. `client-mc27`). Die Kernmodule bleiben unverändert.
- **Gradle 9.8.2, Groovy-DSL**, wie bei den bestehenden Mods.
- **Kein Shadow/Relocation nötig:** Eigener Code liegt unter `io.zfzfg.mygui.*`. Gson stellen Minecraft und Paper bereits bereit. Die Ausgabe von `common`/`server-core`/`client-common` wird direkt in die Jars kopiert.
- **Minecraft 26.x ist nicht obfuskiert.** Deshalb braucht es keine Mappings und Loom arbeitet mit Mojang-Namen.
- **`checkLang`:** Ein Gradle-Task vergleicht die Schlüssel von `en_us.json` und `de_de.json` (Client) und `messages_en.properties`/`messages_de.properties` (Paper). Unterschiede lassen den Build fehlschlagen.
- Fertige Jars werden nach dem Build in den Projektordner kopiert.

---

## 3. Datenmodell

### GUI-Definition (Schema 6)

```json
{
  "schema": 6,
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

- **Elementtypen:** `panel`, `label`, `button`, `image`, `toggle`, `slider`, `text_input`, `item`, `scroll`.
- **Schema 6:** Fehlt `background.color` oder `background.border`, heißt das jetzt "keine Farbe" bzw. unter einem Design "Farbe der Palette". Vorher setzte das Laden still die Standardfarbe ein und überdeckte so jedes Design. Die Migration trägt bei GUIs ohne Design die Standardfarbe ein und entfernt sie bei GUIs mit Design.
- **Schema 5 ergänzt optional:** `background.skin` und `style.skin` (Pixel-Designs: `vanilla`, `deepslate`, `stone`, `oak`, `parchment`, `nether`, `end`, `prismarine`; bei Elementen zusätzlich `flat`). Ohne Design bleibt das alte flache Aussehen, ein Element ohne eigenes Design folgt der GUI. Eigene Farben überschreiben die Palette, die Kanten werden daraus abgeleitet. Die Paletten liegen im Client (`Skin`), der Server prüft nur die IDs (`Skins`).
- **Schema 4 ergänzt:**
  - `gui.refresh`: Intervall in Sekunden (1–3600, 0 oder `null` = aus) für Live-Aktualisierungen per `gui.update`. Sendet bei offener GUI nur geänderte Texte, Tooltips und Sperrzustände, dazu Titel oder die Elementliste, wenn sich etwas davon ändert.
  - `list` auf `scroll`: Dynamische Listen-Konfiguration (`source`, `limit`, `rowHeight`). Kinder des Scroll-Bereichs definieren die Zeilenvorlage und werden vom Server vervielfacht. Der Editor legt beim ersten Wählen einer Quelle eine Startzeile an, setzt auf eine Liste gezogene Elemente in die Zeile und zeigt Wiederholungen blass an. `online_players` liefert `{row.value}` als Ping.
  - Platzhalter `{…}` in Texten und Tooltips: Eingebaute Werte (`{online}`, `{max_players}`, `{player}`, `{world}`, `{tps}`, `{ping}`, `{stat:<name>}`), Zeilenwerte in Listen (`{row.rank}`, `{row.name}`, `{row.value}`, `{row.ping}`) sowie PlaceholderAPI (`{papi:<identifier_param>}`, standardmäßig alle erlaubt, optional einschränkbar über `config.yml`). Bewusste Entscheidung des Betreibers: Mit der Standardfreigabe darf jeder Creator jeden Platzhalter nutzen, auch Varianten mit Spielerparameter (z. B. fremde Kontostände) und Erweiterungen, die Code auswerten. Wer das nicht will, setzt `papi.allow`. Unbekannte Schlüssel und `{stat:…}` mit nicht unterstütztem Namen werden beim Speichern gemeldet, bleiben aber als Text erhalten.
  - Zeilenklicks: Bei Klick auf einen Button in einer generierten Liste schickt der Client nur die Element-ID (`<id>~<zeile>`, das `~` kommt in gespeicherten IDs nicht vor). Der Server liest den Wert aus der Liste, die zur gesendeten Ansicht gehört, und prüft Spielernamen streng gegen `^[a-zA-Z0-9_]{1,16}$`. Fehlt die Zeile oder ein Wert, läuft nichts. Die Vorlage selbst ist nicht klickbar, und in Befehlen dürfen nur `{row.name}` und `{row.rank}` stehen.
- **Schema 3 ergänzt optional:** `style.color2` und `background.color2` (vertikaler Verlauf), `style.fit` (`stretch`, `contain`, `cover`), `item` (Item-ID ohne Daten), `tooltip`, `hoverSound` und `clickSound` (Vanilla-Ton-IDs, nur beim Client), `group` (nur Editor, `PlayerView` entfernt es).
- **Farben** werden als `#AARRGGBB` gespeichert.
- **Koordinaten** sind GUI-Pixel relativ zur linken oberen Ecke der GUI. Die GUI wird auf dem Bildschirm zentriert.
- **Scroll-Bereich:** Element vom Typ `scroll`. Kinder verweisen über `parent` darauf und bleiben flach in der Liste. Ihr `rect` nutzt GUI-Koordinaten und darf bis y = 1024 reichen. Der Editor zeigt sie an Ort und Stelle (auch unter der GUI), die Spieler-Ansicht beschneidet und verschiebt sie.
- **Einblend-Effekt:** `anim` mit `preset` (`fade`, `slide_up`, `slide_down`, `slide_left`, `slide_right`, `scale`), `duration` und `delay` bis 2000 ms. Läuft nur beim Client, dort abschaltbar. Items haben keine Deckkraft und erscheinen deshalb nach der halben Einblendung.
- **Aktionen:** `open_gui` (ref = GUI-ID), `close`, `open_url` (`url`, nur http/https; der Server schickt `gui.open_url` erst nach dem Klick, der Client fragt immer nach), `run_player`/`run_console`. Bei `run_*` steht entweder `command` (Freitext) oder `ref` (Vorlage). Zu `command` kann `more` bis zu 7 weitere Befehle mit demselben Modus ergänzen: Der Server prüft vor dem Start alle Rechte und stoppt beim ersten Fehler. Dazu optional `permission`, `closeAfter`, `cooldown`, `confirm`, `feedback`, `whenDenied`.
- **Versionierung:** `schema` wird beim Laden geprüft. Ältere Schemata laufen durch `SchemaMigrator`, neuere werden abgelehnt. Ältere Schemata bleiben gültig: die Schritte setzen meist nur die Nummer.
- **Spieler sehen keine Befehle.** `gui.open` geht durch `PlayerView` und enthält bei jeder Aktion nur `type` und `confirm`. Kann ein Knopf nicht laufen, nennt die Fehlermeldung den Befehl oder die Vorlage nur Spielern mit `mygui.creator`, alle anderen bekommen `mygui.error.button_broken`.

### Befehls-Vorlagen (`plugins/MyGUI/actions.yml`)

```yaml
shop_buy:
  command: "eco take %player% 100"
  as: console          # console | player
  permission: mygui.public            # bei Konsole empfohlen; ohne Permission gibt es eine Warnung
  description: "100 Coins abziehen"   # nur Anzeige, nie der Befehlstext
```

Vorlagen sind optional. Ein Creator mit `mygui.creator` kann den Befehl auch direkt am Button eintragen. Bei einer Vorlage entscheidet `as` in dieser Datei, nicht der Button. Konsolen-Freitext braucht zusätzlich `mygui.command.console` und immer eine Permission (`mygui.public` heißt: jeder mit GUI-Zugriff).

### Versionen und Zugriff

`guis/<id>.json` ist die freigegebene Fassung. `guis/<id>.meta.json` enthält nur, wer öffnen darf (`all`, `permission`, `admin`). Der Verlauf liegt in `versions/<id>/`. Speichern erzeugt eine neue Version und ändert die freigegebene Datei nicht. `/mygui open` und `open_gui` öffnen immer die freigegebene Version. Alte Versionen sind reine Ansicht (`gui.view`, Recht `mygui.versions`).

Fällt ein Schritt beim Speichern aus, geht der Index im Speicher auf den Stand der Platte zurück. Versionsdateien werden erst gelöscht, wenn der neue Index geschrieben ist. Fehlt `index.json` oder ist sie defekt, wird sie beim Start aus den Versionsdateien neu aufgebaut: Nachrichten und Autoren fehlen dann, jede Fassung und jede Nummer bleibt. Die defekte Datei bleibt als `index.broken.<n>.json` liegen. Ein Schema-Schritt erzeugt keine neue Version. Wie das geprüft wird, steht in [TESTING.md](TESTING.md).

### Spieleranpassungen (`plugins/MyGUI/players/<uuid>.json`)

```json
{ "shop": { "btn_buy": { "style.color": "#FF3A7BD5" } } }
```

Die Werte werden **serverseitig** gespeichert, damit Admins sie einsehen und zurücksetzen können und sie auf jedem Gerät gelten. Gespeichert wird nur, was das Element in `playerEditable` freigibt.

---

## 4. Sicherheitskonzept

| Schutz | Umsetzung |
|---|---|
| Rechte | Jede Editor-Anfrage prüft das passende Recht erneut: `mygui.creator` für Entwurf und Befehle, `mygui.command.console` für Konsolen-Freitext, `mygui.manage` für die Öffnen-Regel und das Löschen, `mygui.versions` für den Verlauf. `mygui.admin` darf jede GUI öffnen. Die Flags im Client steuern nur die Anzeige. |
| Befehle | Der Client sendet beim Klick nur `gui` + `element`. Der Server nimmt die Aktion aus der **freigegebenen** Kopie. Freitext wird beim Speichern geprüft (nur neue oder geänderte Tupel) und beim Klick noch einmal für den Klicker. `%player%` ist der einzige Platzhalter. Konsolen-Freitext ohne Permission läuft nie. |
| Offene GUI | Ein Klick zählt nur, wenn der Server diese GUI dem Spieler gerade geöffnet hat. |
| Validierung | `GuiValidator` prüft beim Speichern: IDs `[a-z0-9_-]{1,32}`, ≤ 256 Elemente, Texte ≤ 256 Zeichen, Rechtecke innerhalb der GUI, Größe ≤ 512 × 320, bekannte Typen, Farben im Format, Aktionsziel existiert. |
| Pakete | Größe ≤ 32 KiB vom Client, entpackt ≤ 1 MiB (gegen Zip-Bomben), JSON-Tiefe begrenzt, unbekannte Typen werden ignoriert. |
| Chunks | Höchstens 2 offene Uploads pro Spieler, ≤ 64 Teile, Timeout 30 s, SHA-256 am Ende. |
| PNG | Der Server decodiert, prüft 16–256 px, quadratisch, Zweierpotenz, ≤ 256 KiB, und kodiert neu. Die Original-Bytes werden nie gespeichert. |
| Pfade | Dateinamen werden nur aus validierten IDs bzw. Hex-Hashes gebildet. |
| Missbrauch | Rate-Limit pro Spieler (Token-Bucket: 20 Pakete/s, Burst 40). Wer es überschreitet, dessen Pakete werden verworfen und protokolliert. |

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
3. **Öffnen der GUI:** Vorerst über `/mygui open <gui> [spieler]`. NPC-, Item- oder Block-Auslöser kommen später.
4. **Fallback ohne Mod:** Nur eine Chat-Meldung, oder später eine Inventar-Ansicht?
5. **Unterstützte Versionen:** Gebaut und getestet wird gegen die aktuelle Version (26.3). Ältere 26.x-Versionen werden nicht gezielt unterstützt.
