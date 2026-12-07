package de.photographics.core.history

import de.photographics.core.image.TileGrid

/** Schnappschuss: zusammengefügtes Bild eines Zustands (für Vorher/Nachher und „als Dokument öffnen“); [auto] = „Geöffnet“, darf bei Speichermangel weichen. */
class DocSnapshot(val name: String, val image: TileGrid, val width: Int, val height: Int, val auto: Boolean = false) {
    val createdAt: Long = System.currentTimeMillis()
}
