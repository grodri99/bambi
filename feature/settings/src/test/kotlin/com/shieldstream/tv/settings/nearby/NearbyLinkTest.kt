package com.shieldstream.tv.settings.nearby

import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class NearbyLinkTest {
    private val handoff = Handoff(
        item = CatalogItem("1399", "tt0944947", MediaType.TV, "Juego de tronos", "Sinopsis", "p", "b", 2011, 8.4f, listOf("Drama")),
        progressKey = "tv:1399:1:2",
        label = "Juego de tronos · T1:E2 · El Camino Real",
        media = PlaybackMedia(MediaType.TV, "tt0944947", "Juego de tronos", "Game of Thrones", 2011, 1, 2),
        sources = listOf(
            StreamSource(
                "id", "Remux", "abc", 3, "magnet:", Quality.entries.last(), HdrType.entries.last(), 9_000_000_000L, 12, true,
                resolveUrl = "https://example.com/secreto", audioCodecs = setOf(AudioCodec.entries.first()), season = 1, episode = 2, seasonPack = true,
            ),
        ),
        next = NextEpisode("1399", 1, 3, "T1:E3"),
        positionMs = 1_234_567,
        durationMs = 3_600_000,
        trackKey = "tt0944947",
        audio = "es",
        from = "Salón",
    )

    private class Host(private val secrets: List<String>, var free: Boolean = true, var left: HandoffDto? = null) : NearbyHost {
        var received: HandoffDto? = null
        override fun keys() = HomeKeys(secrets)
        override fun name() = "Dormitorio"
        override fun state() = (if (free) NearbyTv.State.FREE else NearbyTv.State.WATCHING).name
        override fun waiting() = left
        override fun receive(handoff: HandoffDto) = free.also { if (it) received = handoff }
        override fun waitingTaken() { left = null }
    }

    private var server: NearbyServer? = null

    private fun start(host: Host): NearbyPeer {
        val started = NearbyServer("127.0.0.1", host).apply { start() }
        server = started
        return NearbyPeer("127.0.0.1", started.listeningPort)
    }

    @After
    fun stop() {
        server?.stop()
    }

    @Test
    fun `what is being watched arrives whole`() = assertEquals(handoff, handoff.toDto().toHandoff())

    @Test
    fun `a tv of the same home takes it`() {
        val host = Host(listOf("otra-clave-cualquiera", SECRET))
        val peer = start(host)
        val hello = peer.hello(HomeKeys(listOf(SECRET))) as NearbyPeer.Hello.Known
        assertEquals("Dormitorio", hello.name)
        assertEquals(200, peer.send(handoff.toDto()))
        assertEquals(handoff, host.received?.toHandoff())
    }

    @Test
    fun `a tv that is playing something says no`() {
        val peer = start(Host(listOf(SECRET), free = false))
        peer.hello(HomeKeys(listOf(SECRET)))
        assertEquals(409, peer.send(handoff.toDto()))
    }

    @Test
    fun `other keys get nothing`() {
        val host = Host(listOf("clave-de-otra-casa-123"), left = handoff.toDto())
        val peer = start(host)
        assertEquals(NearbyPeer.Hello.Stranger, peer.hello(HomeKeys(listOf(SECRET))))
        assertNull(peer.send(handoff.toDto()))
        assertNull(peer.waiting())
        assertNull(host.received)
    }

    @Test
    fun `short keys do not count`() = assertTrue(HomeKeys(listOf("", "1234")).keys.isEmpty())

    @Test
    fun `what was left waiting is taken once`() {
        val host = Host(listOf(SECRET), left = handoff.toDto())
        val peer = start(host)
        assertTrue((peer.hello(HomeKeys(listOf(SECRET))) as NearbyPeer.Hello.Known).waiting)
        assertEquals(handoff, peer.waiting()?.toHandoff())
        assertNotNull(host.left)
        peer.taken()
        assertNull(host.left)
    }

    private companion object {
        const val SECRET = "clave-del-debrid-de-casa"
    }
}
