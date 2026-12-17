package com.shieldstream.tv.player

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Momentos en los que se habla, sacados del audio del propio vídeo: la referencia para sincronizar un subtítulo
 * externo, también cuando el archivo no trae subtítulos propios. Si no sale nada fiable se usa el otro método.
 */
internal interface SpeechReferenceReader {
    suspend fun read(sourceUrl: String, positionMs: Long): EmbeddedReference?
}

/**
 * Decodifica unos minutos de audio con un reproductor aparte, sin imagen ni sonido y lo más rápido posible, con los
 * mismos decodificadores que la reproducción (FFmpeg incluido: DTS, TrueHD…). Su salida de audio no suena: solo mide
 * la energía de la voz con el tiempo de cada trozo.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlayerSpeechReader(
    private val context: android.content.Context,
    private val dataSourceFactory: androidx.media3.datasource.DataSource.Factory,
) : SpeechReferenceReader {

    override suspend fun read(sourceUrl: String, positionMs: Long): EmbeddedReference? = withContext(Dispatchers.Main) {
        val startedAt = System.currentTimeMillis()
        val endMs = positionMs + WINDOW_MS
        val sink = SpeechCaptureSink(FRAME_MS, endMs)
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink = sink
        }.setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        // Con el vídeo desactivado el reproductor solo reserva el búfer del audio (~13 MB), que en un 4K son un par de
        // segundos de archivo: avanzaba a trompicones. Aquí se le deja un búfer grande para que lea de seguido.
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setTargetBufferBytes(BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, 500, 500)
            .build()
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()
        var failed: String? = null
        try {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
                .build()
            player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    failed = error.errorCodeName
                }
            })
            player.setMediaItem(androidx.media3.common.MediaItem.fromUri(sourceUrl), positionMs)
            player.volume = 0f
            player.prepare()
            player.play()
            val finished = withTimeoutOrNull(TIMEOUT_MS) {
                while (!sink.done && failed == null && player.playbackState != androidx.media3.common.Player.STATE_ENDED) {
                    kotlinx.coroutines.delay(POLL_MS)
                }
                true
            } ?: false
            if (!finished) Log.i(TAG, "SPEECH_TIMEOUT reachedMs=${sink.lastMediaMs} from=$positionMs")
        } finally {
            player.release()
        }
        failed?.let {
            Log.i(TAG, "SPEECH_FAILURE $it")
            return@withContext null
        }
        val energies = sink.energies
        val intervals = withContext(Dispatchers.Default) { SpeechDetector.detect(energies.startMs, FRAME_MS, energies.values()) }
        val window = SubInterval(energies.startMs.coerceAtLeast(positionMs), energies.endMs)
        Log.i(
            TAG,
            "SPEECH_SUCCESS format=${sink.formatLabel} window=${window.startMs}-${window.endMs} " +
                "segments=${intervals.size} elapsedMs=${System.currentTimeMillis() - startedAt}",
        )
        val db = energies.values()
        // Diagnóstico (solo la versión de pruebas): la energía del trozo, para afinar el detector fuera de la tele.
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) runCatching {
            java.io.File(context.cacheDir, "speech_energies.txt").writeText(
                "${energies.startMs} ${FRAME_MS}\n" + db.joinToString(" ") { "%.1f".format(java.util.Locale.US, it) },
            )
        }
        if (db.isNotEmpty()) {
            val sorted = db.sorted()
            Log.d(TAG, "SPEECH_LEVELS p10=${sorted[sorted.size / 10]} p15=${sorted[sorted.size * 15 / 100]} p50=${sorted[sorted.size / 2]} p90=${sorted[sorted.size * 9 / 10]}")
        }
        if (intervals.size < MIN_SEGMENTS || window.endMs - window.startMs < MIN_WINDOW_MS) return@withContext null
        EmbeddedReference(
            sourceUrl = sourceUrl,
            track = "audio:${sink.formatLabel}",
            sampledWindow = window,
            intervals = intervals,
            elapsedMs = System.currentTimeMillis() - startedAt,
            bytesRead = 0,
            seeks = 1,
        )
    }

    private companion object {
        const val TAG = "SubSync"
        /** Audio que se analiza desde la posición actual. */
        const val WINDOW_MS = 150_000L
        const val MIN_WINDOW_MS = 60_000L
        const val TIMEOUT_MS = 60_000L
        const val POLL_MS = 200L
        const val FRAME_MS = 20
        const val MIN_SEGMENTS = 20
        const val BUFFER_BYTES = 160 * 1024 * 1024
        const val MIN_BUFFER_MS = 30_000
        const val MAX_BUFFER_MS = 180_000
    }
}

/**
 * Salida de audio que no suena: recibe el audio ya decodificado (PCM de 16 bits), apunta la energía de la voz con el
 * tiempo de cada trozo y lo da por reproducido al momento, así el reproductor decodifica tan rápido como puede.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SpeechCaptureSink(frameMs: Int, private val endMs: Long) : androidx.media3.exoplayer.audio.AudioSink {
    val energies = SpeechEnergies(frameMs)

    @Volatile var done = false
        private set

    @Volatile var lastMediaMs = -1L
        private set
    var formatLabel = ""
        private set

    private var channels = 2
    private var sampleRate = 48_000
    private var streamOffsetUs = 0L
    private var positionUs = androidx.media3.exoplayer.audio.AudioSink.CURRENT_POSITION_NOT_SET
    private var ended = false
    private var params = androidx.media3.common.PlaybackParameters.DEFAULT
    private var attributes: androidx.media3.common.AudioAttributes? = null

    override fun setListener(listener: androidx.media3.exoplayer.audio.AudioSink.Listener) = Unit

    override fun supportsFormat(format: androidx.media3.common.Format): Boolean =
        getFormatSupport(format) != androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_UNSUPPORTED

    // Solo PCM de 16 bits: así el decodificador (del sistema o FFmpeg) entrega siempre audio ya decodificado.
    override fun getFormatSupport(format: androidx.media3.common.Format): Int =
        if (format.sampleMimeType == androidx.media3.common.MimeTypes.AUDIO_RAW &&
            format.pcmEncoding == androidx.media3.common.C.ENCODING_PCM_16BIT
        ) {
            androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_UNSUPPORTED
        }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = positionUs

    override fun configure(inputFormat: androidx.media3.common.Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        channels = inputFormat.channelCount.takeIf { it > 0 } ?: 2
        sampleRate = inputFormat.sampleRate.takeIf { it > 0 } ?: 48_000
        formatLabel = "${channels}ch/${sampleRate}Hz"
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        streamOffsetUs = outputStreamOffsetUs
    }

    override fun handleBuffer(buffer: java.nio.ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val bytes = buffer.remaining()
        if (bytes > 0) {
            val mediaMs = (presentationTimeUs - streamOffsetUs) / 1000
            val samples = ShortArray(bytes / 2)
            buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
            if (!done) energies.add(samples, channels, sampleRate, mediaMs)
            val frames = samples.size / channels.coerceAtLeast(1)
            positionUs = presentationTimeUs + frames * 1_000_000L / sampleRate
            lastMediaMs = mediaMs
            if (mediaMs >= endMs) done = true
        }
        buffer.position(buffer.limit())
        return true
    }

    override fun play() = Unit
    override fun handleDiscontinuity() = Unit
    override fun playToEndOfStream() {
        ended = true
    }
    override fun isEnded(): Boolean = ended
    override fun hasPendingData(): Boolean = false
    override fun setPlaybackParameters(playbackParameters: androidx.media3.common.PlaybackParameters) {
        params = playbackParameters
    }
    override fun getPlaybackParameters(): androidx.media3.common.PlaybackParameters = params
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = Unit
    override fun getSkipSilenceEnabled(): Boolean = false
    override fun setAudioAttributes(audioAttributes: androidx.media3.common.AudioAttributes) {
        attributes = audioAttributes
    }
    override fun getAudioAttributes(): androidx.media3.common.AudioAttributes? = attributes
    override fun setAudioSessionId(audioSessionId: Int) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: androidx.media3.common.AuxEffectInfo) = Unit
    override fun getAudioTrackBufferSizeUs(): Long = 0L
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit
    override fun setVolume(volume: Float) = Unit
    override fun pause() = Unit
    override fun flush() {
        positionUs = androidx.media3.exoplayer.audio.AudioSink.CURRENT_POSITION_NOT_SET
        ended = false
    }
    override fun reset() = flush()
}

/**
 * Energía (dB) del habla en tramos de [frameMs]. En 5.1 se mira solo el canal central, donde van los diálogos; en
 * estéreo, la mezcla de los dos.
 */
internal class SpeechEnergies(private val frameMs: Int) {
    private val energies = ArrayList<Float>()
    var startMs: Long = -1
        private set
    val endMs: Long get() = startMs + energies.size.toLong() * frameMs
    private var sum = 0.0
    private var count = 0
    private var samplesPerFrame = 0

    fun add(samples: ShortArray, channels: Int, sampleRate: Int, timeMs: Long) {
        if (channels <= 0) return
        if (startMs < 0) startMs = timeMs
        samplesPerFrame = sampleRate * frameMs / 1000
        val center = if (channels >= 6) 2 else -1
        var i = 0
        while (i + channels <= samples.size) {
            val value = if (center >= 0) {
                samples[i + center].toDouble()
            } else {
                (samples[i].toDouble() + samples[i + minOf(1, channels - 1)]) / 2
            }
            sum += value * value
            count++
            if (count >= samplesPerFrame) {
                val rms = sqrt(sum / count)
                energies += (20 * log10(rms.coerceAtLeast(1.0))).toFloat()
                sum = 0.0
                count = 0
            }
            i += channels
        }
    }

    fun values(): FloatArray = energies.toFloatArray()
}

/** Detector de voz sencillo por energía, con umbral según el ruido de fondo del propio trozo. */
internal object SpeechDetector {
    private const val NOISE_PERCENTILE = 0.15
    private const val LOUD_PERCENTILE = 0.90
    /** Umbral a este punto entre el ruido de fondo y la voz alta (afinado con Better Call Saul 1x01 en la Shield). */
    private const val THRESHOLD_FRACTION = 0.55f
    private const val MAX_GAP_MS = 200L
    private const val MIN_SEGMENT_MS = 300L
    private const val MAX_SEGMENT_MS = 6_000L

    fun detect(startMs: Long, frameMs: Int, energiesDb: FloatArray): List<SubInterval> {
        if (energiesDb.size < 50) return emptyList()
        val sorted = energiesDb.sorted()
        val noise = sorted[(sorted.size * NOISE_PERCENTILE).toInt()]
        // Justo por encima del ruido el diálogo y el ambiente se unen en bloques de 8 s; a medio camino entre el
        // ruido y la voz alta salen las frases sueltas.
        val loud = sorted[(sorted.size * LOUD_PERCENTILE).toInt().coerceAtMost(sorted.lastIndex)]
        val threshold = noise + (loud - noise) * THRESHOLD_FRACTION
        val raw = ArrayList<SubInterval>()
        var runStart = -1
        for (i in energiesDb.indices) {
            val speech = energiesDb[i] >= threshold
            if (speech && runStart < 0) runStart = i
            if ((!speech || i == energiesDb.lastIndex) && runStart >= 0) {
                val end = if (speech) i + 1 else i
                raw += SubInterval(startMs + runStart.toLong() * frameMs, startMs + end.toLong() * frameMs)
                runStart = -1
            }
        }
        // Se unen los cortes cortos (respiraciones, consonantes) y se descartan los ruidos sueltos.
        val merged = ArrayList<SubInterval>()
        for (interval in raw) {
            val last = merged.lastOrNull()
            if (last != null && interval.startMs - last.endMs <= MAX_GAP_MS && interval.endMs - last.startMs <= MAX_SEGMENT_MS) {
                merged[merged.lastIndex] = SubInterval(last.startMs, interval.endMs)
            } else {
                merged += interval
            }
        }
        return merged.filter { it.endMs - it.startMs >= MIN_SEGMENT_MS }
    }
}
