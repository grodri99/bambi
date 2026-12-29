package com.shieldstream.tv.media

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Deja de llenar la reserva mientras se mueve la barra: al saltar a otro punto casi toda se tira, y entretanto le quita la
 * conexión a las miniaturas.
 */
class LoadHold {
    @Volatile
    var held = false
}

/**
 * [DefaultLoadControl] con un margen extra de memoria para MP4 mal intercalados (algunos REMUX en MP4 guardan el audio
 * en bloques muy separados del vídeo): si se llena el búfer normal con menos de [OVERFLOW_UNTIL_US] de audio y vídeo a
 * la vez, se sigue cargando hasta [hardCapBytes] en vez de pararse a esperar. Es una subclase (no un envoltorio) para
 * que todo lo demás de [DefaultLoadControl] siga igual.
 */
@OptIn(UnstableApi::class)
class OverflowLoadControl(
    minBufferMs: Int,
    maxBufferMs: Int,
    bufferForPlaybackMs: Int,
    bufferForPlaybackAfterRebufferMs: Int,
    targetBufferBytes: Int,
    backBufferMs: Int,
    private val hardCapBytes: Long,
    private val hold: LoadHold = LoadHold(),
) : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset= */ true, C_DEFAULT_BUFFER_SEGMENT_SIZE),
    minBufferMs,
    maxBufferMs,
    bufferForPlaybackMs,
    bufferForPlaybackAfterRebufferMs,
    targetBufferBytes,
    /* prioritizeTimeOverSizeThresholds= */ false,
    backBufferMs,
    /* retainBackBufferFromKeyframe= */ false,
) {
    private var warned = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (hold.held && parameters.bufferedDurationUs >= HOLD_FROM_US) return false
        if (super.shouldContinueLoading(parameters)) return true
        val allocated = allocator.totalBytesAllocated.toLong()
        if (parameters.bufferedDurationUs < OVERFLOW_UNTIL_US && allocated < hardCapBytes) {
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
        private const val HOLD_FROM_US = 5_000_000L
        private const val C_DEFAULT_BUFFER_SEGMENT_SIZE = 64 * 1024

        /** Tope total: el doble del búfer normal, sin pasar de un 40 % de la memoria que puede usar la app. */
        fun hardCapFor(targetBufferBytes: Int): Long =
            minOf(targetBufferBytes * 2L, Runtime.getRuntime().maxMemory() * 4 / 10).coerceAtLeast(targetBufferBytes.toLong())
    }
}
