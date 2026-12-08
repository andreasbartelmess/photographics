package de.photographics.gnome

import de.photographics.core.I18n
import de.photographics.core.image.SlabTileMemory
import de.photographics.core.image.TileMemory
import de.photographics.core.tr
import org.gnome.adw.AboutDialog
import org.gnome.adw.Application
import org.gnome.gio.ApplicationFlags
import org.gnome.gio.SimpleAction
import org.gnome.gtk.License
import org.gnome.gtk.RecentManager
import java.io.File
import java.nio.ByteBuffer

/** Name der Symbole und Ressourcen (gleich für stabile und Testfassung). */
const val ICON_ID = "de.andreasbartelmess.Photographics"

/** Anwendungs-ID (D-Bus); im Flatpak die des Pakets – die Testfassung heißt „….Devel“. */
val APP_ID: String = System.getenv("PG_APP_ID")?.takeIf { it.isNotBlank() } ?: ICON_ID
const val VERSION = "0.7.0"

class PhotographicsApp {
    // Testläufe (Bildschirmfoto) als eigene Instanz, sonst übernimmt eine laufende App die Dateien
    val adw = Application(APP_ID, if (System.getenv("PG_SCREENSHOT") != null || System.getenv("PG_NON_UNIQUE") == "1") setOf(ApplicationFlags.HANDLES_OPEN, ApplicationFlags.NON_UNIQUE) else setOf(ApplicationFlags.HANDLES_OPEN))
    private val windows = ArrayList<MainWindow>()

    companion object { var instance: PhotographicsApp? = null }

    init {
        instance = this
        adw.onStartup { setupStyle(); GpuRender.warmUp() }
        adw.onActivate { (windows.lastOrNull() ?: newWindow()).also { it.present(); offerRecovery(it) } }
        adw.onOpen { files, _ ->
            for (f in files.orEmpty()) {
                val path = f?.local() ?: continue
                // Leeres Fenster wiederverwenden, sonst je Datei ein neues
                val w = windows.firstOrNull { it.session == null } ?: newWindow()
                w.present(); w.openFile(path)
            }
            windows.lastOrNull()?.let { offerRecovery(it) }
        }
        val quit = SimpleAction("quit", null)
        quit.onActivate { _ -> for (w in windows.toList()) w.window.close() }
        adw.addAction(quit)
        adw.setAccelsForAction("app.quit", arrayOf("<Control>q"))
        val about = SimpleAction("about", null)
        about.onActivate { _ -> showAbout() }
        adw.addAction(about)
        val new = SimpleAction("new-window", null)
        new.onActivate { _ -> newWindow().present() }
        adw.addAction(new)
        adw.setAccelsForAction("app.new-window", arrayOf("<Control>n"))
    }

    /** Eigene Stile und das App-Icon (auch beim Start aus dem Quellbaum ohne Installation). */
    private fun setupStyle() {
        val display = org.gnome.gdk.Display.getDefault() ?: return
        val css = org.gnome.gtk.CssProvider()
        css.loadFromString(
            """
            .layer-thumb, .mask-thumb { background-color: alpha(currentColor, 0.08); border-radius: 3px; }
            .thumb-frame { padding: 2px; border-radius: 5px; }
            .thumb-selected { box-shadow: inset 0 0 0 2px @accent_color; }
            button.eye, button.disclosure { padding: 2px; min-width: 24px; min-height: 24px; }
            .layer-list row { padding-top: 0; padding-bottom: 0; }
            .layer-list row.drop-above { box-shadow: inset 0 2px 0 @accent_color; }
            .layer-list row.drop-below { box-shadow: inset 0 -2px 0 @accent_color; }
            .layer-list row.drop-into { background-color: alpha(@accent_color, 0.25); }
            .layer-list row.hidden-layer .layer-thumb, .layer-list row.hidden-layer .mask-thumb { opacity: 0.45; }
            .tool-palette button { padding: 6px; }
            .toolbar-scroller { min-height: 46px; }
            .toolbar-scroller > scrollbar { opacity: 0; }
            .options-bar { padding-top: 0; padding-bottom: 0; }
            .node-zoom { border-radius: 999px; padding: 3px; }
            .node-zoom > button { min-width: 30px; min-height: 30px; padding: 0 6px; border-radius: 999px; }
            .options-bar spinbutton > button { min-width: 20px; padding-left: 3px; padding-right: 3px; }
            .options-bar spinbutton > text { padding-left: 6px; padding-right: 2px; }
            .options-bar dropdown > button, .options-bar menubutton > button { padding-left: 8px; padding-right: 6px; }
            .sidebar-tabs > button { padding-top: 4px; padding-bottom: 4px; padding-left: 6px; padding-right: 6px; min-width: 0; }
            .gallery-preview { background-color: alpha(currentColor, 0.04); padding: 12px; }
            .gallery-item { padding: 4px; }
            .gallery-thumb { border-radius: 6px; }
            .wordmark { font-family: "Adwaita Sans", sans-serif; font-weight: 400; font-size: 32px; letter-spacing: -0.3px; }
            button.card.preset-card { padding: 12px; }
            button.card.recent-card { padding: 0; }
            .recent-card .recent-thumb { background-color: alpha(currentColor, 0.06); border-radius: 12px 12px 0 0; }
            .recent-card overlay { border-radius: 12px 12px 0 0; }
            """.trimIndent()
        )
        org.gnome.gtk.Gtk.styleContextAddProviderForDisplay(display, css, org.gnome.gtk.Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        runCatching {
            // Ohne index.theme sucht GTK Symbole direkt im Suchpfad (nicht in hicolor/…)
            val dir = File(FileIO.cacheDir, "icons").apply { deleteRecursively(); mkdirs() }
            val actionIcons = (Tool.entries.map { it.icon } + listOf("pg-mask-symbolic", "pg-fx-symbolic", "pg-adjust-symbolic", "pg-smart-symbolic", "pg-ai-remove-symbolic", "pg-lock-alpha-symbolic", "pg-clip-symbolic", "pg-hidden-symbolic", "pg-hand-symbolic", "pg-eyedropper-add-symbolic", "pg-eyedropper-subtract-symbolic", "pg-eyedropper-black", "pg-eyedropper-gray", "pg-eyedropper-white", "pg-path-to-selection-symbolic", "pg-selection-to-path-symbolic", "pg-selection-to-channel-symbolic", "pg-path-fill-symbolic", "pg-path-stroke-symbolic", "pg-clipping-path-symbolic", "pg-pen-symbolic")).distinct()
            for (name in listOf("scalable/apps/$ICON_ID.svg", "symbolic/apps/$ICON_ID-symbolic.svg") + actionIcons.map { "symbolic/actions/$it.svg" }) {
                val out = File(dir, name.substringAfterLast('/'))
                PhotographicsApp::class.java.getResourceAsStream("/icons/hicolor/$name")?.use { i -> out.outputStream().use { i.copyTo(it) } }
            }
            org.gnome.gtk.IconTheme.getForDisplay(display).addSearchPath(dir.path)
        }
        org.gnome.gtk.Window.setDefaultIconName(ICON_ID)
    }

    private var recoveryChecked = false

    /**
     * Beim ersten Fenster: Sicherungen aus einem früheren Lauf (Absturz, Abmelden ohne Speichern)
     * anbieten. Die App läuft nur einmal, also gehört hier vorhandenes keinem offenen Fenster.
     */
    private fun offerRecovery(w: MainWindow) {
        // Testläufe (PG_SCREENSHOT) nicht – außer ausdrücklich zum Testen der Wiederherstellung
        if (recoveryChecked || System.getenv("PG_SCREENSHOT") != null && System.getenv("PG_RECOVERY_TEST") == null) return
        recoveryChecked = true
        val found = FileIO.recoveryDir.listFiles()?.filter { it.isDirectory }?.mapNotNull { d ->
            val r = de.photographics.core.editor.Recovery(d)
            r.info()?.let { r to it } ?: run { r.delete(); null }
        }.orEmpty().sortedBy { it.second.time }
        if (found.isEmpty()) return
        val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        val list = found.joinToString("\n") { (_, i) -> tr("„{0}“ ({1} × {2} px), gesichert am {3}", i.name, i.width, i.height, fmt.format(java.util.Date(i.time))) }
        val d = org.gnome.adw.AlertDialog(tr("Ungespeicherte Arbeit wiederherstellen?"),
            tr("photographics wurde beendet, ohne zu speichern. Automatisch gesichert:") + "\n\n" + list)
        d.addResponse("discard", tr("Verwerfen"))
        d.addResponse("restore", tr("Wiederherstellen"))
        d.setResponseAppearance("discard", org.gnome.adw.ResponseAppearance.DESTRUCTIVE)
        d.setResponseAppearance("restore", org.gnome.adw.ResponseAppearance.SUGGESTED)
        d.defaultResponse = "restore"; d.closeResponse = "restore"
        var answered = false
        fun answer(id: String?) {
            if (answered) return   // Schließen löst ebenfalls eine Antwort aus
            answered = true
            if (id == "discard") { for ((r, _) in found) r.delete(); return }
            // Erste Sicherung im leeren Fenster, weitere je in einem neuen
            for ((k, p) in found.withIndex()) {
                val win = if (k == 0 && w.session == null) w else newWindow().also { it.present() }
                win.openRecovery(p.first, p.second)
            }
        }
        d.onResponse(null) { id -> answer(id) }
        d.present(w.window)
        if (System.getenv("PG_RECOVERY_TEST") == "restore") org.gnome.glib.GLib.timeoutAddOnce(500) { d.forceClose(); answer("restore") }
    }

    /** Bilder der übrigen Fenster für den Kontaktabzug. */
    fun printItems(except: MainWindow): List<Printing.Item> = windows.filter { it !== except }.mapNotNull { w -> w.session?.let { Printing.Item(it.doc, it.name) } }

    /** Bilder aller Fenster für den Stapelexport. */
    fun openImages(): List<ExportDialog.BatchItem> = windows.mapNotNull { w -> w.session?.let { s -> ExportDialog.BatchItem(s.name, s, null) } }

    fun newWindow(): MainWindow {
        val w = MainWindow(this)
        windows += w
        w.window.onDestroy { windows -= w }
        return w
    }

    /** Zuletzt verwendete Dateien (GNOME-weit, z. B. im Dateiauswahldialog). */
    fun recent(f: File) {
        runCatching { RecentManager.getDefault().addItem(f.toURI().toString()) }
    }

    private fun showAbout() {
        val d = AboutDialog()
        d.applicationName = "photographics"
        d.applicationIcon = ICON_ID
        d.version = VERSION
        d.developerName = "Andreas Bartelmess"
        d.comments = tr("Ebenenbasierte Bildbearbeitung für GNOME")
        d.website = "https://photographics.andreasbartelmess.de"
        d.issueUrl = "https://github.com/andreasbartelmess/photographics/issues"
        d.licenseType = License.GPL_3_0
        d.copyright = "© 2026 Andreas Bartelmess"
        d.present(adw.activeWindow)
    }

    fun run(args: Array<String>): Int {
        System.getenv("PG_SCREENSHOT")?.let { path -> screenshotLater(File(path)) }
        return adw.run(arrayOf("photographics") + args)
    }

    /**
     * Für Tests und Bilder der Website: rendert das Fenster nach einer Wartezeit in eine PNG-Datei
     * und beendet die App (`PG_SCREENSHOT=datei.png`, Wartezeit `PG_SCREENSHOT_DELAY` in ms).
     */
    private fun screenshotLater(out: File) {
        val delay = System.getenv("PG_SCREENSHOT_DELAY")?.toIntOrNull() ?: 3000
        // Wie auf einem Bildschirm mit dieser Skalierung (Kachelkanten liegen dann auf Gerätepixeln)
        val scale = System.getenv("PG_SCREENSHOT_SCALE")?.toDoubleOrNull() ?: 1.0
        org.gnome.glib.GLib.timeoutAddOnce(100) { windows.lastOrNull()?.debugScale(scale) }
        // Fensteraktionen nacheinander auslösen (z. B. PG_ACTIONS=new-layer,duplicate-layer,undo)
        System.getenv("PG_ACTIONS")?.split(',')?.filter { it.isNotBlank() }?.forEachIndexed { i, name ->
            org.gnome.glib.GLib.timeoutAddOnce(delay / 3 + i * 300) {
                val n = name.trim()
                if (n.startsWith("shot:")) shoot(File(out.parentFile, n.substring(5) + ".png")) else windows.lastOrNull()?.debugAction(n)
            }
        }
        System.getenv("PG_SCREENSHOT_ZOOM")?.toDoubleOrNull()?.let { z ->
            org.gnome.glib.GLib.timeoutAddOnce(delay / 2) { windows.lastOrNull()?.debugZoom(z) }
        }
        org.gnome.glib.GLib.timeoutAddOnce(delay) {
            shoot(out, scale)
            adw.quit()
        }
    }

    /** Fenster jetzt als PNG speichern (auch als Testaktion „shot:name“ mitten im Ablauf). */
    fun shoot(out: File, scale: Double = System.getenv("PG_SCREENSHOT_SCALE")?.toDoubleOrNull() ?: 1.0) {
        run {
            // PG_SCREENSHOT_WINDOW=0: erstes Fenster (z. B. Ursprung von „Inhalt bearbeiten“), sonst das neueste
            val win = (System.getenv("PG_SCREENSHOT_WINDOW")?.toIntOrNull()?.let { windows.getOrNull(it) } ?: windows.lastOrNull())?.window
            if (win != null) shootWindow(win, out, scale)
        }
    }

    /** Bildschirmfoto eines einzelnen Fensters (auch freie Einstellungsfenster). */
    fun shootWindow(win: org.gnome.gtk.Window, out: File, scale: Double = 1.0) {
        run {
            run {
                val paintable = org.gnome.gtk.WidgetPaintable(win)
                val snap = org.gnome.gtk.Snapshot()
                snap.scale(scale.toFloat(), scale.toFloat())
                paintable.snapshot(snap, win.width.toDouble(), win.height.toDouble())
                val node = snap.toNode()
                val vp = org.gnome.graphene.Rect().init(0f, 0f, (win.width * scale).toFloat(), (win.height * scale).toFloat())
                val tex = node?.let { win.renderer?.renderTexture(it, vp) }
                if (tex?.saveToPng(out.path) == true) println("Bildschirmfoto: $out") else System.err.println("Bildschirmfoto fehlgeschlagen (Knoten ${node != null}, Renderer ${win.renderer != null}, Textur ${tex != null}, ${win.width}x${win.height})")
            }
        }
    }
}

/**
 * `photographics --gpu-check`: ohne Fenster prüfen, ob die KI-Hochskalierung auf der Grafikkarte
 * läuft (Grafikkarte, Zeit für ein Testbild, Abweichung zum Prozessor nicht nötig). Für Fehlersuche
 * auf fremden Rechnern und im Flatpak.
 */
private fun gpuCheck(): Int {
    val m = de.photographics.gnome.ai.AiModelManager.firstReady(de.photographics.gnome.ai.AiPurpose.UPSCALE)
        ?: run { println("Kein Hochskalierungsmodell installiert."); return 1 }
    val f = de.photographics.gnome.ai.AiModelManager.modelFile(m)!!
    val w = 800; val h = 600
    val px = IntArray(w * h) { i -> val x = i % w; val y = i / w; (0xFF shl 24) or ((x * 255 / w) shl 16) or ((((x * 7) xor (y * 13)) and 255) shl 8) or (y * 255 / h) }
    val src = de.photographics.core.image.TileGrid.fromPixels(w, h, px)
    // Wie in der App: die Anzeige hat ihren Kontext schon auf diesem Thread, die Hochskalierung kommt dazu
    val display = de.photographics.core.gpu.GpuDisplay { de.photographics.gpu.HeadlessEgl.open()?.let { de.photographics.gpu.LwjglGles() to it } }
    val doc = de.photographics.core.doc.Document(w, h).also { it.root.add(de.photographics.core.doc.PixelLayer("Test", src.copy())) }
    val rect = de.photographics.core.image.IntRect(0, 0, w, h)
    val shown = display.render(doc, rect, 1) != null
    val up = de.photographics.core.ai.GpuUpscaler(f, { de.photographics.gpu.HeadlessEgl.open()?.let { de.photographics.gpu.LwjglGles() to it } })
    val t0 = System.nanoTime()
    val code = runCatching { up.upscale(src, w * 4, h * 4) }.fold(
        { println("GPU-Hochskalierung (${m.title}) auf ${up.renderer}: ${w}×$h → 4× in ${(System.nanoTime() - t0) / 1_000_000} ms"); 0 },
        { e -> println("GPU-Hochskalierung nicht möglich: $e"); 2 })
    if (!shown) { println("GPU-Anzeige: nicht verfügbar (${display.broken})"); return code }
    // Anzeige danach mit einem geänderten Bild gegen den Prozessor prüfen
    (doc.root.children[0] as de.photographics.core.doc.PixelLayer).pixels = de.photographics.core.image.TileGrid.fromPixels(w, h, IntArray(w * h) { px[it] xor 0x00A5A5A5 })
    val after = display.render(doc, rect, 1)
    de.photographics.core.render.Compositor.prepare(doc, 1, rect)
    val cpu = de.photographics.core.render.Compositor.renderArgbSampled(doc, rect, 1)
    var worst = 0
    if (after != null) for (i in cpu.indices) for (sh in intArrayOf(24, 16, 8, 0)) worst = maxOf(worst, kotlin.math.abs(((cpu[i] shr sh) and 0xFF) - ((after[i] shr sh) and 0xFF)))
    display.close()
    return when {
        after == null -> { println("GPU-Anzeige nach der Hochskalierung abgeschaltet: ${display.broken}"); 3 }
        worst > 2 -> { println("GPU-Anzeige nach der Hochskalierung FALSCH (Abweichung $worst)"); 3 }
        else -> { println("GPU-Anzeige nach der Hochskalierung: in Ordnung"); code }
    }
}

fun main(args: Array<String>) {
    if ("--gpu-check" in args) {
        de.photographics.core.image.TileMemory.current = SlabTileMemory(limitBytes = 4L shl 30, newSlab = { bytes -> ByteBuffer.allocateDirect(bytes) })
        System.exit(gpuCheck())
    }
    org.gnome.glib.GLib.setApplicationName("photographics")
    I18n.lang = when (Settings.language) { Settings.Language.DE -> I18n.Lang.DE; Settings.Language.EN -> I18n.Lang.EN; else -> systemLanguage() }
    de.photographics.core.doc.TextRasterizer.current = PangoText
    de.photographics.core.text.TextSystem.catalog = fontCatalog()
    TileMemory.current = SlabTileMemory(
        limitBytes = tileBudget(),
        newSlab = { bytes -> ByteBuffer.allocateDirect(bytes) },
    )
    System.exit(PhotographicsApp().run(args))
}

/**
 * Schriften für den eigenen Textsatz: System (im Flatpak zusätzlich die des Rechners unter /run/host),
 * Benutzer und in photographics importierte Schriften. Der Index liegt im Cache-Ordner.
 */
fun fontDir(): java.io.File {
    val data = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")
    return java.io.File(data, "photographics/fonts")
}

private fun fontCatalog(): de.photographics.core.text.FontCatalog {
    val home = System.getProperty("user.home")
    val cache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.cache"
    val dirs = listOf("/usr/share/fonts", "/usr/local/share/fonts", "/run/host/fonts", "/run/host/user-fonts", "/run/host/local-fonts",
        "$home/.local/share/fonts", "$home/.fonts").map { java.io.File(it) } + fontDir()
    return de.photographics.core.text.FontCatalog(dirs, java.io.File(cache, "photographics/fonts.idx"))
}

private fun systemLanguage(): I18n.Lang {
    val l = listOf("LANGUAGE", "LC_ALL", "LC_MESSAGES", "LANG").firstNotNullOfOrNull { System.getenv(it)?.takeIf { v -> v.isNotBlank() && v != "C" && v != "POSIX" } }
    return if (l == null || l.startsWith("de")) I18n.Lang.DE else I18n.Lang.EN
}

/** Pixelspeicher: 40 % des Arbeitsspeichers, höchstens so viel, wie die JVM außerhalb des Heaps darf. */
private fun tileBudget(): Long {
    val total = (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean)?.totalMemorySize ?: (8L shl 30)
    return (total * 0.4).toLong().coerceIn(512L shl 20, 14L shl 30)
}
