package com.shieldstream.tv.home

import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchProgress

/** De qué títulos salen las filas «Porque viste…»: los últimos terminados (de una serie basta un capítulo). */
internal object BecauseYouWatched {
    const val MIN_ITEMS = 5
    private const val MAX_ROWS = 2

    fun seeds(progress: Map<String, WatchProgress>, filter: HomeFilter): List<Pair<MediaType, String>> =
        progress.entries
            .filter { it.value.isWatched }
            .sortedByDescending { it.value.updatedAt }
            .mapNotNull { parse(it.key) }
            .filter { (type, _) ->
                when (filter) {
                    HomeFilter.ALL -> true
                    HomeFilter.MOVIES -> type == MediaType.MOVIE
                    HomeFilter.TV -> type == MediaType.TV
                }
            }
            .distinct()
            .take(MAX_ROWS)

    /** "movie:123" / "tv:45:1:2" → "MOVIE:123" / "TV:45". */
    fun titleKey(progressKey: String): String? = parse(progressKey)?.let { (type, id) -> "$type:$id" }

    private fun parse(key: String): Pair<MediaType, String>? {
        val parts = key.split(':')
        val id = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return when (parts[0]) {
            "movie" -> MediaType.MOVIE to id
            "tv" -> MediaType.TV to id
            else -> null
        }
    }
}
