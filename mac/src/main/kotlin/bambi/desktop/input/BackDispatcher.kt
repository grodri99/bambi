package bambi.desktop.input

/** Pila de manejadores de «atrás»: el último registrado y habilitado recibe el gesto. */
object BackDispatcher {
    class Entry(val enabled: () -> Boolean, val onBack: () -> Unit)

    private val entries = ArrayList<Entry>()

    @Synchronized fun register(e: Entry) { entries.add(e) }
    @Synchronized fun unregister(e: Entry) { entries.remove(e) }

    /** Devuelve si algún manejador lo atendió. */
    fun dispatch(): Boolean {
        val target = synchronized(this) { entries.lastOrNull { it.enabled() } } ?: return false
        target.onBack()
        return true
    }
}
