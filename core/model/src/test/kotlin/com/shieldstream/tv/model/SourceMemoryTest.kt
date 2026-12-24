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

    @Test
    fun `an addon with the separator in its name is remembered`() {
        val played = source("a", "Show.S01E01.1080p.WEB-DL.H.264-NTb.mkv").copy(provider = "AIOStreams | ElfHosted")
        val next = source("c", "Show.S01E02.1080p.WEB-DL.H.264-NTb.mkv").copy(provider = "AIOStreams | ElfHosted")
        assertEquals(4, SourceMemory.score(next, SourceMemory.signature(played)))
    }

    private fun sub(provider: String, release: String) =
        ExternalSubtitle(provider = provider, id = release, release = release, language = "es", hearingImpaired = false, downloadUrl = "")

    @Test
    fun `remembered external subtitle prefers the same release group and provider`() {
        val signature = ExternalSubtitleMemory.signature(sub("OpenSubtitles", "Show.S01E01.720p.HDTV.x264-KILLERS.srt"))
        assertEquals("es", ExternalSubtitleMemory.language(signature))
        val same = sub("OpenSubtitles", "Show.S01E02.720p.HDTV.x264-KILLERS.srt")
        val sameGroupOtherSite = sub("SubDL", "Show.S01E02.HDTV-KILLERS")
        val other = sub("OpenSubtitles", "Show.S01E02.1080p.WEB-DL-NTb.srt")
        assertEquals(3, ExternalSubtitleMemory.score(same, signature))
        assertEquals(2, ExternalSubtitleMemory.score(sameGroupOtherSite, signature))
        assertEquals(1, ExternalSubtitleMemory.score(other, signature))
    }
}
