package com.shieldstream.tv.player

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Momentos en los que se habla, sacados del audio del propio vídeo: la referencia para sincronizar un subtítulo
 * externo cuando el archivo no trae subtítulos propios (o antes de leerlos). Se decodifican unos minutos de audio
 * con los decodificadores de Android; si no hay uno para ese audio (DTS, TrueHD…) se devuelve null y se usa el otro
 * método.
 */
internal interface SpeechReferenceReader {
    suspend fun read(sourceUrl: String, positionMs: Long): EmbeddedReference?
}

internal class MediaCodecSpeechReader : SpeechReferenceReader {

    override suspend fun read(sourceUrl: String, positionMs: Long): EmbeddedReference? = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val result = withTimeoutOrNull(TIMEOUT_MS) {
            runInterruptible { runCatching { decode(sourceUrl, positionMs, startedAt) }.onFailure {
                Log.i(TAG, "SPEECH_FAILURE ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull() }
        }
        if (result == null) Log.i(TAG, "SPEECH_NONE elapsedMs=${System.currentTimeMillis() - startedAt}")
        result
    }

    private fun decode(sourceUrl: String, positionMs: Long, startedAt: Long): EmbeddedReference? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(sourceUrl, emptyMap())
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                mime.startsWith("audio/") && codecs.findDecoderForFormat(format) != null
            } ?: run {
                Log.i(TAG, "SPEECH_NO_DECODER tracks=${(0 until extractor.trackCount).joinToString { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }}")
                return null
            }
            val format = extractor.getTrackFormat(trackIndex)
            extractor.selectTrack(trackIndex)
            val startUs = positionMs * 1000
            val endUs = startUs + WINDOW_MS * 1000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = MediaCodec.createByCodecName(codecs.findDecoderForFormat(format))
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val energies = SpeechEnergies(FRAME_MS)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var channels = format.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: 2
            var sampleRate = format.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: 48_000
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        val time = extractor.sampleTime
                        if (size < 0 || time > endUs) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, time, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        channels = out.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: channels
                        sampleRate = out.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: sampleRate
                    }
                    outIndex >= 0 -> {
                        if (info.size > 0 && info.presentationTimeUs >= startUs) {
                            val pcm = decoder.getOutputBuffer(outIndex)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val samples = ShortArray(info.size / 2)
                            pcm.get(samples)
                            energies.add(samples, channels, sampleRate, info.presentationTimeUs / 1000)
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
                if (Thread.interrupted()) throw InterruptedException()
            }
            val intervals = SpeechDetector.detect(energies.startMs, FRAME_MS, energies.values())
            val window = SubInterval(energies.startMs.coerceAtLeast(positionMs), energies.endMs)
            Log.i(
                TAG,
                "SPEECH_SUCCESS mime=${format.getString(MediaFormat.KEY_MIME)} channels=$channels window=${window.startMs}-${window.endMs} " +
                    "segments=${intervals.size} elapsedMs=${System.currentTimeMillis() - startedAt}",
            )
            if (intervals.size < MIN_SEGMENTS) return null
            return EmbeddedReference(
                sourceUrl = sourceUrl,
                track = "audio:${format.getString(MediaFormat.KEY_MIME)}",
                sampledWindow = window,
                intervals = intervals,
                elapsedMs = System.currentTimeMillis() - startedAt,
                bytesRead = 0,
                seeks = 1,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null

    private companion object {
        const val TAG = "SubSync"
        /** Minutos de audio que se analizan desde la posición actual. */
        const val WINDOW_MS = 150_000L
        const val TIMEOUT_MS = 45_000L
        const val FRAME_MS = 20
        const val CODEC_TIMEOUT_US = 10_000L
        const val MIN_SEGMENTS = 20
    }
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
    private const val NOISE_PERCENTILE = 0.20
    private const val SPEECH_ABOVE_NOISE_DB = 9f
    private const val MAX_GAP_MS = 300L
    private const val MIN_SEGMENT_MS = 300L
    private const val MAX_SEGMENT_MS = 8_000L

    fun detect(startMs: Long, frameMs: Int, energiesDb: FloatArray): List<SubInterval> {
        if (energiesDb.size < 50) return emptyList()
        val sorted = energiesDb.sorted()
        val noise = sorted[(sorted.size * NOISE_PERCENTILE).toInt()]
        val median = sorted[sorted.size / 2]
        val threshold = maxOf(noise + SPEECH_ABOVE_NOISE_DB, median)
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
