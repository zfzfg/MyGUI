# Prompt: MyGUI – Fabric-Server-Adapter vollständig bauen

> **Status: zurückgestellt.**
> - **Bewertung (2026-12-06): weiter zurückgestellt, und der Text ist veraltet.** Der Nutzen ist echt (Editor im Einzelspieler, Fabric-Server), aber der Text stammt aus der Zeit von Protokoll 1 (heute 7). Es fehlen unter anderem die Befehle `info`, `access`, `versions`, `view`, `release`, `dev`, `look`, `alias`, `bind`, `clear`, `key` und `keys` mit ihren Rechten, `config.yml` (`papi`, `server-name`, `keys`, `providers`), `server.json`, `PlatformBridge.runOnMain`, Gegenstand-Bindungen über einen Rechtsklick-Hook und die Plugin-API, die bei Paper über den `ServicesManager` läuft und auf Fabric eine eigene Entsprechung braucht. Vor einem Start den Text gegen `MyGuiCommand`, `MyGuiPlugin` und `PlatformBridge` neu schreiben.
> - Hauptziel des Projekts sind die aktuellen und kommenden Minecraft-Versionen.
> - Dieser Adapter hat niedrige Priorität und wird nur umgesetzt, wenn der Maintainer es ausdrücklich verlangt.
> - Prüfe vor dem Start, ob sich Versionen und APIs inzwischen geändert haben. `gradle.properties` und `AGENTS.md` haben Vorrang vor diesem Text.

Du arbeitest im Repository `MyGUI` (Pfad: `C:\Users\zfzfg\Documents\HammerMegaProjekte\selfmadePlugins\MyGUI`). Baue den **Fabric-Server-Adapter vollständig**: eine Fabric-Server-Variante, die dieselbe Server-Logik wie das Paper-Plugin nutzt. Danach muss der unveränderte MyGUI-Client-Mod mit einem Fabric-Server genauso funktionieren wie mit Paper.

## Zuerst lesen

1. `AGENTS.md`: Regeln für dieses Repo. Sie gelten verbindlich: Code, Kommentare und Commit-Messages auf Englisch, jeder sichtbare Text über Übersetzungen, Sicherheitsregeln, Git-Regeln.
2. `docs/ARCHITEKTUR.md`: Protokoll, Datenmodell, Sicherheitskonzept. Der Fabric-Server ist dort nur als zurückgestellte Option beschrieben.
3. Den bestehenden Paper-Adapter als Vorlage:
   - `server-paper/src/main/java/io/zfzfg/mygui/paper/` (`MyGuiPlugin`, `PaperBridge`, `MyGuiCommand`, `Messages`)
   - `server-paper/src/main/resources/` (`plugin.yml`, `actions.yml`, `messages_*.properties`)
4. Den Kern, den du **nicht** verdoppeln darfst:
   - `server-core/` (`MyGuiServer`, `PlatformBridge`, `ActionWhitelist`, `Permissions`, Stores)
   - `common/` (Protokoll, Modell, Validator)
5. Die Netzwerk-Seite des Clients:
   - `client-mc26/src/main/java/io/zfzfg/mygui/client/net/MainPayload.java`
   - `client-mc26/src/main/java/io/zfzfg/mygui/client/MyGuiClient.java`

## Ziel

Ein neues Gradle-Modul `server-fabric` für **dieselbe Minecraft-Version wie `client-mc26`**, mit Java 25. Die Versionen von Minecraft, Fabric Loader und Fabric API stehen in `gradle.properties`; beim Schreiben dieses Prompts waren es 26.3, 0.20.1 und 0.165.0+26.3.

Das Modul ist ein dünner Adapter: Es implementiert `PlatformBridge` und leitet Join, Quit, Pakete und Befehle an `MyGuiServer` weiter. Die Logik bleibt in `server-core`. Wenn du dort etwas brauchst, erweitere den Kern plattformneutral, sodass auch Paper davon profitiert. Kopiere nichts.

## Anforderungen

### 1. Build

- `settings.gradle`: `server-fabric` aufnehmen (der Kommentar „Deferred … server-fabric“ ist schon da).
- `server-fabric/build.gradle`:
  - Loom wie in `client-mc26/build.gradle`.
  - `common` und `server-core` direkt in die Jar packen, wie dort.
  - Jar-Name `MyGUI-Fabric-Server-<version>.jar`.
  - `copyJarToProjectDir` nach `dist/`.
- `fabric.mod.json`:
  - Eigene Mod-ID `mygui_server`, damit sie nicht mit dem Client-Mod `mygui` kollidiert.
  - Entrypoint `main`, `environment: "*"` (siehe Abschnitt 7).
- `build_all.bat`: Die Fabric-Server-Jar zusätzlich nach `JARS\Server\` kopieren und in der Übersicht ausgeben.
- Der Task `checkLang` im Root-`build.gradle` muss auch die Sprachdateien des Fabric-Servers prüfen, falls du eigene anlegst.

### 2. Netzwerk

- Gleicher Kanal `mygui:main` und gleiches Byte-Format wie bei Paper: rohe Bytes ohne Längenpräfix, siehe `MainPayload.CODEC`. **Das Protokoll (`Protocol.VERSION = 1`) bleibt unverändert.** Der Client darf nicht angepasst werden müssen.
- Payload-Typ für beide Richtungen registrieren: `PayloadTypeRegistry.serverboundPlay()` / `clientboundPlay()`.
- Empfang mit `ServerPlayNetworking.registerGlobalReceiver`. Prüfe, ob der Handler in 26.3 auf dem Server-Thread läuft. Wenn nicht, mit `server.execute(...)` dorthin wechseln. Der Kern erwartet den Hauptthread.
- Join und Quit über `ServerPlayConnectionEvents.JOIN` / `DISCONNECT` an `onJoin` / `onQuit`.
- Senden mit `ServerPlayNetworking.send(player, new Payload(bytes))`.
- **Wichtige Falle:** Der Client-Mod registriert denselben Payload-Typ schon. Wenn beide Mods in einer Instanz geladen sind (Einzelspieler oder LAN, siehe Abschnitt 7), wirft Fabric bei doppelter Registrierung eine Exception. Löse das sauber, zum Beispiel:
  - ein kleines gemeinsames Fabric-Modul mit der Payload-Klasse und einer einmaligen Registrierung, das beide Mods bündeln,
  - oder eine geprüfte Registrierung, die einen vorhandenen Typ erkennt.

  Teste, dass Client-Mod und Server-Mod zusammen starten.
- Auf Fabric gibt es keine Paper-Falle mit verworfenen Kanälen. Prüfe trotzdem mit `ServerPlayNetworking.canSend`, dass Antworten ankommen, und protokolliere einmalig, falls nicht.

### 3. PlatformBridge (`FabricBridge`)

- `serverType()` liefert `Protocol.SERVER_FABRIC`.
- **Permissions:**
  - Fabric API 26.3 enthält `fabric-permission-api-v1` (steht in der Mod-Liste des Clients). Prüfe mit `javap` im Gradle-Cache, wie die API aussieht, und nutze sie.
  - Fallback ohne Permissions-Mod über OP-Stufen:

    | Recht | OP-Stufe |
    |---|---|
    | `mygui.creator`, `mygui.admin` | ≥ 2 |
    | `mygui.use.*`, `mygui.customize` | 0 |
    | `permission` eines Whitelist-Eintrags | ≥ 2 |

  - LuckPerms für Fabric muss über diese API funktionieren, ohne direkte Abhängigkeit.
- **Befehle ausführen:**
  - Als Konsole über die Befehls-API des Servers mit einer Konsolen-Quelle.
  - Als Spieler über die Befehlsquelle des Spielers.
  - Prüfe die genauen Methoden in 26.3 mit `javap` und rate nicht.
- `name()`, `logger()` (SLF4J auf `java.util.logging.Logger` abbilden oder `PlatformBridge` plattformneutral erweitern, nicht beides).
- `message()` sendet Chat-Text in der Sprache des Spielers (Abschnitt 5).

### 4. Konfiguration und Daten

- Datenordner `config/mygui/` mit `guis/`, `textures/` und `players/`. Das ist dasselbe Layout wie bei Paper, die Stores in `server-core` kümmern sich darum.
- **Whitelist:** Auf Fabric gibt es kein YAML. Nutze `config/mygui/actions.json` mit derselben Bedeutung wie `actions.yml`: Name → `command`, `as` (`console`/`player`), optional `permission`. Lege beim ersten Start eine kommentierte Beispieldatei an. Da JSON keine Kommentare kennt, schreibe die Erklärung ins Feld `"_readme"` oder in eine `README.txt` daneben.
  - Der Parser kommt in `server-core`, als reine Funktion mit Unit-Test.
  - Ungültige Einträge werden wie bei Paper übersprungen und gemeldet.

### 5. Befehl `/mygui` und Texte

- Brigadier über `CommandRegistrationCallback`, mit denselben Unterbefehlen, Rechten und Tab-Vervollständigung wie Paper: `open <gui> [spieler]`, `edit [gui]`, `list`, `close [spieler]`, `reset <spieler> [gui]`, `reload`. Alias `/gui`. GUI-IDs und Spielernamen werden vorgeschlagen.
- **Chat-Texte:** Spieler ohne Mod bekommen keine Client-Übersetzung. Nutze deshalb dieselben Schlüssel wie `messages_en/de.properties` von Paper und wähle die Sprache nach der Client-Sprache des Spielers (`clientInformation()` oder ähnlich, prüfen).
  - Die Paper-Texte nutzen MiniMessage-Tags (`<gray>`, `<white>`, `<green>`, `<yellow>`, `<red>`, `<dark_gray>`, `\<` als Escape). Auf Fabric gibt es kein Adventure.
  - Baue in `server-fabric` einen kleinen Renderer für genau diese Tags, der vanilla `Component`s mit Farben erzeugt. Teste ihn als reine Funktion; den Tag-Parser in `server-core` legen, falls er MC-frei bleiben kann.
  - Vermeide doppelte Sprachdateien. Verschiebe die `messages_*.properties` am besten in ein gemeinsames Ressourcenverzeichnis (zum Beispiel `server-core/src/main/resources/`), das beide Adapter bündeln. Passe `checkLang` und `Messages` von Paper entsprechend an.

### 6. Sicherheit

Alle Regeln aus `AGENTS.md` und `ARCHITEKTUR.md` gelten unverändert. Die Prüfungen sitzen im Kern; der Adapter darf sie nicht umgehen. Insbesondere:
- Bei jeder Editor-Anfrage das Creator-Recht neu prüfen (das macht `MyGuiServer`).
- Pakete nie ungeprüft verarbeiten.
- Befehle nur aus der Whitelist ausführen.
- `%player%` ist der einzige Platzhalter.

### 7. Einzelspieler und LAN (gewünscht)

Mit `environment: "*"` kann der Server-Mod auch im Client installiert sein. Der integrierte Server hat dann MyGUI, und der Editor funktioniert im Einzelspieler, was bisher nicht ging.
- Der Welt-Besitzer mit erlaubten Cheats hat OP-Stufe 4 und ist damit Creator.
- Prüfe, dass Client-Mod und Server-Mod zusammen starten (siehe die Falle in Abschnitt 2).
- Nichts darf doppelt registriert werden, und es darf keine Endlosschleife zwischen Client und integriertem Server entstehen.
- Dokumentiere im README, wie man MyGUI im Einzelspieler nutzt.

### 8. Tests

- `./gradlew build` muss grün sein, inklusive `checkLang`.
- Neue reine Logik bekommt JUnit-Tests im passenden Kernmodul: Whitelist-JSON-Parser, MiniMessage-Subset-Renderer und eine eventuelle Rechte-Abbildung auf OP-Stufen.
- Die bestehenden Tests (`CommonTest`, `MyGuiServerTest`, `ClientCoreTest`) dürfen nicht kaputtgehen.
- **Rauchtest dedizierter Server:**
  - Mit Loom `runServer` oder einem frisch erzeugten Fabric-Server in einem temporären Ordner starten, nie in `../Plugins/server`.
  - Prüfen: Mod lädt, `config/mygui/actions.json` wird angelegt, `mygui reload` und `mygui list` über die Konsole liefern die erwarteten Texte, `stop` beendet sauber.
  - Die Log-Zeilen gehören in deinen Abschlussbericht.
- **Test im Spiel:** Das kann nur der Maintainer. Schreib eine kurze Checkliste:
  1. Client mit Mod betritt den Fabric-Server.
  2. Im Client-Log steht „MyGUI-Server erkannt: fabric“.
  3. `/mygui edit` öffnet den Editor, eine GUI aus Vorlage speichern.
  4. Ein Bild hochladen.
  5. `/mygui open <id>`, einen Knopf mit Whitelist-Aktion klicken.
  6. Rechtsklick-Farbanpassung ausprobieren.
  7. Ohne OP prüfen, dass Editor-Pakete abgelehnt werden.
  8. Einzelspieler mit beiden Mods.

### 9. Doku

- `docs/ARCHITEKTUR.md`: Den Fabric-Server-Adapter von „zurückgestellt“ auf „umgesetzt“ ändern und beschreiben (Modul, Permissions-Abbildung, `actions.json`, Einzelspieler). Dazu Risiken und Unterschiede zu Paper.
- `README.md`: Installation auf Fabric-Servern, Datenordner, `actions.json`-Beispiel, Rechte und OP-Fallback, Einzelspieler.
- `AGENTS.md`: Repository-Layout und Build-Abschnitt um `server-fabric` ergänzen, den Hinweis „Fabric server adapter is deferred“ anpassen.
- `README.md`: Den Hinweis auf den zurückgestellten Fabric-Server entfernen.

## Grenzen

- Keine Protokoll- oder Schema-Änderung, außer sie ist zwingend nötig. Dann `Protocol.VERSION` bzw. `GuiDefinition.SCHEMA` nach den Regeln in `AGENTS.md` anpassen und begründen.
- Keine neuen externen Abhängigkeiten. Fabric API ist erlaubt, Adventure, LuckPerms-API und SnakeYAML nicht.
- Java 25 überall. `common`, `server-core` und `client-common` bleiben ohne Minecraft-, Fabric- und Bukkit-Importe.
- Rate bei 26.x-APIs nicht. Prüfe Signaturen mit `javap` in `~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/` bzw. in den Fabric-API-Jars unter `~/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/`. Hinweise zu 26.x stehen in `AGENTS.md`.
- Commit nur, wenn der Maintainer darum bittet, und dann mit englischer Commit-Message nach `AGENTS.md`.

## Abschlussbericht

Antworte dem Maintainer auf Deutsch, kurz und vollständig:
- Was gebaut wurde, mit Liste der Dateien.
- Getroffene Entscheidungen samt Begründung (Payload-Registrierung, Permissions-API, Ort der Sprachdateien).
- Ergebnis von `./gradlew build` mit Testanzahl.
- Log-Auszug des Rauchtests.
- Was nur kompiliert bzw. unit-getestet ist und noch im Spiel geprüft werden muss.
- Die Checkliste für den Test im Spiel.
- Offene Punkte.
