# Prompt: MyGUI – Live-Daten, Statistiken und Listen in GUIs

> **Status: Konzept, nicht begonnen.**
> - Wird nur umgesetzt, wenn der Maintainer es ausdrücklich verlangt.
> - JSON-Felder und Nachrichten sind Vorschläge, die Aufwandsangaben grobe Schätzungen.
> - Prüfe vor dem Start den aktuellen Code. `AGENTS.md` und `docs/ARCHITEKTUR.md` haben Vorrang vor diesem Text.

## Ziel

GUIs sollen aktuelle Werte und Listen zeigen, zum Beispiel Online-Zahl, Kontostand oder Bestenlisten, und sich aktualisieren, solange sie offen sind.

## Ausgangslage

- Eine GUI ist statisch: Der Server schickt sie einmal mit `gui.open`, danach ändert sich nichts.
- `%player%` gibt es nur in Befehlen und Feedback-Texten.
- Der Scroll-Bereich (`scroll`, Kinder über `parent`) ist vorhanden und kann Listen aufnehmen.

## Grundsatz

Der Server löst alle Werte auf, der Client bekommt nur fertigen Text. Er kann also nichts Fremdes abfragen und muss keine Datenquellen kennen.

## Baustein 1: Platzhalter

```json
{ "type": "label", "text": "Online: {online}/{max_players} · Dein Geld: {vault_balance}" }
```

- Aufgelöst wird beim Bau der Spieler-Ansicht in `PlayerView`, für jeden Spieler einzeln.
- `{…}` ist die neue Syntax für Texte. `%player%` in Befehlen bleibt wie es ist.
- Unbekannte Platzhalter markiert der Validator am Element, soweit der Server sie kennt.
- Die Editor-Vorschau zeigt Beispielwerte, sonst stünde dort nur `{online}`.

## Baustein 2: Live-Aktualisierung

Neue Nachricht `gui.update`, nur für Spieler, die die GUI offen haben:

```json
{ "gui": "stats", "values": { "lbl_online": { "text": "Online: 12/50" } } }
```

- Es wird nur gesendet, was sich geändert hat.
- Das Intervall steht in der GUI, zum Beispiel `"refresh": 5` in Sekunden, mit einem festen Mindestwert in `Limits`.
- GUIs ohne Platzhalter kosten nichts.
- Teure Quellen werden zwischengespeichert und laufen nicht im Haupt-Thread.
- Der Client ändert nur Text und ersetzt die GUI nicht, damit Scrollposition, Eingaben und Einblend-Effekte erhalten bleiben.
- Neue Felder und die neue Nachricht brauchen `GuiDefinition.SCHEMA` mit Migrationsschritt und `Protocol.VERSION`.

## Baustein 3: Listen

Der Creator gestaltet eine Zeile aus den Kindern des Scroll-Bereichs, der Server vervielfacht sie pro Eintrag:

```json
{
  "id": "top",
  "type": "scroll",
  "list": { "source": "top_kills", "limit": 50, "rowHeight": 14 }
}
```

Ein Kind der Zeile nutzt dann zum Beispiel `{row.rank}. {row.name}: {row.value}`.

- `limit` hat eine feste Obergrenze. Sie zählt zusammen mit `Limits.MAX_ELEMENTS`, und die Zeilen müssen innerhalb von `MAX_SCROLL_BOTTOM` liegen, oder diese Grenze wird für Listen eigens angepasst.
- Erzeugte Zeilen bekommen abgeleitete IDs und erscheinen nur in der Spieler-Ansicht, nie in der gespeicherten GUI.

## Datenquellen

Neue Schnittstelle in `server-core`, zum Beispiel `DataSource`, damit die Logik ohne Minecraft testbar bleibt. Die Paper-Teile kommen über `PlatformBridge` oder den Adapter.

| Quelle | Beispiele | Aufwand |
|---|---|---|
| Eingebaut | Online-Zahl, Spielerliste, Name, Welt, TPS, Vanilla-Statistiken | gering |
| PlaceholderAPI, optional | Werte anderer Plugins wie Vault oder LuckPerms | gering, nur Einzelwerte |
| Plugin-API | Andere Plugins registrieren eigene Listen | mittel |
| SQL oder Web-API | eigene Datenbank, Webseite | höher, Zugangsdaten nur in der Server-Konfiguration |

PlaceholderAPI bleibt eine optionale Abhängigkeit. Ohne sie startet das Plugin normal.

Vanilla-Statistiken offline gegangener Spieler stehen in Dateien. Eine Bestenliste darüber braucht einen Cache und darf nicht bei jedem Öffnen alle Dateien lesen.

## Sicherheit

- **Befehls-Injection:** Werte dürfen nie ungeprüft in Befehle gelangen. Ein Wert wie `x; op Hacker` darf keinen Schaden anrichten. `{…}` wirkt deshalb zunächst nur in Anzeigetexten.
- **Klickbare Zeilen:** Der Client schickt nur Element und Zeile. Der Server setzt den Wert aus seiner eigenen, gemerkten Liste ein und prüft ihn streng, zum Beispiel gegen das Muster für Spielernamen. Dem Client wird kein Wert geglaubt.
- **Fremde Daten:** PlaceholderAPI kann private Werte liefern, und Creator tragen Platzhalter frei ein. Eine Freigabeliste in der Konfiguration legt fest, was erlaubt ist.
- **Zugangsdaten:** Sie stehen nur in der Server-Konfiguration und nie in einer GUI, denn `editor.load` schickt die vollständige GUI an Creator.
- **Last:** Mindestintervall, Größenlimit pro Update und Obergrenze für Listeneinträge. Ein Update läuft ebenfalls durch die Paketgrenzen aus `Limits`.
- **Formatcodes:** Prüfe, wie der Client `§` in Werten behandelt, damit Spielernamen oder fremde Texte die Anzeige nicht verfälschen.

## Reihenfolge und Aufwand

| Schritt | Inhalt | Tage |
|---|---|---|
| 1 | Platzhalter mit eingebauten Werten, nur beim Öffnen | 1–2 |
| 2 | Live-Aktualisierung mit `gui.update` | 1–2 |
| 3 | PlaceholderAPI und Freigabeliste | 1 |
| 4 | Listen mit Zeilenvorlage und eingebauten Quellen | 3–4 |
| 5 | Plugin-API für eigene Quellen | 1–2 |
| 6 | Klickbare Zeilen | 2 |
| 7 | SQL oder Web-API, falls nötig | 3+ |

Die Schritte 1 bis 3 ergeben in etwa 3 bis 5 Tagen schon einen brauchbaren Stand.

## Prüfung

- Unit-Tests in `server-core`: Auflösung pro Spieler, nur geänderte Werte werden gesendet, Injection-Versuche, Freigabeliste.
- Testlauf `client-mc26/src/gametest` gegen `test-env/`: Ein Wert ändert sich bei offener GUI, und Scrollposition und Eingaben bleiben erhalten.
- Last prüfen: viele offene GUIs, kurze Intervalle, lange Listen.
- Protokoll und Datenmodell in `docs/ARCHITEKTUR.md` und im README nachtragen.

## Offene Fragen an den Maintainer

1. Welche Daten sollen zuerst angezeigt werden: Vanilla-Statistiken, Economy oder eine eigene Datenbank?
2. Sollen Listen klickbar sein, oder reicht zunächst die Anzeige?

## Verbindung zum MCP-Konzept

Siehe `PROMPT_MCP_SERVER.md`. Ein Werkzeug, das die verfügbaren Platzhalter und Quellen nennt, würde einer KI erlauben, passende Statistik-GUIs zu gestalten.
