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
    stats=[("27", "Mischmodi wie in Photoshop"), ("16", "Arten von Einstellungsebenen"), ("47", "Effekte in der Filtergalerie"), ("PSD · TIFF · XCF", "mit allen Ebenen lesen und schreiben")],
    s1_n="01", s1_k="Neu in 0.7", s1_h="Aktionen, die mitdenken",
    s1_p=["Aktionen nehmen Arbeitsschritte auf und spielen sie als einen Schritt wieder ab, auf dem offenen Bild oder auf einem ganzen Ordner. Jede Aktion ist ein Graph im <b>Knoteneditor</b>: einfache Abläufe sind eine Kette wie in Photoshop, mit <b>Verzweigungen</b> entstehen mehrere Exportgrößen aus einem Durchlauf, <b>Bedingungen</b> trennen Hoch- und Querformat.",
          "Jeder Knoten zeigt eine kleine Vorschau des Bildes an dieser Stelle. Korrekturen im Knoten haben dieselben Bedienfelder wie Einstellungsebenen, auf Wunsch werden sie nicht-destruktiv als Einstellungsebenen und Smartfilter angelegt. Photoshop-Aktionen (.atn) lassen sich laden und speichern."],
    nodes_alt="Knoteneditor: eine Aktion verzweigt nach einer Bedingung in zwei Exporte",
    s2_n="02", s2_k="Dateien", s2_h="Dieselbe Datei in photographics, Photoshop und GIMP",
    s2_p=["PSD und PSB mit Gruppen, Masken, Schnittmasken, Einstellungs- und Füllebenen, Textebenen, Smartobjekten mit Smartfiltern und Ebenenstilen. Filter, Korrekturen und Mischmodi sind an über 780 Testdateien aus Photoshop 2026 abgeglichen, damit Dateien in beiden Programmen gleich aussehen.",
          "TIFF mit Photoshop-Ebenen und GIMP-Dateien (XCF) mit Gruppen, Masken und 32-Bit-Kanälen gehen ebenso. Was photographics nicht kennt, wird unverändert zurückgeschrieben."],
    cards=[("gallery", "Filtergalerie", "47 Effekte, übereinander gestapelt und live auf dem Bild, mit Zoom bis 800 %.", "Filtergalerie mit Kunstfiltern und Vorschau"),
           ("print", "Drucken", "Seitenvorschau, Papier und Ränder, Druckerprofil, Schnittmarken und Kontaktbogen.", "Druckdialog mit Seitenvorschau"),
           ("history", "Protokoll", "Jeder Schritt im Protokoll, Schnappschüsse und ein Vorher/Nachher-Knopf.", "Protokoll mit Schnappschüssen")],
    s3_n="03", s3_k="Funktionen", s3_h="Was sonst noch drin ist",
    feats=[("Retusche", "Bereichsreparatur, Reparaturpinsel, Ausbessern, Kopierstempel, Verflüssigen und inhaltsbasiertes Füllen. Dazu Frequenztrennung und Abwedeln/Nachbelichten als Ebenen."),
           ("KI auf dem Gerät", "Objekte entfernen, Motiv und Himmel auswählen, hochskalieren auf der Grafikkarte. Die Modelle laufen lokal, kein Bild verlässt den Rechner."),
           ("Farbmanagement", "Eigene ICC-Engine mit allen Render-Intents, Dokumentprofilen, Softproof mit dem Profil der Druckerei und Farbumfang-Warnung."),
           ("Looks und LUTs", ".cube- und .3dl-Farbtabellen als Einstellungsebene, eingebaute Looks und Export der eigenen Korrekturen als LUT."),
           ("Text", "Eigene Textengine mit Zeichen- und Absatzformaten, Verkrümmen und Silbentrennung. Textebenen bleiben in Photoshop bearbeitbar."),
           ("Große Dateien", "Pixel liegen außerhalb des Java-Speichers, das Protokoll wird auf die Platte ausgelagert, Ebenen werden auf der Grafikkarte zusammengesetzt."),
           ("Auswählen", "Zauberstab, Schnellauswahl, Objektauswahl, Farbbereich und „Auswählen und maskieren“ mit Kantenverfeinerung."),
           ("Pinsel", "Pinselengine mit Formeigenschaften, Streuung, Übertragung und Farbeinstellungen. Grafiktabletts mit Druck, Tastenkürzel wie in Photoshop.")],
    and_k="Auch für Android", and_h="Unterwegs auf dem Tablet weiterarbeiten",
    and_p="Dieselbe Bearbeitung gibt es als Android-App für Tablets mit Stift: Druckstufen, Radierer am Stiftende, Handflächenerkennung. Beide Fassungen teilen sich denselben Kern, eine Datei sieht auf dem Tablet und am Rechner gleich aus.",
    and_btn1="APK von GitHub", and_btn2="F-Droid-Repository",
    and_alt="photographics auf einem Android-Tablet mit Ebenen und Looks",
    dl_k="Installieren", dl_h="In einer Minute auf dem Rechner",
    dl_p="photographics kommt als Flatpak aus einem eigenen, signierten Repository. Ein Klick öffnet die Installation in GNOME Software, Updates kommen danach automatisch.",
    dl_cmd="Oder im Terminal:", copy="Kopieren", copied="Kopiert",
    dl_btn="In GNOME Software öffnen", dl_all="Alle Downloads",
    dl_req="Linux mit Flatpak, x86_64. Android 8.1 oder neuer.",
    fd_h="Android über F-Droid", fd_p="Repository in F-Droid, Neo Store oder Droid-ify hinzufügen:",
    fd_fp="Fingerabdruck",
    join_k="Mitmachen", join_h="Noch früh, aber schon brauchbar",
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
    stats=[("27", "blend modes as in Photoshop"), ("16", "adjustment layer types"), ("47", "effects in the filter gallery"), ("PSD · TIFF · XCF", "read and written with all layers")],
    s1_n="01", s1_k="New in 0.7", s1_h="Actions that think ahead",
    s1_p=["Actions record your steps and play them back as one step, on the open image or on a whole folder. Every action is a graph in the <b>node editor</b>: simple ones are a chain, like in Photoshop; <b>branches</b> make several export sizes in one run, <b>conditions</b> split portrait from landscape.",
          "Every node shows a small preview of the image at that point. Adjustments in a node use the same controls as adjustment layers, and can be played back non-destructively as adjustment layers and smart filters. Photoshop actions (.atn) can be loaded and saved."],
    nodes_alt="Node editor: an action branches on a condition into two exports",
    s2_n="02", s2_k="Files", s2_h="The same file in photographics, Photoshop and GIMP",
    s2_p=["PSD and PSB with groups, masks, clipping masks, adjustment and fill layers, text layers, smart objects with smart filters, and layer styles. Filters, adjustments and blend modes are checked against more than 780 test files from Photoshop 2026, so files look the same in both programs.",
          "TIFF with Photoshop layers and GIMP files (XCF) with groups, masks and 32-bit channels work too. Anything photographics does not know is written back unchanged."],
    cards=[("gallery", "Filter gallery", "47 effects, stacked and live on the image, with zoom up to 800 %.", "Filter gallery with artistic filters and preview"),
           ("print", "Printing", "Page preview, paper and margins, printer profile, crop marks and contact sheet.", "Print dialog with page preview"),
           ("history", "History", "Every step in the history, snapshots and a before/after button.", "History panel with snapshots")],
    s3_n="03", s3_k="Features", s3_h="What else is inside",
    feats=[("Retouching", "Spot healing, healing brush, patch, clone stamp, liquify and content-aware fill. Plus frequency separation and dodge & burn as layers."),
           ("On-device AI", "Remove objects, select subject and sky, upscale on the GPU. The models run locally; no image leaves your computer."),
           ("Colour management", "Own ICC engine with all rendering intents, document profiles, soft proofing with your print shop's profile and gamut warning."),
           ("Looks and LUTs", ".cube and .3dl colour lookup as an adjustment layer, built-in looks, and export of your own adjustments as a LUT."),
           ("Text", "Own text engine with character and paragraph styles, warp and hyphenation. Text layers stay editable in Photoshop."),
           ("Large files", "Pixels live outside the Java heap, the history is swapped to disk, and layers are composited on the GPU."),
           ("Selections", "Magic wand, quick selection, object selection, colour range, and Select and Mask with edge refinement."),
           ("Brushes", "Brush engine with shape dynamics, scattering, transfer and colour dynamics. Pen tablets with pressure, Photoshop-style shortcuts.")],
    and_k="Also for Android", and_h="Keep working on a tablet",
    and_p="The same editing is available as an Android app for tablets with a pen: pressure, eraser end, palm rejection. Both versions share the same core, so a file looks the same on the tablet and on the desktop.",
    and_btn1="APK from GitHub", and_btn2="F-Droid repository",
    and_alt="photographics on an Android tablet with layers and looks",
    dl_k="Install", dl_h="On your desktop in a minute",
    dl_p="photographics comes as a Flatpak from its own signed repository. One click opens the installation in GNOME Software; updates arrive automatically after that.",
    dl_cmd="Or in a terminal:", copy="Copy", copied="Copied",
    dl_btn="Open in GNOME Software", dl_all="All downloads",
    dl_req="Linux with Flatpak, x86_64. Android 8.1 or newer.",
    fd_h="Android via F-Droid", fd_p="Add the repository in F-Droid, Neo Store or Droid-ify:",
    fd_fp="Fingerprint",
    join_k="Contribute", join_h="Early, but already useful",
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
:root { --bg: #ffffff; --soft: #f4f4f5; --ink: #0d0d0f; --text: #3b3c41; --mute: #74757c; --line: #e4e4e8;
  --dark: #0f0f11; --dark2: #1a1a1d; --accent: #3584e4;
  --font: "Roboto", system-ui, -apple-system, "Segoe UI", sans-serif; --mono: ui-monospace, "SFMono-Regular", Menlo, monospace;
  --pad: clamp(20px, 5vw, 72px); --max: 1360px; }
* { box-sizing: border-box; }
html { scroll-behavior: smooth; scroll-padding-top: 80px; }
body { margin: 0; background: var(--bg); color: var(--ink); font-family: var(--font); font-size: 18px; line-height: 1.7; -webkit-font-smoothing: antialiased; }
img { max-width: 100%; height: auto; display: block; }
a { color: inherit; }
h1, h2, h3 { margin: 0; font-weight: 500; letter-spacing: -0.025em; text-wrap: balance; }
p { margin: 0 0 1.1em; color: var(--text); text-wrap: pretty; }
p b { color: var(--ink); font-weight: 500; }
code { font-family: var(--mono); font-size: 0.86em; }
.wrap { max-width: var(--max); margin: 0 auto; padding: 0 var(--pad); }
.kicker { display: flex; gap: 14px; align-items: baseline; font-size: 13px; font-weight: 500; letter-spacing: 0.14em; text-transform: uppercase; color: var(--mute); margin-bottom: 28px; }
.kicker .n { color: var(--ink); }
.kicker .n::after { content: ""; display: inline-block; width: 44px; height: 1px; background: currentColor; margin-left: 14px; vertical-align: middle; }
.btn { display: inline-flex; align-items: center; gap: 10px; padding: 15px 28px; border-radius: 0; font-weight: 500; font-size: 15px; letter-spacing: 0.02em;
  text-decoration: none; border: 1px solid var(--ink); transition: background .2s, color .2s, border-color .2s; }
.btn.primary { background: var(--ink); color: #fff; }
.btn.primary:hover { background: #2a2a2e; }
.btn.ghost { color: var(--ink); background: transparent; }
.btn.ghost:hover { background: var(--ink); color: #fff; }
.dark .btn.primary { background: #fff; color: var(--ink); border-color: #fff; }
.dark .btn.primary:hover { background: #e8e8ea; }
.dark .btn.ghost { color: #fff; border-color: #ffffff55; }
.dark .btn.ghost:hover { background: #fff; color: var(--ink); border-color: #fff; }
.btn .arrow { transition: transform .2s; }
.btn:hover .arrow { transform: translateX(4px); }
.actions { display: flex; flex-wrap: wrap; gap: 12px; }

/* Kopfzeile */
nav { position: fixed; inset: 0 0 auto; z-index: 20; height: 72px; display: flex; align-items: center; background: #ffffffe8;
  backdrop-filter: blur(14px); -webkit-backdrop-filter: blur(14px); border-bottom: 1px solid transparent; transition: border-color .3s; }
nav.line { border-bottom-color: var(--line); }
nav .wrap { width: 100%; display: flex; align-items: center; gap: 36px; }
nav .brand { display: flex; align-items: center; gap: 10px; font-weight: 500; font-size: 19px; text-decoration: none; letter-spacing: -0.01em; }
nav .brand img { width: 30px; height: 30px; }
nav ul { display: flex; gap: 28px; list-style: none; margin: 0; padding: 0; font-size: 15px; }
nav ul a { text-decoration: none; color: var(--text); position: relative; }
nav ul a::after { content: ""; position: absolute; left: 0; right: 100%; bottom: -4px; height: 1px; background: var(--ink); transition: right .25s; }
nav ul a:hover { color: var(--ink); }
nav ul a:hover::after { right: 0; }
nav .right { margin-left: auto; display: flex; gap: 22px; align-items: center; font-size: 15px; }
nav .lang { text-decoration: none; color: var(--mute); }
nav .btn { padding: 10px 20px; font-size: 14px; }
@media (max-width: 980px) { nav ul { display: none; } }
@media (max-width: 520px) { nav .lang { display: none; } }

/* Kopf */
.hero { padding: clamp(130px, 17vw, 200px) 0 0; }
.hero .eyebrow { font-size: 13px; font-weight: 500; letter-spacing: 0.14em; text-transform: uppercase; color: var(--mute); margin-bottom: 28px; display: flex; align-items: center; gap: 12px; }
.hero .eyebrow::before { content: ""; width: 8px; height: 8px; border-radius: 50%; background: var(--accent); }
.hero h1 { font-size: clamp(44px, 7.6vw, 116px); line-height: 0.98; letter-spacing: -0.045em; max-width: 15ch; }
.hero .intro { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 0.9fr); gap: clamp(28px, 6vw, 96px); align-items: end; margin-top: clamp(36px, 5vw, 64px); }
.hero .lead { font-size: clamp(18px, 1.6vw, 21px); margin: 0; }
.hero .actions { justify-content: flex-end; }
@media (max-width: 860px) { .hero .intro { grid-template-columns: 1fr; } .hero .actions { justify-content: flex-start; } }
.shot { margin: clamp(56px, 7vw, 96px) auto 0; max-width: calc(var(--max) + 160px); padding: 0 clamp(0px, 2vw, 24px); }
.shot img, .frame img { border-radius: 10px; box-shadow: 0 40px 90px -30px #0006, 0 0 0 1px #0000000f; }

/* Kennzahlen */
.stats { border-top: 1px solid var(--line); border-bottom: 1px solid var(--line); margin-top: clamp(72px, 9vw, 128px); }
.stats .wrap { display: grid; grid-template-columns: repeat(4, 1fr); }
.stats div.s { padding: 40px 28px 40px 0; }
.stats div.s + div.s { padding-left: 28px; border-left: 1px solid var(--line); }
.stats b { display: block; font-size: clamp(30px, 3.4vw, 50px); font-weight: 500; letter-spacing: -0.03em; line-height: 1.1; white-space: nowrap; }
.stats span { font-size: 15px; color: var(--mute); }
@media (max-width: 860px) { .stats .wrap { grid-template-columns: 1fr 1fr; padding: 0; } .stats div.s, .stats div.s + div.s { padding: 28px var(--pad); border-left: 0; } .stats div.s:nth-child(even) { border-left: 1px solid var(--line); padding-left: 20px; } .stats div.s:nth-child(n+3) { border-top: 1px solid var(--line); } .stats b { font-size: 30px; white-space: normal; } }

/* Kapitel */
section.ch { padding: clamp(96px, 12vw, 176px) 0 0; }
.split { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: clamp(32px, 6vw, 104px); align-items: start; }
.split h2 { font-size: clamp(36px, 4.8vw, 72px); line-height: 1.02; }
@media (max-width: 860px) { .split { grid-template-columns: 1fr; } }
.frame { margin-top: clamp(48px, 6vw, 80px); }

.cards { display: grid; grid-template-columns: repeat(3, 1fr); gap: clamp(20px, 2.6vw, 40px); margin-top: clamp(64px, 8vw, 112px); }
.card img { border-radius: 8px; box-shadow: 0 24px 60px -28px #0005, 0 0 0 1px #0000000f; transition: transform .5s cubic-bezier(.2,.7,.2,1); }
.card:hover img { transform: translateY(-6px); }
.card h3 { font-size: 22px; margin: 26px 0 8px; }
.card p { font-size: 16px; }
@media (max-width: 860px) { .cards { grid-template-columns: 1fr; } }

.feats { display: grid; grid-template-columns: repeat(4, 1fr); border-top: 1px solid var(--line); margin-top: clamp(48px, 6vw, 80px); }
.feats div { padding: 36px 28px 30px 0; border-bottom: 1px solid var(--line); }
.feats div:not(:nth-child(4n+1)) { padding-left: 28px; border-left: 1px solid var(--line); }
.feats h3 { font-size: 20px; margin-bottom: 12px; }
.feats p { font-size: 15.5px; margin: 0; }
@media (max-width: 1100px) { .feats { grid-template-columns: 1fr 1fr; } .feats div:not(:nth-child(4n+1)) { padding-left: 0; border-left: 0; } .feats div:nth-child(even) { padding-left: 28px; border-left: 1px solid var(--line); } }
@media (max-width: 600px) { .feats { grid-template-columns: 1fr; } .feats div:nth-child(even) { padding-left: 0; border-left: 0; } }

/* Dunkle Bänder */
.dark { background: var(--dark); color: #fff; }
.dark p { color: #b9b9c0; }
.dark .kicker { color: #8d8d95; }
.dark .kicker .n { color: #fff; }
section.android { margin-top: clamp(96px, 12vw, 176px); padding: clamp(88px, 11vw, 160px) 0; overflow: hidden; }
.android .grid { display: grid; grid-template-columns: minmax(0, 0.85fr) minmax(0, 1.15fr); gap: clamp(32px, 6vw, 96px); align-items: center; }
.android h2 { font-size: clamp(34px, 4.2vw, 62px); line-height: 1.04; margin-bottom: 28px; }
.android img { border-radius: 18px; box-shadow: 0 40px 100px -30px #000; border: 10px solid #000; }
@media (max-width: 860px) { .android .grid { grid-template-columns: 1fr; } }

section.dl { padding: clamp(96px, 12vw, 176px) 0; }
.dl .boxes { display: grid; grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr); gap: clamp(20px, 3vw, 40px); margin-top: clamp(48px, 6vw, 72px); }
.dl .box { background: var(--soft); padding: clamp(22px, 3.4vw, 48px); min-width: 0; }
.dl .box h3 { font-size: 24px; margin-bottom: 14px; }
.cmd { display: flex; align-items: stretch; background: var(--dark); color: #f2f2f3; margin: 10px 0 22px; }
.cmd code { flex: 1; min-width: 0; padding: 16px 18px; overflow-x: auto; white-space: nowrap; font-size: 14px; }
.cmd button { border: 0; border-left: 1px solid #ffffff22; background: transparent; color: #fff; font: 500 13px var(--font); padding: 0 18px; cursor: pointer; letter-spacing: .04em; }
.cmd button:hover { background: #ffffff14; }
.fp { font-family: var(--mono); font-size: 12.5px; word-break: break-all; color: var(--mute); }
.req { font-size: 14px; color: var(--mute); margin-top: 28px; }
@media (max-width: 900px) { .dl .boxes { grid-template-columns: minmax(0, 1fr); } }

section.join { padding: clamp(88px, 11vw, 160px) 0 0; }
.join h2 { font-size: clamp(38px, 5.6vw, 84px); line-height: 1.0; max-width: 14ch; }
.join .split { align-items: end; }

footer { border-top: 1px solid #ffffff1a; margin-top: clamp(88px, 11vw, 160px); padding: 44px 0 52px; font-size: 14px; color: #8d8d95; }
footer .row { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 12px 32px; margin-bottom: 18px; color: #cfcfd4; }
footer p { color: #8d8d95; font-size: 13px; margin: 0 0 6px; }

/* Einblenden beim Scrollen */
.rv { opacity: 0; transform: translateY(36px); transition: opacity .9s cubic-bezier(.2,.7,.2,1), transform .9s cubic-bezier(.2,.7,.2,1); }
.rv.in { opacity: 1; transform: none; }
@media (prefers-reduced-motion: reduce) { html { scroll-behavior: auto; } .rv { opacity: 1; transform: none; transition: none; } }
.no-js .rv { opacity: 1; transform: none; }
"""

def page(k):
    t = T[k]
    r = t["root"]; im = t["img"]
    nav = "".join(f'<li><a href="{h}">{l}</a></li>' for h, l in t["nav"])
    ids = [h[1:] for h, _ in t["nav"]]  # aktionen/dateien/funktionen/android/mitmachen
    stats = "".join(f'<div class="s rv"><b>{a}</b><span>{b}</span></div>' for a, b in t["stats"])
    cards = "".join(f'''
<figure class="card rv"><img src="{r}img/gnome-{n}{im}.jpg" alt="{alt}" width="1600" height="1006" loading="lazy">
<h3>{h}</h3><p>{p}</p></figure>''' for n, h, p, alt in t["cards"])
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
    return f'''<!DOCTYPE html>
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
<a class="brand" href="#top"><img src="{r}img/logo.svg" alt="" width="30" height="30">photographics</a>
<ul>{nav}</ul>
<div class="right"><a class="lang" href="{t["other"]}" hreflang="{"en" if k == "de" else "de"}">{t["other_label"]}</a><a class="btn primary" href="#{ids[-1] if False else 'install'}">{t["install"]}</a></div>
</div></nav>

<header class="hero" id="top">
<div class="wrap">
<div class="eyebrow">{t["eyebrow"]}</div>
<h1>{t["h1"]}</h1>
<div class="intro">
<p class="lead">{t["lead"]}</p>
<div class="actions">
<a class="btn primary" href="#install">{t["cta1"]} <span class="arrow">→</span></a>
<a class="btn ghost" href="https://github.com/andreasbartelmess/photographics" rel="noopener">{t["cta2"]}</a>
</div>
</div>
</div>
<div class="shot rv"><img src="{r}img/gnome-main{im}.jpg" alt="{t["hero_alt"]}" width="2000" height="1257" fetchpriority="high"></div>
</header>

<section class="stats"><div class="wrap">{stats}</div></section>

<section class="ch" id="{ids[0]}"><div class="wrap">
<div class="split">
<div class="rv"><div class="kicker"><span class="n">{t["s1_n"]}</span>{t["s1_k"]}</div><h2>{t["s1_h"]}</h2></div>
<div class="rv">{s1}</div>
</div>
<div class="frame rv"><img src="{r}img/gnome-nodes{im}.jpg" alt="{t["nodes_alt"]}" width="1600" height="1006" loading="lazy"></div>
</div></section>

<section class="ch" id="{ids[1]}"><div class="wrap">
<div class="split">
<div class="rv"><div class="kicker"><span class="n">{t["s2_n"]}</span>{t["s2_k"]}</div><h2>{t["s2_h"]}</h2></div>
<div class="rv">{s2}</div>
</div>
<div class="cards">{cards}</div>
</div></section>

<section class="ch" id="{ids[2]}"><div class="wrap">
<div class="rv"><div class="kicker"><span class="n">{t["s3_n"]}</span>{t["s3_k"]}</div><h2 style="font-size: clamp(36px, 4.8vw, 72px); line-height: 1.02">{t["s3_h"]}</h2></div>
<div class="feats">{feats}</div>
</div></section>

<section class="android dark" id="{ids[3]}"><div class="wrap grid">
<div class="rv">
<div class="kicker"><span class="n">04</span>{t["and_k"]}</div>
<h2>{t["and_h"]}</h2>
<p>{t["and_p"]}</p>
<div class="actions" style="margin-top: 32px">
<a class="btn primary" href="https://github.com/andreasbartelmess/photographics/releases/latest" rel="noopener">{t["and_btn1"]}</a>
<a class="btn ghost" href="fdroidrepos://photographics.andreasbartelmess.de/fdroid/repo?fingerprint={FP}">{t["and_btn2"]}</a>
</div>
</div>
<div class="rv"><img src="{r}img/editor-ebenen.jpg" alt="{t["and_alt"]}" width="1600" height="935" loading="lazy"></div>
</div></section>

<section class="dl" id="install"><div class="wrap">
<div class="split">
<div class="rv"><div class="kicker"><span class="n">05</span>{t["dl_k"]}</div><h2>{t["dl_h"]}</h2></div>
<div class="rv"><p>{t["dl_p"]}</p></div>
</div>
<div class="boxes">
<div class="box rv">
<h3>Linux · Flatpak</h3>
<div class="actions" style="margin: 18px 0 26px"><a class="btn primary" href="{r}flatpak/photographics.flatpakref">{t["dl_btn"]} <span class="arrow">→</span></a>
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

<section class="join dark" id="{ids[4]}"><div class="wrap">
<div class="split">
<div class="rv"><div class="kicker"><span class="n">06</span>{t["join_k"]}</div><h2>{t["join_h"]}</h2></div>
<div class="rv">{jp}
<div class="actions" style="margin-top: 30px">
<a class="btn primary" href="https://github.com/andreasbartelmess/photographics/issues/new/choose" rel="noopener">{t["join_b1"]}</a>
<a class="btn ghost" href="mailto:info@andreasbartelmess.de">{t["join_b2"]}</a>
</div></div>
</div>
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
  // Einblenden beim Scrollen (Staffelung innerhalb einer Gruppe)
  const io = new IntersectionObserver((es) => es.forEach((e) => {{
    if (!e.isIntersecting) return;
    const sib = [...e.target.parentElement.children].filter((c) => c.classList.contains("rv"));
    e.target.style.transitionDelay = Math.min(sib.indexOf(e.target), 4) * 90 + "ms";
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
'''

(OUT / "index.html").write_text(page("de"))
(OUT / "en").mkdir(exist_ok=True)
(OUT / "en" / "index.html").write_text(page("en"))
print("ok")
