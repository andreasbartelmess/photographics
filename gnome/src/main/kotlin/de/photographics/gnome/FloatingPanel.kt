package de.photographics.gnome

import org.gnome.gtk.Widget

/**
 * Freies, verschiebbares Fenster für Einstellungen (Eigenschaften von Korrekturen, Filtern, Text,
 * Aktionsknoten) – nicht modal, das Bild bleibt bedienbar. Schließen (×) ruft [onClose] und
 * versteckt das Fenster nur; es lässt sich mit present() wieder zeigen.
 */
object FloatingPanel {
    fun create(parent: org.gnome.gtk.Window, title: String, child: Widget, width: Int = 360, height: Int = 640, onClose: () -> Unit): org.gnome.adw.Window {
        val w = org.gnome.adw.Window()
        w.transientFor = parent
        w.modal = false
        w.hideOnClose = true
        w.title = title
        w.setDefaultSize(width, height)
        w.content = org.gnome.adw.ToolbarView().apply {
            addTopBar(org.gnome.adw.HeaderBar())
            content = child
        }
        w.onCloseRequest { onClose(); false }
        return w
    }
}
