package com.shieldstream.tv.player

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.shieldstream.tv.media.mkv.LenientExtractorsFactory
import com.shieldstream.tv.media.thumbs.KeyframeReader
import com.shieldstream.tv.media.thumbs.ThumbnailDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/**
 * Mide las bandas negras grabadas dentro de la imagen (remux de Blu-ray: 1920×1080 con una película 2.39:1 dentro).
 * El reproductor no puede saberlo por el tamaño del vídeo, así que se miran unos fotogramas repartidos por la
 * película y se toma la banda más pequeña (una escena oscura no la agranda). Se leen como las miniaturas de la barra:
 * por CPU, sin abrir otro decodificador de vídeo mientras se ve la película.
 */
@OptIn(UnstableApi::class)
internal object LetterboxDetector {
    private const val TAG = "Letterbox"
    private const val WIDTH_PX = 480
    private const val HEIGHT_PX = 270
    private const val MIN_VALID_FRAMES = 2
    private const val ENOUGH_FRAMES = 4
    private val SAMPLE_FRACTIONS = listOf(0.15, 0.3, 0.45, 0.6, 0.75, 0.88)

    /**
     * Cuánto hay que ampliar la imagen en vertical para que la película llene la pantalla (1 = no tiene bandas).
     */
    suspend fun measureScale(dataSourceFactory: DataSource.Factory, uri: Uri, durationMs: Long): Float = runInterruptible(Dispatchers.IO) {
        val reader = KeyframeReader(uri, dataSourceFactory, LenientExtractorsFactory())
        var decoder: ThumbnailDecoder? = null
        try {
            val index = reader.open() ?: return@runInterruptible 1f
            decoder = ThumbnailDecoder.open(index.format, threads = 2, maxWidth = WIDTH_PX, maxHeight = HEIGHT_PX) ?: return@runInterruptible 1f
            measure { fraction -> reader.read(index.nearest((durationMs * fraction).toLong()))?.let(decoder::decode) }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "No se pudo leer el vídeo: ${e.message}")
            1f
        } finally {
            decoder?.release()
            reader.release()
        }
    }

    private fun measure(frameAt: (Double) -> Bitmap?): Float {
        var minTop = Int.MAX_VALUE
        var minBottom = Int.MAX_VALUE
        var height = 0
        var valid = 0
        for (fraction in SAMPLE_FRACTIONS) {
            if (Thread.interrupted()) throw InterruptedException()
            val bitmap = frameAt(fraction) ?: continue
            val bars = bars(bitmap) ?: continue
            height = bitmap.height
            minTop = minOf(minTop, bars.first)
            minBottom = minOf(minBottom, bars.second)
            if (++valid >= ENOUGH_FRAMES) break
        }
        if (valid < MIN_VALID_FRAMES || height == 0) {
            Log.i(TAG, "Sin fotogramas suficientes ($valid)")
            return 1f
        }
        val bar = minOf(minTop, minBottom)
        val scale = height.toFloat() / (height - 2 * bar)
        Log.i(TAG, "Bandas: arriba $minTop, abajo $minBottom de $height px → ampliar ×${"%.3f".format(scale)}")
        // Menos de un 3 % es ruido (o 1.85:1, que apenas tiene banda); más de ×1.6 no es una película normal.
        return if (scale < 1.03f || scale > 1.6f) 1f else scale
    }

    /** Filas negras arriba y abajo, o null si el fotograma es casi todo oscuro (no sirve para medir). */
    private fun bars(bitmap: Bitmap): Pair<Int, Int>? {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        fun isBlack(y: Int): Boolean {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            var bright = 0
            for (p in row) {
                val luma = (299 * ((p shr 16) and 0xFF) + 587 * ((p shr 8) and 0xFF) + 114 * (p and 0xFF)) / 1000
                if (luma > 40) bright++
            }
            return bright <= w / 100
        }
        var top = 0
        while (top < h / 2 && isBlack(top)) top++
        if (top >= h / 2) return null
        var bottom = 0
        while (bottom < h / 2 && isBlack(h - 1 - bottom)) bottom++
        // Unas bandas muy distintas arriba y abajo no son bandas (es la propia escena).
        if (kotlin.math.abs(top - bottom) > h / 25) return Pair(0, 0)
        return Pair(top, bottom)
    }
}
