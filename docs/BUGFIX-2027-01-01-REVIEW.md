# Review-Fixes & neue Features (2027-01-01)

Umsetzung des Senior-Review-Befunds: alle gefundenen Bugs behoben und alle
vorgeschlagenen Features implementiert. Python-Guards (Wiring, Accessibility,
Migrationen, Catalog-Builder) sind lokal grün; ein Gradle-Build war in der
Sandbox nicht möglich (kein JDK) — der erste CI-Lauf auf `main` ist der
Build-Nachweis.

## Bugfixes

1. **Scanner-Batch verlor gescannte Mengen.** Der Bestätigungsdialog speicherte
   immer nur 1 Exemplar, meldete aber `item.count`. Jetzt persistiert
   `setAsPrimaryCard`/`addSecondaryCard` die echte Menge (`quantity`-Parameter,
   transaktional in `userDb.withTransaction`); `addSecondaryCard` liefert
   `Boolean`, damit die Toast-Summe („hinzugefügt/übersprungen") ehrlich ist.
2. **CSV-Backup ohne Wunschliste.** Die Wunschliste wurde beim CSV-Export
   still verworfen. CSV hat jetzt additive Spalten `entryType;targetPrice`
   mit `CARD`/`WISHLIST`-Zeilen; alte Dateien ohne diese Spalten importieren
   wie bisher als reine Kartenliste. Zusätzlich: `OVERWRITE_EXISTING`
   degradiert die aktuelle Lieblingskarte nicht mehr (Test angepasst).
3. **Starter-Katalog wurde nie erzeugt.** `make_start_catalog.py` existierte,
   die App las das Asset, `.gitignore` erlaubte es — aber `catalog.yml`
   generierte und committete es nie, sodass jede APK ohne Offline-Start
   ausgeliefert wurde (~60 MB Download beim ersten Start). Die Pipeline baut
   das Asset jetzt (de/en) und committet es wie die Set-Bilder; die CI
   validiert ein vorhandenes Asset (Integrität, Tabellen, nicht leer) hart.
4. **App-Update-Flow.** `AppUpdateSection` registrierte einen zweiten
   BroadcastReceiver, der nie abgemeldet wurde (Doppel-Installation möglich),
   und der Download-Zustand ging bei Rotation/Prozess-Tod verloren.
   Jetzt: genau ein Receiver per `DisposableEffect`, `rememberSaveable` für
   Download-ID/Status/Update, Receiver mit `RECEIVER_NOT_EXPORTED`,
   SHA-256-Prüfung aus dem Update-Manifest vor der Installation
   (`apk_lower` veröffentlicht das Feld jetzt auch), begrenztes Lesen des
   Manifests (256 KB) mit sauberem `disconnect()`.
5. **Diagnose veraltet & langsam.** Falsche DB-Versionen (17/2 statt 22/3)
   korrigiert; alle Kennzahlen werden per SQL-Aggregat statt per
   Komplett-Ladung des Katalogs berechnet; Integrity-Cursor werden per
   `.use` geschlossen.
6. **Sync-Kollisionen.** Die Worker-Fortsetzung lief unter eigenem
   Unique-Work-Namen — ein manueller Sync konnte sie nicht abbrechen, zwei
   Katalog-Importe parallel waren möglich. Fortsetzungen hängen jetzt per
   `APPEND_OR_REPLACE` am regulären Namen; der Legacy-Name wird beim
   manuellen Start noch abgebrochen. Die Periodik wird mit `KEEP` statt
   `UPDATE` registriert (kein Delay-Reset bei jedem App-Start), Änderungen
   der WLAN-Bedingung laufen explizit über `reschedulePeriodicSync`.
   `CancellationException` im Worker wird nicht mehr als Einheits-Fehler
   mit FAILED-Checkpoint verbucht.

Kleinigkeiten: tote TCGdex-API (`TCGdexApi`/`ApiService.tcgdex*`) entfernt,
ungenutzter `currencySource`-Pref durch `lastExportAt` ersetzt, 6 ungenutzte
Strings entfernt, Import ist auf 20 MB begrenzt (auch beim ZIP-Pfad),
`UpdateScheduler`-/Set-Fortschritts-Semantik korrigiert (Sprachvarianten
zählen als ein Slot, Nenner = größte Einzellsprache statt Summe aller
Sprachen).

## Neue Features

1. **Zielpreis-Benachrichtigung.** Erkennung „neu erreicht" (Kreuzung von
   oben) in `findNewlyReachedTargets` (rein getestet), Notification über
   `PriceAlertManager.sendTargetReachedNotification`, Hook im Nightly-Worker
   nach den frisch aufgezeichneten Preispunkten. Kein tägliches
   Wiederholungs-Spam: nur die Kreuzung löst aus.
2. **Fehlende Set-Karten → Wunschliste.** Button im Set-Detail
   („Fehlende Karten auf die Wunschliste (n)"), fügt alle nicht vorhandenen
   Artworks (Repräsentanten) hinzu, überspringt bereits Gewünschtes.
   Auswahl-Logik `missingRepresentativeIds` ist unit-getestet.
3. **Wertverlauf im Pokédex-Detail.** `PokemonDetailViewModel.priceHistory`
   (gefiltert über `filterHistoryForCards`) + `CollectionValueChart` unter
   der Gesamtbewertung; ersetzt zugleich die Voll-Pokédex-Abfrage durch
   `observePokemonByDexId`.
4. **Ein-Klick-ZIP-Backup.** `exportToZipBytes` (JSON als Quelle der
   Wahrheit + CSV mit BOM + `backup-info.txt`), ZIP-Button in den
   Einstellungen, „Zuletzt gesichert"-Anzeige (`lastExportAt` wird nach
   JSON-/CSV-/ZIP-Export gestempelt), ZIP-Dateien sind auch importierbar.
5. **Scanner-Mengen editierbar.** War im Dialog bereits vorhanden (+/−);
   Bug 1 stellt jetzt sicher, dass die editierte Menge auch gespeichert wird.
6. **CI-Härtung.** Instrumentierte Tests: ein Retry bei Flake, danach Gate
   (zwei Fehlschläge = rot) statt stillem `continue-on-error`. Lint ist jetzt
   `abortOnError = true` + `checkReleaseBuilds = true` und läuft in der CI
   explizit für Debug/Release mit Fehler-Annotationen. **Achtung:** Der
   erste Lauf kann vorhandene Lint-Funde zeigen — diese sind dann gezielt
   zu beheben oder per Baseline zu erfassen.

## Verifikation

- `scripts/wiring-check.sh` ✓ · `scripts/accessibility-check.py` ✓
- Migrations-/Schema-Guards (16→17, 17→18, 18→19, Identity-Hash) ✓
- Python-Tests: catalog-builder 85 ✓ · tools 16 ✓ · scripts 14 ✓
- `R.string`/`R.plurals`-Querverweis: 488 Strings, 0 fehlende Referenzen ✓
- Neue/geänderte Unit-Tests: CSV-Wunschlisten-Roundtrip, ZIP-Export,
  Zielpreis-Kreuzung, Set-Fortschritt pro Sprache, fehlende Set-Karten,
  `lastExportAt`, OVERWRITE-Primär-Erhalt.
- Offen (CI): Gradle-Build, Lint-Lauf, instrumentierte Tests.
