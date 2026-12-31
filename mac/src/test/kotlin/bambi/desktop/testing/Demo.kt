package bambi.desktop.testing

import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.DesktopModule
import com.shieldstream.tv.data.di.UseCaseModule
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.StreamResults
import com.shieldstream.tv.model.*
import com.shieldstream.tv.settings.nearby.NearbyModule
import com.shieldstream.tv.settings.share.ImageShareModule
import com.shieldstream.tv.strings.StringsModule
import dagger.Component
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.skia.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Grafo de desarrollo: repositorios reales sobre carpetas temporales, catálogo inventado y red caída. */
@Singleton
@Component(modules = [FakeDataModule::class, UseCaseModule::class, TestNetworkModule::class, StringsModule::class, DesktopModule::class, NearbyModule::class, ImageShareModule::class])
interface DemoComponent : DesktopGraph

/** Carátulas e imágenes inventadas: degradados con el título, guardadas como PNG para usarlas con file://. */
object DemoImages {
    private val dir: File by lazy { File(System.getProperty("java.io.tmpdir"), "bambi-demo-img").also { it.mkdirs() } }

    fun make(name: String, w: Int, h: Int, hue: Float): String {
        val f = File(dir, "$name-$w.png")
        if (!f.exists()) {
            val surface = Surface.makeRasterN32Premul(w, h)
            val c = surface.canvas
            fun col(h2: Float, v: Float) = Color.makeRGB(
                (java.awt.Color.HSBtoRGB((h2 % 360f) / 360f, 0.55f, v) shr 16) and 255,
                (java.awt.Color.HSBtoRGB((h2 % 360f) / 360f, 0.55f, v) shr 8) and 255,
                java.awt.Color.HSBtoRGB((h2 % 360f) / 360f, 0.55f, v) and 255,
            )
            val p = Paint().apply {
                shader = Shader.makeLinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(col(hue, 0.8f), col(hue + 40, 0.25f)))
            }
            c.drawRect(Rect.makeWH(w.toFloat(), h.toFloat()), p)
            val font = Font(null, w / 9f)
            val tp = Paint().apply { color = Color.WHITE }
            name.replace('-', ' ').split(' ').chunked(2).forEachIndexed { i, line ->
                c.drawString(line.joinToString(" "), w * 0.08f, h * 0.4f + i * w / 8f, font, tp)
            }
            f.writeBytes(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        return "file://" + f.path
    }
}

@Singleton
class FakeCatalog @Inject constructor() : CatalogRepository {
    private fun item(i: Int, type: MediaType, title: String, hue: Float) = CatalogItem(
        id = "$i", imdbId = "tt000000$i", type = type, title = title,
        overview = "Una historia inventada para probar la pantalla: $title. Personajes, escenas y giros que no existen.",
        posterUrl = DemoImages.make(title.replace(' ', '-'), 300, 450, hue),
        backdropUrl = DemoImages.make(title.replace(' ', '-') + "-fondo", 1280, 720, hue),
        year = 2015 + i % 10, rating = 6.5f + (i % 30) / 10f, genres = listOf("Drama", "Aventura"),
    )

    private val movies = listOf("Faro del Norte", "La Última Marea", "Cielo de Ceniza", "Mapa de Arena", "Voces del Valle", "El Gran Silencio", "Noche Eléctrica", "Puerto Fantasma")
        .mapIndexed { i, t -> item(i + 1, MediaType.MOVIE, t, i * 45f) }
    private val shows = listOf("Cartas al Mar", "Los Hijos del Humo", "Distrito Cero", "Casa de Cristal", "Ruta Treinta", "Madrugada Azul", "El Taller", "Isla Quieta")
        .mapIndexed { i, t -> item(i + 20, MediaType.TV, t, 20f + i * 40f) }

    private fun rows(filter: HomeFilter): List<CatalogRow> {
        val pool = when (filter) { HomeFilter.MOVIES -> movies; HomeFilter.TV -> shows; else -> movies + shows }
        return listOf(
            CatalogRow("trending", "Tendencias", pool.shuffled(java.util.Random(1))),
            CatalogRow("top10", "Top 10 hoy", pool.take(8).reversed(), RowStyle.TOP10),
            CatalogRow("acclaimed", "Aclamadas por la crítica", pool.drop(3) + pool.take(3)),
            CatalogRow("new", "Novedades", pool.shuffled(java.util.Random(7))),
        )
    }

    override suspend fun getHome(filter: HomeFilter, maxItems: Int) = rows(filter)
    override suspend fun getFeatured(filter: HomeFilter) = (if (filter == HomeFilter.TV) shows else movies).take(3).map {
        FeaturedItem(it, FeaturedBadge.POPULAR, null, "Drama", "1 h 55 min", "12", null)
    }
    override fun invalidateHome() = Unit
    override suspend fun getCategoryRows(category: Category, filter: HomeFilter) = rows(filter).take(2)
    override suspend fun trending() = movies + shows
    override suspend fun search(query: String) = (movies + shows).filter { it.title.contains(query, ignoreCase = true) }
    override suspend fun getDetails(item: CatalogItem) = CatalogDetails(
        item = item, runtimeMinutes = 118, genres = item.genres, tagline = "Lo que no se ve también cuenta",
        seasons = if (item.type == MediaType.TV) listOf(Season(1, "Temporada 1", 6), Season(2, "Temporada 2", 8)) else emptyList(),
        cast = listOf("Marta Ibarra", "Pablo Cárdenas", "Lucía Venegas", "Iván Ortuño").mapIndexed { i, n ->
            Person(i + 1, n, "Personaje ${i + 1}", DemoImages.make(n.replace(' ', '-'), 200, 200, i * 70f))
        },
        directors = listOf(Person(90, "Elena Quiroga", "Dirección")),
    )
    override suspend fun getItem(type: MediaType, id: String) = (movies + shows).firstOrNull { it.id == id }
    override suspend fun getCollection(id: Int) = CollectionDetails(id, "Saga inventada", "", null, movies.take(3))
    override suspend fun getPerson(id: Int) = PersonDetails(
        Person(id, "Marta Ibarra", "Actriz"), "Biografía inventada.", "Acting", "1980-01-01", "Madrid", movies.take(4),
    )
    override suspend fun whatToWatch(pick: WatchPick, listed: Set<String>, seen: (CatalogItem) -> Boolean) = (movies + shows).filterNot(seen).take(6)
    override suspend fun playbackInfo(type: MediaType, id: String, season: Int?, episode: Int?) =
        PlaybackInfo(overview = "Resumen inventado de lo que se está viendo, para comprobar cómo queda en pausa.", creditScene = CreditScene.AFTER)
    override suspend fun getShowAiring(id: String): ShowAiring? = null
    override suspend fun getEpisodes(item: CatalogItem, season: Int) = (1..6).map {
        Episode(season, it, "Episodio $it", "Resumen inventado del episodio $it.", item.backdropUrl, 45, "2024-0$it-01")
    }
    /** Con -PdevMedia=<carpeta> la fuente de mentira reproduce ep1.mkv / ep2.mkv locales (dos audios, un subtítulo incrustado). */
    override fun getStreams(item: CatalogItem, episode: Episode?): Flow<StreamResults> {
        val dir = System.getProperty("bambi.devMedia")
        if (dir == null) return demoStreams()
        val ep = if ((episode?.number ?: 1) >= 2) 2 else 1
        return flowOf(StreamResults(listOf(src("dev$ep", "Cartas.1080p.WEB.x264-DEMO", Quality.FHD_1080, HdrType.SDR, 900_000_000, 50, true).copy(directUrl = "$dir/ep$ep.mkv", fileName = "ep$ep.mkv"))))
    }

    private fun demoStreams(): Flow<StreamResults> = flowOf(
        StreamResults(
            listOf(
                src("1", "Faro.2160p.UHD.BluRay.REMUX.HDR10.HEVC-GRUPO", Quality.UHD_2160, HdrType.HDR10, 58_000_000_000, 120, true),
                src("2", "Faro.2160p.WEB-DL.DV.HEVC-OTRO", Quality.UHD_2160, HdrType.DOLBY_VISION, 22_000_000_000, 80, true),
                src("3", "Faro.1080p.BluRay.x264-TEST", Quality.FHD_1080, HdrType.SDR, 9_000_000_000, 300, false),
                src("4", "Faro.720p.WEB.x264-DEMO", Quality.HD_720, HdrType.SDR, 2_500_000_000, 45, false),
            ),
        ),
    )

    private fun src(id: String, title: String, q: Quality, h: HdrType, size: Long, seeders: Int, cached: Boolean) = StreamSource(
        id = id, title = title, infoHash = "a".repeat(40 - id.length) + id, fileIdx = null, magnet = "magnet:?xt=urn:btih:demo$id",
        quality = q, hdrType = h, sizeBytes = size, seeders = seeders, isCached = cached, provider = "Demo",
    )
}

/** «Tu año en Bambi» inventado. */
class FakeYearReview @Inject constructor(private val catalog: CatalogRepository) : com.shieldstream.tv.domain.YearReviewRepository {
    override suspend fun load(year: Int): YearReview {
        val movie = catalog.getItem(MediaType.MOVIE, "1")!!
        val shows = listOf("20", "21", "22").map { catalog.getItem(MediaType.TV, it)!! }
        return YearReview(
            stats = YearStats(
                year = year, minutes = 14_300, movies = 41, episodes = 212, shows = 9, activeDays = 148, streakDays = 12,
                busiestDay = java.util.GregorianCalendar(year, 2, 14, 22, 0).timeInMillis, busiestDayPlays = 6, busiestDayMinutes = 310,
                months = listOf(1200, 900, 1700, 1100, 800, 600, 500, 700, 1300, 1600, 1900, 2000), moment = DayMoment.EVENING, titles = emptyList(),
            ),
            show = YearTitle(shows[0], null, 2_400, 48),
            otherShows = shows.drop(1).map { YearTitle(it, null, 900, 20) },
            movie = YearTitle(movie, null, 236, 2),
            genres = listOf(YearGenre("Drama", 6_000), YearGenre("Aventura", 3_000), YearGenre("Comedia", 1_500)),
            person = YearPerson(Person(1, "Marta Ibarra", "Actriz", DemoImages.make("Marta-Ibarra", 200, 200, 0f)), listOf(movie) + shows),
            posters = (shows + movie).mapNotNull { it.posterUrl },
        )
    }
}

/** Subtítulos de mentira: un SRT local (ext.srt de la carpeta -PdevMedia) para probar el panel sin red. */
class FakeSubtitles @Inject constructor() : com.shieldstream.tv.domain.SubtitleRepository {
    override suspend fun search(query: com.shieldstream.tv.model.SubtitleQuery): List<com.shieldstream.tv.model.ExternalSubtitle> =
        if (System.getProperty("bambi.devMedia") == null) emptyList()
        else listOf(
            com.shieldstream.tv.model.ExternalSubtitle("demo", "1", "Cartas.al.Mar.S01E01.WEB", query.language, false, "demo://1", 0.9f),
            com.shieldstream.tv.model.ExternalSubtitle("demo", "2", "Cartas.al.Mar.S01E01.HDTV", query.language, true, "demo://2", 0.5f),
        )

    override suspend fun download(subtitle: com.shieldstream.tv.model.ExternalSubtitle, query: com.shieldstream.tv.model.SubtitleQuery) =
        com.shieldstream.tv.model.SubtitleFile("${System.getProperty("bambi.devMedia")}/ext.srt", "application/x-subrip", subtitle.language, "Español · ${subtitle.id}")
}
