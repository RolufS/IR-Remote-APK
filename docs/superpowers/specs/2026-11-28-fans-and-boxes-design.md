# Ventilatoren und Receiver/Set-Top-Boxen (Version 1.9.0)

Stand: 2026-11-28. Wunsch des Nutzers: nach den Klimaanlagen als Nächstes Ventilatoren und Set-Top-Boxen. Baut auf dem Raum-Modell aus 1.8.0 auf (Raum = Fernseher und/oder Klimaanlage, Wischen zwischen Geräten).

## 1. Daten

- Quelle wie bei den Fernsehern: Flipper-IRDB (CC0), gleicher Commit `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d`.
  - **Ventilatoren:** Ordner `Fans` (155 Dateien, 94 Marken).
  - **Receiver/Boxen:** `Cable_Boxes` (49 Dateien, 38 Marken), `DVB-T` (10) und `TV_Tuner` (5), zusammengeführt als eine Kategorie „Receiver“ (Kabel-, Sat-, DVB-T- und IPTV-Boxen).
- Pipeline wiederverwenden: `tools/build_codes.py` bekommt eine Kategorie (`tv` wie bisher, `fan`, `box`). Jede Kategorie erzeugt ein eigenes Asset **mit demselben Schema** wie `codes.db`: `app/src/main/assets/codes_fan.db`, `codes_box.db`. `codes.db` bleibt bitgleich (Test: Neubau mit `tv` ändert nichts).
- **Tastennamen:**
  - Receiver: auf die vorhandenen `Keys` (Power, Ziffern, Pfeile, OK, Menü, Zurück, Exit, Info, Farben, CH±, Vol±, Mute …) plus neue `GUIDE`, `PLAY`, `PAUSE`, `PLAY_PAUSE`, `STOP`, `REC`, `REWIND`, `FORWARD`, `FAV`, `TEXT`, `AUDIO`, `SUBTITLE`, falls in den Daten häufig genug.
  - Ventilatoren: neue Schlüssel `FAN_SPEED` (Durchschalten), `FAN_SPEED_UP`, `FAN_SPEED_DOWN`, `FAN_OSC` (osc/oscillate/oscillation/oscilate/swing/rotate/rotation/spin/turn), `FAN_TIMER`, `FAN_TIMER_UP/DOWN`, `FAN_MODE` (mode/breeze/wind/natural), `FAN_SLEEP` (night/sleep), `FAN_LIGHT`, dazu `POWER`/`POWER_ON`/`POWER_OFF`. Die Zuordnung ist eine Tabelle in `tools/irdata/keys.py` mit Tests. Unbekannte Namen werden ausgelassen und in der Statistik gezählt.
- Assets jeweils ≤ 1 MB. Statistik im Build-Log.

## 2. App-Modell

- `SavedRemote` bekommt `box: SavedKeyDevice? = null` und `fan: SavedKeyDevice? = null`.
  - `SavedKeyDevice(brand, codeLabel, keys: Map<String, IrSignal>)` ist eine eigene Kopie wie beim Fernseher.
  - Alte Dateien bleiben lesbar.
- `RoomPage` wird um `BOX` und `FAN` erweitert.
- Ein Raum darf jede Kombination aus TV, Receiver, Klima und Ventilator haben. Der Titel fällt der Reihe nach auf TV → Receiver → Klima → Ventilator zurück.
- Pager-Seiten in fester Reihenfolge: **TV, Receiver, Klima, Ventilator**, nur die vorhandenen.
  - Die Chips oben zeigen die Gerätenamen.
  - Ab einem Gerät gibt es keinen Pager, wie bisher.
  - Das Verhalten der Tasten im Pager (Senden beim Loslassen, Wischen bricht ab) gilt für alle Seiten.
- Senden über `SignalSender` wie beim TV, mit Halten/Wiederholen für Vol/CH/Pfeile und `FAN_SPEED_UP/DOWN`.

## 3. Bildschirme

- **Receiver:**
  - Gleiche Tastatur wie der Fernseher (Ziffern, Pfeilkreuz, OK, Vol/CH-Wippen, Menü/Zurück/Info), aber ohne HDMI-Reihe und ohne Eingangstaste.
  - Statt der Eingangstaste eine Taste „Guide“ (EPG), wenn vorhanden.
  - Wiedergabetasten (Play/Pause/Stop/Rec/Spulen) und Farben unter „Weitere Tasten“.
  - Fehlende Tasten sind ausgegraut wie beim TV.
- **Ventilator:** eigener einfacher Bildschirm im gleichen Stil.
  - Große Ein/Aus-Taste.
  - Darunter große Tasten für Stufe (bzw. Stufe −/+), Schwenken, Modus, Timer (bzw. Timer −/+), Nacht und Licht.
  - Nur vorhandene Tasten anzeigen; der Platz wird gleichmäßig verteilt.
  - Kein Zustand (Ventilatoren senden Umschaltbefehle; die App kennt die Stufe nicht).
- **Weitere Tasten:** zeigt die zusätzlichen Tasten des gerade sichtbaren Geräts.

## 4. Wizard

- Typwahl beim neuen Raum: **Fernseher, Receiver, Klimaanlage, Ventilator** (2×2-Raster mit Symbolen).
- Hinzufügen zu einem Raum über ⋮ und die Raumliste: jedes fehlende Gerät hinzufügen, vorhandenes ersetzen (mit Rückfrage), jedes Gerät entfernen. Entfernt man das letzte Gerät, wird der Raum gelöscht.
- Receiver und Ventilator nutzen die bestehende TV-Wizard-Logik (`WizardMachine`, Suchlauf, Markenwahl) mit der Datenbank der Kategorie.
  - Testtaste: Power.
  - Kein Eingangs-Schritt, kein „Fernseher aus“-Modus.
  - Texte passen zum Gerät („Ist der Ventilator angegangen?“, „Hat der Receiver reagiert?“).
- Danach die Seite des neuen Geräts zeigen.

## 5. Nicht Teil von 1.9.0

- Schnellsteuerung, Widget und Sperrbildschirm bleiben TV-only.
- Automationen und Aufnahme bleiben TV-Tasten.
- Soundbars, Projektoren und Licht kommen später.

## 6. Abschluss

- Alle neuen Texte in 11 Sprachen.
- Tests:
  - Python: Kategorien, Tastentabellen, `codes.db` unverändert.
  - Kotlin: Lesen der neuen Assets, Modell-Migration, Pager mit 1–4 Seiten, Fan- und Box-Bildschirm, Wizard-Typen, Hinzufügen und Entfernen.
- Version 1.9.0 (versionCode 14), README, Release-Notizen, GitHub-Release, Installation auf dem Redmi.
