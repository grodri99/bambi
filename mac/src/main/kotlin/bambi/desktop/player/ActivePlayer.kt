package bambi.desktop.player

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

/** El reproductor abierto (si lo hay), para que la salida de la app pueda guardar el minuto y avisar a Trakt. */
object ActivePlayer {
    @Volatile var session: PlayerSession? = null
    @Volatile var client: OkHttpClient? = null

    /** Cierra la sesión (guarda y manda PAUSE). Se puede llamar varias veces. */
    fun closeNow() { session?.close() }

    /** Espera hasta [limitMs] a que no queden llamadas de red en vuelo (el envío a Trakt va por el mismo cliente). */
    fun awaitTrakt(limitMs: Long = 2_000) {
        val c = client ?: return
        runBlocking {
            kotlinx.coroutines.delay(100) // deja que el envío arranque
            awaitIdle(limitMs - 100) { c.dispatcher.runningCallsCount() + c.dispatcher.queuedCallsCount() > 0 }
        }
    }
}
