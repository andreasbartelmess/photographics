package de.photographics.core

import de.photographics.core.image.Affine
import de.photographics.core.image.IntRect
import de.photographics.core.text.CharStyle
import de.photographics.core.text.FontCatalog
import de.photographics.core.text.OpenTypeFont
import de.photographics.core.text.ParaAlign
import de.photographics.core.text.ParaStyle
import de.photographics.core.text.RichText
import de.photographics.core.text.Run
import de.photographics.core.text.TextAntiAlias
import de.photographics.core.text.TextContent
import de.photographics.core.text.TextLayoutEngine
import de.photographics.core.text.TextRender
import de.photographics.core.text.TextShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Textsatz mit Systemschriften (übersprungen, wenn keine vorhanden sind). */
class TextEngineTest {
    private val dirs = listOf(File("/usr/share/fonts"), File(System.getProperty("user.home"), ".local/share/fonts"))
    private val catalog by lazy { FontCatalog(dirs) }

    private fun font(name: String): OpenTypeFont? = File("/usr/share/fonts").walkTopDown().firstOrNull { it.name == name }?.let { OpenTypeFont.load(it.readBytes()).first() }

    @Test fun parsesTrueTypeAndCff() {
        val ttf = font("LiberationSans-Regular.ttf"); val otf = font("Comfortaa-Regular.otf")
        assumeTrue(ttf != null && otf != null)
        for (f in listOf(ttf!!, otf!!)) {
            val g = f.glyph('A'.code)
            assertTrue("${f.family}: Glyphe für A", g > 0)
            val o = f.outline(g)
            assertTrue("${f.family}: Umriss", !o.isEmpty)
            val b = o.bounds()!!
            // A steht auf der Grundlinie und ist etwa Versalhöhe hoch
            assertTrue("${f.family}: Unterkante ${b[1]}", kotlin.math.abs(b[1]) < f.unitsPerEm * 0.02)
            assertTrue("${f.family}: Höhe ${b[3]}", b[3] > f.unitsPerEm * 0.6 && b[3] < f.unitsPerEm * 0.85)
            assertTrue(f.advance(g) > 0)
        }
        assertEquals("Liberation Sans", ttf.family)
        assertEquals("LiberationSans", ttf.postScriptName)
        // Unterschneidung „AV“ ist in Liberation Sans negativ
        assertTrue("Kerning AV", ttf.kerning(ttf.glyph('A'.code), ttf.glyph('V'.code)) < 0)
    }

    /** Formatierter Text übersteht Speichern und Öffnen (eigener PSD-Block v2), auch ohne Schriftkatalog. */
    @Test fun richTextSurvivesPsd() {
        val a = CharStyle(font = "LiberationSans-Bold", family = "Liberation Sans", fontStyle = "Bold", size = 40f, tracking = 50, underline = true, color = 0xFF112233.toInt())
        val b = a.copy(fontStyle = "Italic", caps = de.photographics.core.text.Caps.SMALL, leading = 60f, baselineShift = -3f, language = "en")
        val rich = RichText("Erster; Absatz|x\nZweiter: \u2028 Zeile", listOf(Run(7, a), Run(30, b)),
            listOf(Run(0, ParaStyle(align = ParaAlign.CENTER, spaceAfter = 12f)), Run(0, ParaStyle(align = ParaAlign.JUSTIFY_RIGHT, wordSpacing = floatArrayOf(0.7f, 1f, 1.5f)))))
        val content = TextContent(rich, TextShape.Box(500f, 300f), antiAlias = TextAntiAlias.SMOOTH,
            warp = de.photographics.core.text.TextWarp(de.photographics.core.text.TextWarp.Style.FLAG, 0.3f, 0.1f, -0.2f))
        val t = Affine(1.0, 0.1, -0.1, 1.0, 40.0, 50.0)
        val enc = de.photographics.core.text.TextCodec.encode(content, t, false)
        val (c2, t2, legacy) = de.photographics.core.text.TextCodec.decode(enc)!!
        assertEquals(content, c2); assertEquals(t, t2); assertTrue(!legacy)
        // Über eine PSD-Datei
        val doc = de.photographics.core.doc.Document.blank(640, 480)
        val layer = de.photographics.core.doc.TextLayer("T", content, t, 640, 480)
        doc.root.add(layer, doc.root.children.size)
        val back = de.photographics.core.psd.PsdReader.read(de.photographics.core.psd.PsdWriter.write(doc))
        val tl = back.allLayers().filterIsInstance<de.photographics.core.doc.TextLayer>().single()
        assertEquals(content, tl.content); assertEquals(t, tl.transform)
        // Bearbeiten: Einfügen, Löschen, Format der Markierung
        val r2 = rich.insert(3, "XY").delete(0, 2).mapChars(0, 3, { it.copy(size = 99f) })
        assertEquals("sXYter; Absatz|x\nZweiter: \u2028 Zeile", r2.text)
        assertEquals(99f, r2.charStyleAt(2).size); assertEquals(40f, r2.charStyleAt(3).size)
        assertEquals(2, r2.paras.size)
        assertEquals(ParaAlign.CENTER, r2.paraStyleAt(0).align)
        val merged = r2.delete(r2.text.indexOf('\n'), r2.text.indexOf('\n') + 1)
        assertEquals(1, merged.paras.size)
        val split = rich.insert(3, "\n")
        assertEquals(3, split.paras.size); assertEquals(ParaAlign.CENTER, split.paraStyleAt(5).align)
    }

    @Test fun catalogResolvesPostScriptNames() {
        assumeTrue(File("/usr/share/fonts/liberation-sans-fonts").isDirectory)
        val r = catalog.resolve("LiberationSans-Bold")!!
        assertEquals("Liberation Sans", r.face.family)
        assertTrue(r.face.weight >= 700)
        assertTrue(!r.substituted)
        val miss = catalog.resolve("MyriadPro-Regular")!!
        assertTrue(miss.substituted)
    }

    @Test fun layoutAndRender() {
        assumeTrue(File("/usr/share/fonts/liberation-sans-fonts").isDirectory)
        val engine = TextLayoutEngine(catalog)
        val base = CharStyle(font = "LiberationSans", size = 40f)
        val txt = "Typografie fi AV Wa 1/2 – Größe ß\nZweiter Absatz mit einem längeren Text, der im Rahmen umbrechen muss."
        val rich = RichText(txt, listOf(Run(10, base.copy(color = 0xFFB00020.toInt())), Run(txt.length - 10, base)),
            listOf(Run(0, ParaStyle()), Run(0, ParaStyle(align = ParaAlign.JUSTIFY_LEFT, firstLineIndent = 30f))))
        val box = TextContent(rich, TextShape.Box(700f, 400f))
        val lay = engine.layout(box)
        assertTrue("mehrere Zeilen: ${lay.lines.size}", lay.lines.size >= 3)
        // Blocksatz: alle Zeilen außer der letzten des zweiten Absatzes füllen die Breite
        val second = lay.lines.filter { it.paragraph == 1 }
        for (l in second.dropLast(1)) assertEquals(700.0 - 30.0 * (if (l === second.first()) 1 else 0), l.width, 0.5)
        // Automatischer Zeilenabstand 120 %
        assertEquals(48.0, lay.lines[1].baseline - lay.lines[0].baseline, 0.01)
        // Punkttext: Grundlinie im Ursprung
        val point = engine.layout(TextContent(RichText.plain("Hallo", base)))
        assertEquals(0.0, point.lines[0].baseline, 1e-9)
        // Cursor: am Ende = Breite
        assertEquals(point.lines[0].width, point.caret(5)[0], 1e-6)

        val grid = TextRender.render(lay, Affine.translate(20.0, 20.0), TextAntiAlias.SHARP, 760, 460)
        val px = IntArray(760 * 460); grid.readRect(IntRect(0, 0, 760, 460), px)
        assertTrue("Text gezeichnet", px.count { (it ushr 24) > 128 } > 2000)
        System.getenv("PG_TEXT_OUT")?.let { out ->
            val img = java.awt.image.BufferedImage(760, 460, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            // auf Weiß
            for (i in px.indices) {
                val a = (px[i] ushr 24) / 255.0
                val ch = { s: Int -> (((px[i] shr s) and 255) * a + 255 * (1 - a)).toInt() }
                px[i] = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
            img.setRGB(0, 0, 760, 460, px, 0, 760)
            javax.imageio.ImageIO.write(img, "png", File(out, "text-layout.png"))
            // CFF, CFF2 (variabel) und TrueType nebeneinander
            val y = intArrayOf(0)
            val samples = listOf("Comfortaa-Regular", "Cantarell-Regular", "LiberationSerif-Italic", "DejaVuSans", "SourceCodePro-Regular", "NotoSans-Regular")
            val w2 = 900; val h2 = 70 * samples.size
            val g2 = de.photographics.core.image.TileGrid(w2, h2)
            for (s in samples) {
                val l = engine.layout(TextContent(RichText.plain("$s: Hamburgefonstiv 0123 äöü ffi", CharStyle(font = s, size = 36f))))
                val r = TextRender.render(l, Affine.translate(10.0, 50.0 + y[0]), TextAntiAlias.SHARP, w2, h2)
                val p = IntArray(w2 * h2); r.readRect(IntRect(0, 0, w2, h2), p)
                val q = IntArray(w2 * h2); g2.readRect(IntRect(0, 0, w2, h2), q)
                for (i in p.indices) if ((p[i] ushr 24) > (q[i] ushr 24)) q[i] = p[i]
                g2.writeRect(IntRect(0, 0, w2, h2), q)
                y[0] += 70
            }
            val p = IntArray(w2 * h2); g2.readRect(IntRect(0, 0, w2, h2), p)
            for (i in p.indices) { val a = (p[i] ushr 24) / 255.0; val v = (255 * (1 - a)).toInt(); p[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
            val img2 = java.awt.image.BufferedImage(w2, h2, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            img2.setRGB(0, 0, w2, h2, p, 0, w2)
            javax.imageio.ImageIO.write(img2, "png", File(out, "text-fonts.png"))
        }
    }
}

/** PG_PS_TEXT_OUT=datei.psd: Testdatei mit eigenen Textebenen für die Prüfung in Photoshop schreiben. */
class PsTextWriteFixture {
    @Test fun write() {
        val out = System.getenv("PG_PS_TEXT_OUT") ?: return
        de.photographics.core.text.TextSystem.catalog = FontCatalog(listOf(File("/usr/share/fonts")))
        val doc = de.photographics.core.doc.Document.blank(1200, 800)
        val only = System.getenv("PG_PS_TEXT_ONLY")
        fun add(name: String, c: TextContent, t: Affine) { if (only != null && only != name) return; doc.root.add(de.photographics.core.doc.TextLayer(name, c, t, 1200, 800), doc.root.children.size) }
        val arial = CharStyle(font = "ArialMT", size = 60f, language = "de")
        add("punkt", TextContent(RichText.plain("Hallo Welt AV", arial)), Affine.translate(100.0, 120.0))
        val t2 = "Rot Fett unter klein HOCH weit"
        add("laeufe", TextContent(RichText(t2, listOf(Run(3, arial.copy(size = 50f, color = 0xFFDC1428.toInt())), Run(5, arial.copy(size = 50f, fauxBold = true)),
            Run(6, arial.copy(size = 50f, underline = true)), Run(6, arial.copy(size = 50f, caps = de.photographics.core.text.Caps.SMALL)),
            Run(5, arial.copy(size = 50f, position = de.photographics.core.text.BaselinePosition.SUPER)), Run(5, arial.copy(size = 36f, tracking = 200))),
            listOf(Run(0, ParaStyle())))), Affine.translate(100.0, 260.0))
        val t3 = "Ein Absatz im Rahmen mit Blocksatz, der über mehrere Zeilen umbricht und einen Einzug hat.\nZweiter Absatz zentriert."
        add("absatz", TextContent(RichText(t3, listOf(Run(t3.length, arial.copy(size = 28f))),
            listOf(Run(0, ParaStyle(align = ParaAlign.JUSTIFY_LEFT, firstLineIndent = 20f, composer = de.photographics.core.text.Composer.SINGLE_LINE)),
                Run(0, ParaStyle(align = ParaAlign.CENTER, spaceBefore = 10f, composer = de.photographics.core.text.Composer.SINGLE_LINE)))), TextShape.Box(450f, 300f)), Affine.translate(650.0, 330.0))
        add("bogen", TextContent(RichText.plain("Verkrümmt", arial.copy(size = 70f, color = 0xFF143CC8.toInt())), warp = de.photographics.core.text.TextWarp(de.photographics.core.text.TextWarp.Style.ARC, 0.5f)), Affine.translate(120.0, 520.0))
        add("gedreht", TextContent(RichText.plain("Gedreht", arial.copy(size = 48f))), Affine(1.4095, -0.5130, 0.5130, 1.4095, 301.7, 693.6))
        File(out).writeBytes(de.photographics.core.psd.PsdWriter.write(doc))
    }
}

/** PG_FAUX_OUT=datei.png: dieselben Zeilen wie ~/vm-tools/text/faux.jsx (Faux-Stile, Linien) mit unserem Satz. */
class FauxReference {
    @Test fun render() {
        val out = System.getenv("PG_FAUX_OUT") ?: return
        val engine = TextLayoutEngine(FontCatalog(listOf(File("/usr/share/fonts"))))
        val w = 1000; val h = 800
        val grid = de.photographics.core.image.TileGrid(w, h)
        val base = CharStyle(font = "ArialMT", size = 100f)
        val rows = listOf(150.0 to base, 330.0 to base.copy(fauxBold = true), 510.0 to base.copy(fauxItalic = true), 700.0 to base.copy(underline = true, strikethrough = true))
        val acc = IntArray(w * h)
        for ((y, st) in rows) {
            val r = TextRender.render(engine.layout(TextContent(RichText.plain("HIH", st))), Affine.translate(100.0, y), TextAntiAlias.SHARP, w, h)
            val p = IntArray(w * h); r.readRect(IntRect(0, 0, w, h), p)
            for (i in p.indices) if ((p[i] ushr 24) > (acc[i] ushr 24)) acc[i] = p[i]
        }
        for (i in acc.indices) { val v = 255 - (acc[i] ushr 24); acc[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, w, h, acc, 0, w)
        javax.imageio.ImageIO.write(img, "png", File(out))
    }
}

/** Bogen 50 % wie Photoshop: Grenzen des verkrümmten Textes (ArialMT 70 pt bei (120, 520)) ≈ 67, 402, 501, 526. */
class WarpParityTest {
    @Test fun arcMatchesPhotoshopBounds() {
        assumeTrue(File("/usr/share/fonts/liberation-sans-fonts").isDirectory)
        val engine = TextLayoutEngine(FontCatalog(listOf(File("/usr/share/fonts"))))
        val c = TextContent(RichText.plain("Verkrümmt", CharStyle(font = "ArialMT", size = 70f)), warp = de.photographics.core.text.TextWarp(de.photographics.core.text.TextWarp.Style.ARC, 0.5f))
        val g = TextRender.render(engine.layout(c), Affine.translate(120.0, 520.0), TextAntiAlias.SHARP, 1200, 800, c.warp)
        val b = g.contentBounds()
        println("WARP Bogen: $b (Photoshop 67,402 – 501,526), Satzgrenzen ${engine.layout(c).bounds.toList()} (Photoshop 0, -60.07, 338.38, 22.7)")
        assertEquals(67.0, b.left.toDouble(), 6.0); assertEquals(402.0, b.top.toDouble(), 6.0)
        assertEquals(501.0, b.right.toDouble(), 6.0); assertEquals(526.0, b.bottom.toDouble(), 6.0)
    }
}

/** PG_WARP_DOTS=dots.json (~/vm-tools/text/dots.py): Abweichung unserer Verkrümmung je Stil gegen Photoshops Punktraster. */
class WarpGridCheck {
    @Test fun compare() {
        val f = System.getenv("PG_WARP_DOTS") ?: return
        val txt = File(f).readText()
        for (st in de.photographics.core.text.TextWarp.Style.entries) {
            if (st == de.photographics.core.text.TextWarp.Style.NONE) continue
            val block = Regex("\"${st.psId}\": \\{([^}]*)\\}").find(txt)?.groupValues?.get(1) ?: continue
            val wp = de.photographics.core.text.TextWarper(de.photographics.core.text.TextWarp(st, 0.5f), doubleArrayOf(294.0, 394.0, 1306.0, 806.0))
            var sum = 0.0; var max = 0.0; var n = 0
            for (m in Regex("\"(\\d+),(\\d+)\": \\[([-0-9.e]+), ([-0-9.e]+)\\]").findAll(block)) {
                val (i, j, x, y) = m.destructured
                val (px, py) = wp.map(300.0 + 100 * i.toInt(), 400.0 + 100 * j.toInt())
                val d = kotlin.math.hypot(px - x.toDouble(), py - y.toDouble()); sum += d; if (d > max) max = d; n++
            }
            println("WARPGRID ${st.name}: mittel ${"%.1f".format(sum / n)} px, max ${"%.1f".format(max)} px")
        }
    }
}
