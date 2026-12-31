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

    /** El corto con dos capítulos: uno con nombre y otro sin él. */
    val capitulos: File by lazy {
        File(dir, "capitulos.mkv").also { f ->
            if (f.exists()) return@also
            val meta = File(dir, "capitulos.txt").apply {
                writeText(";FFMETADATA1\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=0\nEND=1200\ntitle=Opening\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=1200\nEND=2000\n")
            }
            run("-i", corto.path, "-i", meta.path, "-map", "0", "-map_metadata", "1", "-map_chapters", "1", "-c", "copy", f.path)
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

    @Test fun reads_chapters_and_applies_audio_delay() {
        val e = engine()
        e.load(Media.capitulos.path, 0, emptyList())
        val chapters = espera { e.state.first { it.chapters.isNotEmpty() } }.chapters
        assertEquals(listOf(0L, 1_200L), chapters.map { it.startMs })
        assertEquals("Opening", chapters[0].title)
        e.setAudioDelay(-75)
        assertEquals(-0.075, e.stat("audio-delay")!!.toDouble(), 0.0005)
        // Al cargar otro archivo no se arrastran los capítulos del anterior.
        e.load(Media.corto.path, 0, emptyList())
        assertTrue(espera { e.state.first { it.loadId == 2 && it.ready && it.tracks.isNotEmpty() } }.chapters.isEmpty())
    }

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

@Category(NeedsMpv::class)
class MpvThumbnailerTest {
    private var thumbs: MpvThumbnailer? = null

    @Before fun requisitos() {
        assumeTrue("falta libmpv", Mpv.available())
        assumeTrue("falta ffmpeg", Media.ffmpeg != null)
    }

    @After fun cerrar() { thumbs?.close() }

    private fun open(url: String) = MpvThumbnailer(url).also { thumbs = it }

    private fun pixels(i: androidx.compose.ui.graphics.ImageBitmap) = IntArray(i.width * i.height).also { i.readPixels(it) }

    @Test fun grabs_different_moments_in_any_order() {
        val t = open(Media.sdr.path)
        val a = pixels(t.grab(15_000) { false }!!)
        val b = pixels(t.grab(2_000) { false }!!)
        val again = pixels(t.grab(15_000) { false }!!)
        assertEquals(MpvThumbnailer.WIDTH * MpvThumbnailer.HEIGHT, a.size)
        assertTrue("dos momentos iguales", !a.contentEquals(b))
        assertTrue("el mismo momento cambia", a.contentEquals(again))
        // testsrc2: la primera franja es roja y no sale ni del revés ni con los colores cambiados.
        val p = a[MpvThumbnailer.WIDTH * (MpvThumbnailer.HEIGHT / 3) + 5]
        assertTrue("color %08x".format(p), (p shr 16 and 0xFF) > 200 && (p and 0xFF) < 60)
    }

    @Test fun stops_when_cancelled() { assertEquals(null, open(Media.sdr.path).grab(5_000) { true }) }

    @Test(expected = IllegalStateException::class) fun missing_video_throws() { open("/no/existe/nada.mkv").grab(0) { false } }

    /** El enlace caduca a mitad: no debe dar la imagen de otro momento. */
    @Test fun dead_link_gives_no_wrong_image() {
        val file = Media.sdr
        val alive = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        server.createContext("/") { x ->
            val from = x.requestHeaders.getFirst("Range")?.substringAfter("=")?.substringBefore("-")?.toLong() ?: 0
            if (!alive.get()) x.sendResponseHeaders(403, -1) else {
                x.responseHeaders.add("Accept-Ranges", "bytes")
                x.responseHeaders.add("Content-Range", "bytes $from-${file.length() - 1}/${file.length()}")
                x.sendResponseHeaders(206, file.length() - from)
                // Poco a poco, para que no quepa entero en la memoria intermedia.
                runCatching { java.io.RandomAccessFile(file, "r").use { r ->
                    r.seek(from); val b = ByteArray(32 * 1024)
                    while (alive.get()) { val n = r.read(b); if (n < 0) break; x.responseBody.write(b, 0, n); Thread.sleep(2) }
                } }
            }
            runCatching { x.close() }
        }
        server.start()
        try {
            val t = open("http://127.0.0.1:${server.address.port}/x.mkv")
            assertNotNull(t.grab(0) { false })
            alive.set(false)
            assertEquals(null, runCatching { t.grab(18_000) { false } }.getOrNull())
        } finally { server.stop(0) }
    }
}
