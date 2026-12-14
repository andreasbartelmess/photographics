---
slug: edit-psd-files-on-linux
lang: en
date: 2026-12-14
title: How to open and edit PSD files on Linux
desc: How to open, edit and save Photoshop files (PSD and PSB) on Linux with all their layers, masks, adjustment layers and text layers intact.
image: img/osaka-fertig.jpg
alt: A night photo of Osaka, edited with layers in photographics
translation: psd-dateien-unter-linux-bearbeiten
---
If you work on Linux and exchange files with Photoshop users, you know the problem: a PSD file opens, but adjustment layers are flattened into pixels, text layers can no longer be edited, or layer styles are gone. After saving, the file looks different in Photoshop than it did before.

photographics is a free photo editor for GNOME built for exactly this: opening and saving PSD files so they look the same in both programs.

## What is kept when you open a file

- layer groups, layer masks, vector masks and clipping masks
- **adjustment layers** (16 types) and fill layers, still editable
- **text layers** with character and paragraph styles, editable in photographics and afterwards in Photoshop again
- **smart objects** with smart filters and filter masks
- **layer styles** such as drop shadow, glow and stroke
- all 27 Photoshop blend modes
- PSB for large files; opens 8, 16 and 32 bit in RGB, grayscale, CMYK and Lab, saves 8 or 16 bit

Anything photographics does not know is written back unchanged, so saving does not throw away information Photoshop still needs.

## The same pixels as Photoshop

Filters, adjustments and blend modes are checked against more than 780 test files from Photoshop 2026. For every file, the test compares whether photographics computes the same pixels as Photoshop. A curves layer or a Gaussian blur looks the same after opening as it does for a colleague using Photoshop.

## TIFF and GIMP files too

photographics also opens TIFF files with Photoshop layers and GIMP files (XCF) with groups, masks and 32-bit channels, with all layers. So you can open a file from GIMP and pass it on as a PSD, or the other way round.

## Install

photographics comes as a Flatpak from its own signed repository:

```
flatpak install --user https://photographics.andreasbartelmess.de/flatpak/photographics.flatpakref
```

Or with one click through [GNOME Software](/en/#install). Updates arrive automatically after that. photographics is still an early preview, so please keep a backup of important files. Problems with specific PSD files are very welcome as an [issue on GitHub](https://github.com/andreasbartelmess/photographics/issues/new/choose).
