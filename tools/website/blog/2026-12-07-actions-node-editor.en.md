---
slug: photographics-0-7-actions-node-editor
lang: en
date: 2026-12-07
title: photographics 0.7: actions with a node editor
desc: Version 0.7 brings actions as graphs in a node editor, batch processing of whole folders, Photoshop actions (.atn), tabs, WebP export and a print dialog.
image: img/gnome-nodes-en.jpg
alt: Node editor in photographics: an action branches on a condition into two exports
translation: photographics-0-7-aktionen-knoteneditor
---
photographics 0.7 is out, for Linux (GNOME) and Android. The main topic is **actions**: recorded steps that play back as a single step, on the open image or on a whole folder.

## Every action is a graph

Actions are edited in a **node editor**. A simple action is a chain, like in Photoshop. On top of that there are three building blocks Photoshop does not have:

- **Branches**: each branch works on its own copy, so one run can produce several export sizes.
- **Conditions**: portrait or landscape, size, transparency, grayscale or file name decide which branch runs.
- **Mixer**: combines two branches again as layers with a blend mode.

Every node shows a small preview of the open image at that step. File names can use `{name}`, `{n}` and `{date}`.

## Non-destructive and compatible with Photoshop

If you like, an action plays back non-destructively: filters become smart filters, adjustments become adjustment layers. Adjustment and filter nodes use the same controls as adjustment layers: curves, levels, hue/saturation, color lookup (LUT) and more.

**Photoshop actions (.atn)** can be loaded and saved. Common steps are translated: blurs, sharpening, image and canvas size, rotate, flip, levels, curves, grayscale, and saving as JPEG or PNG. Other Photoshop steps are kept and written back unchanged.

Six example actions are included, among them web export, Instagram 4:5 with a border, an Orton effect, and separate exports for portrait and landscape.

## More in this release

- Several documents open as **tabs**.
- New export dialog with **presets**, **WebP** and batch export of all open images.
- **Retouching layers**: frequency separation, dodge and burn layer, helper layers.
- **Print dialog** with page preview, paper, margins, printer profile, crop marks, caption and contact sheet.
- **History panel** with snapshots and a before/after button.
- Android: new smartphone layout in portrait and landscape.
- PSD: smart objects with a painted filter mask are now shown and saved correctly.

## Install

On Linux the update arrives automatically from the [Flatpak repository](/en/#install). For Android, get the APK from [GitHub](https://github.com/andreasbartelmess/photographics/releases/tag/v0.7.0) or the photographics F-Droid repository.
