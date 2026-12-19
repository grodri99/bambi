package bambi.desktop.player

import com.shieldstream.tv.model.EqualizerCurves
import com.shieldstream.tv.model.EqualizerPreset
import java.util.Locale
import kotlin.math.sqrt

/**
 * Realce de voces y ecualizador de Ajustes, como filtros de audio de mpv (`af`). Mismas cuentas que la tele
 * (VoiceBoostAudioProcessor y EqualizerCurves). Cadena vacía = sin filtros.
 */
object AudioFilters {
    private val BANDS = listOf(60, 150, 400, 1_000, 2_500, 4_000, 8_000, 12_000)

    fun build(voiceBoost: Int, preset: EqualizerPreset): String {
        val parts = mutableListOf<String>()
        val g = when (voiceBoost) { 1 -> 1.6; 2 -> 2.4; else -> 1.0 }
        if (g > 1.01) {
            // Se baja a estéreo y se sube lo común a los dos canales (los diálogos), normalizado para no saturar.
            val o = 1 / sqrt(g)
            val norm = 2 / (g + 1)
            val a = fmt(norm * (g + o) / 2)
            val b = fmt(norm * (g - o) / 2)
            parts += "aformat=channel_layouts=stereo"
            parts += "pan=stereo|c0=$a*c0+$b*c1|c1=$b*c0+$a*c1"
        }
        if (preset != EqualizerPreset.OFF) {
            val gains = BANDS.associateWith { EqualizerCurves.gainDb(preset, it) }
            val headroom = gains.values.maxOrNull()?.coerceAtLeast(0f) ?: 0f
            if (headroom > 0f) parts += "volume=-${fmt1(headroom)}dB"
            gains.filterValues { it != 0f }.forEach { (hz, db) -> parts += "equalizer=f=$hz:t=o:w=1:g=${fmt1(db)}" }
        }
        return if (parts.isEmpty()) "" else "lavfi=[${parts.joinToString(",")}]"
    }

    private fun fmt(v: Double) = String.format(Locale.ROOT, "%.3f", v)
    private fun fmt1(v: Float) = String.format(Locale.ROOT, "%.1f", v)
}
