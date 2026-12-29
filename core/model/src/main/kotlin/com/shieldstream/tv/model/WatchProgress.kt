package com.shieldstream.tv.model

data class WatchProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val sourceId: String? = null,
    /** Ya se terminó antes: volver a verlo guarda por dónde va, pero no le quita el visto. */
    val finishedBefore: Boolean = false,
) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val isWatched: Boolean
        get() = finishedBefore || reachedEnd

    private val reachedEnd: Boolean
        get() = durationMs > 0 && fraction >= WATCHED_FRACTION

    /** A medias, también si es la segunda vez que se ve. */
    val isResumable: Boolean
        get() = !reachedEnd && positionMs >= MIN_RESUME_MS

    val remainingMs: Long
        get() = (durationMs - positionMs).coerceAtLeast(0L)

    companion object {
        const val WATCHED_FRACTION = 0.93f
        const val MIN_RESUME_MS = 30_000L

        fun movieKey(movieId: String) = "movie:$movieId"

        fun episodeKey(showId: String, season: Int, episode: Int) = "tv:$showId:$season:$episode"

        fun showPrefix(showId: String) = "tv:$showId:"
    }
}
