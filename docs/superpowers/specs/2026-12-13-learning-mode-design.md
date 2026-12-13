# Lernmodus: Original-Fernbedienung mit der Kamera kopieren (Version 1.10.0)

Stand: 2026-12-13. Wunsch des Nutzers: Für einen Aconatic-Fernseher gibt es keine öffentlichen Codes; die App soll die
Original-Fernbedienung kopieren. Das Handy hat keinen Infrarot-Empfänger, aber seine Frontkamera sieht die Infrarot-LED.

## 1. Was belegt ist (Versuch vom 2026-12-13, Redmi Note 13 Pro 4G, Modell 2312DRA50G)

- Der Bildsensor liest Zeile für Zeile aus (Rolling Shutter). Frontkamera: 1440 Zeilen in 15,55 ms
  (`SENSOR_ROLLING_SHUTTER_SKEW`), 30 Bilder/s. Eine Zeile entspricht 10,8 µs, eine NEC-Marke (562 µs) 52 Zeilen.
  Erfasst werden damit rund 47 % der Zeit; den Rest liefern weitere Tastendrücke mit anderer Phasenlage.
- Ohne Streuung beleuchtet die LED nur etwa 350 Zeilen. Ein weißes Blatt Papier über der Linse verteilt das Licht über
  fast alle Zeilen; die Amplitude sinkt auf 0,3–1,3 Graustufen bei einem Rauschen von 0,08 (Zeilenmittel, 120 µs
  Belichtung, ISO 801).
- Aus 12 bzw. 10 Tastendrücken wurden ohne vorgegebene Prüfsumme `41 54 15 EA` und `41 54 2E D1` gewonnen: gleiche
  Adresse, Befehl und Komplement passen. Der Fernseher reagiert auf beide gesendeten Codes.
- Manuelle Belichtung (`MANUAL_SENSOR`) ist auf allen Kameras des Geräts vorhanden. Auf anderen Handys ist der Lernmodus
  ungeprüft; fehlt `MANUAL_SENSOR` oder der Skew-Wert, wird er nicht angeboten (verständlicher Hinweis statt Versuch).

## 2. Umfang

- Protokolle: NEC, NECext und Samsung32 (gleiche Bitzeiten, anderer Vorspann). Andere Protokolle werden erkannt als
  „nicht unterstützt“, wenn Impulse da sind, aber kein Code passt. Keine Teil- oder Rateergebnisse speichern.
- Geräte: Fernseher, Receiver, Ventilator. Keine Klimaanlagen (deren Telegramme sind viel länger und enthalten Zustände).
- Alles läuft auf dem Handy. Es werden keine Bilder gespeichert oder übertragen, nur Helligkeitswerte je Zeile im
  Arbeitsspeicher, bis die Taste erkannt ist.

## 3. Decoder (`de.hotelremote.learn`, reines Kotlin ohne Android)

- Eingabe je Bild: Zeitstempel (ns), Zeilenzeit (Skew/Zeilen), Zeilenmittel als `FloatArray`.
- Schritte wie im Prototyp: Hintergrund (Median benachbarter Bilder) abziehen; saubere Marken finden (steigende und
  fallende Kante im Abstand 562 µs ± 15 %); Bilder mit Regelschwankungen verwerfen; Tastendrücke gruppieren; je Druck
  den Startzeitpunkt suchen; die Belege aller Drücke in Halbschritten von 562,5 µs aufsummieren; beste Bitfolge per
  dynamischer Programmierung. Vorspann und Wiederholungscode (108-ms-Raster) stützen den Startzeitpunkt.
- **Annahme eines Codes** nur wenn alles gilt:
  - mindestens zwei Tastendrücke stützen ihn,
  - der beste Kandidat liegt deutlich vor dem zweitbesten (Schwelle aus den echten Aufnahmen festgelegt und begründet),
  - Befehl und Komplement passen zusammen in der freien Suche, oder die Adresse ist durch eine frühere Taste
    derselben Fernbedienung bekannt.
- Ist die Adresse bekannt, wird nur noch der Befehl gesucht; spätere Tasten brauchen dadurch weniger Drücke.
- Mehrdeutig heißt „noch nicht erkannt“: weiter drücken lassen.
- Ausgabe: Adresse, Befehl und ein `IrSignal` mit denselben Zeiten wie die Encoder in `tools/irdata/protocols.py`.
- Tests mit den echten Aufnahmen (verkleinerte Fixtures): Leiser → 15, Eingang → 2E; die Aufnahme „Lauter“ ist
  mehrdeutig (14/34/…) und darf keinen Code liefern; Aufnahmen ohne Impulse liefern nichts. Dazu simulierte Signale mit
  Rauschen, verschiedenen Phasenlagen und Zeilenzeiten für NEC, NECext und Samsung32 und ein Test mit fremden
  Protokollen (RC5, SIRC), die nie angenommen werden dürfen.

## 4. Kamera (`learn/LineCamera`)

- Camera2 ohne neue Bibliothek: Frontkamera, YUV, 4:3 mit etwa 1440 Zeilen, Belichtung 300 µs, höchste analoge
  Empfindlichkeit, Fokus unendlich, Rauschunterdrückung und Kantenschärfung aus. Verarbeitung auf eigenem Thread.
- Kamera nur bei sichtbarem Lernbildschirm offen; bei Pause, Verlassen und Fehler schließen.
- `CAMERA` als Laufzeitberechtigung erst beim Start des Lernmodus, mit Erklärung. `uses-feature` für Kamera und
  Frontkamera `required="false"`, damit der Play Store keine Geräte ausschließt.

## 5. Bedienung

- Einstieg: im Assistenten für Fernseher, Receiver und Ventilator bei der Markenwahl („Original-Fernbedienung kopieren“)
  und wenn kein Code gefunden wurde; im ⋮-Menü „Tasten anlernen“ für das gezeigte Gerät (auch um einzelne Tasten einer
  gefundenen Fernbedienung zu ergänzen oder zu ersetzen, Ersetzen mit Rückfrage).
- Einführung: Papier auflegen, Fernbedienung aufsetzen, kurz drücken; Skizze dazu.
- Lernbildschirm: gewünschte Taste groß, Signalbalken in Prozent der Bildhöhe, Fortschritt, automatische Erkennung ohne
  Start-/Stopptaste. Nach Erkennung: kurze Bestätigung, „Testen“ (sendet) und weiter zur nächsten Taste.
- Reihenfolge Fernseher: Leiser, Lauter, Ein/Aus, Eingang, Pfeile, OK, Zurück, Home, Menü, Stumm, Programm ±, Ziffern.
  Jede Taste lässt sich überspringen oder aus einer Liste wählen. Für Receiver und Ventilator passende Listen.
- Erkennt die App denselben Befehl für zwei Tasten, fragt sie nach, statt ihn doppelt zu speichern.
- Speichern ab einer gelernten Taste: in neuen oder bestehenden Raum; Marke frei eingebbar.
- Alle Texte in 11 Sprachen, Screenreader-Beschriftungen, RTL.

## 6. Datenschutz und Store

- PRIVACY.md, README, Store-Texte und Datensicherheits-Entwurf: Kamera nur im Lernmodus, keine Bilder gespeichert oder
  übertragen. ManifestTest: `CAMERA` ist die einzige neue Berechtigung.

## 7. Abschluss

- Auf dem Redmi mit der echten Fernbedienung prüfen, erst danach als 1.10.0 (versionCode 15) veröffentlichen.
