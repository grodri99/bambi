package com.shieldstream.tv.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Realza las voces («potenciar el canal central», como en Kodi): en 5.1/7.1 sube el canal central y baja un poco el
 * resto; en estéreo sube lo que es común a los dos canales (donde van los diálogos) frente a lo que no. Solo actúa con
 * audio en PCM (no con Dolby/DTS directos al amplificador). [gain] 1 = sin cambios.
 */
@OptIn(UnstableApi::class)
class VoiceBoostAudioProcessor(private val gain: Float) : BaseAudioProcessor() {

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Inactivo (sin tocar nada) si está apagado o el audio no es PCM de 16 bits.
        val usable = gain > 1.01f && inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount >= 2
        if (gain > 1.01f) {
            android.util.Log.i("VoiceBoost", "Audio ${inputAudioFormat.channelCount} canales, codificación ${inputAudioFormat.encoding}: " + if (usable) "realce x$gain" else "sin realce")
        }
        return if (usable) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = inputAudioFormat.channelCount
        val remaining = inputBuffer.remaining()
        val out = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val frame = ShortArray(channels)
        val others = 1f / sqrt(gain)
        while (input.remaining() >= channels * 2) {
            for (c in 0 until channels) frame[c] = input.short
            if (channels >= 3) {
                // Orden de Android: FL, FR, FC, LFE, BL, BR (, SL, SR). El central es el 2; el LFE (3) no se toca.
                for (c in 0 until channels) {
                    val factor = when (c) {
                        2 -> gain
                        3 -> 1f
                        else -> others
                    }
                    out.putShort(clip(frame[c] * factor))
                }
            } else {
                val l = frame[0].toFloat()
                val r = frame[1].toFloat()
                val mid = (l + r) / 2f * gain
                val side = (l - r) / 2f * others
                // Se compensa el volumen para no saturar al subir el centro.
                val norm = 2f / (gain + 1f)
                out.putShort(clip((mid + side) * norm))
                out.putShort(clip((mid - side) * norm))
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private fun clip(v: Float): Short = v.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()

    companion object {
        /** Niveles del ajuste: apagado, suave, fuerte. */
        fun gainFor(level: Int): Float = when (level) {
            1 -> 1.6f
            2 -> 2.4f
            else -> 1f
        }
    }
}
