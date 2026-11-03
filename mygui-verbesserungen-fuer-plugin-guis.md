# MyGUI: Verbesserungen für GUIs externer Plugins

> **Status (2026-11-03):** Umgesetzt, bis auf das öffentliche Maven-Repo aus Punkt 13. Der Code-Abgleich hat einiges korrigiert:
> - **3:** Labels brechen schon um, die Rect-Höhe legt die Zeilen fest. Neu ist nur das „…“ beim Abschneiden, `wrap`/`maxLines` gibt es nicht.
> - **8:** Der Eingabeschutz war wirklich ein Fehler, schon ein geänderter Tooltip setzte einen Slider zurück. Statt `dirtyOf` gibt es `style.highlightDirty`.
> - **9:** Der Bestätigen-Knopf trug schon den Elementtext. Neu sind `confirmDanger`, `confirmYes` und `confirmNo`.
> - **14:** `refresh(player)` und `refreshGui(id)` gab es schon. Einzelne Werte invalidieren, `api.onMain` und `ActionInfo`-Tooltips wurden gestrichen.
> - **Abweichungen:** Statt eines Typs `tabs` gibt es `bind.selected` mit Vergleichswert, `{gui.id}` und Fragmente. Statt `bind.color` gibt es nur Varianten. Statt eines PNG-Renderers außerhalb des Spiels gibt es `run.ps1 render` und `/mygui dev`. Verschachtelte Unterlisten wurden gestrichen.
>
> Details stehen in `docs/PLUGIN_API.md`.

Abgeleitet aus dem Bau des BetterCompanion-GUIs (7 Seiten, 26 Aktionen, 12 Listen) und dem Lesen von `docs/PLUGIN_API.md`, `common/.../model/*`, `PlayerView` und `MyGuiServer`. Nichts davon wurde im Spiel getestet. Punkte mit „prüfen“ sind nicht abschließend aus dem Code belegt.

## Priorität 1: spart am meisten Aufwand und Workarounds

### 1. Gebundene Stile und Zustände
**Problem:** `bind` kennt nur `value`, `min`, `max`, `visible`, `item`, `icon`. Für einen aktiven Modus-Knopf braucht es zwei übereinanderliegende Knöpfe plus zwei Werte (`mode_is_x`, `mode_not_x`); Zeilen-Knöpfe markieren die Auswahl sogar mit einem `"> "` im Text (`BotLists.choiceRows`).

**Vorschlag:**
- `bind.selected` für Knöpfe, mit eigenem Stil im Skin.
- `bind.enabled`, das ausgraut statt auszublenden. Das Feld `Element.disabled` gibt es schon, aber nur für `whenDenied`.
- `bind.textColor` und `bind.color` oder benannte Varianten wie `danger`, `warning`, `success`, die zum Skin passen.

### 2. Gemeinsame Bausteine über Seiten hinweg
**Problem:** Rückknopf, Gesicht, Kopfzeile und sechs Tabs stehen in sechs JSON-Dateien einzeln, samt `editPolicy`. Ein neuer Tab heißt: alle Dateien anfassen. Der aktive Tab ist nicht als solcher definiert.

**Vorschlag:** Ein Typ `tabs` mit Liste aus Beschriftung und Ziel-GUI, der die aktive Seite selbst erkennt. Zusätzlich `include`/Fragmente, die beim Installieren aufgelöst werden.

### 3. Mehrzeiliger Text
**Problem:** Der Client hat Umbruch (`Ui.wrappedHeight`), aber ein Label scheint in JSON keine Umbruch-Option zu haben (prüfen). Plugins müssten Text serverseitig zeilenweise teilen, ohne die Schriftbreite zu kennen.

**Vorschlag:** `style.wrap: true` und optional `maxLines`, mit Auslassungszeichen am Ende. Der Client bricht um, weil nur er die Breite kennt.

### 4. Layout-Container
**Problem:** Alle Elemente sind absolut platziert. Die Behavior-Seite hat handgerechnete y-Werte bis 507. Verschwindet ein Element über `visible`, bleibt eine Lücke, und mehrere Zustände brauchen übereinanderliegende Elemente.

**Vorschlag:** `stack`/`row` mit Abstand und Innenrand, ausgeblendete Elemente rücken nach. Beim Laden zu festen Rects auflösen, damit Client und Editor kaum geändert werden müssen. Zeilen mit dynamischer Höhe wären ein späterer Schritt.

## Priorität 2: fehlende Bausteine

### 5. Fortschrittsbalken
Für Gesundheit, Hunger, Aufgabenfortschritt. Heute nur als Text möglich oder mit einer vorab erzeugten Textur je Stufe. Vorschlag: Typ `progress` mit `bind.value`, `min`, `max`, Farbe.

### 6. Listen: leerer Zustand und Zeilenzustände
- `list.emptyText` statt eines eigenen `no_x`-Werts plus Label je Liste.
- Automatische Zeilenfarbe für Hover, Auswahl und Wechsel.
- Mehrere Knöpfe pro Zeile sind möglich, aber eine Frage mit zwei Antworten braucht heute eine Zeile pro Antwort (`questionRows`). Verschachtelte Unterlisten oder eine Knopfgruppe je Zeile wären hilfreich.

### 7. Feste Slot-Raster für Items
Die Inventar-Raster rücken zusammen, weil Plugins nur belegte Zeilen liefern. Vorschlag: `list.slots: 36` und Spalte `slot` als Position, mit leerem Slot-Rahmen aus dem Skin. Dazu eine echte Mengenanzeige, falls `item` sie nicht schon über eine Spalte erhält (prüfen).

### 8. Formulare
- **Ungespeichert sichtbar machen:** Ein Knopf `dirtyOf: [...]`, der hervorgehoben wird, wenn Felder vom gebundenen Wert abweichen. Heute sieht man nicht, ob ein Slider gespeichert ist.
- **Eingabe schützen:** Ein Update mit `value` setzt den Slider im Client (`PlayerGuiScreen:391`). Wird gerade gezogen oder wurde lokal geändert, sollte das Update warten. Laut `addLiveFields` wird nur Gebundenes gesendet; ob eine Änderung am gebundenen Wert ungespeicherte Eingaben überschreibt, ist im Spiel zu prüfen.
- **Kurzes Feedback:** Eingabefehler pro Feld, nicht nur als Toast. Ein `ClickResult.fieldError(id, text)` passt zum bestehenden `error`.
- **Mehr als 8 Felder:** Das Limit ist sinnvoll, zwingt aber zum Aufteilen in Gruppen. Das ist in Ordnung, gehört aber sichtbar in die Fehlermeldung des Editors.

### 9. Wichtige Dialoge
`confirm` ist nur Text. Vorschlag: `confirmStyle: danger` und eigene Knopftexte („Löschen“ statt „Ja“), für Aktionen wie Delete.

## Priorität 3: Entwicklerkomfort

### 10. Validierung ohne Server
Unser `GuiIntegrationTest.shippedFilesOnlyNameWhatExists` baut die Prüfung von `installGui` teilweise nach. Vorschlag: Eine kleine Testbibliothek `mygui-testkit` mit `GuiValidator.validate(json, registeredActions, values, lists)` und denselben Regeln wie der Server. Damit fallen Fehler in `mvn test` auf, und die Limits stehen als Konstanten in der API.

### 11. Vorschau außerhalb des Spiels
Layouts lassen sich heute nur im Spiel sehen, was jeden Versuch teuer macht. Vorschlag: `gradlew renderGui --file x.json --values sample.json` erzeugt ein PNG, mit den `sample`-Werten aus `ValueInfo`. Auch Agenten könnten damit Layouts prüfen. Alternativ, einfacher: Hot-Reload von Plugin-GUIs per `/mygui reload <id>`, ohne den `skip-install`-Umweg.

### 12. JSON-Schema
Eine veröffentlichte `mygui-gui.schema.json` bringt Autovervollständigung und Prüfung im Editor. `SchemaMigrator` und `Element.java` liefern die Grundlage.

### 13. API-Veröffentlichung
`mygui-api` steht nur im lokalen Maven-Repo. Für echte externe Plugins braucht es ein öffentliches Repo und eine Kompatibilitätszusage. `api.compatible(version)` oder eine Mindestversion im GUI-File würde klarere Fehler geben als ein abgelehntes Schema.

### 14. Weitere API-Kleinigkeiten
- **Typisierte Klick-Hilfen:** `click.requireArg("id")`, `click.intArg(...)`. Unser `BotActions.arg` wird sonst in jedem Plugin neu geschrieben.
- **Refresh gezielt:** `refresh(player, guiId)` oder Werte einzeln invalidieren, statt alles neu zu bauen. Das spart Arbeit bei häufigen Events.
- **Async-Helfer:** `api.onMain(...)` oder ein Handler, der ein `CompletableFuture<ClickResult>` zurückgibt. Wir schreiben dafür heute eigenen Code (`BotActions.onMain`) und zeigen das Ergebnis per Toast.
- **Lade-Zustand am Knopf:** Mit dem Future könnte der Knopf bis zur Antwort „läuft“ anzeigen und Doppelklicks verhindern (`skinLookups`, `startThinking` wären überflüssig).
- **Tooltips für Listen-Slots und Aktionen** im Editor: Beschreibungen aus `ActionInfo` auch im Spieler-Tooltip nutzbar machen.

### 15. Admin-Anpassungen bei Updates
`problems` listet verworfene Änderungen nur fürs Log. Vorschlag: Eine Anzeige im Editor („Dein Label x passte nach dem Update nicht mehr“). Das macht Layout-Umbauten durch Plugin-Autoren weniger riskant, etwa wenn sich eine `zone` verschiebt.

## Empfohlene Reihenfolge

| # | Punkt | Warum zuerst |
|---|---|---|
| 1 | Eingabeschutz prüfen und ggf. beheben (8) | möglicher Datenverlust für Spieler |
| 2 | `bind.selected`/`enabled`/Varianten (1) | beseitigt die meisten Workarounds, klein |
| 3 | Mehrzeiliger Text (3) | klein, sofort sichtbar |
| 4 | `tabs` (2) und `emptyText` (6) | spart viel JSON |
| 5 | `progress` (5), Slot-Raster (7) | sichtbarer Gewinn für Status und Inventar |
| 6 | Testkit und Vorschau (10, 11) | beschleunigt alles Weitere |
| 7 | Layout-Container (4) | größter Umbau, daher nach den kleinen Punkten |

## Auswirkung auf den BetterCompanion-Plan

Punkte 1, 2, 3, 5, 6 und 7 würden Workarounds aus dem GUI-Plan überflüssig machen: Knopfpaare, `try_result_1..3`, `no_tasks`/`no_questions`, leere Slot-Zeilen. Wer MyGUI zuerst erweitert, spart dort Arbeit, muss aber die `mygui-api`-Version anheben und Server und Clients gemeinsam aktualisieren.
