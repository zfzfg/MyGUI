# Tests und Qualitätsversprechen

Dieses Dokument legt fest, was MyGUI zusichert und welcher Test das jeweils belegt. Was kein Test abdeckt, steht in der Handprüfliste.

## Das Versprechen

| # | Aussage | Beleg |
|---|---|---|
| Q1 | Kein Client-Paket kann den Server-Ablauf stören oder eine Exception nach außen tragen. | `HostileInputTest`, `ProtocolFuzzTest`, `PayloadSafetyTest`, `TextureStoreTest` |
| Q2 | Ohne Rechte ändert keine Anfrage etwas, und Spieler sehen nie Befehle, Templates, Rechte-Nodes oder Links. | `PermissionMatrixTest`, `ProtocolFuzzTest.withoutRightsNoFileChanges`, `PlayerViewLeakTest`, `MyGuiE2E.rightsAreCheckedOnTheServer` |
| Q2a | Ein Eingabewert erreicht einen Befehl nur geprüft und neu geschrieben. Freitext nie, auch nicht aus von Hand geänderten Dateien. Ein geweitetes Feld verlangt die Rechte erneut. | `InputRulesTest`, `InputClickTest`, `ValidatorRulesTest`, `MyGuiE2E.inputReachesTheCommand` |
| Q3 | Eine defekte Datei betrifft nur sich selbst. Sie legt das Plugin nicht lahm und überschreibt keine Daten. | `StoreFilesTest`, `SmallStoresTest`, `VersionStoreTest`, `NullSafetyTest`, Smoke-Lauf „damaged data“ |
| Q4 | Ein Absturz oder IO-Fehler beim Speichern verliert keine Daten und hinterlässt einen konsistenten Stand. | `VersionStoreTest` (fehlgeschlagener Publish, Index-Schreibfehler, Absturz zwischen den Schritten, verwaiste `.tmp`-Dateien) |
| Q5 | Jedes je gespeicherte GUI bleibt nach Updates ladbar und sieht gleich aus. | `SchemaGoldenTest`, `DataUpgradeTest` |
| Q6 | Alte Clients werden sauber abgelehnt, das Protokoll ändert sich nicht versehentlich. | `ProtocolContractTest`, `DataUpgradeTest.anOldClientIsToldSoAndGetsNoFurther` |
| Q7 | Editor-Aktionen lassen sich immer rückgängig machen und erzeugen keine ungültigen Zustände. | `EditorStateModelTest`, `ClientCoreTest`, `ValueCatalogTest` |
| Q8 | Plugin und Mod starten und funktionieren zusammen auf der echten Zielversion. | `run.ps1 smoke`, `run.ps1 e2e-full` |
| Q9 | Jeder sichtbare Text ist in beiden Sprachen vorhanden, Platzhalter stimmen überein. | `checkLang` |

Aussagen wie „kein Paket“ und „jedes GUI“ sind so genau, wie die Tests reichen: Sie prüfen zufällige und gezielt beschädigte Eingaben, keinen vollständigen Beweis.

## Testarten

| Art | Wo | Läuft bei | Dauer |
|---|---|---|---|
| Unit- und Regeltests | `common`, `server-core`, `client-common` | `./gradlew build` | Sekunden |
| Fuzz- und Modelltests mit festen Seeds | `HostileInputTest`, `ProtocolFuzzTest`, `EditorStateModelTest`, `TextureStoreTest` | `./gradlew build` | Sekunden |
| Konsistenz von Texten und Ressourcen | `checkLang` in `build.gradle` | `./gradlew build` | Sekunden |
| Abdeckungsgrenzen (JaCoCo) | `coverageFloor` in `build.gradle` | `./gradlew build` | Sekunden |
| Echter Server ohne Client | `.\test-env\run.ps1 smoke` | vor jedem Release | etwa 1 Minute |
| Echter Server und Client | `.\test-env\run.ps1 e2e-full` | vor jedem Release | etwa 1 Minute, öffnet ein Spielfenster |
| Alles zusammen | `.\test-env\run.ps1 release-check` | vor jedem Release | |

Die Skripte arbeiten nur in `test-env/`, niemals in `../Plugins/server`.

## Vor einem Release

1. `.\test-env\run.ps1 release-check` läuft ohne Fehler durch.
2. Die Handprüfliste unten ist abgearbeitet.

`build_all.bat` baut die Jars erst nach einem grünen `gradlew build`, `deploy.ps1` kopiert nur diese Jars. Smoke und E2E gehören nicht dazu und müssen vorher von Hand laufen.

Es gibt noch keine CI, weil das Repository kein Git-Remote hat. Sobald es eines gibt, ist `./gradlew build` als Action der nächste Schritt. Der Smoke-Test braucht keine Grafik und kann dort ebenfalls laufen.

## Abdeckung

Die Werte gelten je Modul und zählen nur Tests dieses Moduls. Die Grenzen stehen als `coverageFloor` in `build.gradle`. Sie werden angehoben und nie gesenkt.

| Modul | Zeilen vorher | Zeilen jetzt | Zweige vorher | Zweige jetzt |
|---|---|---|---|---|
| `common` | 70,9 % | 92,7 % | 49,6 % | 86,6 % |
| `server-core` | 78,7 % | 89,6 % | 57,5 % | 73,8 % |
| `client-common` | 78,0 % | 90,1 % | 60,2 % | 80,1 % |

`./gradlew coverageReport` zeigt die aktuellen Werte, die Details liegen in `<modul>/build/reports/jacoco/test/html`.

`server-paper` und `client-mc26` zählen nicht mit. Sie werden durch Smoke und E2E geprüft.

## Mutationstests

Ein einmaliger Lauf mit PIT prüft, ob die Tests einen absichtlich eingebauten Fehler bemerken. PIT ist kein Teil des Builds. Getestet wurden `GuiValidator`, `CommandText`, `ChunkAssembler`, `ListExpander`, `PlayerView` und `VersionStore`.

| Modul | Erkannte Fehler vorher | Erkannte Fehler jetzt |
|---|---|---|
| `common` | 79 % | 98 % |
| `server-core` | 65 % | 91 % |

Der Lauf lohnt sich wieder nach größeren Änderungen an diesen Klassen: `./gradlew --init-script test-env/pit.init.gradle :common:pitest :server-core:pitest --no-configuration-cache`. Der Bericht liegt in `<modul>/build/reports/pitest`.

## Häufige Aufgaben

**Mehr Fuzz-Durchläufe:** `./gradlew test --rerun-tasks -Dmygui.fuzz.runs=5000`. Der Standard ist 300. Jede Fehlermeldung nennt den Seed, damit sich ein Fund wiederholen lässt.

**Das Datenmodell ändert sich:** `GuiDefinition.SCHEMA` erhöhen, einen Schritt in `SchemaMigrator` ergänzen und `common/src/test/resources/schema/vN.json` mit allen neuen Feldern anlegen. Alte `vN.json` nie ändern. Danach `./gradlew :common:test -Dmygui.golden.update=true` ausführen und die Änderungen in `schema/expected/` prüfen, bevor sie eingecheckt werden.

**Eine Nachricht kommt dazu:** `ProtocolContractTest`, `PermissionMatrixTest` und `ProtocolFuzzTest.SERVERBOUND` schlagen fehl, bis sie eingetragen ist. Bricht sie alte Clients, muss `Protocol.VERSION` steigen.

**Der Bildvergleich schlägt an:** `MyGuiE2E.paintedElementsLookTheSame` vergleicht mit `client-mc26/src/gametest/resources/templates/painted_elements.png`. Das neue Bild liegt unter `client-mc26/build/run/clientGameTest/screenshots`. War die Änderung gewollt, die Referenz löschen. Der nächste Lauf legt sie neu an, danach das Bild ansehen. Die Referenz stammt von einem Rechner mit bestimmter Grafikkarte; auf anderer Hardware kann der Vergleich anschlagen.

**Ein Fehler wird behoben:** Zuerst ein Test, der ihn zeigt, dann der Fix.

## Handprüfliste

Das prüft kein Test, das muss jemand ansehen:

- Editor bedienen: Ziehen, Einrasten, Größe ändern, Rückgängig mit der Maus, Inspector, Vorschau, Farbwähler.
- Lange deutsche Texte passen in Knöpfe und Inspector.
- Animationen, Toasts und Designs sehen richtig aus. Der Bildvergleich deckt nur eine Szene mit einfachen Elementen ab.
- Bild-Konverter im Spiel: Datei wählen, Vorschau, Hochladen.
- Mod Menu zeigt den Einstellungseintrag.
- PlaceholderAPI und `/mygui`-Befehle aus dem Spiel. Smoke sendet die Befehle nur über die Konsole und prüft nur, dass nichts abstürzt.
- Verhalten mit mehreren Spielern gleichzeitig. Die Tests arbeiten mit einem Spieler.

## Bewusst nicht getestet

- Zeichencode von `EditorScreen` und `GuiPainter` außerhalb von E2E und Bildvergleich.
- Lasttests. Zugriffe von mehreren Threads laufen nur über synchronisierte Stores und werden nicht gezielt getestet.
- Ein feindlicher Server. Der Client vertraut dem Server, mit dem er verbunden ist.
