package dev.logros.ui.input

enum class Trigger { L2, R2 }

enum class TriggerEdge { DOWN, UP }

/**
 * Convierte el eje analógico de un gatillo en flancos DOWN/UP con histéresis ([pressAt] para pulsar, [releaseAt] para
 * soltar). Un estado por (mando, gatillo). Si el mando manda la tecla real ([onKey]) se ignoran sus ejes para ese
 * gatillo, para no duplicar la acción.
 */
class TriggerKeys(private val pressAt: Float = 0.6f, private val releaseAt: Float = 0.3f) {
    private val pressed = mutableSetOf<Pair<Int, Trigger>>()
    private val realKey = mutableSetOf<Pair<Int, Trigger>>()

    /** Marca el gatillo como capaz de tecla real. Devuelve true si había una pulsación sintetizada por eje activa (duplicado). */
    fun onKey(device: Int, trigger: Trigger): Boolean {
        val k = device to trigger
        realKey += k
        return pressed.remove(k)
    }

    /** Olvida las pulsaciones por eje (p. ej. al perder el foco); las marcas de tecla real se conservan. */
    fun reset() {
        pressed.clear()
    }

    fun onAxis(device: Int, trigger: Trigger, value: Float): TriggerEdge? {
        val k = device to trigger
        if (k in realKey) return null
        return if (k in pressed) {
            if (value <= releaseAt) { pressed -= k; TriggerEdge.UP } else null
        } else {
            if (value >= pressAt) { pressed += k; TriggerEdge.DOWN } else null
        }
    }
}
