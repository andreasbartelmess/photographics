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
