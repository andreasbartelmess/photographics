package de.photographics.core.text

/**
 * Silbentrennung nach Liang (TeX-Muster aus hyph-utf8, siehe resources/hyph/LICENSES.txt):
 * Deutsch (Rechtschreibung 1996/2006) und Englisch (US). Muster werden beim ersten Gebrauch geladen.
 */
class Hyphenator private constructor(private val patterns: Map<String, ByteArray>, private val exceptions: Map<String, IntArray>) {

    /**
     * Trennstellen in [word] (Index k = Trennung vor word[k]); [pre]/[post] = mindestens so viele Zeichen vor/nach
     * dem Trennstrich. Satzzeichen am Wortende zählen nicht mit.
     */
    fun points(word: String, pre: Int = 2, post: Int = 2): IntArray {
        var end = word.length
        while (end > 0 && !word[end - 1].isLetter()) end--
        var start = 0
        while (start < end && !word[start].isLetter()) start++
        val core = word.substring(start, end).lowercase()
        if (core.length < pre + post || core.any { !it.isLetter() }) return IntArray(0)
        exceptions[core]?.let { ex -> return ex.filter { it >= pre && it <= core.length - post }.map { it + start }.toIntArray() }
        val w = ".$core."
        val v = ByteArray(w.length + 1)
        for (i in w.indices) {
            val maxJ = minOf(w.length, i + MAX_PATTERN)
            for (j in i + 1..maxJ) {
                val p = patterns[w.substring(i, j)] ?: continue
                for (k in p.indices) if (p[k] > v[i + k]) v[i + k] = p[k]
            }
        }
        val out = ArrayList<Int>()
        for (k in pre..core.length - post) if (v[k + 1].toInt() % 2 == 1) out += k + start
        return out.toIntArray()
    }

    companion object {
        private const val MAX_PATTERN = 16
        private val cache = HashMap<String, Hyphenator?>()

        /** Trenner für eine Sprache (Kürzel wie „de“, „de-DE“, „en“, „en-US“) oder null, wenn keine Muster vorliegen. */
        @Synchronized fun forLanguage(language: String): Hyphenator? {
            val key = when (language.lowercase().take(2)) { "de" -> "de-1996"; "en" -> "en-us"; else -> return null }
            return cache.getOrPut(key) { load(key) }
        }

        private fun load(key: String): Hyphenator? {
            val text = Hyphenator::class.java.getResourceAsStream("/hyph/hyph-$key.pat.txt")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return null
            val pats = HashMap<String, ByteArray>(64 * 1024)
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                if (l.isEmpty() || l.startsWith("%")) continue
                val letters = StringBuilder(); val pts = ArrayList<Byte>(); var pending: Byte = 0
                for (ch in l) {
                    if (ch.isDigit()) pending = (ch - '0').toByte()
                    else { pts += pending; pending = 0; letters.append(ch) }
                }
                pts += pending
                pats[letters.toString()] = pts.toByteArray()
            }
            val ex = HashMap<String, IntArray>()
            Hyphenator::class.java.getResourceAsStream("/hyph/hyph-$key.hyp.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }?.lineSequence()?.forEach { raw ->
                val l = raw.trim()
                if (l.isEmpty() || l.startsWith("%")) return@forEach
                val pos = ArrayList<Int>(); val sb = StringBuilder()
                for (ch in l) if (ch == '-') pos += sb.length else sb.append(ch)
                ex[sb.toString().lowercase()] = pos.toIntArray()
            }
            return Hyphenator(pats, ex)
        }
    }
}
