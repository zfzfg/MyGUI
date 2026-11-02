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
| `/mygui open <gui> <spieler>`, `close <spieler>`, `reset`, `reload` | `mygui.admin` |
| `/mygui edit [gui]` | `mygui.creator` oder `mygui.manage` (ohne Creator nur die Liste) |
| `/mygui list`, `/mygui info <gui> [spieler]` | `mygui.creator` oder `mygui.manage` |
| `/mygui access <gui> <all\|admin\|permission <recht>>` | `mygui.manage` |
| `/mygui versions <gui>`, `/mygui view <gui> [version]` | `mygui.versions` |
| `/mygui release <gui> <version>` | `mygui.creator` (Konsole immer) |
| `/mygui versions <gui> delete <version\|old>` | `mygui.creator` oder `mygui.manage` |
| Konsolen-Befehl an einem Button speichern | zusätzlich `mygui.command.console` |
| Farben selbst anpassen (Rechtsklick in der GUI) | `mygui.customize` |

`mygui.*` bündelt Creator, Konsole, Verwalten und Admin. Normale Spieler brauchen keinen Eintrag: `mygui.use.*`, `mygui.customize` und `mygui.public` gelten standardmäßig.

### Editor-Kürzel

| Kürzel | Wirkung |
|---|---|
| Strg+Z / Strg+Y | Rückgängig / Wiederholen |
| Strg+S | Speichern |
| Strg+C / Strg+V / Strg+D | Kopieren / Einfügen / Duplizieren |
| Entf | Löschen |
| Pfeiltasten (+Umschalt) | um 1 (10) px verschieben |
| Alt beim Ziehen | ohne Einrasten |
| P / G | Vorschau / Raster ein- und ausblenden |

### Editor-Einstellungen

GUIs können ein Pixel-Design im Minecraft-Stil nutzen (Vanilla, Tiefenschiefer, Stein, Eichenholz, Pergament, Netherziegel, Ende, Prismarin). Es gilt für Hintergrund und alle Elemente, einzelne Elemente können ein eigenes Design bekommen. Neue GUIs starten mit Vanilla, bestehende behalten ihr Aussehen.

Im Editor öffnet Strg+K die Befehlspalette und F1 die Tastenkürzel. Buttons können mehrere Befehle nacheinander ausführen oder einen Link öffnen, den der Spieler bestätigen muss. Dazu kommen Item-Symbole, Scroll-Bereiche, Tooltips, Töne und Einblend-Effekte. GUIs lassen sich als JSON nach `mygui-exports/` exportieren und per Drag & Drop importieren.

Skalierung, Farbschema (Midnight, Deepslate, Nether, Birch, Kontrast), Farbe der Arbeitsfläche, Seitenleisten und Raster stellst du über das Zahnrad in der Editor-Toolbar oder in [Mod Menu](https://github.com/TerraformersMC/ModMenu) ein (optional, Version 21 für MC 26.3). Sie gelten nur für den Editor auf deinem Rechner und liegen in `.minecraft/config/mygui-editor.json`. Die Spieleransicht ändert sich dadurch nicht.

### Live-Daten, Platzhalter und dynamische Listen

GUIs können dynamische Inhalte und Platzhalter anzeigen (`{...}`-Syntax), die serverseitig für jeden Spieler aufgelöst werden:
- **Eingebaute Platzhalter:** `{online}`, `{max_players}`, `{player}`, `{world}`, `{tps}`, `{ping}` und die Statistiken `{stat:deaths}`, `{stat:mob_kills}`, `{stat:player_kills}`, `{stat:play_time}` und `{stat:jump}`. Andere `{stat:…}`-Namen lehnt das Speichern ab. Unbekannte `{…}`-Schlüssel bleiben im Text stehen, damit Tippfehler sichtbar sind.
- **PlaceholderAPI (optional):** Beliebige PAPI-Werte über `{papi:<identifier>}` (z. B. `{papi:vault_eco_balance}`). Standardmäßig sind alle Platzhalter für Creator erlaubt; in `plugins/MyGUI/config.yml` kann über `papi.allow` bei Bedarf eine einschränkende Erlaubnisliste definiert werden.
- **Live-Aktualisierung:** Über die GUI-Eigenschaft `refresh` (1–3600 Sekunden) werden offene GUIs automatisch via diff-basiertem `gui.update` aktualisiert, ohne dass Scrollposition, Fokus oder Eingaben verloren gehen.
- **Dynamische Listen:** Scroll-Bereiche unterstützen das Attribut `list` (`source`, `limit`, `rowHeight`). Die enthaltenen Kind-Elemente dienen als Zeilenvorlage und nutzen Platzhalter wie `{row.rank}`, `{row.name}` und `{row.value}`. Wählst du eine Quelle, legt der Editor pro Spalte ein Label an; Tippe `{` in einem Textfeld oder nutze „Platzhalter einfügen“, um Werte aus einer durchsuchbaren Liste zu wählen. Über das Befehlsmenü (Strg+K) gibt es eine Vorschau mit deinen echten Werten und Bausteine: gespeicherte Element-Gruppen für andere GUIs. Eingebaute Quellen umfassen `online_players`, `top_kills`, `top_deaths`, `top_play_time` und `top_jumps`. Weitere Datenquellen können über die `DataSource`-API anderer Plugins registriert werden.
- **Sichere Interaktion:** Klickbare Buttons in dynamischen Zeilen (z. B. zur Spieler-Interaktion mit `{row.name}`) werden serverseitig validiert, um Command-Injection zuverlässig auszuschließen. In Befehlen sind nur `{row.name}` und `{row.rank}` erlaubt. Die Vorlage selbst lässt sich nicht auslösen, nur ihre Zeilen.

### Eingaben: Slider, Schalter und Textfelder

Ein Knopf kann lesen, was ein Spieler in ein Feld eingestellt hat. Jedes Feld hat dafür den Platzhalter `{input.<Element-ID>}`:

- **Anzeigen:** `Menge: {input.amount}` in einem Label, Knopf, Tooltip oder Bestätigungstext zeigt den aktuellen Wert.
- **In Befehlen:** `give %player% diamond {input.amount}`. Im Inspector fügt „Eingabefeld einfügen“ den Platzhalter ein. Der Server prüft den Wert bei jedem Klick und führt bei einem ungültigen Wert nichts aus.
- **Erlaubt in Befehlen:** Slider, Schalter (`true`/`false`), Textfelder mit dem Format „Ganze Zahl“ (Min und Max sind Pflicht) oder „Spielername“ (der Spieler muss online sein). Freier Text geht nie in Befehle, auch nicht in Vorlagen aus `actions.yml`.
- **Wert behalten:** Mit „Wert pro Spieler behalten“ merkt sich der Server den letzten Wert eines Sliders, Schalters oder Zahlenfelds für diese GUI.

### Bilder

Bilder auf das Editor-Fenster ziehen oder in `.minecraft/mygui-images` ablegen. Der Bild-Konverter macht daraus eine Pixel-Textur (16 bis 256 px) und lädt sie auf den Server. Spieler bekommen Texturen über das Protokoll und speichern sie in `.minecraft/mygui-cache`.

## Module

| Modul | Inhalt |
|---|---|
| `common` | Datenmodell, JSON-Codec, Validator, Protokoll (ohne Minecraft) |
| `server-core` | Server-Logik ohne Plattform-Abhängigkeit |
| `server-paper` | Paper-Adapter |
| `client-common` | Editor-Zustand, Undo/Redo, Einrasten, Bild-Konverter (ohne Minecraft) |
| `client-mc26` | Fabric-Mod für MC 26.3: Screens, Renderer, Netzwerk |

Alle Module nutzen Java 25. Ziel sind die aktuellen Minecraft-Versionen; ältere Versionen werden nicht unterstützt. Ein Fabric-Server-Adapter ist zurückgestellt, aber später möglich (siehe [docs/Future_Plans/PROMPT_FABRIC_SERVER.md](docs/Future_Plans/PROMPT_FABRIC_SERVER.md)).
