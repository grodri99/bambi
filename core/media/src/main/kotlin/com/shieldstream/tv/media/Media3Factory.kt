package com.shieldstream.tv.media

import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.PlaybackPolicy
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaFormat
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.shieldstream.tv.media.mkv.LenientExtractorsFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.shieldstream.tv.media.av1.Dav1dVideoRenderer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import android.media.MediaCodecInfo.CodecProfileLevel as AndroidProfileLevel

@OptIn(UnstableApi::class)
@Singleton
class Media3Factory @Inject constructor(
    @ApplicationContext val context: Context,
) {
    val dataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(context)

    /** Del reproductor que haya; se suelta al crear otro. */
    val loadHold = LoadHold()

    /**
     * [forcePcmAudio] desactiva el audio directo (Dolby/DTS por HDMI) para que ExoPlayer pueda
     * aplicar velocidad de reproducción. Se usa solo mientras la velocidad no es 1x.
     */
    fun createPlayer(policy: PlaybackPolicy, audioOutput: AudioOutputSwitch = AudioOutputSwitch()): ExoPlayer {
        val codecSelector = MediaCodecSelector { mimeType, secure, tunneling ->
            val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            if (mimeType == MimeTypes.VIDEO_DOLBY_VISION) {
                infos.sortedByDescending { it.name.contains("dovi", ignoreCase = true) || it.name.contains(".dv", ignoreCase = true) }
            } else {
                infos
            }
        }

        val renderersFactory = ShieldRenderersFactory(context, audioOutput)
            .setEnableDecoderFallback(true)
            // FFmpeg detrás de los decodificadores del sistema: solo entra con lo que la Shield no sabe pasar a PCM
            // (DTS, TrueHD...), que es justo lo que hace falta al cambiar la velocidad. Con «Decodificar audio por
            // software» va delante: TV box sin licencia Dolby anuncian AC3/E-AC3 pero lo dejan mudo (#14, #32).
            .setExtensionRendererMode(
                if (audioOutput.preferSoftwareDecoder) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                },
            )
            .setMediaCodecSelector(codecSelector)

        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguages(*if (Lang.isEnglish) arrayOf("en", "eng", "es", "spa") else arrayOf("es", "spa", "en", "eng"))
                    .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT),
            )
        }

        // MP4 con el audio muy separado del vídeo: margen extra de memoria en vez de pararse cada pocos segundos.
        val loadControl = OverflowLoadControl(
            minBufferMs = policy.minBufferSeconds * 1000,
            maxBufferMs = policy.maxBufferSeconds * 1000,
            bufferForPlaybackMs = policy.bufferForPlaybackMs,
            bufferForPlaybackAfterRebufferMs = policy.bufferForPlaybackAfterRebufferMs,
            targetBufferBytes = policy.targetBufferBytes,
            backBufferMs = policy.backBufferMs,
            hardCapBytes = OverflowLoadControl.hardCapFor(policy.targetBufferBytes),
            hold = loadHold.also { it.held = false },
        )

        return ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory, LenientExtractorsFactory()))
            .build()
            .also { if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) it.addAnalyticsListener(EventLogger()) }
    }
}

@OptIn(UnstableApi::class)
private class ShieldRenderersFactory(
    context: Context,
    private val audioOutput: AudioOutputSwitch,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = SwitchableAudioSink(
        DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(VoiceBoostAudioProcessor(audioOutput.voiceGain)))
            // Con el realce de voces el audio tiene que ir en PCM de 16 bits para poder procesarlo.
            .setEnableFloatOutput(enableFloatOutput && audioOutput.voiceGain <= 1f)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build(),
        audioOutput,
    )

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            DolbyVisionAwareVideoRenderer(
                context,
                mediaCodecSelector,
                allowedVideoJoiningTimeMs,
                enableDecoderFallback,
                eventHandler,
                eventListener,
            ),
        )
        out.add(Dav1dVideoRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener, 50))
        runCatching {
            val clazz = Class.forName("androidx.media3.decoder.av1.Libgav1VideoRenderer")
            val ctor = clazz.getConstructor(
                Long::class.javaPrimitiveType,
                Handler::class.java,
                VideoRendererEventListener::class.java,
                Int::class.javaPrimitiveType,
            )
            out.add(ctor.newInstance(allowedVideoJoiningTimeMs, eventHandler, eventListener, 50) as Renderer)
            Log.i("Media3Factory", "Decoder AV1 por software (libgav1) disponible")
        }.onFailure { Log.w("Media3Factory", "Sin decoder AV1 por software: ${it.message}") }
    }
}

@OptIn(UnstableApi::class)
private class DolbyVisionAwareVideoRenderer(
    context: Context,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: VideoRendererEventListener?,
) : MediaCodecVideoRenderer(
    context,
    mediaCodecSelector,
    allowedJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    MAX_DROPPED_FRAMES_TO_NOTIFY,
) {
    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        if (isDolbyVisionAv1(format)) return emptyList()
        if (isDolbyVisionProfile7(format)) {
            val hevc = MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_H265, requiresSecureDecoder, false)
            if (hevc.isNotEmpty()) return hevc
        }
        return super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
    }

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat {
        val mediaFormat = super.getMediaFormat(
            format,
            codecMimeType,
            codecMaxValues,
            codecOperatingRate,
            deviceNeedsNoPostProcessWorkaround,
            tunnelingAudioSessionId,
        )
        if (codecMimeType == MimeTypes.VIDEO_H265 && isDolbyVisionProfile7(format)) {
            mediaFormat.setInteger(MediaFormat.KEY_PROFILE, AndroidProfileLevel.HEVCProfileMain10HDR10)
        }
        return mediaFormat
    }

    private companion object {
        const val MAX_DROPPED_FRAMES_TO_NOTIFY = 50
    }
}

internal fun isDolbyVisionAv1(format: Format): Boolean =
    format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && format.codecs?.startsWith("dav1") == true

private fun isDolbyVisionProfile7(format: Format): Boolean {
    if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return false
    val codecs = format.codecs ?: return false
    return codecs.startsWith("dvhe.07") || codecs.startsWith("dvh1.07")
}

/** Audio comprimido que puede ir directo al amplificador; para cambiar la velocidad hay que decodificarlo a PCM. */
@OptIn(UnstableApi::class)
object EncodedAudio {
    private val MIMES = setOf(
        MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_AC4,
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X,
        MimeTypes.AUDIO_TRUEHD,
    )

    fun isPassthroughCapable(mimeType: String?): Boolean = mimeType != null && mimeType in MIMES
}

/**
 * Interruptor de la salida de audio de un reproductor. Con [pcmOnly] la salida dice no aceptar audio comprimido
 * (Dolby/DTS directo al amplificador), así que el audio se decodifica a PCM y la velocidad se puede cambiar.
 * Para que tenga efecto sin recrear el reproductor, quien lo cambia vuelve a activar la pista de audio.
 */
class AudioOutputSwitch(
    pcmOnly: Boolean = false,
    /** FFmpeg antes que el decodificador del sistema para el audio (y, con él, siempre PCM). */
    val preferSoftwareDecoder: Boolean = false,
    /** Realce de voces ([VoiceBoostAudioProcessor]); 1 = apagado. */
    val voiceGain: Float = 1f,
) {
    @Volatile
    var pcmOnly: Boolean = pcmOnly

    /** Retardo del audio respecto a la imagen; se puede cambiar en marcha. */
    @Volatile
    var delayMs: Int = 0
}

@OptIn(UnstableApi::class)
private class SwitchableAudioSink(
    sink: AudioSink,
    private val output: AudioOutputSwitch,
) : androidx.media3.exoplayer.audio.ForwardingAudioSink(sink) {

    /**
     * El vídeo sigue el reloj del audio: adelantar lo que dice el reloj hace que la imagen vaya por delante, o sea, que
     * el audio suene más tarde. Vale también con Dolby/DTS directo, donde no se pueden tocar las muestras.
     */
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        return if (position == AudioSink.CURRENT_POSITION_NOT_SET) position else position + output.delayMs * 1_000L
    }

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int =
        if (output.pcmOnly && format.sampleMimeType != MimeTypes.AUDIO_RAW) {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        } else {
            super.getFormatSupport(format)
        }
}
