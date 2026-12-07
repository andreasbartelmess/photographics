package de.photographics.core.history

import de.photographics.core.doc.Document
import de.photographics.core.image.IntRect
import de.photographics.core.image.SlabTileMemory
import de.photographics.core.image.Tile
import de.photographics.core.image.TileMemory
import de.photographics.core.image.TileGrid

interface HistoryEntry {
    val label: String
    /** Ungefährer Speicherbedarf im Arbeitsspeicher, für das Begrenzen des Verlaufs. */
    val byteSize: Long get() = 0
    fun undo(doc: Document)
    fun redo(doc: Document)
    /** Lagert die Daten auf das Arbeitsvolume aus; true, wenn danach Speicher frei ist. */
    fun spill(disk: ScratchDisk): Boolean = false
    /** Aufräumen, wenn der Schritt endgültig aus dem Verlauf fällt (ausgelagerte Dateien löschen). */
    fun dispose() {}
}

/**
 * Verlauf mit Begrenzung auf Anzahl und Speicher. Das Speicherbudget richtet sich standardmäßig
 * nach dem Kachelspeicher (ein Viertel davon); ist der Speicher knapp, wird früher ausgelagert.
 */
class History(
    private val maxEntries: Int = 60,
    /** Feste Obergrenze in Bytes; ≤ 0 = ein Viertel des Kachelspeichers. */
    var maxBytes: Long = 0,
) {
    private val memory get() = TileMemory.current
    private val budgetBytes get() = if (maxBytes > 0) maxBytes else memory.limitBytes / 4

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()

    /** Optionales Arbeitsvolume; ohne fallen alte Schritte bei Speichermangel weg. */
    var scratch: ScratchDisk? = null

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val undoLabel get() = undoStack.lastOrNull()?.label
    val redoLabel get() = redoStack.lastOrNull()?.label
    /** Schritte, die wiederhergestellt werden können, in zeitlicher Reihenfolge (nächster zuerst). */
    val redoLabels: List<String> get() = redoStack.asReversed().map { it.label }
    val entries: List<String> get() = undoStack.map { it.label }
    /** Alle Rückgängig-Schritte, älteste zuerst. */
    val undoEntries: List<HistoryEntry> get() = undoStack.toList()
    /** Oberster Rückgängig-Schritt (für Tests und Speicheranzeigen). */
    val lastEntry: HistoryEntry? get() = undoStack.lastOrNull()

    // ------------------------------------------------ Gespeicherter Stand
    /** Oberster Schritt beim letzten Speichern (null = Anfangszustand). */
    private var savedTop: HistoryEntry? = null
    /** false, wenn der gespeicherte Stand nicht mehr erreichbar ist (Anfang verworfen, Verlauf geleert). */
    private var savedReachable = true

    /** Dokument entspricht dem zuletzt gespeicherten (bzw. geöffneten) Stand. */
    val atSavedState: Boolean get() = savedReachable && undoStack.lastOrNull() === savedTop

    /** Aktuellen Stand als gespeichert merken (nach Speichern, Öffnen, neuem Dokument). */
    fun markSaved() { savedTop = undoStack.lastOrNull(); savedReachable = true }

    /** Aktuellen Stand als ungespeichert kennzeichnen (z. B. wiederhergestellte Sicherung). */
    fun markUnsaved() { savedReachable = false }

    /** Zählt jede Änderung des Verlaufs (Schritt, Rückgängig, Wiederholen, Leeren) – für automatisches Sichern. */
    var changeCount = 0L
        private set

    /** Ältesten Schritt verwerfen; war der Anfangszustand der gespeicherte Stand, ist er damit unerreichbar. */
    private fun dropOldest(): HistoryEntry? = undoStack.removeFirstOrNull()?.also { if (savedTop == null) savedReachable = false }

    fun push(e: HistoryEntry) {
        changeCount++
        undoStack.addLast(e)
        redoStack.forEach { it.dispose() }
        redoStack.clear()
        while (undoStack.size > maxEntries) dropOldest()?.dispose()
        enforceBudget()
    }

    /**
     * Hält den Verlauf im Speicherbudget: zuerst die ältesten Schritte auslagern, erst wenn das
     * nicht geht (kein Arbeitsvolume, voll), die ältesten Schritte verwerfen.
     */
    fun enforceBudget() {
        var total = bytes
        // Bei hoher Speicherauslastung (große Dokumente) nur noch wenig Verlauf im Arbeitsspeicher
        val budget = if (scratch != null && memory.pressure > 0.6) minOf(budgetBytes, memory.limitBytes / 16) else budgetBytes
        if (total <= budget) return
        scratch?.let { disk ->
            // Älteste zuerst; der jüngste Schritt nur, wenn er allein das Budget sprengt
            val candidates = undoStack.toList() + redoStack.toList()
            for (c in candidates) {
                if (total <= budget) break
                val b = c.byteSize
                if (b == 0L || !disk.hasRoom(b)) continue
                try { if (c.spill(disk)) total -= b - c.byteSize } catch (_: java.io.IOException) { break }
            }
        }
        // Verwerfen nur im Notfall (ohne Arbeitsvolume oder bei wirklich knappem Speicher);
        // sonst bleiben nicht auslagerbare Schritte lieber im Speicher, als Verlauf zu verlieren.
        // Nur von vorn verwerfen (der Verlauf muss lückenlos bleiben).
        val dropAbove = if (scratch == null || total > budget && realPressure() > 0.85) budget else Long.MAX_VALUE
        while (total > dropAbove && undoStack.size > 1) {
            val e = dropOldest()!!; total -= e.byteSize; e.dispose()
            // Ein verworfener, ausgelagerter Schritt gibt Platz im Arbeitsvolume frei: damit die
            // Schritte im Speicher auslagern, statt weiter (womöglich den ganzen) Verlauf zu verwerfen
            val disk = scratch ?: continue
            for (c in undoStack.toList() + redoStack.toList()) {
                if (total <= dropAbove) break
                val b = c.byteSize
                if (b == 0L || !disk.hasRoom(b)) continue
                try { if (c.spill(disk)) total -= b - c.byteSize } catch (_: java.io.IOException) { break }
            }
        }
    }

    /** Auslastung ohne bereits unerreichbare Kacheln (die erst die Speicherbereinigung freigibt). */
    private fun realPressure(): Double {
        if (memory.pressure <= 0.85) return memory.pressure
        (memory as? SlabTileMemory)?.reclaim()
        if (memory.pressure > 0.85) { System.gc(); (memory as? SlabTileMemory)?.reclaim() }
        return memory.pressure
    }

    /**
     * Sorgt vor einer großen Aktion für [bytes] freien Arbeitsspeicher, indem Verlaufsschritte
     * (auch der jüngste) ausgelagert bzw. ohne Arbeitsvolume die ältesten verworfen werden.
     * [mayDrop] = false: nur auslagern, nichts verwerfen (während Rückgängig/Wiederholen).
     */
    /** [keep]: dieser Schritt wird gleich angewendet – nicht auslagern (würde sofort zurückgelesen). */
    fun makeRoom(bytes: Long, mayDrop: Boolean = true, keep: HistoryEntry? = null) {
        fun free(): Long { (memory as? SlabTileMemory)?.reclaim(); return memory.freeBytes }
        val reserve = bytes + memory.limitBytes / 10
        if (free() >= reserve) return
        System.gc()
        if (free() >= reserve) return
        scratch?.let { disk ->
            for (c in undoStack.toList() + redoStack.toList()) {
                if (c === keep || c.byteSize == 0L || !disk.hasRoom(c.byteSize)) continue
                try { c.spill(disk) } catch (_: java.io.IOException) { break }
            }
            System.gc()
            if (free() >= reserve) return
        }
        while (mayDrop && undoStack.isNotEmpty() && free() < reserve) {
            redoStack.forEach { it.dispose() }; redoStack.clear()
            dropOldest()?.dispose(); System.gc()
        }
    }

    fun undo(doc: Document): HistoryEntry? {
        val e = undoStack.lastOrNull() ?: return null
        // Rückgängig kann so viele Kacheln brauchen, wie der Schritt belegt: vorher Platz schaffen
        makeRoom(e.byteSize, mayDrop = false, keep = e)
        undoStack.removeLastOrNull()
        changeCount++
        e.undo(doc); redoStack.addLast(e)
        enforceBudget()
        return e
    }

    fun redo(doc: Document): HistoryEntry? {
        val e = redoStack.lastOrNull() ?: return null
        makeRoom(e.byteSize, mayDrop = false, keep = e)
        redoStack.removeLastOrNull()
        changeCount++
        e.redo(doc); undoStack.addLast(e)
        enforceBudget()
        return e
    }

    fun clear() {
        undoStack.forEach { it.dispose() }; redoStack.forEach { it.dispose() }
        undoStack.clear(); redoStack.clear()
        savedTop = null; savedReachable = false
        changeCount++
    }

    /** Ungefährer Speicherbedarf aller Schritte. */
    val bytes: Long get() = undoStack.sumOf { it.byteSize } + redoStack.sumOf { it.byteSize }

    /** Alle Schritte auf das Arbeitsvolume auslagern (z. B. wenn die App in den Hintergrund geht). */
    fun spillAll(): Long {
        val disk = scratch ?: return 0
        val before = bytes
        for (c in undoStack.toList() + redoStack.toList()) {
            if (c.byteSize == 0L || !disk.hasRoom(c.byteSize)) continue
            try { c.spill(disk) } catch (_: java.io.IOException) { break }
        }
        return before - bytes
    }

    /** Bei Speichermangel: Wiederholen-Schritte und die ältere Hälfte des Verlaufs verwerfen. */
    fun trim(): Boolean {
        val before = bytes
        if (before == 0L) return false
        scratch?.let { disk ->
            for (c in undoStack.toList() + redoStack.toList()) if (c.byteSize > 0 && disk.hasRoom(c.byteSize))
                try { c.spill(disk) } catch (_: java.io.IOException) { break }
            if (bytes < before) return true
        }
        redoStack.forEach { it.dispose() }; redoStack.clear()
        repeat(undoStack.size / 2 + 1) { dropOldest()?.dispose() }
        return true
    }
}

/**
 * Sammelt vor einer Pixeländerung die Originalkacheln eines Rasters (Copy-on-Write) und
 * erzeugt daraus einen [TilePatch]. Liefert außerdem den Originalzustand für Werkzeuge,
 * die immer vom Zustand vor dem Strich ausgehen (Deckkraftbegrenzung, Kopierstempel).
 */
class TileTransaction(val grid: TileGrid) {
    private val originals = HashMap<Int, Tile?>()

    /**
     * Gekoppelte Transaktion (16 Bit: das Raster der unteren Bits): wird mit gesichert, zurückgerollt
     * und als Teil desselben Verlaufsschritts übernommen.
     */
    var linked: TileTransaction? = null

    /** Sichert alle Kacheln im Rechteck, bevor sie verändert werden. */
    fun touch(rect: IntRect) {
        grid.forTilesIn(rect) { tx, ty ->
            val key = ty * grid.tilesX + tx
            if (!originals.containsKey(key)) originals[key] = grid.tile(tx, ty)?.copy()
        }
    }

    /** Originalkachel (vor der Transaktion); null = leer. Nur für bereits gesicherte Kacheln gültig. */
    fun originalTile(tx: Int, ty: Int): Tile? {
        val key = ty * grid.tilesX + tx
        return if (originals.containsKey(key)) originals[key] else grid.tile(tx, ty)
    }

    /** Wert vor Beginn der Transaktion. */
    fun original(x: Int, y: Int): Int {
        if (!grid.extent.contains(x, y)) return grid.defaultValue
        val key = grid.tileYOf(y) * grid.tilesX + grid.tileXOf(x)
        if (!originals.containsKey(key)) return grid[x, y]
        val t = originals[key] ?: return grid.defaultValue
        return t[((y and TileGrid.MASK) shl TileGrid.SHIFT) or (x and TileGrid.MASK)]
    }

    /** Liest ein Rechteck im Originalzustand (kachelweise, schnell). */
    fun readOriginal(rect: IntRect, out: IntArray) {
        val w = rect.width
        val inside = rect.intersect(grid.extent)
        if (inside != rect) out.fill(grid.defaultValue, 0, rect.width * rect.height)
        if (inside.isEmpty) return
        grid.forTilesIn(inside) { tx, ty ->
            val tr = grid.tileRect(tx, ty).intersect(inside)
            val t = originalTile(tx, ty)
            for (y in tr.top until tr.bottom) {
                val o = (y - rect.top) * w + (tr.left - rect.left)
                if (t == null) out.fill(grid.defaultValue, o, o + tr.width)
                else t.read(((y and TileGrid.MASK) shl TileGrid.SHIFT) or (tr.left and TileGrid.MASK), out, o, tr.width)
            }
        }
    }

    val isEmpty get() = originals.isEmpty()

    /** Schließt die Transaktion ab. Der Patch hält nur die Originalkacheln (keine zweite Kopie). */
    fun commit(label: String): TilePatch? {
        val extra = linked?.commit(label)
        if (originals.isEmpty()) return extra
        val patch = TilePatch(label, grid, HashMap(originals), extra)
        originals.clear()
        return patch
    }

    /**
     * Vergleichen (Vorher/Nachher): tauscht die gesicherten Originalkacheln mit den aktuellen. Zweimal
     * aufgerufen ist alles wie zuvor; vor [commit] oder [rollback] muss der Tausch zurückgenommen sein.
     */
    fun swapOriginals() {
        linked?.swapOriginals()
        for (key in originals.keys.toList()) {
            val tx = key % grid.tilesX; val ty = key / grid.tilesX
            val cur = grid.tile(tx, ty)
            grid.setTile(tx, ty, originals[key])
            originals[key] = cur
        }
    }

    fun rollback() {
        linked?.rollback()
        for ((key, t) in originals) grid.setTile(key % grid.tilesX, key / grid.tilesX, t)
        originals.clear()
    }
}

/**
 * Pixeländerung im Verlauf. Hält genau eine Fassung der betroffenen Kacheln: Rückgängig und
 * Wiederholen tauschen gespeicherte und aktuelle Kacheln aus (halber Speicherbedarf, keine Kopien).
 */
class TilePatch(
    override val label: String,
    private val grid: TileGrid,
    private var stash: HashMap<Int, Tile?>,
    /** Mitgetauschte Änderung eines gekoppelten Rasters (16 Bit: untere Bits). */
    private val extra: TilePatch? = null,
) : HistoryEntry {
    private val keys = stash.keys.toIntArray()
    private var file: java.io.File? = null
    private var disk: ScratchDisk? = null

    override val byteSize: Long
        get() = stash.values.count { it != null }.toLong() * Tile.BYTES + (extra?.byteSize ?: 0L)

    /** Betroffener Bereich in Dokumentkoordinaten (zum Neuzeichnen). */
    val bounds: IntRect
        get() = keys.fold(IntRect.EMPTY) { acc, k -> acc.union(grid.tileRect(k % grid.tilesX, k / grid.tilesX)) }

    override fun undo(doc: Document) = swap()
    override fun redo(doc: Document) = swap()

    override fun spill(disk: ScratchDisk): Boolean {
        val e = extra?.spill(disk) == true
        if (file != null) return e
        file = disk.writeTiles(stash); this.disk = disk
        stash = HashMap()
        return true
    }

    override fun dispose() { extra?.dispose(); file?.delete(); file = null }

    private fun swap() {
        extra?.swap()
        file?.let { f -> stash = disk!!.readTiles(f); f.delete(); file = null }
        for (key in stash.keys.toList()) {
            val tx = key % grid.tilesX; val ty = key / grid.tilesX
            val current = grid.tile(tx, ty)
            grid.setTile(tx, ty, stash[key])
            stash[key] = current
        }
    }
}

/** Beliebige Änderung, beschrieben durch zwei Funktionen (Ebenen hinzufügen, Eigenschaften ...). */
class LambdaEntry(
    override val label: String,
    private val onUndo: (Document) -> Unit,
    private val onRedo: (Document) -> Unit,
    override val byteSize: Long = 0,
) : HistoryEntry {
    override fun undo(doc: Document) = onUndo(doc)
    override fun redo(doc: Document) = onRedo(doc)
}

/** Mehrere Einträge als ein Schritt. */
class CompoundEntry(override val label: String, private val parts: List<HistoryEntry>) : HistoryEntry {
    override val byteSize: Long get() = parts.sumOf { it.byteSize }
    override fun spill(disk: ScratchDisk) = parts.map { it.spill(disk) }.any { it }
    override fun dispose() = parts.forEach { it.dispose() }
    override fun undo(doc: Document) { for (p in parts.asReversed()) p.undo(doc) }
    override fun redo(doc: Document) { for (p in parts) p.redo(doc) }
}

/**
 * Änderung des ganzen Dokuments (Bildgröße, Drehen, Freistellen, …). Hält nur den jeweils
 * inaktiven Zustand (vor der Änderung bzw. nach dem Rückgängigmachen) – Raster, die mit dem
 * aktuellen Dokument geteilt sind, werden weder gezählt noch ausgelagert. Gezählt und auslagerbar
 * sind Pixel, Masken, die unteren 8 Bit von 16-Bit-Ebenen, Filtermasken und Alphakanäle.
 * Rückgängig/Wiederholen tauschen.
 */
class DocumentChangeEntry(
    override val label: String,
    before: Document.Snapshot,
    after: Document.Snapshot,
) : HistoryEntry {
    private var stash: Document.Snapshot = exclusive(before, after)
    /** Raster in [stash], die das aktuelle Dokument mitbenutzt (Alphakanäle, Filtermasken). */
    private var shared: Set<TileGrid> = sharedWith(stash, after)
    /** Ausgelagerte Raster: Schlüssel (siehe [grids]) → Datei. */
    private val spilled = HashMap<String, java.io.File>()
    private var disk: ScratchDisk? = null

    /** Eigene Raster mit Schlüssel: p/m/l/f + Ebenen-ID (Pixel, Maske, untere Bits, Filtermaske), c + Kanalindex. */
    private fun grids(): List<Pair<String, TileGrid>> = buildList {
        for ((id, d) in stash.layers) {
            d.pixels?.let { add("p$id" to it) }
            d.mask?.let { add("m$id" to it) }
            d.low?.let { add("l$id" to it) }
            d.smartFilters?.mask?.grid?.let { add("f$id" to it) }
        }
        stash.channels.forEachIndexed { i, c -> add("c$i" to c.grid) }
    }.filter { (k, g) -> k !in spilled && g !in shared }

    override val byteSize: Long get() = grids().sumOf { it.second.byteSize }

    override fun spill(disk: ScratchDisk): Boolean {
        val grids = grids().filter { it.second.byteSize > 0 }
        if (grids.isEmpty()) return false
        this.disk = disk
        val written = grids.associate { (k, g) -> k to disk.writeGrid(g) }
        spilled.putAll(written)
        // Ausgelagerte Raster durch leere Platzhalter ersetzen (Ebenendaten: null)
        stash = mapGrids { k, g -> if (k in written) TileGrid(g.width, g.height, g.defaultValue, g.memory) else g }
        return true
    }

    /**
     * [stash] mit durch [f] ersetzten Rastern. Ausgelagerte Pixel und Masken werden null (Wiederherstellen
     * lädt sie über den Schlüssel); untere Bits, Filtermasken und Kanäle bekommen den Platzhalter von [f],
     * weil null dort „keine“ bedeuten würde.
     */
    private fun mapGrids(f: (String, TileGrid) -> TileGrid): Document.Snapshot {
        fun nullable(k: String, g: TileGrid?): TileGrid? = g?.let { if (k in spilled) null else f(k, it) }
        return Document.Snapshot(stash.width, stash.height, stash.layers.mapValues { (id, d) ->
            Document.LayerData(
                nullable("p$id", d.pixels), nullable("m$id", d.mask), d.transform, d.text, d.warp, d.low?.let { f("l$id", it) },
                d.smartFilters?.let { sf -> sf.mask?.let { m -> sf.copy(mask = de.photographics.core.doc.LayerMask(f("f$id", m.grid), m.enabled, m.linked)) } ?: sf },
                d.vectorMask, d.fill,
            )
        }, stash.selection, stash.guides, stash.paths, stash.workPath,
            stash.channels.mapIndexed { i, c -> c.copy(grid = f("c$i", c.grid)) }, stash.colorSamplers)
    }

    private fun swap(doc: Document) {
        if (spilled.isNotEmpty()) {
            val d0 = disk!!
            // Ebenendaten der ausgelagerten Pixel/Masken/Bits sind null → aus den Schlüsseln wiederherstellen
            stash = Document.Snapshot(stash.width, stash.height, stash.layers.mapValues { (id, d) ->
                fun load(k: String, g: TileGrid?) = spilled[k]?.let(d0::readGrid) ?: g
                Document.LayerData(load("p$id", d.pixels), load("m$id", d.mask), d.transform, d.text, d.warp, load("l$id", d.low),
                    d.smartFilters?.let { sf -> sf.mask?.let { m -> sf.copy(mask = de.photographics.core.doc.LayerMask(load("f$id", m.grid)!!, m.enabled, m.linked)) } ?: sf },
                    d.vectorMask, d.fill)
            }, stash.selection, stash.guides, stash.paths, stash.workPath,
                stash.channels.mapIndexed { i, c -> spilled["c$i"]?.let { c.copy(grid = d0.readGrid(it)) } ?: c }, stash.colorSamplers)
            dispose()
        }
        val current = doc.snapshot()
        doc.restore(stash)
        val now = doc.snapshot()
        stash = exclusive(current, now)
        shared = sharedWith(stash, now)
    }

    override fun undo(doc: Document) = swap(doc)
    override fun redo(doc: Document) = swap(doc)
    override fun dispose() { spilled.values.forEach { it.delete() }; spilled.clear() }

    private companion object {
        fun identitySet(): MutableSet<TileGrid> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

        fun allGrids(s: Document.Snapshot): Set<TileGrid> = identitySet().also { set ->
            for (d in s.layers.values) {
                d.pixels?.let(set::add); d.mask?.let(set::add); d.low?.let(set::add)
                d.smartFilters?.mask?.grid?.let(set::add)
            }
            for (c in s.channels) set += c.grid
        }

        /**
         * [s] ohne Pixel/Masken, die (als dasselbe Objekt) auch in [other] vorkommen (null = unverändert).
         * Untere Bits, Filtermasken und Kanäle bleiben stehen – geteilte zählen über [sharedWith] nicht.
         */
        fun exclusive(s: Document.Snapshot, other: Document.Snapshot): Document.Snapshot {
            val live = allGrids(other)
            return Document.Snapshot(s.width, s.height, s.layers.mapValues { (_, d) ->
                Document.LayerData(d.pixels?.takeIf { it !in live }, d.mask?.takeIf { it !in live }, d.transform, d.text, d.warp,
                    d.low, d.smartFilters, d.vectorMask, d.fill)
            }, s.selection, s.guides, s.paths, s.workPath, s.channels, s.colorSamplers)
        }

        /** Raster aus [s], die auch [other] benutzt (bleiben im Speicher, zählen nicht). */
        fun sharedWith(s: Document.Snapshot, other: Document.Snapshot): Set<TileGrid> {
            val live = allGrids(other)
            return identitySet().also { out -> for (g in allGrids(s)) if (g in live) out += g }
        }
    }
}

/**
 * Ebenen-Operation (Löschen, Zusammenfügen, Reduzieren, Ersetzen). Ebenen aus [involved], die gerade
 * nicht im Dokument hängen, werden nur vom Verlauf gehalten – ihre Pixel und Masken lassen sich
 * auslagern und werden vor dem Rückgängigmachen/Wiederholen zurückgeladen.
 */
class LayerOperationEntry(
    override val label: String,
    private val onUndo: (Document) -> Unit,
    private val onRedo: (Document) -> Unit,
    private val involved: List<de.photographics.core.doc.Layer>,
    private val isAttached: (de.photographics.core.doc.Layer) -> Boolean,
) : HistoryEntry {
    private class Stashed(val pixels: java.io.File?, val low: java.io.File?)
    private val stashed = java.util.IdentityHashMap<de.photographics.core.doc.PixelLayer, Stashed>()
    private val stashedMasks = java.util.IdentityHashMap<de.photographics.core.doc.Layer, java.io.File>()
    private var disk: ScratchDisk? = null

    private fun detached(): List<de.photographics.core.doc.Layer> {
        val out = ArrayList<de.photographics.core.doc.Layer>()
        fun walk(l: de.photographics.core.doc.Layer) {
            out += l
            if (l is de.photographics.core.doc.GroupLayer) l.children.forEach(::walk)
        }
        for (l in involved) if (!isAttached(l)) walk(l)
        return out
    }

    override val byteSize: Long get() = detached().sumOf { l ->
        val px = when (l) {
            is de.photographics.core.doc.PixelLayer -> if (stashed.containsKey(l)) 0L else l.pixels.byteSize + (l.low?.byteSize ?: 0L)
            is de.photographics.core.doc.SmartLayer -> l.source.byteSize + l.raster.byteSize
            is de.photographics.core.doc.RasterLayer -> l.raster.byteSize
            else -> 0L
        }
        px + (if (stashedMasks.containsKey(l)) 0L else l.mask?.grid?.byteSize ?: 0L)
    }

    override fun spill(disk: ScratchDisk): Boolean {
        var any = false
        this.disk = disk
        // Masken/Raster, die eine eingehängte Ebene mitbenutzt (z. B. nach dem Rastern), nicht anfassen
        val sharedMasks = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        val sharedGrids = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        for (l in involved) if (isAttached(l)) {
            fun walk(x: de.photographics.core.doc.Layer) {
                x.mask?.let { sharedMasks += it }
                if (x is de.photographics.core.doc.RasterLayer) sharedGrids += x.raster
                if (x is de.photographics.core.doc.PixelLayer) x.low?.let { sharedGrids += it }
                if (x is de.photographics.core.doc.GroupLayer) x.children.forEach(::walk)
            }
            walk(l)
        }
        for (l in detached()) {
            if (l is de.photographics.core.doc.PixelLayer && !stashed.containsKey(l) && l.pixels.byteSize > 0 && l.pixels !in sharedGrids) {
                val g = l.pixels
                val lo = l.low?.takeIf { it.byteSize > 0 && it !in sharedGrids }
                stashed[l] = Stashed(disk.writeGrid(g), lo?.let(disk::writeGrid))
                l.pixels = TileGrid(g.width, g.height, g.defaultValue, g.memory) // leerer Platzhalter
                if (lo != null) l.low = TileGrid(lo.width, lo.height, lo.defaultValue, lo.memory)
                any = true
            }
            val m = l.mask
            if (m != null && m !in sharedMasks && !stashedMasks.containsKey(l) && m.grid.byteSize > 0) {
                val g = m.grid
                stashedMasks[l] = disk.writeGrid(g)
                m.grid = TileGrid(g.width, g.height, g.defaultValue, g.memory)
                any = true
            }
        }
        return any
    }

    private fun reload() {
        val d = disk ?: return
        for ((l, s) in stashed) {
            s.pixels?.let { l.pixels = d.readGrid(it); it.delete() }
            s.low?.let { l.low = d.readGrid(it); it.delete() }
        }
        for ((l, f) in stashedMasks) { l.mask?.grid = d.readGrid(f); f.delete() }
        stashed.clear(); stashedMasks.clear()
    }

    override fun undo(doc: Document) { reload(); onUndo(doc) }
    override fun redo(doc: Document) { reload(); onRedo(doc) }
    override fun dispose() {
        stashed.values.forEach { it.pixels?.delete(); it.low?.delete() }; stashedMasks.values.forEach { it.delete() }
        stashed.clear(); stashedMasks.clear()
    }
}
