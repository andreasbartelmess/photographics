package de.photographics.core.export

import de.photographics.core.tr

/** Exportformate für das zusammengefügte Bild. */
enum class ExportFormat(val mime: String, val ext: String, val label: String) {
    JPEG("image/jpeg", "jpg", "JPEG"), PNG("image/png", "png", "PNG"), WEBP("image/webp", "webp", "WebP");
    /** Hat einen Qualitätsregler (verlustbehaftet). */
    val lossy get() = this != PNG
    /** Kennt Transparenz (JPEG wird auf Weiß reduziert). */
    val alpha get() = this != JPEG
}

/**
 * Exportvorgabe (wie Photoshops „Exportieren als“ mit gespeicherten Einstellungen): Format, Qualität,
 * Größe (lange Kante in Pixel oder Prozent), sRGB und ein Zusatz für den Dateinamen.
 */
data class ExportPreset(
    val name: String,
    val format: ExportFormat,
    val quality: Int,
    /** Lange Kante in Pixel; 0 = [percent] verwenden. Kleinere Bilder werden nicht vergrößert. */
    val longEdge: Int,
    val percent: Int,
    val srgb: Boolean,
    val suffix: String,
    val builtIn: Boolean = false,
) {
    /** Zielgröße für ein Bild [w] × [h]. */
    fun size(w: Int, h: Int): Pair<Int, Int> {
        val k = if (longEdge > 0) minOf(1.0, longEdge.toDouble() / maxOf(w, h)) else percent / 100.0
        return maxOf(1, kotlin.math.round(w * k).toInt()) to maxOf(1, kotlin.math.round(h * k).toInt())
    }

    fun sameSettings(o: ExportPreset) = format == o.format && quality == o.quality && longEdge == o.longEdge &&
        (longEdge > 0 || percent == o.percent) && srgb == o.srgb && suffix == o.suffix

    fun encode() = listOf(name.replace('\t', ' ').replace('\n', ' '), format.name, quality, longEdge, percent, srgb, suffix.replace('\t', ' ')).joinToString("\t")

    companion object {
        fun decode(line: String): ExportPreset? {
            val p = line.split('\t')
            if (p.size < 7) return null
            return runCatching {
                ExportPreset(p[0], ExportFormat.valueOf(p[1]), p[2].toInt().coerceIn(1, 100), p[3].toInt().coerceAtLeast(0),
                    p[4].toInt().coerceIn(1, 100), p[5].toBoolean(), p[6])
            }.getOrNull()
        }

        /** Mitgelieferte Vorgaben (Namen werden beim Anzeigen übersetzt). */
        val builtIns get() = listOf(
            ExportPreset(tr("Web (2048 px, JPEG)"), ExportFormat.JPEG, 85, 2048, 100, srgb = true, suffix = "_web", builtIn = true),
            ExportPreset(tr("Soziale Medien (1080 px)"), ExportFormat.JPEG, 90, 1080, 100, srgb = true, suffix = "_1080", builtIn = true),
            ExportPreset(tr("Volle Größe, beste Qualität"), ExportFormat.JPEG, 100, 0, 100, srgb = false, suffix = "", builtIn = true),
            ExportPreset(tr("PNG mit Transparenz"), ExportFormat.PNG, 100, 0, 100, srgb = false, suffix = "", builtIn = true),
            ExportPreset(tr("WebP für Websites"), ExportFormat.WEBP, 80, 2560, 100, srgb = true, suffix = "", builtIn = true),
        )
    }
}

/** Dateiname für den Export: Name ohne Endung + Zusatz + Endung des Formats. */
fun ExportPreset.fileName(docName: String): String =
    docName.substringBeforeLast('.').ifBlank { tr("Unbenannt") } + suffix + "." + format.ext
