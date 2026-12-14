# Website

Statische Projektseite ohne Build-Schritt: `index.html` (Deutsch), `en/index.html` (Englisch) – beide
werden aus `tools/website/gen.py` erzeugt (`python3 tools/website/gen.py website`), Texte dort ändern,
`impressum.html`, Bilder in `img/`, Schrift lokal in `fonts/` (keine Anfragen an Google).

Veröffentlicht wird automatisch per GitHub Pages (`.github/workflows/pages.yml`), sobald sich etwas in
`website/` ändert. Adresse: https://photographics.andreasbartelmess.de (DNS bei Strato: CNAME
`photographics` → `<konto>.github.io`).

- Links auf GitHub (Release, Quellcode, Issues) stehen fest in `tools/website/gen.py`.
- Fotos von Unsplash (Unsplash-Lizenz), Urheber im Fuß der Seite.
- Die Screenshots `gnome-*.jpg` (`-en` = englische Oberfläche) zeigen die Linux-Fassung mit den Unsplash-Fotos aus `img/`;
  `editor-ebenen.jpg` stammt aus der Android-App (siehe `tools/screenshots.sh`).

## Blog und SEO

- Beiträge liegen als Markdown in `tools/website/blog/` (eine Datei je Sprache, Name frei, z. B.
  `2026-12-14-psd-unter-linux.de.md`). Kopf: `slug`, `lang` (de/en), `date`, optional `updated`, `title`,
  `desc` (Meta-Beschreibung, ca. 150 Zeichen), `image` (JPEG aus `img/`), `alt`, `translation` (Slug der
  anderen Sprachfassung, sonst weglassen). Text: `##`/`###`, Absätze, `-`-Listen, `**fett**`, `*kursiv*`,
  `` `code` ``, `[Link](/pfad/)`, ```-Codeblöcke.
- `gen.py` erzeugt daraus `blog/<slug>/` bzw. `en/blog/<slug>/`, die Übersichten, Atom-Feeds
  (`blog/feed.xml`), die drei neuesten Beiträge auf der Startseite, `sitemap.xml` (mit hreflang),
  `robots.txt` und `404.html`. Gelöschte oder umbenannte Beiträge verschwinden beim nächsten Lauf.
- Liegt neben einem JPEG in `img/` eine `.webp`-Fassung, wird sie per `<picture>` bevorzugt
  (erzeugt mit `magick bild.jpg -quality 80 bild.webp`).
- Strukturierte Daten (JSON-LD): WebSite, SoftwareApplication, Person, Blog, BlogPosting, BreadcrumbList.
