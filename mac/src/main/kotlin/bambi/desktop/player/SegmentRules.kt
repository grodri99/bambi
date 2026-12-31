package bambi.desktop.player

import com.shieldstream.tv.domain.SkipSegments

/** Reglas puras de saltos, siguiente episodio, vídeo de error e idioma (copiadas de PlayerViewModel y SourceFailoverController). */
object SegmentRules {
    const val NEXT_UP_COUNTDOWN_MS = 10_000L
    const val NEXT_UP_FALLBACK_MIN_MS = 20_000L
    const val AFTER_CREDITS_SLACK_MS = 30_000L
    const val MIN_EPISODE_MS = 5 * 60_000L
    const val SLATE_MAX_MS = 4 * 60_000L
    const val SLATE_MIN_BYTES = 150_000_000L

    /** Desde cuándo se enseña la tarjeta y cuándo se pasa solo (== duración: solo al terminar). */
    data class NextUpPlan(val cardFromMs: Long, val autoAtMs: Long)

    fun canShowNextUp(durationMs: Long) = durationMs > MIN_EPISODE_MS

    fun nextUpPlan(s: SkipSegments, duration: Long): NextUpPlan {
        val outro = s.outro?.takeIf { it.startMs < duration }
        val post = s.postCredits?.takeIf { it.startMs < duration }
        val outroEnd = outro?.endMs?.coerceAtMost(duration)
        return when {
            post != null -> NextUpPlan(maxOf(post.endMs.coerceAtMost(duration), outro?.startMs ?: 0L), duration)
            outro != null && duration - outroEnd!! <= AFTER_CREDITS_SLACK_MS ->
                NextUpPlan(outro.startMs, minOf(outro.startMs + NEXT_UP_COUNTDOWN_MS, duration))
            outro != null -> NextUpPlan(outro.startMs, duration)
            else -> NextUpPlan(duration - maxOf(duration / 100, NEXT_UP_FALLBACK_MIN_MS), duration)
        }
    }

    /** 400 Mb/s: ningún vídeo pesa tanto. */
    private const val IMPOSSIBLE_BYTES_PER_MS = 50_000L

    /** Es imposible que un vídeo de esa duración pese lo que dice la fuente (un corto de verdad se puede ver). */
    fun isImpossibleSize(durationMs: Long, claimedBytes: Long) = durationMs > 0 && claimedBytes / durationMs >= IMPOSSIBLE_BYTES_PER_MS

    /** Vídeo de error de un addon: dura poco pero la fuente dice pesar mucho. */
    fun isErrorSlate(durationMs: Long, claimedBytes: Long) = durationMs < SLATE_MAX_MS && claimedBytes >= SLATE_MIN_BYTES

    /** "Español": es, es-* y spa. Lo desconocido (und, mul, vacío) no cuenta como español. */
    fun isSpanish(lang: String?): Boolean {
        val l = lang?.lowercase() ?: return false
        return l == "es" || l.startsWith("es-") || l == "spa"
    }

    fun isUnknown(lang: String?): Boolean = lang == null || lang.lowercase().let { it == "und" || it == "mul" || it.isBlank() }
}
