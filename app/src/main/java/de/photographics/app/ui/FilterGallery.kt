package de.photographics.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.conflate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.yield
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.photographics.app.EditorViewModel
import de.photographics.core.filters.Gallery
import de.photographics.core.filters.GalleryCategory
import de.photographics.core.filters.GalleryChain
import de.photographics.core.filters.GalleryContext
import de.photographics.core.filters.GalleryEffect
import de.photographics.core.filters.GallerySpec
import de.photographics.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Zuletzt angewendeter Stapel und zuletzt benutzte Werte je Effekt (wie Photoshop sie behält). */
private var lastStack: List<GalleryEffect>? = null
private val remembered = HashMap<String, FloatArray>()

private fun toBitmap(px: IntArray, w: Int, h: Int): ImageBitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()

/**
 * Filtergalerie wie in Photoshop: Vorschau, Effekte nach Gruppen mit Miniaturen aus dem eigenen
 * Bild, Regler des gewählten Effekts und der Effektstapel. Auf dem Tablet quer dreispaltig.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterGalleryDialog(vm: EditorViewModel, fg: Int, bg: Int, initial: List<GalleryEffect>? = null, onDismiss: () -> Unit) {
    // [initial] = vorhandenen Galerie-Smartfilter nachregeln
    val close = { vm.galleryClosed(); onDismiss() }
    val effects = remember { mutableStateListOf<GalleryEffect>().apply { addAll(initial?.takeIf { it.isNotEmpty() } ?: lastStack ?: listOf(GalleryEffect(Gallery.specs.first(), Gallery.specs.first().defaults()))) } }
    var selected by remember { mutableIntStateOf(0) }
    // Freier Zoom: null = ganzes Bild eingepasst, sonst Maßstab (1 = 100 %) um [center] (Dokumentpixel)
    var zoom by remember { mutableStateOf<Float?>(null) }
    var center by remember { mutableStateOf(Offset.Zero) }
    // Ausschnitt in voller Auflösung für den aktuellen Zoom (mit dem Maßstab, für den er geholt wurde)
    var detail by remember { mutableStateOf<EditorViewModel.GallerySource?>(null) }
    // Bereich des Dokuments, den [preview] zeigt – damit lässt sich die Vorschau beim Zoomen/Verschieben sofort mitbewegen
    var previewRect by remember { mutableStateOf(Rect.Zero) }
    val docW = vm.state.value.docWidth.coerceAtLeast(1); val docH = vm.state.value.docHeight.coerceAtLeast(1)
    var sources by remember { mutableStateOf<Pair<EditorViewModel.GallerySource, EditorViewModel.GallerySource>?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(true) }
    val thumbs = remember { mutableStateMapOf<String, ImageBitmap>() }
    var category by remember { mutableStateOf(effects.getOrNull(0)?.spec?.category ?: GalleryCategory.ARTISTIC) }

    // Pixelgröße der Vorschaufläche; die Quellen werden genau dafür erzeugt (scharf statt hochskaliert)
    var boxPx by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(boxPx) {
        if (boxPx.width <= 0 || boxPx.height <= 0) return@LaunchedEffect
        delay(if (sources == null) 0 else 150)   // Drehen/Größenänderung: kurz abwarten
        sources = (vm.gallerySources(boxPx.width, boxPx.height) ?: run { close(); return@LaunchedEffect }).also { (_, d) ->
            if (center == Offset.Zero) center = Offset(d.ox + d.w / 2f, d.oy + d.h / 2f)   // Ansichtsmitte des Editors
        }
    }
    // Gezoomt: sichtbaren Ausschnitt in voller Auflösung holen (kurz nach dem Ende einer Geste)
    LaunchedEffect(zoom, center, boxPx) {
        val z = zoom ?: run { detail = null; return@LaunchedEffect }
        if (boxPx.width <= 0 || boxPx.height <= 0) return@LaunchedEffect
        delay(140)
        detail = vm.galleryDetail(center.x.roundToInt(), center.y.roundToInt(), kotlin.math.ceil(boxPx.width / z).toInt(), kotlin.math.ceil(boxPx.height / z).toInt())
    }
    // Miniaturen aller Effekte aus einem verkleinerten Ausschnitt des eigenen Bildes
    LaunchedEffect(sources) {
        val f = sources?.first ?: return@LaunchedEffect
        if (thumbs.isNotEmpty()) return@LaunchedEffect
        // Ausschnitt im Seitenverhältnis der Kachel, gefiltert verkleinert (kein Treppeneffekt)
        val tw = 280; val th = 190
        val k = minOf(f.w.toFloat() / tw, f.h.toFloat() / th).coerceAtLeast(1f)
        val cw = minOf(f.w, (tw * k).roundToInt()); val ch = minOf(f.h, (th * k).roundToInt())
        val sw = maxOf(1, (cw / k).roundToInt()); val sh = maxOf(1, (ch / k).roundToInt())
        val small = withContext(Dispatchers.Default) {
            val src = Bitmap.createBitmap(f.px, f.w, f.h, Bitmap.Config.ARGB_8888)
            val crop = Bitmap.createBitmap(src, (f.w - cw) / 2, (f.h - ch) / 2, cw, ch)
            val sc = Bitmap.createScaledBitmap(crop, sw, sh, true)
            IntArray(sw * sh).also { sc.getPixels(it, 0, sw, 0, 0, sw, sh) }
        }
        val thumbScale = f.scale * sw / cw
        for (s in Gallery.specs) {
            val bmp = withContext(Dispatchers.Default) {
                runCatching { GalleryChain(listOf(GalleryEffect(s, s.defaults())), GalleryContext(fg, bg, thumbScale)).process(small.copyOf(), sw, sh, 0, 0, sw, sh) }.getOrNull()
                    ?.let { toBitmap(it, sw, sh) }
            }
            if (bmp != null) thumbs[s.id] = bmp
        }
    }
    // Vorschau: gerechnet wird immer die neueste Einstellung, sobald die vorige Rechnung fertig ist –
    // nicht abbrechen, sonst käme beim Ziehen eines Reglers nie ein genaues Bild. Ganzes Bild:
    // verkleinert gerechnet sähen Striche, Korn und feine Linien anders aus als nach dem Anwenden;
    // daher in voller Auflösung rechnen und erst das Ergebnis verkleinern. Nur beim ersten Bild einer
    // Quelle kommt vorher eine schnelle, ungenaue Vorschau.
    LaunchedEffect(Unit) {
        var exactShownFor: Any? = null
        snapshotFlow { Triple(effects.toList(), if (zoom != null) detail else null, sources) }.conflate().collect { (key, det, srcs) ->
            val isFull = det != null
            val src = det ?: srcs?.first ?: return@collect
            val rect = Rect(src.ox / src.scale, src.oy / src.scale, (src.ox + src.w) / src.scale, (src.oy + src.h) / src.scale)
            busy = true
            effects.getOrNull(selected)?.let { remembered[it.spec.id] = it.values }
            if (isFull || src.scale >= 1f) {
                // 100 %: der Ausschnitt ist schon in voller Auflösung
                val out = withContext(Dispatchers.Default) {
                    GalleryChain(key, GalleryContext(fg, bg, src.scale)).process(src.px.copyOf(), src.w, src.h, src.ox, src.oy, src.w, src.h)
                }
                preview = toBitmap(out, src.w, src.h); previewRect = rect
            } else {
                if (exactShownFor !== src) {
                    // Erstes Bild: schnell (bei großen Flächen in halber Auflösung)
                    val k = if (src.w * src.h > 400_000) 2 else 1
                    val hw = maxOf(1, src.w / k); val hh = maxOf(1, src.h / k)
                    val quick = withContext(Dispatchers.Default) {
                        val px = if (k == 1) src.px.copyOf() else {
                            val b = Bitmap.createScaledBitmap(Bitmap.createBitmap(src.px, src.w, src.h, Bitmap.Config.ARGB_8888), hw, hh, true)
                            IntArray(hw * hh).also { b.getPixels(it, 0, hw, 0, 0, hw, hh) }
                        }
                        GalleryChain(key, GalleryContext(fg, bg, src.scale * hw / src.w)).process(px, hw, hh, 0, 0, hw, hh)
                    }
                    preview = toBitmap(quick, hw, hh); previewRect = rect
                }
                val exact = vm.galleryExact(GalleryChain(key, GalleryContext(fg, bg)), src.w, src.h) ?: return@collect
                preview = toBitmap(exact, src.w, src.h); previewRect = rect
                exactShownFor = src
            }
            busy = false
        }
    }

    fun pick(s: GallerySpec) {
        val cur = effects[selected]
        if (cur.spec !== s) effects[selected] = GalleryEffect(s, remembered[s.id] ?: s.defaults(), cur.visible)
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullscreenDialogBars()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding()) {
                // Schmale Bildschirme: Umschalter in eigene Zeile, sonst wird der Titel buchstabenweise umbrochen
                val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
                val fitScale = if (boxPx.width > 0) minOf(boxPx.width / docW.toFloat(), boxPx.height / docH.toFloat()) else 1f
                val minZoom = maxOf(0.5f, fitScale * 1.01f)
                val steps = listOf(0.5f, 1f, 2f, 4f, 8f)
                val modeToggle: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { val z = zoom ?: return@IconButton; zoom = steps.lastOrNull { it < z - 0.001f }?.takeIf { it >= minZoom } }, enabled = zoom != null) {
                            Icon(Icons.Filled.ZoomOut, tr("Verkleinern"))
                        }
                        // Antippen: Einpassen ↔ 100 %
                        TextButton(onClick = { zoom = if (zoom == null) 1f else null }, modifier = Modifier.widthIn(min = 96.dp)) {
                            Text(zoom?.let { "${(it * 100).roundToInt()} %" } ?: tr("Einpassen"), maxLines = 1, softWrap = false)
                        }
                        IconButton(onClick = { zoom = steps.firstOrNull { it > (zoom ?: fitScale) + 0.001f && it >= minZoom } ?: 8f }, enabled = (zoom ?: 0f) < 8f) {
                            Icon(Icons.Filled.ZoomIn, tr("Vergrößern"))
                        }
                    }
                }
                TopAppBar(
                    title = { Text(tr("Filtergalerie"), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = close) { Icon(Icons.Filled.Close, tr("Abbrechen")) } },
                    actions = {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        if (!narrow) { modeToggle(); Spacer(Modifier.width(12.dp)) }
                        Button(onClick = { if (initial == null) lastStack = effects.toList(); vm.applyGallery(effects.toList()); close() }, modifier = Modifier.padding(end = 12.dp)) { Text(tr("Anwenden")) }
                    },
                )
                if (narrow) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { modeToggle() }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 840.dp
                    val previewBox: @Composable (Modifier) -> Unit = { m ->
                        Box(
                            m.background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(16.dp).onSizeChanged { boxPx = it }.clipToBounds()
                                // Zwei Finger: zoomen, ziehen: verschieben (wie auf der Leinwand); doppelt tippen: Einpassen ↔ 100 %
                                .pointerInput(docW, docH) {
                                    detectTransformGestures { centroid, pan, gz, _ ->
                                        val fit = minOf(size.width / docW.toFloat(), size.height / docH.toFloat())
                                        val lo = maxOf(0.5f, fit * 1.01f)
                                        val z0 = zoom ?: fit
                                        val c0 = if (zoom == null) Offset(docW / 2f, docH / 2f) else center
                                        val z1 = z0 * gz
                                        if (z1 < lo && gz <= 1f && zoom == null) return@detectTransformGestures
                                        if (z1 < lo * 0.92f && gz < 1f) { zoom = null; return@detectTransformGestures }
                                        val z = z1.coerceIn(lo, 8f)
                                        val bc = Offset(size.width / 2f, size.height / 2f)
                                        // Punkt unter den Fingern bleibt stehen
                                        val c = c0 + (centroid - bc) / z0 - (centroid - bc) / z - pan / z
                                        center = Offset(c.x.coerceIn(0f, docW.toFloat()), c.y.coerceIn(0f, docH.toFloat()))
                                        zoom = z
                                    }
                                }
                                .pointerInput(docW, docH) {
                                    detectTapGestures(onDoubleTap = { p ->
                                        if (zoom == null) {
                                            val fit = minOf(size.width / docW.toFloat(), size.height / docH.toFloat())
                                            val bc = Offset(size.width / 2f, size.height / 2f)
                                            center = Offset(docW / 2f, docH / 2f) + (p - bc) / fit
                                            zoom = 1f
                                        } else zoom = null
                                    })
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val img = preview
                            val z = zoom
                            if (img != null && z == null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                            else if (img != null && z != null) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                // Dokumentbereich der Vorschau an seine Stelle im aktuellen Ausschnitt legen
                                val r = previewRect
                                val left = size.width / 2f + (r.left - center.x) * z; val top = size.height / 2f + (r.top - center.y) * z
                                drawImage(
                                    img, dstOffset = androidx.compose.ui.unit.IntOffset(left.roundToInt(), top.roundToInt()),
                                    dstSize = IntSize((r.width * z).roundToInt().coerceAtLeast(1), (r.height * z).roundToInt().coerceAtLeast(1)),
                                    filterQuality = if (z >= 2f) FilterQuality.None else FilterQuality.Medium,
                                )
                            }
                        }
                    }
                    val catalog: @Composable (Modifier) -> Unit = { m ->
                        Column(m) {
                            PrimaryScrollableTabRow(selectedTabIndex = category.ordinal, edgePadding = 12.dp) {
                                for (c in GalleryCategory.entries) Tab(category == c, { category = c }, text = { Text(c.label) }, selectedContentColor = tabSelectedColor, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val specs = Gallery.specs.filter { it.category == category }
                            if (wide) LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(specs, key = { it.id }) { s -> GalleryThumb(s, thumbs[s.id], effects.getOrNull(selected)?.spec === s) { pick(s) } }
                            } else { val row = androidx.compose.foundation.lazy.rememberLazyListState(); LazyRow(Modifier.padding(8.dp).overflowHint(row), state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(specs, key = { it.id }) { s -> Box(Modifier.width(120.dp)) { GalleryThumb(s, thumbs[s.id], effects.getOrNull(selected)?.spec === s) { pick(s) } } }
                            } }
                        }
                    }
                    val controls: @Composable (Modifier) -> Unit = { m ->
                        Column(m.padding(16.dp)) {
                            val e = effects.getOrNull(selected)
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (e != null) {
                                    Text(e.spec.label, style = MaterialTheme.typography.titleMedium)
                                    if (e.spec.usesColors) Text(tr("Verwendet Vorder- und Hintergrundfarbe"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    for ((i, p) in e.spec.params.withIndex()) {
                                        fun set(v: Float) { effects[selected] = e.copy(values = e.values.copyOf().also { it[i] = v }) }
                                        val opts = p.options
                                        Text(p.label + if (opts == null) ": ${e.values[i].roundToInt()}" else "", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                                        if (opts != null) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            itemsIndexed(opts) { k, o ->
                                                androidx.compose.material3.FilterChip(e.values[i].roundToInt() == k, { set(k.toFloat()) }, label = { Text(o) })
                                            }
                                        } else Slider(e.values[i], { set(it.roundToInt().toFloat()) }, valueRange = p.min..p.max)
                                    }
                                    TextButton(onClick = { effects[selected] = e.copy(values = e.spec.defaults()) }) { Text(tr("Standardwerte")) }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Effektebenen"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                IconButton(onClick = { effects.add(selected + 1, effects[selected].copy()); selected++ }) { Icon(Icons.Filled.Add, tr("Neue Effektebene")) }
                                IconButton(onClick = { if (effects.size > 1) { effects.removeAt(selected); selected = selected.coerceAtMost(effects.size - 1) } }, enabled = effects.size > 1) {
                                    Icon(Icons.Filled.Delete, tr("Effektebene löschen"))
                                }
                            }
                            // Umsortieren: am Griff ziehen (die Reihenfolge ist die Reihenfolge der Anwendung)
                            var dragIdx by remember { mutableIntStateOf(-1) }
                            var dragAcc by remember { mutableFloatStateOf(0f) }
                            LazyColumn(Modifier.heightIn(max = if (wide) 200.dp else 112.dp)) {
                                itemsIndexed(effects) { i, fx ->
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                            .background(
                                                when {
                                                    i == dragIdx -> MaterialTheme.colorScheme.surfaceContainerHighest
                                                    i == selected -> MaterialTheme.colorScheme.secondaryContainer
                                                    else -> MaterialTheme.colorScheme.surface
                                                },
                                            )
                                            .clickable { selected = i; category = fx.spec.category }.padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(onClick = { effects[i] = fx.copy(visible = !fx.visible) }) {
                                            Icon(if (fx.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, tr("Effekt ein-/ausblenden"))
                                        }
                                        Text(fx.spec.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        if (effects.size > 1) Icon(
                                            Icons.Filled.DragHandle, tr("Ziehen zum Umsortieren"),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp).pointerInput(Unit) {
                                                val rowH = 48.dp.toPx()
                                                detectVerticalDragGestures(
                                                    onDragStart = { dragIdx = i; dragAcc = 0f },
                                                    onDragEnd = { dragIdx = -1 }, onDragCancel = { dragIdx = -1 },
                                                ) { change, dy ->
                                                    change.consume()
                                                    dragAcc += dy
                                                    val from = dragIdx
                                                    if (from < 0) return@detectVerticalDragGestures
                                                    val to = when {
                                                        dragAcc > rowH / 2 && from < effects.size - 1 -> from + 1
                                                        dragAcc < -rowH / 2 && from > 0 -> from - 1
                                                        else -> from
                                                    }
                                                    if (to != from) {
                                                        effects.add(to, effects.removeAt(from))
                                                        selected = when (selected) { from -> to; to -> from; else -> selected }
                                                        dragIdx = to
                                                        dragAcc -= (to - from) * rowH
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (wide) Row(Modifier.fillMaxSize()) {
                        previewBox(Modifier.weight(1f).fillMaxHeight())
                        catalog(Modifier.width(380.dp).fillMaxHeight())
                        controls(Modifier.width(320.dp).fillMaxHeight())
                    } else Column(Modifier.fillMaxSize()) {
                        previewBox(Modifier.fillMaxWidth().weight(1f))
                        // Katalog nur so hoch wie Reiter + Vorschaubilder, der Rest geht an die Einstellungen
                        catalog(Modifier.fillMaxWidth())
                        controls(Modifier.fillMaxWidth().weight(1.2f))
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryThumb(s: GallerySpec, image: ImageBitmap?, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 2f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .then(if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier),
        ) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        Text(s.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}
