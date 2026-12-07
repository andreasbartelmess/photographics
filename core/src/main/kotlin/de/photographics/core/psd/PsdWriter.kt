package de.photographics.core.psd

import de.photographics.core.tr
import de.photographics.core.doc.Document
import de.photographics.core.doc.GroupLayer
import de.photographics.core.doc.Layer
import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.RasterLayer
import de.photographics.core.doc.SmartLayer
import de.photographics.core.doc.TextLayer
import de.photographics.core.image.IntRect
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Schreibt ein Dokument als ebenenbasierte RGB-PSD (Version 1) mit 8 Bit (RLE) oder 16 Bit (Ebenen ZIP
 * mit Prädiktion, Gesamtbild unkomprimiert – so wie Photoshop selbst; Aufbau der Felder wie in
 * Photoshop-Dateien, damit Photoshop sie ohne Rückfrage öffnet).
 *
 * Enthalten sind Ebenen inkl. Gruppen, Masken, Mischmodi, Deckkraft/Fläche, Schnittmasken,
 * Unicode-Namen und ein zusammengeführtes Bild ("Kompatibilität maximieren"), sodass auch
 * Programme ohne Ebenen-Unterstützung die Datei anzeigen können. Beim Import erhaltene
 * Zusatzdaten (Effekte, Textdaten, ICC-Profil, ...) werden mitgeschrieben.
 */
object PsdWriter {
    private const val GROUP_END_NAME = "</Layer group>"
    private val GENERATED_KEYS = setOf("luni", "lsct", "lsdk", "lyid", "iOpa", MASK_LINK_KEY)
    /** Eigener Block: Ebenenmaske nicht mit der Ebene verbunden (Inhalt: ein Byte 0). */
    internal const val MASK_LINK_KEY = "pgML"

    private sealed class Entry {
        class Pixel(val layer: RasterLayer) : Entry()
        class Adjust(val layer: AdjustmentLayer) : Entry()
        class GroupStart(val group: GroupLayer) : Entry()
        class GroupEnd(val group: GroupLayer) : Entry()
    }

    /**
     * Zwischenspeicher für RLE-Daten eines Kanals: im Speicher oder, wenn ein Verzeichnis für
     * temporäre Dateien angegeben ist, auf dem Datenträger (große Dokumente ohne Speicherspitzen).
     */
    internal class Spool(tmpDir: File?) : Closeable {
        private val file = tmpDir?.let { File.createTempFile("psd", ".rle", it) }
        private val mem = if (file == null) ByteArrayOutputStream() else null
        private val out: OutputStream = file?.let { BufferedOutputStream(FileOutputStream(it), 1 shl 16) } ?: mem!!
        var size = 0L; private set
        fun write(b: ByteArrayOutputStream) { b.writeTo(out); size += b.size() }
        fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); size += len }
        fun copyTo(dst: OutputStream) {
            if (file != null) { out.close(); file.inputStream().use { it.copyTo(dst, 1 shl 16) } } else mem!!.writeTo(dst)
        }
        override fun close() { if (file != null) { runCatching { out.close() }; file.delete() } }
    }

    /**
     * Kodierter Kanal: RLE mit Zeilenlängen ([counts]) oder, bei 16 Bit wie in Photoshop, ZIP mit
     * Prädiktion (nur [spool]). Ohne beides leer.
     */
    internal class Channel(val id: Int, val counts: IntArray?, val spool: Spool?) {
        /** PSB: Zeilenlängen der RLE-Daten mit 4 statt 2 Byte. */
        private val big = bigWrite.get()
        private val zip get() = counts == null && spool != null
        val length: Long get() = when {
            spool == null -> 2
            zip -> 2 + spool.size
            else -> 2 + (if (big) 4L else 2L) * counts!!.size + spool.size
        }
        fun writeTo(out: OutputStream) {
            if (spool == null) { out.write(0); out.write(0); return }
            val head = BinaryWriter(); head.u16(if (zip) 3 else 1); counts?.forEach { if (big) head.i32(it) else head.u16(it) }
            out.write(head.toByteArray()); spool.copyTo(out)
        }
    }

    /** ZIP mit Prädiktion (Kompression 3) für 16-Bit-Zeilen: Differenz zum linken Nachbarn, dann Deflate. */
    private class ZipRows(private val spool: Spool) {
        private val deflater = java.util.zip.Deflater(3)
        private val buf = ByteArray(1 shl 16)
        private var delta = ByteArray(0)
        fun row(row: ByteArray, len: Int) {
            if (delta.size < len) delta = ByteArray(len)
            var prev = 0
            for (i in 0 until len / 2) {
                val v = ((row[i * 2].toInt() and 0xFF) shl 8) or (row[i * 2 + 1].toInt() and 0xFF)
                val d = (v - prev) and 0xFFFF
                delta[i * 2] = (d ushr 8).toByte(); delta[i * 2 + 1] = d.toByte()
                prev = v
            }
            deflater.setInput(delta, 0, len)
            while (!deflater.needsInput()) drain()
        }
        fun finish() {
            deflater.finish()
            while (!deflater.finished()) drain()
            deflater.end()
        }
        private fun drain() { val n = deflater.deflate(buf); if (n > 0) spool.write(buf, 0, n) }
    }

    /** Schreibt das aktuelle Dokument mit 16 Bit je Kanal (Kanaldaten, zusammengeführtes Bild). */
    private val deepWrite = ThreadLocal.withInitial { false }
    private val deep get() = deepWrite.get()
    /** Graustufen-PSD: ein Farbkanal (Grau) statt R, G, B. Nur für PSD, nicht für den TIFF-Ebenenblock. */
    private val grayWrite = ThreadLocal<de.photographics.core.doc.GrayMode?>()
    private val gray get() = grayWrite.get()
    /** Großformat (PSB, Version 2): 8-Byte-Längen, 4-Byte-Zeilenlängen, bis 300 000 Pixel. */
    private val bigWrite = ThreadLocal.withInitial { false }
    private val big get() = bigWrite.get()

    /** Höchste Breite/Höhe einer PSD; darüber nur PSB. */
    const val PSD_MAX_SIZE = 30000
    const val PSB_MAX_SIZE = 300000

    /** Blöcke, deren Länge in PSB 8 Byte hat (wie [PsdReader]). */
    internal val PSB_LONG_KEYS = setOf("LMsk", "Lr16", "Lr32", "Layr", "Mt16", "Mt32", "Mtrn", "Alph", "FMsk", "lnk2", "FEid", "FXid", "PxSD")

    /** Kopf eines Zusatzblocks: Signatur, Schlüssel, Länge (PSB: 8 Byte für [PSB_LONG_KEYS]). */
    private fun blockHead(w: BinaryWriter, signature: String, key: String, size: Long) {
        // „8B64“ kennzeichnet in PSB eine 8-Byte-Länge; in PSD gibt es das nicht
        val long = big && (key in PSB_LONG_KEYS || signature == "8B64")
        w.ascii(if (!big && signature == "8B64") "8BIM" else signature); w.ascii(key)
        if (long) w.i64(size) else w.i32(size.toInt())
    }

    /** Pixel pro Streifen beim Kodieren. */
    private const val BAND_PIXELS = 1 shl 20

    /** Text als Photoshop-Textebene (TySh) schreiben; aus = nur Pixel und eigener Block. */
    @Volatile var writePhotoshopText = true

    fun write(doc: Document, big: Boolean = false): ByteArray = ByteArrayOutputStream().also { write(doc, it, null, big) }.toByteArray()

    /**
     * Schreibt direkt in [output]. Mit [tmpDir] werden die Kanaldaten in temporären Dateien
     * gesammelt; dann braucht auch ein sehr großes Dokument nur wenige MB zusätzlichen Speicher.
     */
    fun write(doc: Document, output: OutputStream, tmpDir: File?, big: Boolean = false) {
        if (!big && (doc.width > PSD_MAX_SIZE || doc.height > PSD_MAX_SIZE))
            throw PsdFormatException(tr("Breiter oder höher als {0} Pixel: als PSB (Großformat) speichern.", PSD_MAX_SIZE))
        if (doc.width > PSB_MAX_SIZE || doc.height > PSB_MAX_SIZE)
            throw PsdFormatException(tr("Breiter oder höher als {0} Pixel: auch als PSB nicht speicherbar.", PSB_MAX_SIZE))
        val prevBig = bigWrite.get()
        bigWrite.set(big)
        try { writeTop(doc, output, tmpDir) } finally { bigWrite.set(prevBig) }
    }

    private fun writeTop(doc: Document, output: OutputStream, tmpDir: File?) {
        textCounter.set(0)
        tmpDir?.mkdirs()
        val entries = mutableListOf<Entry>()
        flatten(doc.root, entries)
        val ids = assignIds(entries)
        val spools = ArrayList<Spool>()
        try {
            writeStreaming(doc, entries, ids, output, tmpDir, spools)
        } finally {
            spools.forEach { it.close() }
        }
    }

    /** Ebenendaten für Photoshops TIFF-Ebenenblock: [size] Bytes, die [writeTo] schreibt; danach [close]. */
    internal class LayerInfo(val size: Long, private val records: ByteArray, private val channels: List<List<Channel>>, private val spools: List<Spool>) : Closeable {
        fun writeTo(out: OutputStream) {
            out.write(records)
            for (chs in channels) for (c in chs) c.writeTo(out)
        }
        override fun close() = spools.forEach { it.close() }
    }

    /**
     * Ebeneninformation wie im PSD-Abschnitt „Layer info“ (Anzahl, Datensätze, Kanaldaten), ohne
     * Längenfeld – Inhalt des Blocks „Layr“ in TIFF-Dateien. [compositeHasAlpha] wie bei PSD: der
     * erste Zusatzkanal des Gesamtbilds ist die Transparenz. Null, wenn das Dokument keine Ebenen hat.
     */
    internal fun layerInfo(doc: Document, tmpDir: File?, compositeHasAlpha: Boolean, deep: Boolean = false): LayerInfo? {
        val prevDeep = deepWrite.get(); val prevLinks = smartLinks.get(); val prevGray = grayWrite.get()
        val prevBig = bigWrite.get()
        deepWrite.set(deep); smartLinks.set(null); grayWrite.set(null); bigWrite.set(false)   // TIFF: RGB, keine Photoshop-Smartobjekt-Verknüpfungen
        try { return layerInfoInner(doc, tmpDir, compositeHasAlpha) } finally { deepWrite.set(prevDeep); smartLinks.set(prevLinks); grayWrite.set(prevGray); bigWrite.set(prevBig) }
    }

    /**
     * Unsere Smartobjekte zusätzlich als echte Photoshop-Smartobjekte speichern („SoLd“ + eingebettete
     * PSD in „lnk2“). Seit 2026-11-06 an: Photoshop 2026 öffnet die Dateien ohne Warnung und behält beim
     * Speichern unsere Ebenen-XMP-Daten. Ebenen mit aktiven Smartfiltern bleiben gerastert (+ XMP).
     */
    @Volatile var photoshopSmartObjects = true

    /** Beim Schreiben: Smartobjekte, die als Photoshop-Smartobjekt verknüpft werden (Ebene → Kennung). */
    private val smartLinks = ThreadLocal<java.util.IdentityHashMap<SmartLayer, String>?>()

    /** Ohne Smartfilter (Photoshop kennt unsere nicht und würde sie beim Neuberechnen verlieren). */
    /** Als Photoshop-Smartobjekt speicherbar: ohne wirkende Smartfilter oder mit Filtern, die Photoshop kennt. */
    private fun linkable(l: SmartLayer) = photoshopSmartObjects && l.source.width > 1 &&
        (!l.smartFilters.active || PsdPsSmartFilters.representable(l.smartFilters) &&
            // Filtermaske („FEid“) bisher nur für 8 Bit in Photoshop geprüft
            !(l.smartFilters.mask != null && deepWrite.get() == true))

    /**
     * Ebenenpixel wie Photoshop: ein als Photoshop-Smartobjekt geschriebenes Smartobjekt mit Filtermaske
     * speichert das gefilterte Bild ohne Maske (Photoshop wendet sie beim Zusammensetzen an).
     */
    private fun pixelsOf(l: de.photographics.core.doc.RasterLayer): de.photographics.core.image.TileGrid =
        if (l is SmartLayer && l.hasActiveFilterMask && smartLinks.get()?.containsKey(l) == true) l.unmaskedRaster() else l.raster

    private fun layerInfoInner(doc: Document, tmpDir: File?, compositeHasAlpha: Boolean): LayerInfo? {
        tmpDir?.mkdirs()
        val entries = mutableListOf<Entry>()
        flatten(doc.root, entries)
        if (entries.isEmpty()) return null
        val ids = assignIds(entries)
        val spools = ArrayList<Spool>()
        try {
            val channelData = entries.map { encodeEntry(it, doc.width, doc.height) { Spool(tmpDir).also { s -> spools += s } } }
            val rec = BinaryWriter()
            rec.u16(if (compositeHasAlpha) (-entries.size) and 0xFFFF else entries.size)
            for ((i, e) in entries.withIndex()) writeRecord(rec, e, channelData[i], ids[i], doc)
            val recBytes = rec.toByteArray()
            return LayerInfo(recBytes.size + channelData.sumOf { chs -> chs.sumOf { it.length } }, recBytes, channelData, spools)
        } catch (t: Throwable) {
            spools.forEach { it.close() }
            throw t
        }
    }

    private fun writeStreaming(doc: Document, entries: List<Entry>, ids: IntArray, output: OutputStream, tmpDir: File?, spools: MutableList<Spool>) {
        // Verschachtelt (Inhalt eines Smartobjekts) aufrufbar: vorherigen Zustand wiederherstellen
        val prevDeep = deepWrite.get(); val prevLinks = smartLinks.get(); val prevGray = grayWrite.get()
        deepWrite.set(doc.bitDepth == 16); grayWrite.set(doc.grayMode)
        smartLinks.set(java.util.IdentityHashMap<SmartLayer, String>().also { m ->
            for (e in entries) ((e as? Entry.Pixel)?.layer as? SmartLayer)?.takeIf { linkable(it) }?.let { m[it] = java.util.UUID.randomUUID().toString() }
        })
        try { writeStreamingInner(doc, entries, ids, output, tmpDir, spools) } finally { deepWrite.set(prevDeep); smartLinks.set(prevLinks); grayWrite.set(prevGray) }
    }

    private fun writeStreamingInner(doc: Document, entries: List<Entry>, ids: IntArray, output: OutputStream, tmpDir: File?, spools: MutableList<Spool>) {
        val newSpool = { Spool(tmpDir).also { spools += it } }
        val merged = encodeMerged(doc, newSpool)
        val hasAlpha = merged.hasAlpha
        val w = BinaryWriter()

        // Header
        w.ascii("8BPS"); w.u16(if (big) 2 else 1); w.zeros(6)
        val colorChannels = if (gray != null) 1 else 3
        w.u16(colorChannels + (if (hasAlpha) 1 else 0) + doc.channels.size)
        w.i32(doc.height); w.i32(doc.width)
        w.u16(if (deep) 16 else 8); w.u16(if (gray != null) PsdColorMode.GRAYSCALE else PsdColorMode.RGB)

        // Farbmodusdaten
        w.i32(0)

        // Bildressourcen
        val resMark = w.beginLength()
        writeResource(w, 1005, resolutionInfo(doc.dpi))
        val activeIndex = entries.indexOfFirst { e ->
            (e is Entry.Pixel && e.layer === doc.activeLayer) || (e is Entry.Adjust && e.layer === doc.activeLayer) ||
                (e is Entry.GroupStart && e.group === doc.activeLayer)
        }
        if (activeIndex >= 0) writeResource(w, 1024, byteArrayOf((activeIndex ushr 8).toByte(), activeIndex.toByte()))
        // Farbprofil des Dokuments einbetten (Photoshop: „ICC-Profil einbetten“)
        // Graustufen: das Graustufenprofil der Quelldatei (ohne Profil geöffnet → wieder ohne)
        val gm = gray
        if (gm == null) writeResource(w, 1039, doc.colorProfile.bytes) else gm.profile?.let { writeResource(w, 1039, it.bytes) }
        // Farbaufnahmepunkte wie Photoshop 2026 (Version 3, Gleitkomma-Lage, tatsächliche Farbe, 8 Bit)
        if (doc.colorSamplers.isNotEmpty()) writeResource(w, PsdReader.COLOR_SAMPLERS, BinaryWriter().also { b ->
            b.i32(3); b.i32(doc.colorSamplers.size)
            for (c in doc.colorSamplers) { b.u16(0x0E); b.i32(c.y.toFloat().toBits()); b.i32(c.x.toFloat().toBits()); b.u16(0xFFFF); b.u16(8) }
        }.toByteArray())
        if (doc.guides.isNotEmpty()) writeResource(w, 1032, BinaryWriter().also { b ->
            b.i32(1); b.i32(576); b.i32(576); b.i32(doc.guides.size)
            for (g in doc.guides) { b.i32(kotlin.math.round(g.position * 32).toInt()); b.u8(if (g.vertical) 0 else 1) }
        }.toByteArray())
        for (r in doc.preservedResources) {
            if (r.id == 1039 || r.id == 1057) continue
            // Slices beschreiben Bildkoordinaten: nur bei unveränderter Bildgröße weitergeben
            if (r.id == PsdReader.SLICES && !slicesFit(r.data, doc.width, doc.height)) continue
            writeResource(w, r.id, r.data, r.name)
        }
        // Versionsinfo wie Photoshop: echtes zusammengeführtes Bild vorhanden
        writeResource(w, 1057, BinaryWriter().also { b ->
            b.i32(1); b.u8(1); b.unicodeNoTerm("photographics"); b.unicodeNoTerm("photographics"); b.i32(1)
        }.toByteArray())
        // Pfade (Arbeitspfad und gesicherte Pfade) und Namen der Alphakanäle
        doc.workPath?.let { writeResource(w, PsdPaths.WORK_PATH, PsdPaths.encode(it, doc.width, doc.height)) }
        for ((i, p) in doc.paths.withIndex().take(PsdPaths.LAST_SAVED - PsdPaths.FIRST_SAVED + 1)) writeResource(w, PsdPaths.FIRST_SAVED + i, PsdPaths.encode(p.path, doc.width, doc.height), p.name)
        doc.paths.take(PsdPaths.LAST_SAVED - PsdPaths.FIRST_SAVED + 1).firstOrNull { it.clipFlatness != null }?.let {
            writeResource(w, PsdPaths.CLIPPING_PATH, PsdPaths.clippingPath(it.name, it.clipFlatness!!))
        }
        if (doc.channels.isNotEmpty()) {
            // Mit Transparenz im Gesamtbild führt Photoshop sie als ersten Eintrag jeder Kanalliste (sonst verrutschen
            // Namen und Optionen um eins; in Photoshop 2026 geprüft)
            val list = (if (hasAlpha) listOf(de.photographics.core.doc.AlphaChannel(tr("Transparenz"), doc.channels[0].grid,
                de.photographics.core.doc.ChannelDisplay(0, 0xFFFF, 0, 0, 0, 100, 1), 0)) else emptyList()) + doc.channels
            writeResource(w, 1006, BinaryWriter().also { b ->
                for (c in list) { val n = c.name.toByteArray(Charsets.ISO_8859_1).take(255).toByteArray(); b.u8(n.size); b.bytes(n) }
            }.toByteArray())
            // Wie Photoshop zusätzlich: Unicode-Namen (1045) und Kanaloptionen (1077); Kennungen (1053) nur, wenn alle bekannt
            writeResource(w, 1045, BinaryWriter().also { b ->
                for (c in list) { b.i32(c.name.length + 1); b.bytes(c.name.toByteArray(Charsets.UTF_16BE)); b.u16(0) }
            }.toByteArray())
            if (doc.channels.all { it.psdId > 0 }) writeResource(w, 1053, BinaryWriter().also { b -> for (c in list) b.i32(c.psdId) }.toByteArray())
            writeResource(w, 1077, BinaryWriter().also { b ->
                b.i32(1)
                for (c in list) c.display.run { b.u16(colorSpace); b.u16(c0); b.u16(c1); b.u16(c2); b.u16(c3); b.u16(opacity); b.u8(kind) }
            }.toByteArray())
        }
        w.endLength(resMark)

        // Ebenen- und Maskeninformationen: Datensätze im Speicher, Kanaldaten gestreamt
        val channelData = entries.map { encodeEntry(it, doc.width, doc.height, newSpool) }
        val rec = BinaryWriter()
        if (entries.isNotEmpty()) {
            rec.u16(if (hasAlpha) (-entries.size) and 0xFFFF else entries.size)
            for ((i, e) in entries.withIndex()) writeRecord(rec, e, channelData[i], ids[i], doc)
        }
        val recBytes = rec.toByteArray()
        val rawLi = if (entries.isEmpty()) 0L else recBytes.size + channelData.sumOf { chs -> chs.sumOf { it.length } }
        val liPad = ((4 - rawLi % 4) % 4).toInt()
        val tail = BinaryWriter()
        // Globale Maskeninfo mit Photoshops Standardwerten (Überlagerung Rot, 50 %, je Ebene)
        tail.i32(16); tail.u16(0); tail.u16(0xFFFF); tail.u16(0); tail.u16(0); tail.u16(0); tail.u16(50); tail.u8(128); tail.zeros(3)
        val tail2 = BinaryWriter()
        // 16 Bit mit Transparenz im Gesamtbild: Photoshop kennzeichnet das mit einem leeren „Mt16“
        if (deep && hasAlpha && entries.isNotEmpty()) blockHead(tail2, "8BIM", "Mt16", 0)
        // Eingebettete Dateien: erhaltene Photoshop-Einträge plus die eigenen Smartobjekte
        val links = smartLinks.get().orEmpty()
        val linkData = java.io.ByteArrayOutputStream()
        for (b in doc.preservedGlobalBlocks) if (b.key == "lnk2") linkData.write(b.data)
        for ((l, uuid) in links) {
            val c = l.contentsDocument(doc.dpi, doc.colorProfile)
            val cBig = c.width > PSD_MAX_SIZE || c.height > PSD_MAX_SIZE
            linkData.write(PsdLinked.writeEntry(uuid, l.name + if (cBig) ".psb" else ".psd", "8BPS", write(c, cBig)))
        }
        // Smartfilter-Zwischenspeicher „FEid“: Einträge weiter gerasterter Photoshop-Smartobjekte bleiben,
        // eigene Smartobjekte mit Filtermaske bekommen einen neuen (Photoshop braucht Bild + Maske)
        val keepFx = doc.allLayers().filter { it !is SmartLayer }.flatMap { l -> l.preservedBlocks.filter { it.key == "SoLd" } }
            .mapNotNull { PsdLinked.readPlaced(it.data)?.placedId }.toSet()
        val fxEntries = ArrayList<ByteArray>()
        for (b in doc.preservedGlobalBlocks) if (b.key == "FEid")
            PsdLinked.readFilterEffects(b.data, doc.width, doc.height).filter { it.id in keepFx }.forEach { fxEntries += it.raw }
        // Photoshop rechnet Smartfilter vom ungefilterten Bild in „FEid“ aus; fehlt der Eintrag, nimmt es die schon
        // gefilterten Ebenenpixel und wendet die Filter doppelt an (in Photoshop 2026 geprüft). Daher für jedes
        // Smartobjekt mit Photoshop-Smartfiltern, ohne eigene Filtermaske mit weißer (wie Photoshop).
        for ((l, uuid) in links) {
            if (l.smartFilters.filters.isEmpty() || !PsdPsSmartFilters.representable(l.smartFilters)) continue
            val m = l.smartFilters.mask?.grid
            fxEntries += PsdLinked.writeFilterEffect(uuid, l.baseRaster(), m ?: de.photographics.core.image.TileGrid(doc.width, doc.height, 255), doc.width, doc.height, deep)
        }
        for (b in doc.preservedGlobalBlocks) {
            if (deep && (b.key == "Lr16" || b.key == "Mt16")) continue
            if (b.key == "lnk2" || b.key == "FEid" || (b.key == "FMsk" && fxEntries.isEmpty())) continue
            blockHead(tail2, b.signature, b.key, b.data.size.toLong()); tail2.bytes(b.data)
            var n = b.data.size; while (n % 4 != 0) { tail2.u8(0); n++ }
        }
        if (linkData.size() > 0) {
            blockHead(tail2, "8BIM", "lnk2", linkData.size().toLong()); tail2.bytes(linkData.toByteArray())
            var n = linkData.size(); while (n % 4 != 0) { tail2.u8(0); n++ }
        }
        if (fxEntries.isNotEmpty()) {
            if (doc.preservedGlobalBlocks.none { it.key == "FMsk" }) {
                blockHead(tail2, "8BIM", "FMsk", 12); tail2.bytes(PsdLinked.DEFAULT_FILTER_MASK_SETTINGS)
            }
            val fe = PsdLinked.filterEffectsBlock(fxEntries)
            blockHead(tail2, "8BIM", "FEid", fe.size.toLong()); tail2.bytes(fe)
            var n = fe.size; while (n % 4 != 0) { tail2.u8(0); n++ }
        }
        val tailBytes = tail.toByteArray(); val tail2Bytes = tail2.toByteArray()
        // 16 Bit: Ebenen im Zusatzblock „Lr16“ nach der globalen Maskeninfo, der Ebenenabschnitt bleibt leer
        val lr16 = deep && entries.isNotEmpty()
        val lenSize = if (big) 8 else 4
        val lmLen = lenSize + (if (lr16) 8 + lenSize else 0) + rawLi + liPad + tailBytes.size + tail2Bytes.size
        if (!big && lmLen > 0xFFFFFFFFL) throw PsdFormatException(tr("Dokument zu groß für PSD (über 4 GB Ebenendaten): als PSB (Großformat) speichern."))
        val liLen = if (lr16) 0L else rawLi + liPad
        if (big) { w.i64(lmLen); w.i64(liLen) } else { w.i32(lmLen.toInt()); w.i32(liLen.toInt()) }
        output.write(w.toByteArray())
        if (lr16) {
            output.write(tailBytes)
            val head = BinaryWriter(); blockHead(head, "8BIM", "Lr16", rawLi + liPad)
            output.write(head.toByteArray())
        }
        if (entries.isNotEmpty()) {
            output.write(recBytes)
            for (chs in channelData) for (c in chs) c.writeTo(output)
        }
        repeat(liPad) { output.write(0) }
        if (!lr16) output.write(tailBytes)
        output.write(tail2Bytes)

        // Zusammengeführtes Bild (16 Bit wie Photoshop unkomprimiert, 8 Bit RLE)
        val head = BinaryWriter()
        head.u16(if (deep) 0 else 1)
        val nch = (if (gray != null) 1 else 3) + (if (hasAlpha) 1 else 0)
        val alpha = doc.channels.map { encodeChannel(it.grid, doc.width, doc.height, newSpool) }
        if (!deep) {
            for (c in 0 until nch) for (v in merged.counts[c]) if (big) head.i32(v) else head.u16(v)
            for (a in alpha) for (v in a.first) if (big) head.i32(v) else head.u16(v)
        }
        output.write(head.toByteArray())
        for (c in 0 until nch) merged.spools[c].copyTo(output)
        for (a in alpha) a.second.copyTo(output)
        output.flush()
    }

    private fun flatten(group: GroupLayer, out: MutableList<Entry>) {
        for (c in group.children) {
            when (c) {
                is RasterLayer -> out += Entry.Pixel(c)
                is AdjustmentLayer -> out += Entry.Adjust(c)
                is GroupLayer -> {
                    out += Entry.GroupEnd(c)
                    flatten(c, out)
                    out += Entry.GroupStart(c)
                }
            }
        }
    }

    private fun layerOf(e: Entry): Layer? = when (e) {
        is Entry.Pixel -> e.layer
        is Entry.Adjust -> e.layer
        is Entry.GroupStart -> e.group
        is Entry.GroupEnd -> null
    }

    private fun assignIds(entries: List<Entry>): IntArray {
        val used = HashSet<Int>()
        val ids = IntArray(entries.size)
        var next = entries.mapNotNull { layerOf(it)?.psdId }.maxOrNull()?.plus(1)?.coerceAtLeast(1) ?: 1
        for ((i, e) in entries.withIndex()) {
            val l = layerOf(e)
            val want = l?.psdId ?: 0
            ids[i] = if (want > 0 && used.add(want)) want else next++.also { used += it }
            if (l != null) l.psdId = ids[i]
        }
        return ids
    }

    // ---------------------------------------------------------------- Ressourcen

    private fun resolutionInfo(dpi: Float): ByteArray {
        val b = BinaryWriter()
        val fixed = (dpi * 65536f).roundToInt()
        b.i32(fixed); b.u16(1); b.u16(1)
        b.i32(fixed); b.u16(1); b.u16(1)
        return b.toByteArray()
    }

    /** Pixel (und bei 16 Bit die unteren Bytes [lo]) in Grau umrechnen; der Grauwert steht danach im untersten Byte. */
    private fun toGray(g: de.photographics.core.doc.GrayMode, px: IntArray, lo: IntArray?, n: Int) {
        for (i in 0 until n) {
            val p = px[i]
            if (lo == null) { px[i] = (p and 0xFF000000.toInt()) or g.gray8(p); continue }
            val l = lo[i]
            fun c16(s: Int) = (((p ushr s) and 0xFF) shl 8) or ((l ushr s) and 0xFF)
            val v = g.gray16(c16(16), c16(8), c16(0))
            px[i] = (p and 0xFF000000.toInt()) or (v ushr 8); lo[i] = (l and 0xFF000000.toInt()) or (v and 0xFF)
        }
    }

    /** Slice-Ressource (Version 6: Rechteck am Anfang, ab 7: Deskriptor mit „bounds“) passt zur Bildgröße? */
    internal fun slicesFit(data: ByteArray, width: Int, height: Int): Boolean = runCatching {
        val r = BinaryReader(data)
        val version = r.i32()
        if (version == 6) { r.i32(); r.i32(); val b = r.i32(); val rt = r.i32(); b == height && rt == width }
        else {
            r.i32() // Deskriptor-Version
            val bounds = PsdDescriptor.read(r).descriptor("bounds") ?: return@runCatching false
            bounds.int("Btom") == height && bounds.int("Rght") == width
        }
    }.getOrDefault(false)

    private fun writeResource(w: BinaryWriter, id: Int, data: ByteArray, name: String = "") {
        w.ascii("8BIM"); w.u16(id); w.pascal(name, 2)
        w.i32(data.size); w.bytes(data)
        if (data.size % 2 == 1) w.u8(0)
    }

    // ---------------------------------------------------------------- Ebenen

    private fun entryRect(e: Entry): IntRect =
        if (e is Entry.Pixel) pixelsOf(e.layer).contentBounds() else IntRect.EMPTY

    private fun maskRect(l: Layer?): IntRect = l?.mask?.grid?.contentBounds(alphaOnly = false) ?: IntRect.EMPTY

    /** Hintergrundebene: als solche gelesen, unterste Ebene, ganz deckend über die Arbeitsfläche, Normal 100 %, ohne Masken. */
    private fun isBackground(l: de.photographics.core.doc.RasterLayer, rect: IntRect, docW: Int, docH: Int): Boolean {
        val pl = l as? de.photographics.core.doc.PixelLayer ?: return false
        if (!pl.isBackground || pl.parent?.parent != null || pl.parent?.children?.firstOrNull() !== pl) return false
        if (pl.opacity < 1f || pl.fillOpacity < 1f || pl.blendMode != BlendMode.NORMAL || pl.mask != null || pl.vectorMask != null || pl.clipped) return false
        if (rect.left != 0 || rect.top != 0 || rect.right != docW || rect.bottom != docH) return false
        val row = IntArray(rect.width)
        for (y in rect.top until rect.bottom) {
            pl.pixels.readRect(IntRect(rect.left, y, rect.right, y + 1), row)
            for (v in row) if ((v ushr 24) != 255) return false
        }
        return true
    }

    private fun encodeEntry(e: Entry, docW: Int, docH: Int, newSpool: () -> Spool): List<Channel> {
        val rect = entryRect(e)
        val out = mutableListOf<Channel>()
        if (e is Entry.Pixel && !rect.isEmpty) {
            val low = (e.layer as? de.photographics.core.doc.PixelLayer)?.low
            // Photoshops Hintergrundebene: ohne Transparenzkanal (nur wenn sie es sein kann)
            val bg = isBackground(e.layer, rect, docW, docH)
            val px = pixelsOf(e.layer)
            out += if (gray != null) encodeGrid(px, rect, if (bg) intArrayOf(0) else intArrayOf(-1, 0), if (bg) intArrayOf(0) else intArrayOf(24, 0), newSpool, low)
                else encodeGrid(px, rect, if (bg) intArrayOf(0, 1, 2) else intArrayOf(-1, 0, 1, 2), if (bg) intArrayOf(16, 8, 0) else intArrayOf(24, 16, 8, 0), newSpool, low)
        } else {
            for (id in if (gray != null) intArrayOf(-1, 0) else intArrayOf(-1, 0, 1, 2)) out += Channel(id, null, null)
        }
        val layer = layerOf(e)
        if (layer?.mask != null) {
            val mr = maskRect(layer)
            out += if (mr.isEmpty) Channel(-2, null, null)
                else encodeGrid(layer.mask!!.grid, mr, intArrayOf(-2), intArrayOf(0), newSpool).single()
        }
        return out
    }

    /** Kodiert die Kanäle (Bitverschiebung je Kanal) eines Rasterbereichs streifenweise. */
    private fun encodeGrid(grid: de.photographics.core.image.TileGrid, rect: IntRect, ids: IntArray, shifts: IntArray, newSpool: () -> Spool,
                           low: de.photographics.core.image.TileGrid? = null): List<Channel> {
        val w = rect.width; val h = rect.height
        val counts = Array(ids.size) { IntArray(h) }
        val sp = Array(ids.size) { newSpool() }
        val bandH = maxOf(1, minOf(h, BAND_PIXELS / w))
        val px = IntArray(w * bandH)
        val lo = if (deep && low != null) IntArray(w * bandH) else null
        // 16 Bit: je Pixel oberes und unteres Byte (ohne untere Bits: Wert · 257)
        val rowLen = if (deep) w * 2 else w
        val row = ByteArray(rowLen)
        val enc = ByteArrayOutputStream(rowLen + rowLen / 64 + 4)
        val zips = if (deep) Array(ids.size) { ZipRows(sp[it]) } else null
        var y0 = 0
        while (y0 < h) {
            val y1 = minOf(h, y0 + bandH)
            val br = IntRect(rect.left, rect.top + y0, rect.right, rect.top + y1)
            grid.readRect(br, px)
            if (lo != null) low!!.readRect(br, lo)
            // Graustufen: Grauwert ins unterste Byte (Kanal 0 hat dann Verschiebung 0); Masken bleiben unberührt
            gray?.takeIf { ids.contains(-1) }?.let { g -> toGray(g, px, lo, br.width * br.height) }
            for (c in ids.indices) {
                val s = shifts[c]
                for (y in y0 until y1) {
                    val o = (y - y0) * w
                    if (zips != null) {
                        for (x in 0 until w) { val v = (px[o + x] ushr s).toByte(); row[x * 2] = v; row[x * 2 + 1] = if (lo == null) v else if (s == 24) de.photographics.core.image.Colors.lowAlpha(px[o + x] ushr 24, lo[o + x] ushr 24).toByte() else (lo[o + x] ushr s).toByte() }
                        zips[c].row(row, rowLen)
                        continue
                    }
                    for (x in 0 until w) row[x] = (px[o + x] ushr s).toByte()
                    enc.reset(); PackBits.encode(row, 0, rowLen, enc)
                    counts[c][y] = enc.size(); sp[c].write(enc)
                }
            }
            y0 = y1
        }
        zips?.forEach { it.finish() }
        return ids.indices.map { Channel(ids[it], if (zips != null) null else counts[it], sp[it]) }
    }

    /** Laufende Nummer der Textebenen je Schreibvorgang (Photoshop: TextIndex, muss eindeutig sein). */

    private val textCounter = ThreadLocal.withInitial { 0 }


    private fun writeRecord(w: BinaryWriter, e: Entry, channels: List<Channel>, id: Int, doc: Document) {
        val rect = entryRect(e)
        val layer = layerOf(e)
        w.i32(rect.top); w.i32(rect.left); w.i32(rect.bottom); w.i32(rect.right)
        w.u16(channels.size)
        for (c in channels) { w.u16(c.id and 0xFFFF); if (big) w.i64(c.length) else w.i32(c.length.toInt()) }

        val blendKey = when (e) {
            is Entry.GroupEnd -> BlendMode.NORMAL.psdKey
            else -> layer!!.blendMode.let { if (it == BlendMode.PASS_THROUGH && e is Entry.Pixel) BlendMode.NORMAL else it }.psdKey
        }
        w.ascii("8BIM"); w.ascii(blendKey)
        w.u8(layer?.let { (it.opacity * 255f).roundToInt().coerceIn(0, 255) } ?: 255)
        w.u8(if (layer?.clipped == true) 1 else 0)
        var flags = 0x08
        if (layer?.lockTransparency == true) flags = flags or 0x01
        if (layer != null && !layer.visible) flags = flags or 0x02
        if (e !is Entry.Pixel) flags = flags or 0x10
        w.u8(flags)
        w.u8(0)

        val extraMark = w.beginLength()
        // Maskendaten
        val mask = layer?.mask
        if (mask != null) {
            val mr = maskRect(layer)
            w.i32(20)
            w.i32(mr.top); w.i32(mr.left); w.i32(mr.bottom); w.i32(mr.right)
            w.u8(mask.defaultColor)
            w.u8(if (mask.enabled) 0 else 0x02)
            w.zeros(2)
        } else {
            w.i32(0)
        }
        // Fülloptionen „Mischen, wenn“: Gesamt und je Kanal diese Ebene/darunter (Standard 0–255 = keine Wirkung)
        val ranges = layer?.blendRanges?.raw?.takeIf { e !is Entry.GroupEnd && it.size % 4 == 0 && it.size >= 8 }
        if (ranges != null) { w.i32(ranges.size); w.bytes(ranges) } else { w.i32(40); repeat(10) { w.u16(0); w.u16(0xFFFF) } }
        val name = if (e is Entry.GroupEnd) GROUP_END_NAME else layer!!.name
        w.pascal(name, 4)

        // Zusatzinformationen
        block(w, "luni") { it.unicodeNoTerm(name) }
        block(w, "lyid") { it.i32(id) }
        if (layer != null) block(w, "iOpa") { it.u8((layer.fillOpacity * 255f).roundToInt().coerceIn(0, 255)); it.zeros(3) }
        // Eigene Daten: gesammelt und ins Ebenen-XMP („shmd“) geschrieben – eigene Zusatzblöcke
        // würden Photoshop beim Öffnen warnen lassen
        val own = LinkedHashMap<String, ByteArray>()
        if (layer?.mask?.linked == false) own[MASK_LINK_KEY] = byteArrayOf(0, 0, 0, 0)
        when (e) {
            is Entry.GroupStart -> block(w, "lsct") {
                it.i32(if (e.group.expanded) 1 else 2); it.ascii("8BIM"); it.ascii(e.group.blendMode.psdKey)
            }
            is Entry.GroupEnd -> block(w, "lsct") { it.i32(3); it.ascii("8BIM"); it.ascii(BlendMode.NORMAL.psdKey) }
            else -> {}
        }
        // Typ-spezifische Daten
        val skip = HashSet(GENERATED_KEYS)
        skip += PsdLayerXmp.OWN_KEYS.keys; skip += PsdLayerXmp.SHMD
        // Fülloptionen wie Photoshop für jede Ebene (1 Byte + 3 Füllbytes)
        if (layer != null && e !is Entry.GroupEnd) {
            skip += setOf("knko", "clbl", "infx")
            block(w, "clbl") { it.u8(if (layer.blendClipped) 1 else 0); it.u8(0); it.u8(0); it.u8(0) }
            block(w, "infx") { it.u8(if (layer.blendInterior) 1 else 0); it.u8(0); it.u8(0); it.u8(0) }
            block(w, "knko") { it.u8(layer.knockout); it.u8(0); it.u8(0); it.u8(0) }
        }
        // Vektormaske einer gewöhnlichen Ebene (Flags: Bit 0 umkehren, Bit 1 nicht verbunden, Bit 2 aus)
        val vm = layer?.vectorMask
        if (vm != null && layer !is de.photographics.core.doc.ShapeLayer) {
            skip += setOf("vmsk", "vsms")
            val flags = (if (vm.invert) 1 else 0) or (if (vm.linked) 0 else 2) or (if (vm.enabled) 0 else 4)
            block(w, "vmsk") { it.i32(3); it.i32(flags); it.bytes(PsdPaths.encode(vm.path, doc.width, doc.height, vm.startFull)) }
        }
        when (layer) {
            is AdjustmentLayer -> {
                skip += PsdAdjustments.KEYS
                for ((key, data) in PsdAdjustments.write(layer.adjustment)) block(w, key) { it.bytes(data) }
            }
            is TextLayer -> if (!layer.unchangedFromPsd) {
                // Geänderter/neuer Text: als Photoshop-Textebene (TySh, in Photoshop bearbeitbar) und
                // zusätzlich in unserem Block (verlustfrei für photographics)
                skip += "TySh"; skip += "tySh"
                own[PsdTextSmart.TEXT_KEY] = de.photographics.core.text.TextCodec.encode(layer.content, layer.transform, layer.legacyOrigin).toByteArray(Charsets.UTF_8)
                val lay = if (writePhotoshopText) layer.layout() else null
                if (lay != null) runCatching { EngineDataWriter.writeTySh(layer.content, layer.anchorTransform(), lay, textCounter.get().also { textCounter.set(it + 1) }) }.getOrNull()?.let { ty ->
                    block(w, "TySh") { it.bytes(ty) }
                }
            }
            is de.photographics.core.doc.FillLayer -> when (val f = layer.fill) {
                is de.photographics.core.doc.Fill.Solid -> { skip += setOf("SoCo", "GdFl", "PtFl"); block(w, "SoCo") { it.bytes(PsdPaths.solidColor(f.color)) } }
                is de.photographics.core.doc.Fill.Gradient -> { skip += setOf("SoCo", "GdFl", "PtFl"); block(w, "GdFl") { it.bytes(PsdFill.writeGradient(f.g)) } }
            }
            is de.photographics.core.doc.ShapeLayer -> {
                // Wie Photoshops Formebenen: Volltonfüllung, Vektormaske (Dokumentkoordinaten), Kontur
                skip += setOf("SoCo", "vmsk", "vsms", "vstk", "vscg", "vogk")
                block(w, "SoCo") { it.bytes(PsdPaths.solidColor(layer.fill ?: layer.stroke?.color ?: 0xFF000000.toInt())) }
                block(w, "vmsk") { it.bytes(PsdPaths.vectorMask(layer.docPath(), doc.width, doc.height)) }
                block(w, "vstk") { it.bytes(PsdPaths.stroke(layer.stroke, layer.fill != null)) }
            }
            is SmartLayer -> {
                skip += setOf("SoLd", "PlLd", "SoLE")
                // Als Photoshop-Smartobjekt: Lage in „SoLd“, Inhalt in „lnk2“ (global), Smartfilter als „filterFX“.
                // Photoshops Daten sind dann maßgeblich (in Photoshop geänderte Lage/Filter bleiben beim Öffnen
                // erhalten); eigene Kopien nur für das, was Photoshop nicht abbilden kann.
                val link = smartLinks.get()?.get(layer)
                val fx = if (link != null) PsdPsSmartFilters.write(layer.smartFilters) else null
                if (link != null) {
                    block(w, "PlLd") { it.bytes(PsdLinked.writePlacedLegacy(link, layer.corners(), layer.source.width, layer.source.height)) }
                    block(w, "SoLd") { it.bytes(PsdLinked.writePlaced(link, layer.corners(), layer.source.width, layer.source.height, doc.dpi.toDouble(), fx)) }
                } else {
                    own[PsdTextSmart.SMART_KEY] = PsdTextSmart.writeSmart(layer.source, layer.transform, layer.warp)
                    // Eingebetteter Inhalt mit Ebenen als eigene PSD
                    layer.contents?.let { c -> own[PsdTextSmart.CONTENTS_KEY] = write(c) }
                }
                if (layer.smartFilters.filters.isNotEmpty() && fx == null) own[PsdSmartFilters.KEY] = PsdSmartFilters.write(layer.smartFilters)
            }
            else -> {}
        }
        val shmd = PsdLayerXmp.shmd(layer?.preservedBlocks?.lastOrNull { it.key == PsdLayerXmp.SHMD }?.data, own)
        if (shmd != null) block(w, PsdLayerXmp.SHMD) { it.bytes(shmd) }
        if (layer != null) for (b in layer.preservedBlocks) {
            if (b.key in skip) continue
            blockHead(w, b.signature, b.key, b.data.size.toLong()); w.bytes(b.data)
            if (b.data.size % 2 == 1) w.u8(0)
        }
        w.endLength(extraMark, pad = 2)
    }

    private inline fun block(w: BinaryWriter, key: String, body: (BinaryWriter) -> Unit) {
        val b = BinaryWriter()
        body(b)
        val data = b.toByteArray()
        w.ascii("8BIM"); w.ascii(key)
        val padded = (data.size + 1) and 1.inv()
        w.i32(padded); w.bytes(data); w.zeros(padded - data.size)
    }

    // ---------------------------------------------------------------- zusammengeführtes Bild

    /** [band] als R, G, B, A je 16 Bit, in Teilstreifen auf allen Kernen gerechnet. */
    internal fun renderDeep(doc: Document, band: IntRect): ShortArray {
        val out = ShortArray(band.width * band.height * 4)
        Compositor.prepare(doc, 1, band)
        val sub = 32
        val count = (band.height + sub - 1) / sub
        de.photographics.core.image.Parallel.bands(count, band.width.toLong() * sub * 40, compute = { i ->
            val r = IntRect(band.left, band.top + i * sub, band.right, minOf(band.bottom, band.top + (i + 1) * sub))
            val s = ShortArray(r.width * r.height * 4)
            Compositor.toRgba16(Compositor.render(doc, r), s)
            r to s
        }, consume = { _, (r, s) -> System.arraycopy(s, 0, out, (r.top - band.top) * band.width * 4, s.size) })
        return out
    }

    /** Ein Graustufenkanal (Alphakanal) zeilenweise RLE-kodiert, bei 16 Bit unkomprimiert. */
    private fun encodeChannel(g: de.photographics.core.image.TileGrid, width: Int, height: Int, newSpool: () -> Spool): Pair<IntArray, Spool> {
        val counts = IntArray(height); val sp = newSpool()
        val rowLen = if (deep) width * 2 else width
        val row = ByteArray(rowLen); val px = IntArray(width)
        val enc = ByteArrayOutputStream(rowLen + rowLen / 64 + 4)
        for (y in 0 until height) {
            g.readRect(IntRect(0, y, width, y + 1), px)
            if (deep) { for (x in 0 until width) { row[x * 2] = px[x].toByte(); row[x * 2 + 1] = px[x].toByte() }; sp.write(row, 0, rowLen); continue }
            for (x in 0 until width) row[x] = px[x].toByte()
            enc.reset(); PackBits.encode(row, 0, rowLen, enc)
            counts[y] = enc.size(); sp.write(enc)
        }
        return counts to sp
    }

    private class Merged(val hasAlpha: Boolean, val counts: Array<IntArray>, val spools: Array<Spool>)

    /** Zusammengeführtes Bild streifenweise rendern und kodieren (R, G, B, A; 16 Bit unkomprimiert). */
    private fun encodeMerged(doc: Document, newSpool: () -> Spool): Merged {
        val width = doc.width; val height = doc.height
        val g = gray
        // Reihenfolge wie in der Datei: Farbkanäle, dann Transparenz
        val shifts = if (g != null) intArrayOf(0, 24) else intArrayOf(16, 8, 0, 24)
        val nc = shifts.size
        val counts = Array(nc) { IntArray(height) }
        val sp = Array(nc) { newSpool() }
        val rowLen = if (deep) width * 2 else width
        val row = ByteArray(rowLen)
        val enc = ByteArrayOutputStream(rowLen + rowLen / 64 + 4)
        var hasAlpha = false
        val bandH = maxOf(1, minOf(height, BAND_PIXELS / width / (if (deep) 4 else 1)))
        var y0 = 0
        while (y0 < height) {
            val y1 = minOf(height, y0 + bandH)
            val band = IntRect(0, y0, width, y1)
            // 16 Bit: R, G, B, A je 16 Bit aus dem Gleitkomma-Ergebnis, Zeilengruppen parallel gerechnet
            val deepPx = if (deep) renderDeep(doc, band).also { d -> if (g != null) for (i in 0 until band.width * band.height) d[i * 4] = g.gray16(d[i * 4].toInt() and 0xFFFF, d[i * 4 + 1].toInt() and 0xFFFF, d[i * 4 + 2].toInt() and 0xFFFF).toShort() } else null
            val px = if (deepPx == null) Compositor.renderArgb(doc, band).also { p -> if (g != null) toGray(g, p, null, p.size) } else null
            if (!hasAlpha) hasAlpha = if (px != null) px.any { (it ushr 24) != 255 } else (0 until band.width * band.height).any { deepPx!![it * 4 + 3] != (-1).toShort() }
            for (c in 0 until nc) {
                val s = shifts[c]
                // 16 Bit: Index im RGBA-Ergebnis (Grau steht nach der Umrechnung in R)
                val dc = if (g != null && c == 1) 3 else c
                for (y in y0 until y1) {
                    val o = (y - y0) * width
                    if (deepPx != null) {
                        for (x in 0 until width) { val v = deepPx[(o + x) * 4 + dc].toInt(); row[x * 2] = (v ushr 8).toByte(); row[x * 2 + 1] = v.toByte() }
                        sp[c].write(row, 0, rowLen)
                        continue
                    }
                    for (x in 0 until width) row[x] = (px!![o + x] ushr s).toByte()
                    enc.reset(); PackBits.encode(row, 0, rowLen, enc)
                    counts[c][y] = enc.size(); sp[c].write(enc)
                }
            }
            y0 = y1
        }
        return Merged(hasAlpha, counts, sp)
    }
}
