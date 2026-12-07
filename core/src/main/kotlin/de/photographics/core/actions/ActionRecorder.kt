package de.photographics.core.actions

/**
 * Aufnahme wie Photoshops roter Punkt: sammelt die Befehle, die das Bild verändern. Schritte mit
 * gleichem Schlüssel (z. B. eine Einstellungsebene, die nachgeregelt wird) ersetzen den vorigen.
 */
class ActionRecorder {
    private val list = ArrayList<ActionStep>()
    private val keys = java.util.IdentityHashMap<Any, Int>()

    val steps: List<ActionStep> get() = list.toList()
    val size: Int get() = list.size

    @Synchronized fun add(step: ActionStep, key: Any? = null) {
        val i = key?.let { keys[it] }
        if (i != null) list[i] = step else {
            list += step
            if (key != null) keys[key] = list.size - 1
        }
    }
}
