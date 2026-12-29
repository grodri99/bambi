package com.shieldstream.tv.desktop

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class ReleasesAndUpdatesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val show = CatalogItem("1399", null, MediaType.TV, "Serie", "", null, null, null, null)
    private val today = LocalDate.of(2026, 11, 18)

    @Test
    fun `recent unwatched and upcoming within thirty days`() {
        val library = LibraryStore(File(tmp.root, "lib.json"))
        setWatched(library, null, show, listOf(2 to 1), true)
        val eps = listOf(
            ReleaseEpisode(show, 2, 1, "Visto", today.minusDays(14)),
            ReleaseEpisode(show, 2, 2, "Nuevo", today.minusDays(7)),
            ReleaseEpisode(show, 2, 3, "Hoy", today),
            ReleaseEpisode(show, 2, 4, "Pronto", today.plusDays(7)),
            ReleaseEpisode(show, 1, 1, "Viejo", today.minusDays(400)),
            ReleaseEpisode(show, 3, 1, "Lejano", today.plusDays(90)),
        )
        val r = ReleaseCenter.split(eps, library, today)
        assertEquals(listOf("Hoy", "Nuevo"), r.recent.map { it.title })
        assertEquals(listOf("Pronto"), r.upcoming.map { it.title })
    }

    @Test
    fun `discarded episodes and hidden shows leave the list until the show is added again`() {
        val file = File(tmp.root, "lib.json")
        val library = LibraryStore(file)
        library.toggleMyList(show)
        val eps = (1..3).map { ReleaseEpisode(show, 2, it, "E$it", today.minusDays(it.toLong())) }
        library.dismissEpisodes(listOf(eps[0].key))
        assertEquals(listOf("E2", "E3"), ReleaseCenter.pending(eps, LibraryStore(file)).map { it.title })
        library.hideShow(show.id)
        assertTrue(ReleaseCenter.pending(eps, LibraryStore(file)).isEmpty())
        assertTrue(ReleaseCenter.followed(library).isEmpty())
        library.toggleMyList(show)
        library.toggleMyList(show)
        assertEquals(listOf("1399"), ReleaseCenter.followed(library).map { it.id })
    }

    @Test
    fun `each show keeps its episodes together`() {
        val other = show.copy(id = "7", title = "Otra")
        val eps = listOf(ReleaseEpisode(show, 1, 2, "A", today), ReleaseEpisode(other, 1, 1, "B", today), ReleaseEpisode(show, 1, 1, "C", today.minusDays(7)))
        assertEquals(mapOf("1399" to 2, "7" to 1), byShow(eps).associate { it.show.id to it.episodes.size })
    }

    @Test
    fun `followed shows are the started ones and my list`() {
        val library = LibraryStore(File(tmp.root, "lib.json"))
        library.toggleMyList(show)
        library.toggleMyList(CatalogItem("603", null, MediaType.MOVIE, "Peli", "", null, null, null, null))
        assertEquals(listOf("1399"), ReleaseCenter.followed(library).map { it.id })
    }

    @Test
    fun `notifications are given only once`() {
        val seen = SeenReleases(File(tmp.root, "seen.json"))
        assertEquals(listOf("a", "b"), seen.unseen(listOf("a", "b")))
        seen.markSeen(listOf("a"))
        assertEquals(listOf("b"), SeenReleases(File(tmp.root, "seen.json")).unseen(listOf("a", "b")))
    }

    @Test
    fun `versions compare like numbers`() {
        assertTrue(Updater.isNewer("v1.0.10", "1.0.9"))
        assertTrue(Updater.isNewer("1.1", "1.0.8"))
        assertFalse(Updater.isNewer("v1.0.8", "1.0.8"))
        assertFalse(Updater.isNewer("1.0.7", "1.0.8"))
        assertTrue(Updater.isNewer("windows-1.0.9-beta", "1.0.8"))
        assertFalse(Updater.isNewer("windows-1.0.8-beta", "1.0.8"))
    }

    @Test
    fun `the newest windows release is found among tv releases and pre-releases`() {
        val body = """
            [
              {"tag_name":"v1.1.0","draft":false,"prerelease":false,"assets":[{"name":"Bambi-1.1.0.apk","browser_download_url":"https://x/a.apk"}]},
              {"tag_name":"windows-1.0.9-beta","draft":false,"prerelease":true,"assets":[{"name":"Bambi-Windows-Setup-1.0.9.exe","browser_download_url":"https://x/9.exe"}]},
              {"tag_name":"windows-1.0.10-beta","draft":true,"prerelease":true,"assets":[{"name":"Bambi-Windows-Setup-1.0.10.exe","browser_download_url":"https://x/10.exe"}]},
              {"tag_name":"windows-1.0.8-beta","draft":false,"prerelease":true,"assets":[{"name":"Bambi-Windows-Setup-1.0.8.exe","browser_download_url":"https://x/8.exe"}]}
            ]
        """.trimIndent()
        val update = Updater.newestWindows(body)!!
        assertEquals("1.0.9", update.version)
        assertEquals("Bambi-Windows-Setup-1.0.9.exe", update.assetName)
    }

    @Test
    fun `release picks the windows installer`() {
        val body = """
            {"tag_name":"v1.0.9","body":"Notas","assets":[
              {"name":"Bambi-1.0.9.apk","browser_download_url":"https://x/a.apk"},
              {"name":"Bambi-Windows-1.0.9.zip","browser_download_url":"https://x/w.zip"},
              {"name":"Bambi-1.0.9.msi","browser_download_url":"https://x/b.msi"}]}
        """.trimIndent()
        val u = Updater.parse(body)!!
        assertEquals("1.0.9", u.version)
        assertEquals("https://x/b.msi", u.url)
        assertNull(Updater.parse("""{"tag_name":"v1.0.9","assets":[{"name":"Bambi.apk","browser_download_url":"https://x"}]}"""))
        // Con el instalador de Windows, ese es el que se usa.
        val setup = """{"tag_name":"v1.1.0","assets":[{"name":"Bambi-1.1.0.apk","browser_download_url":"https://x/a.apk"},""" +
            """{"name":"Bambi-Windows-Setup-1.1.0.exe","browser_download_url":"https://x/s.exe"}]}"""
        assertEquals("https://x/s.exe", Updater.parse(setup)!!.url)
    }
}
