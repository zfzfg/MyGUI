# Prompt: GUI-Creator-System für Minecraft (Fabric-Mod + Paper + Fabric-Server)

Plane die Architektur und einen Umsetzungsfahrplan für ein Projekt, mit dem Server-Admins vollständig gestaltbare GUIs für Minecraft erstellen und Spielern anzeigen können.

## Zielbild

Das System besteht aus einem Client-Mod und zwei Server-Varianten, die dieselbe Kernlogik nutzen:

1. **Fabric-Mod (Client):** Ein einziger Mod für alle Spieler. Er enthält den Creator-Editor, den Bild-Konverter und den Renderer für GUIs, die der Server schickt. Der Creator-Editor wird nur freigeschaltet, wenn der Spieler auf dem Server die Creator-Permission hat. Ohne Permission sind Editor und Creator-Einträge unsichtbar und inaktiv.
2. **Paper-Plugin (Server):** Für Paper-Server. Phase 1.
3. **Fabric-Server-Mod (Server):** Für Fabric-Server. Phase 2. Fabric-Server können keine Paper-Plugins laden, deshalb braucht es eine eigene Server-Variante.

Die Hoheit über alle GUIs liegt beim Server. Der Client darf Ansichten und Eingaben schicken, aber jede Speicher- oder Änderungsanfrage prüft der Server erneut gegen die Permission. Die Permission-Anzeige im Client dient nur der Oberfläche.

## Architektur: gemeinsamer Kern, zwei Adapter

Die Server-Logik wird von Anfang an so gebaut, dass sie unabhängig von der Plattform ist:

- **Core-Modul (plattformunabhängig):** GUI-Datenmodell, JSON-Schema und Versionierung, Validierung, Speicherung der Definitionen und Texturen, Permission-Modell (abstrakt), Handshake-Logik, Button-Aktionen mit Whitelist.
- **Paper-Adapter:** Bukkit/Paper-API für Netzwerk (Custom Payloads), Befehlsausführung, Permissions (Paper-Permissions oder LuckPerms), Datenordner.
- **Fabric-Server-Adapter:** Fabric-API für Netzwerk (Custom Payloads), Befehlsausführung, Permissions (z. B. fabric-permissions-api oder LuckPerms für Fabric), Konfigurationsordner.

Der Client-Mod spricht mit beiden Servervarianten dasselbe Protokoll. Dadurch muss der Mod nur einmal gepflegt werden.

## Anforderungen

- **Button-Aktionen:** Admin-definierte Aktionen wie GUI wechseln, Befehl als Spieler ausführen oder Befehl als Konsole ausführen. Der Client bestimmt nie frei, welcher Befehl läuft. Der Server prüft jede Aktion gegen eine Whitelist und die Rechte des Spielers.
- **Gestaltung:** Position, Größe, Farbe, Schrift, Icon, Hintergrund und Hover-Zustände sind frei einstellbar.
- **Spieleranpassungen:** Nur Eigenschaften, die der Creator pro Element freigibt, zum Beispiel Farben. Die Speicherung der Spielerwerte (Client oder Server) ist zu klären. Empfehlung: serverseitig, damit Admins sie einsehen können.
- **Protokoll:** Versioniertes JSON-Schema für GUI-Definitionen. Handshake zwischen Mod und Server, der fehlende Mods, Versionsunterschiede, Serverart (Paper oder Fabric) und die Creator-Permission meldet. Übertragung über Custom Payloads mit einheitlichen Kanalnamen. Texturen gegebenenfalls in Chunks.
- **Bild-Konverter:** Läuft im Mod. Bilder werden in Minecraft-taugliche Texturen umgewandelt. Die bestehende HTML-Anwendung dient als Referenz für Größe, Palette und Format. Die fertigen PNG-Dateien werden über das Protokoll an den Server übertragen.
- **Texturverteilung:** Texturen werden über das Protokoll übertragen und lokal nach Hash gecached. Ein Resource Pack ist nicht vorgesehen. Begründe die Wahl und nenne die Nachteile.
- **Versionsstrategie:** Kern und versionsabhängige Teile trennen. Die Client-Version (26.1 bis 26.3 im MVP) wird so gekapselt, dass ältere Versionen (ab 1.21.11) später ergänzt werden können.

## Liefere

1. Gesamtarchitektur: Komponenten, Module, Datenfluss, Protokoll mit Beispiel-Payload.
2. Modulstruktur des Projekts (Core, Paper-Adapter, Fabric-Server-Adapter, Client-Mod) mit Build-Setup.
3. Datenmodell der GUI-Definition und der Spieleranpassungen mit JSON-Beispiel.
4. Sicherheitskonzept: Permissions, Validierung jeder Anfrage, Schutz vor manipulierten Paketen.
5. Begründung der Architektur mit gemeinsamem Kern, inklusive Alternativen (z. B. Architectury oder Multiloader-Template) und warum du dich dafür oder dagegen entscheidest.
6. Risiken: API-Änderungen zwischen 26.1 und 26.3, Unterschiede zwischen Paper und Fabric-Server, Rendering, Performance, Dateigrößen bei Texturen.
7. Fahrplan mit Phasen: Phase 1 Core plus Paper-Adapter plus Client-Mod für 26.1 bis 26.3. Phase 2 Fabric-Server-Adapter. Phase 3 ältere Versionen.
8. Offene Fragen, die vor dem Start geklärt werden müssen.

Antworte auf Deutsch.
