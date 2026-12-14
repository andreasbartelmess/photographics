---
slug: photographics-0-6-motiv-auswaehlen-ki-hochskalieren-text
lang: de
date: 2026-12-06
title: photographics 0.6: Motiv auswählen, Hochskalieren auf der Grafikkarte, neue Textengine
desc: Version 0.6 wählt Motiv und Himmel mit lokalen KI-Modellen aus, skaliert mit Real-ESRGAN auf der GPU hoch und bringt eine Textengine mit Silbentrennung wie in Photoshop.
image: img/gnome-main.jpg
alt: photographics unter GNOME mit einem Landschaftsfoto und Einstellungsebenen
translation: photographics-0-6-select-subject-gpu-upscaling-text
---
Version 0.6 von photographics bringt KI-Funktionen, die vollständig auf dem eigenen Rechner oder Tablet laufen, und eine neue Textengine für die Linux-Fassung.

## Motiv und Himmel auswählen

**Auswahl › Motiv** und **Auswahl › Himmel** erzeugen eine Auswahl mit einem Modell auf dem Gerät (BiRefNet lite und ein Modell zur Himmelssegmentierung, beide unter MIT-Lizenz). Die Modelle werden unter *KI-Modelle* heruntergeladen, danach verlässt kein Bild den Rechner.

Unter Linux verfeinert **Auswählen und maskieren** (Strg+Alt+R) die Kante: Radius und smarter Radius, Glätten, weiche Kante, Kontrast, Kante verschieben und Farben dekontaminieren. Das Ergebnis wird als Auswahl, Maske oder neue Ebene mit Maske ausgegeben.

## Hochskalieren auf der Grafikkarte

Real-ESRGAN läuft jetzt mit eigenen Shadern auf der Grafikkarte. Ein Bild mit 3 Megapixeln braucht mit dem allgemeinen Modell wenige Sekunden statt etwa einer Minute. Ohne passende Grafikkarte rechnet weiter der Prozessor.

## Neue Textengine (Linux)

- Installierte **TTF- und OTF-Schriften**, Zeichen- und Absatzformate, Punkt- und Absatztext, Verkrümmen und Bearbeiten direkt im Bild.
- Der **Alle-Zeilen-Setzer** und die **Silbentrennung** (Deutsch und Englisch) arbeiten wie in Photoshop, Zeilen brechen also an denselben Stellen.
- Textebenen werden im Photoshop-Format gespeichert und bleiben dort bearbeitbar.

## Näher an Photoshop

Alle Änderungen wurden an Photoshop 2026 gemessen. Unter anderem: Skalieren und Drehen mit *Bicubic automatisch*, Tonwertkorrektur mit Pipetten je Kanal, Gradationskurven und Farbton/Sättigung mit Pipetten und Bildwerkzeug, Farbaufnehmer mit Infobedienfeld, Verlaufsumsetzungen, Füllebenen, Vektormasken auf jeder Ebene und „Farbbereich“-Mischoptionen. Dazu kommen Speichern als **PSB** und Graustufendokumente.

Die ganze Liste steht in den [Versionshinweisen auf GitHub](https://github.com/andreasbartelmess/photographics/releases/tag/v0.6.0).
