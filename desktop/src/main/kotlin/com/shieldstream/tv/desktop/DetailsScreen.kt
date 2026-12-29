package com.shieldstream.tv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(
    repository: DesktopRepository,
    item: CatalogItem,
    library: LibraryStore,
    onPlay: (PlayRequest) -> Unit,
    trakt: TraktManager? = null,
    /** Abierta con «Reproducir» desde el Inicio: empieza sola en cuanto haya fuente. */
    autoPlayOnOpen: Boolean = false,
    showCast: Boolean = true,
    onOpen: (CatalogItem) -> Unit = {},
    onNotice: (String) -> Unit = {},
    service: String = "",
    keepChosenSource: Boolean = false,
    broken: BrokenSources = BrokenSources.default,
    /** Temporada con la que abrir (al pasar al siguiente episodio). */
    startSeason: Int? = null,
    /** Episodio con el que empezar (desde «Seguir viendo»). */
    startEpisode: Int? = null,
    autoNext: Boolean = true,
    matchRefresh: Boolean = false,
    /** Clic en alguien del reparto: su ficha con todo lo que ha hecho. */
    onPerson: (CastMember) -> Unit = {},
    /** «Solo en español» (guardado en Ajustes): también para «Reproducir» y el siguiente episodio. */
    spanishOnly: Boolean = false,
    onSpanishOnly: (Boolean) -> Unit = {},
    downloads: DownloadManager? = null,
    kids: Boolean = false,
    /** Difumina la imagen de los capítulos sin ver. */
    hideSpoilers: Boolean = false,
    /** Segundos que se retrocede al reanudar. */
    resumeRewind: Int = 0,
    /** Seguir la serie con la misma release si está lista. */
    sameSource: Boolean = false,
) {
    val details by produceState<Load<TitleDetails>>(Load.Loading, item) { value = load { repository.details(item) } }
    val info = (details as? Load.Ok)?.value
    val full = info?.item ?: item
    val isShow = item.type == MediaType.TV

    var season by remember(item) { mutableStateOf(startSeason) }
    LaunchedEffect(info) { if (season == null) season = info?.seasons?.firstOrNull()?.number }
    var episode by remember(item) { mutableStateOf<Episode?>(null) }
    val episodes by produceState<Load<List<Episode>>>(Load.Loading, full.id, season) {
        val s = season ?: return@produceState
        value = Load.Loading
        value = load { repository.episodes(full, s) }
    }
    val wantSources = if (isShow) episode != null else info != null || details is Load.Failed
    val sources by produceState<Load<SourcesState>?>(null, full.id, episode, wantSources) {
        if (!wantSources) {
            value = null
            return@produceState
        }
        value = Load.Loading
        runCatching { repository.sources(full, episode).collect { value = Load.Ok(it) } }
            .onFailure { value = Load.Failed(it.message ?: "No se pudieron buscar fuentes") }
    }
    val label = episode?.let { "${full.title} · T${it.season} E${it.number}" } ?: full.title
    // «Desde el principio» ignora por dónde ibas (solo para la próxima reproducción).
    var fromStart by remember(item) { mutableStateOf(false) }
    fun request(source: DesktopSource, rest: List<DesktopSource> = emptyList()): PlayRequest {
        val saved = library.progressFor(full, episode?.season, episode?.number)?.takeIf { it.resumable && !fromStart }
        fromStart = false
        val tracks = library.tracksFor(full)
        return PlayRequest(
            source, full, episode, label, saved?.positionSec?.let { (it - resumeRewind).coerceAtLeast(0.0) } ?: 0.0,
            alternatives = rest,
            service = service,
            audioLang = tracks?.audioLang,
            subLang = tracks?.subLang,
            autoNext = isShow && autoNext,
            matchRefresh = matchRefresh,
            next = episode?.let { now -> (episodes as? Load.Ok)?.value?.firstOrNull { it.season == now.season && it.number == now.number + 1 && !it.isUpcoming() } },
            info = info?.let { i ->
                com.shieldstream.tv.model.PlaybackInfo(i.logoUrl, episode?.overview?.ifBlank { null } ?: i.item.overview, i.creditScene)
            },
        )
    }
    // Probar fuentes en orden hasta que una dé vídeo (o solo la elegida, si así está en Ajustes).
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var trying by remember(item) { mutableStateOf<String?>(null) }
    // Panel de fuentes: se abre con el botón «Fuentes» (como en la tele), no siempre a la vista.
    var showSources by remember(item) { mutableStateOf(DetailsTourHook.openSources) }
    // La misma lista, para elegir qué descargar.
    var picking by remember(item) { mutableStateOf(false) }
    fun play(all: List<DesktopSource>) {
        val candidates = if (spanishOnly) all.filter { it.spanish } else all
        if (spanishOnly && candidates.isEmpty() && all.isNotEmpty()) {
            onNotice("No hay fuentes en español para esto. Quita «Solo en español» en Fuentes para ver las demás.")
            showSources = true
            return
        }
        if (trying != null || candidates.isEmpty()) return
        trying = "Preparando…"
        scope.launch {
            when (val pick = pickPlayable(candidates, service, onTrying = { trying = "Probando ${it.quality.label} · ${it.section}…" })) {
                is Pick.Ready -> {
                    pick.source.stream?.takeIf { isShow }?.let { library.saveRelease(full, com.shieldstream.tv.model.SourceMemory.signature(it)) }
                    val segments = if (isShow) runCatching { repository.skipSegments(full, episode) }.getOrNull() else null
                    onPlay(request(pick.source, pick.rest).copy(segments = segments))
                }
                is Pick.Failed -> onNotice(pick.message)
            }
            trying = null
        }
    }
    // El episodio que toca: el primero sin terminar de la temporada (o el primero).
    fun nextEpisode(): Episode? {
        val list = (episodes as? Load.Ok)?.value.orEmpty()
        return list.firstOrNull { !it.isUpcoming() && library.progressFor(full, it.season, it.number)?.finished != true } ?: list.firstOrNull()
    }
    // «Reproducir»: la primera fuente (en caché y con mejor calidad) en cuanto estén cargadas.
    var autoPlay by remember(item) { mutableStateOf(autoPlayOnOpen) }
    LaunchedEffect(autoPlay, episodes) {
        if (!autoPlay || !isShow || episode != null) return@LaunchedEffect
        val list = (episodes as? Load.Ok)?.value ?: return@LaunchedEffect
        // Desde «Seguir viendo»: justo ese episodio (aunque haya otros sin ver antes).
        list.firstOrNull { startEpisode != null && it.season == startSeason && it.number == startEpisode }?.let {
            episode = it
            return@LaunchedEffect
        }
        val pending = list.firstOrNull { !it.isUpcoming() && library.progressFor(full, it.season, it.number)?.finished != true }
        // Temporada terminada: se sigue con la primera de la siguiente.
        val nextSeason = info?.seasons?.map { it.number }?.filter { it > (season ?: 0) }?.minOrNull()
        if (pending == null && nextSeason != null) season = nextSeason else episode = pending ?: list.firstOrNull()
    }
    LaunchedEffect(autoPlay, episode, info) {
        // Lo descargado se pone desde el disco, sin esperar a las fuentes.
        if (!autoPlay || (isShow && episode == null) || (!isShow && info == null && details !is Load.Failed)) return@LaunchedEffect
        val file = downloads?.fileFor(full, episode?.season, episode?.number) ?: return@LaunchedEffect
        autoPlay = false
        val d = downloads.of(full, episode?.season, episode?.number)!!
        val segments = if (isShow) runCatching { repository.skipSegments(full, episode) }.getOrNull() else null
        onPlay(request(DesktopSource(d.source, "Descarga", com.shieldstream.tv.model.Quality.entries.firstOrNull { it.label == d.quality } ?: com.shieldstream.tv.model.Quality.UNKNOWN, cached = true, url = file.path)).copy(segments = segments))
    }
    LaunchedEffect(sources, autoPlay) {
        val state = (sources as? Load.Ok)?.value ?: return@LaunchedEffect
        // Se espera a que respondan todos los buscadores para elegir la mejor.
        if (state.pending.isNotEmpty() && state.sources.none { it.cached && (!spanishOnly || it.spanish) }) return@LaunchedEffect
        val list = state.sources
        if (autoPlay) {
            autoPlay = false
            val usable = list.filterNot { broken.isBroken(it.title) }
            // La serie sigue con la release del capítulo anterior, si está lista (no cambian el idioma ni el audio).
            val memory = library.releaseFor(full)?.takeIf { sameSource && isShow }
            play(usable.preferring(memory, spanishOnly))
        }
    }
    // Panel de fuentes: se abre con el botón «Fuentes» (como en la tele), no siempre a la vista.
    androidx.compose.runtime.DisposableEffect(showSources) {
        if (!showSources) picking = false
        if (!showSources) return@DisposableEffect onDispose {}
        // Mientras está abierto, Escape / «Atrás» lo cierran; al cerrarse, Atrás vuelve a cambiar de pantalla.
        val close: () -> Boolean = { showSources = false; true }
        BackPress.handler = close
        onDispose { if (BackPress.handler === close) BackPress.handler = null }
    }
    val playLabel = run {
        val saved = library.progressFor(full, episode?.season, episode?.number)?.takeIf { it.resumable }
        when {
            saved != null -> "Reanudar " + formatClock(saved.positionSec)
            isShow && episode != null -> "Reproducir T${episode!!.season} E${episode!!.number}"
            else -> "Reproducir"
        }
    }

    fun pickSource(chosen: DesktopSource) {
        if (picking) {
            val problem = downloads?.add(full, episode, chosen)
            onNotice(problem ?: "En Descargas: $label")
            if (problem == null) showSources = false
            return
        }
        val list = (sources as? Load.Ok)?.value?.sources.orEmpty().filterNot { broken.isBroken(it.title) }
        play(if (keepChosenSource) listOf(chosen) else listOf(chosen) + list.filter { it != chosen })
    }
    val similar by produceState(emptyList<CatalogItem>(), full.id, full.type, info != null) {
        if (info != null) value = runCatching { repository.similar(full, kids) }.getOrDefault(emptyList())
    }
    fun openSources(ep: Episode?, download: Boolean) {
        if (isShow) episode = ep ?: episode ?: nextEpisode()
        picking = download
        showSources = true
    }
    fun playTrailer(key: String) = onPlay(
        PlayRequest(
            source = DesktopSource("Tráiler", "YouTube", com.shieldstream.tv.model.Quality.UNKNOWN, cached = true, url = "https://www.youtube.com/watch?v=$key"),
            item = full,
            episode = null,
            title = "${full.title} · Tráiler",
            trailer = true,
        ),
    )
    // Una temporada entera: la mejor fuente lista de cada capítulo que falta por ver, uno detrás de otro.
    fun downloadSeason(list: List<Episode>) {
        val manager = downloads ?: return
        val wanted = list.filter { !it.isUpcoming() && library.progressFor(full, it.season, it.number)?.finished != true && manager.of(full, it.season, it.number) == null }
        if (wanted.isEmpty()) return onNotice("No queda nada por descargar de esta temporada.")
        onNotice("Buscando fuentes para ${wanted.size} capítulos…")
        scope.launch {
            var added = 0
            for (ep in wanted) {
                var last: SourcesState? = null
                runCatching { kotlinx.coroutines.withTimeout(40_000) { repository.sources(full, ep).collect { last = it } } }
                val usable = last?.sources.orEmpty().filterNot { broken.isBroken(it.title) }.filter { !spanishOnly || it.spanish }
                val best = DownloadManager.recommend(usable.preferring(library.releaseFor(full), spanishOnly), manager.folder.usableSpace.takeIf { it > 0 } ?: Long.MAX_VALUE) ?: continue
                if (manager.add(full, ep, best) == null) added++
            }
            onNotice(if (added == 0) "No hay fuentes listas para descargar esos capítulos." else "$added capítulos en Descargas.")
        }
    }
    val resumable = library.progressFor(full, episode?.season, episode?.number)?.resumable == true
    val watchedMovie = !isShow && library.progressFor(full)?.finished == true
    val downloaded = downloads?.of(full, episode?.season, episode?.number)
    val actions = buildList {
        add(DetailAction(playLabel, AppIcons.Play, primary = true) {
            if (isShow && episode == null) episode = nextEpisode()
            autoPlay = true
        })
        if (resumable) add(DetailAction("Desde el principio", AppIcons.SkipNext) { fromStart = true; autoPlay = true })
        add(DetailAction("Fuentes", AppIcons.List) { openSources(null, download = false) })
        info?.trailerKey?.let { key -> add(DetailAction("Tráiler", AppIcons.Movie) { playTrailer(key) }) }
        val listed = library.inMyList(full)
        add(DetailAction(if (listed) "En Mi lista" else "Mi lista", if (listed) AppIcons.Check else AppIcons.Add) { library.toggleMyList(full) })
        if (downloads != null) add(
            DetailAction(
                when (downloaded?.state) {
                    null, DownloadState.FAILED -> "Descargar"
                    DownloadState.DONE -> "Descargada"
                    else -> "Descargando · ${(downloaded.fraction * 100).toInt()} %"
                },
                LineIcons.Download,
            ) {
                if (downloaded == null || downloaded.state == DownloadState.FAILED) openSources(null, download = true)
                else onNotice(if (downloaded.state == DownloadState.DONE) "Ya está en este PC: «Reproducir» la pone desde el disco." else "Se está descargando: míralo en Descargas.")
            },
        )
        if (!isShow) add(DetailAction(if (watchedMovie) "Vista" else "Marcar vista", AppIcons.Check) { setWatched(library, trakt, full, listOf(null to null), !watchedMovie) })
    }

    Box(Modifier.fillMaxSize()) {
        if (!BambiColors.Classic) {
            ModernDetails(
                full = full,
                info = info,
                actions = actions,
                lists = { ListsButton(library, full, trakt) },
                rating = { if (trakt?.canRate() == true && full.id.toIntOrNull() != null) TraktRating(trakt, full) },
                episodes = if (!isShow) null else EpisodesBlock(
                    item = full,
                    seasons = info?.seasons.orEmpty(),
                    season = season,
                    onSeason = { season = it; episode = null },
                    list = episodes,
                    selected = episode,
                    library = library,
                    hideSpoilers = hideSpoilers,
                    downloads = downloads,
                    onPlay = { episode = it; autoPlay = true },
                    onSources = { openSources(it, download = false) },
                    onDownload = { openSources(it, download = true) },
                    onWatched = { eps, on -> setWatched(library, trakt, full, eps.map { it.season to it.number }, on) },
                    onDownloadSeason = downloads?.let { { list -> downloadSeason(list) } },
                ),
                similar = similar,
                cast = info?.cast.orEmpty().takeIf { showCast }.orEmpty(),
                onPerson = onPerson,
                onOpen = onOpen,
            )
        } else {
        RemoteImage(full.backdropUrl, Modifier.fillMaxWidth().height(560.dp))
        Box(Modifier.fillMaxWidth().height(560.dp).background(Brush.horizontalGradient(0f to BambiColors.Background, 0.7f to Color.Transparent)))
        Box(Modifier.fillMaxWidth().height(560.dp).background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to BambiColors.Background)))
        Box(Modifier.fillMaxSize().padding(start = 48.dp, end = 32.dp)) {
            LazyColumn(Modifier.widthIn(max = 1080.dp).fillMaxHeight(), contentPadding = PaddingValues(top = 150.dp, bottom = 48.dp)) {
                item(key = "info") { Info(full, info) }
                item(key = "actions") {
                    // Varios botones: si no caben en una línea, bajan a la siguiente.
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 22.dp),
                    ) {
                        actions.forEach { a -> PillButton(a.label, a.icon, primary = a.primary, onClick = a.onClick) }
                        ListsButton(library, full, trakt)
                    }
                }
                if (trakt?.canRate() == true && full.id.toIntOrNull() != null) {
                    item(key = "rating") { TraktRating(trakt, full) }
                }
                if (isShow) {
                    item(key = "seasons") {
                        BambiLazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 28.dp, bottom = 12.dp),
                            arrows = false,
                        ) {
                            items(info?.seasons.orEmpty(), key = { it.number }) { s ->
                                FilterChip(
                                    selected = season == s.number,
                                    onClick = { season = s.number; episode = null },
                                    label = {
                                        // «Temporada 2 · 2024» en la pestaña; la fecha entera, debajo.
                                        Text(listOfNotNull(s.name.ifBlank { "Temporada ${s.number}" }, s.airDate?.take(4)).joinToString(" · "))
                                    },
                                )
                            }
                        }
                        // De la temporada elegida: cuándo empezó (día, mes y año) y cuántos episodios tiene.
                        info?.seasons?.firstOrNull { it.number == season }?.let { s ->
                            val facts = listOfNotNull(
                                s.airDate?.let { "Estreno: " + formatDate(it, long = true) },
                                "${s.episodeCount} episodios".takeIf { s.episodeCount > 0 },
                            )
                            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = BambiColors.Text, fontSize = 14.sp, modifier = Modifier.padding(bottom = 2.dp))
                        }
                        // Marcar la temporada entera, como en la tele.
                        val list = (episodes as? Load.Ok)?.value.orEmpty()
                        if (list.isNotEmpty()) {
                            val all = list.all { library.progressFor(full, it.season, it.number)?.finished == true }
                            androidx.compose.material3.TextButton(onClick = {
                                setWatched(library, trakt, full, list.map { it.season to it.number }, !all)
                            }) { Text(if (all) "Marcar temporada como no vista" else "Marcar temporada como vista", color = BambiColors.Muted) }
                        }
                    }
                    when (val e = episodes) {
                        Load.Loading -> item(key = "eloading") { Text("Cargando episodios…", color = BambiColors.Muted) }
                        is Load.Failed -> item(key = "efail") { Text(e.message, color = BambiColors.Text) }
                        is Load.Ok -> items(e.value, key = { "${it.season}x${it.number}" }) { ep ->
                            val watched = library.progressFor(full, ep.season, ep.number)?.finished == true
                            // Clic derecho: marcar visto o no visto (en la tele, mantener OK).
                            androidx.compose.foundation.ContextMenuArea(items = {
                                listOf(
                                    androidx.compose.foundation.ContextMenuItem("Ver fuentes") { openSources(ep, download = false) },
                                    androidx.compose.foundation.ContextMenuItem("Descargar") { openSources(ep, download = true) },
                                    androidx.compose.foundation.ContextMenuItem(if (watched) "Marcar como no visto" else "Marcar como visto") {
                                        setWatched(library, trakt, full, listOf(ep.season to ep.number), !watched)
                                    },
                                )
                            }) {
                                EpisodeRow(
                                    ep,
                                    selected = episode == ep,
                                    progress = library.progressFor(full, ep.season, ep.number)?.let { if (it.finished) 1f else it.fraction },
                                    watched = watched,
                                    blur = hideSpoilers && !watched,
                                    onClick = {
                                        episode = ep
                                        autoPlay = true
                                    },
                                )
                            }
                        }
                    }
                }
                if (showCast && info?.cast.orEmpty().isNotEmpty()) {
                    item(key = "cast") { CastRow(info!!.cast, onPerson) }
                }
                if (similar.isNotEmpty()) item(key = "similar") {
                    Column(Modifier.padding(top = 24.dp)) {
                        Text("Más como esto", color = BambiColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        BambiLazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                            items(similar, key = { it.key }) { other -> PosterCard(other, onClick = { onOpen(other) }, width = 130.dp) }
                        }
                    }
                }
                info?.saga?.let { saga ->
                    item(key = "saga") {
                        Column(Modifier.padding(top = 24.dp)) {
                            Text(saga.title, color = BambiColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            BambiLazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                                items(saga.items, key = { it.key }) { part ->
                                    PosterCard(part, onClick = { if (part.key != full.key) onOpen(part) }, width = 130.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        // Panel lateral de fuentes, encima de la ficha (clic fuera, la X o Escape lo cierran).
        androidx.compose.animation.AnimatedVisibility(
            showSources && !BambiColors.Classic,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            SourcesScreen(
                title = full.title,
                subtitle = episode?.let { "T${it.season} E${it.number} · ${it.title}" },
                sources = sources,
                hint = if (isShow && episode == null) "Elige un episodio para ver sus fuentes." else "Buscando fuentes…",
                trying = trying,
                broken = broken,
                spanishOnly = spanishOnly,
                onSpanishOnly = onSpanishOnly,
                forDownload = picking,
                onPick = { pickSource(it) },
                onClose = { showSources = false },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            showSources && BambiColors.Classic,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { showSources = false },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            showSources && BambiColors.Classic,
            enter = androidx.compose.animation.slideInHorizontally { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutHorizontally { it } + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            SourcesPanel(
                sources = sources,
                subtitle = (if (picking) "Elige qué descargar · " else "") + (episode?.let { "${full.title} · T${it.season} E${it.number} · ${it.title}" } ?: full.title.takeIf { !isShow }.orEmpty()),
                hint = if (isShow) "Elige un episodio para ver sus fuentes." else "Buscando fuentes…",
                trying = trying,
                broken = broken,
                spanishOnly = spanishOnly,
                onSpanishOnly = onSpanishOnly,
                onPlay = { chosen -> pickSource(chosen) },
                onClose = { showSources = false },
                modifier = Modifier.width(700.dp).fillMaxHeight().padding(top = 96.dp, bottom = 24.dp, end = 24.dp)
                    // Que el clic dentro del panel no lo cierre.
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {},
            )
        }
    }
}

@Composable
private fun Info(item: CatalogItem, info: TitleDetails?) {
    Column(Modifier.widthIn(max = 640.dp)) {
        if (info?.logoUrl != null) {
            LogoImage(
                info.logoUrl,
                Modifier.height(150.dp).widthIn(max = 560.dp).fillMaxWidth(),
                placeholder = { Title(item.title) },
            )
        } else {
            Title(item.title)
        }
        Spacer(Modifier.height(12.dp))
        MetaLine(
            age = info?.ageRating,
            parts = listOfNotNull(
                // La fecha entera (día, mes y año), no solo el año.
                info?.releaseDate?.let { formatDate(it) } ?: item.year?.toString(),
                info?.runtimeMinutes?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" },
                info?.genres?.take(3)?.joinToString(", ")?.takeIf { it.isNotBlank() },
            ),
            rating = item.rating,
            imdb = info?.imdbRating,
        )
        info?.tagline?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = BambiColors.Text, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Text(item.overview, color = BambiColors.Text.copy(alpha = 0.9f), fontSize = 16.sp, lineHeight = 25.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Title(text: String) {
    Text(text, color = Color.White, fontSize = 52.sp, fontWeight = FontWeight.Black, maxLines = 2, lineHeight = 54.sp)
}

@Composable
private fun EpisodeRow(episode: Episode, selected: Boolean, progress: Float?, watched: Boolean, blur: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered = interaction.collectIsHoveredAsState().value || interaction.collectIsFocusedAsState().value
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(if (selected) BambiColors.SurfaceHigh else if (hovered) BambiColors.Surface else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(176.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(BambiColors.SurfaceHigh)) {
            RemoteImage(episode.stillUrl, Modifier.fillMaxSize().then(if (blur) Modifier.blur(16.dp) else Modifier))
            if (progress != null && progress > 0f) ProgressBar(progress, Modifier.align(Alignment.BottomCenter).padding(6.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${episode.number}. ${episode.title}", color = BambiColors.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (watched) Icon(AppIcons.Check, contentDescription = "Visto", tint = BambiColors.Accent, modifier = Modifier.size(16.dp))
            }
            Text(
                listOfNotNull(episode.airDate?.let { formatDate(it) }, episode.runtimeMinutes?.let { "$it min" }, episode.rating?.let { "★ %.1f".format(it).replace('.', ',') }).joinToString("  ·  "),
                color = BambiColors.Muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(episode.overview, color = BambiColors.Muted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 4512 s → "1:15:12"; 734 s → "12:14". */
fun formatClock(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Tu nota en Trakt (1–10), como «Puntuar» en la tele. Pulsar la nota que ya tienes la quita. */
@Composable
internal fun TraktRating(trakt: TraktManager, item: CatalogItem) {
    val target = if (item.type == MediaType.TV) com.shieldstream.tv.domain.TraktRatingTarget.Show(item.id)
    else com.shieldstream.tv.domain.TraktRatingTarget.Movie(item.id)
    var rating by remember(item.key) { mutableStateOf<Int?>(null) }
    var failed by remember(item.key) { mutableStateOf(false) }
    LaunchedEffect(item.key) { rating = runCatching { trakt.rating(target) }.getOrNull() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.padding(top = 18.dp)) {
        Text(if (failed) "No se pudo guardar la nota en Trakt" else "Tu nota en Trakt", color = BambiColors.Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (n in 1..10) {
                val selected = rating != null && n <= rating!!
                Box(
                    Modifier.size(30.dp)
                        .background(if (selected) BambiColors.Accent else BambiColors.SurfaceHigh, BambiShapes.Badge)
                        .clickable {
                            val new = if (rating == n) null else n
                            val old = rating
                            rating = new
                            scope.launch {
                                failed = runCatching { trakt.rate(target, new) }.isFailure
                                if (failed) rating = old
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("$n", color = if (selected) BambiColors.OnAccent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/**
 * Reparto: foto, nombre y personaje (se oculta en Ajustes → «Reparto en las fichas»). Clic en una persona: su ficha
 * con todo lo que ha hecho, como en la tele.
 */
@Composable
internal fun CastRow(cast: List<CastMember>, onPerson: (CastMember) -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        Text("Reparto", color = BambiColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        BambiLazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
            items(cast, key = { it.name + it.role }) { c ->
                val interaction = remember { MutableInteractionSource() }
                val hovered = interaction.collectIsHoveredAsState().value || interaction.collectIsFocusedAsState().value
                Column(
                    Modifier.width(96.dp).clip(RoundedCornerShape(10.dp))
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, enabled = c.id != null) { onPerson(c) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(84.dp)
                            .border(2.dp, if (hovered && c.id != null) Color.White else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                            .padding(if (hovered && c.id != null) 3.dp else 0.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape).background(BambiColors.SurfaceHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(c.name.take(1), color = BambiColors.Muted, fontWeight = FontWeight.Bold)
                        RemoteImage(c.photoUrl, Modifier.fillMaxSize())
                    }
                    Text(c.name, color = if (hovered) Color.White else BambiColors.Text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    c.role?.let { Text(it, color = BambiColors.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                }
            }
        }
    }
}

/**
 * Marcar visto o no visto: película (null to null), episodios o una temporada entera. Se guarda en el perfil y, si
 * está conectado, en Trakt.
 */
internal fun setWatched(library: LibraryStore, trakt: TraktManager?, item: CatalogItem, which: List<Pair<Int?, Int?>>, watched: Boolean) {
    val now = System.currentTimeMillis()
    val keys = which.map { (s, e) -> progressKey(item.type.name, item.id, s, e) }
    if (watched) {
        library.importProgress(
            which.map { (s, e) ->
                val old = library.progressFor(item, s, e)
                SavedProgress(SavedItem.of(item), s, e, old?.durationSec ?: 1.0, old?.durationSec ?: 1.0, now, finished = true)
            },
        )
    } else {
        library.removeProgress(keys)
    }
    trakt?.setWatched(keys, watched)
}

/** Solo para la prueba con datos reales: abrir la ficha con el panel de fuentes ya abierto. */
object DetailsTourHook {
    @Volatile
    var openSources = false
}
