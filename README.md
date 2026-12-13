# MyGUI

GUIs für Minecraft im Spiel gestalten und Spielern anzeigen. Fabric-Client-Mod (MC 26.3) und Paper-Plugin, beide mit Deutsch und Englisch.

Architektur, Protokoll und Fahrplan stehen in [docs/ARCHITEKTUR.md](docs/ARCHITEKTUR.md).

## Bauen

```
./gradlew build
```

Der Build führt alle Tests aus und prüft mit `checkLang`, ob Sprachdateien, Code und Plugin-Ressourcen zusammenpassen. Was die Tests zusichern und was vor einem Release läuft, steht in [docs/TESTING.md](docs/TESTING.md). Die fertigen Jars liegen danach in `dist/`:

| Datei | Wohin |
|---|---|
| `MyGUI-Paper-<version>.jar` | `plugins/` des Paper-/Purpur-Servers |
| `MyGUI-Fabric-mc26-<version>.jar` | `mods/` jedes Spielers (braucht Fabric API) |

## Benutzen

1. Server starten. Beim ersten Start wird `plugins/MyGUI/actions.yml` angelegt. Die Einträge sind optionale Vorlagen. Befehle können auch direkt am Button stehen.
2. Als Spieler mit `mygui.creator` (Standard: OP) `/mygui edit` eingeben. Danach eine Vorlage wählen, die GUI gestalten und speichern. Spieler sehen die GUI erst nach **Speichern und freigeben**.
3. `/mygui open <gui>` öffnet die freigegebene GUI für dich, `/mygui open <gui> <spieler>` für einen anderen Spieler.

| Befehl | Recht |
|---|---|
| `/mygui open <gui>` | Öffnen-Regel der GUI (Standard: `mygui.use.<gui>` oder `mygui.use.*`) |
| `/mygui close` | Kein besonderes Recht. Schließt die eigene GUI |
| `/mygui open <gui> <spieler>`, `close <spieler>`, `reset <spieler> [gui]`, `reload` | `mygui.admin` |
| `/mygui edit [gui]` | `mygui.creator` oder `mygui.manage` (ohne Creator nur die Liste) |
| `/mygui look` | `mygui.customize` (Standard: alle). Nur das Design, nicht der Editor |
| `/mygui alias <gui> [alias]` | `mygui.creator`. Alias für `/mygui open` und die anderen Verwaltungsbefehle |
| `/mygui list [filter] [seite]`, `/mygui info <gui> [spieler]` | `mygui.creator` oder `mygui.manage`. Eine reine Zahl bleibt die Seite (`/mygui list 2`). Sonst filtert der Text Id oder Titel, optional mit Seite (`/mygui list shop 2`) |
| `/mygui bind <gegenstand> <gui>`, `/mygui clear <gegenstand>` | `mygui.manage`. Rechtsklick mit dem Gegenstand in der Haupthand öffnet die freigegebene GUI |
| `/mygui key <gui> <taste>`, `/mygui key editor <taste>`, `/mygui key look <taste>`, `/mygui key clear <gui\|editor\|look>` | `mygui.manage`. Setzt die Servertaste. Eine Taste ist zum Beispiel `r`, `f6`, `mouse4` oder `shift+r` |
| `/mygui keys` | Alle. Mit Mod öffnet sich der Tasten-Bildschirm, ohne Mod stehen die Servertasten im Chat. Dort legt jeder seine eigene Taste fest. Mit `keys.allow-player-binds: true` in `plugins/MyGUI/config.yml` kann er auch einer freigegebenen GUI ohne Servertaste eine Taste geben (Standard: aus) |
| `/mygui access <gui> <all\|admin\|permission <recht>>` | `mygui.manage` |
| `/mygui dev <gui>` (Plugin-GUI aus `plugins/MyGUI/dev/<gui>.json` ausprobieren) | `mygui.manage` |
| `/mygui versions <gui>`, `/mygui view <gui> [version]` | `mygui.versions` |
| `/mygui release <gui> <version>` | `mygui.creator` (Konsole immer) |
| `/mygui versions <gui> delete <version\|old>` | `mygui.creator` oder `mygui.manage` |
| Konsolen-Befehl an einem Button speichern | zusätzlich `mygui.command.console` |
| Design wählen (`/mygui look`), Farben selbst anpassen (Rechtsklick in der GUI) | `mygui.customize` |

`mygui.*` bündelt Creator, Konsole, Verwalten und Admin. Normale Spieler brauchen keinen Eintrag: `mygui.use.*`, `mygui.customize` und `mygui.public` gelten standardmäßig.

### Editor-Kürzel

| Kürzel | Wirkung |
|---|---|
| Strg+K | Befehle suchen |
| Strg+S | Speichern |
| Strg+Z / Y / Umschalt+Z | Rückgängig / wiederholen |
| Strg+C / V | Kopieren / einfügen |
| Strg+Alt+C / V | Stil kopieren / einfügen |
| Strg+D | Duplizieren |
| Entf / Rücktaste | Löschen |
| Pfeile | Bewegen (Umschalt: 10 px) |
| Tab / Umschalt+Tab | Nächstes / vorheriges Element |
| Umschalt/Strg+Klick | Mehrere wählen |
| Strg+A | Alles auswählen |
| Strg+G / Strg+Umschalt+G | Gruppieren / aufheben |
| Strg+0 / 1 / 2 | 100 % / einpassen / Auswahl |
| Mausrad | Zoomen |
| Leertaste+Ziehen | Ansicht schieben (oder Mittelklick) |
| Umschalt+Ecke | Seitenverhältnis halten |
| Alt+Ziehen | Frei platzieren, ohne Einrasten |
| G | Raster ein/aus |
| P | Vorschau |

### Editor-Einstellungen

GUIs können ein Pixel-Design im Minecraft-Stil nutzen. Neben den vertrauten Flächen (Vanilla, Stein, Holz, Nether, Ende) gibt es Stimmungen wie Kirschblüte, Laterne, Gezeiten und Tinte. Es gilt für Hintergrund und alle Elemente, einzelne Elemente können ein eigenes Design bekommen. Neue GUIs starten mit Vanilla, bestehende behalten ihr Aussehen.

Im Editor öffnet Strg+K die Befehlspalette und F1 die Tastenkürzel. Buttons können mehrere Befehle nacheinander ausführen oder einen Link öffnen, den der Spieler bestätigen muss. Dazu kommen Item-Symbole, Scroll-Bereiche, Tooltips, Töne und Einblend-Effekte. GUIs lassen sich als JSON nach `mygui-exports/` exportieren und per Drag & Drop importieren.

Skalierung, Farbschema (Midnight, Deepslate, Nether, Birch, Kontrast), Farbe der Arbeitsfläche, Seitenleisten und Raster stellst du über das Zahnrad in der Editor-Toolbar oder in [Mod Menu](https://github.com/TerraformersMC/ModMenu) ein (optional, Version 21 für MC 26.3). Sie gelten nur für den Editor auf deinem Rechner und liegen in `.minecraft/config/mygui-editor.json`.

Dieselbe Stelle hat ein **GUI-Design**. Es gilt auf jedem Server, solange du für eine GUI dort nichts Eigenes gewählt hast. „Server-Standard“ zeigt, was der Betreiber eingestellt hat. `/mygui look` ändert das Design für dich auf diesem Server, pro GUI. Creator können es auch für alle setzen, für eine Gruppe oder für alle GUIs eines Plugins auf einmal, und jeder GUI einen Alias geben. Spieler ohne Creator-Recht kommen dabei nicht in den Editor.

### Live-Daten, Platzhalter und dynamische Listen

GUIs können dynamische Inhalte und Platzhalter anzeigen (`{...}`-Syntax), die serverseitig für jeden Spieler aufgelöst werden:
- **Eingebaute Platzhalter:** `{online}`, `{max_players}`, `{player}`, `{world}`, `{tps}`, `{ping}` und `{gui.id}` sowie die Statistiken `{stat:deaths}`, `{stat:mob_kills}`, `{stat:player_kills}`, `{stat:play_time}` und `{stat:jump}`. Andere `{stat:…}`-Namen lehnt das Speichern ab. Unbekannte `{…}`-Schlüssel bleiben im Text stehen, damit Tippfehler sichtbar sind.
- **PlaceholderAPI (optional):** Beliebige PAPI-Werte über `{papi:<identifier>}` (z. B. `{papi:vault_eco_balance}`). Standardmäßig sind alle Platzhalter für Creator erlaubt; in `plugins/MyGUI/config.yml` kann über `papi.allow` bei Bedarf eine einschränkende Erlaubnisliste definiert werden. `papi.allow` muss eine YAML-Liste sein: Eine leere Liste, ein fehlender Eintrag oder eine Liste mit `'*'` erlaubt alle Platzhalter. Ein Wert, der keine Liste ist, oder eine nicht leere Liste ohne nutzbaren, nicht leeren String-Eintrag lehnt dagegen alle PlaceholderAPI-Platzhalter ab und schreibt eine Warnung ins Log.
- **Live-Aktualisierung:** Über die GUI-Eigenschaft `refresh` (1–3600 Sekunden) werden offene GUIs automatisch via diff-basiertem `gui.update` aktualisiert, ohne dass Scrollposition, Fokus oder Eingaben verloren gehen.
- **Dynamische Listen:** Scroll-Bereiche unterstützen das Attribut `list` (`source`, `limit`, `rowHeight`). Die enthaltenen Kind-Elemente dienen als Zeilenvorlage und nutzen Platzhalter wie `{row.rank}`, `{row.name}` und `{row.value}`. Wählst du eine Quelle, legt der Editor pro Spalte ein Label an; Tippe `{` in einem Textfeld oder nutze „Platzhalter einfügen“, um Werte aus einer durchsuchbaren Liste zu wählen. Über das Befehlsmenü (Strg+K) gibt es eine Vorschau mit deinen echten Werten und Bausteine: gespeicherte Element-Gruppen für andere GUIs. Eingebaute Quellen umfassen `online_players`, `top_kills`, `top_deaths`, `top_play_time` und `top_jumps`. Weitere Datenquellen können andere Plugins über die Plugin-API registrieren.
- **Sichere Interaktion:** Klickbare Buttons in dynamischen Zeilen (z. B. zur Spieler-Interaktion mit `{row.name}`) werden serverseitig validiert, um Command-Injection zuverlässig auszuschließen. In Befehlen sind nur `{row.name}` und `{row.rank}` erlaubt. Die Vorlage selbst lässt sich nicht auslösen, nur ihre Zeilen.

### GUIs und Funktionen aus anderen Plugins

Andere Plugins können fertige GUIs mitbringen und eigene Werte, Listen und Button-Funktionen ergänzen. Wie das geht, steht in [docs/PLUGIN_API.md](docs/PLUGIN_API.md).

- **`{param.x}`:** Ein Wert, den das Plugin beim Öffnen der GUI setzt, zum Beispiel das gewählte Objekt. Er liegt nur auf dem Server, und `open_gui`-Buttons geben ihn weiter.
- **`{ext:namensraum.schlüssel}`:** Ein Wert aus einem Plugin. Bei offener GUI aktualisiert er sich, sobald das Plugin es auslöst.
- **Plugin-Aktion:** Eine Aktionsart für Buttons. Das Plugin führt dann seine eigene Funktion aus. Der Editor zeigt verfügbare Aktionen und Werte zur Auswahl. Dafür brauchst du das Recht der Aktion oder, wenn sie keines nennt, `mygui.command.console`.
- **`{param.…}` und `{ext:…}` in Befehlen:** Das geht nicht, Speichern lehnt es ab. Für Plugin-Aktionen liest ein Wert in `args` nur `{row.…}`, `{param.…}` und `{input.…}`.
- **Plugin-GUIs bearbeiten:** Das Plugin legt fest, was du ändern darfst, und gesperrte Teile zeigen ein Schloss. In freigegebenen Bereichen kannst du eigene Elemente ergänzen. Ein Plugin-Update behält nur freigegebene Änderungen, die ältere Fassung bleibt im Verlauf. Solange das Plugin läuft, kannst du die GUI nicht löschen, aber auf den Stand des Plugins zurücksetzen.
- **Plugin-Updates:** Was ein Update von deinen Änderungen verworfen hat, zeigt der Editor beim Öffnen der GUI.
- **Für Plugin-Autoren:** Zustände über `bind` (`selected`, `enabled`, `variant`, `count`), Fortschrittsbalken, feste Slot-Raster, Stapel, Fragmente, langsame Aktionen und die Prüfung ohne Server (`testkit`) beschreibt [docs/PLUGIN_API.md](docs/PLUGIN_API.md).
- **`providers.skip-install` in `plugins/MyGUI/config.yml`:** Plugin-Namen, deren GUIs nicht installiert oder aktualisiert werden. So kannst du beim Bauen dieselben IDs frei bearbeiten. Erlaubt sind eine YAML-Liste (`[DeinPlugin, …]`) oder ein einzelner Plugin-Name als einfacher String (`skip-install: DeinPlugin`, getrimmt) für genau dieses eine Plugin. Fehlt der Eintrag, ist er leer (`''`) oder eine leere Liste (`[]`), wird nichts übersprungen. Ein Wert, der kein String ist (z. B. `123`), schreibt eine Warnung ins Log und wird ignoriert, sodass nichts übersprungen wird; in einer Liste warnt jeder Nicht-String-Eintrag und wird ignoriert, während die String-Einträge weiter zählen.

### Eingaben: Slider, Schalter und Textfelder

Ein Knopf kann lesen, was ein Spieler in ein Feld eingestellt hat. Jedes Feld hat dafür den Platzhalter `{input.<Element-ID>}`:

- **Anzeigen:** `Menge: {input.amount}` in einem Label, Knopf, Tooltip oder Bestätigungstext zeigt den aktuellen Wert.
- **In Befehlen:** `give %player% diamond {input.amount}`. Im Inspector fügt „Eingabefeld einfügen“ den Platzhalter ein. Der Server prüft den Wert bei jedem Klick und führt bei einem ungültigen Wert nichts aus.
- **Erlaubt in Befehlen:** Slider, Schalter (`true`/`false`), Textfelder mit dem Format „Ganze Zahl“ (Min und Max sind Pflicht) oder „Spielername“ (der Spieler muss online sein). Freier Text geht nie in Befehle, auch nicht in Vorlagen aus `actions.yml`.
- **Wert behalten:** Mit „Wert pro Spieler behalten“ merkt sich der Server den letzten Wert eines Sliders, Schalters oder Zahlenfelds für diese GUI.

### Bilder

Bilder auf das Editor-Fenster ziehen oder in `.minecraft/mygui-images` ablegen. Der Bild-Konverter macht daraus eine Pixel-Textur (16 bis 256 px) und lädt sie auf den Server. Spieler bekommen Texturen über das Protokoll und speichern sie in `.minecraft/mygui-cache`. Fehlt einem Server beim Speichern ein Bild, etwa nach einem Import oder mit einem Baustein von einem anderen Server, lädt der Editor es aus diesem Cache mit hoch.

## Module

| Modul | Inhalt |
|---|---|
| `api` | Schnittstelle für andere Plugins, ohne Minecraft |
| `testkit` | Prüfung von GUI-Dateien für Plugin-Autoren (`GuiCheck`), ohne Server |
| `common` | Datenmodell, JSON-Codec, Validator, Protokoll (ohne Minecraft) |
| `server-core` | Server-Logik ohne Plattform-Abhängigkeit |
| `server-paper` | Paper-Adapter |
| `client-common` | Editor-Zustand, Undo/Redo, Einrasten, Bild-Konverter (ohne Minecraft) |
| `client-mc26` | Fabric-Mod für MC 26.3: Screens, Renderer, Netzwerk |

## Lizenz

Alle Rechte vorbehalten: © 2026 Collin Lerche. Der Quellcode ist nur zur Ansicht veröffentlicht. Nutzen, Kopieren, Verändern, Weitergeben und Forken sind ohne schriftliche Genehmigung nicht erlaubt. Details in [LICENSE](LICENSE).

Alle Module nutzen Java 25. Ziel sind die aktuellen Minecraft-Versionen; ältere Versionen werden nicht unterstützt. Ein Fabric-Server-Adapter ist zurückgestellt, aber später möglich (siehe [docs/Future_Plans/PROMPT_FABRIC_SERVER.md](docs/Future_Plans/PROMPT_FABRIC_SERVER.md)).
