package com.shieldstream.tv.media.thumbs

import android.graphics.Bitmap
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Saca una miniatura de un fotograma clave por CPU (`thumb_decoder.c`: FFmpeg y dav1d). No usa el decodificador de vídeo
 * del aparato: lo tiene la película, y en 4K otro más no cabe en la memoria. Cada uno, en su hilo.
 */
@OptIn(UnstableApi::class)
class ThumbnailDecoder private constructor(
    private var handle: Long,
    private val format: Format,
    private val maxWidth: Int,
    private val maxHeight: Int,
) {
    private val pixels = ByteBuffer.allocateDirect(maxWidth * maxHeight * 4)
    private val dims = IntArray(2)

    /** Null si no sale imagen (fotograma dañado o que no es una imagen completa). */
    fun decode(frame: Keyframe): Bitmap? {
        val result = nativeDecode(
            handle, frame.data, frame.size, transferOf(format), fullRangeOf(format), isDolbyVisionIpt(format),
            format.pixelWidthHeightRatio, maxWidth, maxHeight, pixels, dims,
        )
        if (result != 0 || dims[0] <= 0 || dims[1] <= 0) return null
        pixels.position(0).limit(dims[0] * dims[1] * 4)
        val bitmap = Bitmap.createBitmap(dims[0], dims[1], Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(pixels)
        pixels.clear()
        return bitmap
    }

    fun release() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    companion object {
        private const val WIDTH = 384
        private const val HEIGHT = 216

        /** Lo que hay que dejar libre detrás del fotograma (`THUMB_PADDING`). */
        internal const val PADDING = 64

        private val available: Boolean by lazy {
            runCatching { System.loadLibrary("bambithumbs") }
                .onFailure { Log.w("Miniaturas", "Sin decodificador para este procesador: ${it.message}") }
                .isSuccess
        }

        fun supports(format: Format): Boolean = codecOf(format) != null && available

        fun open(format: Format, threads: Int, maxWidth: Int = WIDTH, maxHeight: Int = HEIGHT): ThumbnailDecoder? {
            val codec = codecOf(format) ?: return null
            if (!available) return null
            // En AV1 los datos iniciales van en otro formato y se repiten dentro de cada fotograma clave.
            val extra = if (codec == AV1) null else format.initializationData.fold(ByteArray(0)) { all, part -> all + part }
            val handle = nativeOpen(codec, extra, threads)
            return if (handle == 0L) null else ThumbnailDecoder(handle, format, maxWidth, maxHeight)
        }

        private const val HEVC = 0
        private const val H264 = 1
        private const val AV1 = 2
        private const val VP9 = 3
        private const val VP8 = 4
        private const val MPEG4 = 5
        private const val MPEG2 = 6

        internal fun codecOf(format: Format): Int? = when (format.sampleMimeType) {
            MimeTypes.VIDEO_H265 -> HEVC
            MimeTypes.VIDEO_H264 -> H264
            MimeTypes.VIDEO_AV1 -> AV1
            MimeTypes.VIDEO_VP9 -> VP9
            MimeTypes.VIDEO_VP8 -> VP8
            MimeTypes.VIDEO_MP4V -> MPEG4
            MimeTypes.VIDEO_MPEG2 -> MPEG2
            MimeTypes.VIDEO_DOLBY_VISION -> when (format.codecs?.substringBefore('.')) {
                "dav1" -> AV1
                "dva1", "dvav" -> H264
                else -> HEVC
            }
            else -> null
        }

        /** Dolby Vision sin HDR10 debajo: sus colores van en otro sistema y sin convertirlos salen verdes y morados. */
        internal fun isDolbyVisionIpt(format: Format): Boolean =
            format.codecs?.let { it.startsWith("dvhe.05") || it.startsWith("dvh1.05") } == true

        /** 0 SDR, 1 PQ, 2 HLG; -1 si el contenedor no lo dice. */
        internal fun transferOf(format: Format): Int = when (format.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> 1
            C.COLOR_TRANSFER_HLG -> 2
            C.COLOR_TRANSFER_SDR, C.COLOR_TRANSFER_SRGB, C.COLOR_TRANSFER_GAMMA_2_2 -> 0
            else -> if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) 1 else -1
        }

        private fun fullRangeOf(format: Format): Int = when (format.colorInfo?.colorRange) {
            C.COLOR_RANGE_FULL -> 1
            C.COLOR_RANGE_LIMITED -> 0
            else -> -1
        }

        @JvmStatic
        private external fun nativeOpen(codec: Int, extra: ByteArray?, threads: Int): Long

        @JvmStatic
        private external fun nativeDecode(
            handle: Long, data: ByteBuffer, size: Int, transfer: Int, fullRange: Int, doviIpt: Boolean, pixelRatio: Float,
            maxWidth: Int, maxHeight: Int, out: ByteBuffer, dims: IntArray,
        ): Int

        @JvmStatic
        private external fun nativeClose(handle: Long)
    }
}
