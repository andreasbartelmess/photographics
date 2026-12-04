package de.photographics.core.text

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Verzeichnis der verfügbaren Schriften (System, Benutzer, eigene importierte Dateien). Gelesen werden
 * beim Durchsuchen nur die Kopftabellen; das Ergebnis wird in [cacheFile] gespeichert, damit große
 * Sammlungen (CJK) nicht bei jedem Start gelesen werden. Schriften selbst werden erst bei Gebrauch
 * geladen und behalten.
 *
 * Gesucht wird wie in Photoshop nach dem PostScript-Namen; fehlt er, nach Familie und Schnitt, und
 * zuletzt nach einer Ersatzschrift ([resolve] meldet dann `substituted`).
 */
class FontCatalog(private val dirs: List<File>, private val cacheFile: File? = null) {
    /** Kopfdaten einer Schrift in einer Datei (bei Sammlungen [index] > 0). */
    data class Face(
        val path: String, val index: Int, val family: String, val style: String, val postScript: String,
        val weight: Int, val italic: Boolean, val width: Int, val fullName: String,
    ) {
        /** Anzeigename des Schnitts in Photoshop-Art (z. B. „Bold Italic“). */
        val styleName get() = style
    }

    @Volatile private var faces: List<Face> = emptyList()
    private val loaded = ConcurrentHashMap<String, OpenTypeFont>()
    @Volatile private var scanned = false

    /** Alle Schnitte, nach Familie und Gewicht sortiert. */
    fun faces(): List<Face> { ensure(); return faces }

    /** Familien in alphabetischer Folge. */
    fun families(): List<String> = faces().map { it.family }.distinct().sortedBy { it.lowercase() }

    /** Schnitte einer Familie (Regular zuerst). */
    fun styles(family: String): List<Face> = faces().filter { it.family.equals(family, true) }
        .sortedWith(compareBy({ it.width != 5 }, { it.italic }, { kotlin.math.abs(it.weight - 400) }, { it.weight }))

    /** Neu durchsuchen (nach Import oder wenn sich Ordner geändert haben). */
    @Synchronized fun rescan() { scanned = false; ensure() }

    @Synchronized private fun ensure() {
        if (scanned) return
        val cache = readCache()
        val out = ArrayList<Face>()
        val newCache = HashMap<String, Pair<String, List<Face>>>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            dir.walkTopDown().maxDepth(6).filter { it.isFile && it.extension.lowercase() in EXT }.forEach { f ->
                val key = f.absolutePath
                val stamp = "${f.length()}:${f.lastModified()}"
                val fs = cache[key]?.takeIf { it.first == stamp }?.second ?: runCatching { readFaces(f) }.getOrDefault(emptyList())
                newCache[key] = stamp to fs
                out += fs
            }
        }
        faces = out.distinctBy { it.postScript }.sortedWith(compareBy({ it.family.lowercase() }, { it.weight }, { it.italic }))
        scanned = true
        writeCache(newCache)
    }

    /** Geladene Schrift zu einem Schnitt (behalten, solange das Programm läuft). */
    fun load(face: Face): OpenTypeFont? = loaded["${face.path}#${face.index}"] ?: runCatching {
        val all = OpenTypeFont.load(File(face.path).readBytes())
        all.getOrNull(face.index)?.also { loaded["${face.path}#${face.index}"] = it }
    }.getOrNull()

    /** Ergebnis einer Schriftsuche: Schnitt und ob es ein Ersatz ist (Photoshop: „fehlende Schrift“). */
    data class Resolved(val face: Face, val font: OpenTypeFont, val substituted: Boolean)

    /**
     * Schrift zu einem PostScript-Namen (wie in PSD-Dateien) oder „Familie Schnitt“ suchen; [fallback]
     * sind Familien, die bei Fehlen der Reihe nach probiert werden.
     */
    fun resolve(postScript: String, family: String? = null, style: String? = null, fallback: List<String> = DEFAULT_FALLBACK): Resolved? {
        val all = faces()
        val ps = postScript.trim()
        all.firstOrNull { it.postScript.equals(ps, true) }?.let { f -> load(f)?.let { return Resolved(f, it, false) } }
        if (family != null) {
            val fam = all.filter { it.family.equals(family, true) }
            val pick = fam.firstOrNull { style != null && it.style.equals(style, true) } ?: fam.firstOrNull()
            pick?.let { f -> load(f)?.let { return Resolved(f, it, style != null && !f.style.equals(style, true)) } }
        }
        // PostScript-Name „Familie-Schnitt“ zerlegen (ArialMT, Helvetica-Bold …)
        val guessFam = ps.substringBefore('-').removeSuffix("MT").removeSuffix("PS")
        val guessStyle = ps.substringAfter('-', "")
        val wantBold = "bold" in guessStyle.lowercase() || "black" in guessStyle.lowercase() || "heavy" in guessStyle.lowercase()
        val wantItalic = "italic" in guessStyle.lowercase() || "oblique" in guessStyle.lowercase()
        fun pickIn(fam: List<Face>) = fam.minByOrNull { (if (it.italic != wantItalic) 10 else 0) + kotlin.math.abs(it.weight - if (wantBold) 700 else 400) / 100 }
        all.filter { it.family.replace(" ", "").equals(guessFam, true) }.let(::pickIn)?.let { f -> load(f)?.let { return Resolved(f, it, true) } }
        // Metrisch kompatible freie Schriften (gleiche Breiten → gleiche Umbrüche wie in Photoshop)
        METRIC_ALIASES[guessFam.lowercase()]?.let { alts ->
            for (alt in alts) all.filter { it.family.equals(alt, true) }.let(::pickIn)?.let { f -> load(f)?.let { return Resolved(f, it, true) } }
        }
        for (fb in fallback) {
            all.filter { it.family.equals(fb, true) }.let(::pickIn)?.let { f -> load(f)?.let { return Resolved(f, it, true) } }
        }
        return all.firstOrNull()?.let { f -> load(f)?.let { Resolved(f, it, true) } }
    }

    /** Schnitt zu Familie + Gewicht/Kursiv (Auswahl im Zeichenbedienfeld). */
    fun face(family: String, style: String): Face? = styles(family).firstOrNull { it.style.equals(style, true) } ?: styles(family).firstOrNull()

    // ---------------------------------------------------------------- Kopftabellen lesen

    private fun readFaces(f: File): List<Face> = RandomAccessFile(f, "r").use { raf ->
        val tag = ByteArray(4); raf.readFully(tag)
        if (String(tag, Charsets.ISO_8859_1) == "ttcf") {
            raf.seek(8); val n = raf.readInt().coerceIn(0, 256)
            val offs = IntArray(n) { raf.readInt() }
            offs.toList().mapIndexedNotNull { i, o -> runCatching { readFace(raf, f.absolutePath, o.toLong(), i) }.getOrNull() }
        } else listOfNotNull(readFace(raf, f.absolutePath, 0, 0))
    }

    private fun readFace(raf: RandomAccessFile, path: String, base: Long, index: Int): Face? {
        raf.seek(base + 4)
        val n = raf.readUnsignedShort()
        val tables = HashMap<String, Pair<Long, Int>>()
        for (i in 0 until n) {
            raf.seek(base + 12 + i * 16L)
            val t = ByteArray(4); raf.readFully(t)
            raf.readInt()
            val off = raf.readInt().toLong() and 0xFFFFFFFFL; val len = raf.readInt()
            tables[String(t, Charsets.ISO_8859_1)] = off to len
        }
        if ("glyf" !in tables && "CFF " !in tables && "CFF2" !in tables) return null
        fun read(tag: String, max: Int = 1 shl 20): ByteArray? = tables[tag]?.let { (o, l) -> if (l <= 0 || l > max) null else ByteArray(l).also { raf.seek(o); raf.readFully(it) } }
        val name = read("name") ?: return null
        val names = parseNames(name)
        val os2 = read("OS/2")
        val post = read("post", 64)
        fun u16(b: ByteArray, o: Int) = if (o + 1 < b.size) ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF) else 0
        val family = names[16] ?: names[1] ?: return null
        val style = names[17] ?: names[2] ?: "Regular"
        val weight = os2?.let { u16(it, 4) } ?: 400
        val width = os2?.let { u16(it, 6) } ?: 5
        val sel = os2?.let { u16(it, 62) } ?: 0
        val angle = post?.let { if (it.size >= 8) ((u16(it, 4) shl 16) or u16(it, 6)) else 0 } ?: 0
        val italic = (sel and 1) != 0 || (sel and 0x200) != 0 || angle != 0 || style.lowercase().let { "italic" in it || "oblique" in it }
        return Face(path, index, family, style, names[6] ?: "$family-$style".replace(" ", ""), weight, italic, width, names[4] ?: "$family $style")
    }

    private fun parseNames(b: ByteArray): Map<Int, String> {
        fun u16(o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        val count = u16(2); val strings = u16(4)
        val best = HashMap<Int, Pair<Int, String>>()
        for (i in 0 until count) {
            val r = 6 + i * 12
            if (r + 12 > b.size) break
            val pid = u16(r); val eid = u16(r + 2); val lang = u16(r + 4); val id = u16(r + 6)
            val len = u16(r + 8); val off = strings + u16(r + 10)
            if (off + len > b.size) continue
            val score = when { pid == 3 && lang == 0x409 -> 4; pid == 3 && (lang and 0xFF) == 9 -> 3; pid == 0 -> 2; pid == 3 -> 1; pid == 1 && eid == 0 && lang == 0 -> 1; else -> 0 }
            if (score == 0) continue
            val s = if (pid == 1) String(b, off, len, Charsets.ISO_8859_1) else String(b, off, len, Charsets.UTF_16BE)
            if ((best[id]?.first ?: -1) < score) best[id] = score to s.trim()
        }
        return best.mapValues { it.value.second }
    }

    // ---------------------------------------------------------------- Zwischenspeicher

    private fun readCache(): Map<String, Pair<String, List<Face>>> {
        val f = cacheFile ?: return emptyMap()
        if (!f.isFile) return emptyMap()
        val m = HashMap<String, Pair<String, MutableList<Face>>>()
        runCatching {
            f.forEachLine { line ->
                val p = line.split('\t')
                if (p.size < 11 || p[0] != "F") return@forEachLine
                val face = Face(p[2], p[3].toInt(), p[4], p[5], p[6], p[7].toInt(), p[8] == "1", p[9].toInt(), p[10])
                m.getOrPut(p[2]) { p[1] to ArrayList() }.second += face
            }
        }
        // Dateien ohne verwendbare Schrift: Zeile „E“
        runCatching { f.forEachLine { line -> val p = line.split('\t'); if (p.size == 3 && p[0] == "E") m.getOrPut(p[2]) { p[1] to ArrayList() } } }
        return m
    }

    private fun writeCache(m: Map<String, Pair<String, List<Face>>>) {
        val f = cacheFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.bufferedWriter().use { w ->
                for ((path, v) in m) {
                    if (v.second.isEmpty()) { w.write("E\t${v.first}\t$path\n"); continue }
                    for (x in v.second) {
                        fun c(s: String) = s.replace('\t', ' ').replace('\n', ' ')
                        w.write("F\t${v.first}\t$path\t${x.index}\t${c(x.family)}\t${c(x.style)}\t${c(x.postScript)}\t${x.weight}\t${if (x.italic) 1 else 0}\t${x.width}\t${c(x.fullName)}\n")
                    }
                }
            }
            tmp.renameTo(f)
        }
    }

    companion object {
        private val EXT = setOf("ttf", "otf", "ttc", "otc")

        /** Ersatzschriften, wenn eine Schrift fehlt (Photoshop nimmt Myriad Pro). */
        val DEFAULT_FALLBACK = listOf("Myriad Pro", "Source Sans 3", "Source Sans Pro", "Noto Sans", "Open Sans", "Roboto", "Cantarell", "Adwaita Sans", "DejaVu Sans", "Liberation Sans", "Arial")

        /** Schriften mit gleichen Laufweiten (Liberation, URW, Carlito/Caladea). */
        val METRIC_ALIASES = mapOf(
            "arial" to listOf("Liberation Sans", "Arimo", "Nimbus Sans"), "helvetica" to listOf("Nimbus Sans", "Liberation Sans", "TeX Gyre Heros"),
            "timesnewroman" to listOf("Liberation Serif", "Tinos", "Nimbus Roman"), "times" to listOf("Nimbus Roman", "Liberation Serif"),
            "couriernew" to listOf("Liberation Mono", "Cousine", "Nimbus Mono PS"), "courier" to listOf("Nimbus Mono PS", "Liberation Mono"),
            "calibri" to listOf("Carlito"), "cambria" to listOf("Caladea"), "arialnarrow" to listOf("Liberation Sans Narrow"),
        )

        /** Vom Programm gesetzter Katalog der Plattform. */
        @Volatile var current: FontCatalog? = null
    }
}
