package com.shieldstream.tv.home

import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsTest {
    private fun download(id: String, status: DownloadStatus, done: Long = 0, item: String = id, episode: Int? = null, at: Long = 0) = Download(
        id = id, itemId = item, type = MediaType.TV, title = id, season = episode?.let { 1 }, episode = episode, filePath = "", sourceTitle = "",
        totalBytes = 100_000_000, downloadedBytes = done, status = status, createdAt = at,
    )

    @Test fun `mide la velocidad y baja cuando deja de llegar`() {
        val meter = DownloadSpeedMeter()
        assertTrue(meter.update(listOf(download("a", DownloadStatus.RUNNING)), 0).isEmpty())
        assertEquals(5_000_000L, meter.update(listOf(download("a", DownloadStatus.RUNNING, 5_000_000)), 1_000)["a"])
        assertEquals(3_500_000L, meter.update(listOf(download("a", DownloadStatus.RUNNING, 5_000_000)), 2_000)["a"])
        assertTrue(meter.update(listOf(download("a", DownloadStatus.PAUSED, 5_000_000)), 3_000).isEmpty())
    }

    @Test fun `minutos que faltan`() {
        assertEquals(1, minutesLeft(download("a", DownloadStatus.RUNNING, 90_000_000), 5_000_000))
        assertEquals(2, minutesLeft(download("a", DownloadStatus.RUNNING), 1_000_000))
        assertNull(minutesLeft(download("a", DownloadStatus.RUNNING), null))
    }

    @Test fun `orden de la cola y de lo terminado`() {
        val list = listOf(
            download("pausada", DownloadStatus.PAUSED, at = 1),
            download("segunda", DownloadStatus.QUEUED, at = 3),
            download("bajando", DownloadStatus.RUNNING, at = 4),
            download("primera", DownloadStatus.QUEUED, at = 2),
            download("e2", DownloadStatus.DONE, item = "serie", episode = 2, at = 9),
            download("e1", DownloadStatus.DONE, item = "serie", episode = 1, at = 5),
            download("peli", DownloadStatus.DONE, at = 7),
        )
        assertEquals(listOf("bajando", "primera", "segunda", "pausada"), pendingDownloads(list).map { it.id })
        assertEquals(listOf("e1", "e2", "peli"), finishedDownloads(list).map { it.id })
    }
}
