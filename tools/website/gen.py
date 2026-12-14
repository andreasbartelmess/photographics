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
    nav=[("#aktionen", "Aktionen"), ("#dateien", "Dateien"), ("#funktionen", "Funktionen"), ("#android", "Android"), ("#mitmachen", "Mitmachen"), ("blog/", "Blog")],
    locale="de_DE", og_alt="photographics unter GNOME mit Ebenenbedienfeld und Einstellungsebenen",
    blog_k="Blog", blog_h="Aus dem Blog", blog_all="Alle Beiträge",
    blog_title="Blog – photographics", blog_h1="Blog",
    blog_desc="Neuigkeiten, Versionen und Anleitungen zu photographics, dem freien Fotoeditor mit Ebenen für GNOME, Linux und Android-Tablets.",
    blog_lead="Neue Versionen, Anleitungen und Hintergründe zu photographics.",
    feed="RSS-Feed", home="Startseite", by="Andreas Bartelmess",
    months=["Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"],
    more_h="Weitere Beiträge",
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
    nav=[("#actions", "Actions"), ("#files", "Files"), ("#features", "Features"), ("#android", "Android"), ("#contribute", "Contribute"), ("blog/", "Blog")],
    locale="en_US", og_alt="photographics on GNOME with the layers panel and adjustment layers",
    blog_k="Blog", blog_h="From the blog", blog_all="All posts",
    blog_title="Blog – photographics", blog_h1="Blog",
    blog_desc="News, releases and how-tos for photographics, the free layer-based photo editor for GNOME, Linux and Android tablets.",
    blog_lead="New releases, how-tos and background on photographics.",
    feed="RSS feed", home="Home", by="Andreas Bartelmess",
    months=["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"],
    more_h="More posts",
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
.join h2 { font-size: clamp(38px, 4.6vw, 64px); line-height: 1.04; }
footer { margin-top: clamp(110px, 13vw, 170px); border-top: 1px solid #ffffff17; padding: 40px 0 50px; font-size: 14px; }
footer .row { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 12px 32px; margin-bottom: 16px; color: #d0d0d4; }
footer p { color: #7d7d84; font-size: 13px; margin: 0 0 6px; }

/* Einblenden */
.rv { opacity: 0; transform: translateY(30px); transition: opacity 1s cubic-bezier(.2,.7,.2,1), transform 1s cubic-bezier(.2,.7,.2,1); }
.rv.in { opacity: 1; transform: none; }
@media (prefers-reduced-motion: reduce) { html { scroll-behavior: auto; } .rv { opacity: 1; transform: none; transition: none; } .tile img { transition: none; } }
.no-js .rv { opacity: 1; transform: none; }
"""

import datetime, html, re

BLOG_CSS = """
/* Unterseiten (Blog, 404) */
.sub { padding: clamp(130px, 13vw, 180px) 0 0; }
.crumbs { font-size: 12.5px; font-weight: 500; letter-spacing: 0.12em; text-transform: uppercase; color: var(--mute); margin: 0 0 26px; }
.crumbs a { text-decoration: none; color: var(--mute); } .crumbs a:hover { color: var(--ink); }
.sub h1 { font-size: clamp(38px, 5.2vw, 72px); line-height: 1.04; letter-spacing: -0.04em; max-width: 20ch; }
.sub .lead { font-size: clamp(18px, 1.5vw, 20px); max-width: 40em; margin: 26px 0 0; }
.meta { font-size: 14px; color: var(--mute); margin: 22px 0 0; }
.post { max-width: 760px; margin: 0 auto; }
.post .cover { margin: clamp(44px, 5vw, 70px) 0; }
.post .cover img { border-radius: 4px; box-shadow: 0 40px 80px -36px #00000059, 0 0 0 1px #0000000d; }
.post h2 { font-size: clamp(25px, 2.4vw, 32px); line-height: 1.2; margin: 2em 0 0.7em; }
.post h3 { font-size: 21px; margin: 1.8em 0 0.6em; }
.post ul, .post ol { color: var(--text); margin: 0 0 1.1em; padding-left: 1.2em; }
.post li { margin-bottom: 0.4em; }
.post li b { color: var(--ink); font-weight: 500; }
.post p a, .post li a { text-underline-offset: 3px; }
.post pre { background: var(--dark); color: #f2f2f3; padding: 16px 18px; overflow-x: auto; margin: 0 0 1.4em; }
.post pre code { font-size: 14px; }
.post :not(pre) > code { background: var(--soft); padding: 2px 5px; border-radius: 3px; }
.tile a { text-decoration: none; display: block; }
.tile a .pic { aspect-ratio: 1600 / 1006; }
.tile a .pic img { width: 100%; height: 100%; object-fit: cover; }
.tile a h3 { line-height: 1.3; }
.tile .date { display: block; font-size: 14px; color: var(--mute); margin-top: 22px; }
.tile .date + h3 { margin-top: 6px; }
.tile a:hover h3 { text-decoration: underline; text-underline-offset: 4px; }
.feedlink { margin-top: clamp(48px, 5vw, 70px); }
section#blog { padding: 0; }
section#blog .feedlink { margin: clamp(48px, 5vw, 70px) 0 0; }
section.join { margin-top: clamp(90px, 10vw, 140px); }
section.foot { margin-top: clamp(110px, 13vw, 170px); }
section.foot footer { margin-top: 0; border-top: 0; }
"""

def jpeg_size(path):
    """Breite und Höhe eines JPEG aus dem SOF-Abschnitt (ohne Pillow)."""
    b = path.read_bytes(); i = 2
    while i < len(b):
        if b[i] != 0xFF: i += 1; continue
        m = b[i + 1]; ln = int.from_bytes(b[i + 2:i + 4], "big")
        if m in (0xC0, 0xC1, 0xC2): return int.from_bytes(b[i + 7:i + 9], "big"), int.from_bytes(b[i + 5:i + 7], "big")
        i += 2 + ln
    raise ValueError(path)

def picture(src, alt, w, h, attrs='loading="lazy"', root=""):
    """<picture> mit WebP-Fassung, falls img/*.webp neben dem JPEG liegt."""
    webp = src[:-4] + ".webp"
    img = f'<img src="{root}{src}" alt="{html.escape(alt)}" width="{w}" height="{h}" {attrs}>'
    if (OUT / webp).exists(): return f'<picture><source srcset="{root}{webp}" type="image/webp">{img}</picture>'
    return img

def bg_image(src, root):
    webp = src[:-4] + ".webp"
    if (OUT / webp).exists():
        return f"background-image: url('{root}{src}'); background-image: image-set(url('{root}{webp}') type('image/webp'), url('{root}{src}') type('image/jpeg'))"
    return f"background-image: url('{root}{src}')"

def inline(text):
    """Markdown im Fließtext: `code`, **fett**, *kursiv*, [Link](Adresse)."""
    parts = re.split(r"(`[^`]+`)", text); out = []
    for part in parts:
        if part.startswith("`") and part.endswith("`") and len(part) > 1:
            out.append(f"<code>{html.escape(part[1:-1])}</code>"); continue
        t = html.escape(part, quote=False)
        t = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", t)
        t = re.sub(r"(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])", r"<em>\1</em>", t)
        t = re.sub(r"\[([^\]]+)\]\(([^)\s]+)\)", lambda m: f'<a href="{m.group(2)}"' + (' rel="noopener"' if m.group(2).startswith("http") else "") + f">{m.group(1)}</a>", t)
        out.append(t)
    return "".join(out)

def markdown(src):
    """Kleiner Markdown-Umsetzer für die Blogbeiträge: ##/### Überschriften, Absätze, Listen mit - oder 1., ```-Codeblöcke."""
    out = []; lines = src.strip("\n").split("\n"); i = 0
    while i < len(lines):
        line = lines[i]
        if not line.strip(): i += 1; continue
        if line.startswith("```"):
            j = i + 1
            while j < len(lines) and not lines[j].startswith("```"): j += 1
            out.append("<pre><code>" + html.escape("\n".join(lines[i + 1:j])) + "</code></pre>"); i = j + 1; continue
        m = re.match(r"(#{2,3}) (.+)", line)
        if m:
            lvl = len(m.group(1)); out.append(f"<h{lvl}>{inline(m.group(2))}</h{lvl}>"); i += 1; continue
        if re.match(r"(- |\d+\. )", line):
            tag = "ul" if line.startswith("- ") else "ol"; items = []
            while i < len(lines) and re.match(r"(- |\d+\. )", lines[i]):
                items.append(re.sub(r"^(- |\d+\. )", "", lines[i])); i += 1
            out.append(f"<{tag}>" + "".join(f"<li>{nw(inline(x))}</li>" for x in items) + f"</{tag}>"); continue
        para = []
        while i < len(lines) and lines[i].strip() and not re.match(r"(#{2,3} |- |\d+\. |```)", lines[i]):
            para.append(lines[i].strip()); i += 1
        out.append(f"<p>{nw(inline(' '.join(para)))}</p>")
    return "\n".join(out)

def load_posts():
    posts = []
    for f in sorted((pathlib.Path(__file__).parent / "blog").glob("*.md")):
        head, body = f.read_text().split("\n---\n", 1)
        meta = dict(l.split(": ", 1) for l in head.removeprefix("---\n").splitlines() if l.strip())
        meta["date"] = datetime.date.fromisoformat(meta["date"])
        meta["updated"] = datetime.date.fromisoformat(meta.get("updated", meta["date"].isoformat()))
        meta["body"] = markdown(body); meta["file"] = f.name
        meta["path"] = ("" if meta["lang"] == "de" else "en/") + f"blog/{meta['slug']}/"
        posts.append(meta)
    posts.sort(key=lambda p: p["date"], reverse=True)
    slugs = {p["slug"] for p in posts}
    for p in posts:
        if p.get("translation") and p["translation"] not in slugs: raise SystemExit(f"{p['file']}: Übersetzung {p['translation']} fehlt")
    return posts


def fmt_date(d, t):
    return f"{d.day}. {t['months'][d.month - 1]} {d.year}" if t["lang"] == "de" else f"{t['months'][d.month - 1]} {d.day}, {d.year}"

PERSON = {"@type": "Person", "@id": SITE + "/#author", "name": "Andreas Bartelmess", "url": SITE + "/",
          "sameAs": ["https://github.com/andreasbartelmess"]}

def head(t, *, title, desc, url, alts, image, image_alt, w, h, ld, og_type="website", extra=""):
    """Gemeinsamer <head>-Inhalt aller Seiten. alts: {Sprache: Adresse} für hreflang."""
    r = t["root"] if url in (SITE + "/", SITE + "/en/") else "/"
    links = "".join(f'\n<link rel="alternate" hreflang="{l}" href="{u}">' for l, u in alts.items())
    if "en" in alts: links += f'\n<link rel="alternate" hreflang="x-default" href="{alts["en"]}">'
    other = {"de": "en_US", "en": "de_DE"}[t["lang"]]
    loc_alt = f'\n<meta property="og:locale:alternate" content="{other}">' if len(alts) > 1 else ""
    feed = SITE + ("/" if t["lang"] == "de" else "/en/") + "blog/feed.xml"
    e = html.escape
    return f"""<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{e(title)}</title>
<meta name="description" content="{e(desc)}">
<meta name="author" content="Andreas Bartelmess">
<meta name="robots" content="index, follow, max-image-preview:large">
<link rel="canonical" href="{url}">{links}
<link rel="alternate" type="application/atom+xml" title="photographics – {e(t["blog_h1"])}" href="{feed}">
<meta property="og:type" content="{og_type}">
<meta property="og:site_name" content="photographics">
<meta property="og:locale" content="{t["locale"]}">{loc_alt}
<meta property="og:title" content="{e(title)}">
<meta property="og:description" content="{e(desc)}">
<meta property="og:url" content="{url}">
<meta property="og:image" content="{SITE}/{image}">
<meta property="og:image:width" content="{w}">
<meta property="og:image:height" content="{h}">
<meta property="og:image:alt" content="{e(image_alt)}">{extra}
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#ffffff">
<link rel="icon" href="{r}img/logo.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="{r}img/apple-touch-icon.png">
<link rel="preload" href="{r}fonts/roboto-latin.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="{r}fonts/roboto.css">
<script type="application/ld+json">{json.dumps(ld, ensure_ascii=False)}</script>"""

def navbar(t, *, home, other_url, other_label):
    """Kopfzeile; auf Unterseiten zeigen die Abschnittslinks auf die Startseite."""
    base = "" if home else ("/" if t["lang"] == "de" else "/en/")
    items = "".join(f'<li><a href="{base + h if h.startswith("#") else (h if home else base + h)}">{l}</a></li>' for h, l in t["nav"])
    brand = "#top" if home else base
    r = t["root"] if home else "/"
    return f"""<nav id="nav"><div class="wrap">
<a class="brand" href="{brand}"><img src="{r}img/logo.svg" alt="" width="28" height="28">photographics</a>
<ul>{items}</ul>
<div class="right"><a class="lang" href="{other_url}" hreflang="{"en" if t["lang"] == "de" else "de"}">{other_label}</a><a class="btn primary" href="{base}#install">{t["install"]}</a></div>
</div></nav>"""

def post_tiles(t, posts):
    return "".join(f"""
<article class="tile rv"><a href="/{p['path']}">
<div class="pic">{picture(p['image'], p['alt'], *jpeg_size(OUT / p['image']), root="/")}</div>
<time class="date" datetime="{p['date'].isoformat()}">{fmt_date(p['date'], t)}</time>
<h3>{html.escape(p['title'])}</h3><p>{nw(html.escape(p['desc']))}</p></a></article>""" for p in posts)

def nw(text):
    """Letztes Leerzeichen außerhalb von Tags durch ein geschütztes ersetzen (keine Witwenzeile)."""
    depth = 0; last = -1
    for i, ch in enumerate(text):
        if ch == "<": depth += 1
        elif ch == ">": depth -= 1
        elif ch == " " and depth == 0: last = i
    return text if last < 0 else text[:last] + "&nbsp;" + text[last + 1:]

def page(k):
    t = {key: (nw(v) if isinstance(v, str) and key not in ("lang", "root", "other", "other_label", "url", "img", "title", "desc", "install", "copy", "copied", "photos", "photos_and", "lic", "tm", "foot1", "imp", "join_h", "locale", "og_alt", "blog_title", "blog_desc", "blog_h1", "feed", "home", "by") and not key.endswith("_alt") and "<br>" not in v else v)
         for key, v in T[k].items()}
    for key in ("s1_p", "s2_p", "join_p"): t[key] = [nw(x) for x in t[key]]
    t["stats"] = [(a, nw(b)) for a, b in t["stats"]]
    t["feats"] = [(h, nw(p)) for h, p in t["feats"]]
    t["cards"] = [(n, h, nw(p), alt) for n, h, p, alt in t["cards"]]
    r = t["root"]; im = t["img"]
    ids = [h[1:] for h, _ in t["nav"]]
    facts = "".join(f'<div class="rv"><b>{a}</b><span>{b}</span></div>' for a, b in t["stats"])
    tiles = "".join(f"""
<figure class="tile rv"><div class="pic">{picture(f"img/gnome-{n}{im}.jpg", alt, 1600, 1006, root=r)}</div>
<h3>{h}</h3><p>{p}</p></figure>""" for n, h, p, alt in t["cards"])
    feats = "".join(f'<div class="rv"><h3>{h}</h3><p>{p}</p></div>' for h, p in t["feats"])
    photos = t["photos"].format(
        a=", ".join(f'<a href="{u}" rel="noopener">{n}</a>' for n, u in PHOTOGS[:-1]) + f' {t["photos_and"]} <a href="{PHOTOGS[-1][1]}" rel="noopener">{PHOTOGS[-1][0]}</a>',
        l=f'<a href="https://unsplash.com/license" rel="noopener">{t["lic"]}</a>')
    s1 = "".join(f"<p>{p}</p>" for p in t["s1_p"]); s2 = "".join(f"<p>{p}</p>" for p in t["s2_p"]); jp = "".join(f"<p>{p}</p>" for p in t["join_p"])
    shots = [SITE + f"/img/gnome-{n}{im}.jpg" for n in ("main", "nodes", "gallery", "print", "history")] + [SITE + "/img/editor-ebenen.jpg"]
    ld = {"@context": "https://schema.org", "@graph": [
        {"@type": "WebSite", "@id": SITE + "/#website", "url": t["url"], "name": "photographics", "inLanguage": t["lang"],
         "description": t["desc"], "publisher": {"@id": SITE + "/#author"}},
        {"@type": "SoftwareApplication", "@id": SITE + "/#app", "name": "photographics",
         "applicationCategory": "MultimediaApplication", "applicationSubCategory": "Photo editor",
         "operatingSystem": "Linux, Android 8.1+", "softwareVersion": "0.7.0", "license": "https://www.gnu.org/licenses/gpl-3.0.html",
         "url": t["url"], "downloadUrl": "https://github.com/andreasbartelmess/photographics/releases/latest",
         "installUrl": REF, "image": shots[0], "screenshot": shots, "description": t["desc"],
         "featureList": [h for h, _ in T[k]["feats"]] + [T[k]["s1_h"], T[k]["cards"][0][1], T[k]["cards"][1][1]],
         "fileFormat": ["image/vnd.adobe.photoshop", "image/tiff", "image/x-xcf", "image/jpeg", "image/png", "image/webp"],
         "isAccessibleForFree": True, "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR"},
         "author": {"@id": SITE + "/#author"}, "sameAs": ["https://github.com/andreasbartelmess/photographics"],
         "inLanguage": ["de", "en"]},
        PERSON]}
    hd = head(T[k], title=T[k]["title"], desc=T[k]["desc"], url=t["url"], alts={"de": SITE + "/", "en": SITE + "/en/"},
              image=f"img/gnome-main{im}.jpg", image_alt=T[k]["og_alt"], w=2000, h=1257, ld=ld)
    blog = post_tiles(T[k], [p for p in POSTS if p["lang"] == k][:3])
    blog_sec = f"""
<section class="row" id="blog"><div class="wrap">
<h2 class="center rv">{t["blog_h"]}</h2>
<div class="grid3">{blog}</div>
<p class="center rv feedlink"><a class="link" href="blog/">{t["blog_all"]}</a></p>
</div></section>
""" if blog else ""
    return f"""<!DOCTYPE html>
<html lang="{t["lang"]}" class="no-js">
<head>
{hd}
<style>{CSS}{BLOG_CSS}</style>
</head>
<body>
{navbar(T[k], home=True, other_url=t["other"], other_label=t["other_label"])}

<header class="hero center" id="top">
<div class="wrap">
<h1 class="rv">{t["h1"]}</h1>
<p class="lead rv">{t["lead"]}</p>
<div class="actions rv">
<a class="btn primary" href="#install">{t["cta1"]}</a>
<a class="btn ghost" href="https://github.com/andreasbartelmess/photographics" rel="noopener">{t["cta2"]}</a>
</div>
</div>
<div class="shot rv">{picture(f"img/gnome-main{im}.jpg", t["hero_alt"], 2000, 1257, 'fetchpriority="high"', r)}</div>
</header>

<section class="facts"><div class="wrap">{facts}</div></section>

<section class="row" id="{ids[0]}"><div class="wrap media">
<div class="img rv">{picture(f"img/gnome-nodes{im}.jpg", t["nodes_alt"], 1600, 1006, root=r)}</div>
<div class="rv"><h2>{t["s1_h"]}</h2>{s1}</div>
</div></section>

<section class="band" id="{ids[1]}" style="{bg_image("img/osaka-fertig.jpg", r)}"><div class="wrap center">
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
<div class="img rv">{picture("img/editor-ebenen.jpg", t["and_alt"], 1600, 935, root=r)}</div>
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

{blog_sec}
<section class="join on-dark" id="{ids[4]}"><div class="wrap media flip">
<h2 class="rv" style="margin: 0">{t["join_h"]}</h2>
<div class="rv">{jp}
<div class="actions" style="margin-top: 30px">
<a class="btn primary" href="https://github.com/andreasbartelmess/photographics/issues/new/choose" rel="noopener">{t["join_b1"]}</a>
<a class="btn ghost" href="mailto:info@andreasbartelmess.de">{t["join_b2"]}</a>
</div></div>
</div>
{foot(k)}
</section>

{script(t["copied"])}
</body>
</html>
"""

def foot(k):
    t = T[k]
    photos = t["photos"].format(
        a=", ".join(f'<a href="{u}" rel="noopener">{n}</a>' for n, u in PHOTOGS[:-1]) + f' {t["photos_and"]} <a href="{PHOTOGS[-1][1]}" rel="noopener">{PHOTOGS[-1][0]}</a>',
        l=f'<a href="https://unsplash.com/license" rel="noopener">{t["lic"]}</a>')
    return f"""<footer><div class="wrap">
<div class="row"><span>{t["foot1"]}</span><a href="/impressum.html">{t["imp"]}</a></div>
<p>{t["tm"]}</p>
<p>{photos}</p>
</div></footer>"""

def script(copied):
    return """<script>
(() => {
  document.documentElement.classList.remove("no-js");
  const nav = document.getElementById("nav");
  const onScroll = () => nav.classList.toggle("line", window.scrollY > 8);
  window.addEventListener("scroll", onScroll, { passive: true }); onScroll();
  const io = new IntersectionObserver((es) => es.forEach((e) => {
    if (!e.isIntersecting) return;
    const sib = [...e.target.parentElement.children].filter((c) => c.classList.contains("rv"));
    e.target.style.transitionDelay = Math.min(sib.indexOf(e.target), 4) * 100 + "ms";
    e.target.classList.add("in"); io.unobserve(e.target);
  }), { rootMargin: "0px 0px -8% 0px" });
  document.querySelectorAll(".rv").forEach((el) => io.observe(el));
  document.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", () => {
    navigator.clipboard.writeText(b.dataset.copy).then(() => { const t = b.textContent; b.textContent = "COPIED"; setTimeout(() => b.textContent = t, 1600); });
  }));
})();
</script>""".replace("COPIED", copied)

def subpage(k, *, hd, body, other_url):
    t = T[k]
    return f"""<!DOCTYPE html>
<html lang="{k}" class="no-js">
<head>
{hd}
<style>{CSS}{BLOG_CSS}</style>
</head>
<body>
{navbar(t, home=False, other_url=other_url, other_label=t["other_label"])}
{body}
<section class="on-dark foot">
{foot(k)}
</section>

{script(t["copied"])}
</body>
</html>
"""

def blog_base(k): return SITE + ("/" if k == "de" else "/en/") + "blog/"

def crumbs(k, items):
    t = T[k]; home = "/" if k == "de" else "/en/"
    trail = [(t["home"], SITE + home)] + items
    html_ = " / ".join(f'<a href="{u.removeprefix(SITE)}">{html.escape(n)}</a>' for n, u in trail[:-1])
    ld = {"@type": "BreadcrumbList", "itemListElement": [{"@type": "ListItem", "position": i + 1, "name": n, "item": u} for i, (n, u) in enumerate(trail)]}
    return f'<p class="crumbs rv">{html_}</p>', ld

def blog_index(k):
    t = T[k]; posts = [p for p in POSTS if p["lang"] == k]; url = blog_base(k)
    cr, cr_ld = crumbs(k, [(t["blog_h1"], url)])
    ld = {"@context": "https://schema.org", "@graph": [
        {"@type": "Blog", "@id": url + "#blog", "url": url, "name": t["blog_title"], "description": t["blog_desc"], "inLanguage": k,
         "publisher": {"@id": SITE + "/#author"},
         "blogPost": [{"@type": "BlogPosting", "headline": p["title"], "url": SITE + "/" + p["path"], "datePublished": p["date"].isoformat()} for p in posts]},
        cr_ld, PERSON]}
    hd = head(t, title=t["blog_title"], desc=t["blog_desc"], url=url, alts={"de": blog_base("de"), "en": blog_base("en")},
              image=f"img/gnome-main{t['img']}.jpg", image_alt=t["og_alt"], w=2000, h=1257, ld=ld)
    body = f"""<main class="sub"><div class="wrap">
{cr}
<h1 class="rv">{t["blog_h1"]}</h1>
<p class="lead rv">{t["blog_lead"]}</p>
<div class="grid3">{post_tiles(t, posts)}</div>
<p class="rv feedlink"><a class="link" href="feed.xml">{t["feed"]}</a></p>
</div></main>"""
    return subpage(k, hd=hd, body=body, other_url=blog_base("en" if k == "de" else "de").removeprefix(SITE))

def post_page(p):
    k = p["lang"]; t = T[k]; url = SITE + "/" + p["path"]
    tr = BY_SLUG.get(p.get("translation", ""))
    alts = {k: url}
    if tr: alts[tr["lang"]] = SITE + "/" + tr["path"]
    w, h = jpeg_size(OUT / p["image"])
    cr, cr_ld = crumbs(k, [(t["blog_h1"], blog_base(k)), (p["title"], url)])
    ld = {"@context": "https://schema.org", "@graph": [
        {"@type": "BlogPosting", "@id": url + "#post", "headline": p["title"], "description": p["desc"], "url": url,
         "mainEntityOfPage": url, "image": SITE + "/" + p["image"], "datePublished": p["date"].isoformat(),
         "dateModified": p["updated"].isoformat(), "inLanguage": k, "author": {"@id": SITE + "/#author"},
         "publisher": {"@id": SITE + "/#author"}, "isPartOf": {"@id": blog_base(k) + "#blog"},
         "about": {"@id": SITE + "/#app"}},
        cr_ld, PERSON]}
    extra = (f'\n<meta property="article:published_time" content="{p["date"].isoformat()}">'
             f'\n<meta property="article:modified_time" content="{p["updated"].isoformat()}">'
             f'\n<meta property="article:author" content="Andreas Bartelmess">')
    hd = head(t, title=f'{p["title"]} – photographics', desc=p["desc"], url=url, alts=alts, image=p["image"],
              image_alt=p["alt"], w=w, h=h, ld=ld, og_type="article", extra=extra)
    more = [q for q in POSTS if q["lang"] == k and q is not p][:3]
    more_html = f"""
<section class="row" style="padding-top: clamp(90px, 10vw, 140px)"><div class="wrap">
<h2 class="center rv">{t["more_h"]}</h2>
<div class="grid3">{post_tiles(t, more)}</div>
</div></section>""" if more else ""
    body = f"""<main class="sub"><article class="wrap post">
{cr}
<h1 class="rv">{html.escape(p["title"])}</h1>
<p class="meta rv"><time datetime="{p["date"].isoformat()}">{fmt_date(p["date"], t)}</time> · {t["by"]}</p>
<div class="cover rv">{picture(p["image"], p["alt"], w, h, 'fetchpriority="high"', "/")}</div>
{p["body"]}
</article>{more_html}</main>"""
    other = ("/" + tr["path"]) if tr else blog_base("en" if k == "de" else "de").removeprefix(SITE)
    return subpage(k, hd=hd, body=body, other_url=other)

def atom(k):
    t = T[k]; posts = [p for p in POSTS if p["lang"] == k]; e = html.escape
    upd = max(p["updated"] for p in posts).isoformat() + "T00:00:00Z"
    entries = "".join(f"""
<entry>
<title>{e(p["title"])}</title>
<link href="{SITE}/{p["path"]}"/>
<id>{SITE}/{p["path"]}</id>
<published>{p["date"].isoformat()}T00:00:00Z</published>
<updated>{p["updated"].isoformat()}T00:00:00Z</updated>
<summary>{e(p["desc"])}</summary>
<content type="html">{e(p["body"].replace('href="/', f'href="{SITE}/'))}</content>
</entry>""" for p in posts)
    return f"""<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xml:lang="{k}">
<title>photographics – {e(t["blog_h1"])}</title>
<subtitle>{e(t["blog_desc"])}</subtitle>
<link href="{blog_base(k)}feed.xml" rel="self"/>
<link href="{blog_base(k)}"/>
<id>{blog_base(k)}</id>
<updated>{upd}</updated>
<author><name>Andreas Bartelmess</name></author>
<icon>{SITE}/img/icon-512.png</icon>{entries}
</feed>
"""

def sitemap():
    today = max(p["updated"] for p in POSTS).isoformat()
    groups = [{"de": SITE + "/", "en": SITE + "/en/"}, {"de": blog_base("de"), "en": blog_base("en")}]
    seen = set()
    for p in POSTS:
        if p["slug"] in seen: continue
        g = {p["lang"]: SITE + "/" + p["path"]}; seen.add(p["slug"])
        tr = BY_SLUG.get(p.get("translation", ""))
        if tr: g[tr["lang"]] = SITE + "/" + tr["path"]; seen.add(tr["slug"])
        g["_mod"] = max(p["updated"], tr["updated"] if tr else p["updated"]).isoformat()
        groups.append(g)
    urls = []
    for g in groups:
        mod = g.pop("_mod", today)
        alts = "".join(f'\n  <xhtml:link rel="alternate" hreflang="{l}" href="{u}"/>' for l, u in g.items())
        if len(g) > 1: alts += f'\n  <xhtml:link rel="alternate" hreflang="x-default" href="{g.get("en", next(iter(g.values())))}"/>'
        for u in g.values(): urls.append(f"<url>\n  <loc>{u}</loc>\n  <lastmod>{mod}</lastmod>{alts}\n</url>")
    return ('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" '
            'xmlns:xhtml="http://www.w3.org/1999/xhtml">\n' + "\n".join(urls) + "\n</urlset>\n")

NOT_FOUND = """<!DOCTYPE html>
<html lang="de">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Seite nicht gefunden · Page not found – photographics</title>
<meta name="robots" content="noindex">
<link rel="icon" href="/img/logo.svg" type="image/svg+xml">
<link rel="stylesheet" href="/fonts/roboto.css">
<style>""" + CSS + BLOG_CSS + """</style>
</head>
<body>
<main class="sub center"><div class="wrap">
<h1 style="margin: 0 auto">Seite nicht gefunden</h1>
<p class="lead" style="margin: 26px auto 42px">Diese Adresse gibt es nicht (mehr). <span lang="en">This page does not exist.</span></p>
<div class="actions"><a class="btn primary" href="/">Zur Startseite</a><a class="btn ghost" href="/en/" lang="en">English home page</a><a class="btn ghost" href="/blog/">Blog</a></div>
</div></main>
</body>
</html>
"""

POSTS = load_posts()
BY_SLUG = {p["slug"]: p for p in POSTS}

(OUT / "index.html").write_text(page("de"))
(OUT / "en").mkdir(exist_ok=True)
(OUT / "en" / "index.html").write_text(page("en"))
for k in ("de", "en"):
    if not any(p["lang"] == k for p in POSTS): continue
    d = OUT / ("" if k == "de" else "en") / "blog"; d.mkdir(parents=True, exist_ok=True)
    (d / "index.html").write_text(blog_index(k))
    (d / "feed.xml").write_text(atom(k))
# Alte Beitragsordner entfernen, damit umbenannte Beiträge nicht als Leichen online bleiben
keep = {(OUT / p["path"]).resolve() for p in POSTS}
for d in [OUT / "blog", OUT / "en" / "blog"]:
    for sub in d.iterdir() if d.exists() else []:
        if sub.is_dir() and sub.resolve() not in keep:
            for f in sub.iterdir(): f.unlink()
            sub.rmdir()
for p in POSTS:
    d = OUT / p["path"]; d.mkdir(parents=True, exist_ok=True)
    (d / "index.html").write_text(post_page(p))
(OUT / "sitemap.xml").write_text(sitemap())
(OUT / "robots.txt").write_text(f"User-agent: *\nAllow: /\nDisallow: /flatpak/repo/\nDisallow: /fdroid/repo/\n\nSitemap: {SITE}/sitemap.xml\n")
(OUT / "404.html").write_text(NOT_FOUND)
print(f"ok: 2 Startseiten, {len(POSTS)} Beiträge")
