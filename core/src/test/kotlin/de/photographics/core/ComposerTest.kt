package de.photographics.core

import de.photographics.core.text.CharStyle
import de.photographics.core.text.Composer
import de.photographics.core.text.FontCatalog
import de.photographics.core.text.Kerning
import de.photographics.core.text.ParaAlign
import de.photographics.core.text.ParaStyle
import de.photographics.core.text.RichText
import de.photographics.core.text.TextContent
import de.photographics.core.text.TextLayoutEngine
import de.photographics.core.text.TextShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Zeilenumbruch gegen Photoshop 2026 (ArialMT, ohne Unterschneidung, ohne Silbentrennung, 72 ppi; gemessen mit
 * ~/vm-tools/pg/comp/measure.jsx): je Absatz Alle-Zeilen-/Ein-Zeilen-Setzer × links/Blocksatz.
 */
class ComposerTest {
    private val catalog by lazy { FontCatalog(listOf(File("/usr/share/fonts"))) }

    private fun cases(name: String): List<Triple<String, Int, Int>> {
        val json = javaClass.getResource("/text/composer/$name")!!.readText()
        val re = Regex("\\{\\s*\"t\":\\s*\"((?:[^\"\\\\]|\\\\.)*)\",\\s*\"w\":\\s*(\\d+),\\s*\"s\":\\s*(\\d+)\\s*\\}")
        return re.findAll(json).map { Triple(it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.toList()
    }

    fun lines(text: String, width: Int, size: Int, composer: Composer, align: ParaAlign, hyphenate: Boolean = false): List<String> {
        val engine = TextLayoutEngine(catalog)
        val rich = RichText.plain(text, CharStyle(font = "ArialMT", size = size.toFloat(), kerning = Kerning.NONE),
            ParaStyle(align = align, composer = composer, hyphenate = hyphenate))
        val lay = engine.layout(TextContent(rich, TextShape.Box(width.toFloat(), 1500f)))
        // Getrennte Zeilen: Trennstrich-Glyphe hinter dem letzten Zeichen
        val hyphenAfter = lay.glyphs.filter { g -> g.gid == g.font.glyph('-'.code) && text.getOrNull(g.charIndex) != '-' }.map { it.charIndex }.toSet()
        return lay.lines.map { l -> text.substring(l.start, l.end).trimEnd() + (if (l.end - 1 in hyphenAfter) "-" else "") }
    }

    /** Mit Silbentrennung (Photoshop-Vorgaben, Deutsch): Ein-Zeilen-Setzer fast exakt, Alle-Zeilen-Setzer angenähert. */
    @Test fun hyphenationLikePhotoshop() {
        assumeTrue(File("/usr/share/fonts/liberation-sans-fonts").isDirectory)
        val ps = javaClass.getResource("/text/composer/psh.tsv")!!.readText().lines().filter { it.isNotBlank() }
            .associate { l -> val p = l.split('\t'); (p[0].toInt() to p[1]) to p[2].split('|').map { it.trimEnd() } }
        val cs = cases("cases.json")
        val ok = HashMap<String, Int>()
        for ((i, c) in cs.withIndex()) for (k in listOf("EL", "EJ", "SL", "SJ")) {
            val comp = if (k[0] == 'E') Composer.EVERY_LINE else Composer.SINGLE_LINE
            val al = if (k[1] == 'L') ParaAlign.LEFT else ParaAlign.JUSTIFY_LEFT
            val ours = lines(c.first, c.second, c.third, comp, al, hyphenate = true)
            if (ours == ps[i to k]) ok.merge(k, 1, Int::plus)
            else if (System.getenv("PG_COMPOSER_VERBOSE") != null) println("HYPH $i $k w=${c.second} s=${c.third}\n  PS:   ${ps[i to k]}\n  wir:  $ours")
        }
        println("HYPH Treffer: " + listOf("EL", "EJ", "SL", "SJ").joinToString { "$it ${ok[it] ?: 0}/${cs.size}" })
        assertTrue("SL ${ok["SL"]}", (ok["SL"] ?: 0) >= 35)
        assertTrue("SJ ${ok["SJ"]}", (ok["SJ"] ?: 0) >= 35)
    }

    /** Treffer (ganzer Absatz gleich umbrochen) je Setzer/Ausrichtung über beide Messsätze (je 40 Absätze). */
    @Test fun matchesPhotoshop() {
        assumeTrue(File("/usr/share/fonts/liberation-sans-fonts").isDirectory)
        val ok = HashMap<String, Int>()
        val cs = ArrayList<Triple<String, Int, Int>>()
        for ((cf, pf) in listOf("cases.json" to "ps.tsv", "cases2.json" to "ps2.tsv")) {
            val ps = javaClass.getResource("/text/composer/$pf")!!.readText().lines().filter { it.isNotBlank() }
                .associate { l -> val p = l.split('\t'); (p[0].toInt() to p[1]) to p[2].split('|').map { it.trimEnd() } }
            val set = cases(cf); cs += set
            for ((i, c) in set.withIndex()) for (k in listOf("EL", "EJ", "SL", "SJ")) {
                val comp = if (k[0] == 'E') Composer.EVERY_LINE else Composer.SINGLE_LINE
                val al = if (k[1] == 'L') ParaAlign.LEFT else ParaAlign.JUSTIFY_LEFT
                val ours = lines(c.first, c.second, c.third, comp, al)
                val want = ps[i to k]!!
                if (ours == want) ok.merge(k, 1, Int::plus)
                else if (System.getenv("PG_COMPOSER_VERBOSE") != null) println("COMPOSER $cf $i $k w=${c.second} s=${c.third}\n  PS:   $want\n  wir:  $ours")
            }
        }
        System.getenv("PG_COMPOSER_DUMP")?.let { out ->
            val f = catalog.resolve("ArialMT")!!.font
            val chars = cs.flatMap { it.first.codePoints().toArray().toList() }.toSortedSet()
            File(out).writeText("upm\t${f.unitsPerEm}\n" + chars.joinToString("") { "${String(Character.toChars(it))}\t${f.advance(f.glyph(it))}\n" })
        }
        println("COMPOSER Treffer: " + listOf("EL", "EJ", "SL", "SJ").joinToString { "$it ${ok[it] ?: 0}/${cs.size}" })
        // Ein-Zeilen-Setzer exakt; Alle-Zeilen-Setzer ist ein angepasstes Modell (Stand 2026-12: 67 bzw. 65 von 80)
        assertEquals(cs.size, ok["SL"]); assertEquals(cs.size, ok["SJ"])
        assertTrue("EL ${ok["EL"]}", (ok["EL"] ?: 0) >= 67)
        assertTrue("EJ ${ok["EJ"]}", (ok["EJ"] ?: 0) >= 65)
    }

    /** PG_COMPOSER_PNG=datei.png: Fall 7 (140 pt, 12 pt) mit Alle-Zeilen-Setzer + Trennung, Rahmen als graue Linie. */
    @Test fun renderSample() {
        val out = System.getenv("PG_COMPOSER_PNG") ?: return
        val c = cases("cases.json")[3]
        val engine = TextLayoutEngine(catalog)
        val w = 700; val h = 520
        val acc = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for ((col, hy) in listOf(0 to false, 1 to true)) {
            val rich = RichText.plain(c.first, CharStyle(font = "ArialMT", size = c.third.toFloat(), kerning = Kerning.NONE), ParaStyle(composer = Composer.EVERY_LINE, hyphenate = hy))
            val x0 = 20 + col * 340
            val r = de.photographics.core.text.TextRender.render(engine.layout(TextContent(rich, TextShape.Box(c.second.toFloat(), 500f))),
                de.photographics.core.image.Affine.translate(x0.toDouble(), 10.0), de.photographics.core.text.TextAntiAlias.SHARP, w, h)
            val p = IntArray(w * h); r.readRect(de.photographics.core.image.IntRect(0, 0, w, h), p)
            for (i in p.indices) { val a = p[i] ushr 24; if (a > 0) { val v = 255 - a; acc[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v } }
            for (y in 0 until h) { acc[y * w + x0] = 0xFFFF0000.toInt(); acc[y * w + x0 + c.second] = 0xFFFF0000.toInt() }
        }
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, w, h, acc, 0, w)
        javax.imageio.ImageIO.write(img, "png", File(out))
    }
}
