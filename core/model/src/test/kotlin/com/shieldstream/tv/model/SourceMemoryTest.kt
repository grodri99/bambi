package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceMemoryTest {
    private fun source(id: String, name: String, quality: Quality = Quality.FHD_1080, cached: Boolean = true, provider: String = "Torrentio") =
        StreamSource(
            id = id,
            title = name,
            infoHash = id,
            fileIdx = null,
            magnet = "",
            quality = quality,
            hdrType = HdrType.SDR,
            sizeBytes = 0,
            seeders = null,
            isCached = cached,
            provider = provider,
        )

    @Test
    fun `release group comes from the end of the name`() {
        assertEquals("ntb", SourceMemory.releaseGroup("The.Show.S01E02.1080p.WEB-DL.DDP5.1.H.264-NTb.mkv"))
        assertEquals("flux", SourceMemory.releaseGroup("Show S01E03 2160p WEB H265-FLUX\n👤 20 💾 4 GB"))
        assertNull(SourceMemory.releaseGroup("Show.S01E02.1080p.WEB-DL"))
        assertNull(SourceMemory.releaseGroup("Show S01E02 1080p"))
    }

    @Test
    fun `the same group goes first when it is ready to play`() {
        val played = source("a", "Show.S01E01.1080p.WEB-DL.H.264-NTb.mkv")
        val signature = SourceMemory.signature(played)
        val sorted = listOf(
            source("b", "Show.S01E02.2160p.WEB.H265-FLUX.mkv", Quality.UHD_2160),
            source("c", "Show.S01E02.1080p.WEB-DL.H.264-NTb.mkv"),
        )
        assertEquals(listOf("c", "b"), SourceMemory.prefer(sorted, signature) { it.isCached }.map { it.id })
    }

    @Test
    fun `order is kept when the match is not cached or there is no match`() {
        val signature = SourceMemory.signature(source("a", "Show.S01E01.1080p.WEB-DL.H.264-NTb.mkv"))
        val notCached = listOf(source("b", "Show.S01E02-FLUX.mkv"), source("c", "Show.S01E02.1080p-NTb.mkv", cached = false))
        assertEquals(listOf("b", "c"), SourceMemory.prefer(notCached, signature) { it.isCached }.map { it.id })
        val other = listOf(source("b", "Show.S01E02-FLUX.mkv"), source("c", "Show.S01E02-SuccessfulCrab.mkv"))
        assertEquals(listOf("b", "c"), SourceMemory.prefer(other, signature) { it.isCached }.map { it.id })
        assertEquals(other, SourceMemory.prefer(other, null) { true })
    }
}
