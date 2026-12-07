package de.photographics.gnome

import de.photographics.core.color.IccProfiles
import de.photographics.core.color.Palette
import de.photographics.core.color.PaletteIO
import de.photographics.core.color.ProofCondition
import de.photographics.core.tools.BrushPreset
import de.photographics.core.tools.BrushSettings
import de.photographics.core.tiff.TiffWriter
import java.io.File
import java.util.Properties

/** Einstellungen der GNOME-Version (~/.config/photographics/settings.properties). */
object Settings {
    enum class Language(val code: String?) { SYSTEM(null), DE("de"), EN("en") }

    private val dir: File by lazy {
        val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config")
        File(base, "photographics").apply { mkdirs() }
    }
    private val file get() = File(dir, "settings.properties")
    private val p = Properties().apply { runCatching { file.inputStream().use { load(it) } } }

    private fun <E : Enum<E>> enum(key: String, def: E, all: Array<E>): E = all.firstOrNull { it.name == p.getProperty(key) } ?: def
    private fun bool(key: String, def: Boolean) = p.getProperty(key)?.toBooleanStrictOrNull() ?: def
    private fun set(key: String, v: Any) { p.setProperty(key, v.toString()); runCatching { file.outputStream().use { p.store(it, "photographics") } } }

    var language: Language
        get() = enum("language", Language.SYSTEM, Language.entries.toTypedArray())
        set(v) = set("language", v.name)
    var workingRgb: IccProfiles.Builtin
        get() = enum("workingRgb", IccProfiles.Builtin.SRGB, IccProfiles.Builtin.entries.toTypedArray())
        set(v) = set("workingRgb", v.name)
    var proofCondition: ProofCondition
        get() = enum("proofCondition", ProofCondition.COATED, ProofCondition.entries.toTypedArray())
        set(v) = set("proofCondition", v.name)
    var proofSimulatePaper: Boolean
        get() = bool("proofSimulatePaper", false)
        set(v) = set("proofSimulatePaper", v)
    var exportToSrgb: Boolean
        get() = bool("exportToSrgb", true)
        set(v) = set("exportToSrgb", v)
    var jpegQuality: Int
        get() = p.getProperty("jpegQuality")?.toIntOrNull()?.coerceIn(1, 100) ?: 90
        set(v) = set("jpegQuality", v)
    var exportFormat: String
        get() = p.getProperty("exportFormat") ?: "JPEG"
        set(v) = set("exportFormat", v)
    /** Letzte Exportgröße (lange Kante in px, 0 = Prozent), Zusatz am Dateinamen und eigene Vorgaben. */
    var exportLongEdge: Int
        get() = p.getProperty("exportLongEdge")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        set(v) = set("exportLongEdge", v)
    var exportPercent: Int
        get() = p.getProperty("exportPercent")?.toIntOrNull()?.coerceIn(1, 100) ?: 100
        set(v) = set("exportPercent", v)
    var exportSuffix: String
        get() = p.getProperty("exportSuffix") ?: ""
        set(v) = set("exportSuffix", v)
    var exportPresets: List<de.photographics.core.export.ExportPreset>
        get() = p.getProperty("exportPresets")?.lines()?.mapNotNull { de.photographics.core.export.ExportPreset.decode(it) } ?: emptyList()
        set(v) = set("exportPresets", v.joinToString("\n") { it.encode() })
    /** Druckeinstellungen (Papier, Rand, Profil …). */
    var printOptions: de.photographics.core.print.PrintOptions
        get() = de.photographics.core.print.PrintOptions.decode(p.getProperty("printOptions"))
        set(v) = set("printOptions", v.encode())
    /** Breite der rechten Seitenleiste (am Rand ziehbar). */
    var sidebarWidth: Int
        get() = p.getProperty("sidebarWidth")?.toIntOrNull()?.coerceIn(220, 640) ?: 320
        set(v) = set("sidebarWidth", v.toString())
    /** Zuletzt benutzter Zielordner im Stapelexport. */
    var batchFolder: String
        get() = p.getProperty("batchFolder") ?: ""
        set(v) = set("batchFolder", v)

    /** Aktuelle Exporteinstellungen als (namenlose) Vorgabe. */
    var exportSpec: de.photographics.core.export.ExportPreset
        get() = de.photographics.core.export.ExportPreset("",
            de.photographics.core.export.ExportFormat.entries.firstOrNull { it.name == exportFormat }?.takeIf { FileIO.canWrite(it) } ?: de.photographics.core.export.ExportFormat.JPEG,
            jpegQuality, exportLongEdge, exportPercent, exportToSrgb, exportSuffix)
        set(v) { exportFormat = v.format.name; jpegQuality = v.quality; exportLongEdge = v.longEdge; exportPercent = v.percent; exportToSrgb = v.srgb; exportSuffix = v.suffix }
    var tiffCompression: TiffWriter.Compression
        get() = enum("tiffCompression", TiffWriter.Compression.LZW, TiffWriter.Compression.entries.toTypedArray())
        set(v) = set("tiffCompression", v.name)
    /** Bild auf der Grafikkarte zusammensetzen (sonst Prozessor); gleiche Ergebnisse, deutlich schneller. */
    var gpuCompose: Boolean
        get() = bool("gpuCompose", true)
        set(v) = set("gpuCompose", v)
    var snap: Boolean
        get() = bool("snap", true)
        set(v) = set("snap", v)
    var showRulers: Boolean
        get() = bool("showRulers", true)
        set(v) = set("showRulers", v)
    var showGuides: Boolean
        get() = bool("showGuides", true)
        set(v) = set("showGuides", v)
    /** Info-Bedienfeld: erste und zweite Farbanzeige (Photoshop: Info-Bedienfeldoptionen). */
    var infoMode1: de.photographics.core.color.ReadoutMode
        get() = enum("infoMode1", de.photographics.core.color.ReadoutMode.RGB, de.photographics.core.color.ReadoutMode.entries.toTypedArray())
        set(v) = set("infoMode1", v.name)
    var infoMode2: de.photographics.core.color.ReadoutMode
        get() = enum("infoMode2", de.photographics.core.color.ReadoutMode.LAB, de.photographics.core.color.ReadoutMode.entries.toTypedArray())
        set(v) = set("infoMode2", v.name)
    var activePalette: String
        get() = p.getProperty("palette") ?: "Standard"
        set(v) = set("palette", v)
    var recentColors: List<Int>
        get() = p.getProperty("recentColors")?.split(',')?.mapNotNull { it.toLongOrNull(16)?.toInt() } ?: emptyList()
        set(v) = set("recentColors", v.joinToString(",") { Integer.toHexString(it) })

    // ------------------------------------------------------------ Eigene Pinselvorgaben

    private val brushFile get() = File(dir, "brushes.txt")

    /** Eigene Vorgaben (eine Zeile je Vorgabe: Name, Tabulator, Einstellungen). */
    fun userBrushes(): List<BrushPreset> = runCatching {
        brushFile.readLines().mapNotNull { l ->
            val i = l.indexOf('\t'); if (i <= 0) null else BrushPreset(l.substring(0, i), BrushSettings.decode(l.substring(i + 1)))
        }
    }.getOrDefault(emptyList())

    fun saveBrush(name: String, b: BrushSettings) {
        val list = userBrushes().filter { it.name != name } + BrushPreset(name, b)
        brushFile.writeText(list.joinToString("\n") { "${it.name.replace('\t', ' ')}\t${it.settings.encode()}" })
    }

    fun deleteBrush(name: String) {
        brushFile.writeText(userBrushes().filter { it.name != name }.joinToString("\n") { "${it.name}\t${it.settings.encode()}" })
    }

    // ------------------------------------------------------------ Eigene Farbfelder

    val paletteDir: File get() = File(dir, "palettes").apply { mkdirs() }

    fun userPalettes(): List<Palette> = paletteDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }
        ?.mapNotNull { f -> runCatching { PaletteIO.read(f.readBytes(), f.name) }.getOrNull() } ?: emptyList()

    fun savePalette(p: Palette) {
        File(paletteDir, p.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_") + ".gpl").writeText(PaletteIO.writeGpl(p))
    }
}
