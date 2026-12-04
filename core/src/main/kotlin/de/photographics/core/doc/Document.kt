package de.photographics.core.doc

import de.photographics.core.tr
import de.photographics.core.image.Affine
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdImageResource
import de.photographics.core.psd.PsdTaggedBlock
import de.photographics.core.selection.Selection

class Document(width: Int, height: Int) {
    var width = width
        private set
    var height = height
        private set

    /** Unsichtbare Wurzelgruppe; ihre Kinder sind die oberste Ebenenhierarchie. */
    val root = GroupLayer("<root>")

    var activeLayer: Layer? = null
    var selection: Selection? = null

    /**
     * Farbtiefe je Kanal: 8 oder 16. Bei 16 Bit tragen Pixelebenen zusätzlich die unteren 8 Bit
     * ([PixelLayer.low]); Compositor, Korrekturen und Export rechnen dann mit voller Genauigkeit.
     */
    var bitDepth = 8

    /** Auflösung in dpi. */
    var dpi = 72f

    /** Farbprofil des Dokuments (RGB). Die Pixelwerte sind in diesem Farbraum gemeint. */
    var colorProfile: de.photographics.core.color.IccProfile = de.photographics.core.color.IccProfiles.sRGB

    /**
     * Graustufen-Modus (Photoshop: Bild › Modus › Graustufen): Pixel haben R = G = B, [colorProfile] ist dann
     * [GrayMode.rgbEquivalent]; PSD speichert einen Graukanal. null = RGB-Dokument.
     */
    var grayMode: GrayMode? = null

    /** Aus der Quelldatei übernommene Bildressourcen (XMP, EXIF, Hilfslinien ...; das Profil steht in [colorProfile]). */
    var preservedResources: List<PsdImageResource> = emptyList()
    /** Globale Zusatzblöcke (z. B. verknüpfte Smartobjekt-Daten). */
    var preservedGlobalBlocks: List<PsdTaggedBlock> = emptyList()
    /** Hinweise beim Import (nicht unterstützte Features, Konvertierungen). */
    val importWarnings = mutableListOf<String>()

    /** Als PSB (Großformat) geöffnet: „Speichern“ schreibt wieder PSB. */
    var loadedAsPsb = false
    /** Hilfslinien (unveränderliche Liste; Änderungen ersetzen sie). */
    var guides: List<Guide> = emptyList()
    /** Farbaufnahmepunkte (Farbaufnahme-Werkzeug, Info-Bedienfeld; Photoshop: höchstens 10). */
    var colorSamplers: List<ColorSampler> = emptyList()
    /** Gesicherte Pfade (Pfade-Bedienfeld) und der Arbeitspfad (unbenannt, wird überschrieben). */
    var paths: List<de.photographics.core.vector.NamedPath> = emptyList()
    var workPath: de.photographics.core.vector.VectorPath? = null
    /** Alphakanäle (gespeicherte Auswahlen, Graustufen 0..255 in Dokumentgröße). */
    var channels: List<AlphaChannel> = emptyList()
    /** PSD: Photoshop hat ein echtes zusammengeführtes Bild gespeichert (Ressource 1057); null = unbekannt. */
    var hasRealComposite: Boolean? = null

    val bounds: IntRect get() = IntRect.ofSize(width, height)

    fun newGrid() = TileGrid(width, height)

    /** Alle Ebenen in Zeichenreihenfolge (Tiefensuche, unten nach oben). */
    fun allLayers(): List<Layer> {
        val out = mutableListOf<Layer>()
        fun walk(g: GroupLayer) {
            for (c in g.children) { out += c; if (c is GroupLayer) walk(c) }
        }
        walk(root)
        return out
    }

    fun pixelLayers(): List<PixelLayer> = allLayers().filterIsInstance<PixelLayer>()

    fun findLayer(id: Int): Layer? = allLayers().firstOrNull { it.id == id }

    fun parentOf(layer: Layer): GroupLayer = layer.parent ?: root

    /** Fügt [layer] direkt über [above] ein (oder ganz oben, wenn null). */
    fun insertAbove(layer: Layer, above: Layer?) {
        if (above == null) { root.add(layer); return }
        val p = parentOf(above)
        p.add(layer, p.children.indexOf(above) + 1)
    }

    fun removeLayer(layer: Layer) {
        parentOf(layer).remove(layer)
        if (activeLayer === layer || (activeLayer != null && isDescendant(activeLayer!!, layer))) {
            activeLayer = pixelLayers().lastOrNull() ?: allLayers().lastOrNull()
        }
    }

    fun isDescendant(layer: Layer, ancestor: Layer): Boolean {
        var p = layer.parent
        while (p != null) { if (p === ancestor) return true; p = p.parent }
        return false
    }

    /**
     * Ändert die Arbeitsfläche; (dx, dy) ist der Versatz des alten Inhalts. Mit [keepOutside] bleiben
     * Pixel außerhalb der neuen Fläche in den Ebenen erhalten (Arbeitsfläche), sonst werden sie
     * verworfen (Freistellen mit „Beschnittene Pixel löschen“).
     */
    fun resizeCanvas(newW: Int, newH: Int, dx: Int, dy: Int, keepOutside: Boolean = true) {
        val shift = Affine.translate(dx.toDouble(), dy.toDouble())
        for (l in allLayers()) {
            when (l) {
                is PixelLayer -> { l.pixels = l.pixels.resized(newW, newH, dx, dy, keepOutside); l.low = l.low?.resized(newW, newH, dx, dy, keepOutside) }
                is TextLayer -> { l.docWidth = newW; l.docHeight = newH; l.transform = l.transform.then(shift) }
                is SmartLayer -> { l.docWidth = newW; l.docHeight = newH; l.applyDocTransform(shift); l.mapFilterMask { it.resized(newW, newH, dx, dy, keepOutside) } }
                is ShapeLayer -> { l.docWidth = newW; l.docHeight = newH; l.transform = l.transform.then(shift) }
                is FillLayer -> { l.docWidth = newW; l.docHeight = newH }
                else -> {}
            }
            l.mask?.let { it.grid = it.grid.resized(newW, newH, dx, dy, keepOutside) }
            l.vectorMask = l.vectorMask?.map(shift)
        }
        paths = paths.map { it.copy(path = it.path.map(shift)) }
        workPath = workPath?.map(shift)
        channels = channels.map { it.copy(grid = it.grid.resized(newW, newH, dx, dy, false)) }
        width = newW; height = newH
        // Hilfslinien wandern mit dem Inhalt; außerhalb der neuen Fläche fallen sie weg
        guides = guides.map { if (it.vertical) it.copy(position = it.position + dx) else it.copy(position = it.position + dy) }
            .filter { it.position >= 0 && it.position <= (if (it.vertical) newW else newH) }
        colorSamplers = colorSamplers.map { ColorSampler(it.x + dx, it.y + dy) }.filter { it.inside(newW, newH) }
        selection = null
    }

    /** Setzt die Größe ohne Inhalte anzufassen (Ebenen wurden bereits umgerechnet). */
    fun setSize(newW: Int, newH: Int) {
        width = newW; height = newH
        colorSamplers = colorSamplers.filter { it.inside(newW, newH) }
        for (l in allLayers()) {
            if (l is TextLayer) { l.docWidth = newW; l.docHeight = newH; l.invalidate() }
            if (l is SmartLayer) { l.docWidth = newW; l.docHeight = newH; l.invalidate() }
            if (l is ShapeLayer) { l.docWidth = newW; l.docHeight = newH; l.invalidate() }
            if (l is FillLayer) { l.docWidth = newW; l.docHeight = newH }
        }
        selection = null
    }

    /**
     * Eigenständige Kopie mit denselben Ebenen (Namen bleiben), Pfaden, Kanälen und Hilfslinien –
     * z. B. Inhalt eines Smartobjekts zum Bearbeiten. Raster werden kopiert.
     */
    fun duplicate(): Document {
        val d = Document(width, height)
        d.bitDepth = bitDepth; d.dpi = dpi; d.colorProfile = colorProfile; d.grayMode = grayMode
        d.preservedResources = preservedResources; d.preservedGlobalBlocks = preservedGlobalBlocks
        d.guides = guides; d.paths = paths; d.workPath = workPath; d.colorSamplers = colorSamplers
        d.channels = channels.map { it.copy(grid = it.grid.copy()) }
        for (l in root.children) d.root.add(l.deepCopy().also { it.name = l.name })
        val active = activeLayer?.let { allLayers().indexOf(it) } ?: -1
        d.activeLayer = d.allLayers().getOrNull(active) ?: d.root.children.lastOrNull()
        return d
    }

    /** Vollständige Kopie (für Undo von Strukturänderungen wie Freistellen). */
    fun snapshot(): Snapshot = Snapshot(width, height, allLayers().associate { l ->
        l.id to LayerData(
            (l as? PixelLayer)?.pixels, l.mask?.grid,
            when (l) { is TextLayer -> l.transform; is SmartLayer -> l.transform; is ShapeLayer -> l.transform; else -> null },
            (l as? TextLayer)?.content,
            (l as? SmartLayer)?.warp,
            (l as? PixelLayer)?.low,
            (l as? SmartLayer)?.smartFilters,
            l.vectorMask,
            (l as? FillLayer)?.fill,
        )
    }, selection, guides, paths, workPath, channels, colorSamplers)

    fun restore(s: Snapshot) {
        width = s.width; height = s.height
        guides = s.guides
        for (l in allLayers()) {
            val d = s.layers[l.id] ?: continue
            if (l is PixelLayer && d.pixels != null) l.pixels = d.pixels
            if (l is PixelLayer) l.low = d.low
            if (l is TextLayer) { l.docWidth = width; l.docHeight = height; d.text?.let { if (l.content != it) l.content = it }; d.transform?.let { l.transform = it } }
            if (l is SmartLayer) { l.docWidth = width; l.docHeight = height; d.transform?.let { l.transform = it }; l.warp = d.warp; d.smartFilters?.let { l.smartFilters = it } }
            if (l is ShapeLayer) { l.docWidth = width; l.docHeight = height; d.transform?.let { l.transform = it } }
            if (l is FillLayer) { l.docWidth = width; l.docHeight = height; d.fill?.let { l.fill = it } }
            if (d.mask != null) l.mask?.grid = d.mask
            l.vectorMask = d.vectorMask
        }
        selection = s.selection
        paths = s.paths; workPath = s.workPath; channels = s.channels; colorSamplers = s.colorSamplers
    }

    /** Hält nur Referenzen; Aufrufer müssen Raster ersetzen statt sie zu verändern. */
    class Snapshot(
        val width: Int, val height: Int, val layers: Map<Int, LayerData>, val selection: Selection?, val guides: List<Guide> = emptyList(),
        val paths: List<de.photographics.core.vector.NamedPath> = emptyList(), val workPath: de.photographics.core.vector.VectorPath? = null,
        val channels: List<AlphaChannel> = emptyList(),
        val colorSamplers: List<ColorSampler> = emptyList(),
    )
    class LayerData(val pixels: TileGrid?, val mask: TileGrid?, val transform: Affine? = null, val text: de.photographics.core.text.TextContent? = null, val warp: DoubleArray? = null, val low: TileGrid? = null,
        val smartFilters: SmartFilters? = null, val vectorMask: VectorMask? = null, val fill: Fill? = null)

    companion object {
        fun blank(w: Int, h: Int, background: Int? = 0xFFFFFFFF.toInt()): Document {
            val d = Document(w, h)
            val grid = TileGrid(w, h)
            if (background != null) {
                for (ty in 0 until grid.tilesY) for (tx in 0 until grid.tilesX) grid.tileOrCreate(tx, ty).fill(background)
            }
            val bg = PixelLayer(if (background != null) tr("Hintergrund") else tr("Ebene 1"), grid)
            bg.isBackground = background != null
            d.root.add(bg)
            d.activeLayer = bg
            return d
        }
    }
}

/** Hilfslinie: senkrecht ([vertical], Lage = x) oder waagerecht (Lage = y), in Dokumentpixeln. */
data class Guide(val vertical: Boolean, val position: Double)

/** Farbaufnahmepunkt an einer Bildposition (Pixel, Ursprung oben links; gemessen wird das Pixel darunter). */
data class ColorSampler(val x: Double, val y: Double) {
    fun inside(w: Int, h: Int) = x >= 0 && y >= 0 && x < w && y < h
    companion object { const val MAX = 10 }
}

/**
 * Alphakanal: gespeicherte Auswahl als Graustufen (255 = ausgewählt). [display] = Kanaloptionen
 * (Photoshop-Ressource 1077), [psdId] = Kennung aus der Datei (Ressource 1053, 0 = neu).
 */
data class AlphaChannel(val name: String, val grid: TileGrid, val display: ChannelDisplay = ChannelDisplay.DEFAULT, val psdId: Int = 0)

/**
 * Kanaloptionen wie in Photoshop: Überlagerungsfarbe ([colorSpace] + 4 Komponenten 0..65535),
 * Deckkraft 0..100 % und [kind] (0 = ausgewählte Bereiche, 1 = maskierte Bereiche, 2 = Volltonfarbe).
 */
data class ChannelDisplay(val colorSpace: Int, val c0: Int, val c1: Int, val c2: Int, val c3: Int, val opacity: Int, val kind: Int) {
    companion object {
        /** Photoshop-Standard für neue Alphakanäle: Rot, 50 %, maskierte Bereiche. */
        val DEFAULT = ChannelDisplay(0, 0xFFFF, 0, 0, 0, 50, 1)
    }
}
