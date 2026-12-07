package de.photographics.app.ui

import de.photographics.core.tr
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.photographics.app.AppSettings
import de.photographics.app.BarPosition
import de.photographics.app.CanvasBg
import de.photographics.app.ColorSource
import de.photographics.app.SEED_PRESETS
import de.photographics.app.Side
import de.photographics.app.SliderPlacement
import de.photographics.app.ThemeMode
import de.photographics.app.Language
import de.photographics.core.color.ProofCondition
import de.photographics.core.color.IccProfiles
import de.photographics.core.color.RenderingIntent
import de.photographics.app.IccEntry
import de.photographics.app.ProfilePolicy
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.TextButton
import kotlin.math.roundToInt

/** Bereiche der Einstellungen – in dieser Reihenfolge in der Liste. */
enum class SettingsTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    GENERAL(tr("Allgemein"), Icons.Filled.Settings),
    APPEARANCE(tr("Darstellung"), Icons.Filled.Contrast),
    WORKSPACE(tr("Arbeitsbereich"), Icons.Filled.Dashboard),
    COLOR(tr("Farbmanagement"), Icons.Filled.ColorLens),
    PROOF(tr("Farbproof"), Icons.Filled.Print),
    ABOUT(tr("Über"), Icons.Filled.Info),
}

/** Kurze Zusammenfassung unter dem Bereichsnamen (Handy-Übersicht). */
private fun SettingsTab.summary(s: AppSettings, proofOn: Boolean): String = when (this) {
    SettingsTab.GENERAL -> s.language.label + " · " + (if (s.gpuCompose) tr("Grafikkarte an") else tr("Grafikkarte aus"))
    SettingsTab.APPEARANCE -> s.themeMode.label + " · " + s.colorSource.label
    SettingsTab.WORKSPACE -> tr("Leisten, Ebenen-Panel, Schnellregler")
    SettingsTab.COLOR -> s.workingRgb.label
    SettingsTab.PROOF -> if (proofOn) tr("An") + " · " + s.proofCondition.label else tr("Aus")
    SettingsTab.ABOUT -> tr("Version {0}", de.photographics.app.BuildConfig.VERSION_NAME)
}

/**
 * Voreinstellungen – Änderungen wirken sofort. Handy: Vollbild mit Bereichsliste, ein Bereich öffnet sich als
 * eigene Seite (wie die Android-Einstellungen). Tablet: zweispaltig, Bereiche links, Inhalt rechts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    settings: AppSettings,
    proofOn: Boolean,
    gamutWarning: Boolean,
    initialTab: SettingsTab,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onToggleProof: () -> Unit,
    onToggleGamut: () -> Unit,
    iccLibrary: List<IccEntry>,
    onImportIcc: () -> Unit,
    onDismiss: () -> Unit,
    onDeleteIcc: (String) -> Unit,
    /** true: direkt im Bereich [initialTab] öffnen (z. B. aus dem Menü „Proof einrichten …“). */
    openDirectly: Boolean = initialTab != SettingsTab.GENERAL,
) {
    var picker by remember { mutableStateOf<String?>(null) }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    // Handy: null = Übersicht; Tablet: immer ein Bereich ausgewählt
    var page by remember { mutableStateOf(if (openDirectly || !compact) initialTab else null) }
    val content: @Composable (SettingsTab) -> Unit = { t ->
        when (t) {
            SettingsTab.GENERAL -> General(settings, onChange)
            SettingsTab.APPEARANCE -> Appearance(settings, onChange, onPickSeed = { picker = "seed" }, onPickCanvas = { picker = "canvas" })
            SettingsTab.WORKSPACE -> Workspace(settings, onChange, compact)
            SettingsTab.COLOR -> ColorManagement(settings, onChange, iccLibrary, onImportIcc, onDeleteIcc)
            SettingsTab.ABOUT -> About()
            SettingsTab.PROOF -> Proof(settings, proofOn, gamutWarning, onChange, onToggleProof, onToggleGamut, onPickWarn = { picker = "warn" }, iccLibrary, onImportIcc)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !compact)) {
        if (compact) {
            androidx.activity.compose.BackHandler(enabled = page != null && !openDirectly) { page = null }
            FullscreenDialogBars()
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    androidx.compose.material3.TopAppBar(
                        title = { Text(page?.label ?: tr("Einstellungen")) },
                        navigationIcon = {
                            if (page != null && !openDirectly) IconButton(onClick = { page = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zurück")) }
                            else IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("Schließen")) }
                        },
                        actions = { if (page != null && !openDirectly) IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("Schließen")) } },
                    )
                    val current = page
                    if (current == null) Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                        for (t in SettingsTab.entries) androidx.compose.material3.ListItem(
                            headlineContent = { Text(t.label) },
                            supportingContent = { Text(t.summary(settings, proofOn), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary) },
                            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { page = t }.padding(horizontal = 8.dp),
                        )
                    } else Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) { content(current) }
                }
            }
        } else Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(24.dp).widthIn(max = 960.dp).fillMaxWidth().fillMaxHeight(0.9f).heightIn(max = 1000.dp),
        ) {
            Row {
                // Bereichsliste links
                Column(Modifier.width(248.dp).padding(12.dp)) {
                    Text(tr("Einstellungen"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 16.dp))
                    for (t in SettingsTab.entries) androidx.compose.material3.NavigationDrawerItem(
                        label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { Icon(t.icon, null) },
                        selected = page == t,
                        onClick = { page = t },
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                androidx.compose.material3.VerticalDivider()
                Column(Modifier.weight(1f)) {
                    Row(Modifier.padding(start = 24.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((page ?: SettingsTab.GENERAL).label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("Schließen")) }
                    }
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp)) { content(page ?: SettingsTab.GENERAL) }
                }
            }
        }
    }
    when (picker) {
        "seed" -> ColorPickerDialog(settings.seedColor, onPick = { c -> onChange { it.copy(colorSource = ColorSource.SEED, seedColor = c or 0xFF000000.toInt()) }; picker = null }, onDismiss = { picker = null })
        "canvas" -> ColorPickerDialog(settings.canvasCustom, onPick = { c -> onChange { it.copy(canvasBg = CanvasBg.CUSTOM, canvasCustom = c or 0xFF000000.toInt()) }; picker = null }, onDismiss = { picker = null })
        "warn" -> ColorPickerDialog(settings.gamutWarningColor, onPick = { c -> onChange { it.copy(gamutWarningColor = c or 0xFF000000.toInt()) }; picker = null }, onDismiss = { picker = null })
    }
}

// ---------------------------------------------------------------- Allgemein

@Composable
private fun General(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    Section(tr("Sprache"))
    Segmented(Language.entries, s.language, { it.label }) { l -> onChange { it.copy(language = l) } }
    Hint(tr("Die Sprache wird beim nächsten Start der App übernommen."))
    Section(tr("Leistung"))
    SwitchRow(tr("Grafikkarte verwenden"), de.photographics.app.gpu.GpuState.status(), s.gpuCompose) { v -> onChange { it.copy(gpuCompose = v) } }
}

// ---------------------------------------------------------------- Darstellung

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Appearance(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onPickSeed: () -> Unit, onPickCanvas: () -> Unit) {
    Section(tr("Design"))
    Segmented(ThemeMode.entries, s.themeMode, { it.label }) { m -> onChange { it.copy(themeMode = m) } }

    SwitchRow(tr("Tiefschwarz im dunklen Design"), tr("Schwarze Flächen – spart Strom auf OLED-Displays"), s.pureBlack) { v -> onChange { it.copy(pureBlack = v) } }

    Section(tr("Farben der App"))
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    RadioRow(
        ColorSource.DYNAMIC.label,
        if (dynamicAvailable) tr("Akzentfarben passend zum Hintergrundbild des Geräts") else tr("Erst ab Android 12 verfügbar"),
        selected = s.colorSource == ColorSource.DYNAMIC, enabled = dynamicAvailable,
    ) { onChange { it.copy(colorSource = ColorSource.DYNAMIC) } }
    RadioRow(ColorSource.SEED.label, tr("Das ganze Farbschema wird aus dieser Farbe abgeleitet"), selected = s.colorSource == ColorSource.SEED) {
        onChange { it.copy(colorSource = ColorSource.SEED) }
    }
    FlowRow(Modifier.padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((name, c) in SEED_PRESETS) {
            Swatch(Color(c), name, selected = s.colorSource == ColorSource.SEED && s.seedColor == c) {
                onChange { it.copy(colorSource = ColorSource.SEED, seedColor = c) }
            }
        }
        val custom = SEED_PRESETS.none { it.second == s.seedColor }
        Swatch(if (custom) Color(s.seedColor) else MaterialTheme.colorScheme.surfaceContainerHighest, tr("Eigene Farbe …"),
            selected = s.colorSource == ColorSource.SEED && custom, icon = !custom, onClick = onPickSeed)
    }

    Section(tr("Hintergrund der Arbeitsfläche"))
    Hint(tr("Neutrale Grautöne verfälschen die Farbwahrnehmung beim Retuschieren am wenigsten."))
    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (bg in CanvasBg.entries) {
            val color = when (bg) {
                CanvasBg.AUTO -> if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF202020) else Color(0xFFD4D4D4)
                CanvasBg.CUSTOM -> Color(s.canvasCustom)
                else -> Color(bg.color!!)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
                Swatch(color, bg.label, selected = s.canvasBg == bg, icon = bg == CanvasBg.CUSTOM && s.canvasBg != CanvasBg.CUSTOM, square = true) {
                    if (bg == CanvasBg.CUSTOM) onPickCanvas() else onChange { it.copy(canvasBg = bg) }
                }
                Text(bg.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Arbeitsbereich

@Composable
private fun Workspace(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, compact: Boolean) {
    if (compact) Hint(tr("Gilt für Tablets und das Querformat. Im Hochformat auf dem Handy liegen die Werkzeuge unten."), Modifier.padding(top = 8.dp, bottom = 8.dp))
    run {
        // Seitenverhältnis des Geräts im Querformat (für das die Einstellungen gelten), nicht beliebig gestreckt
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val ratio = (maxOf(conf.screenWidthDp, conf.screenHeightDp).toFloat() / minOf(conf.screenWidthDp, conf.screenHeightDp).coerceAtLeast(1)).coerceIn(1.3f, 2.4f)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            LayoutSketch(s, Modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(ratio))
        }
    }
    Section(tr("Vorlagen"))
    // Nebeneinander nur, wenn genug Platz ist – sonst untereinander statt gequetscht
    BoxWithConstraints {
        val stacked = maxWidth < 520.dp
        val cards: @Composable (Modifier) -> Unit = { m ->
        for (p in AppSettings.Preset.entries) {
            OutlinedCard(onClick = { onChange { it.withPreset(p) } }, modifier = m) {
                Column(Modifier.padding(12.dp)) {
                    Text(p.label, style = MaterialTheme.typography.titleSmall)
                    Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { cards(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { cards(Modifier.weight(1f)) }
    }
    Section(tr("Werkzeugleiste"))
    LabeledSegmented(tr("Position"), Side.entries, s.toolbarSide, { it.label }) { v -> onChange { it.copy(toolbarSide = v) } }
    SwitchRow(tr("Beschriftungen"), tr("Ohne Beschriftung ist die Leiste schmaler"), s.toolLabels) { v -> onChange { it.copy(toolLabels = v) } }
    Section(tr("Ebenen-Panel"))
    LabeledSegmented(tr("Position"), Side.entries, s.layersSide, { it.label }) { v -> onChange { it.copy(layersSide = v) } }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Text(tr("Breite"), modifier = Modifier.width(if (compact) 72.dp else 120.dp))
        Slider(s.layersWidth.toFloat(), { v -> onChange { it.copy(layersWidth = (v / 10).roundToInt() * 10) } }, valueRange = 260f..520f, modifier = Modifier.weight(1f))
        Text(tr("{0} dp", s.layersWidth), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp).padding(start = 8.dp))
    }
    Section(tr("Werkzeugoptionen und Schnellregler"))
    LabeledSegmented(tr("Optionsleiste"), BarPosition.entries, s.optionsBar, { it.label }) { v -> onChange { it.copy(optionsBar = v) } }
    Spacer(Modifier.height(8.dp))
    LabeledSegmented(tr("Größe/Deckkraft"), SliderPlacement.entries, s.quickSliders, { it.label }) { v -> onChange { it.copy(quickSliders = v) } }
    Text(tr("Die Schnellregler am Bildrand lassen sich mit dem Daumen der freien Hand bedienen."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

/**
 * Vorschau des Arbeitsbereichs als kleines Abbild des Editors: Kopfleiste, Werkzeugleiste (mit oder ohne
 * Beschriftung), Bild auf der Arbeitsfläche, Optionsleiste, Schnellregler und Ebenen-Panel.
 */
@Composable
private fun LayoutSketch(s: AppSettings, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val bg = canvasBackground
    Canvas(
        modifier.clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerLowest)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        val u = 1.dp.toPx()
        val pad = 14 * u; val gap = 8 * u
        val w = size.width - 2 * pad; val h = size.height - 2 * pad
        fun rr(c: Color, x: Float, y: Float, ww: Float, hh: Float, r: Float = 4 * u) =
            drawRoundRect(c, Offset(pad + x, pad + y), Size(ww, hh), CornerRadius(r, r))
        // Kopfleiste mit Titel und Symbolen
        val barH = 18 * u
        rr(cs.surfaceContainer, 0f, 0f, w, barH)
        rr(cs.onSurfaceVariant.copy(alpha = 0.5f), 8 * u, barH / 2 - 2 * u, 40 * u, 4 * u, 2 * u)
        for (i in 0 until 4) drawCircle(cs.onSurfaceVariant.copy(alpha = 0.5f), 2.5f * u, Offset(pad + w - 10 * u - i * 12 * u, pad + barH / 2))
        val top = barH + gap
        val bodyH = h - top
        // Werkzeugleiste
        val railW = (if (s.toolLabels) 34 else 24) * u
        val panelW = (w * (s.layersWidth / 1500f)).coerceIn(60 * u, w * 0.4f)
        val sameSide = s.toolbarSide == s.layersSide
        val railX = if (s.toolbarSide == Side.LEFT) 0f else w - railW
        val panelX = when {
            sameSide && s.layersSide == Side.LEFT -> railW + gap
            sameSide -> w - railW - gap - panelW
            s.layersSide == Side.LEFT -> 0f
            else -> w - panelW
        }
        rr(cs.surfaceContainer, railX, top, railW, bodyH)
        val tools = 5
        val step = (bodyH - 16 * u) / tools
        for (i in 0 until tools) {
            val cy = top + 8 * u + i * step + step / 2 - (if (s.toolLabels) 2 * u else 0f)
            val active = i == 2
            if (active) rr(cs.secondaryContainer, railX + railW / 2 - 9 * u, cy - 5 * u, 18 * u, 10 * u, 5 * u)
            rr(if (active) cs.onSecondaryContainer else cs.onSurfaceVariant.copy(alpha = 0.6f), railX + railW / 2 - 3.5f * u, cy - 3.5f * u, 7 * u, 7 * u, 1.5f * u)
            if (s.toolLabels) rr(cs.onSurfaceVariant.copy(alpha = 0.35f), railX + railW / 2 - 8 * u, cy + 6 * u, 16 * u, 2 * u, 1 * u)
        }
        // Ebenen-Panel: Zeilen mit Vorschaubild, aktive Zeile hervorgehoben
        rr(cs.surfaceContainerHigh, panelX, top, panelW, bodyH)
        for (i in 0 until 4) {
            val y = top + 10 * u + i * 26 * u
            if (y + 18 * u > top + bodyH) break
            if (i == 1) rr(cs.secondaryContainer, panelX + 5 * u, y - 4 * u, panelW - 10 * u, 24 * u, 6 * u)
            rr(cs.outline.copy(alpha = 0.5f), panelX + 8 * u, y, 16 * u, 16 * u, 3 * u)
            rr(cs.onSurfaceVariant.copy(alpha = 0.45f), panelX + 30 * u, y + 5 * u, (panelW - 44 * u).coerceAtLeast(8 * u), 4 * u, 2 * u)
        }
        // Arbeitsfläche zwischen Leiste und Panel
        val left = listOf(railX + railW, panelX + panelW).filter { it <= w / 2 }.maxOrNull() ?: 0f
        val right = listOf(railX, panelX).filter { it > w / 2 }.minOrNull() ?: w
        val cx0 = left + gap; val cw = right - gap - cx0
        rr(bg, cx0, top, cw, bodyH)
        // Bild mit leichtem Schatten
        val iw = cw * 0.46f; val ih = bodyH * 0.5f
        val ix = cx0 + (cw - iw) / 2; val iy = top + (bodyH - ih) / 2
        rr(Color.Black.copy(alpha = 0.18f), ix + 1.5f * u, iy + 2 * u, iw, ih, 1 * u)
        drawRect(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF7FB2E5), Color(0xFFF2C38B)), Offset(pad + ix, pad + iy), Offset(pad + ix + iw, pad + iy + ih)),
            Offset(pad + ix, pad + iy), Size(iw, ih),
        )
        // Optionsleiste (oben oder unten auf der Arbeitsfläche)
        val obW = cw * 0.6f; val obH = 12 * u
        val oby = if (s.optionsBar == BarPosition.TOP) top + 8 * u else top + bodyH - obH - 8 * u
        rr(cs.surfaceContainerHigh, cx0 + (cw - obW) / 2, oby, obW, obH, obH / 2)
        for (i in 0 until 3) rr(if (i == 0) cs.secondaryContainer else cs.outlineVariant, cx0 + (cw - obW) / 2 + 6 * u + i * 22 * u, oby + 3 * u, 18 * u, 6 * u, 3 * u)
        // Schnellregler am Bildrand
        if (s.quickSliders != SliderPlacement.HIDDEN) {
            val sx = if (s.quickSliders == SliderPlacement.LEFT) cx0 + 10 * u else cx0 + cw - 18 * u
            for (k in 0 until 2) {
                val sy = top + bodyH * (0.2f + k * 0.32f)
                rr(cs.surfaceContainerHigh, sx, sy, 8 * u, bodyH * 0.26f, 4 * u)
                rr(cs.primary, sx, sy + bodyH * 0.26f * (0.4f - k * 0.2f), 8 * u, bodyH * 0.26f * (0.6f + k * 0.2f), 4 * u)
            }
        }
    }
}

// ---------------------------------------------------------------- Farbproof

@Composable
private fun Proof(
    s: AppSettings, proofOn: Boolean, gamutWarning: Boolean,
    onChange: ((AppSettings) -> AppSettings) -> Unit, onToggleProof: () -> Unit, onToggleGamut: () -> Unit, onPickWarn: () -> Unit,
    iccLibrary: List<IccEntry>, onImportIcc: () -> Unit,
) {
    SwitchRow(tr("Farbproof anzeigen"), tr("Strg+Y – simuliert die gewählte Ausgabe auf dem Bildschirm"), proofOn) { onToggleProof() }
    SwitchRow(tr("Farbumfang-Warnung"), tr("Strg+Umschalt+Y – markiert Farben, die sich nicht drucken lassen"), gamutWarning) { onToggleGamut() }
    Section(tr("Zu simulierende Bedingung"))
    for (c in ProofCondition.entries) {
        RadioRow(c.label, c.description, selected = s.proofIcc == null && s.proofCondition == c) { onChange { it.copy(proofCondition = c, proofIcc = null) } }
    }
    Section(tr("Eigene ICC-Profile"))
    val outputs = iccLibrary.filter { it.isOutput || it.isRgb }
    if (outputs.isEmpty()) Text(
        tr("Noch keine Profile – z. B. das Profil Ihrer Druckerei (FOGRA, PSO) oder Ihres Fotodruckers hinzufügen."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (e in outputs) {
        RadioRow(e.description, "${e.colorSpace} · ${e.fileName}", selected = s.proofIcc == e.fileName) { onChange { it.copy(proofIcc = e.fileName) } }
    }
    TextButton(onClick = onImportIcc) { Icon(Icons.Filled.Add, null); Text(tr("ICC-Profil hinzufügen …"), Modifier.padding(start = 8.dp)) }
    if (s.proofIcc != null) {
        Section(tr("Priorität"))
        for (i in RenderingIntent.entries) RadioRow(i.label, null, selected = s.proofIntent == i) { onChange { it.copy(proofIntent = i) } }
        SwitchRow(tr("Tiefenkompensierung"), tr("Schwarzpunkt des Dokuments auf den des Ausgabegeräts abbilden"), s.proofBpc) { v -> onChange { it.copy(proofBpc = v) } }
    }
    Section(tr("Anzeigeoptionen"))
    SwitchRow(tr("Papierfarbe simulieren"), tr("Zeigt Papierweiß und die Schwärze der Druckfarbe (absolut farbmetrisch)"),
        s.proofSimulatePaper, enabled = s.proofIcc != null || s.proofCondition.isPrint) { v -> onChange { it.copy(proofSimulatePaper = v) } }
    // Beschriftung oben, Farbfelder darunter – nebeneinander wird es auf dem Handy zu eng
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(tr("Warnfarbe"))
        Text(tr("Farbe für nicht druckbare Bereiche"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            val presets = listOf(0xFF808080.toInt(), 0xFFFF00FF.toInt(), 0xFF00E676.toInt(), 0xFFFFEB3B.toInt())
            for (c in presets) Swatch(Color(c), tr("Warnfarbe"), selected = s.gamutWarningColor == c) { onChange { it.copy(gamutWarningColor = c) } }
            val custom = s.gamutWarningColor !in presets
            Swatch(if (custom) Color(s.gamutWarningColor) else MaterialTheme.colorScheme.surfaceContainerHighest, tr("Eigene Warnfarbe"),
                selected = custom, icon = !custom, onClick = onPickWarn)
        }
    }
    Text(
        tr("Die Druckbedingungen werden aus den Normfarbwerten (ISO 12647) berechnet – relativ farbmetrisch mit ") +
            tr("Tiefenkompensierung. Das ist eine gute Näherung für die Bildschirmkontrolle; für verbindliche Proofs ") +
            tr("das ICC-Profil der Druckerei verwenden. Export und gespeicherte Dateien bleiben unverändert."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp),
    )
}

// ---------------------------------------------------------------- Farbmanagement

@Composable
private fun ColorManagement(
    s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit,
    iccLibrary: List<IccEntry>, onImportIcc: () -> Unit, onDeleteIcc: (String) -> Unit,
) {
    Section(tr("RGB-Arbeitsfarbraum"))
    Text(
        tr("Profil neuer Dokumente; CMYK-, Graustufen- und Lab-Dateien werden beim Öffnen in diesen Farbraum umgerechnet."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (b in IccProfiles.Builtin.entries) RadioRow(b.label, b.note, selected = s.workingRgb == b) { onChange { it.copy(workingRgb = b) } }

    Section(tr("Richtlinie beim Öffnen"))
    for (p in ProfilePolicy.entries) RadioRow(p.label, p.description, selected = s.profilePolicy == p) { onChange { it.copy(profilePolicy = p) } }

    Section(tr("Konvertierungsoptionen"))
    Text(tr("Priorität beim Umwandeln (Öffnen, Platzieren, CMYK-Import über Richtlinie)"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (i in RenderingIntent.entries) RadioRow(i.label, null, selected = s.conversionIntent == i) { onChange { it.copy(conversionIntent = i) } }
    SwitchRow(tr("Tiefenkompensierung"), tr("Erhält Zeichnung in den Tiefen bei Profilen mit unterschiedlichem Schwarz"), s.conversionBpc) { v -> onChange { it.copy(conversionBpc = v) } }

    Section(tr("Export (PNG/JPEG)"))
    RadioRow(tr("Dokumentprofil einbetten"), tr("Farben bleiben exakt; Programme mit Farbmanagement zeigen sie richtig an"), selected = !s.exportToSrgb) {
        onChange { it.copy(exportToSrgb = false) }
    }
    RadioRow(tr("In sRGB umwandeln"), tr("Für Web, soziale Netzwerke und Geräte ohne Farbmanagement"), selected = s.exportToSrgb) {
        onChange { it.copy(exportToSrgb = true) }
    }

    Section(tr("ICC-Profilbibliothek"))
    if (iccLibrary.isEmpty()) Text(
        tr("Eigene Profile für Proof, Zuweisen und Umwandeln – z. B. vom Drucker, der Druckerei oder einem kalibrierten Bildschirm."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (e in iccLibrary) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Column(Modifier.weight(1f)) {
                Text(e.description)
                Text("${e.colorSpace} · ${deviceClassLabel(e.deviceClass)} · ${e.fileName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { onDeleteIcc(e.fileName) }) { Icon(Icons.Filled.Delete, tr("Profil entfernen")) }
        }
    }
    TextButton(onClick = onImportIcc) { Icon(Icons.Filled.Add, null); Text(tr("ICC-Profil hinzufügen …"), Modifier.padding(start = 8.dp)) }
}

private fun deviceClassLabel(c: String) = when (c) {
    "prtr" -> tr("Ausgabe"); "mntr" -> tr("Bildschirm"); "scnr" -> tr("Eingabe"); "spac" -> tr("Farbraum"); "abst" -> tr("Abstrakt"); "link" -> tr("Geräteverknüpfung"); else -> c
}

// ---------------------------------------------------------------- Über

@Composable
private fun About() {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Wordmark(MaterialTheme.typography.headlineSmall)
    Text(tr("Version {0}", de.photographics.app.BuildConfig.VERSION_NAME), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        tr("Ebenenbasierter Fotoeditor für Android, gemacht für professionelle Workflows unterwegs. Freie Software: Sie dürfen das Programm ") +
            tr("unter den Bedingungen der GNU General Public License, Version 3 oder neuer, weitergeben und verändern. ") +
            tr("Es wird OHNE JEDE GEWÄHRLEISTUNG bereitgestellt."),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp),
    )
    TextButton(onClick = { uri.openUri("https://www.gnu.org/licenses/gpl-3.0.html") }) { Text(tr("Lizenztext (GPL-3.0)")) }
    val source = de.photographics.app.BuildConfig.SOURCE_URL
    if (source.isNotEmpty()) TextButton(onClick = { uri.openUri(source) }) { Text(tr("Quellcode, Fehler melden, Feedback")) }

    Section(tr("Verwendete Komponenten"))
    for ((name, license) in listOf(
        tr("AndroidX, Jetpack Compose, Material Icons") to tr("Apache 2.0"),
        tr("Kotlin, kotlinx.coroutines") to tr("Apache 2.0"),
        tr("ONNX Runtime") to "MIT",
        tr("OkHttp, Okio") to tr("Apache 2.0"),
        tr("KI-Modell MI-GAN (wird bei Bedarf geladen)") to "MIT",
        tr("KI-Modell LaMa (wird bei Bedarf geladen)") to tr("Apache 2.0"),
        tr("KI-Modelle Real-ESRGAN (werden bei Bedarf geladen)") to tr("BSD 3-Clause"),
    )) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(license, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text(
        tr("Adobe und Photoshop sind eingetragene Marken von Adobe Inc. photographics ist ein unabhängiges Projekt ") +
            tr("und steht in keiner Verbindung zu Adobe."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp),
    )
}

// ---------------------------------------------------------------- Bausteine

@Composable
private fun Section(title: String) = Text(
    title, style = MaterialTheme.typography.titleSmall, color = headingColor,
    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
)

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun RadioRow(title: String, subtitle: String?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segmented(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, item ->
            // Ohne Häkchen: die Füllung zeigt die Auswahl, und lange Namen („Systemsprache“) haben Platz
            SegmentedButton(selected = item == selected, onClick = { onSelect(item) }, shape = SegmentedButtonDefaults.itemShape(i, items.size), icon = {}) {
                // Auf schmalen Bildschirmen Schrift verkleinern statt abschneiden („Systemsprache“)
                androidx.compose.foundation.text.BasicText(
                    label(item), maxLines = 1, softWrap = false,
                    style = androidx.compose.material3.LocalTextStyle.current.copy(color = androidx.compose.material3.LocalContentColor.current),
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = androidx.compose.material3.LocalTextStyle.current.fontSize),
                ) }
        }
    }
}

@Composable
private fun <T> LabeledSegmented(title: String, items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    BoxWithConstraints {
        if (maxWidth < 440.dp) Column(Modifier.padding(vertical = 4.dp)) {
            Text(title, modifier = Modifier.padding(bottom = 6.dp))
            Segmented(items, selected, label, onSelect)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.width(120.dp))
            Box(Modifier.weight(1f)) { Segmented(items, selected, label, onSelect) }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier.padding(top = 4.dp)) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
private fun Swatch(
    color: Color, description: String, selected: Boolean, modifier: Modifier = Modifier,
    icon: Boolean = false, square: Boolean = false, onClick: () -> Unit,
) {
    val shape = if (square) RoundedCornerShape(12.dp) else CircleShape
    Box(
        modifier.size(44.dp).clip(shape).background(color, shape)
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val fg = if (color.luminance() > 0.5f) Color.Black else Color.White
        when {
            selected -> Icon(Icons.Filled.Check, null, tint = fg)
            icon -> Icon(Icons.Filled.Colorize, description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
