package bambi.desktop.input

import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * AWT no marca las repeticiones de una tecla mantenida: se deducen vigilando qué teclas están pulsadas.
 * La ventana llama a [onKey] antes que cualquier pantalla.
 */
object KeyRepeat {
    private val down = HashSet<Int>()
    @Volatile private var lastRepeat: Any? = null

    fun onKey(native: Any?, pressed: Boolean) {
        val e = native as? AwtKeyEvent ?: return
        synchronized(down) {
            if (!pressed) { down.remove(e.keyCode); return }
            if (!down.add(e.keyCode)) lastRepeat = e
        }
    }

    fun repeatCountOf(native: Any?): Int = if (native != null && native === lastRepeat) 1 else 0

    fun reset() = synchronized(down) { down.clear(); lastRepeat = null }
}
