package com.shieldstream.tv.player

import java.util.TreeSet
import kotlin.math.abs

/**
 * Qué miniatura toca sacar ahora. Primero las que se están mirando; si no se está buscando, de menos a más detalle por
 * toda la película (así cualquier punto tiene pronto una cerca) y cada 10 segundos por delante de donde se va viendo.
 *
 * Los tiempos son los de los fotogramas clave del vídeo ([nearest]): dos huecos de la barra pueden dar en el mismo.
 */
internal class ThumbnailPlan(private val durationMs: Long, private val nearest: (Long) -> Long) {
    private val ready = TreeSet<Long>()
    private val skipped = HashSet<Long>()
    private val taken = HashSet<Long>()

    /** Los huecos que se ven en la barra, por orden de prisa. */
    var wanted: List<Long> = emptyList()

    /** Por dónde va la película. */
    var positionMs = 0L

    fun nextWanted(): Long? = wanted.firstNotNullOfOrNull { missing(it) }?.also { taken += it }

    fun nextInBackground(): Long? {
        val near = (0L..NEAR_SLOTS).firstNotNullOfOrNull { missing(positionMs + it * THUMB_SLOT_MS) }
        val next = near ?: SPACINGS_MS.firstNotNullOfOrNull { step ->
            // Desde donde se está viendo hacia fuera.
            val points = LongArray((durationMs / step).toInt() + 1) { it * step }
            points.sortedBy { abs(it - positionMs) }.firstNotNullOfOrNull { missing(it) }
        }
        return next?.also { taken += it }
    }

    fun done(timeMs: Long) {
        taken -= timeMs
        ready += timeMs
    }

    /** No ha salido: ahí ya no se insiste. */
    fun failed(timeMs: Long) {
        taken -= timeMs
        skipped += timeMs
    }

    /** Se ha dejado a medias: vuelve a la cola. */
    fun dropped(timeMs: Long) {
        taken -= timeMs
    }

    /** La lista más cercana a [timeMs] sin alejarse más de [toleranceMs]. */
    fun closestReady(timeMs: Long, toleranceMs: Long): Long? {
        val before = ready.floor(timeMs)
        val after = ready.ceiling(timeMs)
        val best = when {
            before == null -> after
            after == null -> before
            else -> if (after - timeMs < timeMs - before) after else before
        }
        return best?.takeIf { abs(it - timeMs) <= toleranceMs }
    }

    val readyCount: Int get() = ready.size

    private fun missing(timeMs: Long): Long? {
        if (timeMs < 0 || (durationMs > 0 && timeMs > durationMs)) return null
        return nearest(timeMs).takeIf { it !in ready && it !in skipped && it !in taken }
    }

    private companion object {
        /** Dos minutos por delante. */
        const val NEAR_SLOTS = 12L
        val SPACINGS_MS = longArrayOf(320_000L, 160_000L, 80_000L, 40_000L, 20_000L).toList()
    }
}
