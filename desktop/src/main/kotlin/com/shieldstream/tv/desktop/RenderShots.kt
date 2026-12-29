package com.shieldstream.tv.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Quality
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Capturas de las pantallas sin ventana ni red, con datos de prueba (tarea :desktop:renderShots). */
@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "build/shots" }).apply { mkdirs() }
    val config = ConfigStore(File(out, "config.json")).apply {
        save(DesktopConfig(tmdbKey = "demo", debrid = DebridService.REAL_DEBRID.name, debridKey = "demo"))
    }
    Art.dir = File(out, "art").apply { mkdirs() }
    val repository = FakeRepository()
    modernShots(out, config, repository)
    // Perfiles de prueba, como recién migrados (Principal) y con los de la Fase 1: PIN, infantil y temas.
    val profiles = ProfileStore(File(out, "perfiles").apply { deleteRecursively() }).apply {
        save(profiles.single().copy(name = "Gonza", image = "${BundledImages.ANDROID_ASSET}profile_icons_bambi/05_palomitas.webp").withPin("1234"))
        save(DesktopProfile(name = "Peque", avatar = 7, kids = true, theme = com.shieldstream.tv.model.ProfileTheme.ROSE.name,
            image = "${BundledImages.ANDROID_ASSET}profile_icons_bambi/06_jugando.webp"))
        save(DesktopProfile(name = "Invitado", avatar = 1, theme = com.shieldstream.tv.model.ProfileTheme.OCEAN.name))
    }
    val profile = profiles.profiles.first()
    profiles.library(profile).apply {
        if (progress.isEmpty()) {
            record(SavedProgress(SavedItem.of(FakeRepository.movie), positionSec = 2400.0, durationSec = 7680.0, updatedAt = 2))
            record(SavedProgress(SavedItem.of(FakeRepository.show), season = 1, episode = 3, positionSec = 900.0, durationSec = 3100.0, updatedAt = 1))
        }
    }
    val shots = listOf(
        "perfiles" to null,
        "home" to Screen.Home,
        "movie" to Screen.Details(FakeRepository.movie),
        "series" to Screen.Details(FakeRepository.show),
        "milista" to Screen.MyList,
        "settings" to Screen.Settings,
    )
    // La intro: unos fotogramas (a 60 por segundo, como en pantalla) en distintos momentos.
    for ((name, ms) in listOf("intro-1" to 900L, "intro-2" to 2_200L, "intro-3" to 3_600L, "intro-4" to 6_600L)) {
        val scene = ImageComposeScene(width = 1440, height = 880, density = Density(1f)) {
            IntroScreen(onStartPreload = {}, awaitReady = { true }, onFinished = {}, fadeFromBlack = false)
        }
        var t = 0L
        while (t < ms * 1_000_000L) {
            scene.render(t)
            t += 16_666_667L
        }
        File(out, "$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("captura: $name.png")
    }
    // Fase 1: inicio con el tema de otro perfil, editor de perfil y PIN.
    fun shot(name: String, height: Int = 880, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(width = 1440, height = height, density = Density(1f)) { BambiTheme { content() } }
        var time = 0L
        repeat(12) { scene.render(time); time += 250_000_000L }
        File(out, "$name.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("captura: $name.png")
    }
    val ocean = profiles.profiles.first { it.name == "Invitado" }
    shot("home-oceano") { BambiApp(repository, config, profiles, Navigator(Screen.Home), Session(ocean)) }
    shot("perfil-editor") {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            ProfileEditor(profiles.profiles.first { it.kids }, isNew = false, canDelete = true, onSave = {}, onDelete = {}, onCancel = {})
        }
    }
    shot("perfil-pin") {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            PinDialog("Gonza", "Introduce el PIN para entrar.", check = { false }, onSuccess = {}, onCancel = {})
        }
    }
    // Lo del foro: listas, Inicio a medida, ficha de un actor, Estrenos y Ajustes → Inicio.
    profiles.library(profile).apply {
        if (lists.isEmpty()) {
            val family = createList("Para ver en familia", first = FakeRepository.movie.copy(id = "f1", title = "Familia 1"))
            (2..6).forEach { toggleInList(family.id, FakeRepository.movie.copy(id = "f$it", title = "Familia $it")) }
            saveTraktList("/lists/1", "Lo mejor del terror", "juan", (1..7).map { FakeRepository.movie.copy(id = "tr$it", title = "Terror $it") })
        }
        // Un episodio de la temporada 2 ya visto: Estrenos cuenta solo los que faltan.
        record(SavedProgress(SavedItem.of(FakeRepository.show), season = 2, episode = 1, positionSec = 3000.0, durationSec = 3000.0, updatedAt = 3, finished = true))
    }
    val shaped = profiles.profiles.first().let { p ->
        val lists = profiles.library(p).lists
        p.copy(homeLayout = HomeLayout(billboard = HomeLayout.NONE, hidden = setOf(HomeLayout.PLAY_SOMETHING, HomeLayout.TRAKT)).move(HomeLayout.listRow(lists.first().id), -1, HomeLayout.available(listOf("Películas en tendencia"), lists)))
    }
    profiles.save(shaped)
    val forum = listOf(
        "foro-ficha" to Screen.Details(FakeRepository.movie),
        "foro-serie" to Screen.Details(FakeRepository.show),
        "foro-actor" to Screen.Person(CastMember("Actriz o actor 1", "Personaje 1", null, id = 1)),
        "foro-estrenos" to Screen.Releases,
        "foro-listas" to Screen.MyList,
        "foro-inicio-a-medida" to Screen.Home,
    )
    for ((name, screen) in forum) {
        val navigator = Navigator(Screen.Home).apply { if (screen != Screen.Home) open(screen) }
        shot(name) { BambiApp(repository, config, profiles, navigator, Session(profiles.profiles.first())) }
    }
    // Panel de fuentes rediseñado.
    DetailsTourHook.openSources = true
    shot("foro-fuentes") { BambiApp(repository, config, profiles, Navigator(Screen.Home).apply { open(Screen.Details(FakeRepository.movie)) }, Session(profiles.profiles.first())) }
    DetailsTourHook.openSources = false
    for ((name, tab) in listOf("foro-ajustes-inicio" to SettingsTab.HOME, "foro-ajustes-claves" to SettingsTab.ACCOUNT)) {
        SettingsTourHook.tab = tab
        shot(name, height = 1300) { BambiApp(repository, config, profiles, Navigator(Screen.Settings), Session(profiles.profiles.first())) }
        SettingsTourHook.tab = null
    }
    profiles.save(profiles.profiles.first().copy(homeLayout = HomeLayout()))
    for ((name, screen) in shots) {
        val navigator = Navigator(Screen.Home).apply { if (screen != null && screen != Screen.Home) open(screen) }
        val session = Session(if (screen == null) null else profile)
        // Ajustes, más alto: para que se vea también la parte de mpv.
        val scene = ImageComposeScene(width = 1440, height = if (name == "settings") 1400 else 880, density = Density(1f)) {
            BambiApp(repository, config, profiles, navigator, session)
        }
        var time = 0L
        repeat(12) {
            scene.render(time)
            time += 250_000_000L
        }
        val image = scene.render(time)
        File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("captura: $name.png")
    }
}

/** Lo de la 1.0.13: los cuatro temas y las pantallas nuevas, con imágenes inventadas. */
@OptIn(ExperimentalComposeUiApi::class)
private fun modernShots(out: File, config: ConfigStore, repository: FakeRepository) {
    val profiles = ProfileStore(File(out, "perfiles-nuevos").apply { deleteRecursively() }).apply { save(profiles.single().copy(name = "Gonza")) }
    val library = profiles.library(profiles.profiles.first())
    val now = System.currentTimeMillis()
    fun saved(item: CatalogItem, season: Int? = null, episode: Int? = null, at: Double, of: Double, days: Int, finished: Boolean = false) =
        library.record(SavedProgress(SavedItem.of(item), season = season, episode = episode, positionSec = at, durationSec = of, updatedAt = now - days * 86_400_000L, finished = finished))
    (1..9).forEach { saved(FakeRepository.show(20 + it % 3), 1, it, 3_000.0, 3_000.0, it * 3, finished = true) }
    (1..5).forEach { saved(FakeRepository.movie(30 + it), at = 7_000.0, of = 7_000.0, days = it * 9, finished = true) }
    saved(FakeRepository.movie(1), at = 2_400.0, of = 7_680.0, days = 0)
    saved(FakeRepository.show(2), 1, 3, 900.0, 3_100.0, 1)
    val downloads = DownloadManager(config, File(out, "bajadas").apply { mkdirs() }, SecretStore(File(out, "bajadas/secrets.dat")))
    fun shot(name: String, skin: com.shieldstream.tv.model.AppSkin = com.shieldstream.tv.model.AppSkin.BAMBI, height: Int = 880, width: Int = 1600, wait: Int = 16, screen: Screen = Screen.Home, act: (ImageComposeScene, () -> Unit) -> Unit = { _, _ -> }) {
        config.save(config.current.copy(skin = skin.name, mdbListKey = ""))
        val navigator = Navigator(Screen.Home).apply { if (screen != Screen.Home) open(screen) }
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            BambiApp(repository, config, profiles, navigator, Session(profiles.profiles.first()), downloads = downloads)
        }
        var time = 0L
        val run = { repeat(wait) { scene.render(time); time += 200_000_000L; Thread.sleep(70) } }
        run()
        act(scene, run)
        File(out, "$name.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("captura: $name.png")
    }
    com.shieldstream.tv.model.AppSkin.entries.forEach { skin ->
        shot("n-inicio-${skin.name.lowercase()}", skin)
        shot("n-peli-${skin.name.lowercase()}", skin, screen = Screen.Details(FakeRepository.movie(1)))
    }
    shot("n-inicio-alto", height = 2200)
    shot("n-inicio-pequeno", com.shieldstream.tv.model.AppSkin.GLASS, height = 640, width = 1020)
    // Arrastrar la portada: a medias, ya en la siguiente y, con un clic que apenas se mueve, su ficha.
    fun pointer(scene: ImageComposeScene, type: androidx.compose.ui.input.pointer.PointerEventType, x: Float, at: Long) =
        scene.sendPointerEvent(type, androidx.compose.ui.geometry.Offset(x, 400f), timeMillis = at, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = type != androidx.compose.ui.input.pointer.PointerEventType.Release), button = androidx.compose.ui.input.pointer.PointerButton.Primary)
    fun drag(to: Float, release: Boolean): (ImageComposeScene, () -> Unit) -> Unit = { scene, run ->
        pointer(scene, androidx.compose.ui.input.pointer.PointerEventType.Press, 1_100f, 0)
        for (i in 1..10) pointer(scene, androidx.compose.ui.input.pointer.PointerEventType.Move, 1_100f + (to - 1_100f) * i / 10, i * 30L)
        if (release) pointer(scene, androidx.compose.ui.input.pointer.PointerEventType.Release, to, 400)
        run()
    }
    shot("n-portada-arrastre", act = drag(500f, release = false))
    shot("n-portada-siguiente", act = drag(500f, release = true))
    shot("n-portada-clic", act = drag(1_097f, release = true))
    // Las secciones del menú de arriba, que tienen que ser las de la tele.
    (listOf(2, 5, 21).map { FakeRepository.show(it) } + (3..8).map { FakeRepository.movie(it) }).forEach { library.toggleMyList(it) }
    library.createList("Para el finde")
    library.lists.firstOrNull()?.let { l -> (40..43).forEach { library.toggleInList(l.id, FakeRepository.movie(it)) } }
    listOf("dune", "los mi").forEach { library.rememberSearch(it) }
    for (skin in listOf(com.shieldstream.tv.model.AppSkin.BAMBI, com.shieldstream.tv.model.AppSkin.GLASS, com.shieldstream.tv.model.AppSkin.CLASSIC)) {
        val s = skin.name.lowercase()
        shot("n-episodios-$s", skin, wait = 24, screen = Screen.Releases)
        shot("n-milista-$s", skin, screen = Screen.MyList)
        shot("n-buscar-$s", skin, screen = Screen.Search)
    }
    shot("n-serie", height = 1500, screen = Screen.Details(FakeRepository.show(2)))
    shot("n-serie-clasico", com.shieldstream.tv.model.AppSkin.CLASSIC, height = 1500, screen = Screen.Details(FakeRepository.show(2)))
    DetailsTourHook.openSources = true
    shot("n-fuentes", screen = Screen.Details(FakeRepository.movie(1)))
    shot("n-fuentes-clasico", com.shieldstream.tv.model.AppSkin.CLASSIC, screen = Screen.Details(FakeRepository.movie(1)))
    DetailsTourHook.openSources = false
    shot("n-que-vemos", screen = Screen.WhatToWatch)
    shot("n-tu-anio", screen = Screen.Year(java.time.LocalDate.now().year), wait = 24)
    shot("n-categoria", screen = Screen.CategoryRows(com.shieldstream.tv.model.Category.entries.first()))
    shot("n-descargas", screen = Screen.Downloads)
    for (tab in SettingsTab.entries) {
        SettingsTourHook.tab = tab
        shot("n-ajustes-${tab.name.lowercase()}", wait = 8, screen = Screen.Settings) { scene, run ->
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.geometry.Offset(900f, 180f))
            run()
        }
    }
    fun click(x: Float, y: Float): (ImageComposeScene, () -> Unit) -> Unit = { scene, run ->
        val at = androidx.compose.ui.geometry.Offset(x, y)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at)
        run()
    }
    SettingsTourHook.tab = SettingsTab.LOOK
    shot("n-panel-tema", com.shieldstream.tv.model.AppSkin.GLASS, wait = 8, screen = Screen.Settings, act = click(900f, 170f))
    SettingsTourHook.tab = SettingsTab.ACCOUNT
    shot("n-panel-clave", wait = 8, screen = Screen.Settings, act = click(900f, 265f))
    SettingsTourHook.tab = SettingsTab.HOME
    shot("n-panel-filas", wait = 8, screen = Screen.Settings, act = click(900f, 235f))
    SettingsTourHook.tab = null
    config.save(config.current.copy(skin = com.shieldstream.tv.model.AppSkin.BAMBI.name))
}

/** Imágenes inventadas para las capturas: fondos, carátulas y logos. */
internal object Art {
    lateinit var dir: File

    private fun image(name: String, w: Int, h: Int, alpha: Boolean = false, draw: java.awt.Graphics2D.() -> Unit): String {
        val file = File(dir, name)
        if (!file.exists()) {
            val image = java.awt.image.BufferedImage(w, h, if (alpha) java.awt.image.BufferedImage.TYPE_INT_ARGB else java.awt.image.BufferedImage.TYPE_INT_RGB)
            image.createGraphics().apply {
                setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
                draw()
                dispose()
            }
            javax.imageio.ImageIO.write(image, "png", file)
        }
        return file.toURI().toString()
    }

    private fun scene(g: java.awt.Graphics2D, n: Int, w: Int, h: Int) {
        val hue = (n * 0.137f) % 1f
        g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color.getHSBColor(hue, 0.55f, 0.85f), 0f, h.toFloat(), java.awt.Color.getHSBColor((hue + 0.12f) % 1f, 0.7f, 0.25f))
        g.fillRect(0, 0, w, h)
        g.color = java.awt.Color(255, 240, 200, 200)
        g.fillOval((w * (0.55 + (n % 4) * 0.08)).toInt(), h / 7, h / 4, h / 4)
        for (layer in 0..2) {
            g.color = java.awt.Color.getHSBColor(hue, 0.6f, 0.34f - layer * 0.1f)
            val hill = java.awt.Polygon().apply { addPoint(0, h) }
            for (x in 0..w step 20) hill.addPoint(x, (h * (0.55 + layer * 0.13) + Math.sin(x * 0.006 * (layer + 1) + n) * h * 0.07).toInt())
            hill.addPoint(w, h)
            g.fillPolygon(hill)
        }
    }

    fun backdrop(n: Int) = image("fondo-$n.png", 1280, 720) { scene(this, n, 1280, 720) }

    fun poster(n: Int, title: String) = image("cartel-$n.png", 400, 600) {
        scene(this, n, 400, 600)
        color = java.awt.Color.WHITE
        font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 44)
        title.uppercase().split(' ').forEachIndexed { i, word -> drawString(word, 28, 440 + i * 48) }
    }

    fun logo(n: Int, title: String) = image("logo-$n.png", 640, 200, alpha = true) {
        color = java.awt.Color.WHITE
        font = java.awt.Font(java.awt.Font.SERIF, java.awt.Font.BOLD, 84)
        val scale = minOf(1.0, 620.0 / fontMetrics.stringWidth(title.uppercase()))
        scale(scale, scale)
        drawString(title.uppercase(), 4, 130)
    }
}

internal class FakeRepository : DesktopRepository {
    override suspend fun facts(item: CatalogItem) = item.id.toIntOrNull()?.let { n ->
        com.shieldstream.tv.model.TitleFacts(listOf("Todos", "7+", "12+", "16+", "18+")[n % 5], if (item.type == MediaType.TV) "${n % 6 + 1} temporadas" else "1 h ${10 + n % 45} min", listOf("Aventuras", "Drama", "Misterio").drop(n % 2), Art.logo(n, item.title))
    }

    override suspend fun similar(item: CatalogItem, kids: Boolean) = (50..60).map { if (it % 2 == 0) movie(it) else show(it) }

    override suspend fun picks(pick: com.shieldstream.tv.model.WatchPick, listed: Set<String>, seen: (CatalogItem) -> Boolean) = (60..64).map { movie(it) }

    override suspend fun yearDetail(type: MediaType, id: String) = id.toIntOrNull()?.let { n ->
        YearDetail(if (type == MediaType.TV) show(n) else movie(n), Art.logo(n, if (type == MediaType.TV) show(n).title else movie(n).title), listOf("Drama", "Aventuras", "Ciencia ficción").drop(n % 2), emptyList())
    }

    override suspend fun categoryRows(category: com.shieldstream.tv.model.Category, catalog: Catalog) = listOf(HomeRow("Populares", (70..80).map { movie(it) }), HomeRow("Series", (81..90).map { show(it) }))

    override suspend fun homeRows(catalog: Catalog, kids: Boolean) = listOf(
        HomeRow("Películas en tendencia", (1..12).map { movie(it) }),
        HomeRow("Series en tendencia", (13..24).map { show(it) }),
        HomeRow("Populares en Bambi", (30..42).map { movie(it) }),
        HomeRow("Series populares", (43..54).map { show(it) }),
    )

    override suspend fun search(query: String, kids: Boolean) = emptyList<CatalogItem>()

    override suspend fun details(item: CatalogItem) = TitleDetails(
        item = item,
        tagline = "Una frase de lema de ejemplo.",
        runtimeMinutes = if (item.type == MediaType.MOVIE) 128 else 52,
        genres = listOf("Drama", "Ciencia ficción"),
        seasons = if (item.type == MediaType.TV) (1..3).map { SeasonInfo(it, "Temporada $it", 8, "202$it-0${it + 2}-1$it") } else emptyList(),
        ageRating = "13",
        cast = (1..8).map { CastMember("Actriz o actor $it", "Personaje $it", null, id = it) },
        releaseDate = if (item.type == MediaType.MOVIE) "2026-03-14" else "2021-03-11",
        imdbRating = "8.1",
        logoUrl = item.id.toIntOrNull()?.let { Art.logo(it, item.title) },
        ratings = com.shieldstream.tv.model.ExternalRatings(imdb = 8.1f, rottenTomatoes = 91, metacritic = 78, letterboxd = 4.1f),
        creditScene = com.shieldstream.tv.model.CreditScene.entries.first().takeIf { item.type == MediaType.MOVIE },
        madeBy = "Una directora cualquiera",
        nextEpisode = Episode(season = 3, number = 9, title = "El que viene", overview = "", stillUrl = null, runtimeMinutes = 50, airDate = java.time.LocalDate.now().plusDays(3).toString()).takeIf { item.type == MediaType.TV },
        trailerKey = "demo",
        saga = if (item.type == MediaType.MOVIE) HomeRow("Saga de prueba", (1..4).map { movie.copy(id = "saga$it", title = "Parte $it") }) else null,
    )

    override suspend fun person(id: Int) = PersonDetails(
        id = id,
        name = "Actriz o actor $id",
        photoUrl = null,
        biography = "Biografía de ejemplo: nació en una ciudad cualquiera y empezó en el teatro antes de dar el salto al cine, " +
            "donde ha trabajado en dramas, comedias y alguna saga de ciencia ficción.",
        knownFor = "Interpretación",
        birthday = "1980-05-21",
        placeOfBirth = "Madrid, España",
        credits = (1..14).map { if (it % 3 == 0) show.copy(id = "ps$it", title = "Serie $it") else movie.copy(id = "pm$it", title = "Película $it") },
    )

    override suspend fun airingEpisodes(show: CatalogItem): List<ReleaseEpisode> {
        val today = java.time.LocalDate.now()
        return (1..5).map { ReleaseEpisode(show, 2, it, "Episodio $it", today.minusDays(14L - it * 4)) }
    }

    override suspend fun top10(catalog: Catalog, kids: Boolean) = (90..99).map { movie(it) }

    override suspend fun episodes(item: CatalogItem, season: Int) = (1..6).map {
        Episode(season = season, number = it, title = "Episodio $it", overview = "Resumen del episodio $it de ejemplo, con un par de frases para ver cómo se corta el texto.", stillUrl = Art.backdrop(it + 7), runtimeMinutes = 52, airDate = "2026-0$season-1$it")
    }

    override fun sources(item: CatalogItem, episode: Episode?) = kotlinx.coroutines.flow.flowOf(SourcesState(listOf(
        DesktopSource("Pelicula.De.Prueba.2026.2160p.WEB-DL.DV.HDR.DDP5.1.Atmos.H.265", readableDetail("👤 120 💾 18.4 GB ⚙️ ThePirateBay"), Quality.UHD_2160, true, "https://example.com/1", "The Pirate Bay"),
        DesktopSource("Pelicula.De.Prueba.2026.1080p.WEB-DL.Castellano.AC3.5.1", readableDetail("👤 45 💾 4.1 GB ⚙️ MejorTorrent\n🇪🇸 / 🇬🇧"), Quality.FHD_1080, true, "https://example.com/2", "En castellano", spanish = true),
        DesktopSource("Pelicula.De.Prueba.2026.1080p.BluRay.x264", readableDetail("👤 12 💾 9.8 GB ⚙️ 1337x"), Quality.FHD_1080, false, "https://example.com/3", "Torrentio"),
        DesktopSource("Pelicula.De.Prueba.2026.720p.WEBRip", readableDetail("👤 3 💾 1.2 GB ⚙️ YTS"), Quality.HD_720, false, "https://example.com/4", "Torrentio"),
    ), pending = setOf("Comet"), unavailable = mapOf("Addon de Stremio" to "Sin fuentes para esto")))

    companion object {
        private val names = listOf("Marea alta", "El faro", "Norte", "Cielo roto", "La última isla", "Polvo", "Vértigo azul", "Los inviernos", "Bruma", "Sal", "Doce lunas", "Ceniza")
        private fun named(n: Int) = names[n % names.size]
        fun movie(n: Int) = movie.copy(id = "$n", title = named(n), posterUrl = Art.poster(n, named(n)), backdropUrl = Art.backdrop(n), rating = 6f + n % 4, year = 2015 + n % 12)
        fun show(n: Int) = movie(n).copy(type = MediaType.TV)

        val movie = CatalogItem(
            id = "demo-movie",
            imdbId = "tt0000001",
            type = MediaType.MOVIE,
            title = "Película de prueba",
            overview = "Sinopsis de ejemplo para la ficha de escritorio: una historia larga para ver cómo se reparte el texto en varias líneas sobre el fondo.",
            posterUrl = null,
            backdropUrl = null,
            year = 2026,
            rating = 7.8f,
        )
        val show = movie.copy(id = "demo-show", type = MediaType.TV, title = "Serie de prueba", year = 2025, rating = 8.4f)
    }
}
