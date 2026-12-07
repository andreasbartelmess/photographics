package de.photographics.app

import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.print.PrintOptions
import de.photographics.core.tr
import android.content.Context
import de.photographics.core.color.IccProfiles
import de.photographics.core.color.ProofCondition
import de.photographics.core.color.RenderingIntent
import de.photographics.core.tiff.TiffWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Sprache der Oberfläche; Sprachnamen bleiben in ihrer eigenen Sprache. */
enum class Language(private val name0: String) {
    SYSTEM("Systemsprache"), DE("Deutsch"), EN("English");

    /** Erst beim Anzeigen übersetzen: die Aufzählung wird schon geladen, bevor die Sprache feststeht. */
    val label: String get() = if (this == SYSTEM) tr(name0) else name0

    /** Sprache, die beim Start gilt: Deutsch auf deutschen Geräten, sonst Englisch. */
    fun resolve(): de.photographics.core.I18n.Lang = when (this) {
        DE -> de.photographics.core.I18n.Lang.DE
        EN -> de.photographics.core.I18n.Lang.EN
        SYSTEM -> if (java.util.Locale.getDefault().language == "de") de.photographics.core.I18n.Lang.DE else de.photographics.core.I18n.Lang.EN
    }
}

enum class ThemeMode(val label: String) { SYSTEM(tr("System")), LIGHT(tr("Hell")), DARK(tr("Dunkel")) }

enum class ColorSource(val label: String) { DYNAMIC(tr("Hintergrundbild (Material You)")), SEED(tr("Eigene Akzentfarbe")) }

/** Hintergrund rund um das Bild – wie *Voreinstellungen → Benutzeroberfläche* in Photoshop. */
enum class CanvasBg(val label: String, val color: Int?) {
    AUTO(tr("Standard"), null),
    BLACK(tr("Schwarz"), 0xFF000000.toInt()),
    DARK(tr("Dunkelgrau"), 0xFF282828.toInt()),
    MEDIUM(tr("Mittelgrau"), 0xFF535353.toInt()),
    LIGHT(tr("Hellgrau"), 0xFFB8B8B8.toInt()),
    CUSTOM(tr("Eigene Farbe"), null),
}

enum class Side(val label: String) { LEFT(tr("Links")), RIGHT(tr("Rechts")) }
enum class BarPosition(val label: String) { TOP(tr("Oben")), BOTTOM(tr("Unten")) }
enum class SliderPlacement(val label: String) { LEFT(tr("Links")), RIGHT(tr("Rechts")), HIDDEN(tr("Aus")) }

/** Umgang mit Dateien, deren Profil vom Arbeitsfarbraum abweicht (Photoshop: Farbmanagement-Richtlinien). */
enum class ProfilePolicy(val label: String, val description: String) {
    KEEP(tr("Eingebettetes Profil beibehalten"), tr("Farben bleiben exakt, das Dokument behält sein Profil")),
    CONVERT(tr("In Arbeitsfarbraum umwandeln"), tr("Beim Öffnen in den Arbeitsfarbraum umrechnen")),
}

/** Vordefinierte Akzentfarben (Ausgangsfarbe für das Material-3-Farbschema). */
val SEED_PRESETS = listOf(
    tr("Indigo") to 0xFF4A5C92.toInt(),
    tr("Blau") to 0xFF1E88E5.toInt(),
    tr("Petrol") to 0xFF00796B.toInt(),
    tr("Grün") to 0xFF43A047.toInt(),
    tr("Oliv") to 0xFF827717.toInt(),
    tr("Bernstein") to 0xFFFFA000.toInt(),
    tr("Orange") to 0xFFF4511E.toInt(),
    tr("Rot") to 0xFFD32F2F.toInt(),
    tr("Magenta") to 0xFFC2185B.toInt(),
    tr("Violett") to 0xFF7B1FA2.toInt(),
    tr("Schiefer") to 0xFF607D8B.toInt(),
    tr("Graphit") to 0xFF5F5F5F.toInt(),
)

data class AppSettings(
    // Darstellung
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorSource: ColorSource = ColorSource.DYNAMIC,
    val seedColor: Int = SEED_PRESETS[0].second,
    /** Tiefschwarze Flächen im dunklen Design (OLED). */
    val pureBlack: Boolean = false,
    val canvasBg: CanvasBg = CanvasBg.AUTO,
    val canvasCustom: Int = 0xFF3A3A3A.toInt(),
    // Arbeitsbereich
    val toolbarSide: Side = Side.LEFT,
    val toolLabels: Boolean = true,
    val layersSide: Side = Side.RIGHT,
    val layersWidth: Int = 340,
    val optionsBar: BarPosition = BarPosition.TOP,
    val quickSliders: SliderPlacement = SliderPlacement.LEFT,
    // Farbproof
    val proofCondition: ProofCondition = ProofCondition.COATED,
    val proofSimulatePaper: Boolean = false,
    val gamutWarningColor: Int = 0xFF808080.toInt(),
    /** Eigenes ICC-Profil für den Proof (Dateiname in der Profilbibliothek); null = modellierte Bedingung. */
    val proofIcc: String? = null,
    val proofIntent: RenderingIntent = RenderingIntent.RELATIVE,
    val proofBpc: Boolean = true,
    // Farbmanagement
    val workingRgb: IccProfiles.Builtin = IccProfiles.Builtin.SRGB,
    val profilePolicy: ProfilePolicy = ProfilePolicy.KEEP,
    val conversionIntent: RenderingIntent = RenderingIntent.RELATIVE,
    val conversionBpc: Boolean = true,
    /** Beim Export (PNG/JPEG) in sRGB umwandeln statt das Dokumentprofil einzubetten. */
    val exportToSrgb: Boolean = false,
    /** Exportieren als: zuletzt gewähltes Format und JPEG-Qualität (1..100). */
    val exportJpeg: Boolean = true,
    val jpegQuality: Int = 90,
    /** Exportieren als: Format (JPEG, PNG, WebP), Größe (lange Kante in px, 0 = Prozent) und Dateinamen-Zusatz. */
    val exportFormat: ExportFormat = ExportFormat.JPEG,
    val exportPercent: Int = 100,
    val exportLongEdge: Int = 0,
    val exportSuffix: String = "",
    /** Eigene Exportvorgaben (zusätzlich zu [ExportPreset.builtIns]). */
    val exportPresets: List<ExportPreset> = emptyList(),
    /** Zuletzt verwendete Druckeinstellungen. */
    val print: PrintOptions = PrintOptions(),
    // Ansicht: Lineale, Hilfslinien, Ausrichten
    val showRulers: Boolean = true,
    val showGuides: Boolean = true,
    val snap: Boolean = true,
    val smartGuides: Boolean = true,
    /** Bild auf der Grafikkarte zusammensetzen (gleiches Ergebnis wie der Prozessor, deutlich schneller). */
    val gpuCompose: Boolean = true,
    // TIFF speichern
    val tiffCompression: TiffWriter.Compression = TiffWriter.Compression.LZW,
    val tiffLayers: Boolean = true,
    /** Einführung beim ersten Start gesehen. */
    val introSeen: Boolean = false,
    /** Sprache der Oberfläche (gilt ab dem nächsten Start). */
    val language: Language = Language.SYSTEM,
) {
    /** Vordefinierte Arbeitsbereiche. */
    enum class Preset(val label: String, val description: String) {
        STANDARD(tr("Standard"), tr("Werkzeuge links, Ebenen rechts")),
        LEFT_HANDED(tr("Linkshänder"), tr("Werkzeuge und Schnellregler rechts, Ebenen links")),
        MINIMAL(tr("Minimal"), tr("Schmale Werkzeugleiste, Optionen unten, keine Schnellregler")),
    }

    fun withPreset(p: Preset): AppSettings = when (p) {
        Preset.STANDARD -> copy(toolbarSide = Side.LEFT, toolLabels = true, layersSide = Side.RIGHT, layersWidth = 340,
            optionsBar = BarPosition.TOP, quickSliders = SliderPlacement.LEFT)
        Preset.LEFT_HANDED -> copy(toolbarSide = Side.RIGHT, toolLabels = true, layersSide = Side.LEFT, layersWidth = 340,
            optionsBar = BarPosition.TOP, quickSliders = SliderPlacement.RIGHT)
        Preset.MINIMAL -> copy(toolbarSide = Side.LEFT, toolLabels = false, layersSide = Side.RIGHT, layersWidth = 300,
            optionsBar = BarPosition.BOTTOM, quickSliders = SliderPlacement.HIDDEN)
    }
}

/** Dauerhafte Ablage der Einstellungen (SharedPreferences). */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(f: (AppSettings) -> AppSettings) {
        val s = f(_settings.value)
        _settings.value = s
        save(s)
    }

    private inline fun <reified E : Enum<E>> enumOf(key: String, def: E): E =
        prefs.getString(key, null)?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: def

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = enumOf("themeMode", d.themeMode),
            colorSource = enumOf("colorSource", d.colorSource),
            seedColor = prefs.getInt("seedColor", d.seedColor),
            pureBlack = prefs.getBoolean("pureBlack", d.pureBlack),
            canvasBg = enumOf("canvasBg", d.canvasBg),
            canvasCustom = prefs.getInt("canvasCustom", d.canvasCustom),
            toolbarSide = enumOf("toolbarSide", d.toolbarSide),
            toolLabels = prefs.getBoolean("toolLabels", d.toolLabels),
            layersSide = enumOf("layersSide", d.layersSide),
            layersWidth = prefs.getInt("layersWidth", d.layersWidth),
            optionsBar = enumOf("optionsBar", d.optionsBar),
            quickSliders = enumOf("quickSliders", d.quickSliders),
            proofCondition = enumOf("proofCondition", d.proofCondition),
            proofSimulatePaper = prefs.getBoolean("proofSimulatePaper", d.proofSimulatePaper),
            gamutWarningColor = prefs.getInt("gamutWarningColor", d.gamutWarningColor),
            proofIcc = prefs.getString("proofIcc", null),
            proofIntent = enumOf("proofIntent", d.proofIntent),
            proofBpc = prefs.getBoolean("proofBpc", d.proofBpc),
            workingRgb = enumOf("workingRgb", d.workingRgb),
            profilePolicy = enumOf("profilePolicy", d.profilePolicy),
            conversionIntent = enumOf("conversionIntent", d.conversionIntent),
            conversionBpc = prefs.getBoolean("conversionBpc", d.conversionBpc),
            exportToSrgb = prefs.getBoolean("exportToSrgb", d.exportToSrgb),
            exportJpeg = prefs.getBoolean("exportJpeg", d.exportJpeg),
            jpegQuality = prefs.getInt("jpegQuality", d.jpegQuality).coerceIn(1, 100),
            exportFormat = enumOf("exportFormat", if (prefs.getBoolean("exportJpeg", true)) ExportFormat.JPEG else ExportFormat.PNG),
            exportPercent = prefs.getInt("exportPercent", d.exportPercent).coerceIn(1, 100),
            exportLongEdge = prefs.getInt("exportLongEdge", d.exportLongEdge).coerceAtLeast(0),
            exportSuffix = prefs.getString("exportSuffix", null) ?: d.exportSuffix,
            exportPresets = prefs.getString("exportPresets", null)?.lines()?.mapNotNull { ExportPreset.decode(it) } ?: d.exportPresets,
            print = PrintOptions.decode(prefs.getString("printOptions", null)),
            showRulers = prefs.getBoolean("showRulers", d.showRulers),
            showGuides = prefs.getBoolean("showGuides", d.showGuides),
            snap = prefs.getBoolean("snap", d.snap),
            smartGuides = prefs.getBoolean("smartGuides", d.smartGuides),
            gpuCompose = prefs.getBoolean("gpuCompose", d.gpuCompose),
            tiffCompression = enumOf("tiffCompression", d.tiffCompression),
            tiffLayers = prefs.getBoolean("tiffLayers", d.tiffLayers),
            introSeen = prefs.getBoolean("introSeen", d.introSeen),
            language = enumOf("language", d.language),
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString("themeMode", s.themeMode.name)
            .putString("colorSource", s.colorSource.name)
            .putInt("seedColor", s.seedColor)
            .putBoolean("pureBlack", s.pureBlack)
            .putString("canvasBg", s.canvasBg.name)
            .putInt("canvasCustom", s.canvasCustom)
            .putString("toolbarSide", s.toolbarSide.name)
            .putBoolean("toolLabels", s.toolLabels)
            .putString("layersSide", s.layersSide.name)
            .putInt("layersWidth", s.layersWidth)
            .putString("optionsBar", s.optionsBar.name)
            .putString("quickSliders", s.quickSliders.name)
            .putString("proofCondition", s.proofCondition.name)
            .putBoolean("proofSimulatePaper", s.proofSimulatePaper)
            .putInt("gamutWarningColor", s.gamutWarningColor)
            .putString("proofIcc", s.proofIcc)
            .putString("proofIntent", s.proofIntent.name)
            .putBoolean("proofBpc", s.proofBpc)
            .putString("workingRgb", s.workingRgb.name)
            .putString("profilePolicy", s.profilePolicy.name)
            .putString("conversionIntent", s.conversionIntent.name)
            .putBoolean("conversionBpc", s.conversionBpc)
            .putBoolean("exportToSrgb", s.exportToSrgb)
            .putBoolean("exportJpeg", s.exportJpeg)
            .putInt("jpegQuality", s.jpegQuality)
            .putString("exportFormat", s.exportFormat.name)
            .putInt("exportPercent", s.exportPercent)
            .putInt("exportLongEdge", s.exportLongEdge)
            .putString("exportSuffix", s.exportSuffix)
            .putString("exportPresets", s.exportPresets.joinToString("\n") { it.encode() })
            .putString("printOptions", s.print.encode())
            .putBoolean("showRulers", s.showRulers)
            .putBoolean("showGuides", s.showGuides)
            .putBoolean("snap", s.snap)
            .putBoolean("smartGuides", s.smartGuides)
            .putBoolean("gpuCompose", s.gpuCompose)
            .putString("tiffCompression", s.tiffCompression.name)
            .putBoolean("tiffLayers", s.tiffLayers)
            .putBoolean("introSeen", s.introSeen)
            .putString("language", s.language.name)
            .apply()
    }
}


/** Aktuelle Exporteinstellungen als (namenlose) Vorgabe. */
val AppSettings.exportSpec: ExportPreset
    get() = ExportPreset("", exportFormat, jpegQuality, exportLongEdge, exportPercent, exportToSrgb, exportSuffix)

fun AppSettings.withExport(p: ExportPreset) = copy(
    exportFormat = p.format, jpegQuality = p.quality, exportLongEdge = p.longEdge, exportPercent = p.percent,
    exportToSrgb = p.srgb, exportSuffix = p.suffix, exportJpeg = p.format == ExportFormat.JPEG,
)
