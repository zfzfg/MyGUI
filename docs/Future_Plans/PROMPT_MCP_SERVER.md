# Prompt: MyGUI – MCP-Anbindung für KI-Clients

> **Status: Konzept, nicht begonnen.**
> - **Bewertung (2026-12-06): so nicht bauen.** Ein HTTP-Server mit Token im Spielserver ist dauerhaft Angriffsfläche und Betriebsaufwand (Port, Token, Tunnel) für einen seltenen Fall, und Transport und Spezifikation von MCP ändern sich noch. Das Ziel „eine KI entwirft, ein Mensch prüft, erst dann sehen Spieler etwas“ geht schon heute: Das Format ist JSON mit Schema (`docs/mygui-gui.schema.json`), und der Editor importiert eine Datei per Drag & Drop, markiert Probleme am Element und speichert sie als Entwurf mit allen Rechteprüfungen. Billig und nützlich wäre stattdessen eine Prüfung ohne Server für Admin-GUIs auf der Kommandozeile (`testkit` kennt bisher nur Plugin-GUIs mit Namensraum), damit ein Werkzeug Fehler vor dem Import findet. Erst wenn das nicht reicht, lohnt ein Import-Befehl in den Versionsverlauf, und auch der käme ohne Netzwerk aus.
> - Wird nur umgesetzt, wenn der Maintainer es ausdrücklich verlangt.
> - Die Aufwandsangaben sind grobe Schätzungen. Das Konzept ist noch nicht gegen eine MCP-Implementierung erprobt.
> - Prüfe vor dem Start die aktuelle MCP-Spezifikation und den Code. `AGENTS.md` und `docs/ARCHITEKTUR.md` haben Vorrang vor diesem Text.

## Ziel

Ein KI-Client soll über das Model Context Protocol (MCP) GUIs auf dem Server abrufen, prüfen und als Entwurf speichern können. Spieler sehen davon nichts, bis eine Version veröffentlicht wird.

## Ausgangslage

- Eine GUI ist eine JSON-Datei (`GuiDefinition`, siehe `docs/ARCHITEKTUR.md`). Eine KI kann dieses Format direkt lesen und schreiben.
- Der Server nimmt GUIs bisher nur über den Minecraft-Client an: `editor.commit` in `MyGuiServer`.
- Rechte hängen dort an einem Spieler (`UUID`). Eine KI ist kein Spieler, dafür braucht es einen eigenen Akteur.

## Entwurf

Der MCP-Server läuft im Paper-Plugin und nutzt denselben Weg wie der Editor:

```text
KI-Client  --MCP über HTTP + Token-->  MCP-Teil im Plugin  -->  Validator, Versionen, Speicher
```

Direkter Dateizugriff von außen scheidet aus, weil er Prüfung, Versionierung und Protokollierung umgehen würde.

- **Logik in `server-core`:** Dort bleibt sie ohne Minecraft testbar und steht auch einem späteren Fabric-Adapter offen.
- **Dünner Adapter in `server-paper`:** Er startet und stoppt den HTTP-Teil und liest die Konfiguration.
- **Keine neue Bibliothek, wenn es sich vermeiden lässt:** Der HTTP-Server des JDK (`com.sun.net.httpserver`) dürfte reichen. Prüfe das gegen den benötigten MCP-Transport.
- **Threads:** Anfragen kommen nicht aus dem Haupt-Thread. Prüfe, welche Stores und welche `PlatformBridge`-Aufrufe in den Haupt-Thread gehören.

## Werkzeuge

| Werkzeug | Zweck | Schreibt |
|---|---|---|
| `list_guis` | alle GUIs mit Status | nein |
| `get_gui` | eine GUI als JSON, optional eine ältere Version | nein |
| `get_schema` | Format, Elementtypen, Grenzwerte aus `Limits` | nein |
| `validate_gui` | prüft mit `GuiValidator` und gibt die Probleme zurück | nein |
| `list_versions` | Versionsverlauf | nein |
| `save_gui` | speichert eine neue Version, ändert nicht, was Spieler sehen | ja |
| `upload_texture` | Bild, geprüft und neu kodiert wie im Editor | ja |
| `release_gui` | veröffentlicht eine Version, nur wenn freigeschaltet | ja |

Fehler kommen als die vorhandenen Schlüssel `mygui.validation.*` mit Argumenten und zusätzlich als englischer Klartext, damit die KI sie korrigieren kann.

**Noch offen, Screenshots:** Der Server kann GUIs nicht selbst zeichnen, das kann nur der Client. In der ersten Fassung prüft ein Mensch das Ergebnis im Editor.

## Sicherheit

Eine GUI kann Konsolenbefehle mit vollen Serverrechten enthalten, und ein manipulierter Text könnte eine KI dazu bringen, einen einzubauen. Daher gilt:

- MCP ist standardmäßig aus und wird in der Konfiguration aktiviert.
- Es lauscht nur auf `127.0.0.1` und verlangt ein langes, zufällig erzeugtes Token. Das Token kommt nie in Logs. Zugriff von außen nur über SSH-Tunnel oder HTTPS.
- `save_gui` lehnt `run_console` ab und ebenso jede Änderung an einem vorhandenen Konsolenbefehl. Beim Speichern einer bestehenden GUI bleiben ihre Befehle unverändert, oder die Anfrage wird abgelehnt.
- `run_player` und `open_url` sind anfangs ebenfalls gesperrt, denn sie laufen beim Klick im Namen des Spielers. Eine Einstellung kann sie später freigeben.
- `release_gui` ist standardmäßig aus.
- Zugriffsregeln (`guis/<id>.meta.json`) lassen sich über MCP nicht ändern.
- Jede Änderung erscheint im Log und im Versionsverlauf mit dem Akteur `MCP`.
- Alle Grenzen aus `Limits` gelten weiter. Dazu kommt ein Rate-Limit pro Token und eine Größenprüfung, bevor der Body gelesen wird.

## Beispiel-Konfiguration

```yaml
mcp:
  enabled: false
  host: 127.0.0.1
  port: 25580
  token-file: mcp-token.txt
  allow-release: false
  allow-player-commands: false
  allow-links: false
```

Namen und Port sind Vorschläge. Die Token-Datei darf nicht committet werden.

## Reihenfolge und Aufwand

| Schritt | Inhalt | Tage |
|---|---|---|
| 1 | Akteur ohne Spieler im Speicherweg, mit Tests | 0,5–1 |
| 2 | HTTP-Transport mit Token und Rate-Limit | 1 |
| 3 | Lesende Werkzeuge und `validate_gui` | 0,5 |
| 4 | `save_gui` mit den Befehlssperren | 0,5–1 |
| 5 | `upload_texture`, `release_gui` | 0,5 |
| 6 | Konfiguration, Doku, Probelauf mit einem echten KI-Client | 0,5–1 |

Gesamt etwa 3 bis 5 Tage.

## Prüfung

- Unit-Tests in `server-core` mit Fake-`PlatformBridge`: falsches oder fehlendes Token, abgelehnte Befehle, Entwurf ändert nichts an der Spieler-Ansicht.
- Probelauf gegen den Server aus `test-env/`: Ein KI-Client erstellt eine GUI, der Entwurf erscheint im Editor, und erst die Freigabe macht ihn für Spieler sichtbar.
- Änderungen an Konfiguration und Rechten in `docs/ARCHITEKTUR.md` und im README nachtragen.

## Offene Fragen an den Maintainer

1. Läuft der KI-Client auf demselben Rechner wie der Server? Sonst braucht es einen SSH-Tunnel oder HTTPS.
2. Darf die KI selbst veröffentlichen? Empfehlung: nein, zumindest anfangs.
