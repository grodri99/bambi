package com.shieldstream.tv.details

import com.shieldstream.tv.domain.DownloadEnqueueResult
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.WatchProgress
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class DownloadPlannerTest {
    private fun source(cached: Boolean) = StreamSource(
        id = "x", title = "Peli.1080p.mkv", infoHash = "h", fileIdx = null, magnet = "", quality = Quality.FHD_1080, hdrType = HdrType.SDR,
        sizeBytes = 42, seeders = null, isCached = cached, provider = "p",
    )

    @Test fun `descarga justo la fuente elegida`() {
        val requests = LinkedBlockingQueue<Download>()
        val downloads = mockk<DownloadsRepository> {
            every { enqueue(any(), 42) } answers { requests.put(firstArg()); DownloadEnqueueResult.Started }
        }
        val planner = DownloadPlanner(mockk(), mockk(), mockk(), mockk(), mockk(), downloads, mockk(relaxed = true))
        val item = CatalogItem("1", null, MediaType.MOVIE, "Peli", "", null, null, null, null)

        planner.planPicked(item, null, null, source(cached = true))

        val request = requests.poll(5, TimeUnit.SECONDS)
        assertEquals(source(cached = true), request?.source)
        assertEquals(WatchProgress.movieKey("1"), request?.id)
    }

    @Test fun `solo se ofrecen las que ya estan listas`() {
        assertTrue(source(cached = true).isDownloadable)
        assertTrue(source(cached = false).copy(directUrl = "https://x").isDownloadable)
        assertFalse(source(cached = false).isDownloadable)
    }

    @Test fun `un pack cuenta lo que ocupa el capitulo y se recomienda lo que cabe`() {
        val gb = 1L shl 30
        val huge = source(cached = true).copy(id = "remux", sizeBytes = 320 * gb, seasonPack = true)
        val small = source(cached = true).copy(id = "web", sizeBytes = 8 * gb, seasonPack = true)
        val single = source(cached = true).copy(sizeBytes = 8 * gb)

        assertEquals(gb, small.withEpisodeSize(8).sizeBytes)
        assertEquals(8 * gb, small.withEpisodeSize(null).sizeBytes)
        assertEquals(8 * gb, single.withEpisodeSize(8).sizeBytes)

        val sources = listOf(huge, small).map { it.withEpisodeSize(8) }
        assertEquals("web", sources.firstThatFits(3 * gb)?.id)
        assertEquals("remux", sources.firstThatFits(100 * gb)?.id)
        assertEquals("remux", sources.firstThatFits(0)?.id)
    }
}
