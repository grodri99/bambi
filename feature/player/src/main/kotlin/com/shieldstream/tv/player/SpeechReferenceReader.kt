package com.shieldstream.tv.player

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteOrder

/**
 * Momentos en los que se habla, sacados del audio del propio vídeo: la referencia para sincronizar un subtítulo
 * externo, también cuando el archivo no trae subtítulos propios. Si no sale nada fiable se usa el otro método.
 */
internal interface SpeechReferenceReader {
    /** [audioLanguage]: idioma de la pista de audio que se está oyendo (un doblaje tiene otros tiempos). */
    suspend fun read(sourceUrl: String, positionMs: Long, audioLanguage: String? = null): EmbeddedReference?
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

    override suspend fun read(sourceUrl: String, positionMs: Long, audioLanguage: String?): EmbeddedReference? = withContext(Dispatchers.Main) {
        val startedAt = System.currentTimeMillis()
        val endMs = positionMs + WINDOW_MS
        val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        // WebRTC VAD (el detector de voz de ffsubsync): distingue la voz de la música y los efectos.
        val vad = runCatching {
            com.konovalov.vad.webrtc.VadWebRTC(
                sampleRate = com.konovalov.vad.webrtc.config.SampleRate.SAMPLE_RATE_16K,
                frameSize = com.konovalov.vad.webrtc.config.FrameSize.FRAME_SIZE_320,
                mode = VAD_MODE,
            )
        }.onFailure { Log.i(TAG, "SPEECH_NO_VAD ${it.message}") }.getOrNull() ?: return@withContext null
        val dump = if (debuggable) runCatching { java.io.File(context.cacheDir, "speech16k.pcm").outputStream().buffered() }.getOrNull() else null
        val sink = SpeechCaptureSink(VoiceActivityCollector({ vad.isSpeech(it) }, dump), endMs)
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
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSourceFactory, com.shieldstream.tv.media.mkv.LenientExtractorsFactory()))
            .setLoadControl(loadControl)
            .build()
        var failed: String? = null
        try {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
                .setPreferredAudioLanguage(audioLanguage)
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
            runCatching { dump?.close() }
            runCatching { vad.close() }
        }
        failed?.let {
            Log.i(TAG, "SPEECH_FAILURE $it")
            return@withContext null
        }
        val voice = sink.voice
        val intervals = SpeechDetector.segments(voice.startMs, VoiceActivityCollector.FRAME_MS, voice.flags())
        val window = SubInterval(voice.startMs.coerceAtLeast(positionMs), voice.endMs)
        Log.i(
            TAG,
            "SPEECH_SUCCESS format=${sink.formatLabel} lang=$audioLanguage window=${window.startMs}-${window.endMs} " +
                "segments=${intervals.size} speech=${voice.flags().count { it } * VoiceActivityCollector.FRAME_MS / 1000}s " +
                "elapsedMs=${System.currentTimeMillis() - startedAt}",
        )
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
        const val WINDOW_MS = 300_000L
        const val MIN_WINDOW_MS = 60_000L
        const val TIMEOUT_MS = 60_000L
        const val POLL_MS = 200L
        const val MIN_SEGMENTS = 20
        val VAD_MODE = com.konovalov.vad.webrtc.config.Mode.VERY_AGGRESSIVE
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
internal class SpeechCaptureSink(val voice: VoiceActivityCollector, private val endMs: Long) : androidx.media3.exoplayer.audio.AudioSink {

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
            if (!done) voice.add(samples, channels, sampleRate, mediaMs)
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
 * Voz sí/no cada 20 ms. Del audio se toma el canal central en 5.1 (donde van los diálogos) o la mezcla en estéreo,
 * se pasa a 16 kHz y se le pregunta al detector de voz ([classify]) por cada tramo.
 */
internal class VoiceActivityCollector(
    private val classify: (ShortArray) -> Boolean,
    private val dump: java.io.OutputStream? = null,
) {
    private val flags = ArrayList<Boolean>()
    private val frame = ShortArray(FRAME_SAMPLES)
    private var filled = 0
    private var phase = 0L
    private var sum = 0.0
    private var count = 0
    var startMs: Long = -1
        private set
    val endMs: Long get() = startMs + flags.size.toLong() * FRAME_MS

    fun add(samples: ShortArray, channels: Int, sampleRate: Int, timeMs: Long) {
        if (channels <= 0 || sampleRate <= 0) return
        if (startMs < 0) startMs = timeMs
        val center = if (channels >= 6) 2 else -1
        var i = 0
        while (i + channels <= samples.size) {
            val value = if (center >= 0) samples[i + center].toDouble() else (samples[i].toDouble() + samples[i + minOf(1, channels - 1)]) / 2
            // Remuestreo a 16 kHz promediando las muestras de cada hueco (suficiente para detectar voz).
            sum += value
            count++
            // Aritmética entera: exacto para 48 → 16 kHz (1 de cada 3) y para 44,1 kHz.
            phase += TARGET_RATE
            if (phase >= sampleRate) {
                phase -= sampleRate
                push((sum / count).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                sum = 0.0
                count = 0
            }
            i += channels
        }
    }

    private fun push(sample: Short) {
        frame[filled++] = sample
        if (filled == FRAME_SAMPLES) {
            flags += classify(frame)
            dump?.let { out ->
                val bytes = java.nio.ByteBuffer.allocate(FRAME_SAMPLES * 2).order(ByteOrder.LITTLE_ENDIAN)
                frame.forEach { bytes.putShort(it) }
                out.write(bytes.array())
            }
            filled = 0
        }
    }

    fun flags(): BooleanArray = flags.toBooleanArray()

    companion object {
        const val TARGET_RATE = 16_000
        const val FRAME_MS = 20
        const val FRAME_SAMPLES = TARGET_RATE * FRAME_MS / 1000
    }
}

/** Tramos de voz a partir de sí/no cada [frameMs]: se unen las pausas cortas y se quitan los ruidos sueltos. */
internal object SpeechDetector {
    private const val MAX_GAP_MS = 300L
    private const val MIN_SEGMENT_MS = 300L
    private const val MAX_SEGMENT_MS = 8_000L

    fun segments(startMs: Long, frameMs: Int, speech: BooleanArray): List<SubInterval> {
        val raw = ArrayList<SubInterval>()
        var runStart = -1
        for (i in speech.indices) {
            if (speech[i] && runStart < 0) runStart = i
            if ((!speech[i] || i == speech.lastIndex) && runStart >= 0) {
                val end = if (speech[i]) i + 1 else i
                raw += SubInterval(startMs + runStart.toLong() * frameMs, startMs + end.toLong() * frameMs)
                runStart = -1
            }
        }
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
