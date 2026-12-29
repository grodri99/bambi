package com.shieldstream.tv.desktop

import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.EqualizerPreset
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.YearPlay
import com.shieldstream.tv.model.YearStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Lo que llegó de la tele con la 1.0.13. */
class Version1013Test {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun source(title: String, quality: Quality = Quality.FHD_1080, cached: Boolean = true, gb: Int = 4, spanish: Boolean = false) =
        DesktopSource(title, "", quality, cached, "https://x/$title", spanish = spanish, sizeBytes = gb * 1_000_000_000L)

    @Test
    fun `ages and lengths read like on the tv`() {
        assertEquals("TP", AgeLabels.normalize("A"))
        assertEquals("18+", AgeLabels.normalize("18"))
        assertEquals("13+", AgeLabels.normalize("PG-13"))
        assertNull(AgeLabels.normalize("X"))
        assertEquals("2 h 15 min", runtimeLabel(135))
        assertEquals("2 h", runtimeLabel(120))
        assertEquals("45 min", runtimeLabel(45))
    }

    @Test
    fun `other ratings are read and an empty answer is nothing`() {
        val r = MdbList.parse("""{"ratings":[{"source":"imdb","value":8.1},{"source":"tomatoes","value":91},{"source":"metacritic","value":null}]}""")!!
        assertEquals(8.1f, r.imdb)
        assertEquals(91, r.rottenTomatoes)
        assertNull(r.metacritic)
        assertNull(MdbList.parse("""{"ratings":[]}"""))
        assertNull(MdbList.parse("error"))
    }

    @Test
    fun `highlights are picked like on the tv and never repeat`() {
        fun title(id: Int, type: MediaType) = CatalogItem("$id", null, type, "T$id", "", null, "fondo$id", null, null)
        val rows = listOf(
            HomeRow("Películas en tendencia", (1..4).map { title(it, MediaType.MOVIE) }),
            HomeRow("Series en tendencia", (11..14).map { title(it, MediaType.TV) }),
            HomeRow("Películas mejor valoradas", listOf(title(1, MediaType.MOVIE), title(9, MediaType.MOVIE))),
        )
        assertEquals(listOf("1", "11", "2", "12"), heroesOf(rows, Catalog.ALL).map { it.item.id })
        assertEquals("La más popular", heroesOf(rows, Catalog.ALL).first().badge)
        assertTrue(heroesOf(rows, Catalog.SHOWS).all { it.item.type == MediaType.TV })
        assertTrue(heroesOf(rows, Catalog.MOVIES).all { it.item.type == MediaType.MOVIE })
        assertEquals(2, heroesOf(listOf(HomeRow("Infantil", rows[0].items)), Catalog.ALL).size)
    }

    @Test
    fun `the background tint is dark whatever the picture`() {
        for (color in listOf(0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF000000.toInt(), 0xFF3366CC.toInt())) {
            val tint = tintFromPixels(IntArray(100) { color })
            assertTrue(listOf(tint shr 16 and 0xFF, tint shr 8 and 0xFF, tint and 0xFF).all { it <= 74 })
        }
    }

    @Test
    fun `only the classic skin brings the old layout back`() {
        assertEquals(listOf(AppSkin.CLASSIC), AppSkin.entries.filter { Skins.of(it).classic })
        assertEquals(4, AppSkin.entries.map { Skins.label(it) }.distinct().size)
    }

    @Test
    fun `download names are valid on windows`() {
        assertEquals("Qué Dúo - T1E02 .mkv", DownloadManager.safeName("Qué:\\Dúo? - T1E02|.mkv"))
        assertEquals("video", DownloadManager.safeName("???"))
        assertFalse(DownloadManager.safeName("fin...").endsWith("."))
    }

    @Test
    fun `the backup keeps profiles, never keys, and ignores files from outside`() {
        val from = tmp.newFolder("a")
        File(from, "profiles.json").writeText("[1]")
        File(from, "library-abc.json").writeText("{}")
        File(from, "secrets.dat").writeText("clave")
        val zip = File(tmp.root, "copia.zip")
        assertEquals(2, Backup.write(zip, from))
        val to = tmp.newFolder("b")
        File(to, "profiles.json").writeText("[0]")
        assertEquals(2, Backup.read(zip, to))
        assertEquals("[1]", File(to, "profiles.json").readText())
        assertEquals("[0]", File(to, "profiles.json.antes").readText())
        assertFalse(File(to, "secrets.dat").exists())

        val evil = File(tmp.root, "mala.zip")
        ZipOutputStream(evil.outputStream()).use { z ->
            listOf("profiles.json", "../fuera.json", "secrets.dat").forEach { z.putNextEntry(ZipEntry(it)); z.write(1); z.closeEntry() }
        }
        assertEquals(1, Backup.read(evil, to))
        assertFalse(File(tmp.root, "fuera.json").exists())
        ZipOutputStream(evil.outputStream()).use { z -> z.putNextEntry(ZipEntry("otra.txt")); z.closeEntry() }
        try {
            Backup.read(evil, to)
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `the year adds up`() {
        fun item(id: String, type: MediaType, rating: Float) = CatalogItem(id, null, type, id, "", null, null, 2026, rating)
        val day = 86_400_000L
        val stats = YearStats.of(2026, (0..5).map { YearPlay("tv:7:1:$it", 1_770_000_000_000L + it * day, 50) } + YearPlay("movie:9", 1_770_000_000_000L, 120))!!
        val review = YearInBambi.summarize(stats, stats.titles.map { t ->
            val tv = t.key.startsWith("tv")
            YearInBambi.Entry(t, YearDetail(item(t.key.substringAfter(':'), if (tv) MediaType.TV else MediaType.MOVIE, 7f), null, listOf("Drama"), emptyList()))
        })
        assertEquals("7", review.show!!.item.id)
        assertEquals("9", review.movie!!.item.id)
        assertEquals(420, review.genres.single().minutes)
    }

    @Test
    fun `the equalizer filters come from the same curves as the tv`() {
        assertEquals("", BambiScript.equalizerFilter(EqualizerPreset.OFF))
        val voices = BambiScript.equalizerFilter(EqualizerPreset.VOICES)
        assertTrue(voices, Regex("equalizer=f=\\d+:t=o:w=1\\.6:g=-?\\d+(,equalizer=.*)?").matches(voices))
        val report = BambiScript.parse("[bambi] bambi-adelay=-75\n[bambi] bambi-eqset=NIGHT\n")
        assertEquals(-75, report.audioDelayMs)
        assertEquals("NIGHT", report.equalizer)
        assertNull(BambiScript.parse("").audioDelayMs)
        val script = BambiScript.write(tmp.root).readText()
        assertTrue("EQ = { OFF = \"\", VOICES = \"equalizer=" in script)
        assertFalse("--@EQ@" in script)
    }

    @Test
    fun `player extras go in the options without breaking them`() {
        val options = BambiScript.options(null, false, extras = BambiScript.Extras(from = "Salón, arriba=1", thumbs = true))
        assertTrue(options.any { it == "bambi-from=Salón  arriba 1" })
        assertTrue("bambi-thumbs=yes" in options)
    }

    @Test
    fun `the player looks like the theme and brings its own fonts`() {
        assertTrue("bambi-skin=14:14:18:28:16161D:13" in BambiScript.options(null, false, extras = BambiScript.Extras(skin = AppSkin.GLASS)))
        assertTrue("bambi-bars=no" in BambiScript.options(null, false, extras = BambiScript.Extras(bars = false)))
        val fonts = BambiScript.writeFonts(tmp.root)
        assertEquals(setOf("roboto_400.ttf", "roboto_500.ttf", "roboto_600.ttf", "roboto_700.ttf", "bebas_neue.ttf"), fonts.list()!!.toSet())
        assertTrue(fonts.listFiles()!!.all { it.length() > 10_000 })
    }

    @Test
    fun `thumbnails are asked from the middle outwards and get round corners`() {
        assertEquals(listOf(5, 6, 4, 7, 3, 8, 9, 10, 11), ThumbServer.around(5, 1))
        assertEquals(listOf(1, 0, 2, 3), ThumbServer.around(1, -1))
        val pixels = ByteArray(20 * 10 * 4) { -1 }
        ThumbServer.round(pixels, 20, 10, 4.0)
        assertEquals(0, pixels[3].toInt())
        assertEquals(-1, pixels[(5 * 20 + 10) * 4 + 3].toInt())
        assertEquals(-1, pixels[(5 * 20) * 4 + 3].toInt())
    }

    @Test
    fun `the video is served in pieces, following the redirect once and never twice the same piece`() {
        val video = ByteArray(700_000).also { java.util.Random(7).nextBytes(it) }
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/enlace") { x -> asked += "enlace"; x.responseHeaders.add("Location", "/video"); x.sendResponseHeaders(302, -1); x.close() }
        server.createContext("/video") { x ->
            val (from, to) = x.requestHeaders.getFirst("Range").removePrefix("bytes=").split('-').map { it.toInt() }.let { (a, b) -> a to minOf(b, video.size - 1) }
            asked += "$from-$to"
            x.responseHeaders.add("Content-Range", "bytes $from-$to/${video.size}")
            x.sendResponseHeaders(206, (to - from + 1).toLong())
            x.responseBody.use { it.write(video, from, to - from + 1) }
        }
        server.start()
        try {
            RangeProxy.open("http://127.0.0.1:${server.address.port}/enlace", okhttp3.OkHttpClient(), RequestBudget())!!.use { proxy ->
                fun read(from: Int) = (java.net.URL(proxy.url).openConnection() as java.net.HttpURLConnection).run {
                    setRequestProperty("Range", "bytes=$from-")
                    assertEquals(206, responseCode)
                    inputStream.use { it.readBytes() }
                }
                assertTrue(video.copyOfRange(300_000, video.size).contentEquals(read(300_000)))
                assertTrue(video.contentEquals(read(0)))
                assertTrue(video.copyOfRange(699_999, video.size).contentEquals(read(699_999)))
            }
            assertEquals(1, asked.count { it == "enlace" })
            assertEquals(asked.toString(), asked.size, asked.toSet().size)
        } finally {
            server.stop(0)
        }
        val budget = RequestBudget()
        assertTrue(budget.allows(urgent = false))
        assertThrows(java.io.IOException::class.java) { RangeProxy.open("http://127.0.0.1:${server.address.port}/enlace", okhttp3.OkHttpClient(), budget) }
        assertFalse(budget.allows(urgent = true))
    }

    @Test
    fun `thumbnails never ask the server too much`() {
        var now = 0L
        val budget = RequestBudget { now }
        repeat(RequestBudget.BACKGROUND) { assertTrue(budget.allows(urgent = false)); budget.note(); now += 100 }
        assertFalse(budget.allows(urgent = false))
        repeat(RequestBudget.URGENT - RequestBudget.BACKGROUND) { assertTrue(budget.allows(urgent = true)); budget.note(); now += 100 }
        assertFalse(budget.allows(urgent = true))
        now = 60_001
        assertTrue(budget.allows(urgent = true))
        budget.rest(5_000)
        assertFalse(budget.allows(urgent = true))
        now += 5_000
        assertTrue(budget.allows(urgent = true))
    }

    @Test
    fun `hdr thumbnails become normal colours`() {
        fun gray(code: Int, transfer: Int) = byteArrayOf(code.toByte(), code.toByte(), code.toByte(), -1).also { ToneMap.apply(it, transfer) }.map { it.toInt() and 0xFF }
        assertEquals(listOf(0, 0, 0, 255), gray(0, 1))
        // 1000 nits (señal PQ 0,75) es el blanco; el blanco de papel (100 nits, 0,51), un gris claro.
        assertTrue(gray(192, 1).toString(), gray(192, 1).take(3).all { it >= 245 })
        assertTrue(gray(130, 1).toString(), gray(130, 1).take(3).all { it in 170..205 })
        assertTrue(gray(192, 2).toString(), gray(192, 2)[0] in 150..240)
    }

    @Test
    fun `saved thumbnails belong to the video and not to the link`() {
        val item = CatalogItem("1", null, MediaType.TV, "Serie", "", null, null, 2026, 7f)
        fun request(url: String, number: Int) = PlayRequest(source("pack").copy(url = url), item, com.shieldstream.tv.model.Episode(1, number, "", "", null, null, null), "Serie")
        assertEquals(ThumbStore.keyOf(request("https://a/1", 1)), ThumbStore.keyOf(request("https://b/2", 1)))
        assertFalse(ThumbStore.keyOf(request("https://a/1", 1)) == ThumbStore.keyOf(request("https://a/1", 2)))
        val store = ThumbStore(tmp.root, "x")
        store.write(12, byteArrayOf(1, 2))
        assertEquals(listOf(12), ThumbStore(tmp.root, "x").ready())
    }

    @Test
    fun `a half-minute clip instead of a huge file is a notice from the service`() {
        val item = CatalogItem("1", null, MediaType.MOVIE, "Peli", "", null, null, 2026, 7f)
        fun request(gb: Int, trailer: Boolean = false) = PlayRequest(source("x", gb = gb), item, null, "Peli", trailer = trailer)
        assertTrue(MpvPlayer.isNotice(request(30), 30.08))
        assertFalse(MpvPlayer.isNotice(request(30), 7_000.0))
        assertFalse(MpvPlayer.isNotice(request(30), null))
        assertFalse(MpvPlayer.isNotice(request(0), 30.0))
        assertFalse(MpvPlayer.isNotice(request(30, trailer = true), 30.0))
    }

    @Test
    fun `each debrid service keeps its own key`() {
        val rd = com.shieldstream.tv.domain.DebridService.REAL_DEBRID
        val tb = com.shieldstream.tv.domain.DebridService.TORBOX
        val start = DesktopConfig(debridKey = "rd-1")
        val torbox = start.withDebrid(tb)
        assertEquals("", torbox.debridKey)
        val back = torbox.copy(debridKey = "tb=2").withDebrid(rd)
        assertEquals("rd-1", back.debridKey)
        assertEquals("tb=2", back.withDebrid(tb).debridKey)
        assertEquals(start, start.withDebrid(rd))
        // El de reserva pasa a ser el principal, con su clave.
        val promoted = start.copy(backupDebrid = tb.name, backupKey = "tb-3").withDebrid(tb)
        assertEquals("tb-3", promoted.debridKey)
        assertNull(promoted.backupService)
    }

    @Test
    fun `download recommendation prefers what is ready and fits`() {
        val list = listOf(source("grande", Quality.UHD_2160, gb = 60), source("lista", gb = 6), source("sin-cache", cached = false, gb = 5))
        assertEquals("lista", DownloadManager.recommend(list, 10_000_000_000L)?.title)
        assertNull(DownloadManager.recommend(emptyList(), 10_000_000_000L))
    }
}
