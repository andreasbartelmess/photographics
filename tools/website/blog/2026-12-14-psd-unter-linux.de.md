---
slug: psd-dateien-unter-linux-bearbeiten
lang: de
date: 2026-12-14
title: PSD-Dateien unter Linux öffnen und bearbeiten
desc: Wie sich Photoshop-Dateien (PSD und PSB) unter Linux mit allen Ebenen, Masken, Einstellungsebenen und Textebenen öffnen, bearbeiten und wieder speichern lassen.
image: img/osaka-fertig.jpg
alt: Ein Nachtfoto aus Osaka, bearbeitet mit Ebenen in photographics
translation: edit-psd-files-on-linux
---
Wer unter Linux arbeitet und Dateien mit Photoshop-Nutzern austauscht, kennt das Problem: Eine PSD-Datei öffnet sich zwar, aber Einstellungsebenen sind auf eine Pixelebene reduziert, Textebenen nicht mehr bearbeitbar oder Ebenenstile verschwunden. Nach dem Speichern sieht die Datei in Photoshop anders aus als vorher.

photographics ist ein freier Fotoeditor für GNOME, der genau dafür gebaut ist: PSD-Dateien so zu öffnen und zu speichern, dass sie in beiden Programmen gleich aussehen.

## Was beim Öffnen erhalten bleibt

- Ebenengruppen, Ebenenmasken, Vektormasken und Schnittmasken
- **Einstellungsebenen** (16 Arten) und Füllebenen, weiter bearbeitbar
- **Textebenen** mit Zeichen- und Absatzformaten, bearbeitbar in photographics und danach wieder in Photoshop
- **Smartobjekte** mit Smartfiltern und Filtermasken
- **Ebenenstile** wie Schlagschatten, Schein und Kontur
- alle 27 Mischmodi von Photoshop
- PSB für große Dateien; öffnet 8, 16 und 32 Bit in RGB, Graustufen, CMYK und Lab, speichert 8 oder 16 Bit

Was photographics nicht kennt, wird unverändert zurückgeschrieben. Eine Datei verliert beim Speichern also keine Informationen, die Photoshop später noch braucht.

## Gleiche Pixel wie in Photoshop

Filter, Korrekturen und Mischmodi sind an über 780 Testdateien aus Photoshop 2026 abgeglichen. Für jede Datei wird verglichen, ob photographics dieselben Pixel berechnet wie Photoshop. So sieht eine Gradationskurve oder ein Gaußscher Weichzeichner nach dem Öffnen genauso aus wie beim Kollegen mit Photoshop.

## Auch TIFF und GIMP-Dateien

TIFF-Dateien mit Photoshop-Ebenen und GIMP-Dateien (XCF) mit Gruppen, Masken und 32-Bit-Kanälen öffnet photographics ebenfalls mit allen Ebenen. Damit lässt sich eine Datei aus GIMP öffnen und als PSD weitergeben, oder umgekehrt.

## Installieren

photographics kommt als Flatpak aus einem eigenen, signierten Repository:

```
flatpak install --user https://photographics.andreasbartelmess.de/flatpak/photographics.flatpakref
```

Oder mit einem Klick über [GNOME Software](/#install). Updates kommen danach automatisch. photographics ist noch eine frühe Vorschau, an wichtigen Dateien also bitte mit Sicherungskopie arbeiten. Fehler bei bestimmten PSD-Dateien helfen sehr als [Issue auf GitHub](https://github.com/andreasbartelmess/photographics/issues/new/choose).
