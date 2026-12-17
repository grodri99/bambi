package bambi.desktop.engine

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.experimental.categories.Category
import java.io.File
import java.util.concurrent.TimeUnit

/** Marca las pruebas que necesitan libmpv y ffmpeg instalados; sin ellos se omiten. */
interface NeedsMpv

private object Media {
    private val dir = File(System.getProperty("java.io.tmpdir"), "bambi-test-media").apply { mkdirs() }

    val ffmpeg: String? = listOf("/opt/homebrew/bin/ffmpeg", "/usr/local/bin/ffmpeg").firstOrNull { File(it).exists() }

    private fun run(vararg args: String) {
        val p = ProcessBuilder(listOf(ffmpeg!!, "-y", "-loglevel", "error") + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor(120, TimeUnit.SECONDS) && p.exitValue() == 0) { "ffmpeg falló: $out" }
    }

    /** 1080p H.264, 20 s, audio eng y spa (en ese orden) y un SRT spa. */
    val sdr: File by lazy {
        File(dir, "sdr.mkv").also { f ->
            if (f.exists()) return@also
            val srt = File(dir, "spa.srt").apply { writeText("1\n00:00:01,000 --> 00:00:03,000\nHola\n\n") }
            run(
                "-f", "lavfi", "-i", "testsrc2=s=1920x1080:r=24:d=20",
                "-f", "lavfi", "-i", "sine=f=440:d=20", "-f", "lavfi", "-i", "sine=f=880:d=20", "-i", srt.path,
                "-map", "0", "-map", "1", "-map", "2", "-map", "3",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-c:s", "srt",
                "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=spa", "-metadata:s:s:0", "language=spa",
                f.path,
            )
        }
    }

    val corto: File by lazy {
        File(dir, "corto.mkv").also { f ->
            if (f.exists()) return@also
            run(
                "-f", "lavfi", "-i", "testsrc2=s=640x360:r=24:d=2", "-f", "lavfi", "-i", "sine=f=440:d=2",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", f.path,
            )
        }
    }
}

@Category(NeedsMpv::class)
class MpvEngineTest {
    private var engine: MpvEngine? = null

    @Before fun requisitos() {
        assumeTrue("falta libmpv", Mpv.available())
        assumeTrue("falta ffmpeg", Media.ffmpeg != null)
    }

    @After fun cerrar() { engine?.close() }

    private fun engine() = MpvEngine().also { engine = it }

    private fun <T> espera(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    /** El enlace muere a la mitad y no vuelve: mpv lo cuenta como «fin», con la posición lejos del final. */
    @Test fun dead_link_looks_like_the_end_but_far_from_it() {
        val bytes = Media.corto.readBytes()
        val half = bytes.size / 2
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        server.createContext("/") { x ->
            val from = x.requestHeaders.getFirst("Range")?.substringAfter("=")?.substringBefore("-")?.toInt() ?: 0
            if (from >= half) x.sendResponseHeaders(416, -1) else {
                x.responseHeaders.add("Accept-Ranges", "bytes")
                if (from > 0) x.responseHeaders.add("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
                x.sendResponseHeaders(if (from > 0) 206 else 200, (bytes.size - from).toLong())
                runCatching { x.responseBody.write(bytes, from, half - from); x.responseBody.flush() }
            }
            runCatching { x.close() }
        }
        server.start()
        try {
            val e = engine()
            e.load("http://127.0.0.1:${server.address.port}/x.mkv", 0, emptyList())
            val s = runBlocking { withTimeout(40_000) { e.state.first { it.ended || it.error != null } } }
            assertTrue("$s", s.ended && s.error == null)
            assertTrue("$s", s.durationMs > 1_800 && s.positionMs < s.durationMs - 400)
        } finally { server.stop(0) }
    }

    @Test fun load_reports_duration_and_tracks() {
        val e = engine()
        e.load(Media.sdr.path, 0, emptyList())
        val s = espera { e.state.first { it.ready && it.durationMs > 0 && it.tracks.isNotEmpty() } }
        assertTrue("duración ${s.durationMs}", s.durationMs in 19_500..20_500)
        assertEquals(2, s.tracks.count { it.kind == TrackKind.AUDIO })
        assertEquals(1, s.tracks.count { it.kind == TrackKind.SUBTITLE })
    }

    @Test fun load_starts_at_position() {
        val e = engine()
        e.load(Media.sdr.path, 8000, emptyList())
        val s = espera { e.state.first { it.ready && it.positionMs > 0 } }
        assertTrue("posición ${s.positionMs}", s.positionMs >= 7_500)
    }

    @Test fun audio_language_is_selected() {
        val e = engine()
        e.load(Media.sdr.path, 0, listOf("es", "spa"))
        val s = espera { e.state.first { st -> st.tracks.any { it.kind == TrackKind.AUDIO && it.selected } } }
        assertEquals("spa", s.tracks.first { it.kind == TrackKind.AUDIO && it.selected }.language)
    }

    @Test fun end_of_file_sets_ended() {
        val e = engine()
        e.load(Media.corto.path, 0, emptyList())
        espera { e.state.first { it.ended } }
    }

    @Test fun missing_url_sets_error() {
        val e = engine()
        e.load("/no/existe/nada.mkv", 0, emptyList())
        val s = espera { e.state.first { it.error != null } }
        assertNotNull(s.error)
    }

    @Test fun frame_has_requested_size() {
        val e = engine()
        e.resize(1280, 720)
        e.load(Media.sdr.path, 0, emptyList())
        val f = espera { e.frame.first { it != null && it.width == 1280 && it.height == 720 } }
        assertEquals(1280, f!!.width)
        assertEquals(720, f.height)
    }
}
