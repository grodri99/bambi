package bambi.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import bambi.desktop.engine.Thumbnailer
import java.util.TreeMap
import kotlin.math.abs

/** De qué momentos hay miniatura: uno cada 10 segundos. */
const val PREVIEW_SLOT_MS = 10_000L

/**
 * Las miniaturas de la barra. Se sacan solo las que se piden, de una en una y en su propio hilo; mientras llega la suya
 * se enseña la más cercana. Al rato de no pedir ninguna se cierra el vídeo de apoyo y con él su conexión; las imágenes
 * se quedan en memoria.
 */
class SeekPreviews(url: String, private val idleMs: Long = IDLE_MS, private val open: (String) -> Thumbnailer) : AutoCloseable {
    /** [exact]: es la de ese momento y no la más cercana mientras llega. */
    class Shown(val image: ImageBitmap, val exact: Boolean)

    private val lock = Object()

    // Con [lock]:
    private var url = url
    private var wanted: List<Long> = emptyList()
    private val ready = TreeMap<Long, ImageBitmap>()
    private val used = LinkedHashSet<Long>() // por orden de uso, para soltar las más antiguas
    private val failed = HashSet<Long>()
    private var failures = 0
    private var held = false
    private var closed = false
    private var thread: Thread? = null

    /** Sube con cada una que llega. */
    var version by mutableIntStateOf(0)
        private set

    /** Este vídeo no da miniaturas: se enseñan solo los minutos. */
    var broken by mutableStateOf(false)
        private set

    /** Los momentos que se están mirando, por orden de prisa. */
    fun want(times: List<Long>) = synchronized(lock) {
        wanted = times.map(::slot).distinct()
        if (thread == null && !closed && !broken && next() != null) {
            thread = Thread(::work, "thumbs").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
        lock.notifyAll()
    }

    /** El vídeo se ha quedado sin reserva: no se le quita conexión. */
    fun hold(hold: Boolean) = synchronized(lock) {
        if (held == hold) return
        held = hold
        lock.notifyAll()
    }

    /** El mismo vídeo con otro enlace (el del debrid caduca). */
    fun renew(newUrl: String) = synchronized(lock) {
        if (url == newUrl) return
        url = newUrl
        failures = 0
        failed.clear()
        broken = false
    }

    /** La de [timeMs] o, si aún no está, la más cercana que no se aleje más de [toleranceMs]. */
    fun image(timeMs: Long, toleranceMs: Long): Shown? = synchronized(lock) {
        val slot = slot(timeMs)
        val near = listOfNotNull(ready.floorKey(slot), ready.ceilingKey(slot)).minByOrNull { abs(it - slot) } ?: return null
        if (abs(near - slot) > toleranceMs) return null
        used.remove(near); used.add(near)
        Shown(ready.getValue(near), near == slot)
    }

    override fun close() = synchronized(lock) {
        closed = true
        ready.clear(); used.clear()
        lock.notifyAll()
    }

    private fun slot(timeMs: Long) = Math.round(timeMs.toDouble() / PREVIEW_SLOT_MS) * PREVIEW_SLOT_MS

    private fun next(): Long? = wanted.firstOrNull { it >= 0 && it !in ready && it !in failed }

    // ---------------------------------------------------------------- hilo de trabajo

    private fun work() {
        var source: Thumbnailer? = null
        var openedUrl: String? = null
        try {
            while (true) {
                val (time, from) = synchronized(lock) { await()?.let { it to url } } ?: return
                if (from != openedUrl) { source?.close(); source = null }
                val startedAt = System.nanoTime()
                val outcome = runCatching {
                    val current = source ?: open(from).also { source = it; openedUrl = from }
                    // Una a medias se deja solo si ya no se mira y además tarda: si no, al mover el ratón no saldría ninguna.
                    current.grab(time) { synchronized(lock) { closed || time !in wanted && System.nanoTime() - startedAt > GIVE_UP_NANOS } }
                }
                val image = outcome.getOrNull()
                synchronized(lock) {
                    if (closed) return
                    if (image != null) store(time, image)
                    else if (outcome.isFailure || time in wanted) {
                        if (outcome.isFailure) { source?.close(); source = null } else failed += time
                        if (url == from && ++failures >= MAX_FAILURES) { broken = true; thread = null; return }
                    }
                }
            }
        } finally {
            source?.close()
        }
    }

    /** Espera a que haya algo que sacar; null para terminar el hilo. */
    private fun await(): Long? {
        val end = System.nanoTime() + idleMs * 1_000_000
        while (!closed) {
            if (!held) next()?.let { return it }
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            lock.wait(left)
        }
        thread = null
        return null
    }

    private fun store(time: Long, image: ImageBitmap) {
        failures = 0
        ready[time] = image
        used.add(time)
        if (used.size > MAX_IMAGES) used.first().let { used.remove(it); ready.remove(it) }
        version++
    }

    private companion object {
        const val IDLE_MS = 20_000L
        const val GIVE_UP_NANOS = 1_000_000_000L
        const val MAX_FAILURES = 3
        /** Unos 330 kB cada una: 50 MB como mucho. */
        const val MAX_IMAGES = 150
    }
}
