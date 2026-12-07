package de.photographics.app

import de.photographics.core.export.ExportPreset
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintSource
import de.photographics.core.tr
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.photographics.app.ai.AiModel
import de.photographics.app.ai.AiModelManager
import de.photographics.app.ai.AiPurpose
import de.photographics.app.ai.OnnxInpainter
import de.photographics.app.ai.OnnxUpscaler
import de.photographics.core.adjust.Adjustment
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.Document
import de.photographics.core.doc.RasterLayer
import de.photographics.core.doc.SmartLayer
import de.photographics.core.doc.with
import de.photographics.core.doc.TextLayer
import de.photographics.core.doc.TextRasterizer
import de.photographics.core.doc.TextStyle
import de.photographics.core.image.Affine
import de.photographics.core.image.Resample
import de.photographics.core.image.ResampleMethod
import de.photographics.core.tools.SmudgeTool
import de.photographics.core.render.StrokeRenderCache
import kotlinx.coroutines.withContext
import de.photographics.core.doc.GroupLayer
import de.photographics.core.doc.Layer
import de.photographics.core.doc.LayerKind
import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.filters.ImageFilter
import de.photographics.core.history.TileTransaction
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdFormatException
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import de.photographics.core.selection.Selection
import de.photographics.core.selection.SelectionOp
import de.photographics.core.selection.SelectionShape
import de.photographics.core.tools.BlurTool
import de.photographics.core.tools.BrushSettings
import de.photographics.core.tools.BrushTool
import de.photographics.core.tools.CloneTool
import de.photographics.core.tools.DodgeBurnTool
import de.photographics.core.tools.EraserTool
import de.photographics.core.tools.HealTool
import de.photographics.core.tools.PaintTarget
import de.photographics.core.tools.PaintTool
import de.photographics.core.tools.SharpenTool
import de.photographics.core.tools.SpongeTool
import de.photographics.core.tools.SpotHealTool
import de.photographics.core.tools.Stroke
import de.photographics.core.tools.ToneRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import de.photographics.core.color.SoftProof
import de.photographics.core.color.IccProfiles
import de.photographics.core.image.SlabTileMemory
import de.photographics.core.image.TileMemory
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

enum class Tool(val label: String) {
    MOVE(tr("Verschieben")),
    SELECT(tr("Auswahl")),
    CROP(tr("Freistellen")),
    BRUSH(tr("Pinsel")),
    ERASER(tr("Radiergummi")),
    CLONE(tr("Kopierstempel")),
    HEAL(tr("Reparatur-Pinsel")),
    SPOT_HEAL(tr("Bereichsreparatur")),
    BLUR(tr("Weichzeichner")),
    SHARPEN(tr("Scharfzeichner")),
    DODGE(tr("Abwedler")),
    BURN(tr("Nachbelichter")),
    SPONGE(tr("Schwamm")),
    EYEDROPPER(tr("Pipette")),
    TRANSFORM(tr("Transformieren")),
    TEXT(tr("Text")),
    SMUDGE(tr("Wischfinger")),
    PATCH(tr("Ausbessern")),
    RED_EYE(tr("Rote Augen")),
    AI_REMOVE(tr("KI-Entfernen")),
    LIQUIFY(tr("Verflüssigen")),
    GRADIENT(tr("Verlauf")),
    SHAPE(tr("Formen")),
    PEN(tr("Zeichenstift")),
    PENCIL(tr("Buntstift")),
    BG_ERASER(tr("Hintergrund-Radiergummi")),
    MAGIC_ERASER(tr("Magischer Radiergummi")),
    BUCKET(tr("Füllwerkzeug")),
    COLOR_SAMPLER(tr("Farbaufnahme-Werkzeug"));

    val isPaintTool get() = this in setOf(BRUSH, PENCIL, ERASER, BG_ERASER, CLONE, HEAL, SPOT_HEAL, BLUR, SHARPEN, DODGE, BURN, SPONGE, SMUDGE, AI_REMOVE, LIQUIFY)
}

enum class LayerType {
    PIXEL, GROUP, ADJUSTMENT, TEXT, SMART, SHAPE, FILL;

    /** Ebenenstil möglich (Effekte rechnet der Compositor nur für Ebenen mit Pixeln). */
    val hasStyle get() = this != GROUP && this != ADJUSTMENT
}

/** Form des Formwerkzeugs (Photoshop: Rechteck-, Ellipse-, Polygon-, Linienwerkzeug). */
enum class ShapeKind(val label: String) { RECT(tr("Rechteck")), ELLIPSE(tr("Ellipse")), POLYGON(tr("Polygon")), LINE(tr("Linie")) }

/** Einstellungen von Formwerkzeug und Zeichenstift. */
data class ShapeOptions(
    val kind: ShapeKind = ShapeKind.RECT,
    /** Formebene anlegen (sonst Arbeitspfad). */
    val layerMode: Boolean = true,
    val fill: Boolean = true,
    val stroke: Boolean = false,
    val strokeColor: Int = 0xFF000000.toInt(),
    val strokeWidth: Float = 3f,
    val strokeAlign: de.photographics.core.vector.ShapeStroke.Align = de.photographics.core.vector.ShapeStroke.Align.INSIDE,
    val cornerRadius: Float = 0f,
    val sides: Int = 5,
    val starIndent: Int = 0,
    val lineWidth: Float = 4f,
    /** Pfadvorgang neuer Teilpfade im Modus „Pfad“ (Photoshop: Formen kombinieren …). */
    val pathOp: de.photographics.core.vector.PathOp = de.photographics.core.vector.PathOp.ADD,
)

data class LayerItem(
    val id: Int,
    val name: String,
    val depth: Int,
    val isGroup: Boolean,
    val expanded: Boolean,
    val visible: Boolean,
    val opacity: Float,
    val fillOpacity: Float,
    val blendMode: BlendMode,
    val clipped: Boolean,
    val lockTransparency: Boolean,
    val hasMask: Boolean,
    val maskEnabled: Boolean,
    val kind: LayerKind,
    val thumb: ImageBitmap?,
    val maskThumb: ImageBitmap?,
    val type: LayerType = LayerType.PIXEL,
    /** Zusatzinfo (z. B. Art der Einstellung). */
    val detail: String? = null,
    /** Maske mit der Ebene verbunden (Kettensymbol). */
    val maskLinked: Boolean = true,
    /** Basis einer Schnittmaske (die Ebene darüber ist beschnitten) – Name wird unterstrichen. */
    val clipBase: Boolean = false,
    /** Smartfilter (Smartobjekte), unten zuerst angewendet; [smartFiltersVisible] = Augensymbol „Smartfilter“. */
    val smartFilters: List<SmartFilterItem> = emptyList(),
    val smartFiltersVisible: Boolean = true,
    val filterMask: Boolean = false,
    /** Vektormaske: null = keine, sonst aktiv/inaktiv. */
    val vectorMask: Boolean? = null,
    /** Erweiterte Fülloptionen: Aussparung (0 ohne, 1 flach, 2 tief), Interne Effekte / Schnittmaske als Gruppe. */
    val knockout: Int = 0,
    val blendInterior: Boolean = false,
    val blendClipped: Boolean = true,
)

/** Ein Smartfilter in der Ebenenliste. */
data class SmartFilterItem(val label: String, val enabled: Boolean, val blend: BlendMode, val opacity: Float, val editable: Boolean, val gallery: Boolean)

/** Seitenverhältnis beim Freistellen; [w]/[h] = Breite zu Höhe (Querformat), null = frei. */
data class CropAspect(val label: String, val w: Double, val h: Double)

/** Überlagerung im Freistellungsrahmen. */
enum class CropOverlay(val label: String) { THIRDS(tr("Drittelregel")), GOLDEN(tr("Goldener Schnitt")), GRID(tr("Raster")), DIAGONAL(tr("Diagonalen")), NONE(tr("Keine")) }

/** Zielgröße beim Freistellen (Photoshop: „B × H × Auflösung“). */
data class CropTarget(val width: Int, val height: Int, val dpi: Float)

/** Laufende Textbearbeitung. */
data class TextEdit(val layerId: Int, val style: TextStyle)

/**
 * Laufendes Transformieren: Grundrechteck (w×h vor der Transformation) und aktuelle Matrix; bei
 * Verzerren/Perspektive zusätzlich die vier Ecken im Dokument ([quad]: oben links, oben rechts,
 * unten rechts, unten links).
 */
data class TransformBox(val layerId: Int, val w: Double, val h: Double, val affine: Affine, val quad: DoubleArray? = null) {
    /** Ecken im Dokument (aus [quad] oder der Matrix). */
    fun corners(): DoubleArray = quad?.copyOf() ?: de.photographics.core.image.Homography.of(affine).corners(w, h)
}

/** Modus des Frei-Transformierens (Photoshop: Bearbeiten → Transformieren). */
enum class TransformMode(val label: String) { FREE(tr("Frei")), SKEW(tr("Neigen")), DISTORT(tr("Verzerren")), PERSPECTIVE(tr("Perspektive")) }

/** Offene Einstellungsebene im Eigenschaften-Panel. */
/** [histogram]: Tonwerte unter der Ebene (nur für Kurven), siehe [de.photographics.core.adjust.Histogram]. */
/** Optionen von Füllwerkzeug, Magischem Radiergummi und Hintergrund-Radiergummi. */
data class FillToolOptions(
    val tolerance: Int = 32,
    val antiAlias: Boolean = true,
    val contiguous: Boolean = true,
    val opacity: Float = 1f,
    val blend: BlendMode = BlendMode.NORMAL,
    val bgEraserTolerance: Int = 50,
    val bgEraserOnce: Boolean = false,
    val bgEraserProtect: Boolean = false,
)

data class AdjustEdit(val layerId: Int, val adjustment: Adjustment, val histogram: IntArray? = null)

/** Offene Bearbeitung einer Füllebene (Volltonfarbe/Verlauf). */
data class FillEdit(val layerId: Int, val fill: de.photographics.core.doc.Fill)

/**
 * Messwerte des Info-Bedienfelds: je Wert (nachher, vorher) – vorher nur, während eine
 * Einstellungsebene bearbeitet wird. [pos] = gemessene Zeigerstelle (null = keine).
 */
data class InfoValues(val pos: Pair<Int, Int>?, val cursor: Pair<Int, Int?>?, val samplers: List<Pair<Int, Int?>>)

/**
 * Pipette oder Bildregler eines Korrektur-Bedienfelds (wie Photoshops Eigenschaften): [press] bekommt
 * die Farbe unter der Einstellungsebene, [drag] den Zug seit dem Drücken in dp (nach rechts/unten positiv).
 */
interface AdjustPicker {
    fun press(color: Int, shift: Boolean, alt: Boolean)
    fun drag(dx: Float, dy: Float, ctrl: Boolean) {}
    fun release() {}
}

data class EditorUiState(
    val hasDocument: Boolean = false,
    val docWidth: Int = 0,
    /** Speichern unter schlägt PSB vor (als PSB geöffnet oder über 30 000 Pixel). */
    val preferPsb: Boolean = false,
    val docHeight: Int = 0,
    val fileName: String = tr("Unbenannt"),
    val layers: List<LayerItem> = emptyList(),
    val activeLayerId: Int? = null,
    val tool: Tool = Tool.BRUSH,
    val brush: BrushSettings = BrushSettings(),
    val color: Int = 0xFF000000.toInt(),
    /** Hintergrundfarbe (Photoshop: zweites Farbfeld). */
    val bgColor: Int = 0xFFFFFFFF.toInt(),
    /** Pipette nimmt in die Hintergrundfarbe auf (ohne Tastatur: Schalter in den Werkzeugoptionen). */
    val eyedropperToBg: Boolean = false,
    /** Aufnahmebereich der Pipette und der Korrektur-Pipetten (1 = Punkt, 3 = 3×3 Durchschnitt …). */
    val sampleSize: Int = 1,
    /** Eine Pipette bzw. der Bildregler des Korrektur-Bedienfelds ist aktiv: Klicks im Bild gehen dorthin. */
    val adjustPicking: Boolean = false,
    val paintTarget: PaintTarget = PaintTarget.PIXELS,
    val selectionShape: SelectionShape = SelectionShape.RECT,
    /** Polygon-Lasso: gesetzte Ecken (x, y im Dokument), leer = kein Polygon in Arbeit. */
    val polyPoints: List<Float> = emptyList(),
    val shapeOptions: ShapeOptions = ShapeOptions(),
    /** Laufender Teilpfad des Zeichenstifts (Dokument). */
    val penAnchors: List<de.photographics.core.vector.Anchor> = emptyList(),
    val workPath: de.photographics.core.vector.VectorPath? = null,
    val paths: List<de.photographics.core.vector.NamedPath> = emptyList(),
    /** Gewählter Pfad im Pfade-Bedienfeld (-1 = Arbeitspfad). */
    val selectedPath: Int = -1,
    /** Pfad der aktiven Formebene (Dokumentkoordinaten). */
    val shapePath: de.photographics.core.vector.VectorPath? = null,
    val channelNames: List<String> = emptyList(),
    /** Kanalansicht: 0 = RGB, 1–3 = Rot/Grün/Blau als Graustufen. */
    val channelView: Int = 0,
    /** Farbtiefe des Dokuments (8 oder 16 Bit je Kanal). */
    val bitDepth: Int = 8,
    /** Graustufen-Dokument (Bild › Modus). */
    val grayscale: Boolean = false,
    val selectionOp: SelectionOp = SelectionOp.REPLACE,
    val featherRadius: Float = 0f,
    /** Zauberstab: Toleranz je Kanal (0..255) und ob nur zusammenhängende Pixel gewählt werden. */
    val wandTolerance: Int = 32,
    /** Füllwerkzeug und Magischer Radiergummi. */
    val fillTool: FillToolOptions = FillToolOptions(),
    /** Verschieben: angetippte Ebene automatisch auswählen (Photoshop „Automatisch auswählen“). */
    val autoSelectLayer: Boolean = false,
    val wandContiguous: Boolean = true,
    val gradientType: de.photographics.core.editor.GradientType = de.photographics.core.editor.GradientType.LINEAR,
    /** Verlauf Vordergrund → transparent statt Vordergrund → Hintergrund. */
    val gradientToTransparent: Boolean = false,
    val gradientOpacity: Float = 1f,
    val cloneSource: Pair<Float, Float>? = null,
    val settingCloneSource: Boolean = false,
    val sampleAllLayers: Boolean = false,
    val toneRange: ToneRange = ToneRange.MIDTONES,
    val toolStrength: Float = 0.5f,
    val spongeSaturate: Boolean = false,
    val liquifyMode: de.photographics.core.tools.LiquifyMode = de.photographics.core.tools.LiquifyMode.PUSH,
    val canUndo: Boolean = false,
    /** Änderungen seit dem letzten Speichern/Öffnen. */
    val unsaved: Boolean = false,
    /** „Inhalt bearbeiten“ läuft: Name des Dokuments, zu dem das Smartobjekt gehört (sonst null). */
    val editingContentsOf: String? = null,
    /** Beim Bearbeiten eines Inhalts: noch nicht in das Smartobjekt übernommene Änderungen. */
    val contentsUnsaved: Boolean = false,
    /** Datei, in die Strg+S direkt speichert (null = „Speichern unter“ nötig). */
    val saveTarget: String? = null,
    /** Automatische Sicherungen vom letzten Mal, über die noch entschieden werden muss (älteste zuerst). */
    val recoveries: List<de.photographics.core.editor.Recovery.Info> = emptyList(),
    /** Geöffnete Dokumente (Reiter) und das angezeigte. */
    val tabs: List<TabInfo> = emptyList(),
    /** Vorschaubilder der Reiter (nur für den Export angefordert, siehe [EditorViewModel.requestTabThumbs]). */
    val tabThumbs: Map<Int, ImageBitmap> = emptyMap(),
    val activeTabId: Int = 0,
    val canRedo: Boolean = false,
    val undoLabel: String? = null,
    /** Protokoll: Schritte bis zum jetzigen Stand (ältester zuerst) und wiederherstellbare danach. */
    val historySteps: List<String> = emptyList(),
    val redoSteps: List<String> = emptyList(),
    /** Schnappschüsse des aktiven Dokuments (Namen; „Geöffnet“ automatisch). */
    val snapshots: List<String> = emptyList(),
    /** Vorher/Nachher: Index des gezeigten Schnappschusses, null = aktueller Stand. */
    val comparing: Int? = null,
    val redoLabel: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val warnings: List<String> = emptyList(),
    val selectionOutlines: List<FloatArray> = emptyList(),
    val hasSelection: Boolean = false,
    val cropRect: IntRect? = null,
    /** Perspektivisch freistellen: vier Ecken (oben links, oben rechts, unten rechts, unten links) oder null. */
    val cropQuad: List<Float>? = null,
    val transformMode: TransformMode = TransformMode.FREE,
    /** Hilfslinien des Dokuments und gerade angezeigte Ausrichtungslinien (intelligente Hilfslinien). */
    val guides: List<de.photographics.core.doc.Guide> = emptyList(),
    /** Farbaufnahmepunkte und Werte des Info-Bedienfelds (nur gemessen, solange es sichtbar ist). */
    val colorSamplers: List<de.photographics.core.doc.ColorSampler> = emptyList(),
    val info: InfoValues? = null,
    val docProfile: de.photographics.core.color.IccProfile? = null,
    val smartLines: List<de.photographics.core.editor.Snap.Line> = emptyList(),
    /** Seitenverhältnis (null = frei), Hochformat, Überlagerung, Drehung des Bildes (Grad, im UZS). */
    val cropAspect: CropAspect? = null,
    val cropPortrait: Boolean = false,
    val cropOverlay: CropOverlay = CropOverlay.THIRDS,
    val cropAngle: Float = 0f,
    val cropDeleteCropped: Boolean = true,
    val cropTarget: CropTarget? = null,
    /** Gerade-ausrichten-Linie wird gezogen. */
    val cropStraighten: Boolean = false,
    val bitmap: TiledBitmap? = null,
    /** Farbproof (Strg+Y) und Farbumfang-Warnung (Strg+Shift+Y) – nur Anzeige. */
    val proofOn: Boolean = false,
    val gamutWarning: Boolean = false,
    /** Schnelle Vorschau in reduzierter Auflösung während Live-Änderungen (sonst null). */
    val previewBitmap: TiledBitmap? = null,
    /** Lage der Vorschau im Dokument (die Bitmap wird auf diese Fläche gestreckt). */
    val previewRect: IntRect = IntRect.EMPTY,
    /** Sichtbarer Ausschnitt in feinerer Auflösung als [bitmap] (Hineinzoomen in große Bilder), sonst null. */
    val detail: DetailView? = null,
    /** Pixel des Dokuments pro Pixel der Anzeige-Bitmap (>1 bei sehr großen Bildern). */
    val displayScale: Int = 1,
    val filterActive: String? = null,
    /** Smartfilter zum Nachregeln öffnen (Filter, gespeicherte Werte); die Oberfläche übernimmt es ins Filter-Panel. */
    val smartFilterOpen: Pair<de.photographics.core.filters.FilterSpec, FloatArray>? = null,
    /** Galerie-Smartfilter zum Nachregeln öffnen: Effektstapel für die Filtergalerie. */
    val galleryEditOpen: List<de.photographics.core.filters.GalleryEffect>? = null,
    /** Nur der Stift malt; Finger zoomen/verschieben (Handballen-Schutz). */
    val stylusOnly: Boolean = false,
    val stylusSeen: Boolean = false,
    /** Fortschritt lang laufender Aktionen (KI) 0..1, sonst null. */
    val progress: Float? = null,
    val progressLabel: String? = null,
    val textEdit: TextEdit? = null,
    val transform: TransformBox? = null,
    val adjustEdit: AdjustEdit? = null,
    val fillEdit: FillEdit? = null,
    val aiInpaintModel: AiModel = AiModel.MIGAN,
    val aiUpscaleModel: AiModel = AiModel.ESRGAN_GENERAL,
    /** Wird ein KI-Modell benötigt, aber nicht installiert, öffnet die Oberfläche die Modellverwaltung. */
    val requestAiModels: AiPurpose? = null,
    val showStart: Boolean = true,
    val recent: List<RecentFiles.Entry> = emptyList(),
    /** Farbprofil des Dokuments (Anzeige im Titel). */
    val docProfileName: String = "sRGB IEC61966-2.1",
    val docProfileIsSrgb: Boolean = true,
    /** Name der Proof-Bedingung bzw. des Proof-Profils (Anzeige im Titel). */
    val proofLabel: String = "",
    /** Eigene ICC-Profile (Drucker, Druckerei, Kameras). */
    val iccLibrary: List<IccEntry> = emptyList(),
    /** Eigene Farbtabellen (LUT-Dateien) für die Einstellungsebene „Farbtabelle“. */
    val lutLibrary: List<de.photographics.core.adjust.ColorLookupAdj> = emptyList(),
    /** Farbfeldbibliotheken: eingebaute und eigene (eigene zuerst). */
    val palettes: List<de.photographics.core.color.Palette> = de.photographics.core.color.BuiltinPalettes.all,
    /** Name der aktiven Bibliothek. */
    val activePalette: String = "Standard",
    /** Zuletzt verwendete Farben (neueste zuerst). */
    val recentColors: List<Int> = emptyList(),
    /** Pinselvorgaben: eingebaute und eigene. */
    val brushPresets: List<de.photographics.core.tools.BrushPreset> = de.photographics.core.tools.BrushPresets.builtin,
    val docDpi: Float = 72f,
)

/** Bis zu dieser Fläche wird auch live in voller Auflösung gerendert. */
/**
 * Ausschnitt [rect] (Dokument) in der Auflösung 1/[step], über der Anzeige-Bitmap gezeichnet; fertig
 * gerechnet ist erst [shown] (der sichtbare Teil kommt zuerst, der Rand danach).
 */
class DetailView(val bitmap: TiledBitmap, val rect: IntRect, val step: Int, val shown: IntRect = rect)

/**
 * GPU-Vorschau beim Verschieben, Transformieren und Ändern der Deckkraft einer Ebene („Sandwich“):
 * [below] (alles darunter) und [above] (alles darüber) für den sichtbaren Bereich [region] bei
 * [step] einmal gerechnet; die Ebene selbst als eigene Bitmap, die die Leinwand bei jedem Bild mit
 * [matrix] (Bitmap → Dokument), [alpha] und [blend] zeichnet – ohne Rechenarbeit auf dem Prozessor.
 */
class GpuLive(
    val layerId: Int,
    val region: IntRect,
    val step: Int,
    val below: TiledBitmap?,
    val layer: TiledBitmap,
    val above: TiledBitmap?,
    val blend: de.photographics.core.render.BlendMode,
) {
    /** 3×3 zeilenweise wie [android.graphics.Matrix.setValues]. */
    @Volatile var matrix: FloatArray = FloatArray(9)
    @Volatile var alpha: Float = 1f
}

/** Bis zu dieser Größe (Pixel in Anzeigeauflösung) werden Live-Änderungen direkt gezeichnet. */
private const val LIVE_DIRECT_PIXELS = 1_200_000L
/** Zielgröße der schnellen Vorschau. */
private const val PROXY_PIXELS = 1_500_000.0
private const val SETTLE_MS = 300L
/** Pixel pro Render-Streifen der Anzeige. */
private const val RENDER_BAND_PIXELS = 2_000_000

/** Eintrag der ICC-Profilbibliothek. */
/** Reiter eines geöffneten Dokuments. Für den aktiven gelten fileName/unsaved des [EditorUiState]. */
/** Reiter: Name, ungespeichert, Bildgröße (px) und Auflösung (dpi; 0 = noch kein Dokument). */
data class TabInfo(val id: Int, val name: String, val unsaved: Boolean, val width: Int = 0, val height: Int = 0, val dpi: Float = 72f)

data class IccEntry(val fileName: String, val description: String, val colorSpace: String, val deviceClass: String) {
    val isRgb get() = colorSpace == "RGB"
    /** Ausgabeprofil (Drucker) – sinnvoll für den Proof. */
    val isOutput get() = deviceClass == "prtr" || colorSpace == "CMYK"
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    /** Alle Zugriffe auf Dokument und Editor laufen über diesen einen Thread. */
    private val engine = Executors.newSingleThreadExecutor { r -> Thread(r, "photographics-engine") }.asCoroutineDispatcher()
    /** Grafikkarte für die Anzeige; ihr GL-Kontext gehört dem Engine-Thread. */
    private val gpu = de.photographics.app.gpu.GpuState.create()
    /** Sicherungen aller Reiter (je Reiter ein eigenes Verzeichnis, siehe [autosaveNow]). */
    private val recoveryRoot = java.io.File(app.filesDir, "recovery-tabs")
    private fun newRecovery() = de.photographics.core.editor.Recovery(java.io.File(recoveryRoot, "t-${System.nanoTime()}"))
    /** Automatische Sicherung des aktiven Reiters. */
    private var recovery = newRecovery()
    /** Sicherungen vom letzten Lauf, über die noch entschieden werden muss. */
    private var foundRecoveries: List<Pair<de.photographics.core.editor.Recovery, de.photographics.core.editor.Recovery.Info>> = emptyList()
    private val recoveryPending get() = foundRecoveries.isNotEmpty()

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private var editor: Editor? = null
    private val parents = java.util.concurrent.CopyOnWriteArrayList<ParentDoc>()
    /**
     * Ein geöffnetes Dokument. Das aktive arbeitet in [editor], [docTarget], [parents], [recovery] und
     * [autosavedAt]; beim Wechsel werden sie hier abgelegt ([stashTab]) bzw. von hier geholt ([loadTab]).
     */
    private class DocTab(val id: Int, var placeholder: Boolean) {
        var editor: Editor? = null
        var docTarget: Pair<Uri, SaveFormat>? = null
        var docSource: Uri? = null
        var parents: List<ParentDoc> = emptyList()
        var fileName = ""
        var saveTarget: String? = null
        var editingContentsOf: String? = null
        var unsaved = false
        var autosavedAt = -1L
        lateinit var recovery: de.photographics.core.editor.Recovery
    }
    private var nextTabId = 1
    /** Nur auf dem Engine-Thread ändern. */
    private val tabs = java.util.concurrent.CopyOnWriteArrayList<DocTab>()
    private var activeTab: DocTab = DocTab(0, placeholder = true).also { it.recovery = recovery; tabs += it }

    private var bitmap: TiledBitmap? = null
    /**
     * Zählt fertige Render-Schritte. Bewusst nicht im [EditorUiState]: nur die Zeichenfunktion der
     * Leinwand liest ihn, ein Render-Schritt setzt also nicht die ganze Oberfläche neu zusammen.
     */
    private val renderTickState = androidx.compose.runtime.mutableLongStateOf(0L)
    val renderTick: androidx.compose.runtime.LongState get() = renderTickState
    /** Neues Bild anfordern – vorher alles Gerechnete an die Anzeige übergeben ([DisplayWrites]). */
    private fun bumpRender() {
        DisplayWrites.flush()
        // GPU-Vorschau erst ausblenden, wenn die fertige Anzeige übergeben ist (kein Aufblitzen des alten Stands)
        if (gpuDropPending) { gpuDropPending = false; gpuLiveState.value = null }
        renderTickState.longValue++
    }

    private val gpuLiveState = androidx.compose.runtime.mutableStateOf<GpuLive?>(null)
    /** Laufende GPU-Vorschau (nur die Leinwand liest sie beim Zeichnen). */
    val gpuLive: androidx.compose.runtime.State<GpuLive?> get() = gpuLiveState
    private var gpuDropPending = false
    private fun dropGpu() { if (gpuLiveState.value != null) gpuDropPending = true }

    private var displayScale = 1
    /** Detailansicht: aktueller Ausschnitt, sichtbarer Bereich (Dokument) und Zoom der Leinwand. */
    private var detail: DetailView? = null
    private var detailDirty = IntRect.EMPTY
    private var viewVisible = IntRect.EMPTY
    private var viewScale = 0f
    private var detailJob: Job? = null
    private val thumbs = HashMap<Int, ImageBitmap>()
    private val maskThumbs = HashMap<Int, ImageBitmap>()

    private var stroke: Stroke? = null
    /** Schnelles Neuzeichnen während eines Strichs (nur Ebenen darunter zwischengespeichert). */
    private var strokeCache: StrokeRenderCache? = null
    /** Gesammelte Eingabepunkte, die der Engine-Thread gebündelt abarbeitet. */
    private val pendingPoints = ArrayList<FloatArray>()
    private var pointsQueued = false
    private var cloneOffset: Pair<Int, Int>? = null
    private var moveLayer: RasterLayer? = null
    private var moveBounds = IntRect.EMPTY
    private var propEditLayer: Layer? = null
    private var propEditBefore: Layer.Props? = null
    private var filterTx: TileTransaction? = null
    private var filterRegion = IntRect.EMPTY
    private var filterJob: Job? = null

    private var pendingDirty = IntRect.EMPTY
    private var renderQueued = false
    /** Ebene der gesammelten Live-Änderungen (null = unbekannt oder mehrere). */
    private var pendingLiveLayer: Layer? = null

    val ai = AiModelManager(app)

    init {
        // Gespeicherte Modellwahl übernehmen
        _state.update { st ->
            st.copy(
                aiInpaintModel = ai.selected(AiPurpose.INPAINT) ?: st.aiInpaintModel,
                aiUpscaleModel = ai.selected(AiPurpose.UPSCALE) ?: st.aiUpscaleModel,
            )
        }
    }
    private val settingsStore = SettingsStore(app)
    val settings: StateFlow<AppSettings> = settingsStore.settings
    private val recentFiles = RecentFiles(app)
    private var transformBefore: Affine? = null
    private var transformBeforeGeom: Editor.Geometry? = null
    private var adjustBefore: Adjustment? = null
    private var textBefore: TextStyle? = null

    /**
     * Speicherwarnungen des Systems: bevor Android die App im Hintergrund beendet oder der RAM knapp
     * wird, den Verlauf auf den Gerätespeicher auslagern und den Kachel-Cache leeren.
     */
    private val memoryCallbacks = object : android.content.ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) releaseMemory()
        }
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() { releaseMemory() }
    }

    /** Speicher-Selbsttest auf dem Gerät; Ergebnis im Logcat (Tag PG-Selbsttest) und als Meldung. */
    fun runSelfTest() = onEngine {
        val tag = "PG-Selbsttest"
        val mem = TileMemory.current
        android.util.Log.i(tag, "Start: Java-Heap max. ${Runtime.getRuntime().maxMemory() shr 20} MB, Kachelbudget ${mem.limitBytes shr 20} MB")
        busy(true)
        val r = try {
            de.photographics.core.diagnostics.MemorySelfTest.run(java.io.File(getApplication<Application>().cacheDir, "selbsttest"), full = false) {
                android.util.Log.i(tag, it)
            }
        } finally { busy(false) }
        val pss = android.os.Debug.getPss() shr 10
        val summary = tr("Heap max. {0} MB, Kacheln max. {1} MB, PSS {2} MB, {3} s", r.maxHeapMb, r.maxTileMb, pss, r.totalMs / 1000)
        if (r.ok) {
            android.util.Log.i(tag, "ERGEBNIS: OK – $summary")
            message(tr("Selbsttest bestanden ({0})", summary))
        } else {
            android.util.Log.e(tag, "ERGEBNIS: FEHLER bei „${r.failedStep}“: ${r.error} – $summary", r.error)
            message(tr("Selbsttest fehlgeschlagen bei „{0}“", r.failedStep))
        }
    }

    /**
     * Bedien-Benchmark auf dem Gerät (Logcat-Tag PG-Bench): typische Interaktionen auf einem großen
     * Dokument mit den echten Render-Wegen – Gesamtansicht, Verschieben, Deckkraft-Regler,
     * Einstellungsebene, Transformieren, Pinselstrich – je Einzelbild gemessen.
     */
    fun runBenchmark(megapixel: Int, gpu: Boolean = true) = onEngine {
        val tag = "PG-Bench"
        fun log(s: String) = android.util.Log.i(tag, s)
        // Vergleichslauf ohne Grafikkarte: PG_GPU=0 tools/device_bench.sh
        this.gpu.enabled = gpu && settings.value.gpuCompose
        if (!this.gpu.enabled) this.gpu.close() else this.gpu.warmUp()
        log("Grafikkarte: ${if (this.gpu.enabled) this.gpu.renderer ?: this.gpu.broken else "aus"}")
        val w = kotlin.math.sqrt(megapixel * 1_000_000 * 1.5).toInt(); val h = w * 2 / 3
        log("Start: ${w}×$h (${w.toLong() * h / 1_000_000} MP), ${Runtime.getRuntime().availableProcessors()} Kerne")
        val doc = de.photographics.core.doc.Document(w, h)
        fun photo(seed: Int) = de.photographics.core.image.TileGrid(w, h).also { g ->
            var y = 0
            while (y < h) {
                val r = IntRect(0, y, w, minOf(h, y + 256))
                g.writeRect(r, IntArray(r.width * r.height) { i -> val x = i % w; val yy = r.top + i / w
                    (0xFF shl 24) or ((((x * 7) xor (yy * 3)) + seed) and 0xFF shl 16) or (((x + yy) / 8 + seed) and 0xFF shl 8) or ((x * yy / 97 + seed) and 0xFF) })
                y = r.bottom
            }
        }
        doc.root.add(PixelLayer(tr("Hintergrund"), photo(1)))
        doc.root.add(PixelLayer(tr("Retusche"), photo(9)).also { it.blendMode = de.photographics.core.render.BlendMode.SOFT_LIGHT; it.opacity = 0.6f })
        val curves = AdjustmentLayer(tr("Kurven"), de.photographics.core.adjust.AdjustmentType.CURVES.createDefault())
        doc.root.add(curves)
        val top = PixelLayer(tr("Motiv"), de.photographics.core.image.TileGrid(w, h).also { g ->
            val r = IntRect(w / 3, h / 3, w / 3 + w / 4, h / 3 + h / 4); g.writeRect(r, IntArray(r.width * r.height) { 0xFFCC5522.toInt() })
        })
        doc.root.add(top); doc.activeLayer = top
        setDocument(doc, tr("Benchmark"), emptyList())
        // In den Editor wechseln: die Leinwand soll sichtbar sein (Bildzeiten), nicht der Startbildschirm
        _state.update { it.copy(showStart = false) }
        val ed = editor ?: return@onEngine
        fun frames(label: String, n: Int, f: (Int) -> Unit) {
            val t = LongArray(n)
            for (i in 0 until n) { val t0 = System.nanoTime(); f(i); t[i] = (System.nanoTime() - t0) / 1_000_000 }
            log("%-34s Ø %4d ms  max %4d ms  (erstes %d ms)".format(label, t.drop(1).average().toInt(), t.maxOrNull() ?: 0, t[0]))
        }
        frames(tr("Gesamtansicht neu zeichnen"), 3) { renderNow(null) }
        run {
            val sc = displayScale
            for (l in this.gpu.profile(doc, IntRect(0, 0, (w + sc - 1) / sc, (h + sc - 1) / sc), sc, check = true)) log("GPU Gesamtansicht 1/$sc, $l")
            for (l in this.gpu.profile(doc, IntRect(w / 2 - 1280, h / 2 - 800, w / 2 + 1280, h / 2 + 800), 1)) log("GPU Ausschnitt 2560×1600 bei 100 %, $l")
            // Wie wächst die Zeit mit den Ebenen? (nur die erste Variante)
            val all = doc.root.children.toList()
            for (k in 1..all.size) {
                all.forEachIndexed { i, l -> l.visible = i < k }
                log("GPU 100 % mit $k Ebene(n): " + this.gpu.profile(doc, IntRect(w / 2 - 1280, h / 2 - 800, w / 2 + 1280, h / 2 + 800), 1).first())
            }
            all.forEach { it.visible = true }
        }
        run {
            val sc = displayScale; val bw = (w + sc - 1) / sc; val bh = (h + sc - 1) / sc
            val px = IntArray(bw * 64)
            frames(tr("  davon nur rechnen (1 Kern)"), 2) { var y = 0; while (y < bh) { Compositor.renderArgbSampled(doc, IntRect(0, y, bw, minOf(bh, y + 64)), sc); y += 64 } }
            frames(tr("  davon nur rechnen (alle Kerne)"), 2) {
                de.photographics.core.image.Parallel.bands((bh + 63) / 64, bw * 64L * 40, compute = { i -> Compositor.renderArgbSampled(doc, IntRect(0, i * 64, bw, minOf(bh, i * 64 + 64)), sc) }, consume = { _, _ -> })
            }
            val bmp = bitmap
            if (bmp != null) frames(tr("  davon nur Bitmap schreiben"), 2) { var y = 0; while (y < bh) { val n = minOf(64, bh - y); bmp.setPixels(px, 0, bw, 0, y, bw, n); y += 64 } }
        }
        // Hineinzoomen auf 100 % (Bildschirm 2560×1600): Detailausschnitt in voller Auflösung
        viewVisible = IntRect(w / 2 - 1280, h / 2 - 800, w / 2 + 1280, h / 2 + 800); viewScale = 1f
        run {
            // Ein vom Neuzeichnen angestoßener Aufbau würde sich sonst bei jedem yield() dazwischenschieben
            detailJob?.cancel()
            val t0 = System.nanoTime(); buildDetail()
            val d = detail
            log("%-34s %5d ms  (%s)".format("Detail 100 %% aufbauen", (System.nanoTime() - t0) / 1_000_000, d?.let { "${it.bitmap.width}×${it.bitmap.height}, 1/${it.step}" } ?: "keins"))
            log("%-34s %5d ms".format("  davon bis der sichtbare Teil scharf ist", (detailShownAt - t0) / 1_000_000))
        }
        run {
            detail = null; detailJob?.cancel()
            val t0 = System.nanoTime(); buildDetail()
            log("%-34s %5d ms, sichtbar nach %d ms".format("Detail 100 %% zweites Mal", (System.nanoTime() - t0) / 1_000_000, (detailShownAt - t0) / 1_000_000))
        }
        // Verschieben (wie moveTo): kleine Ebene über das Bild ziehen
        val bounds = top.pixels.contentBounds()
        frames(tr("Verschieben (je Bild)"), 20) { i ->
            val old = bounds.offset(top.previewDx, top.previewDy)
            top.previewDx = i * 15; top.previewDy = i * 8
            renderLive(old.union(bounds.offset(top.previewDx, top.previewDy)), top)
        }
        top.previewDx = 0; top.previewDy = 0; clearPreview(); renderNow(null)
        frames(tr("Deckkraft-Regler (je Bild)"), 20) { i -> doc.root.children[1].opacity = 0.3f + i * 0.02f; renderLive(null, doc.root.children[1]) }
        clearPreview(); renderNow(null)
        frames(tr("Einstellungsebene ziehen (je Bild)"), 20) { i ->
            val c = de.photographics.core.adjust.CurvesAdj(master = listOf(0 to 0, 128 to 128 + i * 3, 255 to 255))
            ed.previewAdjustment(curves, c); renderLive(null, curves)
        }
        clearPreview(); renderNow(null)
        val smart = ed.convertToSmartObject(top)
        if (smart != null) {
            val base = smart.transform
            frames(tr("Transformieren (je Bild)"), 20) { i ->
                val t = base.then(de.photographics.core.image.Affine.around(w / 2.0, h / 2.0, de.photographics.core.image.Affine.rotate(i * 1.5)))
                ed.previewTransform(smart, t); renderLive(doc.bounds, smart)
            }
            frames(tr("Transformieren übernehmen"), 1) { ed.commitTransform(smart, base, smart.transform); renderNow(null) }
        }
        clearPreview()
        doc.activeLayer = doc.root.children[0]
        val st = ed.beginStroke(BrushTool(0xFF2050A0.toInt()), BrushSettings(size = 200f, hardness = 0.6f), PaintTarget.PIXELS)
        if (st != null) {
            strokeCache = StrokeRenderCache.create(doc, doc.root.children[0] as PixelLayer)
            frames(tr("Pinsel bei 100 % (je Ereignis, 200 px)"), 60) { i -> renderNow(st.addPoint(w * 0.4f + i * 25f, h * 0.5f + (i % 10) * 12f, 0.8f)) }
            strokeCache = null
            frames(tr("Pinsel absetzen"), 1) { renderNow(ed.endStroke(st)) }
        }
        // Echtzeit-Phase für die Bildzeiten der Oberfläche (dumpsys gfxinfo, siehe tools/device_bench.sh)
        clearPreview(); renderNow(null)
        log("UI-PHASE: Start"); Thread.sleep(1500)
        // Phasengrenzen in CLOCK_MONOTONIC (wie die Zeitstempel von gfxinfo framestats)
        FrameStats.phase = tr("Leerlauf")
        for (i in 0 until 90) { bumpRender(); Thread.sleep(8) }
        FrameStats.phase = tr("Verschieben")
        val tb = top.pixels.contentBounds()
        for (i in 0 until 90) {
            val old = tb.offset(top.previewDx, top.previewDy)
            top.previewDx = (i % 45) * 20; top.previewDy = (i % 45) * 10
            renderLive(old.union(tb.offset(top.previewDx, top.previewDy)), top); Thread.sleep(16)
        }
        top.previewDx = 0; top.previewDy = 0; clearPreview(); renderNow(null)
        FrameStats.phase = tr("Malen")
        val st2 = ed.beginStroke(BrushTool(0xFF20A050.toInt()), BrushSettings(size = 120f, hardness = 0.6f), PaintTarget.PIXELS)
        if (st2 != null) {
            strokeCache = StrokeRenderCache.create(doc, doc.root.children[0] as PixelLayer)
            for (i in 0 until 120) { renderNow(st2.addPoint(w * 0.1f + i * 30f, h * 0.3f + (i % 20) * 15f, 0.8f)); Thread.sleep(8) }
            strokeCache = null; renderNow(ed.endStroke(st2))
        }
        FrameStats.phase = null
        Thread.sleep(500)
        val hz = getApplication<Application>().getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)?.refreshRate ?: 60f
        FrameStats.report(1000.0 / hz).forEach { log("BILD $it") }
        log("UI-PHASE: Ende")
        log("ERGEBNIS: fertig")
    }

    private fun releaseMemory() = onEngine {
        // Automatische Schnappschüsse („Geöffnet“) zuerst aufgeben – eigene bleiben
        for (e in listOfNotNull(editor) + tabs.mapNotNull { it.editor } + parents.map { it.editor }) e.snapshots.removeAll { it.auto }
        val freed = (editor?.history?.spillAll() ?: 0L) + tabs.filter { it !== activeTab }.sumOf { t ->
            (t.editor?.history?.spillAll() ?: 0L) + t.parents.sumOf { p -> p.editor.history.spillAll() }
        } + parents.sumOf { p -> p.editor.history.spillAll() }
        TileMemory.current.flush()
        System.gc()
        (TileMemory.current as? SlabTileMemory)?.reclaim()
        if (BuildConfig.DEBUG) android.util.Log.d("PG-Memory", "Ausgelagert ${freed shr 20} MB, Kacheln ${TileMemory.current.usedBytes shr 20} MB")
    }

    init {
        app.registerComponentCallbacks(memoryCallbacks)
        TextRasterizer.current = AndroidTextRasterizer
        // Sicherungen vom letzten Lauf: frühere Einzelsicherung (bis 0.6) und je Reiter eine
        foundRecoveries = (listOf(java.io.File(app.filesDir, "recovery")) + (recoveryRoot.listFiles()?.filter { it.isDirectory }.orEmpty()))
            .mapNotNull { d -> val r = de.photographics.core.editor.Recovery(d); r.info()?.let { r to it } ?: run { r.delete(); null } }
            .sortedBy { it.second.time }
        _state.update { it.copy(recent = recentFiles.list(), recoveries = foundRecoveries.map { p -> p.second }) }
        newDocument(2000, 1500, transparent = false, showEditor = false)
        loadLutLibrary()
        loadIccLibrary()
        gpu.enabled = settings.value.gpuCompose
        onEngine { gpu.warmUp(); if (BuildConfig.DEBUG) android.util.Log.d("PG-Render", "Grafikkarte: ${gpu.renderer ?: gpu.broken}") }
    }

    private fun onEngine(block: suspend () -> Unit) = viewModelScope.launch(engine) {
        try {
            try {
                block()
            } catch (e: OutOfMemoryError) {
                // Verlauf auslagern bzw. kürzen und einmal erneut versuchen
                val h = editor?.history
                if (h == null || !h.trim()) throw e
                System.gc()
                block()
                message(tr("Wenig Arbeitsspeicher: Ältere Verlaufsschritte wurden ausgelagert bzw. verworfen."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            message(tr("Nicht genug Arbeitsspeicher für diese Aktion. Tipp: Bild verkleinern oder Ebenen zusammenfügen."))
        } catch (e: Exception) {
            message(tr("Fehler: {0}", e.message ?: e.javaClass.simpleName))
        }
    }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    /** Kurzer Hinweis aus einem Bedienfeld (wie Fehlermeldungen unten eingeblendet). */
    fun showHint(text: String) = message(text)
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun clearWarnings() = _state.update { it.copy(warnings = emptyList()) }

    // ---------------------------------------------------------------- Dokument & Dateien

    fun newDocument(w: Int, h: Int, transparent: Boolean, showEditor: Boolean = true, dpi: Float = 72f) = onEngine {
        val doc = Document.blank(w, h, if (transparent) null else 0xFFFFFFFF.toInt())
        doc.dpi = dpi
        doc.colorProfile = settings.value.workingRgb.profile
        prepareTab(placeholder = !showEditor)
        docTarget = null
        if (showEditor) dropAutosave()
        setDocument(doc, tr("Unbenannt"), emptyList(), autoSnapshot = false)
        _state.update { it.copy(saveTarget = null) }
        rebuildProof()
        if (showEditor) _state.update { it.copy(showStart = false) }
        publishTabs()
    }

    /** [remember]: in „Zuletzt verwendet“ eintragen (nicht bei Beispieldokumenten für Screenshots). */
    fun open(uri: Uri, remember: Boolean = true) = onEngine {
        busy(true)
        val cr = getApplication<Application>().contentResolver
        try {
            // Dauerhafte Leseberechtigung, damit die Datei unter „Zuletzt verwendet“ wieder geöffnet werden kann
            // Mit Schreibrecht (über „Öffnen“ gewählte Dateien), damit Strg+S in dieselbe Datei speichern kann
            val rw = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val writable = runCatching { cr.takePersistableUriPermission(uri, rw); true }.getOrElse {
                if (remember) runCatching { cr.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                false
            }
            // Schon geöffnet? Dann nur zu diesem Reiter wechseln (wie Photoshop)
            tabs.firstOrNull { t -> (if (t === activeTab) docSource else t.docSource) == uri }?.let { t ->
                if (!busyEditing()) activateTab(t)
                _state.update { it.copy(showStart = false) }
                message(tr("„{0}“ ist schon geöffnet.", ImageIO.displayName(cr, uri)))
                return@onEngine
            }
            val s = settings.value
            val working = s.workingRgb.profile
            val loaded = ImageIO.open(cr, uri, getApplication<Application>().cacheDir, working)
            val warnings = loaded.doc.importWarnings.toMutableList()
            // Schon geöffnet? Dann nur zu diesem Reiter wechseln (wie Photoshop)
            prepareTab()
            docSource = uri
            docTarget = SaveFormat.of(loaded.name)?.takeIf { writable }?.let { uri to it }
            dropAutosave()
            setDocument(loaded.doc, loaded.name, emptyList())
            _state.update { it.copy(saveTarget = docTarget?.let { loaded.name }) }
            // Farbmanagement-Richtlinie: abweichendes Profil beibehalten oder in den Arbeitsfarbraum umwandeln
            val docProfile = loaded.doc.colorProfile
            // (Graustufen-Dokumente bleiben Graustufen – Photoshop wandelt dabei in den Graustufen-Arbeitsfarbraum)
            if (!docProfile.bytes.contentEquals(working.bytes) && s.profilePolicy == ProfilePolicy.CONVERT && loaded.doc.grayMode == null) {
                editor?.let { ed ->
                    ed.convertToProfile(working, s.conversionIntent, s.conversionBpc)
                    ed.history.clear()
                    warnings += tr("Profil „{0}“ wurde in den Arbeitsfarbraum „{1}“ umgewandelt.", docProfile.description, working.description)
                }
            }
            rebuildProof()
            if (warnings.isNotEmpty()) _state.update { it.copy(warnings = warnings) }
            _state.update { it.copy(showStart = false) }
            if (remember) addRecent(uri, loaded.name, loaded.doc)
            publishTabs()
        } catch (e: PsdFormatException) {
            message(tr("PSD konnte nicht gelesen werden: {0}", e.message))
        } catch (e: de.photographics.core.tiff.TiffFormatException) {
            message(tr("TIFF konnte nicht gelesen werden: {0}", e.message))
        } catch (e: de.photographics.core.xcf.XcfFormatException) {
            message(tr("GIMP-Datei konnte nicht gelesen werden: {0}", e.message))
        } catch (e: SecurityException) {
            recentFiles.remove(uri)
            _state.update { it.copy(recent = recentFiles.list()) }
            message(tr("Kein Zugriff mehr auf die Datei – bitte erneut über „Öffnen“ auswählen."))
        } finally {
            busy(false)
        }
    }

    private fun addRecent(uri: Uri, name: String, doc: Document) {
        val scale = 360f / max(doc.width, doc.height)
        val tw = max(1, (doc.width * scale).roundToInt()); val th = max(1, (doc.height * scale).roundToInt())
        val bmp = thumbnail(doc, tw, th)
        recentFiles.add(uri, name, doc.allLayers().size.let { n -> if (n == 1) tr("{0} × {1} px · 1 Ebene", doc.width, doc.height) else tr("{0} × {1} px · {2} Ebenen", doc.width, doc.height, n) }, bmp)
        bmp.recycle()
        _state.update { it.copy(recent = recentFiles.list()) }
    }

    /** Vorschaubild mit 2×2-Überabtastung, ohne das ganze Dokument auf einmal zu rendern. */
    private fun thumbnail(doc: Document, tw: Int, th: Int): Bitmap {
        val px = IntArray(tw * th)
        val sw = tw * 2
        for (ty in 0 until th) {
            val acc = IntArray(tw * 4)
            for (sub in 0..1) {
                val sy = (((ty * 2 + sub) + 0.5) * doc.height / (th * 2)).toInt().coerceIn(0, doc.height - 1)
                val line = Compositor.renderArgb(doc, IntRect(0, sy, doc.width, sy + 1))
                for (x in 0 until sw) {
                    val c = line[((x + 0.5) * doc.width / sw).toInt().coerceIn(0, doc.width - 1)]
                    val o = (x / 2) * 4
                    acc[o] += c ushr 24; acc[o + 1] += (c shr 16) and 0xFF; acc[o + 2] += (c shr 8) and 0xFF; acc[o + 3] += c and 0xFF
                }
            }
            for (x in 0 until tw) {
                val o = x * 4
                px[ty * tw + x] = ((acc[o] / 4) shl 24) or ((acc[o + 1] / 4) shl 16) or ((acc[o + 2] / 4) shl 8) or (acc[o + 3] / 4)
            }
        }
        return Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
    }

    fun removeRecent(uri: Uri) { recentFiles.remove(uri); _state.update { it.copy(recent = recentFiles.list()) } }
    fun loadRecentThumb(e: RecentFiles.Entry): Bitmap? = recentFiles.loadThumb(e)
    fun showStartScreen(show: Boolean) = _state.update { it.copy(showStart = show, recent = recentFiles.list()) }

    /** Datei platzieren wie Photoshop: als eingebettetes Smartobjekt, zu große Bilder eingepasst. */
    fun placeAsLayer(uri: Uri) = withEditor { ed ->
        busy(true)
        try {
            val (name, grid) = importImage(ed, uri)
            ed.placeSmartObject(name, grid)
            fullRefresh()
        } finally {
            busy(false)
        }
    }

    /** Smartobjekt [id]: Inhalt durch die Datei [uri] ersetzen (Lage, Smartfilter und Ebenenstil bleiben). */
    fun replaceSmartContents(id: Int, uri: Uri) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? SmartLayer ?: return@withEditor
        busy(true)
        try {
            val (_, grid) = importImage(ed, uri)
            ed.replaceSmartContents(l, grid)
            fullRefresh()
        } catch (e: Exception) {
            message(tr("Datei lässt sich nicht öffnen: {0}", e.message ?: e.javaClass.simpleName))
        } finally {
            busy(false)
        }
    }

    /** Smartobjekt [id]: Inhalt (ohne Transformation und Smartfilter) als PSD nach [uri] speichern. */
    fun exportSmartContents(id: Int, uri: Uri) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? SmartLayer ?: return@withEditor
        busy(true)
        try {
            val out = ed.editableContents(l)
            val app = getApplication<Application>()
            ImageIO.savePsd(app.contentResolver, uri, out, java.io.File(app.cacheDir, "psd"))
            message(tr("Inhalt exportiert: {0}", ImageIO.displayName(app.contentResolver, uri)))
        } catch (e: Exception) {
            message(tr("Export fehlgeschlagen") + ": " + (e.message ?: e.javaClass.simpleName))
        } finally {
            busy(false)
        }
    }

    fun duplicateSmartObject(id: Int) = withEditor { ed ->
        (ed.doc.findLayer(id) as? SmartLayer)?.let { ed.duplicateSmartObject(it) }
        fullRefresh()
    }

    fun convertSmartToLayers(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? SmartLayer ?: return@withEditor
        if (!ed.convertSmartToLayers(l)) message(tr("Nur möglich, solange das Smartobjekt unverzerrt in Originalgröße liegt und keine Smartfilter hat – sonst Rastern."))
        fullRefresh()
    }

    fun resetSmartTransform(id: Int) = withEditor { ed ->
        (ed.doc.findLayer(id) as? SmartLayer)?.let { ed.resetSmartTransform(it) }
        fullRefresh()
    }

    /** Bild aus [uri] (Name, Pixel) in das Dokumentprofil umgerechnet. */
    private fun importImage(ed: Editor, uri: Uri): Pair<String, TileGrid> {
        val cr = getApplication<Application>().contentResolver
        val name = ImageIO.displayName(cr, uri).substringBeforeLast('.')
        val (grid, profile) = ImageIO.readAsGrid(cr, uri, getApplication<Application>().cacheDir, settings.value.workingRgb.profile)
        // Wie Photoshop: platzierte Bilder in das Dokumentprofil umrechnen
        de.photographics.core.color.ColorTransform.rgb(profile, ed.doc.colorProfile, settings.value.conversionIntent, settings.value.conversionBpc)?.let { conv ->
            val e = grid.extent; val row = IntArray(e.width)
            for (y in e.top until e.bottom) {
                val r = IntRect(e.left, y, e.right, y + 1)
                grid.readRect(r, row)
                for (i in row.indices) { val c = row[i]; if ((c ushr 24) != 0) row[i] = (c and 0xFF000000.toInt()) or conv.map(c and 0xFFFFFF) }
                grid.writeRect(r, row)
            }
        }
        return name to grid
    }

    /** Formate, in die Strg+S direkt zurückspeichern kann (mit Ebenen, verlustfrei). */
    enum class SaveFormat {
        PSD, TIFF, XCF;
        companion object {
            fun of(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
                "psd", "psb" -> PSD; "tif", "tiff" -> TIFF; "xcf" -> XCF; else -> null
            }
        }
    }

    /** Datei, in die Strg+S speichert (geöffnet mit Schreibrecht oder zuletzt gespeichert). */
    @Volatile private var docTarget: Pair<Uri, SaveFormat>? = null
    /** Datei, aus der das Dokument stammt (auch ohne Schreibrecht) – erkennt bereits geöffnete Dateien. */
    @Volatile private var docSource: Uri? = null

    /**
     * Strg+S: in die Datei des Dokuments speichern. false = kein Ziel (Aufrufer startet „Speichern unter“).
     * [then] läuft nach erfolgreichem Speichern auf dem Hauptthread.
     */
    fun save(then: (() -> Unit)? = null): Boolean {
        if (parents.isNotEmpty()) { applySmartContents(then); return true }
        val (uri, fmt) = docTarget ?: return false
        writeDocument(uri, fmt, inPlace = true, then = then)
        return true
    }

    fun savePsd(uri: Uri, then: (() -> Unit)? = null) = writeDocument(uri, SaveFormat.PSD, inPlace = false, then = then)
    fun saveXcf(uri: Uri, then: (() -> Unit)? = null) = writeDocument(uri, SaveFormat.XCF, inPlace = false, then = then)
    fun saveTiff(uri: Uri, then: (() -> Unit)? = null) = writeDocument(uri, SaveFormat.TIFF, inPlace = false, then = then)

    private fun writeDocument(uri: Uri, fmt: SaveFormat, inPlace: Boolean, then: (() -> Unit)?) = withEditor { ed ->
        settleFloating(ed, commit = true)
        busy(true)
        try {
            val app = getApplication<Application>()
            val cr = app.contentResolver
            val s = settings.value
            var warnings = emptyList<String>()
            // In die eigene Datei erst vollständig in eine temporäre Datei schreiben: bricht das
            // Schreiben ab, bleibt das Original unversehrt
            val tmp = if (inPlace) java.io.File(app.cacheDir, "save-inplace.tmp") else null
            val target: Uri = tmp?.let { Uri.fromFile(it) } ?: uri
            when (fmt) {
                SaveFormat.PSD -> ImageIO.savePsd(cr, target, ed.doc, java.io.File(app.cacheDir, "psd-write"))
                SaveFormat.XCF -> warnings = ImageIO.saveXcf(cr, target, ed.doc, java.io.File(app.cacheDir, "xcf-write"))
                SaveFormat.TIFF -> ImageIO.saveTiff(cr, target, ed.doc, java.io.File(app.cacheDir, "tiff-write"), s.tiffCompression, s.tiffLayers)
            }
            if (tmp != null) try {
                (cr.openOutputStream(uri, "wt") ?: throw java.io.IOException(tr("Speichern nicht möglich"))).use { out ->
                    tmp.inputStream().use { it.copyTo(out, 1 shl 16) }
                }
            } finally { tmp.delete() }
            // Gespeicherter Stand, neuer Name, künftiges Ziel für Strg+S
            ed.history.markSaved()
            dropAutosave()
            val name = ImageIO.displayName(cr, uri)
            docTarget = uri to fmt; docSource = uri
            runCatching { cr.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            _state.update { it.copy(fileName = name, saveTarget = name) }
            refreshLayers()
            runCatching { addRecent(uri, name, ed.doc) }
            val msg = when (fmt) {
                SaveFormat.PSD -> tr("Als PSD gespeichert.")
                SaveFormat.XCF -> tr("Als GIMP-Datei gespeichert.")
                SaveFormat.TIFF -> tr("Als TIFF gespeichert ({0}{1}).", tr(s.tiffCompression.label), if (s.tiffLayers) tr(", mit Ebenen") else "")
            }
            if (warnings.isEmpty()) message(msg) else _state.update { it.copy(warnings = listOf(msg) + warnings) }
            then?.let { viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) { it() } }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            message(tr("Speichern fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName))
        } finally {
            busy(false)
        }
    }

    /** Ausstehende Exportoptionen (aus dem Dialog „Exportieren als“): Format, Größe, Qualität, sRGB. */
    var pendingExport: ExportPreset? = null

    /** Aktuelles Dokument in die gewählte Datei exportieren (Einstellungen aus [pendingExport]). */
    fun export(uri: Uri) = withEditor { ed ->
        settleFloating(ed, commit = true)
        val spec = pendingExport ?: settings.value.exportSpec
        busy(true)
        try {
            val (w, h) = spec.size(ed.doc.width, ed.doc.height)
            ImageIO.export(getApplication<Application>().contentResolver, uri, ed.doc, spec.format, spec.srgb, spec.quality, w, h)
            val profileNote = if (spec.srgb || ed.doc.colorProfile.bytes.contentEquals(IccProfiles.sRGB.bytes)) "sRGB" else tr("Profil „{0}“ eingebettet", ed.doc.colorProfile.description)
            message(tr("Exportiert als {0} ({1}).", spec.format.label, profileNote))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            message(tr("Export fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName))
        } finally {
            busy(false)
        }
    }

    /** Dateiname ohne Endung für den Export (Reitername, Zusatz der Vorgabe). */
    private fun exportBaseName(name: String) = name.substringBeforeLast('.').ifBlank { tr("Unbenannt") }

    /**
     * Mehrere geöffnete Dokumente ([ids], Reihenfolge der Reiter) mit [spec] in den Ordner [tree]
     * exportieren (Photoshop: Exportieren als mit mehreren Zeichenflächen/Dokumenten).
     */
    fun exportTabs(tree: Uri, ids: List<Int>, spec: ExportPreset) = onEngine {
        val cr = getApplication<Application>().contentResolver
        editor?.let { settleFloating(it, commit = true) }
        val dir = runCatching {
            android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        }.getOrNull() ?: run { message(tr("Der Ordner ist nicht verfügbar.")); return@onEngine }
        val chosen = tabs.filter { it.id in ids }
        busy(true)
        var done = 0
        val failed = mutableListOf<String>()
        try {
            for ((k, t) in chosen.withIndex()) {
                val active = t === activeTab
                val doc = (if (active) (parents.firstOrNull()?.editor ?: editor) else (t.parents.firstOrNull()?.editor ?: t.editor))?.doc ?: continue
                val name = if (active) (parents.firstOrNull()?.name ?: _state.value.fileName) else (t.parents.firstOrNull()?.name ?: t.fileName)
                _state.update { it.copy(progress = k / chosen.size.toFloat(), progressLabel = tr("Exportieren: {0}", name)) }
                try {
                    val file = exportBaseName(name) + spec.suffix + "." + spec.format.ext
                    val uri = android.provider.DocumentsContract.createDocument(cr, dir, spec.format.mime, file)
                        ?: throw java.io.IOException(tr("Export nicht möglich"))
                    val (w, h) = spec.size(doc.width, doc.height)
                    ImageIO.export(cr, uri, doc, spec.format, spec.srgb, spec.quality, w, h)
                    done++
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    android.util.Log.w("photographics", "Export von $name fehlgeschlagen", e)
                    failed += name
                }
            }
        } finally {
            _state.update { it.copy(progress = null, progressLabel = null) }
            busy(false)
        }
        message(if (failed.isEmpty()) tr("{0} Bilder exportiert.", done) else tr("{0} Bilder exportiert, fehlgeschlagen: {1}", done, failed.joinToString()))
    }

    /** Kleine Vorschaubilder der geöffneten Dokumente (für die Bildleiste beim Export). */
    /** Hauptdokument eines Reiters (bei geöffnetem Smartobjekt-Inhalt das äußere). */
    private fun tabDoc(t: DocTab): Document? =
        (if (t === activeTab) (parents.firstOrNull()?.editor ?: editor) else (t.parents.firstOrNull()?.editor ?: t.editor))?.doc

    /** Vorschaubilder aller Reiter ([size] = lange Kante; Bildleiste 192, Druckvorschau größer). */
    fun requestTabThumbs(size: Int = 192) = onEngine {
        val out = HashMap<Int, ImageBitmap>()
        for (t in tabs) {
            val doc = tabDoc(t) ?: continue
            val k = size.toDouble() / maxOf(doc.width, doc.height)
            val w = maxOf(1, (doc.width * k).toInt()); val h = maxOf(1, (doc.height * k).toInt())
            runCatching {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                de.photographics.core.render.ExportRender.bands(doc, w, h, toSrgb = true, onWhite = false) { r, px -> bmp.setPixels(px, 0, r.width, 0, r.top, r.width, r.height) }
                out[t.id] = bmp.asImageBitmap()
            }.onFailure { android.util.Log.w("photographics", "Vorschaubild für Reiter ${t.id}", it) }
        }
        _state.update { it.copy(tabThumbs = out) }
    }

    private fun busy(b: Boolean) = _state.update { it.copy(busy = b) }

    private companion object {
        const val AUTOSAVE_IDLE_MS = 120_000L
        const val AUTO_SNAPSHOT_MAX_PIXELS = 16_000_000L
    }

    private fun withEditor(block: suspend (Editor) -> Unit) = onEngine { editor?.let { block(it) } }

    // ---------------------------------------------------------------- Automatische Sicherung

    /** [Editor.history].changeCount beim letzten Sichern (-1 = nichts gesichert). */
    private var autosavedAt = -1L
    private var autosaveJob: Job? = null
    private var autosaveScheduledFor = -1L

    /** Nach einer Änderung: sichern, wenn zwei Minuten lang nichts mehr geändert wurde. */
    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            kotlinx.coroutines.delay(AUTOSAVE_IDLE_MS)
            onEngine { autosaveNow() }
        }
    }

    /** App geht in den Hintergrund: jetzt sichern (Android kann sie danach jederzeit beenden). */
    fun onBackground() { autosaveJob?.cancel(); onEngine { autosaveNow() } }

    private fun autosaveNow() {
        // Beim Bearbeiten eines Smartobjekt-Inhalts das eigentliche Dokument sichern
        val ed = parents.firstOrNull()?.editor ?: editor ?: return
        if (recoveryPending) return   // alte Sicherungen noch nicht entschieden: nicht überschreiben
        if (ed.history.atSavedState && floating == null) { dropAutosave(); return }
        if (ed.history.changeCount == autosavedAt) return
        if (stroke != null) { scheduleAutosave(); return }   // mitten im Pinselstrich: später
        val app = getApplication<Application>()
        try {
            val root = parents.firstOrNull()
            val t = if (root != null) root.docTarget else docTarget
            recovery.write(ed.doc, root?.name ?: _state.value.fileName, t?.first?.toString(), t?.second?.name, java.io.File(app.cacheDir, "psd-write"))
            autosavedAt = ed.history.changeCount
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            android.util.Log.w("photographics", "Automatische Sicherung fehlgeschlagen", e)
        } catch (e: OutOfMemoryError) {
            android.util.Log.w("photographics", "Automatische Sicherung: zu wenig Speicher")
        }
    }

    private fun dropAutosave() {
        autosaveJob?.cancel(); autosavedAt = -1
        if (!recoveryPending) recovery.clear()
    }

    /** Sicherungen vom letzten Mal öffnen – je eine als ungespeichertes Dokument (eigener Reiter) mit altem Namen und Speicherziel. */
    fun restoreRecovery() = onEngine {
        val found = foundRecoveries
        if (found.isEmpty()) return@onEngine
        foundRecoveries = emptyList()
        _state.update { it.copy(recoveries = emptyList()) }
        busy(true)
        val app = getApplication<Application>()
        var restored = 0
        try {
            for ((r, info) in found) {
                val doc = try {
                    val buf = java.io.RandomAccessFile(r.file, "r").use { f -> f.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, f.length()) }
                    de.photographics.core.psd.PsdReader.read(buf, settings.value.workingRgb.profile)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    r.delete()   // unlesbare Sicherung: verwerfen (sonst käme die Frage bei jedem Start)
                    message(tr("Die Sicherung konnte nicht gelesen werden: {0}", e.message ?: e.javaClass.simpleName))
                    continue
                }
                try {
                    // Speicherziel nur, wenn das Schreibrecht noch besteht
                    val target = info.target?.let { Uri.parse(it) }?.takeIf { u -> app.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } }
                    prepareTab()
                    // Die vorhandene Sicherung gehört ab jetzt zu diesem Reiter
                    recovery.delete(); recovery = r; activeTab.recovery = r
                    docTarget = target?.let { u -> runCatching { SaveFormat.valueOf(info.format ?: "") }.getOrNull()?.let { u to it } }
                    docSource = info.target?.let { Uri.parse(it) }
                    setDocument(doc, info.name, emptyList())
                    editor?.history?.markUnsaved()
                    autosavedAt = editor?.history?.changeCount ?: -1   // die Sicherung entspricht genau diesem Stand
                    rebuildProof()
                    _state.update { it.copy(saveTarget = docTarget?.let { info.name }, showStart = false) }
                    refreshLayers()
                    restored++
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // Sicherung bleibt erhalten (nächster Start fragt erneut)
                    android.util.Log.w("photographics", "Wiederherstellen fehlgeschlagen", e)
                    message(tr("Wiederherstellen fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName))
                }
            }
        } finally {
            busy(false)
            publishTabs()
        }
        if (restored > 0) message(tr("Wiederhergestellt – noch nicht gespeichert."))
    }

    fun discardRecovery() = onEngine {
        foundRecoveries.forEach { it.first.delete() }
        foundRecoveries = emptyList()
        _state.update { it.copy(recoveries = emptyList()) }
    }

    private fun setDocument(doc: Document, name: String, warnings: List<String>, autoSnapshot: Boolean = true) {
        // Neues Dokument während „Inhalt bearbeiten“: zurück zum eigentlichen Editor
        if (parents.isNotEmpty()) { editor = parents.first().editor; parents.clear(); _state.update { it.copy(editingContentsOf = null) } }
        val ed = editor
        if (ed == null) editor = Editor(doc).also { e ->
            // Arbeitsvolume für ausgelagerte Verlaufsschritte (wie bei Photoshop)
            e.history.scratch = de.photographics.core.history.ScratchDisk(java.io.File(getApplication<Application>().cacheDir, "scratch-${activeTab.id}"))
        } else ed.replaceDocument(doc)
        resetTransient()
        // Anzeige-Bitmap auf max. ~4096 px Kantenlänge begrenzen
        displayScale = 1
        while (max(doc.width, doc.height) / displayScale > 4096) displayScale *= 2
        val bw = (doc.width + displayScale - 1) / displayScale
        val bh = (doc.height + displayScale - 1) / displayScale
        val bmp = TiledBitmap(bw, bh)
        bitmap = bmp
        resetDetail()
        _state.update {
            it.copy(
                hasDocument = true, docWidth = doc.width, docHeight = doc.height, fileName = name,
                bitmap = bmp, displayScale = displayScale, warnings = warnings, cropRect = null,
                cloneSource = null, paintTarget = PaintTarget.PIXELS, filterActive = null,
                textEdit = null, transform = null, adjustEdit = null, docDpi = doc.dpi, comparing = null,
            )
        }
        fullRefresh()
        // „Geöffnet“ für Vorher/Nachher (wie Photoshops erster Schnappschuss); bei sehr großen Bildern
        // nicht automatisch – das zusammengefügte Bild kostet so viel Speicher wie eine Ebene
        if (autoSnapshot && doc.width.toLong() * doc.height <= AUTO_SNAPSHOT_MAX_PIXELS) {
            runCatching { editor?.takeSnapshot(tr("Geöffnet"), auto = true) }
                .onFailure { android.util.Log.w("photographics", "Schnappschuss „Geöffnet“", it) }
            refreshLayers()
        }
    }

    private fun resetTransient() {
        thumbs.clear(); maskThumbs.clear()
        stroke = null; cloneOffset = null; filterTx = null; floating = null; moveLayer = null
        smartEdit = null; galleryTarget = null
        clearPreview()
    }

    // ---------------------------------------------------------------- Inhalt bearbeiten (Smartobjekt)

    /** Dokument, aus dem „Inhalt bearbeiten“ geöffnet wurde (Stapel: Smartobjekte in Smartobjekten). */
    private class ParentDoc(val editor: Editor, val name: String, val docTarget: Pair<Uri, SaveFormat>?, val saveTarget: String?, @Volatile var layerId: Int)

    /** Smartobjekt [id]: seinen Inhalt an Stelle des Dokuments bearbeiten (Photoshop: „Inhalt bearbeiten“). */
    fun editSmartContents(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? SmartLayer ?: return@withEditor
        endTransientEdits(ed)
        val contents = ed.editableContents(l)
        val s = _state.value
        parents += ParentDoc(ed, s.fileName, docTarget, s.saveTarget, l.id)
        docTarget = null
        editor = Editor(contents).also { e ->
            e.history.scratch = de.photographics.core.history.ScratchDisk(java.io.File(getApplication<Application>().cacheDir, "scratch-${activeTab.id}-inhalt-${parents.size}"))
        }
        resetTransient()
        _state.update { it.copy(fileName = l.name + ".psb", saveTarget = null, editingContentsOf = s.fileName, paintTarget = PaintTarget.PIXELS,
            textEdit = null, transform = null, adjustEdit = null, filterActive = null, cropRect = null) }
        setDocumentKeepHistory(contents)
        refreshLayers()
    }

    /** Engine: laufende Vorschauen/Transformationen beenden, bevor das Dokument gewechselt wird. */
    private suspend fun endTransientEdits(ed: Editor) {
        stroke?.let { ed.endStroke(it) }; stroke = null
        settleFloating(ed, commit = true)
    }

    /** „Inhalt bearbeiten“: den bearbeiteten Inhalt in das Smartobjekt übernehmen (Strg+S), Fenster bleibt offen. */
    fun applySmartContents(then: (() -> Unit)? = null) = withEditor { ed -> applyContentsNow(ed); then?.let { withContext(kotlinx.coroutines.Dispatchers.Main) { it() } } }

    private suspend fun applyContentsNow(ed: Editor) {
        settleFloating(ed, commit = true)
        val p = parents.lastOrNull() ?: return
        val l = p.editor.doc.findLayer(p.layerId) as? SmartLayer ?: run { message(tr("Das Smartobjekt gibt es nicht mehr.")); return }
        busy(true)
        try {
            p.layerId = p.editor.updateSmartContents(l, ed.doc).id
            ed.history.markSaved()
            message(tr("Inhalt in das Smartobjekt übernommen."))
        } finally { busy(false) }
        refreshLayers()
    }

    /** „Inhalt bearbeiten“ beenden: mit [apply] vorher übernehmen, sonst Änderungen verwerfen. */
    fun closeSmartContents(apply: Boolean) = withEditor { ed ->
        val p = parents.lastOrNull() ?: return@withEditor
        endTransientEdits(ed)
        if (apply && !ed.history.atSavedState) applyContentsNow(ed)
        ed.history.clear()
        parents.removeAt(parents.size - 1)
        editor = p.editor
        docTarget = p.docTarget
        resetTransient()
        _state.update { it.copy(fileName = p.name, saveTarget = p.saveTarget, editingContentsOf = parents.lastOrNull()?.name,
            paintTarget = PaintTarget.PIXELS, textEdit = null, transform = null, adjustEdit = null, filterActive = null, cropRect = null) }
        p.editor.doc.findLayer(p.layerId)?.let { p.editor.setActive(it) }
        setDocumentKeepHistory(p.editor.doc)
        refreshLayers()
    }

    // ---------------------------------------------------------------- Reiter (mehrere Dokumente)

    /**
     * Engine: Reiter für ein neues Dokument bereitstellen – den unberührten Platzhalter (leeres Dokument
     * beim Start) wiederverwenden, sonst den aktiven ablegen und einen neuen anlegen.
     */
    private fun prepareTab(placeholder: Boolean = false) {
        val cur = activeTab
        val untouched = cur.placeholder && (editor?.history?.let { it.changeCount == 0L || it.atSavedState && !it.canUndo } ?: true) && parents.isEmpty()
        if (untouched) { cur.placeholder = placeholder; return }
        editor?.let { ed -> runCatching { kotlinx.coroutines.runBlocking { endTransientEdits(ed) } } }
        autosaveNow()
        stashTab(cur)
        val t = DocTab(nextTabId++, placeholder).also { it.recovery = newRecovery() }
        tabs.add(tabs.indexOf(cur) + 1, t)
        activeTab = t
        editor = null; docTarget = null; docSource = null; parents.clear()
        recovery = t.recovery; autosavedAt = -1
        resetTransient()
        _state.update { it.copy(editingContentsOf = null, activeTabId = t.id) }
    }

    private fun stashTab(t: DocTab) {
        val s = _state.value
        t.editor = editor; t.docTarget = docTarget; t.docSource = docSource; t.parents = parents.toList()
        t.fileName = s.fileName; t.saveTarget = s.saveTarget; t.editingContentsOf = s.editingContentsOf
        t.unsaved = s.unsaved; t.autosavedAt = autosavedAt; t.recovery = recovery
    }

    private fun loadTab(t: DocTab) {
        activeTab = t
        editor = t.editor; docTarget = t.docTarget; docSource = t.docSource
        parents.clear(); parents.addAll(t.parents)
        recovery = t.recovery; autosavedAt = t.autosavedAt
        t.editor = null; t.parents = emptyList()   // gehört jetzt den aktiven Feldern
        val doc = editor?.doc ?: return
        resetTransient()
        _state.update {
            it.copy(fileName = t.fileName, saveTarget = t.saveTarget, editingContentsOf = t.editingContentsOf, activeTabId = t.id,
                hasDocument = true, docDpi = doc.dpi, paintTarget = PaintTarget.PIXELS, textEdit = null, transform = null,
                adjustEdit = null, filterActive = null, cropRect = null, cloneSource = null)
        }
        rebuildProof()
        refreshLayers()
    }

    private fun activateTab(t: DocTab) {
        if (t === activeTab) return
        editor?.let { ed -> kotlinx.coroutines.runBlocking { endTransientEdits(ed) } }
        autosaveNow()   // der abgelegte Reiter ändert sich nicht mehr – seine Sicherung ist damit aktuell
        stashTab(activeTab)
        loadTab(t)
        publishTabs()
    }

    private fun publishTabs() {
        val s = _state.value
        _state.update {
            it.copy(activeTabId = activeTab.id, tabs = tabs.map { t ->
                val d = tabDoc(t)
                if (t === activeTab) TabInfo(t.id, s.fileName, s.unsaved, d?.width ?: 0, d?.height ?: 0, d?.dpi ?: 72f)
                else TabInfo(t.id, t.fileName, t.unsaved, d?.width ?: 0, d?.height ?: 0, d?.dpi ?: 72f)
            })
        }
    }

    /** Laufende Bearbeitung, die vor einem Reiterwechsel abgeschlossen sein muss (null = keine). */
    private fun busyEditing(): Boolean {
        val s = _state.value
        return s.transform != null || s.textEdit != null || s.adjustEdit != null || s.cropRect != null || s.filterActive != null
    }

    /** Zu Reiter [id] wechseln. */
    fun switchTab(id: Int) = onEngine {
        val t = tabs.firstOrNull { it.id == id } ?: return@onEngine
        if (t === activeTab) return@onEngine
        if (busyEditing()) { message(tr("Erst die laufende Bearbeitung abschließen oder abbrechen.")); return@onEngine }
        activateTab(t)
    }

    /** Nächster ([step] = 1) bzw. vorheriger (-1) Reiter, ringsum. */
    fun cycleTab(step: Int) = onEngine {
        if (tabs.size < 2) return@onEngine
        if (busyEditing()) { message(tr("Erst die laufende Bearbeitung abschließen oder abbrechen.")); return@onEngine }
        val i = tabs.indexOf(activeTab)
        activateTab(tabs[(i + step + tabs.size) % tabs.size])
    }

    /** Reiter [id] schließen (ohne Nachfrage – das erledigt die Oberfläche). Der letzte führt zum Startbildschirm. */
    fun closeTab(id: Int) = onEngine {
        val t = tabs.firstOrNull { it.id == id } ?: return@onEngine
        if (t === activeTab) {
            editor?.let { ed -> endTransientEdits(ed) }
            val i = tabs.indexOf(t)
            tabs.remove(t)
            disposeEditors(editor, parents.map { it.editor })
            recovery.delete()
            editor = null; parents.clear(); docTarget = null
            val next = tabs.getOrNull(i) ?: tabs.getOrNull(i - 1)
            if (next != null) {
                loadTab(next)
                publishTabs()
            } else {
                // Letzter Reiter: neues leeres Platzhalter-Dokument, Startbildschirm
                activeTab = DocTab(nextTabId++, placeholder = true).also { n -> n.recovery = newRecovery(); tabs += n }
                recovery = activeTab.recovery; autosavedAt = -1
                _state.update { it.copy(editingContentsOf = null, showStart = true, recent = recentFiles.list()) }
                newDocument(2000, 1500, transparent = false, showEditor = false)
            }
        } else {
            tabs.remove(t)
            disposeEditors(t.editor, t.parents.map { it.editor })
            t.editor = null; t.parents = emptyList()
            t.recovery.delete()
            publishTabs()
        }
        System.gc()
    }

    private fun disposeEditors(main: Editor?, more: List<Editor>) {
        for (e in listOfNotNull(main) + more) runCatching { e.history.clear() }
    }

    // ---------------------------------------------------------------- Rendern

    /** Überträgt einen gerenderten Streifen (Dokumentkoordinaten) in die Anzeige-Bitmap, ggf. verkleinert. */
    /** [ox]/[oy]: Lage der Bitmap in Anzeigepixeln (Detailausschnitt), sonst 0. */
    private fun blitBand(bmp: TiledBitmap, r: IntRect, s: Int, px: IntArray, ox: Int = 0, oy: Int = 0) {
        applyProof(px)
        if (s == 1) {
            bmp.setPixels(px, 0, r.width, r.left - ox, r.top - oy, r.width, r.height)
            return
        }
        val ow = (r.width + s - 1) / s; val oh = (r.height + s - 1) / s
        val out = IntArray(ow * oh)
        for (oy in 0 until oh) for (ox in 0 until ow) {
            var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
            for (yy in oy * s until minOf(r.height, oy * s + s)) for (xx in ox * s until minOf(r.width, ox * s + s)) {
                val c = px[yy * r.width + xx]
                val ca = c ushr 24
                a += ca; rr += ((c shr 16) and 0xFF) * ca; g += ((c shr 8) and 0xFF) * ca; b += (c and 0xFF) * ca; n++
            }
            out[oy * ow + ox] = if (a == 0) 0 else ((a / n) shl 24) or ((rr / a) shl 16) or ((g / a) shl 8) or (b / a)
        }
        val ox0 = r.left / s - ox; val oy0 = r.top / s - oy
        val cw = minOf(ow, bmp.width - ox0); val ch = minOf(oh, bmp.height - oy0)
        if (cw > 0 && ch > 0) bmp.setPixels(out, 0, ow, ox0, oy0, cw, ch)
    }

    /**
     * Engine: Bereich [r] (Dokument) der Anzeige-Bitmap [bmp] (Maßstab [s], Ursprung [ox]/[oy] in
     * Pixeln der Bitmap) von der Grafikkarte. false: die Grafikkarte kann es nicht – dann der Prozessor.
     */
    private fun gpuToBitmap(doc: de.photographics.core.doc.Document, bmp: TiledBitmap, r: IntRect, s: Int, ox: Int = 0, oy: Int = 0): Boolean {
        val out = (if (s == 1) r else IntRect(r.left / s, r.top / s, (r.right + s - 1) / s, (r.bottom + s - 1) / s))
            .intersect(IntRect(ox, oy, ox + bmp.width, oy + bmp.height))
        if (out.isEmpty) return true
        val px = gpu.render(doc, out, s) ?: return false
        applyProof(px)
        bmp.setPixels(px, 0, out.width, out.left - ox, out.top - oy, out.width, out.height)
        return true
    }

    /** Rendert sofort (nur auf dem Engine-Thread aufrufen). */
    private fun renderNow(rect: IntRect?, notify: Boolean = true, withDetail: Boolean = true) {
        dropLiveBelow()
        if (notify) dropGpu()
        val ed = editor ?: return
        val bmp = bitmap ?: return
        val doc = ed.doc
        val s = displayScale
        var r = (rect ?: doc.bounds).intersect(doc.bounds)
        if (r.isEmpty) return
        if (s > 1) {
            r = IntRect(r.left / s * s, r.top / s * s, minOf(doc.width, (r.right + s - 1) / s * s), minOf(doc.height, (r.bottom + s - 1) / s * s))
        }
        val t0 = System.nanoTime()
        // Streifenweise rendern (Höhe ein Vielfaches des Anzeigemaßstabs): nie ein Puffer in Dokumentgröße
        val cache = strokeCache
        if (cache == null && gpuToBitmap(doc, bmp, r, s)) {
            // Grafikkarte: der ganze Bereich in einem Durchgang
        } else if (cache != null || r.width.toLong() * r.height < 500_000) {
            // Kleine Bereiche und Pinselstriche (Render-Cache ist nicht threadsicher) direkt
            val bandH = maxOf(s, (RENDER_BAND_PIXELS / maxOf(1, r.width)) / s * s)
            var y0 = r.top
            while (y0 < r.bottom) {
                val band = IntRect(r.left, y0, r.right, minOf(r.bottom, y0 + bandH))
                blitBand(bmp, band, s, cache?.renderArgb(band) ?: Compositor.renderArgb(doc, band))
                y0 = band.bottom
            }
        } else if (s > 1) {
            // Verkleinerte Anzeige: direkt in Anzeigeauflösung aus den Mipmaps der Ebenen komponieren
            // (statt in voller Auflösung zu rechnen und danach zu verkleinern), auf allen Kernen
            val out = IntRect(r.left / s, r.top / s, minOf(bmp.width, (r.right + s - 1) / s), minOf(bmp.height, (r.bottom + s - 1) / s))
            Compositor.prepare(doc, s, out)
            val bandH = maxOf(1, 65_536 / maxOf(1, out.width))
            val count = (out.height + bandH - 1) / bandH
            de.photographics.core.image.Parallel.bands(count, out.width.toLong() * bandH * 40, compute = { i ->
                val band = IntRect(out.left, out.top + i * bandH, out.right, minOf(out.bottom, out.top + (i + 1) * bandH))
                band to Compositor.renderArgbSampled(doc, band, s)
            }, consume = { _, (band, px) ->
                applyProof(px)
                bmp.setPixels(px, 0, band.width, band.left, band.top, band.width, band.height)
            })
        } else {
            // Große Bereiche auf allen Kernen
            Compositor.prepare(doc, 1, r)
            val bandH = maxOf(s, (65_536 / maxOf(1, r.width) + s - 1) / s * s)
            val count = (r.height + bandH - 1) / bandH
            de.photographics.core.image.Parallel.bands(count, r.width.toLong() * bandH * 40, compute = { i ->
                val band = IntRect(r.left, r.top + i * bandH, r.right, minOf(r.bottom, r.top + (i + 1) * bandH))
                band to Compositor.renderArgb(doc, band)
            }, consume = { _, (band, px) -> blitBand(bmp, band, s, px) })
        }
        if (withDetail) renderDetail(r)
        if (BuildConfig.DEBUG) android.util.Log.d("PG-Render", "${r.width}x${r.height} ${(System.nanoTime() - t0) / 1_000_000} ms cache=${strokeCache != null}")
        // Ganzes Bild in voller Qualität: eine laufende Vorschau ist damit überholt
        if (notify && _state.value.previewBitmap != null && r == doc.bounds) clearPreview()
        if (notify) bumpRender()
    }

    /**
     * Fasst mehrere Änderungen zu einem Render-Durchlauf zusammen. [live]: Vorschau erlaubt;
     * [layer]: nur diese Ebene hat sich geändert (die Ebenen darunter werden zwischengespeichert).
     */
    private fun requestRender(rect: IntRect?, live: Boolean = false, layer: Layer? = null) {
        val first = !renderQueued
        pendingDirty = if (rect == null) (editor?.doc?.bounds ?: IntRect.EMPTY) else pendingDirty.union(rect)
        pendingLiveLayer = if (first || pendingLiveLayer === layer) layer else null
        if (renderQueued) return
        renderQueued = true
        viewModelScope.launch(engine) {
            renderQueued = false
            val r = pendingDirty
            val l = pendingLiveLayer
            pendingDirty = IntRect.EMPTY; pendingLiveLayer = null
            if (live) renderLive(r, l) else renderNow(r)
        }
    }

    // ---------------------------------------------------------------- Einstellungen & Farbproof

    fun updateSettings(f: (AppSettings) -> AppSettings) {
        val old = settings.value
        settingsStore.update(f)
        val s = settings.value
        if (s.gpuCompose != old.gpuCompose) {
            gpu.enabled = s.gpuCompose
            onEngine { if (!s.gpuCompose) gpu.close(); renderNow(null) }
        }
        if (s.proofCondition != old.proofCondition || s.proofSimulatePaper != old.proofSimulatePaper || s.gamutWarningColor != old.gamutWarningColor ||
            s.proofIcc != old.proofIcc || s.proofIntent != old.proofIntent || s.proofBpc != old.proofBpc
        ) {
            rebuildProof()
        }
    }

    @Volatile private var proof: SoftProof? = null
    /** Dokumentprofil → Bildschirm (null = Dokument ist sRGB). */
    @Volatile private var displayProof: SoftProof? = null
    private val proofCache = object : LinkedHashMap<String, SoftProof>(4, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, SoftProof>?) = size > 4
    }

    fun toggleProof() { _state.update { it.copy(proofOn = !it.proofOn) }; rebuildProof() }
    fun toggleGamutWarning() { _state.update { it.copy(gamutWarning = !it.gamutWarning) }; rebuildProof() }

    private fun rebuildProof() = onEngine {
        val st = _state.value; val s = settings.value
        val docProfile = editor?.doc?.colorProfile ?: IccProfiles.sRGB
        val docKey = docProfile.bytes.contentHashCode()
        val isSrgb = docProfile.bytes.contentEquals(IccProfiles.sRGB.bytes)
        displayProof = if (isSrgb) null else proofCache.getOrPut("display:$docKey") { SoftProof.display(docProfile) }
        val icc = s.proofIcc?.let { iccProfile(it) }
        proof = when {
            !st.proofOn && !st.gamutWarning -> null
            icc != null -> proofCache.getOrPut("icc:${s.proofIcc}:$docKey:${s.proofIntent}:${s.proofBpc}:${s.proofSimulatePaper}") {
                SoftProof.icc(docProfile, icc, s.proofIntent, s.proofBpc, s.proofSimulatePaper)
            }
            else -> proofCache.getOrPut("model:${s.proofCondition}:$docKey:${s.proofSimulatePaper}") {
                SoftProof(s.proofCondition, s.proofSimulatePaper, if (isSrgb) null else docProfile)
            }
        }
        _state.update { it.copy(docProfileName = docProfile.description, docProfileIsSrgb = isSrgb, proofLabel = icc?.description ?: s.proofCondition.label) }
        clearPreview()
        renderNow(null)
    }

    /** Proof bzw. Farbumrechnung nur für die Anzeige (Export und Speichern bleiben unverändert). */
    private fun applyProof(px: IntArray) {
        val st = _state.value
        val p = proof
        if (p != null && st.proofOn) {
            p.apply(px, gamutWarning = st.gamutWarning, warnColor = settings.value.gamutWarningColor, transform = true)
            return
        }
        if (p != null && st.gamutWarning) p.apply(px, gamutWarning = true, warnColor = settings.value.gamutWarningColor, transform = false)
        displayProof?.apply(px)
        // Kanäle-Bedienfeld: einen Farbkanal als Graustufen zeigen
        val v = st.channelView
        if (v in 1..3) { val sh = 24 - v * 8; for (k in px.indices) { val c = px[k]; val g = (c shr sh) and 0xFF; px[k] = (c and 0xFF000000.toInt()) or (g shl 16) or (g shl 8) or g } }
    }

    // ---------------------------------------------------------------- ICC-Profile (Bibliothek) und Profilbefehle

    private val iccDir get() = java.io.File(getApplication<Application>().filesDir, "icc")
    private val iccLoaded = HashMap<String, de.photographics.core.color.IccProfile>()

    private fun iccProfile(name: String): de.photographics.core.color.IccProfile? = iccLoaded[name] ?: runCatching {
        de.photographics.core.color.IccProfile(java.io.File(iccDir, name).readBytes()).also { iccLoaded[name] = it }
    }.getOrNull()

    private fun loadIccLibrary() = onEngine {
        val list = (iccDir.listFiles() ?: emptyArray()).sortedBy { it.name.lowercase() }.mapNotNull { f ->
            iccProfile(f.name)?.let { p -> IccEntry(f.name, p.description, p.colorSpace.trim(), p.deviceClass) }
        }
        _state.update { it.copy(iccLibrary = list) }
    }

    /** ICC-Profil (z. B. der Druckerei) in die Bibliothek übernehmen. */
    fun importIcc(uri: Uri) = onEngine {
        val cr = getApplication<Application>().contentResolver
        val name = ImageIO.displayName(cr, uri).replace(Regex("[/\\\\]"), "_")
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@onEngine
        val p = try { de.photographics.core.color.IccProfile(bytes).also { it.toPcs(de.photographics.core.color.RenderingIntent.RELATIVE) } }
            catch (e: Exception) { message(tr("Kein verwendbares ICC-Profil: {0}", e.message)); return@onEngine }
        iccDir.mkdirs()
        java.io.File(iccDir, name).writeBytes(bytes)
        iccLoaded[name] = p
        loadIccLibrary()
        message(tr("Profil „{0}“ ({1}) hinzugefügt.", p.description, p.colorSpace.trim()))
    }

    fun deleteIcc(name: String) = onEngine {
        java.io.File(iccDir, name).delete(); iccLoaded.remove(name)
        if (settings.value.proofIcc == name) updateSettings { it.copy(proofIcc = null) }
        loadIccLibrary()
    }

    /** Ziel für Profil zuweisen/umwandeln: eingebautes Profil oder RGB-Profil aus der Bibliothek. */
    private fun targetProfile(builtin: IccProfiles.Builtin?, libraryName: String?) =
        builtin?.profile ?: libraryName?.let { iccProfile(it) }

    fun assignProfile(builtin: IccProfiles.Builtin?, libraryName: String?) = withEditor { ed ->
        val p = targetProfile(builtin, libraryName)?.takeIf { it.isRgb } ?: run { message(tr("Nur RGB-Profile können zugewiesen werden.")); return@withEditor }
        ed.assignProfile(p)
        rebuildProof()
        message(tr("Profil „{0}“ zugewiesen.", p.description))
    }

    fun convertToProfile(builtin: IccProfiles.Builtin?, libraryName: String?, intent: de.photographics.core.color.RenderingIntent, bpc: Boolean) = withEditor { ed ->
        val p = targetProfile(builtin, libraryName)?.takeIf { it.isRgb } ?: run { message(tr("Nur in RGB-Profile kann umgewandelt werden.")); return@withEditor }
        busy(true)
        try {
            val smart = ed.convertToProfile(p, intent, bpc)
            message(tr("In „{0}“ umgewandelt", p.description) + if (smart > 0) tr(" – {0} Smartobjekt(e) unverändert.", smart) else ".")
        } finally { busy(false) }
        thumbs.clear()
        rebuildProof()
        refreshLayers()
    }

    /** Bild › Modus › Graustufen (Profil Graustufen Gamma 2.2) bzw. RGB-Farbe (Arbeitsfarbraum). */
    fun setGrayscale(gray: Boolean) = withEditor { ed ->
        busy(true)
        try {
            val s = settings.value
            val smart = if (gray) ed.convertToGrayscale(IccProfiles.grayGamma22, s.conversionIntent, s.conversionBpc)
                else ed.convertToRgb(s.workingRgb.profile, s.conversionIntent, s.conversionBpc)
            message((if (gray) tr("In Graustufen umgewandelt") else tr("In RGB-Farbe umgewandelt")) + if (smart > 0) tr(" – {0} Smartobjekt(e) unverändert.", smart) else ".")
        } finally { busy(false) }
        thumbs.clear()
        rebuildProof()
        renderNow(null)
        refreshLayers()
    }

    // ---------------------------------------------------------------- Live-Vorschau

    private var proxyBitmap: TiledBitmap? = null
    private var proxyRegion = IntRect.EMPTY
    private var proxyStep = 1
    private var settleJob: Job? = null
    /** Bereich, der nach der Vorschau noch in voller Qualität gerendert werden muss. */
    private var settleDirty = IntRect.EMPTY

    /**
     * Live-Änderung (Regler, Verschieben, Transformieren): Große Bereiche werden zunächst in
     * reduzierter Auflösung gerendert (≈ 1,5 MP, ein Bruchteil der Rechenzeit), die volle Qualität
     * folgt automatisch kurz nachdem die Änderung zur Ruhe gekommen ist.
     */
    /**
     * Zwischenspeicher während einer Live-Änderung: das fertige Bild aller Ebenen unter der geänderten
     * (ARGB in Vorschaukoordinaten) – pro Bild rechnen dann nur noch die Ebene selbst und die darüber.
     */
    private var liveBelow: IntArray? = null
    private var liveBelowKey: Triple<IntRect, Int, Int>? = null

    /** Jede Änderung außerhalb der Live-Vorschau kann die Ebenen darunter betreffen. */
    private fun dropLiveBelow() { liveBelow = null; liveBelowKey = null }

    private fun renderLive(rect: IntRect?, layer: Layer? = null) {
        val doc = editor?.doc ?: return
        val r = (rect ?: doc.bounds).intersect(doc.bounds)
        if (r.isEmpty) return
        if (layer != null && gpuPreview(doc, layer, r)) return
        // Andere Live-Änderung: eine laufende GPU-Vorschau endet mit der neuen Anzeige
        dropGpu()
        val s = displayScale
        // Kleine Änderungen (z. B. eine Ebene verschieben): direkt in Anzeigeauflösung aus den Mipmaps,
        // nur der betroffene Bereich – kein Umweg über die Vorschau
        // (nicht während einer GPU-Vorschau: die Anzeige darunter ist dann noch nicht nachgeführt)
        if (_state.value.previewBitmap == null && gpuLiveState.value == null && r.width.toLong() * r.height / (s * s) <= LIVE_DIRECT_PIXELS) {
            renderNow(r, withDetail = false); staleDetail(r); return
        }
        staleDetail(r)
        // Vorschau nur für den sichtbaren Ausschnitt (hineingezoomt: kleiner und schärfer), so fein,
        // wie das Pixelbudget erlaubt – aber nie feiner als der Bildschirm
        val running = _state.value.previewBitmap != null
        val region = if (running) proxyRegion else viewVisible.intersect(doc.bounds).takeIf { viewScale > 0f && !it.isEmpty } ?: doc.bounds
        val step = if (running) proxyStep else {
            val budget = kotlin.math.ceil(kotlin.math.sqrt(region.width.toDouble() * region.height / PROXY_PIXELS)).toInt()
            maxOf(1, budget, detailLevel().coerceAtMost(s))
        }
        val ox = region.left / step; val oy = region.top / step
        val pw = (region.right + step - 1) / step - ox; val ph = (region.bottom + step - 1) / step - oy
        // Nicht recyceln: die Oberfläche kann die alte Bitmap noch zeichnen
        val pb = proxyBitmap?.takeIf { it.width == pw && it.height == ph } ?: TiledBitmap(pw, ph).also { proxyBitmap = it }
        proxyRegion = region; proxyStep = step
        val t0 = System.nanoTime()
        // Vorschau läuft schon: nur den betroffenen Teil erneuern; sonst einmal ganz aufbauen
        val area = (if (running) IntRect(r.left / step, r.top / step, (r.right + step - 1) / step, (r.bottom + step - 1) / step)
            else IntRect(ox, oy, ox + pw, oy + ph)).intersect(IntRect(ox, oy, ox + pw, oy + ph))
        if (area.isEmpty) { settleDirty = settleDirty.union(r); scheduleSettle(); return }
        val onGpu = gpu.render(doc, area, step)
        if (onGpu != null) {
            // Grafikkarte: kein Zwischenbild der Ebenen darunter nötig
            applyProof(onGpu)
            pb.setPixels(onGpu, 0, area.width, area.left - ox, area.top - oy, area.width, area.height)
            if (BuildConfig.DEBUG) android.util.Log.d("PG-Render", "Vorschau GPU ${area.width}x${area.height} (1/$step) ${(System.nanoTime() - t0) / 1_000_000} ms")
            settleDirty = settleDirty.union(r)
            DisplayWrites.flush()
            _state.update { it.copy(previewBitmap = pb, previewRect = IntRect(ox * step, oy * step, (ox + pw) * step, (oy + ph) * step)) }; bumpRender()
            scheduleSettle()
            return
        }
        Compositor.prepare(doc, step, area)
        val full = IntRect(ox, oy, ox + pw, oy + ph)
        val from = layer?.let { Compositor.liveSplit(doc, it) } ?: 0
        val key = Triple(region, step, from)
        val below: IntArray? = when {
            from == 0 -> null
            running && liveBelowKey == key -> liveBelow
            else -> {
                // Einmal je Live-Änderung: alles unter der geänderten Ebene für die ganze Vorschau
                val b = IntArray(pw * ph)
                bandsOf(full) { band -> Compositor.renderRangeSampled(doc, band, step, 0, from, null) }.let { run ->
                    run { band, px -> for (y in 0 until band.height) System.arraycopy(px, y * band.width, b, (band.top - oy + y) * pw + band.left - ox, band.width) }
                }
                liveBelow = b; liveBelowKey = key
                b
            }
        }
        val top = doc.root.children.size
        bandsOf(area) { band ->
            if (below != null) Compositor.renderRangeSampled(doc, band, step, from, top, below, pw, ox, oy)
            else Compositor.renderArgbSampled(doc, band, step)
        }.let { run -> run { band, px ->
            applyProof(px)
            pb.setPixels(px, 0, band.width, band.left - ox, band.top - oy, band.width, band.height)
        } }
        if (BuildConfig.DEBUG) android.util.Log.d("PG-Render", "Vorschau ${area.width}x${area.height} (1/$step) ${(System.nanoTime() - t0) / 1_000_000} ms")
        settleDirty = settleDirty.union(r)
        val rect = IntRect(ox * step, oy * step, (ox + pw) * step, (oy + ph) * step)
        DisplayWrites.flush()
        _state.update { it.copy(previewBitmap = pb, previewRect = rect) }; bumpRender()
        scheduleSettle()
    }

    /** Mischmodi, die Android genauso rechnet wie photographics (sonst bliebe ein Sprung nach dem Loslassen). */
    private fun gpuBlendOk(m: de.photographics.core.render.BlendMode) = when (m) {
        de.photographics.core.render.BlendMode.NORMAL -> true
        de.photographics.core.render.BlendMode.MULTIPLY, de.photographics.core.render.BlendMode.SCREEN,
        de.photographics.core.render.BlendMode.DARKEN, de.photographics.core.render.BlendMode.LIGHTEN,
        de.photographics.core.render.BlendMode.DIFFERENCE, de.photographics.core.render.BlendMode.EXCLUSION,
        de.photographics.core.render.BlendMode.OVERLAY, de.photographics.core.render.BlendMode.HARD_LIGHT ->
            android.os.Build.VERSION.SDK_INT >= 29
        else -> false
    }

    /**
     * Kann [l] über die GPU gezeichnet werden? Oberste Ebene ohne Schnittmaske, Maske nur verbunden
     * (bei Smartobjekten keine), darüber nur normale Pixel-, Text- und Smartobjekt-Ebenen – dann ist
     * „darunter + Ebene + darüber“ exakt das Ergebnis des Compositors. Kein Farbproof (nicht linear).
     */
    private fun gpuEligible(doc: de.photographics.core.doc.Document, l: Layer): Boolean {
        if (l !is de.photographics.core.doc.RasterLayer || l.parent != null && l.parent !== doc.root) return false
        if (!l.visible || l.clipped || !gpuBlendOk(l.blendMode) || _state.value.proofOn || _state.value.gamutWarning) return false
        // Dokument nicht in sRGB: die Bitmaps werden einzeln fürs Display umgerechnet – das stimmt nur
        // beim normalen Überblenden (sonst mischte die GPU in einem anderen Farbraum als der Compositor)
        if (displayProof != null && l.blendMode != de.photographics.core.render.BlendMode.NORMAL) return false
        if (l.effects?.visible == true) return false   // Effekte rechnet nur der Compositor
        val m = l.mask
        if (m != null && m.enabled && (l is SmartLayer || !m.linked || m.previewDx != 0 || m.previewDy != 0)) return false
        val kids = doc.root.children
        val i = kids.indexOf(l)
        if (i < 0 || kids.getOrNull(i + 1)?.clipped == true) return false
        for (k in i + 1 until kids.size) {
            val a = kids[k]
            if (!a.visible) continue
            if (a !is de.photographics.core.doc.RasterLayer) return false
            if (!a.clipped && a.blendMode != de.photographics.core.render.BlendMode.NORMAL) return false
        }
        return true
    }

    /**
     * Live-Änderung an [layer] über die GPU: beim ersten Aufruf die drei Bitmaps aufbauen, danach nur
     * Lage, Deckkraft und Matrix setzen. false = nicht möglich (normale Vorschau auf dem Prozessor).
     */
    private fun gpuPreview(doc: de.photographics.core.doc.Document, layer: Layer, r: IntRect): Boolean {
        if (!gpuEligible(doc, layer)) return false
        val l = layer as de.photographics.core.doc.RasterLayer
        var g = gpuLiveState.value?.takeIf { it.layerId == l.id }
        if (g == null) {
            g = buildGpuLive(doc, l) ?: return false
            DisplayWrites.flush()
            gpuLiveState.value = g
        }
        g.matrix = gpuMatrix(l, g)
        g.alpha = (l.opacity * l.fillOpacity).coerceIn(0f, 1f)
        staleDetail(r)
        settleDirty = settleDirty.union(r)
        bumpRender()
        scheduleSettle()
        return true
    }

    /** Größte Ebenen-Bitmap der GPU-Vorschau (Pixel). */
    private val gpuLayerPixels = 12_000_000L

    private fun buildGpuLive(doc: de.photographics.core.doc.Document, l: de.photographics.core.doc.RasterLayer): GpuLive? {
        val region = viewVisible.intersect(doc.bounds).takeIf { viewScale > 0f && !it.isEmpty } ?: doc.bounds
        val budget = kotlin.math.ceil(kotlin.math.sqrt(region.width.toDouble() * region.height / PROXY_PIXELS)).toInt()
        val step = maxOf(1, budget, detailLevel().coerceAtMost(displayScale))
        val kids = doc.root.children
        val from = kids.indexOf(l)
        val ox = region.left / step; val oy = region.top / step
        val out = IntRect(ox, oy, (region.right + step - 1) / step, (region.bottom + step - 1) / step)
        Compositor.prepare(doc, step, out)
        fun stack(start: Int, end: Int): TiledBitmap? {
            if (kids.subList(start, end).none { it.visible }) return null
            val b = TiledBitmap(out.width, out.height)
            bandsOf(out) { band -> Compositor.renderRangeSampled(doc, band, step, start, end, null).also { displayProof?.apply(it) } }.let { run ->
                run { band, px -> b.setPixels(px, 0, band.width, band.left - ox, band.top - oy, band.width, band.height) }
            }
            return b
        }
        val layerBmp: TiledBitmap
        if (l is SmartLayer) {
            // Smartobjekt: die Quelle selbst (passende Mipmap-Stufe); die Matrix übernimmt Skalieren, Drehen, Perspektive
            val perOut = step / maxOf(1e-6, l.homography().scaleFor(l.source.width.toDouble(), l.source.height.toDouble()))
            var level = de.photographics.core.image.MipMap.levelFor(perOut.toInt())
            while ((l.source.width shr level).toLong() * (l.source.height shr level) > gpuLayerPixels) level++
            val src = if (level > 0) l.source.mip(level) else l.source
            val b = TiledBitmap(src.width, src.height)
            bandsOf(IntRect(0, 0, src.width, src.height)) { band -> IntArray(band.width * band.height).also { src.readRect(band, it); displayProof?.apply(it) } }.let { run ->
                run { band, px -> b.setPixels(px, 0, band.width, band.left, band.top, band.width, band.height) }
            }
            layerBmp = b
            gpuSourceLevel = level
        } else {
            // Pixelebene: ihr Inhalt (unverschoben) in Vorschauauflösung; die Matrix verschiebt
            val cb = l.raster.contentBounds()
            if (cb.isEmpty) return null
            val lr = IntRect(Math.floorDiv(cb.left, step), Math.floorDiv(cb.top, step), (cb.right + step - 1) / step, (cb.bottom + step - 1) / step)
            if (lr.width.toLong() * lr.height > gpuLayerPixels) return null
            val b = TiledBitmap(lr.width, lr.height)
            bandsOf(lr) { band -> Compositor.renderLayerSampled(l, band, step).also { displayProof?.apply(it) } }.let { run ->
                run { band, px -> b.setPixels(px, 0, band.width, band.left - lr.left, band.top - lr.top, band.width, band.height) }
            }
            layerBmp = b
            gpuLayerRect = lr
        }
        return GpuLive(l.id, IntRect(ox * step, oy * step, out.right * step, out.bottom * step), step,
            stack(0, from), layerBmp, stack(from + 1, kids.size), l.blendMode)
    }

    /** Lage der Ebenen-Bitmap beim Aufbau (Ausgabekoordinaten) bzw. Mipmap-Stufe der Smartobjekt-Quelle. */
    private var gpuLayerRect = IntRect.EMPTY
    private var gpuSourceLevel = 0

    /** Bitmap → Dokument für den aktuellen Stand der Ebene. */
    private fun gpuMatrix(l: de.photographics.core.doc.RasterLayer, g: GpuLive): FloatArray {
        if (l is SmartLayer) {
            val f = (1 shl gpuSourceLevel).toDouble()
            val h = l.homography().m
            // H · Skalierung(f): Mipmap-Pixel → Quellpixel → Dokument; Vorschau-Verschiebung dazu
            val dx = l.previewDx.toDouble(); val dy = l.previewDy.toDouble()
            return floatArrayOf(
                ((h[0] + dx * h[6]) * f).toFloat(), ((h[1] + dx * h[7]) * f).toFloat(), (h[2] + dx * h[8]).toFloat(),
                ((h[3] + dy * h[6]) * f).toFloat(), ((h[4] + dy * h[7]) * f).toFloat(), (h[5] + dy * h[8]).toFloat(),
                (h[6] * f).toFloat(), (h[7] * f).toFloat(), h[8].toFloat(),
            )
        }
        val s = g.step.toFloat(); val lr = gpuLayerRect
        return floatArrayOf(s, 0f, lr.left * s + l.previewDx, 0f, s, lr.top * s + l.previewDy, 0f, 0f, 1f)
    }

    /**
     * Teilt [area] in Streifen, rechnet sie mit [compute] auf allen Kernen und liefert eine Funktion,
     * die die Ergebnisse der Reihe nach auf dem aufrufenden Thread übergibt.
     */
    private inline fun bandsOf(area: IntRect, crossinline compute: (IntRect) -> IntArray): ((IntRect, IntArray) -> Unit) -> Unit = { consume ->
        val bandH = maxOf(1, 32_768 / maxOf(1, area.width))
        val count = (area.height + bandH - 1) / bandH
        de.photographics.core.image.Parallel.bands(count, area.width.toLong() * bandH * 40, compute = { i ->
            val band = IntRect(area.left, area.top + i * bandH, area.right, minOf(area.bottom, area.top + (i + 1) * bandH))
            band to compute(band)
        }, consume = { _, (band, px) -> consume(band, px) })
    }

    /** Nach kurzer Ruhe in voller Qualität nachrendern – streifenweise und abbrechbar. */
    private fun scheduleSettle() {
        settleJob?.cancel()
        settleJob = viewModelScope.launch(engine) {
            kotlinx.coroutines.delay(SETTLE_MS)
            val doc = editor?.doc ?: return@launch
            val r = settleDirty.intersect(doc.bounds)
            var y = r.top
            while (y < r.bottom) {
                val y1 = minOf(r.bottom, y + 256)
                renderNow(IntRect(r.left, y, r.right, y1), notify = false, withDetail = false)
                y = y1
                kotlinx.coroutines.yield()   // neue Live-Änderungen haben Vorrang
            }
            settleDirty = IntRect.EMPTY
            dropGpu()
            _state.update { it.copy(previewBitmap = null) }; bumpRender()
        }
    }

    // ---------------------------------------------------------------- Detailansicht

    /**
     * Sichtbarer Dokumentausschnitt und Zoom der Leinwand (nach dem Zoomen/Verschieben gemeldet).
     * Ist die Anzeige-Bitmap gröber als der Bildschirm (große Bilder, hineingezoomt), wird der
     * Ausschnitt samt Rand in feinerer Auflösung gerechnet – bis 1:1, damit 100 % echte Pixel zeigt.
     */
    fun setViewport(visible: IntRect, scale: Float) {
        viewVisible = visible; viewScale = scale
        scheduleDetail(0)
    }

    /** Feinste sinnvolle Stufe: ein Detailpixel nicht kleiner als ein Bildschirmpixel. */
    private fun detailLevel(): Int {
        val s = displayScale
        if (s <= 1 || viewScale <= 0f) return s
        var l = 1
        while (l * 2 <= s && l * 2 <= 1f / viewScale) l *= 2
        return l
    }

    private fun resetDetail() {
        detailJob?.cancel()
        detail = null; detailDirty = IntRect.EMPTY
        if (_state.value.detail != null) _state.update { it.copy(detail = null) }
        if (viewScale > 0f) scheduleDetail(0)
    }

    /** Live-Änderung im Ausschnitt: Detail ausblenden (die Vorschau zeigt den Stand) und nach kurzer Ruhe nachziehen. */
    private fun staleDetail(r: IntRect) {
        // Wird gerade ein Ausschnitt aufgebaut, mit dem neuen Stand von vorn beginnen
        val d = detail ?: run {
            if (detailJob?.isActive == true) {
                // Halb fertiger Ausschnitt zeigt den alten Stand: ausblenden und neu beginnen
                if (_state.value.detail != null) _state.update { it.copy(detail = null) }
                scheduleDetail(SETTLE_MS)
            }
            return
        }
        val a = r.intersect(d.rect)
        if (a.isEmpty) return
        detailDirty = detailDirty.union(a)
        if (_state.value.detail != null) _state.update { it.copy(detail = null) }
        scheduleDetail(SETTLE_MS)
    }

    /** Zeitpunkt, zu dem der sichtbare Teil des letzten Ausschnitts erschien (für den Benchmark). */
    private var detailShownAt = 0L

    private fun scheduleDetail(delayMs: Long) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch(engine) {
            if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
            buildDetail()
        }
    }

    private suspend fun buildDetail() {
        val doc = editor?.doc ?: return
        val level = detailLevel()
        val vis = viewVisible.intersect(doc.bounds)
        if (level >= displayScale || vis.isEmpty) {
            detail = null; detailDirty = IntRect.EMPTY
            if (_state.value.detail != null) _state.update { it.copy(detail = null) }
            return
        }
        val cur = detail
        if (cur != null && cur.step == level && cur.rect.intersect(vis) == vis) {
            // Ausschnitt passt: nur veraltete Teile nachrechnen
            if (!detailDirty.isEmpty) {
                val dirty = detailDirty
                var y = dirty.top
                while (y < dirty.bottom) {
                    val y1 = minOf(dirty.bottom, y + 512)
                    renderDetail(IntRect(dirty.left, y, dirty.right, y1))
                    y = y1
                    kotlinx.coroutines.yield()
                }
                detailDirty = IntRect.EMPTY
            }
            if (_state.value.detail !== cur) {
                DisplayWrites.flush()
                _state.update { it.copy(detail = cur) }; bumpRender()
            }
            return
        }
        // Neuer Ausschnitt mit einem Sechstel Rand je Seite, damit kleines Verschieben nichts neu rechnet
        val l = level
        val mx = vis.width / 6; val my = vis.height / 6
        val out = IntRect(maxOf(0, vis.left - mx) / l, maxOf(0, vis.top - my) / l, (minOf(doc.width, vis.right + mx) + l - 1) / l, (minOf(doc.height, vis.bottom + my) + l - 1) / l)
        val bmp = TiledBitmap(out.width, out.height)
        Compositor.prepare(doc, l, out)
        suspend fun renderPart(part: IntRect) {
            if (part.isEmpty) return
            gpu.render(doc, part, l)?.let { px ->
                applyProof(px)
                bmp.setPixels(px, 0, part.width, part.left - out.left, part.top - out.top, part.width, part.height)
                return
            }
            val bandH = maxOf(1, 65_536 / maxOf(1, part.width))
            var y = part.top
            while (y < part.bottom) {
                // in Abschnitten rechnen: eine neue Zoom-/Verschiebegeste bricht hier ab
                val y1 = minOf(part.bottom, y + bandH * 16)
                val chunk = IntRect(part.left, y, part.right, y1)
                val count = (chunk.height + bandH - 1) / bandH
                de.photographics.core.image.Parallel.bands(count, chunk.width.toLong() * bandH * 40, compute = { i ->
                    val band = IntRect(chunk.left, chunk.top + i * bandH, chunk.right, minOf(chunk.bottom, chunk.top + (i + 1) * bandH))
                    band to Compositor.renderArgbSampled(doc, band, l)
                }, consume = { _, (band, px) ->
                    applyProof(px)
                    bmp.setPixels(px, 0, band.width, band.left - out.left, band.top - out.top, band.width, band.height)
                })
                y = y1
                kotlinx.coroutines.yield()
            }
        }
        val docRect = IntRect(out.left * l, out.top * l, out.right * l, out.bottom * l)
        // Zuerst der sichtbare Teil (sofort zeigen), dann der Rand oben, unten, links und rechts
        val v = IntRect(vis.left / l, vis.top / l, (vis.right + l - 1) / l, (vis.bottom + l - 1) / l).intersect(out)
        renderPart(v)
        DisplayWrites.flush()
        _state.update { it.copy(detail = DetailView(bmp, docRect, l, IntRect(v.left * l, v.top * l, v.right * l, v.bottom * l))) }; bumpRender()
        detailShownAt = System.nanoTime()
        renderPart(IntRect(out.left, out.top, out.right, v.top))
        renderPart(IntRect(out.left, v.bottom, out.right, out.bottom))
        renderPart(IntRect(out.left, v.top, v.left, v.bottom))
        renderPart(IntRect(v.right, v.top, out.right, v.bottom))
        detail = DetailView(bmp, docRect, l)
        detailDirty = IntRect.EMPTY
        DisplayWrites.flush()
        _state.update { it.copy(detail = detail) }; bumpRender()
    }

    /** Bereich [r] (Dokument) im Detailausschnitt neu rechnen – z. B. nach jedem Pinselabdruck. */
    private fun renderDetail(r: IntRect) {
        val d = detail ?: return
        val doc = editor?.doc ?: return
        val l = d.step
        val a = r.intersect(d.rect).intersect(doc.bounds)
        if (a.isEmpty) return
        val ox = d.rect.left / l; val oy = d.rect.top / l
        val cache = strokeCache
        if (cache == null && gpuToBitmap(doc, d.bitmap, a, l, ox, oy)) return
        if (cache != null) {
            // Render-Cache liefert volle Auflösung (nicht threadsicher): seriell, auf Detailstufe verkleinern
            val full = IntRect(a.left / l * l, a.top / l * l, minOf(doc.width, (a.right + l - 1) / l * l), minOf(doc.height, (a.bottom + l - 1) / l * l))
            val bandH = maxOf(l, (RENDER_BAND_PIXELS / maxOf(1, full.width)) / l * l)
            var y0 = full.top
            while (y0 < full.bottom) {
                val band = IntRect(full.left, y0, full.right, minOf(full.bottom, y0 + bandH))
                blitBand(d.bitmap, band, l, cache.renderArgb(band), ox, oy)
                y0 = band.bottom
            }
            return
        }
        val out = IntRect(a.left / l, a.top / l, minOf(d.bitmap.width + ox, (a.right + l - 1) / l), minOf(d.bitmap.height + oy, (a.bottom + l - 1) / l))
        if (out.isEmpty) return
        Compositor.prepare(doc, l, out)
        val bandH = maxOf(1, 65_536 / maxOf(1, out.width))
        val count = (out.height + bandH - 1) / bandH
        de.photographics.core.image.Parallel.bands(count, out.width.toLong() * bandH * 40, compute = { i ->
            val band = IntRect(out.left, out.top + i * bandH, out.right, minOf(out.bottom, out.top + (i + 1) * bandH))
            band to Compositor.renderArgbSampled(doc, band, l)
        }, consume = { _, (band, px) ->
            applyProof(px)
            d.bitmap.setPixels(px, 0, band.width, band.left - ox, band.top - oy, band.width, band.height)
        })
    }

    private fun clearPreview() {
        dropLiveBelow()
        if (gpuLiveState.value != null) { gpuDropPending = false; gpuLiveState.value = null }
        settleJob?.cancel(); settleJob = null
        settleDirty = IntRect.EMPTY
        if (_state.value.previewBitmap != null) _state.update { it.copy(previewBitmap = null) }
    }

    private fun fullRefresh() {
        thumbs.clear(); maskThumbs.clear()
        renderNow(null)
        refreshLayers()
    }

    private fun refreshLayers(thumbFor: Layer? = null) {
        recordingTick()
        val ed = editor ?: return
        val doc = ed.doc
        if (_state.value.guides != doc.guides) _state.update { it.copy(guides = doc.guides) }
        if (_state.value.colorSamplers != doc.colorSamplers || _state.value.docProfile !== doc.colorProfile)
            _state.update { it.copy(colorSamplers = doc.colorSamplers, docProfile = doc.colorProfile) }
        requestInfo()
        if (thumbFor != null) { thumbs.remove(thumbFor.id); maskThumbs.remove(thumbFor.id) }
        val items = mutableListOf<LayerItem>()
        fun walk(g: GroupLayer, depth: Int) {
            for ((idx, c) in g.children.withIndex().reversed()) {
                if (c === floating?.layer) continue
                val clipBase = !c.clipped && g.children.getOrNull(idx + 1)?.clipped == true
                val thumb = when (c) {
                    is RasterLayer -> thumbs.getOrPut(c.id) { makeThumb(c.raster, doc, isMask = false) }
                    else -> null
                }
                val type = when (c) {
                    is GroupLayer -> LayerType.GROUP
                    is AdjustmentLayer -> LayerType.ADJUSTMENT
                    is TextLayer -> LayerType.TEXT
                    is SmartLayer -> LayerType.SMART
                    is de.photographics.core.doc.ShapeLayer -> LayerType.SHAPE
                    is de.photographics.core.doc.FillLayer -> LayerType.FILL
                    else -> LayerType.PIXEL
                }
                val detail = when (c) {
                    is de.photographics.core.doc.FillLayer -> if (c.fill is de.photographics.core.doc.Fill.Solid) tr("Volltonfarbe") else tr("Verlauf")
                    is AdjustmentLayer -> c.adjustment.label
                    is TextLayer -> tr("Text")
                    is SmartLayer -> tr("Smartobjekt")
                    else -> null
                }
                val mThumb = c.mask?.let { m -> maskThumbs.getOrPut(c.id) { makeThumb(m.grid, doc, isMask = true) } }
                items += LayerItem(
                    c.id, c.name, depth, c is GroupLayer, (c as? GroupLayer)?.expanded ?: false, c.visible,
                    c.opacity, c.fillOpacity, c.blendMode, c.clipped, c.lockTransparency, c.mask != null,
                    c.mask?.enabled ?: false, c.kind, thumb, mThumb, type, detail,
                    maskLinked = c.mask?.linked ?: true, clipBase = clipBase,
                    smartFilters = (c as? SmartLayer)?.smartFilters?.filters?.map { f ->
                        SmartFilterItem(f.label, f.enabled, f.blendMode, f.opacity,
                            f.gallery != null || de.photographics.core.filters.FilterCatalog.byId(f.filterId) != null, f.gallery != null)
                    } ?: emptyList(),
                    smartFiltersVisible = (c as? SmartLayer)?.smartFilters?.visible ?: true,
                    filterMask = (c as? SmartLayer)?.smartFilters?.mask != null,
                    vectorMask = c.vectorMask?.enabled,
                    knockout = c.knockout, blendInterior = c.blendInterior, blendClipped = c.blendClipped,
                )
                if (c is GroupLayer && c.expanded) walk(c, depth + 1)
            }
        }
        walk(doc.root, 0)
        // Einstellungs-Panel folgt der aktiven Ebene (wie Photoshops Eigenschaften): andere Ebene
        // gewählt → Änderung übernehmen und schließen; Ebene weg (gelöscht, rückgängig) → nur schließen
        _state.value.adjustEdit?.let { e -> if (doc.activeLayer?.id != e.layerId) endAdjustEdit(ed) }
        val h = ed.history
        val sel = doc.selection
        _state.update {
            it.copy(
                layers = items, activeLayerId = floating?.takeIf { it.layer === doc.activeLayer }?.source?.id ?: doc.activeLayer?.id,
                docWidth = doc.width, docHeight = doc.height,
                preferPsb = doc.loadedAsPsb || doc.width > de.photographics.core.psd.PsdWriter.PSD_MAX_SIZE || doc.height > de.photographics.core.psd.PsdWriter.PSD_MAX_SIZE,
                canUndo = h.canUndo, canRedo = h.canRedo, undoLabel = h.undoLabel, redoLabel = h.redoLabel,
                historySteps = h.entries, redoSteps = h.redoLabels, snapshots = ed.snapshots.map { s -> s.name },
                unsaved = !h.atSavedState || floating != null || parents.any { p -> !p.editor.history.atSavedState },
                contentsUnsaved = parents.isNotEmpty() && (!h.atSavedState || floating != null),
                hasSelection = sel != null, selectionOutlines = sel?.outlines ?: emptyList(),
                paintTarget = when (it.paintTarget) {
                    PaintTarget.MASK -> if (doc.activeLayer?.mask == null) PaintTarget.PIXELS else PaintTarget.MASK
                    PaintTarget.FILTER_MASK -> if ((doc.activeLayer as? SmartLayer)?.smartFilters?.mask == null) PaintTarget.PIXELS else PaintTarget.FILTER_MASK
                    PaintTarget.PIXELS -> PaintTarget.PIXELS
                },
                workPath = doc.workPath, paths = doc.paths, channelNames = doc.channels.map { c -> c.name }, bitDepth = doc.bitDepth, grayscale = doc.grayMode != null,
                shapePath = (doc.activeLayer as? de.photographics.core.doc.ShapeLayer)?.docPath(),
                selectedPath = it.selectedPath.takeIf { i -> i < doc.paths.size } ?: -1,
            )
        }
        // Automatisch sichern: Zeitgeber nur bei echten Änderungen neu starten (nicht beim bloßen Auswählen)
        if (h.changeCount != autosaveScheduledFor) {
            autosaveScheduledFor = h.changeCount
            if (!h.atSavedState && h.changeCount != autosavedAt) scheduleAutosave()
            _state.value.let { st -> st.tabs.firstOrNull { t -> t.id == activeTab.id }?.let { t -> if (t.name != st.fileName || t.unsaved != st.unsaved) publishTabs() } }
        }
    }

    private fun makeThumb(grid: TileGrid, doc: Document, isMask: Boolean): ImageBitmap {
        val size = 56
        val scale = max(doc.width, doc.height).toFloat() / size
        val tw = max(1, (doc.width / scale).roundToInt()); val th = max(1, (doc.height / scale).roundToInt())
        val px = IntArray(tw * th)
        for (y in 0 until th) for (x in 0 until tw) {
            val v = grid[((x + 0.5f) * scale).toInt(), ((y + 0.5f) * scale).toInt()]
            px[y * tw + x] = if (isMask) (0xFF shl 24) or (v * 0x010101) else v
        }
        return Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** Größe/Bitmap hat sich geändert (Freistellen, Drehen, Bildgröße). */
    private fun documentGeometryChanged() {
        val ed = editor ?: return
        setDocumentKeepHistory(ed.doc)
    }

    private fun setDocumentKeepHistory(doc: Document) {
        displayScale = 1
        while (max(doc.width, doc.height) / displayScale > 4096) displayScale *= 2
        val bw = (doc.width + displayScale - 1) / displayScale
        val bh = (doc.height + displayScale - 1) / displayScale
        if (bitmap?.width != bw || bitmap?.height != bh) {
            bitmap = TiledBitmap(bw, bh)
        } else {
            bitmap?.eraseColor(0)
        }
        resetDetail()
        DisplayWrites.flush()
        _state.update { it.copy(bitmap = bitmap, displayScale = displayScale, docWidth = doc.width, docHeight = doc.height, cropRect = null) }
        fullRefresh()
    }

    // ---------------------------------------------------------------- Verlauf

    /**
     * Offene Transformation bzw. schwebende Auswahl abschließen, bevor Verlauf oder Datei sie sehen:
     * die angehobenen Pixel gehören sonst weder zur Ebene noch zum Verlauf. [commit] = übernehmen
     * (Speichern), sonst verwerfen (Rückgängig). true, wenn etwas offen war.
     */
    private suspend fun settleFloating(ed: Editor, commit: Boolean): Boolean {
        if (_state.value.transform != null) {
            if (commit) applyTransformNow(ed) else cancelTransformNow(ed)
            return true
        }
        val f = floating ?: return false
        floating = null; moveLayer = null
        if (commit) ed.commitFloating(f, tr("Auswahl verschieben")) else ed.cancelFloating(f)
        renderNow(null); refreshLayers()
        return true
    }

    fun undo() = withEditor { ed ->
        // Wie Photoshop: Strg+Z während „Frei transformieren“ verwirft zuerst die Transformation
        if (settleFloating(ed, commit = false)) return@withEditor
        endAdjustEdit(ed)
        val w = ed.doc.width; val h = ed.doc.height
        val dirty = ed.undo()
        afterHistoryJump(ed, w, h, dirty)
    }

    fun redo() = withEditor { ed ->
        if (settleFloating(ed, commit = false)) return@withEditor
        endAdjustEdit(ed)
        val w = ed.doc.width; val h = ed.doc.height
        val dirty = ed.redo()
        afterHistoryJump(ed, w, h, dirty)
    }

    private fun afterHistoryJump(ed: Editor, oldW: Int, oldH: Int, dirty: IntRect?) {
        // Profil zugewiesen/umgewandelt rückgängig gemacht: Anzeige-Umrechnung neu aufbauen
        if (ed.doc.colorProfile.description != _state.value.docProfileName) rebuildProof()
        if (ed.doc.width != oldW || ed.doc.height != oldH) { setDocumentKeepHistory(ed.doc); return }
        if (dirty != null) {
            renderNow(dirty)
            thumbs.clear(); maskThumbs.clear()
            refreshLayers()
        } else {
            fullRefresh()
        }
    }

    // ---------------------------------------------------------------- Werkzeuge

    fun selectTool(t: Tool) {
        val prev = _state.value
        // Laufende Bearbeitungen abschließen, bevor das Werkzeug wechselt
        if (prev.transform != null && t != Tool.TRANSFORM) applyTransform()
        if (prev.textEdit != null && t != Tool.TEXT) commitTextEdit()
        if (prev.adjustEdit != null) closeAdjustment()
        if (prev.polyPoints.isNotEmpty() && t != Tool.SELECT) polyCancel()
        if (prev.penAnchors.isNotEmpty() && t != Tool.PEN) penFinish(false)
        _state.update { it.copy(tool = t, settingCloneSource = false, cropRect = if (t == Tool.CROP) it.cropRect else null) }
        if (t == Tool.CROP) withEditor { ed -> _state.update { it.copy(cropRect = ed.doc.bounds) } }
        if (t == Tool.TRANSFORM && prev.transform == null) beginTransform()
    }

    fun updateBrush(b: BrushSettings) = _state.update { it.copy(brush = b) }

    // ---------------------------------------------------------------- Farbfelder

    private val colorPrefs by lazy { getApplication<Application>().getSharedPreferences("colors", android.content.Context.MODE_PRIVATE) }
    private val paletteDir get() = java.io.File(getApplication<Application>().filesDir, "palettes")
    // Fester Name (Schlüssel der Datei); angezeigt wird die Übersetzung
    private val userPaletteName = "Eigene Farbfelder"

    private fun addRecentColor(c: Int) {
        val col = c or 0xFF000000.toInt()
        _state.update { it.copy(recentColors = (listOf(col) + it.recentColors.filter { r -> r != col }).take(16)) }
        val s = _state.value
        colorPrefs.edit().putString("recent", s.recentColors.joinToString(",")).putInt("fg", s.color).putInt("bg", s.bgColor).apply()
    }

    private fun paletteFile(name: String) = java.io.File(paletteDir, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_") + ".gpl")

    private fun userPalettes(): List<de.photographics.core.color.Palette> =
        (paletteDir.listFiles { f -> f.extension == "gpl" } ?: emptyArray()).sortedBy { it.name.lowercase() }.mapNotNull { f ->
            runCatching { de.photographics.core.color.PaletteIO.readGpl(f.readText(), f.nameWithoutExtension) }.getOrNull()
        }

    fun loadPalettes() {
        val recent = colorPrefs.getString("recent", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        val active = colorPrefs.getString("palette", "Standard")!!
        _state.update {
            it.copy(
                palettes = userPalettes() + de.photographics.core.color.BuiltinPalettes.all, activePalette = active, recentColors = recent,
                color = colorPrefs.getInt("fg", it.color), bgColor = colorPrefs.getInt("bg", it.bgColor),
            )
        }
    }

    private fun isBuiltinPalette(name: String) = de.photographics.core.color.BuiltinPalettes.all.any { it.name == name } &&
        userPalettes().none { it.name == name }

    private fun savePalette(p: de.photographics.core.color.Palette) {
        paletteDir.mkdirs()
        paletteFile(p.name).writeText(de.photographics.core.color.PaletteIO.writeGpl(p))
        _state.update { it.copy(palettes = userPalettes() + de.photographics.core.color.BuiltinPalettes.all, activePalette = p.name) }
        colorPrefs.edit().putString("palette", p.name).apply()
    }

    fun selectPalette(name: String) {
        _state.update { it.copy(activePalette = name) }
        colorPrefs.edit().putString("palette", name).apply()
    }

    /** Farbe zur aktiven Bibliothek hinzufügen; eingebaute Bibliotheken bleiben unverändert → „Eigene Farbfelder“. */
    fun addSwatch(color: Int, name: String = "") {
        val st = _state.value
        val target = if (isBuiltinPalette(st.activePalette)) userPalettes().firstOrNull { it.name == userPaletteName }
            ?: de.photographics.core.color.Palette(userPaletteName, emptyList())
            else st.palettes.first { it.name == st.activePalette }
        savePalette(target.copy(swatches = target.swatches + de.photographics.core.color.Swatch(color or 0xFF000000.toInt(), name)))
    }

    fun removeSwatch(paletteName: String, index: Int) {
        if (isBuiltinPalette(paletteName)) return
        val p = _state.value.palettes.firstOrNull { it.name == paletteName } ?: return
        savePalette(p.copy(swatches = p.swatches.filterIndexed { i, _ -> i != index }))
    }

    fun newPalette(name: String) {
        val n = name.trim().ifEmpty { return }
        if (_state.value.palettes.any { it.name == n }) { selectPalette(n); return }
        savePalette(de.photographics.core.color.Palette(n, emptyList()))
    }

    fun deletePalette(name: String) {
        if (isBuiltinPalette(name)) return
        paletteFile(name).delete()
        _state.update { it.copy(palettes = userPalettes() + de.photographics.core.color.BuiltinPalettes.all) }
        selectPalette("Standard")
    }

    /** Farbfelder importieren (.aco, .ase, .gpl, .act) – als eigene Bibliothek. */
    fun importPalette(uri: Uri) = onEngine {
        val cr = getApplication<Application>().contentResolver
        val fileName = ImageIO.displayName(cr, uri)
        try {
            val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@onEngine
            var p = de.photographics.core.color.PaletteIO.read(bytes, fileName)
            if (p.swatches.isEmpty()) { message(tr("Keine Farbfelder in „{0}“.", fileName)); return@onEngine }
            if (isBuiltinPalette(p.name)) p = p.copy(name = p.name + tr(" (importiert)"))
            withContext(kotlinx.coroutines.Dispatchers.Main) { savePalette(p) }
            message(tr("{0} Farbfelder aus „{1}“ übernommen.", p.swatches.size, fileName))
        } catch (e: Exception) {
            message(tr("Farbfelder konnten nicht gelesen werden: {0}", e.message))
        }
    }

    /** Aktive Bibliothek exportieren; Format nach Dateiendung (.aco, .ase, sonst .gpl). */
    fun exportPalette(uri: Uri, ext: String) = onEngine {
        val st = _state.value
        val p = st.palettes.firstOrNull { it.name == st.activePalette } ?: return@onEngine
        val bytes = when (ext) {
            "aco" -> de.photographics.core.color.PaletteIO.writeAco(p)
            "ase" -> de.photographics.core.color.PaletteIO.writeAse(p)
            else -> de.photographics.core.color.PaletteIO.writeGpl(p).toByteArray()
        }
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        message(tr("Farbfelder „{0}“ exportiert (.{1}).", p.name, ext))
    }

    // ---------------------------------------------------------------- Pinselvorgaben

    // lazy: wird schon im init-Block (weiter oben) benutzt
    private val brushPrefs by lazy { getApplication<Application>().getSharedPreferences("brushes", android.content.Context.MODE_PRIVATE) }

    private fun userPresets(): List<de.photographics.core.tools.BrushPreset> =
        (brushPrefs.getString("presets", "") ?: "").lines().filter { '\t' in it }.map { line ->
            val (name, enc) = line.split('\t', limit = 2)
            de.photographics.core.tools.BrushPreset(name, BrushSettings.decode(enc))
        }

    private fun storeUserPresets(list: List<de.photographics.core.tools.BrushPreset>) {
        brushPrefs.edit().putString("presets", list.joinToString("\n") { "${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.settings.encode()}" }).apply()
        _state.update { it.copy(brushPresets = de.photographics.core.tools.BrushPresets.builtin + list) }
    }

    fun loadBrushPresets() {
        _state.update { it.copy(brushPresets = de.photographics.core.tools.BrushPresets.builtin + userPresets()) }
        // Zuletzt benutzte Pinseleinstellungen
        brushPrefs.getString("current", null)?.let { enc -> _state.update { it.copy(brush = BrushSettings.decode(enc)) } }
    }

    /** Aktuelle Pinseleinstellungen merken (beim Schließen des Panels bzw. der App). */
    fun rememberBrush() = brushPrefs.edit().putString("current", _state.value.brush.encode()).apply()

    fun applyBrushPreset(p: de.photographics.core.tools.BrushPreset) {
        _state.update { st -> st.copy(brush = if (p.keepSize) p.settings.copy(size = st.brush.size) else p.settings) }
        rememberBrush()
    }

    fun saveBrushPreset(name: String) {
        val n = name.trim().ifEmpty { return }
        storeUserPresets(userPresets().filter { it.name != n } + de.photographics.core.tools.BrushPreset(n, _state.value.brush, keepSize = false))
        message(tr("Pinselvorgabe „{0}“ gespeichert.", n))
    }

    fun deleteBrushPreset(name: String) = storeUserPresets(userPresets().filter { it.name != name })

    /**
     * Vorschau eines Strichs mit [settings] (S-Kurve, Druck an- und abschwellend) – unabhängig vom
     * Dokument, daher auf einem eigenen Thread.
     */
    suspend fun brushPreview(settings: BrushSettings, w: Int, h: Int): Bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val st = _state.value
        val doc = de.photographics.core.doc.Document(w, h)
        val layer = PixelLayer(tr("Vorschau"), de.photographics.core.image.TileGrid(w, h))
        doc.root.add(layer); doc.activeLayer = layer
        val ed = Editor(doc)
        // Große Pinsel verkleinert zeigen, Streuung bleibt im Verhältnis
        val shown = settings.copy(size = settings.size.coerceIn(2f, h * 0.45f), smoothing = 0f)
        val stroke = de.photographics.core.tools.Stroke(
            de.photographics.core.tools.StrokeContext(doc, layer, layer.pixels, PaintTarget.PIXELS, shown),
            BrushTool(st.color, st.bgColor), seed = 7,
        )
        val n = 80
        for (i in 0..n) {
            val t = i / n.toFloat()
            val x = w * (0.08f + 0.84f * t)
            val y = h * (0.5f + 0.28f * kotlin.math.sin(t * 2 * Math.PI).toFloat())
            stroke.addPoint(x, y, (kotlin.math.sin(t * Math.PI).toFloat() * 0.9f + 0.1f))
            if (shown.airbrush && i % 20 == 10) repeat(3) { stroke.airbrushTick() }
        }
        stroke.finish()
        val px = IntArray(w * h); layer.pixels.readRect(IntRect.ofSize(w, h), px)
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Pinselgröße in Stufen ändern (Tasten [ und ]). */
    fun stepBrushSize(up: Boolean) = _state.update {
        val s = if (up) it.brush.size * 1.2f + 1f else (it.brush.size - 1f) / 1.2f
        it.copy(brush = it.brush.copy(size = s.coerceIn(1f, 500f)))
    }

    fun setBrushOpacity(v: Float) = _state.update { it.copy(brush = it.brush.copy(opacity = v.coerceIn(0.01f, 1f))) }

    /** Erster Stift-Kontakt: automatisch in den Stift-Modus wechseln. */
    fun onStylusDetected() {
        if (_state.value.stylusSeen) return
        _state.update { it.copy(stylusSeen = true, stylusOnly = true) }
        message(tr("Stift erkannt: Nur der Stift malt, Finger zoomen und verschieben. Umschalten über das Stift-Symbol oben."))
    }

    fun setStylusOnly(b: Boolean) = _state.update { it.copy(stylusOnly = b, stylusSeen = true) }
    fun setColor(c: Int) { _state.update { it.copy(color = c or 0xFF000000.toInt()) }; addRecentColor(c) }
    fun setBgColor(c: Int) { _state.update { it.copy(bgColor = c or 0xFF000000.toInt()) }; addRecentColor(c) }
    /** Vorder- und Hintergrundfarbe tauschen (X). */
    fun swapColors() = _state.update { it.copy(color = it.bgColor, bgColor = it.color) }
    /** Standardfarben Schwarz/Weiß (D). */
    fun resetColors() = _state.update { it.copy(color = 0xFF000000.toInt(), bgColor = 0xFFFFFFFF.toInt()) }
    fun setEyedropperToBg(b: Boolean) = _state.update { it.copy(eyedropperToBg = b) }
    fun setPaintTarget(t: PaintTarget) = _state.update { it.copy(paintTarget = t) }
    fun setSelectionShape(s: SelectionShape) = _state.update { it.copy(selectionShape = s, polyPoints = emptyList()) }

    // Polygon-Lasso: Ecken sammeln (Hauptthread), beim Schließen als Auswahl übernehmen
    fun polyAdd(x: Float, y: Float) = _state.update { it.copy(polyPoints = it.polyPoints + x + y) }
    fun polyUndo() = _state.update { it.copy(polyPoints = it.polyPoints.dropLast(2)) }
    fun polyCancel() = _state.update { it.copy(polyPoints = emptyList()) }
    fun polyClose() {
        val p = _state.value.polyPoints
        polyCancel()
        if (p.size >= 6) finishSelection(p.toFloatArray())
    }
    fun setSelectionOp(o: SelectionOp) = _state.update { it.copy(selectionOp = o) }
    fun setSampleAll(b: Boolean) = _state.update { it.copy(sampleAllLayers = b) }
    fun setToneRange(r: ToneRange) = _state.update { it.copy(toneRange = r) }
    fun setToolStrength(v: Float) = _state.update { it.copy(toolStrength = v) }
    fun setSpongeSaturate(b: Boolean) = _state.update { it.copy(spongeSaturate = b) }
    fun setLiquifyMode(m: de.photographics.core.tools.LiquifyMode) = _state.update { it.copy(liquifyMode = m) }
    fun startSettingCloneSource() = _state.update { it.copy(settingCloneSource = true) }

    fun setCloneSource(x: Float, y: Float) {
        cloneOffset = null
        _state.update { it.copy(cloneSource = x to y, settingCloneSource = false) }
    }

    private fun createTool(s: EditorUiState, x: Float, y: Float): PaintTool? = when (s.tool) {
        Tool.BRUSH -> BrushTool(s.color, s.bgColor)
        Tool.PENCIL -> BrushTool(s.color, s.bgColor, pencil = true)
        Tool.BG_ERASER -> de.photographics.core.tools.BackgroundEraserTool(s.fillTool.bgEraserTolerance, s.fillTool.bgEraserOnce, if (s.fillTool.bgEraserProtect) s.color else null)
        // Wie Photoshop: Radieren auf Ebenen mit fixierter Transparenz malt mit der Hintergrundfarbe
        Tool.ERASER -> if (editor?.doc?.activeLayer?.lockTransparency == true && s.paintTarget == PaintTarget.PIXELS) BrushTool(s.bgColor) else EraserTool()
        Tool.CLONE, Tool.HEAL -> {
            val src = s.cloneSource
            if (src == null) {
                message(tr("Zuerst eine Quelle festlegen („Quelle setzen“, dann ins Bild tippen)."))
                null
            } else {
                val off = cloneOffset ?: ((src.first - x).roundToInt() to (src.second - y).roundToInt()).also { cloneOffset = it }
                if (s.tool == Tool.CLONE) CloneTool(off.first, off.second, s.sampleAllLayers)
                else HealTool(off.first, off.second, s.sampleAllLayers)
            }
        }
        Tool.SPOT_HEAL -> SpotHealTool(s.sampleAllLayers)
        Tool.SMUDGE -> SmudgeTool(0.3f + s.toolStrength * 0.6f)
        Tool.LIQUIFY -> de.photographics.core.tools.LiquifyTool(s.liquifyMode, 0.15f + s.toolStrength * 0.85f)
        Tool.AI_REMOVE -> {
            val m = ai.firstReady(AiPurpose.INPAINT, s.aiInpaintModel)
            if (m == null) {
                _state.update { it.copy(requestAiModels = AiPurpose.INPAINT) }
                message(tr("Für „KI-Entfernen“ zuerst ein KI-Modell laden."))
                null
            } else SpotHealTool(s.sampleAllLayers, OnnxInpainter(ai, m, m.mobileMaxSide), tr("KI-Entfernen"))
        }
        Tool.BLUR -> BlurTool(sigma = 1f + s.brush.size * 0.04f, strength = s.toolStrength * 2f)
        Tool.SHARPEN -> SharpenTool(strength = s.toolStrength * 2f)
        Tool.DODGE -> DodgeBurnTool(true, s.toneRange, s.toolStrength)
        Tool.BURN -> DodgeBurnTool(false, s.toneRange, s.toolStrength)
        Tool.SPONGE -> SpongeTool(s.spongeSaturate, s.toolStrength)
        else -> null
    }

    /** [toolOverride]: z. B. Radierer, wenn mit dem Radier-Ende des Stifts gemalt wird. */
    fun strokeBegin(x: Float, y: Float, pressure: Float, toolOverride: Tool? = null) {
        val s = _state.value.let { if (toolOverride != null) it.copy(tool = toolOverride) else it }
        withEditor { ed ->
            val tool = createTool(s, x, y) ?: return@withEditor
            val layer = ed.doc.activeLayer
            val target = paintTargetFor(s.paintTarget, layer, tool.supportsMask)
            val st = ed.beginStroke(tool, s.brush, target)
            if (st == null) {
                message(
                    when {
                        layer == null -> tr("Keine Ebene ausgewählt.")
                        !layer.visible -> tr("Die Ebene ist ausgeblendet.")
                        s.paintTarget.isMask && !tool.supportsMask -> tr("{0} funktioniert nicht auf Masken.", tool.label)
                        // Ursache nennen und den Ausweg dazu (wie Photoshop: „Smartobjekt nicht direkt bearbeitbar“)
                        layer is SmartLayer -> tr("Ein Smartobjekt lässt sich nicht direkt bemalen – erst rastern oder den Inhalt bearbeiten.")
                        layer is TextLayer -> tr("Eine Textebene lässt sich nicht direkt bemalen – erst rastern.")
                        layer is de.photographics.core.doc.ShapeLayer -> tr("Eine Formebene lässt sich nicht direkt bemalen – erst rastern.")
                        layer is de.photographics.core.doc.FillLayer -> tr("Eine Füllebene lässt sich nicht direkt bemalen – erst rastern oder auf ihrer Maske malen.")
                        layer is AdjustmentLayer -> tr("Eine Einstellungsebene hat keine Pixel – auf ihrer Maske malen.")
                        layer is GroupLayer -> tr("Auf einer Gruppe lässt sich nicht malen – eine Ebene darin auswählen.")
                        else -> tr("Auf dieser Ebene kann nicht gemalt werden.")
                    },
                )
                return@withEditor
            }
            stroke = st
            strokeCache = if (target == PaintTarget.PIXELS && layer is PixelLayer && tool !is SpotHealTool) StrokeRenderCache.create(ed.doc, layer) else null
            requestRender(st.addPoint(x, y, pressure))
            // Airbrush: Farbe baut sich auch bei ruhendem Stift weiter auf (20 Abdrücke pro Sekunde)
            airbrushJob?.cancel()
            if (s.brush.airbrush) airbrushJob = viewModelScope.launch {
                while (true) {
                    kotlinx.coroutines.delay(50)
                    onEngine { if (stroke === st) requestRender(st.airbrushTick()) }
                }
            }
        }
    }

    fun strokeMove(x: Float, y: Float, pressure: Float) {
        synchronized(pendingPoints) {
            pendingPoints += floatArrayOf(x, y, pressure)
            if (pointsQueued) return
            pointsQueued = true
        }
        onEngine {
            // Alle bis jetzt eingetroffenen Punkte in einem Durchgang verarbeiten (kein Rückstau)
            val pts = synchronized(pendingPoints) { pointsQueued = false; ArrayList(pendingPoints).also { pendingPoints.clear() } }
            val st = stroke ?: return@onEngine
            var dirty = IntRect.EMPTY
            val t0 = System.nanoTime()
            for (p in pts) dirty = dirty.union(st.addPoint(p[0], p[1], p[2]))
            if (BuildConfig.DEBUG) android.util.Log.d("PG-Dab", "${pts.size} Punkte ${(System.nanoTime() - t0) / 1_000_000} ms")
            requestRender(dirty)
        }
    }

    /** Noch nicht verarbeitete Punkte sofort abarbeiten (vor Strichende); liefert den geänderten Bereich. */
    private fun drainPoints(): IntRect {
        val pts = synchronized(pendingPoints) { pointsQueued = false; ArrayList(pendingPoints).also { pendingPoints.clear() } }
        val st = stroke ?: return IntRect.EMPTY
        var dirty = IntRect.EMPTY
        for (p in pts) dirty = dirty.union(st.addPoint(p[0], p[1], p[2]))
        return dirty
    }

    private var airbrushJob: Job? = null

    fun strokeEnd() = withEditor { ed ->
        airbrushJob?.cancel(); airbrushJob = null
        // Restliche Punkte noch mit dem schnellen Zwischenbild zeichnen
        val tail = drainPoints().union(stroke?.catchUp() ?: IntRect.EMPTY)
        if (!tail.isEmpty) renderNow(tail)
        val st = stroke ?: return@withEditor
        stroke = null
        val usedCache = strokeCache != null
        strokeCache = null
        val tool = _state.value.tool
        // Nur diese Werkzeuge verändern das Bild noch beim Absetzen
        val changesOnFinish = tool in setOf(Tool.SPOT_HEAL, Tool.AI_REMOVE, Tool.HEAL, Tool.SMUDGE)
        if (changesOnFinish) busy(true)
        val tEnd = System.nanoTime()
        val dirty = try { ed.endStroke(st) } finally { if (changesOnFinish) busy(false) }
        if (BuildConfig.DEBUG) android.util.Log.d("PG-Finish", "${tool.name}: ${(System.nanoTime() - tEnd) / 1_000_000} ms")
        if (changesOnFinish || !usedCache) renderNow(dirty)
        refreshLayers(thumbFor = ed.doc.activeLayer)
    }

    fun strokeCancel() = onEngine {
        airbrushJob?.cancel(); airbrushJob = null
        synchronized(pendingPoints) { pendingPoints.clear(); pointsQueued = false }
        val st = stroke ?: return@onEngine
        stroke = null
        strokeCache = null
        renderNow(st.cancel())
    }

    fun setSampleSize(n: Int) = _state.update { it.copy(sampleSize = n) }

    // ---------------------------------------------------------------- Farbaufnahme und Info

    private var infoVisible = false
    private var infoPos: Pair<Int, Int>? = null
    private var infoBusy = false
    private var infoAgain = false

    /** Info-Bedienfeld sichtbar (nur dann wird gemessen). */
    fun setInfoVisible(b: Boolean) { infoVisible = b; if (b) requestInfo() }

    /** Zeigerstelle für die Info-Werte (Maus/Stift schwebend, Farbaufnahme-Werkzeug, Pipette). */
    fun infoCursor(x: Float?, y: Float?) {
        val p = if (x == null || y == null) null else kotlin.math.floor(x).toInt() to kotlin.math.floor(y).toInt()
        if (p == infoPos) return
        infoPos = p
        requestInfo()
    }

    /** Neu messen (höchstens eine Messung gleichzeitig, die letzte Anforderung gewinnt). */
    private fun requestInfo() {
        if (!infoVisible) return
        if (infoBusy) { infoAgain = true; return }
        infoBusy = true
        val pos = infoPos
        val size = _state.value.sampleSize
        val e = _state.value.adjustEdit
        onEngine {
            val ed = editor
            val v = if (ed == null) null else runCatching {
                val adj = e?.let { ed.doc.findLayer(it.layerId) as? AdjustmentLayer }
                val before = if (adjustNew) null else adjustBefore
                fun measure(x: Int, y: Int): Pair<Int, Int?> = ed.sampleInput(null, x, y, size) to adj?.let { ed.sampleBefore(it, before, x, y, size) }
                val inside = pos?.takeIf { (x, y) -> x >= 0 && y >= 0 && x < ed.doc.width && y < ed.doc.height }
                InfoValues(inside, inside?.let { (x, y) -> measure(x, y) }, ed.doc.colorSamplers.map { measure(it.x.toInt(), it.y.toInt()) })
            }.getOrNull()
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                _state.update { it.copy(info = v) }
                infoBusy = false
                if (infoAgain) { infoAgain = false; requestInfo() }
            }
        }
    }

    /** Farbaufnahme-Werkzeug: Punkt [index] (-1 = neu) an [x], [y] setzen; außerhalb des Bildes = löschen. */
    fun commitSampler(index: Int, x: Float, y: Float) = withEditor { ed ->
        val list = ed.doc.colorSamplers.toMutableList()
        val inside = x >= 0 && y >= 0 && x < ed.doc.width && y < ed.doc.height
        val c = de.photographics.core.doc.ColorSampler(kotlin.math.floor(x.toDouble()), kotlin.math.floor(y.toDouble()))
        val label = when {
            index in list.indices && inside -> { list[index] = c; tr("Farbaufnahme verschieben") }
            index in list.indices -> { list.removeAt(index); tr("Farbaufnahme löschen") }
            !inside -> return@withEditor
            list.size >= de.photographics.core.doc.ColorSampler.MAX -> { message(tr("Höchstens {0} Farbaufnahmepunkte – mit Alt+Klick einen löschen.", de.photographics.core.doc.ColorSampler.MAX)); return@withEditor }
            else -> { list += c; tr("Farbaufnahme setzen") }
        }
        ed.setColorSamplers(label, list)
        refreshLayers()
    }

    fun deleteSampler(index: Int) = withEditor { ed ->
        if (index in ed.doc.colorSamplers.indices) ed.setColorSamplers(tr("Farbaufnahme löschen"), ed.doc.colorSamplers.filterIndexed { i, _ -> i != index })
        refreshLayers()
    }

    fun clearSamplers() = withEditor { ed -> ed.setColorSamplers(tr("Farbaufnahmen löschen"), emptyList()); refreshLayers() }

    fun pickColor(x: Float, y: Float, background: Boolean = false) = withEditor { ed ->
        val size = _state.value.sampleSize
        val c = if (size > 1) ed.sampleInput(null, x.toInt(), y.toInt(), size) else ed.sampleColor(x.toInt(), y.toInt())
        if ((c ushr 24) == 0) return@withEditor
        val toBg = background || (_state.value.tool == Tool.EYEDROPPER && _state.value.eyedropperToBg)
        _state.update { if (toBg) it.copy(bgColor = c or 0xFF000000.toInt()) else it.copy(color = c or 0xFF000000.toInt()) }
    }

    // ---------------------------------------------------------------- Verschieben

    fun setAutoSelectLayer(b: Boolean) = _state.update { it.copy(autoSelectLayer = b) }

    /**
     * [pickX]/[pickY]: Ebene unter diesem Punkt vorher aktiv machen (automatisch auswählen). Liegt
     * [at] in der Auswahl, werden die ausgewählten Pixel verschoben ([duplicate]: eine Kopie, Alt).
     */
    fun moveBegin(pickX: Float? = null, pickY: Float? = null, at: androidx.compose.ui.geometry.Offset? = null, duplicate: Boolean = false) = withEditor { ed ->
        val sel = ed.doc.selection
        if (at != null && sel != null && _state.value.paintTarget == PaintTarget.PIXELS && ed.doc.activeLayer is PixelLayer &&
            sel.at(at.x.toInt().coerceIn(0, ed.doc.width - 1), at.y.toInt().coerceIn(0, ed.doc.height - 1)) > 0) {
            val f = ed.floatSelection(duplicate)
            if (f != null) {
                floating = f
                moveLayer = f.layer; moveMaskOnly = false; moveBounds = f.bounds
                snapTargets = if (settings.value.snap) de.photographics.core.editor.Snap.targets(ed.doc, f.layer) else null
                renderNow(f.bounds); refreshLayers()
                return@withEditor
            }
        }
        if (pickX != null && pickY != null) {
            val hit = de.photographics.core.doc.LayerPick.at(ed.doc, pickX.toInt(), pickY.toInt())
            if (hit != null && hit !== ed.doc.activeLayer) { ed.setActive(hit); refreshLayers() }
        }
        val l = ed.doc.activeLayer
        if (l !is RasterLayer) { message(tr("Gruppen und Einstellungsebenen können nicht verschoben werden.")); return@withEditor }
        moveLayer = l
        snapTargets = if (settings.value.snap) de.photographics.core.editor.Snap.targets(ed.doc, l) else null
        val m = l.mask
        moveMaskOnly = m != null && !m.linked && _state.value.paintTarget == PaintTarget.MASK
        // Bereich, der sich beim Ziehen ändern kann: Ebeneninhalt bzw. Maskeninhalt (Maske verdeckt außerhalb)
        moveBounds = if (moveMaskOnly) ed.doc.bounds else l.raster.contentBounds().let { b -> if (m != null && m.linked) b.union(m.grid.contentBounds()) else b }
    }

    private var moveMaskOnly = false
    /** Angehobene Auswahl während Verschieben/Transformieren (erscheint nicht im Ebenenbedienfeld). */
    private var floating: de.photographics.core.editor.Floating? = null
    private var snapTargets: de.photographics.core.editor.Snap.Targets? = null

    /** Verschieben mit Einrasten: [snapTolerance] in Dokumentpixeln (vom Bildschirm abhängig). */
    fun moveTo(dxIn: Float, dyIn: Float, snapTolerance: Float = 0f) = onEngine {
        val l = moveLayer ?: return@onEngine
        var dx = dxIn; var dy = dyIn
        val targets = snapTargets
        if (targets != null && snapTolerance > 0f && !moveMaskOnly && !moveBounds.isEmpty) {
            val r = de.photographics.core.editor.Snap.snap(moveBounds.offset(dx.roundToInt(), dy.roundToInt()), targets, snapTolerance.toDouble())
            dx += r.dx.toFloat(); dy += r.dy.toFloat()
            val lines = if (settings.value.smartGuides) r.lines else emptyList()
            if (lines != _state.value.smartLines) _state.update { it.copy(smartLines = lines) }
        }
        if (moveMaskOnly) {
            val m = l.mask ?: return@onEngine
            m.previewDx = dx.roundToInt(); m.previewDy = dy.roundToInt()
            requestRender(moveBounds, live = true, layer = l)
            return@onEngine
        }
        val old = moveBounds.offset(l.previewDx, l.previewDy)
        l.previewDx = dx.roundToInt(); l.previewDy = dy.roundToInt()
        requestRender(old.union(moveBounds.offset(l.previewDx, l.previewDy)), live = true, layer = l)
    }

    fun moveEnd() = withEditor { ed ->
        val l = moveLayer ?: return@withEditor
        moveLayer = null; snapTargets = null
        if (_state.value.smartLines.isNotEmpty()) _state.update { it.copy(smartLines = emptyList()) }
        floating?.let { f ->
            floating = null
            ed.commitFloating(f, tr("Auswahl verschieben"))
            renderNow(null); refreshLayers(thumbFor = f.source)
            return@withEditor
        }
        val m = l.mask
        if (moveMaskOnly && m != null) {
            ed.commitMove(l, m.previewDx, m.previewDy, PaintTarget.MASK)
            maskThumbs.remove(l.id); renderNow(null); refreshLayers(thumbFor = l)
            return@withEditor
        }
        maskThumbs.remove(l.id)
        ed.commitMove(l, l.previewDx, l.previewDy, PaintTarget.PIXELS)
        renderNow(null)
        refreshLayers(thumbFor = l)
    }

    // ---------------------------------------------------------------- Auswahl & Freistellen

    fun finishSelection(points: FloatArray) = withEditor { ed ->
        val s = _state.value
        val d = ed.doc
        val sel = when (s.selectionShape) {
            SelectionShape.ELLIPSE -> Selection.ellipse(d.width, d.height, points[0], points[1], points[2], points[3])
            SelectionShape.LASSO, SelectionShape.POLYGON -> Selection.polygon(d.width, d.height, points)
            else -> Selection.rect(d.width, d.height, points[0], points[1], points[2], points[3])
        }
        commitSelection(ed, sel, tr("Auswahl"))
    }

    fun setFillTool(f: (FillToolOptions) -> FillToolOptions) = _state.update { it.copy(fillTool = f(it.fillTool)) }

    /** Füllwerkzeug an ([x], [y]). */
    fun bucketFill(x: Float, y: Float) = withEditor { ed ->
        val s = _state.value; val o = s.fillTool
        if (ed.doc.activeLayer !is de.photographics.core.doc.PixelLayer) { message(tr("Das Füllwerkzeug braucht eine Pixelebene.")); return@withEditor }
        busy(true)
        try { ed.bucketFill(x.toInt(), y.toInt(), s.color, o.tolerance, o.contiguous, s.sampleAllLayers, o.blend, o.opacity, o.antiAlias)?.let { renderNow(it) } } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    /** Magischer Radiergummi an ([x], [y]). */
    fun magicErase(x: Float, y: Float) = withEditor { ed ->
        val s = _state.value; val o = s.fillTool
        if (ed.doc.activeLayer !is de.photographics.core.doc.PixelLayer) { message(tr("Der Magische Radiergummi braucht eine Pixelebene.")); return@withEditor }
        busy(true)
        try { ed.magicErase(x.toInt(), y.toInt(), o.tolerance, o.contiguous, s.sampleAllLayers, o.opacity, o.antiAlias)?.let { renderNow(it) } } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    /** Fläche füllen (Umschalt+F5). */
    fun fillArea(content: de.photographics.core.editor.FillContent, custom: Int, blend: BlendMode, opacity: Float, preserveTransparency: Boolean) {
        if (content == de.photographics.core.editor.FillContent.CONTENT_AWARE) { contentAwareFill(); return }
        withEditor { ed ->
            val s = _state.value
            val col = content.color(s.color, s.bgColor, custom) ?: return@withEditor
            busy(true)
            try { ed.fillArea(col, blend, opacity, preserveTransparency)?.let { renderNow(it) } ?: message(tr("Nur auf Pixelebenen möglich.")) } finally { busy(false) }
            refreshLayers(ed.doc.activeLayer)
        }
    }

    /** Schnellauswahl entlang des Strichs [points]; nach der ersten Auswahl fügt jeder Strich hinzu (wie Photoshop). */
    fun quickSelect(points: FloatArray) = withEditor { ed ->
        val s = _state.value
        val d = ed.doc
        busy(true)
        try {
            val src = if (s.sampleAllLayers) d.newGrid().also { g -> Compositor.renderBands(d, d.bounds) { r, buf -> g.writeRect(r, buf) } }
                else (d.activeLayer as? RasterLayer)?.raster ?: run { message(tr("Schnellauswahl braucht eine Pixelebene oder „Alle Ebenen“.")); return@withEditor }
            val sel = de.photographics.core.selection.QuickSelect.select(src, points, s.brush.size / 2f)
            if (sel.isEmpty) return@withEditor
            val op = if (s.selectionOp == SelectionOp.REPLACE && d.selection != null) SelectionOp.ADD else s.selectionOp
            val f = if (s.featherRadius > 0f) sel.feathered(s.featherRadius) else sel
            val existing = d.selection
            ed.setSelection(if (existing != null) existing.combine(f, op) else f, tr("Schnellauswahl"))
            refreshLayers()
        } finally { busy(false) }
    }

    fun setFeather(r: Float) = _state.update { it.copy(featherRadius = r) }
    fun setWandTolerance(t: Int) = _state.update { it.copy(wandTolerance = t) }
    fun setWandContiguous(b: Boolean) = _state.update { it.copy(wandContiguous = b) }

    /** Neue Auswahl mit Weicher Kante und Verknüpfung (Neu/Hinzu/Weg) übernehmen. */
    private fun commitSelection(ed: Editor, selection: Selection, label: String) {
        val s = _state.value
        val sel = if (s.featherRadius > 0f) selection.feathered(s.featherRadius) else selection
        val existing = ed.doc.selection
        ed.setSelection(if (existing != null) existing.combine(sel, s.selectionOp) else sel, label)
        refreshLayers()
    }

    /** Zauberstab an ([x], [y]): aktive Ebene oder (Alle Ebenen) das sichtbare Bild. */
    fun magicWand(x: Float, y: Float) = withEditor { ed ->
        val s = _state.value
        val d = ed.doc
        val px = x.toInt(); val py = y.toInt()
        if (px !in 0 until d.width || py !in 0 until d.height) return@withEditor
        busy(true)
        try {
            val src = if (s.sampleAllLayers) d.newGrid().also { g -> Compositor.renderBands(d, d.bounds) { r, buf -> g.writeRect(r, buf) } }
                else (d.activeLayer as? RasterLayer)?.raster ?: run { message(tr("Zauberstab braucht eine Pixelebene oder „Alle Ebenen“.")); return@withEditor }
            commitSelection(ed, de.photographics.core.selection.MagicWand.select(src, px, py, s.wandTolerance, s.wandContiguous), tr("Zauberstab"))
        } finally { busy(false) }
    }

    /** Objektauswahl im aufgezogenen Rechteck (GrabCut auf dem sichtbaren Bild). */
    fun objectSelect(x0: Float, y0: Float, x1: Float, y1: Float) = withEditor { ed ->
        val d = ed.doc
        val r = IntRect(minOf(x0, x1).toInt(), minOf(y0, y1).toInt(), maxOf(x0, x1).toInt() + 1, maxOf(y0, y1).toInt() + 1)
        busy(true)
        try {
            val sel = de.photographics.core.selection.ObjectSelect.select(d.width, d.height, r, { rr, st -> Compositor.renderArgbSampled(d, rr, st) })
            if (sel.bounds.isEmpty) { message(tr("Kein Objekt im Rechteck gefunden.")); return@withEditor }
            commitSelection(ed, sel, tr("Objektauswahl"))
        } finally { busy(false) }
    }

    fun setGradientType(t: de.photographics.core.editor.GradientType) = _state.update { it.copy(gradientType = t) }
    fun setGradientToTransparent(b: Boolean) = _state.update { it.copy(gradientToTransparent = b) }
    fun setGradientOpacity(v: Float) = _state.update { it.copy(gradientOpacity = v) }

    /** Gewünschtes Malziel, sofern die Ebene es hat (sonst die Pixel). */
    private fun paintTargetFor(want: PaintTarget, layer: de.photographics.core.doc.Layer?, maskOk: Boolean): PaintTarget = when {
        want == PaintTarget.MASK && maskOk && layer?.mask != null -> PaintTarget.MASK
        want == PaintTarget.FILTER_MASK && maskOk && (layer as? SmartLayer)?.smartFilters?.mask != null -> PaintTarget.FILTER_MASK
        else -> PaintTarget.PIXELS
    }

    /** Verlauf von ([x0], [y0]) nach ([x1], [y1]) auf Pixel oder Maske der aktiven Ebene. */
    fun applyGradient(x0: Float, y0: Float, x1: Float, y1: Float) = withEditor { ed ->
        val s = _state.value
        val l = ed.doc.activeLayer
        val target = paintTargetFor(s.paintTarget, l, true)
        val c1 = if (s.gradientToTransparent) s.color and 0x00FFFFFF else s.bgColor
        busy(true)
        try {
            val r = ed.fillGradient(target, de.photographics.core.editor.Gradient(s.gradientType, x0, y0, x1, y1, s.color, c1), s.gradientOpacity)
            if (r == null) { message(tr("Verlauf nur auf Pixelebenen oder Masken.")); return@withEditor }
            if (target == PaintTarget.MASK) l?.let { maskThumbs.remove(it.id) }
            renderNow(r)
        } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    /** Lasso-Auswahl unabhängig von der eingestellten Form (z. B. für das Ausbessern-Werkzeug). */
    fun finishLasso(points: FloatArray) = withEditor { ed ->
        val d = ed.doc
        ed.setSelection(Selection.polygon(d.width, d.height, points))
        refreshLayers()
    }

    fun selectAll() = withEditor { it.selectAll(); refreshLayers() }
    fun deselect() = withEditor { it.deselect(); refreshLayers() }
    fun invertSelection() = withEditor { it.invertSelection(); refreshLayers() }

    /** Auswahl › Motiv bzw. Himmel: Maske aus einem Segmentierungsmodell (lädt es bei Bedarf). */
    fun selectByModel(purpose: AiPurpose) = withEditor { ed ->
        val m = ai.firstReady(purpose)
        if (m == null) { _state.update { it.copy(requestAiModels = purpose) }; return@withEditor }
        busy(true)
        try {
            val d = ed.doc
            val sel = de.photographics.core.ai.SubjectSelect.select(d.width, d.height, { rr, st -> de.photographics.core.render.Compositor.renderArgbSampled(d, rr, st) },
                de.photographics.app.ai.OnnxSegmenter(ai, m), guideSide = 1536)
            if (sel.bounds.isEmpty) message(tr("Kein Motiv gefunden.")) else ed.setSelection(sel, purpose.label)
            refreshLayers()
        } catch (t: Throwable) {
            message(tr("KI-Auswahl fehlgeschlagen: {0}", t.message ?: t.javaClass.simpleName))
        } finally { busy(false) }
    }
    fun featherSelection(r: Float) = withEditor { it.featherSelection(r); refreshLayers() }
    fun modifySelection(kind: de.photographics.core.selection.SelectionModifyKind, amount: Int, atCanvasBounds: Boolean) = withEditor { ed ->
        if (ed.doc.selection == null) { message(tr("Zuerst einen Bereich auswählen.")); return@withEditor }
        busy(true)
        try { ed.modifySelection(kind, amount, atCanvasBounds) } finally { busy(false) }
        refreshLayers()
    }

    /** Farbbereich: verkleinerte Quelle für die Vorschau. */
    class ColorRangeSource(val px: IntArray, val w: Int, val h: Int)
    /** Engine: volle Quelle des offenen Farbbereich-Dialogs (aktive Ebene oder sichtbares Bild). */
    private var colorRangeGrid: Pair<Boolean, de.photographics.core.image.TileGrid>? = null

    private fun colorRangeGridOf(d: de.photographics.core.doc.Document, all: Boolean): de.photographics.core.image.TileGrid {
        colorRangeGrid?.let { (a, g) -> if (a == all) return g }
        val g = (if (all) null else (d.activeLayer as? RasterLayer)?.raster)
            ?: d.newGrid().also { g -> Compositor.renderBands(d, d.bounds) { r, buf -> g.writeRect(r, buf) } }
        colorRangeGrid = all to g
        return g
    }

    suspend fun colorRangeSource(all: Boolean, maxW: Int, maxH: Int): ColorRangeSource? = kotlinx.coroutines.withContext(engine) {
        val d = editor?.doc ?: return@withContext null
        val g = colorRangeGridOf(d, all)
        var level = 0
        while ((d.width shr level) > maxW || (d.height shr level) > maxH) level++
        val m = if (level > 0) g.mip(level) else g
        val w = maxOf(1, (d.width + (1 shl level) - 1) shr level); val h = maxOf(1, (d.height + (1 shl level) - 1) shr level)
        ColorRangeSource(IntArray(w * h).also { m.readRect(IntRect.ofSize(w, h), it) }, w, h)
    }

    fun colorRangeApply(spec: de.photographics.core.selection.ColorRange.Spec, all: Boolean) = withEditor { ed ->
        busy(true)
        try {
            ed.colorRangeSelection(colorRangeGridOf(ed.doc, all), spec, _state.value.selectionOp)
        } finally { colorRangeGrid = null; busy(false) }
        refreshLayers()
    }

    fun colorRangeClosed() = onEngine { colorRangeGrid = null }
    fun clearSelected() = withEditor { ed -> ed.clearSelection()?.let { renderNow(it) }; refreshLayers(ed.doc.activeLayer) }
    fun fillSelected(background: Boolean = false) = withEditor { ed ->
        val s = _state.value
        ed.fillSelection(if (background) s.bgColor else s.color)?.let { renderNow(it) }; refreshLayers(ed.doc.activeLayer)
    }
    fun layerViaCopy() = withEditor { it.layerViaCopy(); fullRefresh() }
    fun layerViaCut() = withEditor { it.layerViaCut(); fullRefresh() }

    // ---------------------------------------------------------------- Zwischenablage (wie Photoshop)

    fun copy(merged: Boolean = false) = withEditor { ed ->
        val c = ed.copy(merged) ?: run { message(tr("Kein Pixel ausgewählt.")); return@withEditor }
        de.photographics.core.editor.Clipboard.clip = c
        message(tr("Kopiert ({0} × {1} px)", c.rect.width, c.rect.height))
    }

    fun cut() = withEditor { ed ->
        val c = ed.cut() ?: run { message(tr("Kein Pixel ausgewählt.")); return@withEditor }
        de.photographics.core.editor.Clipboard.clip = c
        fullRefresh()
    }

    /** Einfügen als neue Ebene; [inPlace] = an der Originalposition (Strg+Umschalt+V). */
    fun paste(inPlace: Boolean = false) = withEditor { ed ->
        val c = de.photographics.core.editor.Clipboard.clip ?: run { message(tr("Die Zwischenablage ist leer.")); return@withEditor }
        ed.paste(c, inPlace, viewVisible.takeIf { !it.isEmpty })
        fullRefresh()
    }

    fun moveSelection(dx: Int, dy: Int) = withEditor { ed -> ed.moveSelection(dx, dy); refreshLayers() }

    fun setCropRect(r: IntRect) = _state.update { it.copy(cropRect = r) }

    /** Verhältnis Breite/Höhe der aktuellen Vorgabe (mit Hoch-/Querformat) oder null. */
    private fun cropRatio(s: EditorUiState): Double? {
        val a = s.cropAspect ?: return null
        val r = a.w / a.h
        return if (s.cropPortrait == (r > 1)) 1 / r else r
    }

    /**
     * Rahmen beim Ziehen: neuer Rahmen von [ax],[ay] bis [px],[py] (mit Seitenverhältnis), oder –
     * mit [move] – den bestehenden Rahmen um den Weg verschieben.
     */
    fun cropDrag(ax: Float, ay: Float, px: Float, py: Float, move: Boolean, startRect: IntRect?) {
        val s = _state.value
        val dw = s.docWidth; val dh = s.docHeight
        if (move && startRect != null) {
            var dx = (px - ax).roundToInt(); var dy = (py - ay).roundToInt()
            if (s.cropDeleteCropped && s.cropAngle == 0f) {
                dx = dx.coerceIn(-startRect.left, dw - startRect.right); dy = dy.coerceIn(-startRect.top, dh - startRect.bottom)
            }
            _state.update { it.copy(cropRect = startRect.offset(dx, dy)) }
            return
        }
        var w = kotlin.math.abs(px - ax); var h = kotlin.math.abs(py - ay)
        cropRatio(s)?.let { r -> if (w / maxOf(h, 1e-3f) > r) w = h * r.toFloat() else h = w / r.toFloat() }
        val sx = if (px >= ax) 1 else -1; val sy = if (py >= ay) 1 else -1
        var l = minOf(ax, ax + sx * w); var t = minOf(ay, ay + sy * h)
        var rr = l + w; var b = t + h
        if (s.cropDeleteCropped && s.cropAngle == 0f) {
            // Innerhalb der Arbeitsfläche halten (bei festem Verhältnis proportional verkleinern)
            val k = minOf(1f, if (l < 0) (ax) / maxOf(1e-3f, ax - l) else 1f, if (t < 0) ay / maxOf(1e-3f, ay - t) else 1f,
                if (rr > dw) (dw - ax) / maxOf(1e-3f, rr - ax) else 1f, if (b > dh) (dh - ay) / maxOf(1e-3f, b - ay) else 1f).coerceAtLeast(0f)
            if (k < 1f) { w *= k; h *= k; l = minOf(ax, ax + sx * w); t = minOf(ay, ay + sy * h); rr = l + w; b = t + h }
        }
        _state.update { it.copy(cropRect = IntRect(l.roundToInt(), t.roundToInt(), maxOf(l.roundToInt() + 1, rr.roundToInt()), maxOf(t.roundToInt() + 1, b.roundToInt()))) }
    }

    /** Größtes Rechteck mit der Vorgabe im Rahmen bzw. in der (gedrehten) Arbeitsfläche, mittig. */
    private fun fitCrop(s: EditorUiState): IntRect {
        val (mw, mh) = de.photographics.core.editor.CropMath.maxInscribed(s.docWidth.toDouble(), s.docHeight.toDouble(), s.cropAngle.toDouble())
        var w = mw; var h = mh
        cropRatio(s)?.let { r -> if (w / h > r) w = h * r else h = w / r }
        val cx = s.docWidth / 2.0; val cy = s.docHeight / 2.0
        return IntRect((cx - w / 2).roundToInt(), (cy - h / 2).roundToInt(), (cx + w / 2).roundToInt(), (cy + h / 2).roundToInt())
    }

    fun setCropAspect(a: CropAspect?) {
        _state.update { st ->
            // „Original“: Verhältnis des Dokuments, in dessen Ausrichtung
            val portrait = if (a != null && a.label == tr("Original")) st.docHeight > st.docWidth else st.cropPortrait
            st.copy(cropAspect = a, cropPortrait = portrait, cropTarget = null)
        }
        _state.update { it.copy(cropRect = fitCrop(it)) }
    }

    fun toggleCropOrientation() { _state.update { it.copy(cropPortrait = !it.cropPortrait) }; _state.update { it.copy(cropRect = fitCrop(it)) } }
    fun setCropOverlay(o: CropOverlay) = _state.update { it.copy(cropOverlay = o) }
    fun setCropDeleteCropped(b: Boolean) = _state.update { it.copy(cropDeleteCropped = b) }

    /** Zielgröße: Seitenverhältnis daraus, nach dem Freistellen auf genau diese Pixel umrechnen. */
    fun setCropTarget(t: CropTarget?) {
        _state.update { st ->
            if (t == null) st.copy(cropTarget = null)
            else st.copy(cropTarget = t, cropAspect = CropAspect("${t.width} × ${t.height}", maxOf(t.width, t.height).toDouble(), minOf(t.width, t.height).toDouble()), cropPortrait = t.height > t.width)
        }
        _state.update { it.copy(cropRect = fitCrop(it)) }
    }

    /** Drehung des Bildes beim Freistellen; der Rahmen wird auf den größten Ausschnitt ohne leere Ecken gesetzt. */
    fun setCropAngle(deg: Float) {
        _state.update { it.copy(cropAngle = deg.coerceIn(-45f, 45f)) }
        _state.update { it.copy(cropRect = fitCrop(it)) }
    }

    fun setCropStraighten(on: Boolean) = _state.update { it.copy(cropStraighten = on) }

    /** Perspektivisch freistellen ein/aus: Ecken starten auf dem aktuellen Rahmen. */
    fun setCropPerspective(on: Boolean) = _state.update { st ->
        val r = st.cropRect ?: IntRect.ofSize(st.docWidth, st.docHeight)
        st.copy(
            cropQuad = if (on) listOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom).map { it.toFloat() } else null,
            cropAngle = 0f, cropStraighten = false,
        )
    }

    /** Ecke [i] (0 = oben links … 3 = unten links) des perspektivischen Rahmens setzen; null = alle um ([x], [y]) verschieben ab [start]. */
    fun setCropQuad(q: List<Float>) {
        val d = q.map { it.toDouble() }.toDoubleArray()
        if (de.photographics.core.image.Homography.isConvex(d)) _state.update { it.copy(cropQuad = q) }
    }

    /** Gerade ausrichten: die gezogene Linie wird waagerecht (bzw. senkrecht). */
    fun straighten(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (kotlin.math.hypot(x1 - x0, y1 - y0) < 4f) { setCropStraighten(false); return }
        val deg = de.photographics.core.editor.CropMath.straightenAngle(x0.toDouble(), y0.toDouble(), x1.toDouble(), y1.toDouble())
        _state.update { it.copy(cropStraighten = false) }
        setCropAngle(deg.toFloat())
    }

    fun applyCrop() = withEditor { ed ->
        val s = _state.value
        val r = s.cropRect ?: return@withEditor
        busy(true)
        try {
            val quad = s.cropQuad
            if (quad != null) {
                val q = quad.map { it.toDouble() }.toDoubleArray()
                fun len(i: Int, j: Int) = kotlin.math.hypot(q[j * 2] - q[i * 2], q[j * 2 + 1] - q[i * 2 + 1])
                // Zielgröße: mittlere Kantenlängen (oder die gewählte Größe)
                val ow = s.cropTarget?.width ?: ((len(0, 1) + len(3, 2)) / 2).roundToInt().coerceAtLeast(1)
                val oh = s.cropTarget?.height ?: ((len(0, 3) + len(1, 2)) / 2).roundToInt().coerceAtLeast(1)
                ed.perspectiveCrop(q, ow, oh)
            } else if (s.cropAngle == 0f) ed.crop(r, s.cropDeleteCropped)
            else ed.cropRotated(r.left + r.width / 2.0, r.top + r.height / 2.0, r.width, r.height, -s.cropAngle.toDouble())
            s.cropTarget?.let { t ->
                if (t.width != ed.doc.width || t.height != ed.doc.height) ed.resizeImage(t.width, t.height, de.photographics.core.image.ResampleMethod.LANCZOS)
                ed.doc.dpi = t.dpi
            }
        } finally { busy(false) }
        _state.update { it.copy(cropAngle = 0f, cropStraighten = false, cropQuad = null, docDpi = ed.doc.dpi) }
        documentGeometryChanged()
    }

    // ---------------------------------------------------------------- Hilfslinien

    fun addGuide(vertical: Boolean, pos: Double) = withEditor { ed ->
        if (pos < 0 || pos > (if (vertical) ed.doc.width else ed.doc.height)) return@withEditor
        ed.setGuides(tr("Neue Hilfslinie"), ed.doc.guides + de.photographics.core.doc.Guide(vertical, pos))
        refreshLayers()
    }

    /** Hilfslinie verschieben; außerhalb der Arbeitsfläche abgelegt wird sie gelöscht (wie in Photoshop). */
    fun moveGuide(index: Int, pos: Double) = withEditor { ed ->
        val g = ed.doc.guides.getOrNull(index) ?: return@withEditor
        val inside = pos >= 0 && pos <= (if (g.vertical) ed.doc.width else ed.doc.height)
        val list = ed.doc.guides.toMutableList()
        if (inside) list[index] = g.copy(position = pos) else list.removeAt(index)
        ed.setGuides(if (inside) tr("Hilfslinie verschieben") else tr("Hilfslinie löschen"), list)
        refreshLayers()
    }

    fun clearGuides() = withEditor { ed -> ed.setGuides(tr("Hilfslinien löschen"), emptyList()); refreshLayers() }

    /** Hilfslinien-Layout: Spalten und Zeilen mit Rand (Photoshop: Neues Hilfslinienlayout). */
    fun guideLayout(columns: Int, rows: Int, margin: Double, gutter: Double) = withEditor { ed ->
        val w = ed.doc.width.toDouble(); val h = ed.doc.height.toDouble()
        val list = mutableListOf<de.photographics.core.doc.Guide>()
        fun axis(vertical: Boolean, n: Int, size: Double) {
            if (n < 1) return
            if (margin > 0) { list += de.photographics.core.doc.Guide(vertical, margin); list += de.photographics.core.doc.Guide(vertical, size - margin) }
            val inner = size - 2 * margin
            val cell = (inner - gutter * (n - 1)) / n
            for (i in 1 until n) {
                val x = margin + i * cell + (i - 1) * gutter
                list += de.photographics.core.doc.Guide(vertical, x)
                if (gutter > 0) list += de.photographics.core.doc.Guide(vertical, x + gutter)
            }
        }
        axis(true, columns, w); axis(false, rows, h)
        ed.setGuides(tr("Hilfslinienlayout"), ed.doc.guides + list.filter { it.position in 0.0..(if (it.vertical) w else h) })
        refreshLayers()
    }

    /** Einrastziel für eine gezogene Hilfslinie (Ränder, Mitte, Ebenenkanten). */
    fun snapGuide(vertical: Boolean, pos: Double, tolerance: Double): Double {
        val doc = editor?.doc ?: return pos
        if (!settings.value.snap) return pos
        val t = guideTargets ?: de.photographics.core.editor.Snap.targets(doc, null, guides = false).also { guideTargets = it }
        return de.photographics.core.editor.Snap.snapValue(pos, if (vertical) t.xs else t.ys, tolerance)
    }
    private var guideTargets: de.photographics.core.editor.Snap.Targets? = null
    fun endGuideDrag() { guideTargets = null }

    fun cancelCrop() = _state.update { it.copy(tool = Tool.MOVE, cropRect = null, cropAngle = 0f, cropStraighten = false, cropQuad = null) }

    /** Bild um einen beliebigen Winkel drehen (Arbeitsfläche wächst, Ecken der Hintergrundebene in Hintergrundfarbe). */
    fun rotateArbitrary(deg: Float) = withEditor { ed ->
        busy(true)
        try { ed.rotateArbitrary(deg.toDouble(), _state.value.bgColor) } finally { busy(false) }
        documentGeometryChanged()
    }

    fun rotate(clockwise: Boolean) = withEditor { ed -> busy(true); ed.rotate(clockwise); documentGeometryChanged(); busy(false) }
    fun flip(horizontal: Boolean) = withEditor { ed -> busy(true); ed.flip(horizontal); fullRefresh(); busy(false) }
    fun resizeImage(w: Int, h: Int, method: ResampleMethod, useAi: Boolean, dpi: Float) = withEditor { ed ->
        busy(true)
        try {
            val upscaler = if (useAi) {
                val m = ai.firstReady(AiPurpose.UPSCALE, _state.value.aiUpscaleModel)
                if (m == null) { _state.update { it.copy(requestAiModels = AiPurpose.UPSCALE) }; return@withEditor }
                _state.update { it.copy(progress = 0f, progressLabel = tr("KI-Hochskalierung ({0})", m.title)) }
                OnnxUpscaler(ai, m) { p -> _state.update { it.copy(progress = p) } }
            } else null
            ed.resizeImage(w, h, method, upscaler)
            ed.doc.dpi = dpi
            documentGeometryChanged()
        } finally {
            busy(false)
            _state.update { it.copy(progress = null, progressLabel = null, docDpi = editor?.doc?.dpi ?: 72f) }
        }
    }

    fun resizeCanvas(w: Int, h: Int, ax: Float, ay: Float, extension: Int? = null) = withEditor { ed -> ed.resizeCanvas(w, h, ax, ay, extension); documentGeometryChanged() }
    fun flatten() = withEditor { ed -> ed.flatten(); fullRefresh() }

    // ---------------------------------------------------------------- Ebenen

    private fun layerById(ed: Editor, id: Int) = ed.doc.findLayer(id)

    fun selectLayer(id: Int) = withEditor { ed -> ed.setActive(layerById(ed, id)); refreshLayers() }
    fun addLayer() = withEditor { it.addLayer(); it.recordStep(de.photographics.core.actions.ActionStep(de.photographics.core.actions.ActionCommands.NEW_LAYER)); refreshLayers() }
    fun addGroup() = withEditor { it.addGroup(); refreshLayers() }
    fun groupActive() = withEditor { it.groupActive(); fullRefresh() }
    fun duplicateLayer() = withEditor { it.duplicateLayer(); fullRefresh() }
    fun deleteLayer() = withEditor { it.deleteLayer(); fullRefresh() }
    fun mergeDown() = withEditor { ed ->
        if (!ed.mergeDown()) message(tr("Darunter liegt keine Pixelebene.")) else fullRefresh()
    }

    fun moveLayer(id: Int, up: Boolean) = withEditor { ed ->
        layerById(ed, id)?.let { ed.moveLayer(it, up) }
        fullRefresh()
    }

    /** Ablageort beim Ziehen im Ebenenbedienfeld, bezogen auf die Zielzeile. */
    enum class LayerDrop { ABOVE, BELOW, INTO }

    /**
     * Drag & Drop im Ebenenbedienfeld: Ebene [id] über/unter die Zeile [targetId] oder in die
     * Gruppe [targetId] (oben) legen. Unter einer aufgeklappten Gruppe heißt optisch: oberste Ebene darin.
     */
    fun dropLayer(id: Int, targetId: Int, where: LayerDrop) = withEditor { ed ->
        if (id == targetId) return@withEditor
        val l = layerById(ed, id) ?: return@withEditor
        val t = layerById(ed, targetId) ?: return@withEditor
        val tp = ed.doc.parentOf(t)
        val (parent, index) = when {
            where == LayerDrop.INTO && t is GroupLayer -> t to t.children.size
            where == LayerDrop.BELOW && t is GroupLayer && t.expanded -> t to t.children.size
            where == LayerDrop.ABOVE -> tp to tp.children.indexOf(t) + 1
            else -> tp to tp.children.indexOf(t)
        }
        if (ed.moveLayersTo(listOf(l), parent, index)) {
            if (parent !== ed.doc.root) (parent as? GroupLayer)?.expanded = true
            fullRefresh()
        }
    }

    /** Aktive Ebene ganz nach oben/unten innerhalb ihrer Gruppe (Strg+Umschalt+] / [). */
    fun moveLayerToEdge(front: Boolean) = withEditor { ed ->
        val l = ed.doc.activeLayer ?: return@withEditor
        val p = ed.doc.parentOf(l)
        if (ed.moveLayersTo(listOf(l), p, if (front) p.children.size else 0)) fullRefresh()
    }

    /** Ebene über/unter der aktiven in der Liste auswählen (Alt+] / [). */
    fun selectAdjacentLayer(up: Boolean) {
        val ls = _state.value.layers
        val i = ls.indexOfFirst { it.id == _state.value.activeLayerId }
        val j = if (i < 0) 0 else if (up) i - 1 else i + 1
        ls.getOrNull(j)?.let { selectLayer(it.id) }
    }

    fun toggleVisibility(id: Int) = withEditor { ed ->
        val l = layerById(ed, id) ?: return@withEditor
        ed.setProps(l, if (l.visible) tr("Ebene ausblenden") else tr("Ebene einblenden")) { visible = !visible }
        renderNow(null); refreshLayers()
    }

    // ---------------------------------------------------------------- Protokoll und Schnappschüsse

    /** Zu einem Protokollschritt springen: [index] in [EditorUiState.historySteps] + [EditorUiState.redoSteps]; -1 = vor dem ersten Schritt. */
    fun jumpHistory(index: Int) = withEditor { ed ->
        if (settleFloating(ed, commit = false)) return@withEditor
        endAdjustEdit(ed)
        val cur = ed.history.entries.size - 1
        val w = ed.doc.width; val h = ed.doc.height
        val dirty = if (index < cur) ed.stepHistory(cur - index, 0) else ed.stepHistory(0, index - cur)
        if (dirty != null) afterHistoryJump(ed, w, h, dirty) else refreshLayers()
    }

    fun takeSnapshot() = withEditor { ed ->
        settleFloating(ed, commit = true)
        val n = ed.snapshots.count { !it.auto } + 1
        busy(true)
        try {
            ed.takeSnapshot(tr("Schnappschuss {0}", n))
        } catch (e: OutOfMemoryError) {
            message(tr("Zu wenig Speicher für einen Schnappschuss.")); return@withEditor
        } finally { busy(false) }
        refreshLayers()
        message(tr("Schnappschuss {0} angelegt – zum Vergleichen gedrückt halten.", n))
    }

    fun deleteSnapshot(index: Int) = withEditor { ed ->
        ed.snapshots.getOrNull(index)?.let { ed.deleteSnapshot(it) }
        if (_state.value.comparing != null) endSnapshotCompare()
        refreshLayers()
    }

    fun renameSnapshot(index: Int, name: String) = withEditor { ed ->
        val s = ed.snapshots.getOrNull(index) ?: return@withEditor
        ed.snapshots[index] = de.photographics.core.history.DocSnapshot(name.ifBlank { s.name }, s.image, s.width, s.height, s.auto)
        refreshLayers()
    }

    /** Schnappschuss als neues Dokument in einem eigenen Reiter (eine Ebene). */
    fun openSnapshot(index: Int) = onEngine {
        val ed = editor ?: return@onEngine
        val snap = ed.snapshots.getOrNull(index) ?: return@onEngine
        settleFloating(ed, commit = true)
        val doc = ed.snapshotDocument(snap)
        val name = _state.value.fileName.substringBeforeLast('.') + " – " + snap.name
        prepareTab()
        docTarget = null
        setDocument(doc, name, emptyList(), autoSnapshot = false)
        editor?.history?.markUnsaved()
        refreshLayers()   // „ungespeichert“ neu berechnen (Punkt im Titel und Reiter)
        rebuildProof()
        _state.update { it.copy(saveTarget = null, showStart = false) }
        publishTabs()
    }

    /** Vorher/Nachher: Schnappschuss [index] statt des aktuellen Stands zeigen (solange gedrückt gehalten). */
    fun beginSnapshotCompare(index: Int = 0) = withEditor { ed ->
        val snap = ed.snapshots.getOrNull(index) ?: run {
            message(tr("Noch kein Schnappschuss – im Protokoll einen anlegen.")); return@withEditor
        }
        val bmp = bitmap ?: return@withEditor
        settleFloating(ed, commit = true)
        dropLiveBelow(); dropGpu(); resetDetail()
        val s = displayScale
        val out = IntRect(0, 0, bmp.width, bmp.height)
        val bandH = maxOf(1, 65_536 / maxOf(1, out.width))
        if (snap.width == ed.doc.width && snap.height == ed.doc.height) {
            // Gleiche Größe: wie das Dokument über die Mipmaps rendern
            val tmp = Document(snap.width, snap.height).also { it.root.add(PixelLayer("", snap.image)) }
            if (s > 1) Compositor.prepare(tmp, s, out)
            var y = 0
            while (y < out.height) {
                val band = IntRect(0, y, out.width, minOf(out.height, y + bandH))
                val px = if (s > 1) Compositor.renderArgbSampled(tmp, band, s) else Compositor.renderArgb(tmp, band)
                applyProof(px)
                bmp.setPixels(px, 0, band.width, band.left, band.top, band.width, band.height)
                y = band.bottom
            }
        } else {
            // Andere Größe (z. B. inzwischen freigestellt): auf die Anzeige skaliert
            val g = de.photographics.core.image.Resample.resizeGrid(snap.image, out.width, out.height, de.photographics.core.image.ResampleMethod.BILINEAR)
            var y = 0
            while (y < out.height) {
                val band = IntRect(0, y, out.width, minOf(out.height, y + bandH))
                val px = IntArray(band.width * band.height).also { g.readRect(band, it) }
                applyProof(px)
                bmp.setPixels(px, 0, band.width, band.left, band.top, band.width, band.height)
                y = band.bottom
            }
        }
        _state.update { it.copy(comparing = index) }
        bumpRender()
    }

    fun endSnapshotCompare() = withEditor {
        if (_state.value.comparing == null) return@withEditor
        _state.update { it.copy(comparing = null) }
        renderNow(null)
    }

    // ---------------------------------------------------------------- Retusche-Ebenen

    /** Frequenztrennung anlegen (Gruppe mit Tiefen und Höhen über der aktiven Ebene). */
    fun addFrequencySeparation(radius: Float, fromVisible: Boolean) = withEditor { ed ->
        settleFloating(ed, commit = true)
        busy(true)
        try {
            if (ed.addFrequencySeparation(radius, fromVisible) == null) {
                message(tr("Dafür muss eine Pixelebene aktiv sein – oder „Sichtbares Bild“ wählen."))
                return@withEditor
            }
            renderNow(null); refreshLayers()
            message(tr("Frequenztrennung angelegt: Struktur und Farbe & Ton sind getrennte Ebenen."))
        } finally { busy(false) }
    }

    /** Ebene zum Abwedeln und Nachbelichten; Pinsel mit Weiß und geringer Deckkraft vorbereiten. */
    fun addDodgeBurnLayer() = withEditor { ed ->
        settleFloating(ed, commit = true)
        ed.addDodgeBurnLayer()
        renderNow(null); refreshLayers()
        withContext(kotlinx.coroutines.Dispatchers.Main) {
            selectTool(Tool.BRUSH)
            _state.update { it.copy(color = 0xFFFFFFFF.toInt(), bgColor = 0xFF000000.toInt(), brush = it.brush.copy(opacity = 0.08f)) }
        }
        message(tr("Weiß hellt auf, Schwarz dunkelt ab (X tauscht die Farben). Deckkraft 8 %."))
    }

    /** Hilfsebenen (Schwarzweiß, Kontrast) anlegen bzw. ein-/ausblenden. */
    fun toggleRetouchHelpers() = withEditor { ed ->
        val g = ed.retouchHelpers()
        if (g == null) ed.addRetouchHelpers()
        else ed.setProps(g, if (g.visible) tr("Ebene ausblenden") else tr("Ebene einblenden")) { visible = !visible }
        renderNow(null); refreshLayers()
    }

    fun toggleExpanded(id: Int) = withEditor { ed ->
        (layerById(ed, id) as? GroupLayer)?.let { it.expanded = !it.expanded }
        refreshLayers()
    }

    fun renameLayer(id: Int, name: String) = withEditor { ed ->
        layerById(ed, id)?.let { l -> ed.setProps(l, tr("Ebene umbenennen")) { this.name = name } }
        refreshLayers()
    }

    // ---------------------------------------------------------------- Vorher/Nachher

    private var adjustNew = false
    private var styleLayerId = -1
    /** Engine: nimmt den laufenden Vergleich zurück (null = keiner aktiv). */
    private var compareUndo: (() -> Unit)? = null

    /** Engine: Vergleich beenden, bevor eine Vorschau weiterläuft oder übernommen wird. */
    private fun endCompare() { compareUndo?.invoke(); compareUndo = null }

    /**
     * Gedrückt halten zum Vergleichen: [on] zeigt den Stand vor der laufenden Vorschau (Filter,
     * Einstellungsebene – eine neue ganz ohne sie –, Ebenenstil), false wieder die Vorschau.
     */
    fun compare(on: Boolean) = withEditor { ed ->
        filterJob?.join(); adjustJob?.join(); styleJob?.join(); smartJob?.join()
        if (!on) {
            val u = compareUndo ?: return@withEditor
            u(); compareUndo = null
            if (filterTx != null) renderNow(filterRegion) else renderLive(null)
            return@withEditor
        }
        if (compareUndo != null) return@withEditor
        val tx = filterTx
        val adj = _state.value.adjustEdit?.let { ed.doc.findLayer(it.layerId) as? AdjustmentLayer }
        val before = adjustBefore
        val styleL = styleBefore?.let { layerById(ed, styleLayerId) }
        val sm = smartEdit?.let { e -> (ed.doc.findLayer(e.layerId) as? SmartLayer)?.let { it to e.before } }
        when {
            sm != null -> {
                val (l, before) = sm
                val cur = l.smartFilters; l.smartFilters = before; compareUndo = { l.smartFilters = cur }
                renderLive(null)
            }
            tx != null -> { tx.swapOriginals(); compareUndo = { tx.swapOriginals() }; renderNow(filterRegion) }
            adj != null && before != null -> {
                if (adjustNew) { val v = adj.visible; adj.visible = false; compareUndo = { adj.visible = v } }
                else { val cur = adj.adjustment; adj.adjustment = before; compareUndo = { adj.adjustment = cur } }
                renderLive(null)
            }
            styleL != null -> {
                val cur = styleL.preservedBlocks; styleL.preservedBlocks = styleBefore!!; compareUndo = { styleL.preservedBlocks = cur }
                renderLive(null)
            }
        }
    }

    // ---------------------------------------------------------------- Ebenenstil

    /** Engine: Blöcke der Ebene vor dem Öffnen des Ebenenstils (für Abbrechen und den Verlauf). */
    private var styleBefore: List<de.photographics.core.psd.PsdTaggedBlock>? = null
    private var styleJob: Job? = null

    /** Ebenenstil von [id] öffnen: [onReady] (Hauptthread) erhält die aktuellen Effekte. */
    fun openLayerStyle(id: Int, onReady: (de.photographics.core.doc.LayerEffects) -> Unit) = withEditor { ed ->
        val l = layerById(ed, id) ?: return@withEditor
        styleBefore = l.preservedBlocks; styleLayerId = id
        val fx = l.effects ?: de.photographics.core.doc.LayerEffects()
        withContext(kotlinx.coroutines.Dispatchers.Main) { onReady(fx) }
    }

    fun previewLayerStyle(id: Int, fx: de.photographics.core.doc.LayerEffects) {
        styleJob?.cancel()
        styleJob = withEditor { ed ->
            endCompare()
            val l = layerById(ed, id) ?: return@withEditor
            ed.previewEffects(l, fx)
            renderLive(null)
        }
    }

    fun finishLayerStyle(id: Int, commit: Boolean) = withEditor { ed ->
        styleJob?.join()
        endCompare()
        val l = layerById(ed, id) ?: return@withEditor
        val before = styleBefore ?: return@withEditor
        styleBefore = null
        if (commit) ed.commitEffects(l, before) else l.preservedBlocks = before
        renderNow(null); refreshLayers()
    }

    fun setBlendMode(id: Int, mode: BlendMode) = withEditor { ed ->
        layerById(ed, id)?.let { l -> ed.setProps(l, tr("Mischmodus")) { blendMode = mode } }
        renderNow(null); refreshLayers()
    }

    /** Erweiterte Fülloptionen (je Änderung ein Protokollschritt „Fülloptionen“). */
    fun setBlendOptions(id: Int, knockout: Int? = null, interior: Boolean? = null, clipped: Boolean? = null) = withEditor { ed ->
        layerById(ed, id)?.let { l ->
            ed.setProps(l, tr("Fülloptionen")) {
                knockout?.let { this.knockout = it }; interior?.let { blendInterior = it }; clipped?.let { blendClipped = it }
            }
        }
        renderNow(null); refreshLayers()
    }

    fun toggleClipping(id: Int) = withEditor { ed ->
        val l = layerById(ed, id) ?: return@withEditor
        if (!ed.setClipping(l, !l.clipped)) message(tr("Die unterste Ebene einer Gruppe kann keine Schnittmaske sein."))
        renderNow(null); refreshLayers()
    }

    /** Strg+Alt+G: Schnittmaske für die aktive Ebene erstellen bzw. zurückwandeln. */
    fun toggleClippingActive() = withEditor { ed -> ed.doc.activeLayer?.let { toggleClipping(it.id) } }

    fun toggleMaskLink(id: Int) = withEditor { ed ->
        layerById(ed, id)?.let { ed.toggleMaskLink(it) }
        refreshLayers()
    }

    fun toggleLockTransparency(id: Int) = withEditor { ed ->
        layerById(ed, id)?.let { l -> ed.setProps(l, tr("Transparenz fixieren")) { lockTransparency = !lockTransparency } }
        refreshLayers()
    }

    /** Live-Änderung von Deckkraft/Fläche während ein Regler gezogen wird. */
    fun setOpacityLive(id: Int, opacity: Float? = null, fill: Float? = null) = withEditor { ed ->
        val l = layerById(ed, id) ?: return@withEditor
        if (propEditLayer !== l) {
            propEditLayer?.let { prev -> propEditBefore?.let { ed.commitProps(prev, it) } }
            propEditLayer = l; propEditBefore = l.props()
        }
        opacity?.let { l.opacity = it }
        fill?.let { l.fillOpacity = it }
        requestRender(null, live = true, layer = l)
        refreshLayers()
    }

    fun endOpacityEdit() = withEditor { ed ->
        val l = propEditLayer ?: return@withEditor
        propEditBefore?.let { ed.commitProps(l, it, tr("Deckkraft")) }
        propEditLayer = null; propEditBefore = null
        refreshLayers()
    }

    fun addMask(fromSelection: Boolean) = withEditor { ed ->
        ed.addMask(fromSelection)
        _state.update { it.copy(paintTarget = PaintTarget.MASK) }
        fullRefresh()
    }

    fun deleteMask() = withEditor { it.deleteMask(); fullRefresh() }

    /** Vektormaske (Photoshop: Ebene › Vektormaske): alles einblenden/ausblenden oder aus dem gewählten Pfad. */
    fun addVectorMask(kind: de.photographics.core.editor.Editor.VectorMaskKind) = withEditor { ed ->
        val st = _state.value
        val path = if (st.selectedPath >= 0) ed.doc.paths.getOrNull(st.selectedPath)?.path else ed.doc.workPath
        if (!ed.addVectorMask(kind, path) && kind == de.photographics.core.editor.Editor.VectorMaskKind.CURRENT_PATH)
            message(tr("Kein Pfad gewählt – erst im Pfade-Bedienfeld einen Pfad wählen oder zeichnen."))
        fullRefresh()
    }
    fun toggleVectorMask(id: Int) = withEditor { ed ->
        layerById(ed, id)?.let { l -> ed.doc.activeLayer = l; l.vectorMask?.let { ed.setVectorMaskEnabled(!it.enabled) } }
        fullRefresh()
    }
    fun rasterizeVectorMask() = withEditor { it.rasterizeVectorMask(); fullRefresh() }
    fun deleteVectorMask() = withEditor { it.deleteVectorMask(); fullRefresh() }
    fun applyMask() = withEditor { it.applyMask(); fullRefresh() }

    fun toggleMaskEnabled(id: Int) = withEditor { ed ->
        layerById(ed, id)?.let { l -> if (l.mask != null) ed.setProps(l, tr("Maske aktivieren/deaktivieren")) { mask?.enabled = !(mask?.enabled ?: true) } }
        renderNow(null); refreshLayers()
    }

    // ---------------------------------------------------------------- Formen, Zeichenstift, Pfade, Kanäle

    /** Bild → Modus: 8 oder 16 Bit je Kanal. */
    fun setBitDepth(d: Int) = withEditor { ed -> ed.setBitDepth(d); renderNow(null); refreshLayers() }

    fun setShapeOptions(f: (ShapeOptions) -> ShapeOptions) = _state.update { it.copy(shapeOptions = f(it.shapeOptions)) }

    /** Form aus einem Zug ([shift] gleichseitig bzw. 45°, [fromCenter] vom Mittelpunkt). */
    fun shapeFromDrag(x0: Double, y0: Double, x1: Double, y1: Double, shift: Boolean, fromCenter: Boolean): de.photographics.core.vector.VectorPath {
        val o = _state.value.shapeOptions
        if (o.kind == ShapeKind.LINE) {
            var ex = x1; var ey = y1
            if (shift) {
                val a = Math.round(kotlin.math.atan2(y1 - y0, x1 - x0) / (Math.PI / 4)) * (Math.PI / 4); val len = kotlin.math.hypot(x1 - x0, y1 - y0)
                ex = x0 + len * kotlin.math.cos(a); ey = y0 + len * kotlin.math.sin(a)
            }
            return de.photographics.core.vector.VectorPath.line(x0, y0, ex, ey, o.lineWidth.toDouble())
        }
        var dx = x1 - x0; var dy = y1 - y0
        if (shift) { val s = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)); dx = if (dx < 0) -s else s; dy = if (dy < 0) -s else s }
        val l: Double; val t: Double; val r: Double; val b: Double
        if (fromCenter) { l = x0 - kotlin.math.abs(dx); r = x0 + kotlin.math.abs(dx); t = y0 - kotlin.math.abs(dy); b = y0 + kotlin.math.abs(dy) }
        else { l = minOf(x0, x0 + dx); r = maxOf(x0, x0 + dx); t = minOf(y0, y0 + dy); b = maxOf(y0, y0 + dy) }
        return when (o.kind) {
            ShapeKind.ELLIPSE -> de.photographics.core.vector.VectorPath.ellipse(l, t, r, b)
            ShapeKind.POLYGON -> de.photographics.core.vector.VectorPath.polygon(l, t, r, b, o.sides, if (o.starIndent > 0) 1.0 - o.starIndent / 100.0 else 1.0)
            else -> de.photographics.core.vector.VectorPath.rect(l, t, r, b, o.cornerRadius.toDouble())
        }
    }

    /** Neue Formebene (Modus „Form“) oder Teilpfad des Arbeitspfads. */
    fun createShape(p: de.photographics.core.vector.VectorPath) {
        if (p.isEmpty) return
        val s = _state.value; val o = s.shapeOptions
        withEditor { ed ->
            if (o.layerMode) {
                val stroke = if (o.stroke) de.photographics.core.vector.ShapeStroke(o.strokeWidth, o.strokeColor, o.strokeAlign) else null
                ed.addShapeLayer(p, if (o.fill || stroke == null) s.color else null, stroke)
                renderNow(null)
            } else {
                ed.setWorkPath(de.photographics.core.vector.VectorPath((ed.doc.workPath?.subpaths ?: emptyList()) + p.subpaths.map { it.copy(op = o.pathOp) }))
                _state.update { it.copy(selectedPath = -1) }
            }
            refreshLayers()
        }
    }

    /** Füllung und Kontur der aktiven Formebene aus den Werkzeugeinstellungen. */
    fun applyShapeStyleToActive() {
        val s = _state.value; val o = s.shapeOptions
        withEditor { ed ->
            val l = ed.doc.activeLayer as? de.photographics.core.doc.ShapeLayer ?: return@withEditor
            val stroke = if (o.stroke) de.photographics.core.vector.ShapeStroke(o.strokeWidth, o.strokeColor, o.strokeAlign) else null
            ed.setShapeStyle(l, if (o.fill || stroke == null) s.color else null, stroke)
            renderNow(null); refreshLayers(thumbFor = l)
        }
    }

    // Zeichenstift: Teilpfad im Hauptthread sammeln, beim Abschließen übernehmen
    fun penAdd(x: Double, y: Double) = _state.update { it.copy(penAnchors = it.penAnchors + de.photographics.core.vector.Anchor(x, y)) }
    fun penHandle(x: Double, y: Double) = _state.update { st ->
        val a = st.penAnchors.lastOrNull() ?: return@update st
        st.copy(penAnchors = st.penAnchors.dropLast(1) + a.copy(outX = x, outY = y, inX = 2 * a.x - x, inY = 2 * a.y - y, smooth = true))
    }
    fun penUndo() = _state.update { it.copy(penAnchors = it.penAnchors.dropLast(1)) }
    fun penCancel() = _state.update { it.copy(penAnchors = emptyList()) }

    fun penFinish(closed: Boolean) {
        val s = _state.value
        val p = s.penAnchors
        _state.update { it.copy(penAnchors = emptyList()) }
        if (p.size < 2) return
        val o = s.shapeOptions
        val sub = de.photographics.core.vector.SubPath(p, closed, if (o.layerMode) de.photographics.core.vector.PathOp.ADD else o.pathOp)
        val sel = s.selectedPath
        withEditor { ed ->
            if (o.layerMode) {
                val stroke = if (o.stroke || !closed) de.photographics.core.vector.ShapeStroke(o.strokeWidth, o.strokeColor, if (closed) o.strokeAlign else de.photographics.core.vector.ShapeStroke.Align.CENTER) else null
                ed.addShapeLayer(de.photographics.core.vector.VectorPath(listOf(sub)), if (closed && (o.fill || stroke == null)) s.color else null, stroke)
                renderNow(null)
            } else if (sel >= 0 && sel < ed.doc.paths.size) {
                ed.setPaths(ed.doc.paths.toMutableList().also { it[sel] = it[sel].copy(path = de.photographics.core.vector.VectorPath(it[sel].path.subpaths + sub)) }, tr("Zeichenstift"))
            } else ed.setWorkPath(de.photographics.core.vector.VectorPath((ed.doc.workPath?.subpaths ?: emptyList()) + sub), tr("Zeichenstift"))
            refreshLayers()
        }
    }

    /** Pfad, den der Zeichenstift beim Verschieben von Ankern bearbeitet: aktive Form, sonst der gewählte Pfad. */
    fun targetPath(): de.photographics.core.vector.VectorPath? = _state.value.let { st -> st.shapePath ?: if (st.selectedPath >= 0) st.paths.getOrNull(st.selectedPath)?.path else st.workPath }

    fun commitTargetPath(p: de.photographics.core.vector.VectorPath) {
        val sel = _state.value.selectedPath
        withEditor { ed ->
            val l = ed.doc.activeLayer
            when {
                l is de.photographics.core.doc.ShapeLayer -> { ed.setShapePath(l, p); renderNow(null) }
                sel >= 0 && sel < ed.doc.paths.size -> ed.setPaths(ed.doc.paths.toMutableList().also { it[sel] = it[sel].copy(path = p) }, tr("Pfad bearbeiten"))
                else -> ed.setWorkPath(p, tr("Pfad bearbeiten"))
            }
            refreshLayers()
        }
    }

    fun selectPath(i: Int) = _state.update { it.copy(selectedPath = i) }
    private fun selectedPathOrNull(ed: Editor) = _state.value.selectedPath.let { i -> if (i >= 0) ed.doc.paths.getOrNull(i)?.path else ed.doc.workPath }
    fun pathToSelection() = withEditor { ed -> selectedPathOrNull(ed)?.let { ed.selectionFromPath(it, _state.value.selectionOp, _state.value.featherRadius) } ?: message(tr("Kein Pfad vorhanden.")); refreshLayers() }
    fun fillPath() { val c = _state.value.color; withEditor { ed -> selectedPathOrNull(ed)?.let { p -> ed.fillPath(p, c)?.let { renderNow(it); refreshLayers(ed.doc.activeLayer) } ?: message(tr("Nur auf Pixelebenen möglich.")) } } }
    fun strokePath() { val c = _state.value.color; val w = _state.value.brush.size; withEditor { ed -> selectedPathOrNull(ed)?.let { p -> ed.strokePath(p, c, w)?.let { renderNow(it); refreshLayers(ed.doc.activeLayer) } ?: message(tr("Nur auf Pixelebenen möglich.")) } } }
    fun pathFromSelection() = withEditor { ed -> ed.pathFromSelection(); _state.update { it.copy(selectedPath = -1) }; refreshLayers() }
    fun saveWorkPath(name: String) = withEditor { ed -> ed.saveWorkPath(name); _state.update { it.copy(selectedPath = ed.doc.paths.size - 1) }; refreshLayers() }
    /** Beschneidungspfad: gesicherter Pfad [i] (-1 = keiner), Kurvennäherung [flatness] (0 = Drucker). */
    fun setClippingPath(i: Int, flatness: Float) = withEditor { ed -> ed.setClippingPath(i, flatness); refreshLayers() }

    fun renamePath(i: Int, name: String) = withEditor { ed -> if (i in ed.doc.paths.indices) ed.setPaths(ed.doc.paths.toMutableList().also { it[i] = it[i].copy(name = name) }, tr("Pfad umbenennen")); refreshLayers() }
    fun deletePath() {
        val sel = _state.value.selectedPath
        withEditor { ed -> if (sel >= 0) ed.setPaths(ed.doc.paths.filterIndexed { i, _ -> i != sel }, tr("Pfad löschen")) else ed.setWorkPath(null, tr("Arbeitspfad löschen")); _state.update { it.copy(selectedPath = -1) }; refreshLayers() }
    }

    fun saveSelectionChannel() = withEditor { ed -> if (ed.doc.selection == null) message(tr("Zuerst einen Bereich auswählen.")) else ed.saveSelectionAsChannel(); refreshLayers() }
    fun channelToSelection(i: Int) = withEditor { ed -> ed.selectionFromChannel(i, _state.value.selectionOp); refreshLayers() }
    fun deleteChannel(i: Int) = withEditor { ed -> ed.setChannels(ed.doc.channels.filterIndexed { k, _ -> k != i }, tr("Kanal löschen")); refreshLayers() }
    fun renameChannel(i: Int, name: String) = withEditor { ed -> if (i in ed.doc.channels.indices) ed.setChannels(ed.doc.channels.toMutableList().also { it[i] = it[i].copy(name = name) }, tr("Kanal umbenennen")); refreshLayers() }
    fun setChannelView(v: Int) { _state.update { it.copy(channelView = v) }; withEditor { renderNow(null) } }

    // ---------------------------------------------------------------- Filtergalerie

    /** Ausgangsbild der Galerie-Vorschau: ARGB, Größe, Lage im Dokument, Maßstab (verkleinert < 1). */
    class GallerySource(val px: IntArray, val w: Int, val h: Int, val ox: Int, val oy: Int, val scale: Float)

    /** Engine: Galerie-Smartfilter, der gerade nachgeregelt wird, mit dem Bild der Filter darunter als Quelle. */
    private class GalleryTarget(val layerId: Int, val index: Int, val below: de.photographics.core.image.TileGrid)
    @Volatile private var galleryTarget: GalleryTarget? = null

    /** Filtergalerie geschlossen: Nachregeln beenden. */
    fun galleryClosed() = onEngine { galleryTarget = null }

    /**
     * Aktive Pixelebene verkleinert auf die Vorschaufläche [boxW]×[boxH] (ganzes Bild) und als
     * 100-%-Ausschnitt in Größe der Fläche um die Ansichtsmitte; null = keine Pixelebene.
     */
    suspend fun gallerySources(boxW: Int, boxH: Int): Pair<GallerySource, GallerySource>? = kotlinx.coroutines.withContext(engine) {
        val ed = editor ?: return@withContext null
        // Smartobjekt: sein Bild (mit den vorhandenen Smartfiltern) – die Galerie kommt oben dazu
        val src = galleryTarget?.below ?: (ed.doc.activeLayer as? PixelLayer)?.pixels ?: (ed.doc.activeLayer as? SmartLayer)?.raster ?: run {
            message(tr("Filter benötigen eine Pixelebene oder ein Smartobjekt (Text ggf. rastern oder eine Einstellungsebene verwenden)."))
            return@withContext null
        }
        val d = ed.doc
        val bw = boxW.coerceIn(64, 4096); val bh = boxH.coerceIn(64, 4096)
        // Zielgröße in Pixeln der Fläche; über die größte Mip-Stufe, die noch nicht kleiner ist, dann gefiltert verkleinern
        val s = minOf(1f, bw.toFloat() / d.width, bh.toFloat() / d.height)
        val tw = maxOf(1, (d.width * s).roundToInt()); val th = maxOf(1, (d.height * s).roundToInt())
        var level = 0
        while ((d.width shr (level + 1)) >= tw && (d.height shr (level + 1)) >= th) level++
        val m = if (level > 0) src.mip(level) else src
        val fw = (d.width + (1 shl level) - 1) shr level; val fh = (d.height + (1 shl level) - 1) shr level
        val mipPx = IntArray(fw * fh).also { m.readRect(IntRect.ofSize(fw, fh), it) }
        val fit = if (fw == tw && fh == th) GallerySource(mipPx, fw, fh, 0, 0, 1f / (1 shl level)) else {
            val src = android.graphics.Bitmap.createBitmap(mipPx, fw, fh, android.graphics.Bitmap.Config.ARGB_8888)
            val dst = android.graphics.Bitmap.createScaledBitmap(src, tw, th, true)
            val px = IntArray(tw * th).also { dst.getPixels(it, 0, tw, 0, 0, tw, th) }
            src.recycle(); if (dst !== src) dst.recycle()
            GallerySource(px, tw, th, 0, 0, tw.toFloat() / d.width)
        }
        val cw = minOf(d.width, bw); val ch = minOf(d.height, bh)
        val v = viewVisible.takeIf { !it.isEmpty } ?: d.bounds
        val cx = ((v.left + v.right) / 2 - cw / 2).coerceIn(0, d.width - cw); val cy = ((v.top + v.bottom) / 2 - ch / 2).coerceIn(0, d.height - ch)
        fit to GallerySource(IntArray(cw * ch).also { src.readRect(IntRect(cx, cy, cx + cw, cy + ch), it) }, cw, ch, cx, cy, 1f)
    }

    /**
     * Freier Zoom der Filtergalerie: Ausschnitt [rw]×[rh] in voller Auflösung um ([cx], [cy])
     * (Dokumentpixel, am Rand eingepasst); null = keine Pixelebene.
     */
    suspend fun galleryDetail(cx: Int, cy: Int, rw: Int, rh: Int): GallerySource? = kotlinx.coroutines.withContext(engine) {
        val ed = editor ?: return@withContext null
        val src = galleryTarget?.below ?: (ed.doc.activeLayer as? PixelLayer)?.pixels ?: (ed.doc.activeLayer as? SmartLayer)?.raster ?: return@withContext null
        val d = ed.doc
        val w = rw.coerceIn(1, d.width); val h = rh.coerceIn(1, d.height)
        val x = (cx - w / 2).coerceIn(0, d.width - w); val y = (cy - h / 2).coerceIn(0, d.height - h)
        GallerySource(IntArray(w * h).also { src.readRect(IntRect(x, y, x + w, y + h), it) }, w, h, x, y, 1f)
    }

    /**
     * Vorschau „ganzes Bild“ genau wie nach „Anwenden“: in voller Auflösung gerechnet und auf
     * [w]×[h] gemittelt (null = abgebrochen oder keine Pixelebene). Läuft neben der Engine (nur lesend).
     */
    suspend fun galleryExact(chain: de.photographics.core.filters.GalleryChain, w: Int, h: Int): IntArray? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val ed = editor ?: return@withContext null
        val job = coroutineContext[Job]
        val smart = galleryTarget?.below ?: (ed.doc.activeLayer as? SmartLayer)?.raster
        if (smart != null) {
            // Smartfilter wirken ohne Auswahl auf das ganze Smartobjekt
            val d = de.photographics.core.doc.Document(ed.doc.width, ed.doc.height)
            return@withContext de.photographics.core.filters.FilterRunner.previewScaled(d, PixelLayer("", smart), chain, w, h) { job?.isActive == false }
        }
        val l = ed.doc.activeLayer as? PixelLayer ?: return@withContext null
        de.photographics.core.filters.FilterRunner.previewScaled(ed.doc, l, chain, w, h) { job?.isActive == false }
    }

    /** Effektstapel der Filtergalerie auf die aktive Pixelebene anwenden (ein Verlaufsschritt). */
    fun applyGallery(effects: List<de.photographics.core.filters.GalleryEffect>) = withEditor { ed ->
        galleryTarget?.let { t ->
            galleryTarget = null
            val l = ed.doc.findLayer(t.layerId) as? SmartLayer ?: return@withEditor
            val f = l.smartFilters.filters.getOrNull(t.index)?.takeIf { it.gallery != null } ?: return@withEditor
            busy(true)
            try { ed.updateSmartFilter(l, t.index, f.copy(gallery = effects)); renderNow(null); refreshLayers(thumbFor = l) } finally { busy(false) }
            return@withEditor
        }
        (ed.doc.activeLayer as? SmartLayer)?.let { l ->
            if (effects.none { it.visible }) return@withEditor
            val s = _state.value
            busy(true)
            try { ed.addSmartFilter(l, de.photographics.core.doc.SmartFilter.gallery(effects, s.color, s.bgColor)); renderNow(null); refreshLayers(thumbFor = l) } finally { busy(false) }
            return@withEditor
        }
        if (ed.doc.activeLayer !is PixelLayer) { message(tr("Filter benötigen eine Pixelebene (Text/Smartobjekt ggf. rastern oder eine Einstellungsebene verwenden).")); return@withEditor }
        val s = _state.value
        val chain = de.photographics.core.filters.GalleryChain(effects, de.photographics.core.filters.GalleryContext(s.color, s.bgColor))
        if (chain.isEmpty) return@withEditor
        _state.update { it.copy(busy = true) }
        try {
            val (tx, r) = ed.previewFilter(chain) ?: return@withEditor
            ed.commitFilter(tx, tr("Filtergalerie"))
            renderNow(r); refreshLayers(thumbFor = ed.doc.activeLayer)
        } finally { _state.update { it.copy(busy = false) } }
    }

    // ---------------------------------------------------------------- Filter mit Vorschau

    /** Engine: laufende Bearbeitung eines Smartfilters (Ebene, Stelle -1 = neu oben, Stand vorher, Ausgangsfilter). */
    private class SmartEdit(val layerId: Int, val index: Int, val before: de.photographics.core.doc.SmartFilters, val base: de.photographics.core.doc.SmartFilter?)
    private var smartEdit: SmartEdit? = null
    private var smartJob: Job? = null

    fun startFilter(label: String) = withEditor { ed ->
        val l = ed.doc.activeLayer
        smartEdit = null
        if (l is SmartLayer) {
            // Auf einem Smartobjekt wird der Filter ein Smartfilter (bleibt nachregelbar)
            smartEdit = SmartEdit(l.id, -1, l.smartFilters, null)
            _state.update { it.copy(filterActive = label) }
            return@withEditor
        }
        if (l !is PixelLayer) {
            message(tr("Filter benötigen eine Pixelebene oder ein Smartobjekt (Text ggf. rastern oder eine Einstellungsebene verwenden)."))
            return@withEditor
        }
        filterTx = null
        _state.update { it.copy(filterActive = label) }
    }

    /**
     * Smartfilter [index] von [layerId] nachregeln: [onReady] (Hauptthread) erhält Filterbeschreibung
     * und gespeicherte Werte, danach laufen Vorschau und Übernehmen wie bei [startFilter].
     */
    fun editSmartFilter(layerId: Int, index: Int, onReady: (de.photographics.core.filters.FilterSpec, FloatArray) -> Unit) = withEditor { ed ->
        val l = ed.doc.findLayer(layerId) as? SmartLayer ?: return@withEditor
        val f = l.smartFilters.filters.getOrNull(index) ?: return@withEditor
        if (f.gallery != null) {
            ed.setActive(l)
            galleryTarget = GalleryTarget(l.id, index, l.rasterBelow(index))
            _state.update { it.copy(galleryEditOpen = f.gallery) }
            return@withEditor
        }
        val spec = de.photographics.core.filters.FilterCatalog.byId(f.filterId) ?: run { message(tr("Dieser Filter ist in dieser Version nicht verfügbar.")); return@withEditor }
        ed.setActive(l)
        smartEdit = SmartEdit(l.id, index, l.smartFilters, f)
        val values = FloatArray(spec.params.size) { i -> f.values.getOrNull(i) ?: spec.params[i].default }
        _state.update { it.copy(filterActive = spec.label, smartFilterOpen = spec to values) }
        withContext(kotlinx.coroutines.Dispatchers.Main) { onReady(spec, values) }
    }

    fun smartFilterOpened() = _state.update { it.copy(smartFilterOpen = null) }
    fun galleryEditOpened() = _state.update { it.copy(galleryEditOpen = null) }

    /** Vorschau eines Filters mit Reglerwerten – auf einem Smartobjekt als Smartfilter. */
    fun previewFilterSpec(spec: de.photographics.core.filters.FilterSpec, values: FloatArray) {
        smartJob?.cancel()
        smartJob = withEditor { ed ->
            val e = smartEdit
            if (e == null) { pixelPreview(ed, spec.build(values)); return@withEditor }
            endCompare()
            val l = ed.doc.findLayer(e.layerId) as? SmartLayer ?: return@withEditor
            ed.previewSmartFilters(l, smartWith(e, (e.base ?: de.photographics.core.doc.SmartFilter(spec.id)).copy(values = values.toList())))
            renderLive(null, l)
        }
    }

    private fun smartWith(e: SmartEdit, f: de.photographics.core.doc.SmartFilter): de.photographics.core.doc.SmartFilters =
        e.before.with(e.index, f, editor?.doc?.selection)

    /** Engine: laufende Smartfilter-Bearbeitung übernehmen oder verwerfen; true = es lief eine. */
    private suspend fun finishSmartEdit(ed: Editor, apply: Boolean): Boolean {
        val e = smartEdit ?: return false
        smartJob?.join()
        endCompare()
        smartEdit = null
        val l = ed.doc.findLayer(e.layerId) as? SmartLayer
        if (l != null) {
            if (apply) ed.commitSmartFilters(l, e.before, if (e.index < 0) tr("Smartfilter: {0}", l.smartFilters.filters.lastOrNull()?.label ?: "") else tr("Smartfilter ändern"))
            else ed.previewSmartFilters(l, e.before)
        }
        _state.update { it.copy(filterActive = null) }
        renderNow(null); refreshLayers(thumbFor = l)
        return true
    }

    /** Einfache Änderung an den Smartfiltern von [layerId] (ein Schritt im Verlauf). */
    fun changeSmartFilters(layerId: Int, op: (Editor, SmartLayer) -> Unit) = withEditor { ed ->
        val l = ed.doc.findLayer(layerId) as? SmartLayer ?: return@withEditor
        busy(true)
        try { op(ed, l); renderNow(null); refreshLayers(thumbFor = l) } finally { busy(false) }
    }

    fun previewFilter(filter: ImageFilter) {
        filterJob?.cancel()
        filterJob = withEditor { ed -> pixelPreview(ed, filter) }
    }

    /** Engine: Filtervorschau auf der Pixelebene (zurückrollbar). */
    private fun pixelPreview(ed: Editor, filter: ImageFilter) {
        run {
            endCompare()
            filterTx?.let { tx -> tx.rollback() }
            val res = ed.previewFilter(filter) ?: return
            val dirty = filterRegion.union(res.second)
            filterTx = res.first
            filterRegion = res.second
            renderNow(dirty)
        }
    }

    fun applyFilter(label: String) = withEditor { ed ->
        smartJob?.join()
        if (finishSmartEdit(ed, apply = true)) return@withEditor
        filterJob?.join()
        endCompare()
        filterTx?.let { ed.commitFilter(it, label) }
        filterTx = null; filterRegion = IntRect.EMPTY
        _state.update { it.copy(filterActive = null) }
        refreshLayers(thumbFor = ed.doc.activeLayer)
    }

    fun cancelFilter() = withEditor { ed ->
        smartJob?.join()
        if (finishSmartEdit(ed, apply = false)) return@withEditor
        filterJob?.join()
        endCompare()
        filterTx?.rollback()
        filterTx = null
        renderNow(filterRegion)
        filterRegion = IntRect.EMPTY
        _state.update { it.copy(filterActive = null) }
    }

    override fun onCleared() {
        super.onCleared()
        getApplication<Application>().unregisterComponentCallbacks(memoryCallbacks)
        // GL-Kontext auf seinem Thread freigeben, bevor der Thread endet
        engine.executor.execute { gpu.close() }
        engine.close()
    }

    // ---------------------------------------------------------------- Retusche-Befehle

    fun contentAwareFill() = withEditor { ed ->
        if (ed.doc.selection == null) { message(tr("Zuerst einen Bereich auswählen.")); return@withEditor }
        busy(true)
        try { ed.contentAwareFill()?.let { renderNow(it) } ?: message(tr("Nur auf Pixelebenen möglich.")) } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    fun aiFillSelection() = withEditor { ed ->
        if (ed.doc.selection == null) { message(tr("Zuerst einen Bereich auswählen.")); return@withEditor }
        val m = ai.firstReady(AiPurpose.INPAINT, _state.value.aiInpaintModel)
            ?: run { _state.update { it.copy(requestAiModels = AiPurpose.INPAINT) }; return@withEditor }
        busy(true)
        try { ed.contentAwareFill(OnnxInpainter(ai, m, m.mobileMaxSide))?.let { renderNow(it) } } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    fun patchSelection(dx: Float, dy: Float) = withEditor { ed ->
        if (ed.doc.selection == null) { message(tr("Ausbessern: zuerst den Fehler mit der Auswahl umranden.")); return@withEditor }
        busy(true)
        try { ed.patchSelection(dx.roundToInt(), dy.roundToInt())?.let { renderNow(it) } } finally { busy(false) }
        refreshLayers(ed.doc.activeLayer)
    }

    fun redEye(x: Float, y: Float) = withEditor { ed ->
        val r = (_state.value.brush.size / 2).roundToInt().coerceAtLeast(4)
        val dirty = ed.redEye(x.roundToInt(), y.roundToInt(), r)
        if (dirty == null) message(tr("Keine roten Pupillen im Pinselkreis gefunden.")) else { renderNow(dirty); refreshLayers(ed.doc.activeLayer) }
    }

    /** Aktive Ebene mit Pfeiltasten verschieben. */
    fun nudge(dx: Int, dy: Int) = withEditor { ed ->
        // Mit Auswahl: die ausgewählten Pixel verschieben (wie Photoshop)
        if (ed.doc.selection != null && _state.value.paintTarget == PaintTarget.PIXELS && ed.doc.activeLayer is PixelLayer) {
            val f = ed.floatSelection() ?: return@withEditor
            f.layer.previewDx = dx; f.layer.previewDy = dy
            ed.commitFloating(f, tr("Auswahl verschieben"))
            renderNow(null); refreshLayers(thumbFor = f.source)
            return@withEditor
        }
        val l = ed.doc.activeLayer as? RasterLayer ?: return@withEditor
        ed.commitMove(l, dx, dy, _state.value.paintTarget)
        maskThumbs.remove(l.id)
        renderNow(null); refreshLayers(l)
    }

    // ---------------------------------------------------------------- KI-Modelle

    fun downloadModel(m: AiModel) { viewModelScope.launch { ai.download(m) } }
    fun deleteModel(m: AiModel) = ai.delete(m)
    fun clearAiRequest() = _state.update { it.copy(requestAiModels = null) }
    fun setAiModel(m: AiModel) {
        ai.select(m)
        _state.update { if (m.purpose == AiPurpose.INPAINT) it.copy(aiInpaintModel = m) else it.copy(aiUpscaleModel = m) }
    }

    // ---------------------------------------------------------------- Einstellungsebenen

    fun addAdjustmentLayer(type: AdjustmentType) = withEditor { ed ->
        val l = ed.addAdjustmentLayer(type.createDefault())
        adjustBefore = l.adjustment; adjustNew = true
        _state.update { it.copy(adjustEdit = AdjustEdit(l.id, l.adjustment, histogramFor(ed, l))) }
        renderNow(null); refreshLayers()
    }

    /**
     * Screenshots (tools/screenshots.sh): Beispieldokument öffnen, ohne es in „Zuletzt verwendet“
     * einzutragen; danach Werkzeug wählen bzw. das Panel der aktiven Einstellungsebene öffnen.
     */
    fun openDemo(file: java.io.File, tool: String?, panel: String?) {
        open(Uri.fromFile(file), remember = false)
        onEngine {
            Tool.entries.firstOrNull { it.name == tool }?.let { t -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { selectTool(t) } }
            if (panel == "adjust") (editor?.doc?.activeLayer as? AdjustmentLayer)?.let { openAdjustment(it.id) }
        }
    }

    fun openAdjustment(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? AdjustmentLayer ?: return@withEditor
        ed.setActive(l)
        adjustBefore = l.adjustment; adjustNew = false
        _state.update { it.copy(adjustEdit = AdjustEdit(l.id, l.adjustment, histogramFor(ed, l))) }
        refreshLayers()
    }

    private fun histogramFor(ed: Editor, l: AdjustmentLayer): IntArray? =
        if (l.adjustment is de.photographics.core.adjust.CurvesAdj) de.photographics.core.adjust.Histogram.below(ed.doc, l) else null

    private var adjustJob: Job? = null

    // ---- Pipetten und Bildregler der Korrekturen (Main-Thread)

    private var adjustPicker: AdjustPicker? = null
    /** Farbe des laufenden Drucks ist angekommen; davor eingetroffene Züge/Loslassen werden nachgeholt. */
    private var pickPressed = false
    private var pickPendingDrag: Triple<Float, Float, Boolean>? = null
    private var pickReleased = false
    private var pickGen = 0

    /** Bedienfeld schaltet eine Pipette ein ([p]) oder aus (null). */
    fun setAdjustPicker(p: AdjustPicker?) {
        adjustPicker = p
        pickPressed = false; pickPendingDrag = null; pickReleased = false; pickGen++
        if (_state.value.adjustPicking != (p != null)) _state.update { it.copy(adjustPicking = p != null) }
    }

    fun adjustPickPress(x: Float, y: Float, shift: Boolean, alt: Boolean) {
        val p = adjustPicker ?: return
        val e = _state.value.adjustEdit ?: return
        pickPressed = false; pickPendingDrag = null; pickReleased = false
        val gen = ++pickGen
        val size = _state.value.sampleSize
        withEditor { ed ->
            val c = ed.sampleInput(ed.doc.findLayer(e.layerId), x.toInt(), y.toInt(), size)
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (gen != pickGen || adjustPicker !== p || (c ushr 24) == 0) return@withContext
                p.press(c and 0xFFFFFF or (0xFF shl 24), shift, alt)
                pickPressed = true
                pickPendingDrag?.let { (dx, dy, ctrl) -> pickPendingDrag = null; p.drag(dx, dy, ctrl) }
                if (pickReleased) { pickReleased = false; pickPressed = false; p.release() }
            }
        }
    }

    fun adjustPickDrag(dx: Float, dy: Float, ctrl: Boolean) {
        val p = adjustPicker ?: return
        if (pickPressed) p.drag(dx, dy, ctrl) else pickPendingDrag = Triple(dx, dy, ctrl)
    }

    fun adjustPickRelease() {
        val p = adjustPicker ?: return
        if (pickPressed) { pickPressed = false; p.release() } else pickReleased = true
    }

    fun previewAdjustment(a: Adjustment) {
        val e = _state.value.adjustEdit ?: return
        _state.update { it.copy(adjustEdit = e.copy(adjustment = a)) }
        adjustJob?.cancel()
        adjustJob = withEditor { ed ->
            endCompare()
            val l = ed.doc.findLayer(e.layerId) as? AdjustmentLayer ?: return@withEditor
            ed.previewAdjustment(l, a)
            renderLive(null, l)
            withContext(kotlinx.coroutines.Dispatchers.Main) { requestInfo() }
        }
    }

    fun closeAdjustment() = withEditor { ed ->
        adjustJob?.join()
        endCompare()
        if (endAdjustEdit(ed)) refreshLayers()
    }

    /** Engine: offene Einstellungsbearbeitung übernehmen und das Panel schließen; false = keine offen. */
    private fun endAdjustEdit(ed: Editor): Boolean {
        val e = _state.value.adjustEdit ?: return false
        val l = ed.doc.findLayer(e.layerId) as? AdjustmentLayer
        val before = adjustBefore
        if (l != null && before != null) ed.commitAdjustment(l, before)
        adjustBefore = null
        _state.update { it.copy(adjustEdit = null) }
        return true
    }

    // ---------------------------------------------------------------- Füllebenen

    private var fillBefore: de.photographics.core.doc.Fill? = null
    private var fillNew = false
    private var fillJob: Job? = null

    /** Neue Füllebene: Volltonfarbe (Vordergrundfarbe) oder Verlauf Vorder- → Hintergrundfarbe; danach ihre Regler. */
    fun addFillLayer(gradient: Boolean) {
        val fg = _state.value.color and 0xFFFFFF; val bg = _state.value.bgColor and 0xFFFFFF
        val fill = if (gradient) de.photographics.core.doc.Fill.Gradient(de.photographics.core.doc.GradientFill(
            de.photographics.core.adjust.GradientMapAdj(listOf(de.photographics.core.adjust.GradientColorStop(0, 50, fg), de.photographics.core.adjust.GradientColorStop(4096, 50, bg)),
                method = de.photographics.core.adjust.GradientMethod.PERCEPTUAL)))
        else de.photographics.core.doc.Fill.Solid(fg)
        withEditor { ed ->
            val l = ed.addFillLayer(fill)
            fillBefore = l.fill; fillNew = true
            _state.update { it.copy(fillEdit = FillEdit(l.id, l.fill)) }
            renderNow(null); refreshLayers()
        }
    }

    fun openFill(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? de.photographics.core.doc.FillLayer ?: return@withEditor
        ed.setActive(l)
        fillBefore = l.fill; fillNew = false
        _state.update { it.copy(fillEdit = FillEdit(l.id, l.fill)) }
        refreshLayers()
    }

    fun previewFill(f: de.photographics.core.doc.Fill) {
        val e = _state.value.fillEdit ?: return
        _state.update { it.copy(fillEdit = e.copy(fill = f)) }
        fillJob?.cancel()
        fillJob = withEditor { ed ->
            val l = ed.doc.findLayer(e.layerId) as? de.photographics.core.doc.FillLayer ?: return@withEditor
            ed.previewFill(l, f)
            renderLive(null, l)
        }
    }

    /** Übernehmen (ein Verlaufsschritt) oder abbrechen; eine eben angelegte Ebene verschwindet dann wie in Photoshop. */
    fun closeFill(commit: Boolean) = withEditor { ed ->
        fillJob?.join()
        val e = _state.value.fillEdit ?: return@withEditor
        val l = ed.doc.findLayer(e.layerId) as? de.photographics.core.doc.FillLayer
        val before = fillBefore
        if (l != null && before != null) {
            if (commit) ed.commitFill(l, before) else { ed.previewFill(l, before); if (fillNew) ed.undo() }
        }
        fillBefore = null
        _state.update { it.copy(fillEdit = null) }
        renderNow(null); refreshLayers()
    }

    // ---------------------------------------------------------------- Farbtabellen (LUT)

    private val lutDir get() = java.io.File(getApplication<Application>().filesDir, "luts")

    /** Eigene LUT-Dateien (im App-Speicher abgelegt, bleiben erhalten). */
    private fun loadLutLibrary() = onEngine {
        val list = (lutDir.listFiles() ?: emptyArray()).sortedBy { it.name.lowercase() }.mapNotNull { f ->
            runCatching { de.photographics.core.adjust.ColorLookupAdj.fromFile(f.readBytes(), f.name) }.getOrNull()
        }
        _state.update { it.copy(lutLibrary = list) }
    }

    /** LUT-Datei laden, in die Bibliothek übernehmen und in der offenen Farbtabelle verwenden. */
    fun importLut(uri: Uri) = onEngine {
        val cr = getApplication<Application>().contentResolver
        val name = ImageIO.displayName(cr, uri)
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@onEngine
        val adj = try {
            de.photographics.core.adjust.ColorLookupAdj.fromFile(bytes, name)
        } catch (e: IllegalArgumentException) {
            message(tr("LUT konnte nicht gelesen werden: {0}", e.message)); return@onEngine
        }
        lutDir.mkdirs()
        java.io.File(lutDir, name.replace(Regex("[/\\\\]"), "_")).writeBytes(bytes)
        _state.update { s -> s.copy(lutLibrary = (s.lutLibrary.filter { it.lutName != adj.lutName } + adj).sortedBy { it.lutName.lowercase() }) }
        withContext(kotlinx.coroutines.Dispatchers.Main) { previewAdjustment(adj) }
        message(tr("LUT „{0}“ geladen ({1}³)", adj.lutName, adj.lut?.size))
    }

    /** Wirkung der sichtbaren Einstellungsebenen als .cube-Datei speichern. */
    fun exportLut(uri: Uri) = withEditor { ed ->
        val title = _state.value.fileName.substringBeforeLast('.')
        val lut = de.photographics.core.color.LutExport.fromAdjustments(ed.doc, 33, title)
            ?: run { message(tr("Keine sichtbaren Einstellungsebenen – nichts zu exportieren.")); return@withEditor }
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(lut.toCube()) }
        message(tr("Farbtabelle exportiert (33³, .cube)."))
    }

    // ---------------------------------------------------------------- Text

    /** Textebene aus der Ebenenliste zum Bearbeiten öffnen. */
    fun editTextLayer(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) as? TextLayer ?: return@withEditor
        ed.setActive(l)
        textBefore = l.style
        _state.update { it.copy(textEdit = TextEdit(l.id, l.style), tool = Tool.TEXT) }
        refreshLayers()
    }

    /** Tippen mit dem Textwerkzeug: vorhandenen Text bearbeiten oder neuen anlegen. */
    fun textTap(x: Float, y: Float) = withEditor { ed ->
        if (_state.value.textEdit != null) { commitTextEditInternal(ed); return@withEditor }
        val hit = ed.doc.allLayers().asReversed().firstOrNull { l ->
            l is TextLayer && l.visible && l.bounds().let { b -> b.inset(-8).contains(x.toInt(), y.toInt()) }
        } as? TextLayer
        val layer = hit ?: run {
            // Startgröße passend zum Dokument (≈ 1/12 der kürzeren Seite), solange keine eigene gewählt wurde
            val base = if (textSizeChosen) lastTextStyle else lastTextStyle.copy(sizePx = (minOf(ed.doc.width, ed.doc.height) / 12f).coerceIn(24f, 600f))
            val st = base.copy(color = _state.value.color, text = tr("Text"))
            ed.addTextLayer(st, x.toDouble(), y.toDouble())
        }
        ed.setActive(layer)
        textBefore = layer.style
        _state.update { it.copy(textEdit = TextEdit(layer.id, layer.style)) }
        renderNow(null); refreshLayers(layer)
    }

    private var lastTextStyle = TextStyle(sizePx = 96f)
    private var textSizeChosen = false

    fun updateTextLive(style: TextStyle) {
        val e = _state.value.textEdit ?: return
        _state.update { it.copy(textEdit = e.copy(style = style)) }
        withEditor { ed ->
            val l = ed.doc.findLayer(e.layerId) as? TextLayer ?: return@withEditor
            val old = l.bounds()
            l.style = style
            l.unchangedFromPsd = false
            requestRender(old.union(l.bounds()).inset(-4))
        }
    }

    fun commitTextEdit() = withEditor { ed -> commitTextEditInternal(ed) }

    private fun commitTextEditInternal(ed: Editor) {
        val e = _state.value.textEdit ?: return
        val l = ed.doc.findLayer(e.layerId) as? TextLayer
        val before = textBefore
        if (l != null && before != null) {
            val after = l.style
            l.style = before
            ed.updateText(l, after)
            if (after.sizePx != before.sizePx) textSizeChosen = true
            lastTextStyle = after
        }
        textBefore = null
        _state.update { it.copy(textEdit = null) }
        renderNow(null); refreshLayers(l)
    }

    fun cancelTextEdit() = withEditor { ed ->
        val e = _state.value.textEdit ?: return@withEditor
        val l = ed.doc.findLayer(e.layerId) as? TextLayer
        textBefore?.let { b -> l?.style = b }
        textBefore = null
        _state.update { it.copy(textEdit = null) }
        renderNow(null); refreshLayers(l)
    }

    // ---------------------------------------------------------------- Frei transformieren

    /**
     * Startet das Transformieren der aktiven Ebene. Pixelebenen: die Auswahl (ohne Auswahl die ganze
     * Ebene) wird schwebend transformiert, die Ebene bleibt eine Pixelebene (wie Photoshop).
     */
    fun beginTransform() = withEditor { ed ->
        var l = ed.doc.activeLayer
        if (l is PixelLayer) {
            val f = ed.floatSelection() ?: run { message(tr("Die Ebene ist leer.")); _state.update { it.copy(tool = Tool.MOVE) }; return@withEditor }
            floating = f
            l = f.layer
            renderNow(f.bounds)
        }
        val box = when (l) {
            is SmartLayer -> TransformBox(l.id, l.source.width.toDouble(), l.source.height.toDouble(), l.transform, l.warp)
            is de.photographics.core.doc.ShapeLayer -> l.boxSize().let { (w, h) -> TransformBox(l.id, w, h, l.boxTransform) }
            is TextLayer -> AndroidTextRasterizer.measure(l.style).let { (w, h) -> TransformBox(l.id, w.toDouble(), h.toDouble(), l.transform) }
            else -> { message(tr("Diese Ebene kann nicht transformiert werden.")); _state.update { it.copy(tool = Tool.MOVE) }; return@withEditor }
        }
        transformBefore = box.affine
        transformBeforeGeom = ed.geometryOf(l)
        _state.update { it.copy(transform = box, transformMode = if (l is TextLayer) TransformMode.FREE else it.transformMode) }
        refreshLayers()
    }

    fun setTransformMode(m: TransformMode) = withEditor { ed ->
        val box = _state.value.transform
        if (box != null && m != TransformMode.FREE && ed.doc.findLayer(box.layerId) is TextLayer) {
            message(tr("Text lässt sich nur frei transformieren – für Verzerren zuerst in ein Smartobjekt umwandeln."))
            return@withEditor
        }
        _state.update { it.copy(transformMode = m) }
    }

    /** Verzerren/Perspektive: neue Ecken als Vorschau (direkt aus der Quelle gerendert). */
    fun transformPreviewQuad(q: DoubleArray) {
        val box = _state.value.transform ?: return
        if (!de.photographics.core.image.Homography.isConvex(q)) return
        val old = box.corners()
        _state.update { it.copy(transform = box.copy(quad = q.copyOf())) }
        transformJob?.cancel()
        transformJob = withEditor { ed ->
            val l = ed.doc.findLayer(box.layerId) as? SmartLayer ?: return@withEditor
            fun bounds(c: DoubleArray) = IntRect(
                kotlin.math.floor(minOf(c[0], c[2], c[4], c[6])).toInt(), kotlin.math.floor(minOf(c[1], c[3], c[5], c[7])).toInt(),
                kotlin.math.ceil(maxOf(c[0], c[2], c[4], c[6])).toInt(), kotlin.math.ceil(maxOf(c[1], c[3], c[5], c[7])).toInt(),
            )
            ed.previewWarp(l, q)
            renderLive(bounds(old).union(bounds(q)).inset(-2), l)
        }
    }

    private var transformJob: Job? = null

    fun transformPreview(t: Affine) {
        val box = _state.value.transform ?: return
        _state.update { it.copy(transform = box.copy(affine = t)) }
        transformJob?.cancel()
        transformJob = withEditor { ed ->
            val l = ed.doc.findLayer(box.layerId) ?: return@withEditor
            // Geänderter Bereich aus den Umrissen (das volle Raster wird während der Vorschau nicht berechnet)
            fun outline(m: Affine) = m.bounds(box.w, box.h).let { b ->
                IntRect(kotlin.math.floor(b[0]).toInt(), kotlin.math.floor(b[1]).toInt(), kotlin.math.ceil(b[2]).toInt(), kotlin.math.ceil(b[3]).toInt())
            }
            val old = outline(ed.transformOf(l))
            ed.previewTransform(l, t)
            renderLive(old.union(outline(t)).inset(-2), l)
        }
    }

    fun applyTransform() = withEditor { ed -> applyTransformNow(ed) }

    private suspend fun applyTransformNow(ed: Editor) {
        val box = _state.value.transform ?: return
        transformJob?.join()
        floating?.takeIf { it.layer.id == box.layerId }?.let { f ->
            floating = null
            ed.commitFloating(f, tr("Frei transformieren"))
            transformBefore = null; transformBeforeGeom = null
            _state.update { it.copy(transform = null, tool = Tool.MOVE) }
            renderNow(null); refreshLayers(thumbFor = f.source)
            return
        }
        val l = ed.doc.findLayer(box.layerId)
        val before = transformBefore
        val beforeGeom = transformBeforeGeom
        if (l is SmartLayer && beforeGeom != null) {
            ed.commitGeometry(l, beforeGeom, if (box.quad != null) Editor.Geometry(beforeGeom.transform, box.quad) else Editor.Geometry(box.affine, null))
        } else if (l != null && before != null) ed.commitTransform(l, before, box.affine)
        transformBefore = null; transformBeforeGeom = null
        _state.update { it.copy(transform = null, tool = Tool.MOVE) }
        renderNow(null); refreshLayers(l)
    }

    fun cancelTransform() = withEditor { ed -> cancelTransformNow(ed) }

    private suspend fun cancelTransformNow(ed: Editor) {
        val box = _state.value.transform ?: return
        transformJob?.join()
        floating?.takeIf { it.layer.id == box.layerId }?.let { f ->
            floating = null
            ed.cancelFloating(f)
            transformBefore = null; transformBeforeGeom = null
            _state.update { it.copy(transform = null, tool = Tool.MOVE) }
            renderNow(null); refreshLayers()
            return
        }
        val l = ed.doc.findLayer(box.layerId)
        val before = transformBefore
        val beforeGeom = transformBeforeGeom
        if (l is SmartLayer && beforeGeom != null) ed.commitGeometry(l, beforeGeom, beforeGeom)
        else if (l != null && before != null) ed.commitTransform(l, before, before)
        transformBefore = null; transformBeforeGeom = null
        _state.update { it.copy(transform = null, tool = Tool.MOVE) }
        renderNow(null); refreshLayers(l)
    }

    fun convertToSmart(id: Int) = withEditor { ed ->
        val l = ed.doc.findLayer(id) ?: return@withEditor
        busy(true)
        try { ed.convertToSmartObject(listOf(l)) ?: message(tr("Nichts Sichtbares zum Umwandeln.")) } finally { busy(false) }
        fullRefresh()
    }

    fun rasterizeLayer(id: Int) = withEditor { ed ->
        ed.doc.findLayer(id)?.let { ed.rasterize(it) }
        fullRefresh()
    }

    /** Ebenenstil in die Pixel einrechnen (danach sehen Filter z. B. die Verlaufsüberlagerung). */
    fun rasterizeStyle(id: Int) = withEditor { ed ->
        if (ed.doc.findLayer(id)?.let { ed.rasterizeStyle(it) } != true) message(tr("Die Ebene hat keinen sichtbaren Ebenenstil."))
        fullRefresh()
    }

    // ---------------------------------------------------------------- Drucken & Export

    /** Zusammengesetztes Bild für den Druck (max. ~4000 px Kantenlänge). */
    /**
     * Bilder für den Druckdialog: aktives Dokument oder (Kontaktabzug) alle Reiter, auf Weiß, in der
     * Größe, die auf dem Papier höchstens gebraucht wird ([maxPx] lange Kante). Farben: Druckerprofil
     * aus der Bibliothek ([PrintOptions.printerIcc], mit Rendering Intent und Tiefenkompensierung),
     * sonst sRGB wie bisher.
     */
    fun renderPrintImages(o: PrintOptions, onReady: (List<Pair<PrintSource, Bitmap>>) -> Unit) = onEngine {
        editor?.let { settleFloating(it, commit = true) }
        busy(true)
        try {
            val printer = o.printerIcc?.let { iccProfile(it) }
            if (o.printerIcc != null && printer == null) message(tr("Druckerprofil „{0}“ ließ sich nicht laden – es wird sRGB gedruckt.", o.printerIcc))
            val chosen = if (o.contactSheet) tabs.toList() else listOf(activeTab)
            val maxPx = if (o.contactSheet && chosen.size > 1) 1600 else 5000
            val out = ArrayList<Pair<PrintSource, Bitmap>>()
            for (t in chosen) {
                val d = tabDoc(t) ?: continue
                val name = if (t === activeTab) _state.value.fileName else t.fileName
                val k = minOf(1.0, maxPx.toDouble() / maxOf(d.width, d.height))
                val w = maxOf(1, (d.width * k).roundToInt()); val h = maxOf(1, (d.height * k).roundToInt())
                val conv = if (printer != null && printer.colorSpace.trim() == "RGB")
                    de.photographics.core.color.ColorTransform.rgb(d.colorProfile, printer, o.intent, o.bpc) else null
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                de.photographics.core.render.ExportRender.bands(d, w, h, toSrgb = conv == null, onWhite = true) { r, px ->
                    if (conv != null) for (i in px.indices) px[i] = (px[i] and 0xFF000000.toInt()) or conv.map(px[i] and 0xFFFFFF)
                    bmp.setPixels(px, 0, r.width, 0, r.top, r.width, r.height)
                }
                out += PrintSource(d.width, d.height, d.dpi, name) to bmp
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) { onReady(out) }
        } catch (e: OutOfMemoryError) {
            message(tr("Zu wenig Speicher für den Druck."))
        } finally { busy(false) }
    }

    // Erst hier, nach allen Feldern: Kotlin initialisiert in Deklarationsreihenfolge, die
    // Einstellungsspeicher für Pinsel und Farbfelder stehen weiter unten als der erste init-Block.
    init {
        loadBrushPresets()
        loadPalettes()
    }


    // ---------------------------------------------------------------- Aktionen

    private val actionsFile get() = java.io.File(getApplication<Application>().filesDir, "actions.pga")
    private val _actionSets = MutableStateFlow<List<de.photographics.core.actions.ActionSet>>(emptyList())
    /** Aktionssätze (wie Photoshops Aktionen-Bedienfeld), gespeichert in actions.pga. */
    val actionSets: StateFlow<List<de.photographics.core.actions.ActionSet>> = _actionSets
    private var actionsLoaded = false

    fun loadActions() {
        if (actionsLoaded) return
        actionsLoaded = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val sets = runCatching { if (actionsFile.exists()) de.photographics.core.actions.ActionCodec.decode(actionsFile.readText()) else null }.getOrNull()
                ?: de.photographics.core.actions.ActionDefaults.sets()
            _actionSets.value = sets
        }
    }

    fun updateActions(f: (List<de.photographics.core.actions.ActionSet>) -> List<de.photographics.core.actions.ActionSet>) {
        val next = f(_actionSets.value)
        _actionSets.value = next
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val tmp = java.io.File(actionsFile.parentFile, "actions.pga.tmp")
                tmp.writeText(de.photographics.core.actions.ActionCodec.encode(next))
                tmp.renameTo(actionsFile)
            }
        }
    }

    /** Laufende Aufnahme: Anzahl Schritte, sonst null. */
    private val _recording = MutableStateFlow<Int?>(null)
    val recording: StateFlow<Int?> = _recording
    private var recordTarget: Pair<Int, Int>? = null

    fun startRecording(target: Pair<Int, Int>) = withEditor { ed ->
        ed.recorder = de.photographics.core.actions.ActionRecorder()
        recordTarget = target
        _recording.value = 0
    }

    /** Nach jeder Bearbeitung: Zähler der Aufnahme aktualisieren (aus dem Engine-Thread). */
    private fun recordingTick() { editor?.recorder?.let { r -> _recording.value = r.size } }

    fun stopRecording() = onEngine {
        val ed = editor
        val steps = ed?.recorder?.steps.orEmpty()
        ed?.recorder = null
        val target = recordTarget
        recordTarget = null
        _recording.value = null
        withContext(kotlinx.coroutines.Dispatchers.Main) {
            if (target != null && steps.isNotEmpty()) updateActions { sets ->
                sets.mapIndexed { i, st -> if (i != target.first) st else st.copy(actions = st.actions.mapIndexed { k, a -> if (k == target.second) steps.fold(a) { acc, x -> acc.append(x) } else a }) }
            }
            message(if (steps.isEmpty()) tr("Keine Schritte aufgenommen") else tr("{0} Schritte aufgenommen", steps.size))
        }
    }

    /** Schritte des Protokolls als neue Aktion. */
    fun actionFromHistory(set: Int) = withEditor { ed ->
        val steps = ed.historySteps()
        withContext(kotlinx.coroutines.Dispatchers.Main) {
            if (steps.isEmpty()) { message(tr("Im Protokoll stehen keine Schritte, die sich als Aktion speichern lassen.")); return@withContext }
            val name = freeActionName(tr("Aus Protokoll"))
            updateActions { sets -> addAction(sets, set, steps.fold(de.photographics.core.actions.PgAction.empty(name)) { a, x -> a.append(x) }) }
            message(tr("Aktion mit {0} Schritten angelegt", steps.size))
        }
    }

    fun freeActionName(base: String): String {
        val names = _actionSets.value.flatMap { it.actions }.map { it.name }.toSet()
        if (base !in names) return base
        var n = 2
        while ("$base $n" in names) n++
        return "$base $n"
    }

    fun addAction(sets: List<de.photographics.core.actions.ActionSet>, set: Int, a: de.photographics.core.actions.PgAction) =
        if (sets.isEmpty()) listOf(de.photographics.core.actions.ActionSet(tr("Eigene Aktionen"), listOf(a)))
        else sets.mapIndexed { i, st -> if (i != set.coerceIn(0, sets.size - 1)) st else st.copy(actions = st.actions + a) }

    /** Exportziel für Aktionen (dauerhaft freigegebener Ordner). */
    private fun actionHost(name: String, tree: Uri?, index: Int = 1, onFile: () -> Unit = {}): de.photographics.core.actions.ActionHost {
        val cr = getApplication<Application>().contentResolver
        return object : de.photographics.core.actions.ActionHost {
            override val sourceName = name
            override val index = index
            override fun export(doc: Document, preset: ExportPreset, folder: String, fileName: String) {
                val t = tree ?: throw de.photographics.core.actions.ActionException(tr("Kein Zielordner für Exporte – bitte einen Ordner wählen."))
                val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(t, android.provider.DocumentsContract.getTreeDocumentId(t))
                val uri = android.provider.DocumentsContract.createDocument(cr, dir, preset.format.mime, fileName + preset.suffix + "." + preset.format.ext)
                    ?: throw de.photographics.core.actions.ActionException(tr("Export nicht möglich"))
                val (w, h) = preset.size(doc.width, doc.height)
                ImageIO.export(cr, uri, doc, preset.format, preset.srgb, preset.quality, w, h)
                onFile()
            }
        }
    }

    /** Ordner für Exporte aus Aktionen merken (Berechtigung bleibt über Neustarts). */
    fun setActionsFolder(tree: Uri) {
        runCatching { getApplication<Application>().contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        getApplication<Application>().getSharedPreferences("actions", 0).edit().putString("tree", tree.toString()).apply()
    }

    val actionsFolder: Uri? get() = getApplication<Application>().getSharedPreferences("actions", 0).getString("tree", null)?.let(Uri::parse)
        ?.takeIf { u -> getApplication<Application>().contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } }

    /** Aktion auf dem offenen Bild abspielen – ein Verlaufsschritt. */
    fun playAction(a: de.photographics.core.actions.PgAction) = withEditor { ed ->
        settleFloating(ed, commit = true)
        busy(true)
        var files = 0
        val label = tr("Aktion „{0}“", a.name)
        val warn = try {
            ed.grouped(label) { de.photographics.core.actions.ActionRunner.run(a, ed, actionHost(_state.value.fileName, actionsFolder) { files++ }) }.warnings
        } catch (e: de.photographics.core.actions.ActionException) { listOf(e.message ?: label) }
        finally { busy(false) }
        documentGeometryChanged()
        val parts = buildList {
            if (files > 0) add(if (files == 1) tr("1 Datei exportiert") else tr("{0} Dateien exportiert", files))
            addAll(warn.take(2))
        }
        message(parts.joinToString(" · ").ifBlank { tr("Aktion „{0}“ ausgeführt", a.name) })
    }

    /** Vorschaubilder je Knoten (an einer verkleinerten Kopie des offenen Bildes). */
    private var actionBase: Pair<Any?, Document>? = null

    suspend fun actionPreview(a: de.photographics.core.actions.PgAction): Pair<Map<Int, ImageBitmap>, String?> = withContext(engine) {
        val ed = editor ?: return@withContext emptyMap<Int, ImageBitmap>() to null
        val key = ed.history.lastEntry
        val base = actionBase?.takeIf { it.first === key && key != null }?.second ?: run {
            val d = ed.doc.duplicate()
            val e = Editor(d)
            val sc = 360.0 / maxOf(d.width, d.height)
            if (sc < 1) e.resizeImage(maxOf(1, (d.width * sc).roundToInt()), maxOf(1, (d.height * sc).roundToInt()))
            e.doc.also { actionBase = key to it }
        }
        val out = HashMap<Int, ImageBitmap>()
        val host = object : de.photographics.core.actions.ActionHost {
            override val sourceName = _state.value.fileName
            override val preview = true
            override fun export(doc: Document, preset: ExportPreset, folder: String, fileName: String) {}
        }
        val err = try {
            de.photographics.core.actions.ActionRunner.run(a, Editor(base.duplicate()), host) { n, e ->
                val d = e.doc
                val step = maxOf(1, kotlin.math.ceil(maxOf(d.width, d.height) / 360.0).toInt())
                val w = (d.width + step - 1) / step; val h = (d.height + step - 1) / step
                val px = de.photographics.core.render.Compositor.renderArgbSampled(d, de.photographics.core.image.IntRect(0, 0, w, h), step)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.setPixels(px, 0, w, 0, 0, w, h)
                out[n.id] = bmp.asImageBitmap()
            }
            null
        } catch (e: Exception) { e.message ?: e.toString() }
        out to err
    }

    fun importAtn(uri: Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val cr = getApplication<Application>().contentResolver
        try {
            val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException()
            val imp = de.photographics.core.actions.Atn.import(de.photographics.core.actions.Atn.read(bytes))
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                updateActions { it + imp.set }
                message(if (imp.unsupported.isEmpty()) tr("„{0}“ geladen: {1} Aktionen", imp.set.name, imp.set.actions.size)
                    else tr("„{0}“ geladen – {1} Photoshop-Schritte bleiben erhalten, tun hier aber nichts", imp.set.name, imp.unsupported.size))
            }
        } catch (e: Exception) {
            message(tr("Aktionsdatei nicht lesbar: {0}", e.message ?: ""))
        }
    }

    fun exportAtn(uri: Uri, set: Int) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val s = _actionSets.value.getOrNull(set) ?: return@launch
        try {
            val ex = de.photographics.core.actions.Atn.export(s)
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(ex.bytes) } ?: throw java.io.IOException()
            message(if (ex.skipped.isEmpty()) tr("Gesichert: {0}", s.name) else tr("Gesichert – ohne Entsprechung in Photoshop ausgelassen: {0}", ex.skipped.take(3).joinToString()))
        } catch (e: Exception) { message(tr("Sichern fehlgeschlagen: {0}", e.message ?: "")) }
    }

    /**
     * Stapelverarbeitung: [uris] einzeln öffnen, Aktion abspielen, Exporte in [tree]; mit [result]
     * zusätzlich das Endbild in diesem Format. Offene Bilder bleiben unberührt.
     */
    fun batchAction(a: de.photographics.core.actions.PgAction, uris: List<Uri>, tree: Uri, result: de.photographics.core.export.ExportFormat?) = onEngine {
        val cr = getApplication<Application>().contentResolver
        busy(true)
        var done = 0; var files = 0
        val problems = ArrayList<String>()
        try {
            for ((k, u) in uris.withIndex()) {
                val name = runCatching { ImageIO.displayName(cr, u) }.getOrDefault(u.lastPathSegment ?: "?")
                _state.update { it.copy(progress = k / uris.size.toFloat(), progressLabel = tr("{0} von {1}: {2}", k + 1, uris.size, name)) }
                try {
                    val loaded = ImageIO.open(cr, u, getApplication<Application>().cacheDir, settings.value.workingRgb.profile)
                    val ed = Editor(loaded.doc)
                    val host = actionHost(name, tree, k + 1) { files++ }
                    val r = de.photographics.core.actions.ActionRunner.run(a, ed, host)
                    if (result != null) host.export(ed.doc, ExportPreset("", result, settings.value.jpegQuality, 0, 100, true, ""), "", name.substringBeforeLast('.'))
                    done++
                    r.warnings.firstOrNull()?.let { problems += "$name: $it" }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    problems += "$name: ${e.message ?: e}"
                }
            }
        } finally {
            _state.update { it.copy(progress = null, progressLabel = null) }
            busy(false)
        }
        val head = (if (done == 1) tr("1 Bild verarbeitet") else tr("{0} Bilder verarbeitet", done)) + " · " + (if (files == 1) tr("1 Datei geschrieben") else tr("{0} Dateien geschrieben", files))
        message(if (problems.isEmpty()) head else tr("{0} verarbeitet, {1} mit Problemen: {2}", done, problems.size, problems.take(2).joinToString()))
    }
}
