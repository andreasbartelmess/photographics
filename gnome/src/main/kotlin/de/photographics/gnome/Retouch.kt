package de.photographics.gnome

import de.photographics.core.editor.RETOUCH_HELPERS
import de.photographics.core.tr
import org.gnome.adw.ButtonRow
import org.gnome.adw.ComboRow
import org.gnome.adw.PreferencesGroup
import org.gnome.adw.SpinRow
import org.gnome.gtk.Box
import org.gnome.gtk.Orientation
import org.gnome.gtk.StringList
import org.gnome.gtk.Widget
import kotlin.math.roundToInt

/**
 * Retusche-Ebenen wie auf Android: Frequenztrennung, Abwedeln/Nachbelichten und Hilfsebenen
 * (Schwarzweiß + Kontrastkurve). Legt Ebenen an, ein Verlaufsschritt je Aktion.
 */
object Retouch {
    /** Gruppenbeschreibungen sind Pango-Markup. */
    private fun markup(t: String) = org.gnome.glib.GLib.markupEscapeText(t, -1)

    fun show(parent: Widget, c: Controller) {
        val st = c.state ?: return
        val d = org.gnome.adw.Dialog()
        d.title = tr("Retusche-Ebenen")
        d.contentWidth = 460
        val tv = org.gnome.adw.ToolbarView()
        tv.addTopBar(org.gnome.adw.HeaderBar())
        val body = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 6; marginBottom = 18 }

        // ---- Frequenztrennung
        val radius = SpinRow.withRange(1.0, 60.0, 1.0).apply {
            useMarkup = false   // „Farbe & Ton“: Adwaita-Zeilen lesen sonst Pango-Markup
            title = tr("Radius (px)")
            subtitle = tr("Größer, wenn Hautstruktur noch in „Farbe & Ton“ zu sehen ist.")
            value = (maxOf(st.width, st.height) / 600.0).roundToInt().coerceIn(2, 30).toDouble()
        }
        val source = ComboRow().apply {
            title = tr("Quelle")
            model = StringList(arrayOf(tr("Sichtbares Bild"), tr("Aktive Ebene")))
            selected = 0
        }
        body.append(PreferencesGroup().apply {
            title = tr("Frequenztrennung")
            description = markup(tr("Trennt die Struktur (hohe Frequenzen) von Farbe und Ton (tiefe Frequenzen). Poren und Fältchen auf „Struktur“ mit Kopierstempel oder Reparatur-Pinsel bearbeiten, Flecken und Übergänge auf „Farbe & Ton“ glätten."))
            add(source); add(radius)
            add(ButtonRow().apply {
                title = tr("Anlegen")
                onActivated {
                    val r = radius.value.toFloat(); val visible = source.selected == 0
                    d.close()
                    c.edit(tr("Frequenztrennung"), busy = true) { e ->
                        if (e.addFrequencySeparation(r, visible) == null) {
                            c.toastLater(tr("Dafür muss eine Pixelebene aktiv sein – oder „Sichtbares Bild“ wählen."))
                            de.photographics.core.image.IntRect.EMPTY
                        } else { c.toastLater(tr("Frequenztrennung angelegt: Struktur und Farbe & Ton sind getrennte Ebenen.")); null }
                    }
                }
            })
        })

        // ---- Abwedeln und Nachbelichten
        body.append(PreferencesGroup().apply {
            title = tr("Abwedeln und Nachbelichten")
            description = markup(tr("Leere Ebene im Modus Weiches Licht. Mit Weiß aufhellen, mit Schwarz abdunkeln, bei 5–10 % Deckkraft; der Radiergummi nimmt zurück."))
            add(ButtonRow().apply {
                title = tr("Anlegen")
                onActivated {
                    d.close()
                    c.edit(tr("Abwedeln und Nachbelichten")) { e -> e.addDodgeBurnLayer(); null }
                    // Pinsel mit Weiß und geringer Deckkraft vorbereiten (wie auf Android)
                    c.setOptions { it.copy(tool = Tool.BRUSH, color = 0xFFFFFFFF.toInt(), bgColor = 0xFF000000.toInt(), brush = it.brush.copy(opacity = 0.08f)) }
                    c.toastError(tr("Weiß hellt auf, Schwarz dunkelt ab (X tauscht die Farben). Deckkraft 8 %."))
                }
            })
        })

        // ---- Hilfsebenen
        val helper = st.layers.firstOrNull { it.depth == 0 && it.kind == LayerRow.Kind.GROUP && it.name == RETOUCH_HELPERS }
        body.append(PreferencesGroup().apply {
            title = tr("Hilfsebenen")
            description = markup(tr("Schwarzweiß und eine starke Kontrastkurve ganz oben machen Flecken und unruhige Helligkeit sichtbar. Vor dem Export ausblenden."))
            add(ButtonRow().apply {
                title = when { helper == null -> tr("Anlegen"); helper.visible -> tr("Ausblenden"); else -> tr("Einblenden") }
                onActivated {
                    d.close()
                    c.edit(tr("Hilfsebenen")) { e ->
                        val g = e.retouchHelpers()
                        if (g == null) e.addRetouchHelpers()
                        else e.setProps(g, if (g.visible) tr("Ebene ausblenden") else tr("Ebene einblenden")) { visible = !visible }
                        null
                    }
                }
            })
        })
        tv.content = body
        d.child = tv
        d.present(parent)
    }
}
