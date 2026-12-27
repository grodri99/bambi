package com.shieldstream.tv.data.repository.streams

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonManifestTest {
    @Test
    fun `imdb addons keep the imdb id`() {
        val info = parseAddonManifest("""{"name":"Torrentio","resources":["stream"],"types":["movie","series"],"idPrefixes":["tt","kitsu"]}""")
        assertEquals("Torrentio", info.name)
        assertEquals("tt0903747:1:1", addonStreamId(info, "series", "tt0903747:1:1", "1396"))
    }

    @Test
    fun `tmdb only addons get a tmdb id`() {
        val info = parseAddonManifest(
            """{"name":"Nebula","resources":["catalog",{"name":"stream","types":["movie","series"],"idPrefixes":["tmdb:"]}]}""",
        )
        assertEquals("tmdb:1396:2:3", addonStreamId(info, "series", "tt0903747:2:3", "1396"))
        assertEquals("tmdb:603", addonStreamId(info, "movie", "tt0133093", "603"))
    }

    @Test
    fun `addons without streams for that type are skipped`() {
        val catalogOnly = parseAddonManifest("""{"name":"Cat","resources":["catalog","meta"],"types":["movie"]}""")
        assertNull(addonStreamId(catalogOnly, "movie", "tt0133093", "603"))
        val moviesOnly = parseAddonManifest("""{"resources":[{"name":"stream","types":["movie"]}]}""")
        assertNull(addonStreamId(moviesOnly, "series", "tt0903747:1:1", "1396"))
        assertEquals("tt0133093", addonStreamId(moviesOnly, "movie", "tt0133093", "603"))
    }

    @Test
    fun `unreadable or silent manifests fall back to imdb`() {
        assertEquals("tt1", addonStreamId(parseAddonManifest("not json"), "movie", "tt1", "5"))
        assertEquals("tt1", addonStreamId(null, "movie", "tt1", "5"))
        assertEquals("tt1", addonStreamId(parseAddonManifest("""{"resources":["stream"]}"""), "movie", "tt1", "5"))
    }
}
