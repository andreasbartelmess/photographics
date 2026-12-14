---
slug: photographics-0-6-select-subject-gpu-upscaling-text
lang: en
date: 2026-12-06
title: photographics 0.6: select subject, GPU upscaling and a new text engine
desc: Version 0.6 selects subject and sky with local AI models, upscales with Real-ESRGAN on the GPU, and adds a text engine that hyphenates and justifies like Photoshop.
image: img/gnome-main-en.jpg
alt: photographics on GNOME with a landscape photo and adjustment layers
translation: photographics-0-6-motiv-auswaehlen-ki-hochskalieren-text
---
photographics 0.6 adds AI features that run entirely on your own computer or tablet, and a new text engine for the Linux version.

## Select subject and sky

**Select › Subject** and **Select › Sky** create a selection with an on-device model (BiRefNet lite and a sky segmentation model, both MIT licensed). Download the models under *AI models*; after that, no image leaves your device.

On Linux, **Select and Mask** (Ctrl+Alt+R) refines the edge: radius and smart radius, smooth, feather, contrast, shift edge and decontaminate colors. The result can be a selection, a mask or a new layer with a mask.

## Upscaling on the GPU

Real-ESRGAN now runs on the graphics card with our own shaders. A 3 megapixel image takes a few seconds with the general model instead of about a minute. Without a suitable GPU, the CPU takes over.

## New text engine (Linux)

- Your installed **TTF and OTF fonts**, character and paragraph styles, point and paragraph text, warp, and editing directly on the canvas.
- Photoshop's **every-line composer** and **hyphenation** (German and English), so lines break where they break in Photoshop.
- Text layers are saved in Photoshop's own format and stay editable there.

## Closer to Photoshop

Everything was measured against Photoshop 2026. Among other things: scaling and rotating with *Bicubic Automatic*, levels with per-channel eyedroppers, curves and hue/saturation with eyedroppers and on-image tool, color samplers with an info panel, gradient maps, fill layers, vector masks on any layer, and Blend If. Plus saving as **PSB** and grayscale documents.

The full list is in the [release notes on GitHub](https://github.com/andreasbartelmess/photographics/releases/tag/v0.6.0).
