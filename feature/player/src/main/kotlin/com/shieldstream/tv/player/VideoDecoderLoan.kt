package com.shieldstream.tv.player

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/**
 * [PlayerView] que puede dejar puesto el último fotograma con el vídeo apagado: el original taparía la imagen de negro
 * y olvidaría sus proporciones.
 */
@OptIn(UnstableApi::class)
internal class BambiPlayerView(context: Context) : PlayerView(context) {
    var holdFrame = false
        set(value) {
            field = value
            setShutterBackgroundColor(if (value) Color.TRANSPARENT else Color.BLACK)
        }

    init {
        // Sin pista de vídeo enseñaría la portada incrustada en el archivo.
        artworkDisplayMode = ARTWORK_DISPLAY_MODE_OFF
    }

    override fun onContentAspectRatioChanged(contentFrame: AspectRatioFrameLayout?, aspectRatio: Float) {
        if (holdFrame && aspectRatio == 0f) return
        super.onContentAspectRatioChanged(contentFrame, aspectRatio)
    }
}

/**
 * Presta a las miniaturas el decodificador de la película, que está en pausa. En 4K cada uno ocupa unos 350 MB de
 * memoria de vídeo: con los dos abiertos, a una Shield de 3 GB no le quedaba sitio y el sistema cerraba la app.
 */
@OptIn(UnstableApi::class)
internal class VideoDecoderLoan(private val player: ExoPlayer, private val view: BambiPlayerView?) {
    private var taken = false

    /** Apaga el vídeo y espera a que su decodificador quede libre. */
    suspend fun take() {
        if (taken) return
        taken = true
        view?.holdFrame = true
        val released = withTimeoutOrNull(RELEASE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val listener = object : AnalyticsListener {
                    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                        player.removeAnalyticsListener(this)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                player.addAnalyticsListener(listener)
                cont.invokeOnCancellation { player.removeAnalyticsListener(listener) }
                setVideoDisabled(true)
            }
        }
        if (released == null) Log.w(TAG, "El decodificador de la película no se ha liberado en $RELEASE_TIMEOUT_MS ms")
    }

    /** Devuelve el decodificador a la película; el fotograma se queda hasta que sale el primero nuevo. */
    fun giveBack() {
        if (!taken) return
        taken = false
        player.addListener(
            object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    player.removeListener(this)
                    if (!taken) view?.holdFrame = false
                }
            },
        )
        setVideoDisabled(false)
    }

    private fun setVideoDisabled(disabled: Boolean) {
        // Al salir del reproductor puede estar ya liberado.
        runCatching {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
                .build()
        }.onFailure { Log.w(TAG, "No se pudo cambiar la pista de vídeo: ${it.message}") }
    }

    companion object {
        private const val TAG = "SeekThumbs"
        private const val RELEASE_TIMEOUT_MS = 1_500L

        /** Por encima de 1080p no se tienen dos decodificadores abiertos a la vez. */
        fun neededFor(format: Format?): Boolean = format != null && format.width.toLong() * format.height > FULL_HD_PIXELS

        private const val FULL_HD_PIXELS = 1920L * 1088
    }
}

/** Cuánta memoria hace falta para abrir otro decodificador, y si la hay. */
@OptIn(UnstableApi::class)
internal object DecoderMemory {
    /** Medido en la Shield: abrir uno de 4K y 10 bits se lleva unos 355 MB, unos catorce fotogramas. */
    private const val FRAMES = 14

    fun bytesFor(format: Format?): Long {
        if (format == null || format.width <= 0 || format.height <= 0) return 0L
        val tenBit = (format.colorInfo?.lumaBitdepth ?: 8) > 8 || isHdr(format) || isMain10(format.codecs)
        return format.width.toLong() * format.height * 3 / 2 * (if (tenBit) 2 else 1) * FRAMES
    }

    /** `MemAvailable` de /proc/meminfo, que viene en kB. */
    fun availableBytes(meminfo: String): Long? =
        Regex("""MemAvailable:\s+(\d+) kB""").find(meminfo)?.groupValues?.get(1)?.toLongOrNull()?.times(1024)

    private fun isMain10(codecs: String?): Boolean =
        codecs != null && (codecs.startsWith("hvc1.2") || codecs.startsWith("hev1.2") || codecs.startsWith("dv"))

    private fun isHdr(format: Format): Boolean =
        format.colorInfo?.colorTransfer.let { it == C.COLOR_TRANSFER_ST2084 || it == C.COLOR_TRANSFER_HLG }

    /** El sistema empieza a cerrar apps por debajo de [thresholdBytes]. */
    fun fits(neededBytes: Long, availableBytes: Long, thresholdBytes: Long): Boolean =
        availableBytes - thresholdBytes >= neededBytes

    fun fits(context: Context, format: Format?): Boolean {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val needed = bytesFor(format)
        // Android no cuenta como libre la memoria de vídeo recién soltada: el núcleo, sí.
        val available = runCatching { availableBytes(File("/proc/meminfo").readText()) }.getOrNull() ?: info.availMem
        return fits(needed, available, info.threshold).also {
            Log.i("SeekThumbs", "Memoria libre ${available shr 20} MB (mínimo ${info.threshold shr 20}), hacen falta ${needed shr 20}: ${if (it) "cabe" else "no cabe"}")
        }
    }
}
