# MyGUI

GUIs für Minecraft im Spiel gestalten und Spielern anzeigen. Fabric-Client-Mod (MC 26.3) und Paper-Plugin, beide mit Deutsch und Englisch.

Architektur, Protokoll und Fahrplan stehen in [docs/ARCHITEKTUR.md](docs/ARCHITEKTUR.md).

## Bauen

```
./gradlew build
```

Der Build führt alle Tests aus und prüft mit `checkLang`, ob beide Sprachen dieselben Schlüssel haben. Die fertigen Jars liegen danach in `dist/`:

| Datei | Wohin |
|---|---|
| `MyGUI-Paper-<version>.jar` | `plugins/` des Paper-/Purpur-Servers |
| `MyGUI-Fabric-mc26-<version>.jar` | `mods/` jedes Spielers (braucht Fabric API) |

## Benutzen

1. Server starten. Beim ersten Start wird `plugins/MyGUI/actions.yml` angelegt. Darin stehen die einzigen Befehle, die GUIs auslösen dürfen.
2. Als Spieler mit `mygui.creator` (Standard: OP) `/mygui edit` eingeben. Danach eine Vorlage wählen, die GUI gestalten und speichern.
3. `/mygui open <gui>` öffnet die GUI für dich, `/mygui open <gui> <spieler>` für einen anderen Spieler.

| Befehl | Recht |
|---|---|
| `/mygui open <gui>` | `mygui.use.<gui>` (Standard: alle) |
| `/mygui open <gui> <spieler>`, `close <spieler>`, `reset`, `reload` | `mygui.admin` |
| `/mygui edit [gui]`, `list` | `mygui.creator` |
| Farben selbst anpassen (Rechtsklick in der GUI) | `mygui.customize` |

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
