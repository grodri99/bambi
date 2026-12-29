package com.shieldstream.tv.model

/** Ecualizador del reproductor (Ajustes). Solo con audio en PCM. */
enum class EqualizerPreset { OFF, VOICES, NIGHT, BASS, TREBLE }

object EqualizerCurves {
    /** Ganancia en dB para una banda centrada en [hz] según [preset]. */
    fun gainDb(preset: EqualizerPreset, hz: Int): Float = when (preset) {
        EqualizerPreset.OFF -> 0f
        // Voces claras: más presencia (1–4 kHz) y menos graves que tapan los diálogos.
        EqualizerPreset.VOICES -> when {
            hz < 150 -> -4f
            hz < 500 -> -1f
            hz < 1_000 -> 2f
            hz <= 4_500 -> 5f
            else -> 1f
        }
        // Noche: graves y explosiones mucho más bajos, voces un poco arriba.
        EqualizerPreset.NIGHT -> when {
            hz < 150 -> -8f
            hz < 400 -> -4f
            hz <= 4_000 -> 3f
            else -> -1f
        }
        EqualizerPreset.BASS -> when {
            hz < 150 -> 6f
            hz < 400 -> 3f
            else -> 0f
        }
        EqualizerPreset.TREBLE -> when {
            hz >= 6_000 -> 5f
            hz >= 3_000 -> 3f
            else -> 0f
        }
    }
}
