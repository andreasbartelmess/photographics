---
slug: photographics-0-7-aktionen-knoteneditor
lang: de
date: 2026-12-07
title: photographics 0.7: Aktionen mit Knoteneditor
desc: Version 0.7 bringt Aktionen als Graph im Knoteneditor, Stapelverarbeitung ganzer Ordner, Photoshop-Aktionen (.atn), Tabs, WebP-Export und einen Druckdialog.
image: img/gnome-nodes.jpg
alt: Knoteneditor in photographics: eine Aktion verzweigt nach einer Bedingung in zwei Exporte
translation: photographics-0-7-actions-node-editor
---
Version 0.7 von photographics ist da, für Linux (GNOME) und Android. Im Mittelpunkt stehen **Aktionen**: aufgezeichnete Arbeitsschritte, die sich als ein einziger Schritt wieder abspielen lassen, auf dem offenen Bild oder auf einem ganzen Ordner.

## Jede Aktion ist ein Graph

Aktionen werden im **Knoteneditor** bearbeitet. Eine einfache Aktion ist eine Kette wie in Photoshop. Dazu kommen drei Bausteine, die es dort nicht gibt:

- **Verzweigungen**: Jeder Zweig arbeitet auf einer eigenen Kopie. So entstehen in einem Durchlauf zum Beispiel mehrere Exportgrößen.
- **Bedingungen**: Hoch- oder Querformat, Größe, Transparenz, Graustufen oder Dateiname entscheiden, welcher Zweig läuft.
- **Mischer**: Zwei Zweige werden als Ebenen mit einem Mischmodus wieder zusammengeführt.

Jeder Knoten zeigt eine kleine Vorschau des offenen Bildes an dieser Stelle. Dateinamen können `{name}`, `{n}` und `{date}` enthalten.

## Nicht-destruktiv und kompatibel mit Photoshop

Auf Wunsch wird eine Aktion nicht-destruktiv abgespielt: Filter werden zu Smartfiltern, Korrekturen zu Einstellungsebenen. Korrektur- und Filterknoten haben dieselben Bedienfelder wie Einstellungsebenen, also Gradationskurven, Tonwertkorrektur, Farbton/Sättigung, Farbtabellen (LUT) und weitere.

**Photoshop-Aktionen (.atn)** lassen sich laden und speichern. Häufige Schritte werden übersetzt: Weichzeichner, Schärfen, Bild- und Arbeitsflächengröße, Drehen, Spiegeln, Tonwertkorrektur, Gradationskurven, Graustufen sowie Speichern als JPEG oder PNG. Andere Photoshop-Schritte bleiben erhalten und werden unverändert zurückgeschrieben.

Sechs Beispielaktionen sind dabei, darunter Web-Export, Instagram 4:5 mit Rand, Orton-Effekt und getrennter Export für Hoch- und Querformat.

## Weitere Neuerungen

- Mehrere Dokumente als **Tabs**.
- Neuer Exportdialog mit **Vorlagen**, **WebP** und Stapelexport aller offenen Bilder.
- **Retusche-Ebenen**: Frequenztrennung, Abwedeln/Nachbelichten als Ebene und Hilfsebenen.
- **Druckdialog** mit Seitenvorschau, Papier, Rändern, Druckerprofil, Schnittmarken, Bildunterschrift und Kontaktbogen.
- **Protokoll** mit Schnappschüssen und Vorher/Nachher-Knopf.
- Android: neues Layout für Smartphones im Hoch- und Querformat.
- PSD: Smartobjekte mit gemalter Filtermaske werden jetzt richtig dargestellt und gespeichert.

## Installieren

Unter Linux kommt das Update automatisch aus dem [Flatpak-Repository](/#install). Für Android gibt es die APK auf [GitHub](https://github.com/andreasbartelmess/photographics/releases/tag/v0.7.0) und im eigenen F-Droid-Repository.
