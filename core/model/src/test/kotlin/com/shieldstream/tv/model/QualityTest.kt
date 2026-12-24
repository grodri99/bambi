package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityTest {
    @Test
    fun `the Wolfmax4k site name is not a 4K marker`() {
        assertEquals(Quality.FHD_1080, Quality.fromName("La peli (2026) [Bluray 1080p][Esp]\n👤 10 💾 10.4 GB ⚙️ Wolfmax4k"))
        assertEquals(Quality.HD_720, Quality.fromName("La peli (2026) [Bluray 720p][Esp] ⚙️ Wolfmax4k"))
        assertEquals(Quality.UHD_2160, Quality.fromName("La peli (2026) [4k 2160p][Esp] ⚙️ Wolfmax4k"))
        assertEquals(Quality.UHD_2160, Quality.fromName("Movie.2024.4K.HDR.x265"))
    }

    @Test
    fun `a 1080p rip from the 4K disc is still 1080p`() {
        assertEquals(Quality.FHD_1080, Quality.fromName("Movie.2019.1080p.UHD.BluRay.DDP7.1.HDR.x265"))
        assertEquals(Quality.FHD_1080, Quality.fromName("Movie 4K Remastered 1080p BluRay"))
        assertEquals(Quality.UNKNOWN, Quality.fromName("Movie AAC 224kbps"))
    }

    @Test
    fun `dolby audio and hdrip are not HDR`() {
        assertEquals(HdrType.SDR, HdrType.fromName("Movie.1080p.WEB-DL.DDP5.1 Dolby Atmos"))
        assertEquals(HdrType.SDR, HdrType.fromName("Movie 2023 HDRip XviD"))
        assertEquals(HdrType.DOLBY_VISION, HdrType.fromName("Movie 2160p Dolby Vision HDR10"))
        assertEquals(HdrType.DOLBY_VISION, HdrType.fromName("Movie.2160p.DV.HDR.H.265"))
        assertEquals(HdrType.HDR10_PLUS, HdrType.fromName("Movie 2160p HDR10+"))
        assertEquals(HdrType.HDR10, HdrType.fromName("Movie.2160p.HDR.x265"))
    }
}
