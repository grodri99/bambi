package com.shieldstream.tv.details

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceSectionsTest {
    private val names = listOf("Torrentio", "Addon de Stremio", "Nyaa")

    private fun source(id: String, provider: String, hash: String = id, debrid: String? = null) = StreamSource(
        id = id,
        title = id,
        infoHash = hash,
        fileIdx = null,
        magnet = "",
        quality = Quality.UHD_2160,
        hdrType = HdrType.SDR,
        sizeBytes = 0L,
        seeders = null,
        isCached = false,
        provider = provider,
        debrid = debrid,
    )

    private fun sections(sources: List<StreamSource>, unavailable: Map<String, String> = emptyMap(), none: String? = null) =
        sourceSections(sources, names, "Addon de Stremio", unavailable, "Todas", none)

    @Test
    fun `all sources go first and keep the order in which play tries them`() {
        val result = sections(listOf(source("b", "Nyaa"), source("a", "Torrentio"), source("c", "Torrentio")))
        assertEquals(listOf("Todas", "Torrentio", "Nyaa"), result.map { it.name })
        assertEquals(listOf("b", "a", "c"), result.first().sources.map { it.id })
        assertEquals(listOf("a", "c"), result[1].sources.map { it.id })
    }

    @Test
    fun `a source found twice appears once in all but stays in each finder`() {
        val result = sections(listOf(source("t", "Torrentio", hash = "ABC"), source("n", "Nyaa", hash = "abc")))
        assertEquals(listOf("t"), result.first().sources.map { it.id })
        assertEquals(listOf(1, 1), result.drop(1).map { it.sources.size })
    }

    @Test
    fun `sources without a hash are never mistaken for the same one`() {
        val result = sections(listOf(source("x", "Torrentio", hash = ""), source("y", "Torrentio", hash = "")))
        assertEquals(listOf("x", "y"), result.first().sources.map { it.id })
    }

    @Test
    fun `each addon has its own entry where addons go`() {
        val result = sections(listOf(source("n", "Nyaa"), source("k", "Nebula", debrid = "Nebula"), source("t", "Torrentio")))
        assertEquals(listOf("Todas", "Torrentio", "Nebula", "Nyaa"), result.map { it.name })
    }

    @Test
    fun `a finder without sources says why`() {
        val result = sections(listOf(source("t", "Torrentio")), unavailable = mapOf("Nyaa" to "Buscando…"), none = "Ninguna en español")
        assertEquals("Buscando…", result.last().note)
        assertNull(result[1].note)
    }
}
