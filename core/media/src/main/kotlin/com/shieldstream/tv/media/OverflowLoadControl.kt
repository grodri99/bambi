package com.shieldstream.tv.media

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * [DefaultLoadControl] con un margen extra de memoria para MP4 mal intercalados (algunos REMUX en MP4 guardan el audio
 * en bloques muy separados del vídeo): si se llega a [DefaultLoadControl]'s targetBufferBytes con menos de
 * [OVERFLOW_UNTIL_US] de audio y vídeo a la vez, se sigue cargando hasta [hardCapBytes] en vez de pararse a esperar.
 * Sin esto, el reproductor se queda sin audio con el búfer lleno de vídeo y se para cada pocos segundos.
 */
@OptIn(UnstableApi::class)
class OverflowLoadControl(
    private val delegate: DefaultLoadControl,
    private val hardCapBytes: Long,
) : LoadControl by delegate {
    private var warned = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (delegate.shouldContinueLoading(parameters)) return true
        val allocated = delegate.allocator.totalBytesAllocated.toLong()
        val starving = parameters.bufferedDurationUs < OVERFLOW_UNTIL_US
        if (starving && allocated < hardCapBytes) {
            if (!warned) {
                warned = true
                Log.i(TAG, "BUFFER_OVERFLOW buffered=${parameters.bufferedDurationUs / 1000}ms allocated=${allocated / MIB}MB cap=${hardCapBytes / MIB}MB")
            }
            return true
        }
        return false
    }

    companion object {
        private const val TAG = "Media3Factory"
        private const val MIB = 1024 * 1024
        private const val OVERFLOW_UNTIL_US = 15_000_000L

        /** Tope total: el doble del búfer normal, sin pasar de un 40 % de la memoria que puede usar la app. */
        fun hardCapFor(targetBufferBytes: Int): Long =
            minOf(targetBufferBytes * 2L, Runtime.getRuntime().maxMemory() * 4 / 10).coerceAtLeast(targetBufferBytes.toLong())
    }
}
