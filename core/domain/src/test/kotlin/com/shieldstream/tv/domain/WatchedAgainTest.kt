package com.shieldstream.tv.domain

import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.Season
import com.shieldstream.tv.model.PlaybackPolicy
import com.shieldstream.tv.model.Trailers
import com.shieldstream.tv.model.VideoInfo
import com.shieldstream.tv.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchedAgainTest {
    private fun watched(at: Long) = WatchProgress(positionMs = 100, durationMs = 100, updatedAt = at)

    @Test
    fun `watching something again keeps it watched and resumable`() {
        val again = WatchProgress(positionMs = 60_000, durationMs = 600_000, updatedAt = 1, finishedBefore = true)
        assertTrue(again.isWatched)
        assertTrue(again.isResumable)
        assertFalse(watched(1).isResumable)
        assertFalse(WatchProgress(60_000, 600_000, 1).isWatched)
    }

    @Test
    fun `a season marked at once continues after its last episode`() {
        val all = (1..12).associate { WatchProgress.episodeKey("7", 1, it) to watched(at = 500) }
            .entries.reversed().associate { it.key to it.value }
        val candidate = UpNext.candidates(all, HomeFilter.ALL).single()
        assertEquals(12, candidate.episode)
    }

    @Test
    fun `an episode being watched again is in Continue and not in Up next`() {
        val key = WatchProgress.episodeKey("7", 1, 3)
        val all = mapOf(key to WatchProgress(60_000, 600_000, updatedAt = 9, finishedBefore = true))
        assertTrue(UpNext.candidates(all, HomeFilter.ALL).isEmpty())
        assertEquals(3, ContinueWatching.entries(all, HomeFilter.ALL).single().episode)
    }

    @Test
    fun `seasons with running numbers are complete too`() {
        val season = Season(number = 2, name = "", episodeCount = 3)
        fun episodes(vararg n: Int) = n.map { Episode(2, it, "", "", null, null) }
        assertTrue(UpNext.hasCompleteEpisodeList(season, episodes(13, 14, 15)))
        assertFalse(UpNext.hasCompleteEpisodeList(season, episodes(13, 14, 16)))
    }

    @Test
    fun `small boxes get smaller buffers`() {
        val mib = 1024L * 1024
        val full = PlaybackPolicy.automatic(512 * mib, 3_000 * mib).targetBufferBytes
        val twoGb = PlaybackPolicy.automatic(512 * mib, 1_900 * mib).targetBufferBytes
        val oneGb = PlaybackPolicy.automatic(512 * mib, 950 * mib)
        assertTrue(twoGb < full)
        assertTrue(oneGb.targetBufferBytes < twoGb)
        assertFalse(oneGb.seekThumbnails)
    }

    @Test
    fun `only trailers in another language are foreign`() {
        fun video(key: String, language: String) = VideoInfo(key, "YouTube", "Trailer", true, language)
        val videos = listOf(video("a", "es"), video("b", "en"))
        assertEquals(setOf("b"), Trailers.foreign(videos, listOf("a", "b"), "es"))
    }
}
