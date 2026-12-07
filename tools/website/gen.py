#!/usr/bin/env python3
"""Erzeugt website/index.html (de) und website/en/index.html aus einer Vorlage: python3 tools/website/gen.py website"""
import json, sys, pathlib

OUT = pathlib.Path(sys.argv[1])
FP = "7f150453f72957529498a86e881bb48cf0703c9a6c2ad7200e71b5c90d4a9e5d"
SITE = "https://photographics.andreasbartelmess.de"
REF = SITE + "/flatpak/photographics.flatpakref"

T = {
"de": dict(
    lang="de", root="", other="en/", other_label="English", url=SITE + "/", img="",
    title="photographics – Bildbearbeitung mit Ebenen für GNOME und Linux",
    desc="Freier Fotoeditor für GNOME: Ebenen, Masken, Einstellungsebenen, Aktionen mit Knoteneditor, Retusche und Farbmanagement. Öffnet und speichert PSD, TIFF und GIMP-Dateien mit allen Ebenen. Auch für Android-Tablets.",
    nav=[("#aktionen", "Aktionen"), ("#dateien", "Dateien"), ("#funktionen", "Funktionen"), ("#android", "Android"), ("#mitmachen", "Mitmachen")],
    install="Installieren",
    eyebrow="Freie Software für GNOME · Version 0.7",
    h1="Bildbearbeitung mit Ebenen.<br>Gemacht für GNOME.",
    lead="photographics ist ein Fotoeditor mit Ebenen, Masken und Einstellungsebenen. Er öffnet und speichert Photoshop-, TIFF- und GIMP-Dateien mit allen Ebenen und fügt sich mit libadwaita in den GNOME-Desktop ein.",
    cta1="Flatpak installieren", cta2="Quellcode auf GitHub",
    hero_alt="photographics unter GNOME: ein Landschaftsfoto mit zwei Einstellungsebenen im Ebenenbedienfeld",
    stats=[("27", "Mischmodi wie in Photoshop"), ("16", "Arten von Einstellungsebenen"), ("47", "Effekte in der Filtergalerie"), ("780+", "Photoshop-Testdateien als Maßstab")],
    s1_n="01", s1_k="Neu in 0.7", s1_h="Aktionen mit Knoteneditor",
    s1_p=["Aktionen nehmen Arbeitsschritte auf und spielen sie als einen Schritt wieder ab, auf dem offenen Bild oder auf einem ganzen Ordner. Jede Aktion ist ein Graph im <b>Knoteneditor</b>: einfache Abläufe sind eine Kette wie in Photoshop, mit <b>Verzweigungen</b> entstehen mehrere Exportgrößen aus einem Durchlauf, <b>Bedingungen</b> trennen Hoch- und Querformat.",
          "Jeder Knoten zeigt eine kleine Vorschau des Bildes an dieser Stelle. Korrekturen im Knoten haben dieselben Bedienfelder wie Einstellungsebenen, auf Wunsch werden sie nicht-destruktiv als Einstellungsebenen und Smartfilter angelegt. Photoshop-Aktionen (.atn) lassen sich laden und speichern."],
    nodes_alt="Knoteneditor: eine Aktion verzweigt nach einer Bedingung in zwei Exporte",
    s2_n="02", s2_k="Dateien", s2_h="Dieselbe Datei in photographics, Photoshop und GIMP",
    s2_p=["PSD und PSB mit Gruppen, Masken, Schnittmasken, Einstellungs- und Füllebenen, Textebenen, Smartobjekten mit Smartfiltern und Ebenenstilen. Filter, Korrekturen und Mischmodi sind an über 780 Testdateien aus Photoshop 2026 abgeglichen, damit Dateien in beiden Programmen gleich aussehen.",
          "TIFF mit Photoshop-Ebenen und GIMP-Dateien (XCF) mit Gruppen, Masken und 32-Bit-Kanälen gehen ebenso. Was photographics nicht kennt, wird unverändert zurückgeschrieben."],
    cards=[("gallery", "Filtergalerie", "47 Effekte, übereinander gestapelt und live auf dem Bild, mit Zoom bis 800 %.", "Filtergalerie mit Kunstfiltern und Vorschau"),
           ("print", "Drucken", "Seitenvorschau, Papier und Ränder, Druckerprofil, Schnittmarken und Kontaktbogen.", "Druckdialog mit Seitenvorschau"),
           ("history", "Protokoll", "Jeder Schritt im Protokoll, Schnappschüsse und ein Vorher/Nachher-Knopf.", "Protokoll mit Schnappschüssen")],
    s3_n="03", s3_k="Funktionen", s3_h="Weitere Funktionen",
    feats=[("Retusche", "Bereichsreparatur, Reparaturpinsel, Ausbessern, Kopierstempel, Verflüssigen und inhaltsbasiertes Füllen. Dazu Frequenztrennung und Abwedeln/Nachbelichten als Ebenen."),
           ("KI auf dem Gerät", "Objekte entfernen, Motiv und Himmel auswählen, hochskalieren auf der Grafikkarte. Die Modelle laufen lokal, kein Bild verlässt den Rechner."),
           ("Farbmanagement", "Eigene ICC-Engine mit allen Render-Intents, Dokumentprofilen, Softproof mit dem Profil der Druckerei und Farbumfang-Warnung."),
           ("Looks und LUTs", ".cube- und .3dl-Farbtabellen als Einstellungsebene, eingebaute Looks und Export der eigenen Korrekturen als LUT."),
           ("Text", "Eigene Textengine mit Zeichen- und Absatzformaten, Verkrümmen und Silbentrennung. Textebenen bleiben in Photoshop bearbeitbar."),
           ("Große Dateien", "Pixel liegen außerhalb des Java-Speichers, das Protokoll wird auf die Platte ausgelagert, Ebenen werden auf der Grafikkarte zusammengesetzt."),
           ("Auswählen", "Zauberstab, Schnellauswahl, Objektauswahl, Farbbereich und „Auswählen und maskieren“ mit Kantenverfeinerung."),
           ("Pinsel", "Pinselengine mit Formeigenschaften, Streuung, Übertragung und Farbeinstellungen. Grafiktabletts mit Druck, Tastenkürzel wie in Photoshop.")],
    and_k="Auch für Android", and_h="Auch auf dem Android-Tablet",
    and_p="Dieselbe Bearbeitung gibt es als Android-App für Tablets mit Stift: Druckstufen, Radierer am Stiftende, Handflächenerkennung. Beide Fassungen teilen sich denselben Kern, eine Datei sieht auf dem Tablet und am Rechner gleich aus.",
    and_btn1="APK von GitHub", and_btn2="F-Droid-Repository",
    and_alt="photographics auf einem Android-Tablet mit Ebenen und Looks",
    dl_k="Installieren", dl_h="photographics installieren",
    dl_p="photographics kommt als Flatpak aus einem eigenen, signierten Repository. Ein Klick öffnet die Installation in GNOME Software, Updates kommen danach automatisch.",
    dl_cmd="Oder im Terminal:", copy="Kopieren", copied="Kopiert",
    dl_btn="In GNOME Software öffnen", dl_all="Alle Downloads",
    dl_req="Linux mit Flatpak, x86_64. Android 8.1 oder neuer.",
    fd_h="Android über F-Droid", fd_p="Repository in F-Droid, Neo Store oder Droid-ify hinzufügen:",
    fd_fp="Fingerabdruck",
    join_k="Mitmachen", join_h="Eine frühe Vorschau",
    join_p=["photographics ist eine Vorschau. Das meiste funktioniert, manches fehlt oder ändert sich noch, an wichtigen Dateien also bitte mit Sicherungskopie arbeiten.",
            "Fehlerberichte, Übersetzungen und Mitentwickeln helfen sehr. Wer das Projekt mag: weitersagen, einen Stern auf GitHub geben oder in GNOME- und Linux-Foren davon erzählen."],
    join_b1="Issue auf GitHub", join_b2="Feedback per E-Mail",
    foot1="photographics · freie Software unter der GPL-3.0 · © 2026 Andreas Bartelmess",
    imp="Impressum und Datenschutz",
    tm="Adobe und Photoshop sind Marken von Adobe Inc.; photographics steht in keiner Verbindung zu Adobe. GNOME ist eine Marke der GNOME Foundation; photographics ist kein offizielles GNOME-Projekt.",
    photos="Fotos in den Screenshots von {a} auf Unsplash ({l}).", photos_and="und",
    lic="Unsplash-Lizenz",
),
"en": dict(
    lang="en", root="../", other="../", other_label="Deutsch", url=SITE + "/en/", img="-en",
    title="photographics – layer-based photo editor for GNOME and Linux",
    desc="Free photo editor for GNOME: layers, masks, adjustment layers, actions with a node editor, retouching and colour management. Opens and saves PSD, TIFF and GIMP files with all layers. Also for Android tablets.",
    nav=[("#actions", "Actions"), ("#files", "Files"), ("#features", "Features"), ("#android", "Android"), ("#contribute", "Contribute")],
    install="Install",
    eyebrow="Free software for GNOME · Version 0.7",
    h1="Photo editing with layers.<br>Made for GNOME.",
    lead="photographics is a photo editor with layers, masks and adjustment layers. It opens and saves Photoshop, TIFF and GIMP files with all their layers, and fits into the GNOME desktop with libadwaita.",
    cta1="Install the Flatpak", cta2="Source code on GitHub",
    hero_alt="photographics on GNOME: a landscape photo with two adjustment layers in the layers panel",
    stats=[("27", "blend modes as in Photoshop"), ("16", "adjustment layer types"), ("47", "effects in the filter gallery"), ("780+", "Photoshop test files as reference")],
    s1_n="01", s1_k="New in 0.7", s1_h="Actions with a node editor",
    s1_p=["Actions record your steps and play them back as one step, on the open image or on a whole folder. Every action is a graph in the <b>node editor</b>: simple ones are a chain, like in Photoshop; <b>branches</b> make several export sizes in one run, <b>conditions</b> split portrait from landscape.",
          "Every node shows a small preview of the image at that point. Adjustments in a node use the same controls as adjustment layers, and can be played back non-destructively as adjustment layers and smart filters. Photoshop actions (.atn) can be loaded and saved."],
    nodes_alt="Node editor: an action branches on a condition into two exports",
    s2_n="02", s2_k="Files", s2_h="The same file in photographics, Photoshop and GIMP",
    s2_p=["PSD and PSB with groups, masks, clipping masks, adjustment and fill layers, text layers, smart objects with smart filters, and layer styles. Filters, adjustments and blend modes are checked against more than 780 test files from Photoshop 2026, so files look the same in both programs.",
          "TIFF with Photoshop layers and GIMP files (XCF) with groups, masks and 32-bit channels work too. Anything photographics does not know is written back unchanged."],
    cards=[("gallery", "Filter gallery", "47 effects, stacked and live on the image, with zoom up to 800 %.", "Filter gallery with artistic filters and preview"),
           ("print", "Printing", "Page preview, paper and margins, printer profile, crop marks and contact sheet.", "Print dialog with page preview"),
           ("history", "History", "Every step in the history, snapshots and a before/after button.", "History panel with snapshots")],
    s3_n="03", s3_k="Features", s3_h="More features",
    feats=[("Retouching", "Spot healing, healing brush, patch, clone stamp, liquify and content-aware fill. Plus frequency separation and dodge & burn as layers."),
           ("On-device AI", "Remove objects, select subject and sky, upscale on the GPU. The models run locally; no image leaves your computer."),
           ("Colour management", "Own ICC engine with all rendering intents, document profiles, soft proofing with your print shop's profile and gamut warning."),
           ("Looks and LUTs", ".cube and .3dl colour lookup as an adjustment layer, built-in looks, and export of your own adjustments as a LUT."),
           ("Text", "Own text engine with character and paragraph styles, warp and hyphenation. Text layers stay editable in Photoshop."),
           ("Large files", "Pixels live outside the Java heap, the history is swapped to disk, and layers are composited on the GPU."),
           ("Selections", "Magic wand, quick selection, object selection, colour range, and Select and Mask with edge refinement."),
           ("Brushes", "Brush engine with shape dynamics, scattering, transfer and colour dynamics. Pen tablets with pressure, Photoshop-style shortcuts.")],
    and_k="Also for Android", and_h="Also on Android tablets",
    and_p="The same editing is available as an Android app for tablets with a pen: pressure, eraser end, palm rejection. Both versions share the same core, so a file looks the same on the tablet and on the desktop.",
    and_btn1="APK from GitHub", and_btn2="F-Droid repository",
    and_alt="photographics on an Android tablet with layers and looks",
    dl_k="Install", dl_h="Install photographics",
    dl_p="photographics comes as a Flatpak from its own signed repository. One click opens the installation in GNOME Software; updates arrive automatically after that.",
    dl_cmd="Or in a terminal:", copy="Copy", copied="Copied",
    dl_btn="Open in GNOME Software", dl_all="All downloads",
    dl_req="Linux with Flatpak, x86_64. Android 8.1 or newer.",
    fd_h="Android via F-Droid", fd_p="Add the repository in F-Droid, Neo Store or Droid-ify:",
    fd_fp="Fingerprint",
    join_k="Contribute", join_h="An early preview",
    join_p=["photographics is a preview. Most of it works, some things are missing or still change, so please keep a backup of important files.",
            "Bug reports, translations and code help a lot. If you like the project: tell others, star it on GitHub, or mention it in GNOME and Linux forums."],
    join_b1="Open an issue", join_b2="Feedback by e-mail",
    foot1="photographics · free software under the GPL-3.0 · © 2026 Andreas Bartelmess",
    imp="Legal notice and privacy",
    tm="Adobe and Photoshop are trademarks of Adobe Inc.; photographics is not affiliated with Adobe. GNOME is a trademark of the GNOME Foundation; photographics is not an official GNOME project.",
    photos="Photos in the screenshots by {a} on Unsplash ({l}).", photos_and="and",
    lic="Unsplash License",
),
}

PHOTOGS = [("Benjamin Voros", "https://unsplash.com/photos/landscape-photography-of-mountains-and-sky-9vZAW6Dp50s"),
           ("Janine Joles", "https://unsplash.com/photos/landscape-photo-of-mountains-CJIzia8PdV4"),
           ("Vitaly Gariev", "https://unsplash.com/photos/model-posing-for-photographer-in-studio-setting-MfNVQxUAZB0"),
           ("Masahiro Miyagi", "https://unsplash.com/photos/a-wet-city-street-at-night-with-neon-signs-uZA3P4sA3tM"),
           ("Nick Bolton", "https://unsplash.com/photos/person-holding-camera-on-mountain-during-daytime-RqQWevl2aqs")]

CSS = """
:root { --bg: #ffffff; --soft: #f5f5f5; --ink: #111111; --text: #4a4a4f; --mute: #8a8a90; --line: #eaeaea;
  --dark: #0c0c0c; --font: "Roboto", system-ui, -apple-system, "Segoe UI", sans-serif; --mono: ui-monospace, "SFMono-Regular", Menlo, monospace;
  --pad: clamp(22px, 4.5vw, 64px); --max: 1280px; }
* { box-sizing: border-box; }
html { scroll-behavior: smooth; scroll-padding-top: 76px; }
body { margin: 0; background: var(--bg); color: var(--ink); font-family: var(--font); font-size: 17px; line-height: 1.75; -webkit-font-smoothing: antialiased; }
img { max-width: 100%; height: auto; display: block; }
a { color: inherit; }
h1, h2, h3 { margin: 0; font-weight: 500; letter-spacing: -0.03em; text-wrap: balance; color: var(--ink); }
h2 { font-size: clamp(32px, 4vw, 56px); line-height: 1.08; margin-bottom: 26px; }
p { margin: 0 0 1.1em; color: var(--text); text-wrap: pretty; }
p b { color: var(--ink); font-weight: 500; }
code { font-family: var(--mono); font-size: 0.86em; }
.wrap { max-width: var(--max); margin: 0 auto; padding: 0 var(--pad); }
.center { text-align: center; }
.center p { margin-left: auto; margin-right: auto; }
.btn { display: inline-flex; align-items: center; justify-content: center; padding: 16px 30px; border-radius: 2px; font-weight: 500; font-size: 12.5px;
  letter-spacing: 0.12em; text-transform: uppercase; text-decoration: none; border: 1px solid var(--ink); transition: background .25s, color .25s, border-color .25s; }
.btn.primary { background: var(--ink); color: #fff; }
.btn.primary:hover { background: #333; border-color: #333; }
.btn.ghost { color: var(--ink); background: transparent; border-color: #d0d0d0; }
.btn.ghost:hover { border-color: var(--ink); }
.on-dark .btn.primary { background: #fff; color: var(--ink); border-color: #fff; }
.on-dark .btn.primary:hover { background: #e6e6e6; border-color: #e6e6e6; }
.on-dark .btn.ghost { color: #fff; border-color: #ffffff59; }
.on-dark .btn.ghost:hover { border-color: #fff; }
.actions { display: flex; flex-wrap: wrap; gap: 12px; }
.center .actions { justify-content: center; }
.link { font-size: 12.5px; font-weight: 500; letter-spacing: 0.12em; text-transform: uppercase; text-decoration: none; border-bottom: 1px solid currentColor; padding-bottom: 3px; }

/* Kopfzeile */
nav { position: fixed; inset: 0 0 auto; z-index: 20; height: 76px; display: flex; align-items: center; background: #ffffffeb;
  backdrop-filter: blur(14px); -webkit-backdrop-filter: blur(14px); transition: box-shadow .3s; }
nav.line { box-shadow: 0 1px 0 var(--line); }
nav .wrap { width: 100%; max-width: none; display: flex; align-items: center; gap: 40px; }
nav .brand { display: flex; align-items: center; gap: 10px; font-weight: 500; font-size: 18px; text-decoration: none; letter-spacing: -0.01em; }
nav .brand img { width: 28px; height: 28px; }
nav ul { display: flex; gap: 30px; list-style: none; margin: 0 auto; padding: 0; font-size: 12.5px; font-weight: 500; letter-spacing: 0.12em; text-transform: uppercase; }
nav ul a { text-decoration: none; color: var(--mute); transition: color .2s; }
nav ul a:hover { color: var(--ink); }
nav .right { display: flex; gap: 24px; align-items: center; }
nav .lang { text-decoration: none; color: var(--mute); font-size: 12.5px; font-weight: 500; letter-spacing: 0.12em; text-transform: uppercase; }
nav .btn { padding: 11px 20px; }
@media (max-width: 1020px) { nav ul { display: none; } nav .right { margin-left: auto; } }
@media (max-width: 520px) { nav .lang { display: none; } }

/* Kopf */
.hero { padding: clamp(150px, 16vw, 210px) 0 0; }
.hero h1 { font-size: clamp(42px, 6.4vw, 88px); line-height: 1.02; letter-spacing: -0.045em; max-width: 22ch; margin: 0 auto; }
.hero .lead { text-wrap: balance; font-size: clamp(18px, 1.5vw, 20px); max-width: 40em; margin: 34px auto 42px; }
.shot { margin: clamp(64px, 8vw, 110px) auto 0; max-width: 1520px; padding: 0 clamp(12px, 3vw, 40px); }
.shot img { border-radius: 6px; box-shadow: 0 50px 100px -40px #00000059, 0 0 0 1px #0000000d; }

/* Fakten */
.facts { padding: clamp(80px, 9vw, 130px) 0 0; }
.facts .wrap { display: grid; grid-template-columns: repeat(4, 1fr); gap: 40px; text-align: center; }
.facts b { display: block; font-size: clamp(36px, 3.6vw, 54px); font-weight: 300; letter-spacing: -0.03em; line-height: 1.1; margin-bottom: 8px; }
.facts span { font-size: 15px; color: var(--mute); }
@media (max-width: 860px) { .facts .wrap { grid-template-columns: 1fr 1fr; row-gap: 48px; } }

/* Bild und Text nebeneinander */
section.row { padding: clamp(110px, 13vw, 190px) 0 0; }
.media { display: grid; grid-template-columns: minmax(0, 7fr) minmax(0, 5fr); gap: clamp(36px, 6vw, 96px); align-items: center; }
.media.flip { grid-template-columns: minmax(0, 5fr) minmax(0, 7fr); }
.media.flip .img { order: 2; }
.media .img img { border-radius: 4px; box-shadow: 0 40px 80px -36px #00000059, 0 0 0 1px #0000000d; }
@media (max-width: 900px) { .media, .media.flip { grid-template-columns: 1fr; } .media.flip .img { order: 0; } }

/* Randloses Fotoband */
.band { position: relative; margin-top: clamp(110px, 13vw, 190px); min-height: min(88vh, 860px); display: flex; align-items: center; color: #fff;
  background: #111 center / cover no-repeat; }
.band::before { content: ""; position: absolute; inset: 0; background: linear-gradient(180deg, #0000004d, #000000a6); }
.band .wrap { position: relative; width: 100%; padding-top: 120px; padding-bottom: 120px; }
.band h2 { color: #fff; font-size: clamp(36px, 5vw, 76px); max-width: 16ch; margin-left: auto; margin-right: auto; }
.band p { text-wrap: balance; color: #ffffffd9; max-width: 44em; font-size: 18px; }

/* Raster */
.grid3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: clamp(24px, 3vw, 44px); margin-top: clamp(56px, 6vw, 84px); }
.tile { margin: 0; }
.tile .pic { overflow: hidden; border-radius: 4px; background: var(--soft); }
.tile img { transition: transform 1.1s cubic-bezier(.2,.7,.2,1); }
.tile:hover img { transform: scale(1.045); }
.tile h3 { font-size: 21px; margin: 26px 0 8px; }
.tile p { font-size: 16px; }
@media (max-width: 860px) { .grid3 { grid-template-columns: 1fr; } }

/* Funktionen */
.list { display: grid; grid-template-columns: 1fr 1fr; column-gap: clamp(40px, 7vw, 120px); row-gap: 44px; margin-top: clamp(56px, 6vw, 84px); max-width: 1080px; margin-left: auto; margin-right: auto; }
.list h3 { font-size: 21px; margin-bottom: 10px; }
.list p { margin: 0; }
@media (max-width: 760px) { .list { grid-template-columns: 1fr; } }

/* Dunkel */
.on-dark { background: var(--dark); color: #fff; }
.on-dark h2, .on-dark h3 { color: #fff; }
.on-dark p { color: #a9a9ae; }
section.android { margin-top: clamp(110px, 13vw, 190px); padding: clamp(100px, 12vw, 170px) 0; }
.android .img img { border-radius: 16px; border: 9px solid #000; box-shadow: 0 50px 110px -40px #000; }

section.dl { padding: clamp(110px, 13vw, 190px) 0; }
.dl .boxes { display: grid; grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr); gap: 24px; margin-top: clamp(56px, 6vw, 80px); text-align: left; }
.dl .box { background: var(--soft); padding: clamp(24px, 3.4vw, 48px); min-width: 0; }
.dl .box h3 { font-size: 22px; margin-bottom: 16px; }
.dl .box .actions { justify-content: flex-start; }
.cmd { display: flex; align-items: stretch; background: var(--dark); color: #f2f2f3; margin: 10px 0 20px; }
.cmd code { flex: 1; min-width: 0; padding: 16px 18px; overflow-x: auto; white-space: nowrap; font-size: 14px; }
.cmd button { border: 0; border-left: 1px solid #ffffff22; background: transparent; color: #fff; font: 500 11.5px var(--font); letter-spacing: .12em; text-transform: uppercase; padding: 0 18px; cursor: pointer; }
.cmd button:hover { background: #ffffff14; }
.fp { font-family: var(--mono); font-size: 12.5px; word-break: break-all; color: var(--mute); }
.req { font-size: 14px; color: var(--mute); margin-top: 32px; }
@media (max-width: 900px) { .dl .boxes { grid-template-columns: minmax(0, 1fr); } }

section.join { padding: clamp(110px, 13vw, 180px) 0 0; }
.join h2 { font-size: clamp(38px, 5.4vw, 80px); line-height: 1.02; }
footer { margin-top: clamp(110px, 13vw, 170px); border-top: 1px solid #ffffff17; padding: 40px 0 50px; font-size: 14px; }
footer .row { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 12px 32px; margin-bottom: 16px; color: #d0d0d4; }
footer p { color: #7d7d84; font-size: 13px; margin: 0 0 6px; }

/* Einblenden */
.rv { opacity: 0; transform: translateY(30px); transition: opacity 1s cubic-bezier(.2,.7,.2,1), transform 1s cubic-bezier(.2,.7,.2,1); }
.rv.in { opacity: 1; transform: none; }
@media (prefers-reduced-motion: reduce) { html { scroll-behavior: auto; } .rv { opacity: 1; transform: none; transition: none; } .tile img { transition: none; } }
.no-js .rv { opacity: 1; transform: none; }
"""

def nw(text):
    """Letztes Leerzeichen außerhalb von Tags durch ein geschütztes ersetzen (keine Witwenzeile)."""
    depth = 0; last = -1
    for i, ch in enumerate(text):
        if ch == "<": depth += 1
        elif ch == ">": depth -= 1
        elif ch == " " and depth == 0: last = i
    return text if last < 0 else text[:last] + "&nbsp;" + text[last + 1:]

def page(k):
    t = {key: (nw(v) if isinstance(v, str) and key not in ("lang", "root", "other", "other_label", "url", "img", "title", "desc", "install", "copy", "copied", "photos", "photos_and", "lic", "tm", "foot1", "imp") and not key.endswith("_alt") and "<br>" not in v else v)
         for key, v in T[k].items()}
    for key in ("s1_p", "s2_p", "join_p"): t[key] = [nw(x) for x in t[key]]
    t["stats"] = [(a, nw(b)) for a, b in t["stats"]]
    t["feats"] = [(h, nw(p)) for h, p in t["feats"]]
    t["cards"] = [(n, h, nw(p), alt) for n, h, p, alt in t["cards"]]
    r = t["root"]; im = t["img"]
    nav = "".join(f'<li><a href="{h}">{l}</a></li>' for h, l in t["nav"])
    ids = [h[1:] for h, _ in t["nav"]]
    facts = "".join(f'<div class="rv"><b>{a}</b><span>{b}</span></div>' for a, b in t["stats"])
    tiles = "".join(f"""
<figure class="tile rv"><div class="pic"><img src="{r}img/gnome-{n}{im}.jpg" alt="{alt}" width="1600" height="1006" loading="lazy"></div>
<h3>{h}</h3><p>{p}</p></figure>""" for n, h, p, alt in t["cards"])
    feats = "".join(f'<div class="rv"><h3>{h}</h3><p>{p}</p></div>' for h, p in t["feats"])
    photos = t["photos"].format(
        a=", ".join(f'<a href="{u}" rel="noopener">{n}</a>' for n, u in PHOTOGS[:-1]) + f' {t["photos_and"]} <a href="{PHOTOGS[-1][1]}" rel="noopener">{PHOTOGS[-1][0]}</a>',
        l=f'<a href="https://unsplash.com/license" rel="noopener">{t["lic"]}</a>')
    s1 = "".join(f"<p>{p}</p>" for p in t["s1_p"]); s2 = "".join(f"<p>{p}</p>" for p in t["s2_p"]); jp = "".join(f"<p>{p}</p>" for p in t["join_p"])
    ld = {"@context": "https://schema.org", "@type": "SoftwareApplication", "name": "photographics",
          "applicationCategory": "MultimediaApplication", "applicationSubCategory": "Photo editor",
          "operatingSystem": "Linux, Android", "softwareVersion": "0.7.0", "license": "https://www.gnu.org/licenses/gpl-3.0.html",
          "url": t["url"], "downloadUrl": "https://github.com/andreasbartelmess/photographics/releases/latest",
          "image": SITE + f"/img/gnome-main{im}.jpg", "description": t["desc"],
          "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR"},
          "author": {"@type": "Person", "name": "Andreas Bartelmess"}, "inLanguage": ["de", "en"]}
    return f"""<!DOCTYPE html>
<html lang="{t["lang"]}" class="no-js">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{t["title"]}</title>
<meta name="description" content="{t["desc"]}">
<link rel="canonical" href="{t["url"]}">
<link rel="alternate" hreflang="de" href="{SITE}/">
<link rel="alternate" hreflang="en" href="{SITE}/en/">
<link rel="alternate" hreflang="x-default" href="{SITE}/en/">
<meta property="og:type" content="website">
<meta property="og:site_name" content="photographics">
<meta property="og:title" content="{t["title"]}">
<meta property="og:description" content="{t["desc"]}">
<meta property="og:url" content="{t["url"]}">
<meta property="og:image" content="{SITE}/img/gnome-main{im}.jpg">
<meta property="og:image:width" content="2000">
<meta property="og:image:height" content="1257">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#ffffff">
<link rel="icon" href="{r}img/logo.svg" type="image/svg+xml">
<link rel="preload" href="{r}fonts/roboto-latin.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="{r}fonts/roboto.css">
<script type="application/ld+json">{json.dumps(ld, ensure_ascii=False)}</script>
<style>{CSS}</style>
</head>
<body>
<nav id="nav"><div class="wrap">
<a class="brand" href="#top"><img src="{r}img/logo.svg" alt="" width="28" height="28">photographics</a>
<ul>{nav}</ul>
<div class="right"><a class="lang" href="{t["other"]}" hreflang="{"en" if k == "de" else "de"}">{t["other_label"]}</a><a class="btn primary" href="#install">{t["install"]}</a></div>
</div></nav>

<header class="hero center" id="top">
<div class="wrap">
<h1 class="rv">{t["h1"]}</h1>
<p class="lead rv">{t["lead"]}</p>
<div class="actions rv">
<a class="btn primary" href="#install">{t["cta1"]}</a>
<a class="btn ghost" href="https://github.com/andreasbartelmess/photographics" rel="noopener">{t["cta2"]}</a>
</div>
</div>
<div class="shot rv"><img src="{r}img/gnome-main{im}.jpg" alt="{t["hero_alt"]}" width="2000" height="1257" fetchpriority="high"></div>
</header>

<section class="facts"><div class="wrap">{facts}</div></section>

<section class="row" id="{ids[0]}"><div class="wrap media">
<div class="img rv"><img src="{r}img/gnome-nodes{im}.jpg" alt="{t["nodes_alt"]}" width="1600" height="1006" loading="lazy"></div>
<div class="rv"><h2>{t["s1_h"]}</h2>{s1}</div>
</div></section>

<section class="band" id="{ids[1]}" style="background-image: url('{r}img/osaka-fertig.jpg')"><div class="wrap center">
<h2 class="rv">{t["s2_h"]}</h2>
<div class="rv">{s2}</div>
</div></section>

<section class="row" style="padding-top: clamp(80px, 9vw, 130px)"><div class="wrap">
<div class="grid3">{tiles}</div>
</div></section>

<section class="row" id="{ids[2]}"><div class="wrap">
<h2 class="center rv">{t["s3_h"]}</h2>
<div class="list">{feats}</div>
</div></section>

<section class="android on-dark" id="{ids[3]}"><div class="wrap media flip">
<div class="img rv"><img src="{r}img/editor-ebenen.jpg" alt="{t["and_alt"]}" width="1600" height="935" loading="lazy"></div>
<div class="rv">
<h2>{t["and_h"]}</h2>
<p>{t["and_p"]}</p>
<div class="actions" style="margin-top: 34px">
<a class="btn primary" href="https://github.com/andreasbartelmess/photographics/releases/latest" rel="noopener">{t["and_btn1"]}</a>
<a class="btn ghost" href="fdroidrepos://photographics.andreasbartelmess.de/fdroid/repo?fingerprint={FP}">{t["and_btn2"]}</a>
</div>
</div>
</div></section>

<section class="dl center" id="install"><div class="wrap">
<h2 class="rv">{t["dl_h"]}</h2>
<p class="rv" style="max-width: 40em">{t["dl_p"]}</p>
<div class="boxes">
<div class="box rv">
<h3>Linux · Flatpak</h3>
<div class="actions" style="margin: 18px 0 26px"><a class="btn primary" href="{r}flatpak/photographics.flatpakref">{t["dl_btn"]}</a>
<a class="btn ghost" href="https://github.com/andreasbartelmess/photographics/releases/latest" rel="noopener">{t["dl_all"]}</a></div>
<p style="margin-bottom: 0">{t["dl_cmd"]}</p>
<div class="cmd"><code>flatpak install --user {REF}</code><button type="button" data-copy="flatpak install --user {REF}">{t["copy"]}</button></div>
</div>
<div class="box rv">
<h3>{t["fd_h"]}</h3>
<p style="margin-bottom: 0">{t["fd_p"]}</p>
<div class="cmd"><code>{SITE}/fdroid/repo</code><button type="button" data-copy="{SITE}/fdroid/repo?fingerprint={FP}">{t["copy"]}</button></div>
<div class="fp">{t["fd_fp"]}: {FP}</div>
</div>
</div>
<p class="req">{t["dl_req"]}</p>
</div></section>

<section class="join on-dark" id="{ids[4]}"><div class="wrap media flip" style="align-items: end">
<h2 class="rv" style="margin: 0">{t["join_h"]}</h2>
<div class="rv">{jp}
<div class="actions" style="margin-top: 30px">
<a class="btn primary" href="https://github.com/andreasbartelmess/photographics/issues/new/choose" rel="noopener">{t["join_b1"]}</a>
<a class="btn ghost" href="mailto:info@andreasbartelmess.de">{t["join_b2"]}</a>
</div></div>
</div>
<footer><div class="wrap">
<div class="row"><span>{t["foot1"]}</span><a href="{r}impressum.html">{t["imp"]}</a></div>
<p>{t["tm"]}</p>
<p>{photos}</p>
</div></footer>
</section>

<script>
(() => {{
  document.documentElement.classList.remove("no-js");
  const nav = document.getElementById("nav");
  const onScroll = () => nav.classList.toggle("line", window.scrollY > 8);
  window.addEventListener("scroll", onScroll, {{ passive: true }}); onScroll();
  const io = new IntersectionObserver((es) => es.forEach((e) => {{
    if (!e.isIntersecting) return;
    const sib = [...e.target.parentElement.children].filter((c) => c.classList.contains("rv"));
    e.target.style.transitionDelay = Math.min(sib.indexOf(e.target), 4) * 100 + "ms";
    e.target.classList.add("in"); io.unobserve(e.target);
  }}), {{ rootMargin: "0px 0px -8% 0px" }});
  document.querySelectorAll(".rv").forEach((el) => io.observe(el));
  document.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", () => {{
    navigator.clipboard.writeText(b.dataset.copy).then(() => {{ const t = b.textContent; b.textContent = "{t["copied"]}"; setTimeout(() => b.textContent = t, 1600); }});
  }}));
}})();
</script>
</body>
</html>
"""

(OUT / "index.html").write_text(page("de"))
(OUT / "en").mkdir(exist_ok=True)
(OUT / "en" / "index.html").write_text(page("en"))
print("ok")
