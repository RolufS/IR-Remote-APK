# Versionshinweise („Neu in dieser Version“)

Texte für das Feld „Versionshinweise“ beim Erstellen eines Release in der Play
Console (geschlossener Test oder Produktion). Grenze: **500 Zeichen je Sprache**.
Die Texte in den Codeblöcken werden 1:1 übernommen; Zeichenzahlen stehen am Ende.

In der Play Console können beide Sprachen in einem Feld stehen, jeweils in
Sprach-Tags eingeschlossen (so schlägt die Console es selbst vor):

```
<de-DE>
…deutscher Text…
</de-DE>
<en-US>
…englischer Text…
</en-US>
```

## Version 1.12.0 (versionCode 17)

### Deutsch (de-DE)

```
Neu in 1.12.0:
• Einige Klimaanlagen von Daikin und baugleiche piepten nur und gingen nicht an. Behoben, auch für schon gespeicherte Räume.
• Swing für viele weitere Klimaanlagen von Daikin.
• „Geräte verwalten“ zeigt Marke und Bezeichnung jedes Geräts.
```

### English (en-US)

```
New in 1.12.0:
• Some air conditioners by Daikin and compatible brands only beeped and did not turn on. Fixed, also for rooms you have already saved.
• Swing for many more Daikin air conditioners.
• “Manage devices” shows the brand and model of each device.
```

## Version 1.11.0 (versionCode 16)

### Deutsch (de-DE)

```
Neu in 1.11.0:
• Klimaanlage auf dem Sperrbildschirm: Temperatur, Ein/Aus, −/+, Modus und Lüfter, ohne das Handy zu entsperren. Einschalten unter ⋮ → Schnellsteuerung.
```

### English (en-US)

```
New in 1.11.0:
• Air conditioner on the lock screen: temperature, power, −/+, mode and fan without unlocking the phone. Turn it on under ⋮ → Quick controls.
```

## Version 1.10.0 (versionCode 15)

### Deutsch (de-DE)

```
Neu in 1.10.0:
• Original-Fernbedienung kopieren: weißes Papier über die Frontkamera, Fernbedienung darauf, Tasten kurz drücken – die App lernt den Code (Fernseher, Receiver, Ventilatoren).
• Einzelne Tasten ergänzen oder ersetzen: ⋮ → „Tasten anlernen“.
• Dafür fragt die App nach der Kamera. Sie läuft nur beim Anlernen; Bilder werden weder gespeichert noch gesendet.
```

### English (en-US)

```
New in 1.10.0:
• Copy the original remote: white paper over the front camera, remote on top, press the keys briefly – the app learns the code (TVs, set-top boxes, fans).
• Add or replace single keys: ⋮ → “Learn keys”.
• This needs the camera. It runs only while learning; no pictures are stored or sent.
```

## Version 1.9.0 (versionCode 14)

### Deutsch (de-DE)

```
Neu in 1.9.0:
• Receiver und Set-Top-Boxen: eigene Fernbedienung mit Ziffern, Steuerkreuz und Guide.
• Ventilatoren: Stufe, Schwenken, Modus, Timer und Licht.
• Ein Raum fasst jetzt Fernseher, Receiver, Klimaanlage und Ventilator zusammen – wechseln per Wischen.
• Geräte eines Raums an einer Stelle hinzufügen, ersetzen und entfernen.
```

### English (en-US)

```
New in 1.9.0:
• Set-top boxes: their own remote with digits, D-pad and guide key.
• Fans: speed, swing, mode, timer and light.
• A room now holds TV, set-top box, air conditioner and fan – switch with a swipe.
• Add, replace and remove a room's devices in one place.
```

## Version 1.8.0 (versionCode 13)

### Deutsch (de-DE)

```
Neu in 1.8.0:
• Klimaanlagen: über 400 Modelle, eigener Assistent, Temperatur, Modus, Lüfter und Swing.
• Fernseher und Klimaanlage eines Zimmers: per Wischen wechseln.
• Optional die Außentemperatur (Open-Meteo, Standard aus).
• Klima-Automatik: z. B. 5 °C kühler als draußen, aber nicht kälter als 25 °C.
• Gedrückte Tasten werden kurz dunkler.
```

### English (en-US)

```
New in 1.8.0:
• Air conditioners: over 400 models, own setup assistant, temperature, mode, fan and swing.
• TV and air conditioner of a room: switch with a swipe.
• Optional outdoor temperature (Open-Meteo, off by default).
• Climate automation: e.g. 5 °C cooler than outside, but not colder than 25 °C.
• Pressed keys briefly darken.
```

## Version 1.7.0 (versionCode 11)

### Deutsch (de-DE)

```
Neu in 1.7.0:
• HDMI-Tasten: Auf kleinen Bildschirmen ist die Ziffer nicht mehr abgeschnitten, auch während einer Aufnahme.
• Im Play Store nur für Handys mit Infrarot-Sender.

Die App: Assistent zum Finden des passenden Codes, Fernbedienung mit HDMI 1–4, Automationen mit Aufnahme und Vorlagen, Sleep-Timer, Kacheln, Widget und Sperrbildschirm-Steuerung. 11 Sprachen, ohne Werbung, ohne Internet.
```

### Englisch (en-US)

```
New in 1.7.0:
• HDMI keys: on small screens the number is no longer cut off, also while recording.
• On Google Play, offered only to phones with an infrared transmitter.

The app: a wizard that finds the right code, a remote with HDMI 1–4, automations with recording and templates, sleep timer, tiles, widget and lock-screen controls. 11 languages, no ads, no internet.
```

## Zeichenzahlen

| Text | Zeichen | Grenze |
|---|---|---|
| Deutsch (1.12.0) | 253 | 500 |
| Englisch (1.12.0) | 257 | 500 |
| Deutsch (1.11.0) | 167 | 500 |
| Englisch (1.11.0) | 156 | 500 |
| Deutsch (1.10.0) | 369 | 500 |
| Englisch (1.10.0) | 303 | 500 |

Gezählt als Unicode-Zeichen (Python `len`) des Codeblock-Inhalts, Zeilenumbrüche mitgezählt.
