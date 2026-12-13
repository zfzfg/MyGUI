# Tests und Qualitätsversprechen

Dieses Dokument legt fest, was MyGUI zusichert und welcher Test das jeweils belegt. Was kein Test abdeckt, steht in der Handprüfliste.

## Das Versprechen

| # | Aussage | Beleg |
|---|---|---|
| Q1 | Kein Client-Paket kann den Server-Ablauf stören oder eine Exception nach außen tragen. | `HostileInputTest`, `ProtocolFuzzTest`, `PayloadSafetyTest`, `TextureStoreTest`, `TextureRequestTest` |
| Q2 | Ohne Rechte ändert keine Anfrage etwas, und Spieler sehen nie Befehle, Templates, Rechte-Nodes oder Links. | `PermissionMatrixTest`, `ProtocolFuzzTest.withoutRightsNoFileChanges`, `PlayerViewLeakTest`, `MyGuiE2E.rightsAreCheckedOnTheServer` |
| Q2a | Ein Eingabewert erreicht einen Befehl nur geprüft und neu geschrieben. Freitext nie, auch nicht aus von Hand geänderten Dateien. Ein geweitetes Feld verlangt die Rechte erneut. | `InputRulesTest`, `InputClickTest`, `ValidatorRulesTest`, `MyGuiE2E.inputReachesTheCommand` |
| Q2b | Ein Plugin bekommt nur geprüfte Klicks. Parameter setzt nur der Server, `{param.…}` und `{ext:…}` erreichen keinen Befehl, und `visible: false` ist nicht klickbar. Fehler eines Plugins bleiben beim Plugin. | `PluginApiTest`, `BindTest`, `CallActionTest`, `DynamicListTest`, `MyGuiE2E.pluginGui` |
| Q2c | Ein Plugin-Update behält nur freigegebene Admin-Änderungen, und gesperrte Änderungen lassen sich nicht speichern. | `ProvidedGuiMergeTest`, `ProvidedGuiTest`, `EditLocksTest` |
| Q2d | Ein Design für einen Spieler oder als Server-Standard ändert die GUI-Datei nicht. Ohne Recht bleibt der Editor zu, ein Alias öffnet keine fremde Id über `open_gui`. | `LookTest`, `SkinOverrideTest` |
| Q2e | Eine Menütaste öffnet nur ein veröffentlichtes Menü, und das Recht gilt beim Drücken erneut. Eine eigene Taste ohne Servertaste öffnet nur mit `keys.allow-player-binds` und nur, was `/mygui open` für den Spieler öffnen würde. Die persönliche Taste gewinnt, „aus“ bleibt aus, eine Vanilla-Kollision löst ohne `force` nicht aus. | `MenuKeyTest`, `MenuKeyPlanTest`, `MenuKeyServerTest`, `PermissionMatrixTest` (`keys.set` und `keys.clear` brauchen `mygui.manage`, `keys.list` und `keys.activate` nur den Handshake) |
| Q3 | Eine defekte Datei betrifft nur sich selbst. Sie legt das Plugin nicht lahm und überschreibt keine Daten. | `StoreFilesTest`, `SmallStoresTest`, `VersionStoreTest`, `NullSafetyTest`, `MenuKeyServerTest`, Smoke-Lauf „damaged data“ |
| Q4 | Ein Absturz oder IO-Fehler beim Speichern verliert keine Daten und hinterlässt einen konsistenten Stand. | `VersionStoreTest` (fehlgeschlagener Publish, Index-Schreibfehler, Absturz zwischen den Schritten, verwaiste `.tmp`-Dateien), `SmallStoresTest` (`aFailedAccessSaveLeavesMemoryAtTheOldRule`, `aFailedLookSaveLeavesMemoryAtTheOldLook`, `aFailedItemBindLeavesMemoryAtTheOldBinding`, `aFailedKeyBindLeavesMemoryAtTheOldBinding`), `StoreFilesTest` (`aFailedGuiSaveLeavesMemoryAtTheOldGui`) |
| Q5 | Jedes je gespeicherte GUI bleibt nach Updates ladbar und sieht gleich aus. | `SchemaGoldenTest`, `DataUpgradeTest` |
| Q6 | Alte Clients werden sauber abgelehnt, das Protokoll ändert sich nicht versehentlich. | `ProtocolContractTest`, `DataUpgradeTest.anOldClientIsToldSoAndGetsNoFurther` |
| Q7 | Editor-Aktionen lassen sich immer rückgängig machen und erzeugen keine ungültigen Zustände. | `EditorStateModelTest`, `ClientCoreTest`, `ValueCatalogTest` |
| Q8 | Plugin und Mod starten und funktionieren zusammen auf der echten Zielversion. | `run.ps1 smoke`, `run.ps1 e2e-full` |
| Q8a | Ein fremdes Plugin lädt die API über Plugin-Grenzen, läuft auch ohne MyGUI, und beim Deaktivieren verschwinden seine Registrierungen. | `test-env/sample-plugin` mit `run.ps1 smoke` („plugin disabled“, „without MyGUI“) und `MyGuiE2E.pluginGui` |
| Q9 | Jeder sichtbare Text ist in beiden Sprachen vorhanden, Platzhalter stimmen überein. | `checkLang` (alle wörtlichen Schlüssel), `ElementDefaultsTest` (Default-Text jedes Elementtyps mit Text und alle zur Laufzeit gebauten Schlüssel aus ihren Domänen: Elementnamen und -Tipps, Aktionsarten, Animations-Presets, Varianten, Stapelrichtungen, Eingabeformate, Bind-Felder, Editor-Farbpaletten, Designs und Design-Gruppen, `when_denied`-Werte und Vorlagen) |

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

Die CI liegt in `.github/workflows/build.yml` (Job `build`, Ubuntu, 30 Minuten Zeitlimit, Token nur mit Leserechten): Sie startet bei jedem Push auf `main` oder `mygui-local` und bei jedem Pull Request. Nach dem Auschecken richtet sie JDK 25 (Temurin) und Gradle ein, macht `gradlew` ausführbar und führt `./gradlew build --console=plain` aus. Der Build baut alle Module (`api`, `common`, `server-core`, `server-paper`, `client-common`, `client-mc26`, `testkit` und das Beispiel-Plugin), führt die JUnit-Tests in `api`, `common`, `server-core`, `client-common`, `testkit`, `server-paper` und `sample-plugin` aus, prüft die Abdeckung der Kernmodule und `checkLang`. Danach lädt sie immer die Testberichte (`**/build/reports/tests/`) hoch und nach erfolgreichem Build die Jars aus `dist/*.jar`. Smoke, E2E und die Gametests laufen dort nicht; sie bleiben Teil von `release-check`.

## Abdeckung

Die Werte gelten je Modul und zählen nur Tests dieses Moduls. Die Grenzen stehen als `coverageFloor` in `build.gradle`. Sie werden angehoben und nie gesenkt.

| Modul | Zeilen vorher | Zeilen jetzt | Zweige vorher | Zweige jetzt |
|---|---|---|---|---|
| `common` | 70,9 % | 97,1 % | 49,6 % | 91,3 % |
| `server-core` | 78,7 % | 95,3 % | 57,5 % | 81,9 % |
| `client-common` | 78,0 % | 93,3 % | 60,2 % | 87,1 % |

`./gradlew coverageReport` zeigt die aktuellen Werte, die Details liegen in `<modul>/build/reports/jacoco/test/html`.

`server-paper` und `client-mc26` zählen nicht mit. Sie werden durch Smoke und E2E geprüft.

## Mutationstests

Ein einmaliger Lauf mit PIT prüft, ob die Tests einen absichtlich eingebauten Fehler bemerken. PIT ist kein Teil des Builds. Getestet wurden `GuiValidator`, `CommandText`, `ChunkAssembler`, `ListExpander`, `PlayerView` und `VersionStore`.

| Modul | Erkannte Fehler vorher | Erkannte Fehler jetzt |
|---|---|---|
| `common` | 79 % | 98 % |
| `server-core` | 65 % | 91 % |

Der Lauf lohnt sich wieder nach größeren Änderungen an diesen Klassen: `./gradlew --init-script test-env/pit.init.gradle :common:pitest :server-core:pitest --no-configuration-cache`. Der Bericht liegt in `<modul>/build/reports/pitest`.

## Das Beispiel-Plugin

`test-env/sample-plugin` ist das Beispiel aus [PLUGIN_API.md](PLUGIN_API.md) und zugleich Testobjekt. Nur `run.ps1` kopiert es auf die Wegwerf-Server, ausgeliefert wird es nicht.

- **Smoke:** Jeder Start prüft im Log, dass es den Dienst findet. `installGui` meldet beim ersten Start `INSTALLED`, danach `UNCHANGED`. „plugin disabled“ schaltet es zur Laufzeit ab und belegt, dass der Namensraum danach frei ist. „without MyGUI“ startet es ohne MyGUI.
- **E2E:** `MyGuiE2E.pluginGui` öffnet die GUI mit Parameter und prüft `{param.crate}`, die Liste dazu und dass `visible: false` den Spieler nicht erreicht. Der `call`-Klick muss Wert, gebundenen Schalter und gebundene Sichtbarkeit bei offener GUI ändern. Danach schaltet der Test das Plugin ab: Der Wert fällt auf den Platzhalter zurück, ein weiterer Klick erreicht den Handler nicht, und die Liste meldet `providerActive: false`.

## Häufige Aufgaben

**Mehr Fuzz-Durchläufe:** `./gradlew test --rerun-tasks -Dmygui.fuzz.runs=5000`. Der Standard ist 300. Jede Fehlermeldung nennt den Seed, damit sich ein Fund wiederholen lässt.

**Das Datenmodell ändert sich:** `GuiDefinition.SCHEMA` erhöhen, einen Schritt in `SchemaMigrator` ergänzen und `common/src/test/resources/schema/vN.json` mit allen neuen Feldern anlegen. Alte `vN.json` nie ändern. Danach `./gradlew :common:test -Dmygui.golden.update=true` ausführen und die Änderungen in `schema/expected/` prüfen, bevor sie eingecheckt werden.

**Eine Nachricht kommt dazu:** `ProtocolContractTest`, `PermissionMatrixTest` und `ProtocolFuzzTest.SERVERBOUND` schlagen fehl, bis sie eingetragen ist. Bricht sie alte Clients, muss `Protocol.VERSION` steigen.

**Der Bildvergleich schlägt an:** `MyGuiE2E.paintedElementsLookTheSame` vergleicht mit `client-mc26/src/gametest/resources/templates/painted_elements.png`. Das neue Bild liegt unter `client-mc26/build/run/clientGameTest/screenshots`. War die Änderung gewollt, die Referenz löschen. Der nächste Lauf legt sie neu an, danach das Bild ansehen. Die Referenz stammt von einem Rechner mit bestimmter Grafikkarte; auf anderer Hardware kann der Vergleich anschlagen.

**Ein Fehler wird behoben:** Zuerst ein Test, der ihn zeigt, dann der Fix.

## Handprüfliste

Das prüft kein Test, das muss jemand ansehen:

- Editor bedienen: Ziehen, Einrasten, Größe ändern, Rückgängig mit der Maus, Inspector, Vorschau, Farbwähler.
- Editor, Wertvorschläge im untersten Inspector-Feld: „{“ tippen zeigt alle Vorschläge vollständig auf dem Bildschirm über dem Feld und anklickbar, statt unten abgeschnitten zu bleiben; in höheren Feldern steht das Popup wie bisher unter dem Feld. Esc schließt, Eingabe und Tab übernehmen wie bisher. Die Platzierung (unter dem hohen Feld, über dem untersten Feld, Grenze `screenH-2`) prüft `MyGuiE2E.suggestPopupStaysOnScreen`; Anklicken und Tasten im Spiel von Hand ansehen.
- Neuer Fortschrittsbalken im Editor (Deutsch und Englisch): Er zeigt „Fortschritt“/„Progress“ statt des rohen Schlüssels `mygui.element.progress.default`, auch nach dem Speichern. Dass der Schlüssel in beiden Sprachen existiert, prüft `ElementDefaultsTest`; wie der Balken auf der Fläche aussieht, prüft kein Test.
- Entwurf-Banner im Editor bei kleinem Fenster: „Verwerfen“ fragt erst mit „Entwurf verwerfen“ / „Entwurf behalten“ nach. Abbrechen und Esc lassen Banner und Entwurf stehen, danach geht „Entwurf laden“ noch; erst der erste Knopf löscht den Entwurf.
- Bestätigungsdialoge mit der Tastatur bedienen: Eingabe bestätigt wie der erste Knopf (Verwerfen, Löschen, Freigeben), Esc bricht weiter ab. `MyGuiE2E.shortcuts` prüft die Eingabe am Verwerfen-Dialog.
- Bestätigungsdialog mit langem Text bei skalierter UI 640×360: Eine GUI mit vielen neuen Konsolen-Befehlen speichern fragt mit einer begrenzten Vorschau nach und nennt die ausgelassenen („und %s weitere“ / „and %s more“). Der Dialog bleibt vollständig auf dem Bildschirm, Titel und beide Knöpfe sind sichtbar und mit der Maus klickbar; ein kurzer Dialog sieht unverändert aus. Die Begrenzung prüfen `ClientCoreTest` (`consolePreview…`) und `ClientPiecesTest` (`DialogFit`), das Anklicken im Spiel prüft kein Test.
- Versionsgeschichte im Editor: Eine einzelne Version löschen fragt mit einem Dialog nach, dessen Text die Versionsnummer nennt („Version 7 wird gelöscht …“) statt nur den Titel zu wiederholen. `MyGuiE2E.versionDeleteNamesTheVersion` prüft das.
- Versionsgeschichte bei schmaler Breite (skalierte UI 480 und 640, etwa 1920×1080 mit Skalierung 4 und 3): Mit Creator-Rechten bleiben in Deutsch und Englisch alle Zeilenknöpfe („Ansehen“/„View“, „Wiederherstellen“/„Restore“, „Freigeben“/„Release“, „Löschen“/„Delete“) vollständig auf dem Bildschirm, ungekürzt und klickbar; sie stehen unter den Zeilentexten statt auf der Änderungszeile, sodass „FREIGEGEBEN“/„RELEASED“ und der Änderungszähler („… geändert, … Befehle neu“ / „… changed, … commands new“) nicht verdeckt werden, auch der lange deutsche Knopf „Wiederherstellen“ ist nicht abgeschnitten, und die Liste lässt sich bis zur letzten Zeile scrollen. Bei breiter Breite stehen die Knöpfe weiter in der gewohnten Zeile neben den Texten. Die Platzierung prüfen `VersionsRowLayoutTest`, das Anklicken im Spiel prüft kein Test.
- Rückgängig nach Auswahlwechsel über die Elementliste: Text von Element A ändern, in der Liste Element B wählen, Text von B ändern. Einmal Rückgängig macht nur die Änderung an B zurückgängig, A bleibt geändert; Wiederholen stellt Bs Änderung wieder her. Auch über die Tastatur umschalten (Tab) und im Spiel von Hand prüfen. `MyGuiE2E.fieldEditsUndoApart` prüft denselben Ablauf über die Elementliste.
- Rückgängig nach ungültiger Eingabe im Inspector: In einem frischen Zahlen- oder Farbelfeld nur einen ungültigen Wert tippen (zum Beispiel „-“ oder eine ungültige Hexfarbe), dann einmal Rückgängig drücken. Das macht die vorige echte Änderung zurückgängig, nicht einen leeren Schritt. Ungültig und danach gültig im selben Feld tippen: Einmal Rückgängig stellt den Wert von vor der Eingabe wieder her. `MyGuiE2E.invalidFieldEditLeavesNoUndoStep` prüft beides über das Zahlenfeld im Spiel.
- Persönliche Menütaste bei blockierter Datei: Ist `mygui-keys/<serverId>.json.tmp` ein Ordner, zeigt Umbelegen und „Server-Taste nutzen“ den Speicherfehler, aber die alte Taste bleibt aktiv und in der Liste; erst nach dem Freigeben speichert der nächste Versuch dauerhaft. `MyGuiE2E.menuKeyKeepsOldKeyWhenWriteFails` prüft Speicherstand und Datei bei blockiertem und freigegebenem Schreiben.
- Lange deutsche Texte passen in Knöpfe und Inspector.
- Design-Bildschirm (`/mygui look`): Liste herunterscrollen und im Suchfeld tippen — die Liste steht wieder sichtbar am Anfang statt leer zu bleiben. Fenster bei heruntergescrollter Liste vergrößern bleibt verankert.
- Design-Bildschirm (`/mygui look`), Fenstergröße ändern: Suchfilter tippen, dann mit Creator-Rechten die Aliasleiste oder eine Gruppenleiste (anlegen beziehungsweise umbenennen) öffnen und Text tippen, danach das Fenster vergrößern und wieder verkleinern. Der Filter und der Feldtext bleiben stehen, das Feld steht an der neuen Unterkante in seiner Leiste und lässt sich weiter tippen, und „Speichern“ nutzt den getippten Wert. Das prüft kein Test, im Spiel von Hand ansehen.
- GUI-Liste bei schmaler Breite (skalierte UI 640 und 683, etwa 1920×1080 mit Skalierung 3 und 1366×768 mit Skalierung 2): Mit Creator-, Manage- und Versionsrechten bleiben „Design“, „Öffnen“ oder „Freigegebene Felder“, „Duplizieren“, „Löschen“ oder „Zurücksetzen“, „Zugriff“ und „Versionen“ in jeder Zeile vollständig auf dem Bildschirm und klickbar, und „Versionen“/„Versions“ ist nicht abgeschnitten. Bei breiter Breite stehen die Knöpfe weiter in der gewohnten einen Zeile. Bei skalierter UI 480 (etwa 1920×1080 mit Skalierung 4) bleibt in geöffneter Zugriffsleiste auch das Rechtfeld vollständig auf dem Bildschirm: Es steht dann in der zweiten Leistenzeile links neben „Zugriff speichern“ statt rechts neben den Modus-Knöpfen, sein voller getippter Wert wird gespeichert, und ein langes Recht lässt sich mit sichtbarem Cursor tippen; bei breiter Breite steht das Feld unverändert in der ersten Zeile. Die Platzierung prüft `AccessBarLayoutTest`, Tippen, Cursor und Speichern im Spiel prüft kein Test.
- GUI-Liste, Esc in den Leisten: Mit offener Zugriffsleiste („Zugriff“ an einer Zeile) oder Duplikatleiste („Duplizieren“ an einer Zeile) schließt Esc nur die Leiste: Das getippte Feld für Berechtigung beziehungsweise neue Id verschwindet, Liste und Scrollposition bleiben stehen, und es wird nichts gespeichert oder dupliziert. Ein zweites Esc geht wie bisher zurück zum Editor; ohne offene Leiste geht schon das erste Esc wie bisher zurück. Das prüft kein Test, im Spiel von Hand ansehen.
- GUI-Liste, Fenstergröße ändern: Suchfilter tippen, dann die Zugriffsleiste öffnen und eine Berechtigung tippen beziehungsweise die Duplikatleiste öffnen und die neue Id ändern, danach das Fenster vergrößern und wieder verkleinern. Der Filter und der Feldtext bleiben stehen, das Feld steht an der neuen Unterkante in seiner Leiste und lässt sich weiter tippen, und „Speichern“ beziehungsweise „Duplizieren“ nutzt den getippten Wert. Das prüft kein Test, im Spiel von Hand ansehen.
- Editor-Startbildschirm, Fenstergröße ändern und zur GUI-Liste: Eine eigene Id tippen, dann das Fenster vergrößern und wieder verkleinern sowie über „GUI-Liste“ zur Liste und zurück wechseln. Die getippte Id bleibt stehen, der Hinweis auf ungültig oder belegt folgt der getippten Id, und ein unberührtes Feld zeigt weiter den Vorschlag; über „Neu“ aus einem geöffneten GUI zurück startet das Feld wieder mit dem Vorschlag. Das prüft kein Test, im Spiel von Hand ansehen.
- Editor-Einstellungen, Fenstergröße ändern und Farbschema: Eine ungültige Arbeitsflächen-Farbe tippen (roter Text), dann das Fenster vergrößern und wieder verkleinern sowie eine Farbschema-Kachel anklicken. Der getippte Text bleibt mit roter Farbe stehen und lässt sich weiter korrigieren; eine gültige Farbe wird wie bisher gespeichert, ein geleertes Feld und „Schema“ zeigen weiter die Schema-Farbe, und Farbwahl über die Farbfläche beziehungsweise „Auf Standard zurücksetzen“ ersetzt den getippten Text wie bisher. Das prüft kein Test, im Spiel von Hand ansehen.
- Editor-Einstellungen, GUI-Design mit Tastatur und Mausrad wählen: „GUI-Design“ anklicken, das Mausrad scrollt die Liste (auch bis zu den Designs unter den ersten zehn Zeilen), Pfeiltasten oben und unten bewegen die Auswahl, Eingabe übernimmt und schließt, Esc schließt ohne Änderung. Scrollen, Pfeiltasten und Übernahme prüft `MyGuiE2E.settingsSkinPopupUsesKeyboardAndWheel`; Anklicken einzelner Zeilen und Esc im Spiel von Hand ansehen.
- Design-Bildschirm (`/mygui look`) bei schmaler Breite (skalierte UI 480 und 640, etwa 1920×1080 mit Skalierung 4 und 3): Mit Creator-Rechten bleiben in jeder Zeile „Für mich setzen“, bei eigenem Design auch „Server-Design verwenden“, dazu „Für alle setzen“, „Alias setzen“ und „Gruppe setzen“ vollständig auf dem Bildschirm und klickbar; bei 480 stehen sie unter dem Zeilentext in einer eigenen Zeile, und die Liste lässt sich bis zur letzten Zeile scrollen. Bei breiter Breite (640) stehen die Knöpfe weiter in der gewohnten einen Zeile neben dem Text.
- Spieler-GUI, Knopf oben rechts (skalierte UI 640, GUI füllt die Breite): Ein klickbarer Knopf in der oberen rechten Ecke der GUI löst aus, nicht „Designs“; ein Rechtsklick dort öffnet wie sonst wo die Farbanpassung. Liegt in der Ecke kein klickbares Element, öffnet ein Klick weiter „Designs“. Der Tooltip zeigt das Ziel unter der Maus: über dem Element dessen Tooltip, sonst den Design-Tipp. Das prüft kein Test, im Spiel von Hand ansehen.
- Editor-Werkzeugleiste bei schmaler Breite (skalierte UI 480 und 640, etwa 1920×1080 mit Skalierung 4 und 3): Mit Versionsrechten bleiben in Deutsch und Englisch alle Knöpfe der Werkzeugleiste vollständig auf dem Bildschirm und klickbar, auch „Versionen"/„Versions", „Befehle"/„Commands" und das Zahnrad; sie brechen in eine zweite Zeile um, statt unter dem „Schließen"/„Close"-Knopf zu verschwinden oder abgeschnitten zu werden, und Arbeitsfläche sowie Seitenleisten rücken mit nach unten, damit nichts überdeckt wird. Bei breiter Breite steht die Werkzeugleiste weiter in der gewohnten einen Zeile. Die Bruchstellen prüfen `ToolbarLayoutTest`, das Anklicken im Spiel prüft kein Test.
- Animationen, Toasts und Designs sehen richtig aus. Der Bildvergleich deckt nur eine Szene mit einfachen Elementen ab.
- Toasts nach einem Uhrzeitsprung zurück: Systemuhr kurz zurückstellen, während ein Toast sichtbar ist. Der Toast verschwindet sofort, statt unsichtbar im Stapel zu bleiben, bis die Uhr wieder aufholt; ein neuer Toast blendet danach normal ein und läuft nach der üblichen Zeit aus wie bisher. Das prüft kein Test, im Spiel von Hand ansehen.
- Toasts mit „Bewegung reduzieren“: Die Option in den Editor-Einstellungen (Zahnrad) einschalten, einen Toast auslösen (etwa eine ungültige Id beim Start): Der Toast blendet nur ein und gleitet nicht die 12 px über 150 ms hoch; Option aus lässt ihn wie bisher gleiten. Umschalten wirkt sofort, ohne Neustart, und gilt auch nach dem Laden der gespeicherten Einstellung. Dass Laden und Umschalten die Toast-Bewegung erreichen, prüft `MyGuiE2E.toastSlideFollowsReduceMotionSetting`; das Gleiten selbst im Spiel von Hand ansehen.
- Bild-Konverter im Spiel: Datei wählen, Vorschau, Hochladen. Mit mehr als 30 Dateien in `mygui-images` (mehr als eine Bildschirmseite): Das Mausrad über der Dateiliste scrollt bis zur letzten Datei, der Scrollbalken rechts zeigt die Lage an, und auch die letzten Zeilen sind anklickbar; die gewählte Datei bleibt markiert. Fenster höher und wieder niedriger ziehen: dieselben Dateien bleiben sichtbar, an den gültigen Bereich geklemmt, und die gewählte Datei bleibt markiert. Erst „Aktualisieren“ bringt die Liste wieder nach oben, und das Mausrad über der Vorschau zoomt weiter wie bisher (Popup-Scrollen unverändert). Die Klemmung an Anfang und Ende sowie bei schrumpfender Liste prüft `ClientPiecesTest` (`RowScroll…`), das Scrollen und Anklicken im Spiel prüft kein Test.
- Bild-Konverter bei schmaler Breite (skalierte UI 480 und 640, etwa 1920×1080 mit Skalierung 4 und 3): Mit Ausgabe 256 (und 128 bei 480) bleiben beide Ergebnis-Vorschauen vollständig in der mittleren Spalte; Bibliothek links und Einstellungen rechts bleiben sichtbar und klickbar. Bei 16 bis 64 sehen die Vorschauen unverändert aus. Spaltenmaße, Größen und Skalierungen prüfen `ConverterPreviewFitTest`, Zeichnen und Klicken im Spiel prüft kein Test.
- Bilder mitnehmen: eine GUI mit eigenem Bild auf einem Server exportieren, auf einem zweiten importieren und speichern. Der Toast nennt die Zahl der Bilder, danach kommt die normale Speichermeldung, und das Bild ist im Spiel zu sehen. Welche Hashes nachgeladen werden und wie ein neuer Hash in die GUI kommt, prüft `TextureCarryTest`; den Ablauf im Editor prüft kein Test.
- Bilder mitnehmen nach einem Uhrzeitsprung zurück: Eine GUI mit mehreren Bildern speichern, die der Server noch nicht hat und die dieser Client im Cache hat, sodass der Editor sie nacheinander hochlädt (etwa eines pro Sekunde). Währenddessen die Systemuhr um zum Beispiel eine Stunde zurückstellen. Die übrigen Bilder gehen weiter etwa eines pro Sekunde hoch, und das Speichern endet wie sonst, statt erst zu warten, bis die Uhr wieder aufholt. Ohne den Sprung bleibt der Takt unverändert. Das prüft kein Test, im Spiel von Hand ansehen.
- Editor nach einem Uhrzeitsprung zurück: Systemuhr kurz zurückstellen und im Editor ein Element mit den Pfeiltasten verschieben — der erste Stoß nach dem Sprung bildet einen eigenen Undo-Schritt (Rückgängig bringt nur ihn zurück, nicht die Stöße davor); in der Ebenenliste dieselbe Zeile anklicken — sie gilt nicht als Doppelklick (kein Fokus aufs Id-Feld); eine gesperrte Änderung auslösen (etwa ein Plugin-Element verschieben) — die Sperr-Warnung erscheint sofort wieder, statt erst, wenn die Uhr wieder aufholt. Ohne den Sprung bleiben die Takte unverändert (800 ms Stoß-Gruppierung, 350 ms Doppelklick, 2 s Warn-Drossel). Das prüft kein Test, im Spiel von Hand ansehen.
- GUI-Export bei blockierter Temp-Datei: Eine GUI nach `mygui-exports/<id>.json` exportieren, dann `mygui-exports/<id>.json.tmp` als Ordner anlegen, die GUI ändern und erneut exportieren. Der zweite Export zeigt den Fehler und die erste Exportdatei bleibt unverändert erhalten; nach dem Entfernen des Ordners ersetzt der nächste Export die Datei und zeigt die Erfolgsmeldung wie bisher. `MyGuiE2E.guiExportKeepsOldFileWhenTempBlocked` prüft, dass die erste Datei erhalten bleibt und der Export nach dem Entfernen des Ordners sie ersetzt; Fehler- und Erfolgsmeldung im Spiel von Hand ansehen.
- Defekte Textur: Eine GUI, deren Bilddatei auf dem Server kein PNG ist, aber zum Hash passt (etwa eine von Hand bearbeitete Datei), zeigt nur den Platzhalter; der Client fordert das Bild nicht immer wieder an und liest es nicht jeden Frame neu, und die Warnung „Could not load texture …“ steht nur einmal im Log, bis man den Server verlässt und neu joint. `MyGuiE2E.brokenTexture` prüft die gemerkten Hashes und dass keine neue Anfrage entsteht; Log und Platzhalter im Bild prüft kein Test.
- Mod Menu zeigt den Einstellungseintrag.
- PlaceholderAPI und `/mygui`-Befehle aus dem Spiel. Smoke sendet die Befehle nur über die Konsole und prüft nur, dass nichts abstürzt.
- Verhalten mit mehreren Spielern im Spiel. `TwoPlayersTest` prüft nur den Kern mit zwei Sitzungen, nicht den echten Server.
- Aussehen von `selected`, Varianten und `progress` in allen Designs, die Hervorhebung von `highlightDirty`, das „…“ bei langen deutschen Texten. `MyGuiE2E.statesOnOpen` prüft nur, was beim Client ankommt, nicht wie es aussieht. `run.ps1 render` macht schnell ein Bild davon.
- Editor: neue Inspector-Felder (Stapel, Variante, feste Plätze, Dialogtexte), Mitglieder eines Stapels ziehen, Update-Hinweis beim Öffnen einer Plugin-GUI.
- Plugin-GUIs im Editor: Schloss-Symbole und Hinweise, gesperrtes Element bewegen, eigenen Button in der Zone ergänzen, Plugin-Aktion aus der Liste wählen, „Zurücksetzen“.
- Plugin-Update mit echter Admin-Änderung im Spiel. Die Regeln selbst prüfen `ProvidedGuiMergeTest` und `ProvidedGuiTest`, der Lauf mit neuem Jar auf echtem Server ist nicht automatisiert.
- Plugin neu aktivieren ohne Server-Neustart. Getestet ist nur das Abschalten und der nächste Start.
- Menütasten im Spiel: Taste im Betreiber-Bildschirm setzen, neu joinen und prüfen, dass sie noch öffnet, persönlich umbelegen, neu joinen, ausschalten, Kollision mit dem Inventar und „Diese Taste trotzdem nutzen“, Taste bei fokussiertem Textfeld, noch einmal drücken zum Schließen, und `/mygui keys` ohne Mod. Die Aufzeichnung der Taste und der Steuerungs-Eintrag haben keinen automatischen Test; die Entscheidung des Ticks, welche Taste als gehalten gilt, prüft `MenuKeyPlanTest`.
- Menütasten im Editor: Eine GUI auf G, im Editor G drücken: nur das Raster schaltet um. Die Editor-Taste schließt den Editor, mit ungespeicherten Änderungen erst nach der Rückfrage. Designs über einer offenen GUI mit ihrer Taste schließen: die GUI ist wieder da und reagiert auf Klicks. In der Vorschau des Editors löst keine Menütaste aus. Mit deutscher Tastatur heißt die Taste rechts neben T „Z“, nicht „Y“.
- Menütasten, Feinheiten: Umschalt+R aufzeichnen (Umschalt allein bringt keine Meldung), E und eine schon vergebene Taste werden abgelehnt und der Bildschirm wartet weiter, die Servertaste noch einmal wählen setzt auf „Server“ zurück, „Gespeichert“ auf der Betreiber-Seite erst nach der Antwort, „G schließt“ beim ersten Öffnen per Taste und danach nicht mehr. Mit `keys.allow-player-binds: true`: „Menü hinzufügen“, Suche, eigene Taste nutzen, neu joinen, „Entfernen“, und nach dem Entzug des Zugriffs „Dieses Menü kannst du gerade nicht öffnen“.
- Menütasten, Taste halten und Modifikator tippen: Eine GUI auf G (ohne Modifikator) mit G öffnen, G gedrückt halten und Umschalt, Strg oder Alt drücken und wieder loslassen. Die GUI bleibt offen und öffnet sich nicht erneut; erst G loslassen und erneut drücken schließt sie wie bisher. Dasselbe mit einer Umschalt-Kombination: Umschalt+R drücken, Umschalt loslassen, R noch gedrückt halten, Umschalt wieder drücken und loslassen — auch das löst kein zweites Mal aus, erst R loslassen und die Kombination neu drücken. Im Editor: den Editor mit seiner Taste öffnen, die Taste gedrückt halten und einen Modifikator tippen und loslassen, während die Öffnungstaste noch gedrückt ist; der Editor bleibt offen und schließt auch bei der Wiederholung der noch gehaltenen Öffnungstaste nicht, erst das Loslassen und ein neuer Druck schließt wie bisher. Zwei Menüs auf derselben Taste (etwa eine Servertaste, die auch die eigene Taste eines Spielers für ein anderes Menü ist): einmal drücken öffnet nur das erste Menü, erst Loslassen und erneutes Drücken öffnet es wieder. Dass eine gehaltene Taste allein über die Haupttaste gehalten bleibt, prüfen `MenuKeyPlanTest` (`heldMenuKeyStaysHeldWhileItsMainKeyStaysDownEvenWhenModifiersChange`, `aChordFiresOnceWhenItsModifiersCompleteItAndStaysHeldAfterTheyLetGo`, `withoutFiringTheTickOnlyPrunesHeldKeys`, `onePressFiresOnlyTheFirstOfTwoRowsOnTheSameChord`); das Drücken im Spiel prüft kein Test.

## Bewusst nicht getestet

- Zeichencode von `EditorScreen` und `GuiPainter` außerhalb von E2E und Bildvergleich.
- Lasttests. Zugriffe von mehreren Threads laufen nur über synchronisierte Stores und werden nicht gezielt getestet.
- Ein feindlicher Server. Der Client vertraut dem Server, mit dem er verbunden ist.
