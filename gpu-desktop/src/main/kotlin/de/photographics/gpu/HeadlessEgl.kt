package de.photographics.gpu

import org.lwjgl.PointerBuffer
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10.*
import org.lwjgl.egl.EGL12.EGL_OPENGL_ES_API
import org.lwjgl.egl.EGL12.eglBindAPI
import org.lwjgl.egl.EGL14.eglGetCurrentContext
import org.lwjgl.egl.EXTPlatformBase.eglGetPlatformDisplayEXT
import de.photographics.core.gpu.GlContext
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLESCapabilities

/**
 * OpenGL-ES-3-Kontext ohne Fenster (Tests, Hintergrundrechnen): bevorzugt Mesas „surfaceless“-
 * Plattform, sonst die Standardanzeige. [open] liefert null, wenn kein Treiber verfügbar ist.
 *
 * Mehrere Kontexte auf einem Thread (Anzeige + KI-Hochskalierung auf dem Engine-Thread) vertragen
 * sich: [open] merkt sich den bisher aktuellen Kontext, [close] macht ihn wieder aktuell, und das
 * EGL-Display – das sich alle Kontexte im Prozess teilen – wird erst mit dem letzten beendet.
 */
class HeadlessEgl private constructor(
    private val display: Long, private val surface: Long, private val context: Long,
    private val caps: GLESCapabilities, private val previous: Previous?,
) : GlContext {
    /** Vor [open] aktueller Kontext des Threads (wird beim Schließen wiederhergestellt). */
    private class Previous(val display: Long, val draw: Long, val read: Long, val context: Long, val caps: GLESCapabilities?)

    private var closed = false

    override fun makeCurrent(): Boolean {
        if (closed) return false
        val ok = (eglGetCurrentContext() == context && eglGetCurrentDisplay() == display) ||
            eglMakeCurrent(display, surface, surface, context)
        if (ok) GLES.setCapabilities(caps)
        return ok
    }

    override fun close() {
        if (closed) return
        closed = true
        val wasCurrent = eglGetCurrentContext() == context
        if (wasCurrent) eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        eglDestroyContext(display, context)
        if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface)
        val last = synchronized(users) {
            val n = (users[display] ?: 1) - 1
            if (n <= 0) users.remove(display) else users[display] = n
            n <= 0
        }
        if (last) eglTerminate(display)
        // Den Kontext, der vorher aktuell war (z. B. den der Anzeige), wieder aktuell machen
        val p = previous
        if (wasCurrent && p != null && eglGetCurrentContext() == EGL_NO_CONTEXT) {
            if (eglMakeCurrent(p.display, p.draw, p.read, p.context)) GLES.setCapabilities(p.caps)
            else dbg("vorheriger Kontext nicht wiederherstellbar: 0x${Integer.toHexString(eglGetError())}")
        } else if (wasCurrent) GLES.setCapabilities(null)
    }

    companion object {
        /** Offene Kontexte je EGL-Display (eglTerminate erst, wenn keiner mehr offen ist). */
        private val users = HashMap<Long, Int>()

        private const val EGL_PLATFORM_SURFACELESS_MESA = 0x31DD
        private const val EGL_OPENGL_ES3_BIT = 0x40
        private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098

        fun open(): HeadlessEgl? = try { create() } catch (e: Throwable) { System.err.println("Kein EGL: $e"); null }

        private val debug = System.getenv("PG_EGL_DEBUG") != null
        private fun dbg(m: String) { if (debug) System.err.println("EGL: $m") }

        private fun create(): HeadlessEgl? {
            val clientExt = eglQueryString(EGL_NO_DISPLAY, EGL_EXTENSIONS).orEmpty()
            dbg("Client-Erweiterungen: $clientExt")
            var display = EGL_NO_DISPLAY
            if ("EGL_MESA_platform_surfaceless" in clientExt && EGL.getCapabilities().EGL_EXT_platform_base)
                display = eglGetPlatformDisplayEXT(EGL_PLATFORM_SURFACELESS_MESA, 0L, null as IntArray?)
            dbg("surfaceless-Anzeige: $display (platform_base ${EGL.getCapabilities().EGL_EXT_platform_base}, Fehler 0x${Integer.toHexString(eglGetError())})")
            var ok = display != EGL_NO_DISPLAY && run { val ma = IntArray(1); val mi = IntArray(1); eglInitialize(display, ma, mi).also { if (!it) dbg("surfaceless: eglInitialize 0x${Integer.toHexString(eglGetError())}") } }
            // Im Flatpak (und ohne Bildschirm) oft zuverlässiger: Grafikgerät direkt (EGL_EXT_platform_device)
            if (!ok && "EGL_EXT_device_enumeration" in clientExt && "EGL_EXT_platform_device" in clientExt) {
                val devs = PointerBuffer.allocateDirect(8); val cnt = IntArray(1)
                if (org.lwjgl.egl.EXTDeviceEnumeration.eglQueryDevicesEXT(devs, cnt)) {
                    dbg("Geräte: ${cnt[0]}")
                    for (i in 0 until cnt[0]) {
                        val d = eglGetPlatformDisplayEXT(0x313F, devs.get(i), null as IntArray?)
                        if (d == EGL_NO_DISPLAY) continue
                        val ma = IntArray(1); val mi = IntArray(1)
                        if (eglInitialize(d, ma, mi)) {
                            // Software-Rasterizer (llvmpipe) überspringen, wenn es noch weitere Geräte gibt
                            val vendor = eglQueryString(d, EGL_VENDOR).orEmpty()
                            val ext = eglQueryString(d, EGL_EXTENSIONS).orEmpty()
                            dbg("Gerät $i: $vendor")
                            if ("EGL_MESA_device_software" in ext && i < cnt[0] - 1) { if (synchronized(users) { d !in users }) eglTerminate(d); continue }
                            display = d; ok = true; break
                        }
                    }
                }
            }
            if (ok) {
                val major = IntArray(1); val minor = IntArray(1)
                eglInitialize(display, major, minor)
                return finish(display, major, minor)
            }
            if (display == EGL_NO_DISPLAY) display = eglGetDisplay(0L)
            if (display == EGL_NO_DISPLAY) { dbg("keine Anzeige"); return null }
            val major = IntArray(1); val minor = IntArray(1)
            if (!eglInitialize(display, major, minor)) { dbg("eglInitialize fehlgeschlagen: 0x${Integer.toHexString(eglGetError())}"); return null }
            return finish(display, major, minor)
        }

        private fun finish(display: Long, major: IntArray, minor: IntArray): HeadlessEgl? {
            dbg("EGL ${major[0]}.${minor[0]}, ${eglQueryString(display, EGL_VENDOR)}")
            EGL.createDisplayCapabilities(display, major[0], minor[0])
            if (!eglBindAPI(EGL_OPENGL_ES_API)) return null
            val configs = PointerBuffer.allocateDirect(1); val n = IntArray(1)
            val attribs = intArrayOf(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, 0x3040, EGL_OPENGL_ES3_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE)
            val pbuffer = eglChooseConfig(display, attribs, configs, n) && n[0] > 0
            if (!pbuffer) {
                // Ohne Pbuffer (z. B. Geräte-Plattform): Konfiguration ohne Oberfläche, Kontext „surfaceless“
                dbg("keine Pbuffer-Konfiguration (0x${Integer.toHexString(eglGetError())}), versuche surfaceless_context")
                val a2 = intArrayOf(0x3040, EGL_OPENGL_ES3_BIT, EGL_NONE)
                if (!eglChooseConfig(display, a2, configs, n) || n[0] == 0) { dbg("keine ES3-Konfiguration: 0x${Integer.toHexString(eglGetError())}"); return null }
            }
            val config = configs.get(0)
            val surface = if (pbuffer) eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE)) else EGL_NO_SURFACE
            val ctx = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE))
            if (ctx == EGL_NO_CONTEXT) { dbg("kein Kontext: 0x${Integer.toHexString(eglGetError())}"); return null }
            val prev = eglGetCurrentContext().takeIf { it != EGL_NO_CONTEXT }?.let {
                Previous(eglGetCurrentDisplay(), eglGetCurrentSurface(EGL_DRAW), eglGetCurrentSurface(EGL_READ), it,
                    runCatching { GLES.getCapabilities() }.getOrNull())
            }
            if (!eglMakeCurrent(display, surface, surface, ctx)) {
                dbg("eglMakeCurrent fehlgeschlagen: 0x${Integer.toHexString(eglGetError())}")
                eglDestroyContext(display, ctx)
                if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface)
                prev?.let { p -> if (eglMakeCurrent(p.display, p.draw, p.read, p.context)) GLES.setCapabilities(p.caps) }
                return null
            }
            val caps = GLES.createCapabilities()
            synchronized(users) { users[display] = (users[display] ?: 0) + 1 }
            return HeadlessEgl(display, surface, ctx, caps, prev)
        }
    }
}
