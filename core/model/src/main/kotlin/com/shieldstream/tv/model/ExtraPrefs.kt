package com.shieldstream.tv.model

/** Ajustes sueltos de la app (Ajustes → Reproducción y Apariencia), guardados juntos. */
data class ExtraPrefs(
    /** Segundos que se retrocede al reanudar algo a medias; 0 = seguir en el punto exacto. */
    val resumeRewindSeconds: Int = 5,
    /** Minutos sin tocar el mando hasta el salvapantallas de Bambi; 0 = desactivado. */
    val screensaverMinutes: Int = 4,
    /** Difumina la imagen de los capítulos sin ver. */
    val hideSpoilers: Boolean = false,
    /** Servicio debrid de reserva (nombre de `DebridService`); null = ninguno. */
    val backupDebrid: String? = null,
    /** Retardo del audio respecto a la imagen (positivo = el audio suena después). */
    val audioDelayMs: Int = 0,
    /** Tarjeta para puntuar en Trakt al terminar. */
    val askRating: Boolean = false,
    /** Al pausar, qué se está viendo y el reparto. */
    val pauseInfo: Boolean = true,
    /** Cómo se llama esta tele para las otras de casa; null = el nombre del aparato. */
    val tvName: String? = null,
) {
    fun normalized() = copy(
        resumeRewindSeconds = resumeRewindSeconds.coerceIn(0, 30),
        screensaverMinutes = screensaverMinutes.coerceIn(0, 60),
        audioDelayMs = audioDelayMs.coerceIn(-MAX_AUDIO_DELAY_MS, MAX_AUDIO_DELAY_MS),
        tvName = tvName?.trim()?.take(MAX_TV_NAME)?.ifBlank { null },
    )

    companion object {
        const val MAX_AUDIO_DELAY_MS = 1_000
        const val AUDIO_DELAY_STEP_MS = 25
        const val MAX_TV_NAME = 30
        val REWIND_OPTIONS = listOf(0, 3, 5, 10, 15)
        val SCREENSAVER_OPTIONS = listOf(0, 2, 4, 8, 15)
    }
}
