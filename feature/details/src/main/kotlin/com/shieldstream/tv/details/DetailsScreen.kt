package com.shieldstream.tv.details

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import com.shieldstream.tv.domain.NewEpisodes
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.domain.TraktRatingTarget
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.DisplayFont
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.isSpecified
import kotlinx.coroutines.delay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.component.AgeRatingBadge
import com.shieldstream.tv.ui.component.rememberEndsAt
import com.shieldstream.tv.ui.component.downloadIndicatorState
import com.shieldstream.tv.ui.component.busy
import com.shieldstream.tv.ui.component.DownloadIndicator
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.ProvideLiveMinimalScroll
import com.shieldstream.tv.ui.component.formatEpisodeDate
import com.shieldstream.tv.ui.component.onBackKey

internal val Green = Color(0xFF46D369)

internal val Grey = Color(0xFFB3B3B3)

internal val WatchedCountColor = Color.White.copy(alpha = 0.75f)

/** Cached bolt on a focused (white) row: a darker green keeps contrast. */
internal val CachedFocused = Color(0xFF0A8F3C)

internal enum class DetailsBackAction { DISMISS_ACTIONS, DISMISS_SOURCES, EXIT_DETAILS }

internal fun detailsBackAction(actionsOpen: Boolean, panelOpen: Boolean): DetailsBackAction = when {
    actionsOpen -> DetailsBackAction.DISMISS_ACTIONS
    panelOpen -> DetailsBackAction.DISMISS_SOURCES
    else -> DetailsBackAction.EXIT_DETAILS
}

internal fun detailsSourcesVisible(panelOpen: Boolean, actionsOpen: Boolean): Boolean = panelOpen && !actionsOpen

internal fun detailsMoreVisible(pendingPlay: Boolean): Boolean = !pendingPlay

internal fun upcomingEpisodeDate(airDate: String?, today: String): String? =
    airDate?.takeIf { it.isNotBlank() && it > today }

@Composable
fun DetailsScreen(
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenPerson: (Int) -> Unit = {},
    onOpenItem: (com.shieldstream.tv.model.CatalogItem) -> Unit = {},
    onOpenTrailer: (List<String>, Set<String>) -> Unit = { _, _ -> },
    viewModel: DetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.events.collect { event ->
                when (event) {
                    DetailsEvent.OpenPlayer -> onPlay()
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenHidden() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onScreenResumed() }

    Box(Modifier.fillMaxSize().background(AppColors.Canvas)) {
        when (val s = state) {
            DetailsUiState.Loading -> CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
            is DetailsUiState.Error -> Text(
                text = s.message,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
            is DetailsUiState.Content -> DetailsContent(s, viewModel, onBack, onOpenPerson, onOpenItem, onOpenTrailer)
        }
    }
}

@Composable
private fun DetailsContent(
    state: DetailsUiState.Content,
    viewModel: DetailsViewModel,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenItem: (com.shieldstream.tv.model.CatalogItem) -> Unit,
    onOpenTrailer: (List<String>, Set<String>) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val downloadList by viewModel.downloadList.collectAsStateWithLifecycle()
    val plannerProgress by viewModel.plannerProgress.collectAsStateWithLifecycle()
    // El episodio sobre el que se estaba (enfocado), no solo el último abierto: "Más" actúa sobre ese.
    var focusedEpisode by remember { mutableStateOf<Episode?>(null) }
    val today = remember { NewEpisodes.dateWindow(System.currentTimeMillis()).second }
    val menuState = remember(state, focusedEpisode) {
        val focused = focusedEpisode?.takeIf { f -> state.isSeries && f.season == state.selectedSeason }
        if (focused != null) state.copy(selectedEpisode = focused) else state
    }
    var panelOpen by remember { mutableStateOf(false) }
    // La misma lista de fuentes, pero para elegir cuál se descarga.
    var pickingDownload by remember { mutableStateOf(false) }
    // La fuente elegida a mano falló (sin cambio automático): se vuelve con la lista abierta para elegir otra.
    val reopenSources by viewModel.reopenSources.collectAsStateWithLifecycle()
    LaunchedEffect(reopenSources) {
        if (reopenSources) {
            pickingDownload = false
            panelOpen = true
            viewModel.sourcesReopened()
        }
    }
    var actionsOpen by remember { mutableStateOf(false) }
    var ratingTarget by remember { mutableStateOf<TraktRatingTarget?>(null) }
    var episodeMenu by remember { mutableStateOf<Episode?>(null) }
    // Capítulo al que vuelve el foco cuando se cierra su menú (#12); si no, saltaba a «Reproducir».
    var episodeFocusReturn by remember { mutableStateOf<Episode?>(null) }
    val playRequester = remember { FocusRequester() }
    val sourcesRequester = remember { FocusRequester() }
    val moreRequester = remember { FocusRequester() }
    // Lo primero que hay debajo de los botones.
    val belowRequester = remember { FocusRequester() }
    // Al cerrar un panel, el foco vuelve a la opción que lo abrió.
    var returnTo by remember { mutableStateOf(playRequester) }
    var infoFocused by remember { mutableStateOf(false) }
    var pageFocused by remember { mutableStateOf(false) }
    val belowFocused = pageFocused && !infoFocused
    // También con la lista de fuentes abierta: en tablets el gesto de atrás salía de la ficha en vez de cerrarla.
    BackHandler {
        when {
            ratingTarget != null -> ratingTarget = null
            episodeMenu != null -> episodeMenu = null
            else -> when (detailsBackAction(actionsOpen, panelOpen)) {
                DetailsBackAction.DISMISS_ACTIONS -> actionsOpen = false
                DetailsBackAction.DISMISS_SOURCES -> panelOpen = false
                // Desde los capítulos, los parecidos o el reparto, primero se vuelve a los botones.
                DetailsBackAction.EXIT_DETAILS -> if (belowFocused) runCatching { playRequester.requestFocus() } else onBack()
            }
        }
    }

    // Al abrir un parecido (o una persona) y volver, el foco sigue en esa tarjeta en vez de saltar a Reproducir.
    var openedCard by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val openedRequester = remember { FocusRequester() }
    val firstSimilarRequester = remember { FocusRequester() }
    // "Similares" va al parecido que se abrió la última vez o, si no, al primero.
    val similarKey = openedCard?.takeIf { it.startsWith("similar:") }?.removePrefix("similar:")?.takeIf { key -> state.similar.any { it.key == key } }
    val similarRequester = if (similarKey != null) openedRequester else firstSimilarRequester
    val similarList = rememberLazyListState()
    val returning = remember { openedCard != null }
    var returned by remember { mutableStateOf(!returning) }
    LaunchedEffect(Unit) {
        if (returning) {
            openedRequester.requestFocusWithRetry()
            returned = true
        } else {
            withFrameNanos { }
            runCatching { playRequester.requestFocus() }
        }
    }
    LaunchedEffect(panelOpen, actionsOpen, episodeMenu) {
        if (returned && !panelOpen && !actionsOpen && episodeMenu == null && episodeFocusReturn == null) {
            withFrameNanos { }
            runCatching { returnTo.requestFocus() }
            returnTo = playRequester
        }
    }

    val item = state.details.item
    val pickDownload = { episode: Episode? ->
        episode?.let { viewModel.selectEpisode(it) }
        viewModel.ensureSources()
        pickingDownload = true
        panelOpen = true
    }

    Box(Modifier.fillMaxSize().onBackKey(enabled = panelOpen && !actionsOpen) { panelOpen = false }) {
        val pageScroll = rememberScrollState()
        // La imagen sube con la página: quieta, asomaba un trozo suelto entre las filas de abajo.
        val classic = AppColors.Classic
        val pageTop = if (classic) ClassicInfoTop else InfoTop
        if (classic) {
            ClassicDetailsArt(item.backdropUrl ?: item.posterUrl)
        } else {
            DetailsArt(item.backdropUrl ?: item.posterUrl, Modifier.graphicsLayer { translationY = -pageScroll.value.toFloat() })
        }

        val pageScope = rememberCoroutineScope()
        val density = LocalDensity.current
        var infoHeight by remember { mutableIntStateOf(0) }
        val toTop = remember { mutableStateOf<Job?>(null) }
        // En los botones basta con que se vean: con el margen de las filas, llegar al último subía la página y cortaba el logo.
        val margin = remember(density) { { with(density) { (if (infoFocused) 8.dp else 72.dp).toPx() } } }
        ProvideLiveMinimalScroll(margin) {
        Column(
            Modifier
                .fillMaxSize()
                .onFocusChanged { pageFocused = it.hasFocus }
                // Al abrir un panel los botones se apagan y el foco saltaba un instante a la fila de abajo, que movía
                // la página por detrás: con un panel abierto aquí no entra.
                .focusProperties { onEnter = { if (panelOpen || actionsOpen || episodeMenu != null) cancelFocusChange() } }
                .focusGroup()
                .verticalScroll(pageScroll)
                .padding(top = pageTop, bottom = 72.dp),
        ) {
            // Reproducir, Desde el principio y Fuentes van con el último capítulo enfocado, no con el primero:
            // al pasar por el 4 y subir, el botón dice «Reproducir T1:E4» y reproduce ese.
            val focusedTarget = menuState.selectedEpisode?.takeIf { state.isSeries && it != state.selectedEpisode }
            val interactive = !panelOpen && !actionsOpen && episodeMenu == null
            val onPlay: () -> Unit = { focusedTarget?.let { viewModel.playEpisode(it) } ?: viewModel.play() }
            val onPlayFromStart: () -> Unit = { focusedTarget?.let { viewModel.playEpisode(it, fromStart = true) } ?: viewModel.play(fromStart = true) }
            val onOpenSources: () -> Unit = {
                focusedTarget?.let { viewModel.selectEpisode(it) }
                viewModel.ensureSources()
                pickingDownload = false
                returnTo = sourcesRequester
                panelOpen = true
            }
            val onOpenActions: () -> Unit = {
                returnTo = moreRequester
                actionsOpen = true
            }
            val onTrailer: (() -> Unit)? = state.details.trailerKey?.let { first -> { onOpenTrailer(state.details.trailerKeys.ifEmpty { listOf(first) }, state.details.foreignTrailerKeys) } }
            val onDownFromLast: () -> Boolean = { runCatching { belowRequester.requestFocus() }.getOrDefault(false) }
            // Al volver a los botones desde abajo, la página sube del todo: si no, el título quedaba cortado. Si no
            // cabe entero, sube hasta donde aún se ve la última opción.
            val infoModifier = Modifier
                .padding(horizontal = DetailsMargin)
                .onSizeChanged { infoHeight = it.height }
                .onFocusChanged {
                    infoFocused = it.hasFocus
                    toTop.value?.cancel()
                    // Al cerrar el menú de un capítulo el foco pasa un instante por aquí antes de volver a él: si se
                    // subía ya, la página se quedaba arriba y el capítulo enfocado, fuera de la vista.
                    toTop.value = if (!it.hasFocus) null else pageScope.launch {
                        delay(TO_TOP_DELAY_MS)
                        val top = infoScrollTop(infoHeight + with(density) { pageTop.roundToPx() }, pageScroll.viewportSize)
                        if (pageScroll.value > top) pageScroll.scrollUpFirmly(top)
                    }
                }
            if (classic) {
                ClassicInfoBlock(
                    details = state.details,
                    state = menuState,
                    interactive = interactive,
                    playRequester = playRequester,
                    onPlay = onPlay,
                    onPlayFromStart = onPlayFromStart,
                    onOpenSources = onOpenSources,
                    onOpenActions = onOpenActions,
                    onTrailer = onTrailer,
                    sourcesRequester = sourcesRequester,
                    moreRequester = moreRequester,
                    onDown = onDownFromLast,
                    modifier = infoModifier,
                )
            } else InfoBlock(
                details = state.details,
                state = menuState,
                interactive = interactive,
                playRequester = playRequester,
                onPlay = onPlay,
                onPlayFromStart = onPlayFromStart,
                onOpenSources = onOpenSources,
                onOpenActions = onOpenActions,
                sourcesRequester = sourcesRequester,
                moreRequester = moreRequester,
                onDownFromLast = onDownFromLast,
                onTrailer = onTrailer,
                onEpisodes = (state.episodes as? EpisodesState.Ready)?.episodes?.takeIf { state.isSeries && it.isNotEmpty() }?.let { episodes ->
                    { episodeFocusReturn = menuState.selectedEpisode?.takeIf { it in episodes } ?: episodes.first() }
                },
                onSimilar = if (state.similar.isEmpty()) null else ({
                    pageScope.launch {
                        // Si la fila se quedó desplazada, su carátula no existe todavía y no podría coger el foco.
                        val index = state.similar.indexOfFirst { it.key == similarKey }.coerceAtLeast(0)
                        if (similarList.layoutInfo.visibleItemsInfo.none { it.index == index }) similarList.scrollToItem(index)
                        similarRequester.requestFocusWithRetry()
                    }
                }),
                modifier = infoModifier,
            )

            // Recién abierta, lo de debajo se va montando fila a fila: de golpe daba un tirón. Al volver a ella, entera.
            var shownRows by remember { mutableIntStateOf(if (state.preview) 0 else ALL_ROWS) }
            LaunchedEffect(state.preview) {
                if (state.preview) return@LaunchedEffect
                while (shownRows < ALL_ROWS) {
                    withFrameNanos { }
                    withFrameNanos { }
                    shownRows++
                }
            }
            if (state.isSeries && shownRows >= 1) {
                Spacer(Modifier.height(28.dp))
                SeasonsAndEpisodes(
                    state = state,
                    interactive = !panelOpen && !actionsOpen && episodeMenu == null,
                    onSeason = { viewModel.selectSeason(it) },
                    onEpisode = { viewModel.playEpisode(it) },
                    onEpisodeLongPress = {
                        episodeFocusReturn = it
                        episodeMenu = it
                    },
                    // Uno sin estrenar no se puede reproducir: el botón se queda en el que tocaba.
                    onEpisodeFocused = { focusedEpisode = it.takeIf { ep -> upcomingEpisodeDate(ep.airDate, today) == null } },
                    restoreFocusTo = episodeFocusReturn.takeIf { episodeMenu == null && !panelOpen && !actionsOpen },
                    onFocusRestored = { episodeFocusReturn = null },
                    entryRequester = belowRequester,
                )
            }

            state.collection?.takeIf { shownRows >= 2 }?.let { saga ->
                Spacer(Modifier.height(28.dp))
                SectionTitle(localizedStringResource(StringsR.string.details_collection, saga.name))
                PosterStrip(
                    items = saga.parts,
                    facts = viewModel.cardFacts,
                    highlightId = item.id,
                    onItem = {
                        if (interactive && it.id != item.id) {
                            openedCard = "saga:${it.key}"
                            onOpenItem(it)
                        }
                    },
                    returnKey = openedCard?.takeIf { it.startsWith("saga:") }?.removePrefix("saga:"),
                    returnRequester = openedRequester,
                    entryRequester = belowRequester.takeIf { !state.isSeries },
                )
            }
            if (state.similar.isNotEmpty() && shownRows >= 3) {
                Spacer(Modifier.height(28.dp))
                SectionTitle(localizedStringResource(StringsR.string.details_more_like_this))
                PosterStrip(
                    items = state.similar,
                    facts = viewModel.cardFacts,
                    onItem = {
                        if (interactive) {
                            openedCard = "similar:${it.key}"
                            onOpenItem(it)
                        }
                    },
                    returnKey = similarKey ?: state.similar.first().key,
                    returnRequester = similarRequester,
                    listState = similarList,
                    entryRequester = belowRequester.takeIf { !state.isSeries && state.collection == null },
                )
            }
            val people = if (state.showCast) state.details.directors + state.details.cast else emptyList()
            if (people.isNotEmpty() && shownRows >= ALL_ROWS) {
                Spacer(Modifier.height(28.dp))
                val shown = people.distinctBy { it.id }
                Row(verticalAlignment = Alignment.Bottom) {
                    SectionTitle(localizedStringResource(StringsR.string.details_cast))
                    Text(
                        text = shown.size.toString(),
                        color = Grey,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 10.dp, bottom = 5.dp),
                    )
                }
                PeopleRow(
                    people = shown,
                    enabled = interactive,
                    onPerson = {
                        openedCard = "person:${it.id}"
                        onOpenPerson(it.id)
                    },
                    returnId = openedCard?.takeIf { it.startsWith("person:") }?.removePrefix("person:")?.toIntOrNull(),
                    returnRequester = openedRequester,
                    crewIds = state.details.directors.map { it.id }.toSet(),
                    crewLabel = localizedStringResource(
                        if (state.isSeries) StringsR.string.details_crew_creator else StringsR.string.details_crew_director,
                    ),
                )
            }
        }
        }

        // Los avisos van junto a los botones; con la página bajada (capítulos, parecidos) no se verían.
        var notice by remember { mutableStateOf("") }
        LaunchedEffect(state.message) { state.message?.let { notice = it } }
        AnimatedVisibility(
            visible = state.message != null && notice.isNotEmpty() && pageScroll.value > 0 && !panelOpen && !actionsOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).zIndex(1f),
        ) {
            Text(
                text = notice,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .background(AppColors.Dialog, AppShapes.Pill)
                    .border(1.dp, Color.White.copy(alpha = 0.2f), AppShapes.Pill)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }

        val indicator = downloadIndicatorState(
            downloadList,
            preparing = plannerProgress?.let { "${it.done + 1}/${it.total}" },
        )
        if (indicator != null && indicator.busy && !panelOpen && !actionsOpen) {
            DownloadIndicator(
                state = indicator,
                onClick = null,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 32.dp).zIndex(1f),
            )
        }

        AnimatedVisibility(
            visible = detailsSourcesVisible(panelOpen, actionsOpen),
            enter = fadeIn() + slideInHorizontally { it / 3 },
            exit = fadeOut() + slideOutHorizontally { it / 3 },
            modifier = Modifier.zIndex(2f),
        ) {
            SourcesPanel(
                state = state,
                onPick = { source ->
                    panelOpen = false
                    if (pickingDownload) viewModel.downloadFrom(source) else viewModel.playSource(source)
                },
                isBlocked = viewModel::isBlocked,
                onToggleSpanishOnly = viewModel::toggleSpanishOnly,
                onMarkBroken = viewModel::markSourceBroken,
                autoPick = remember(state.sources, state.selectedEpisode, state.sourceExclusions, state.brokenSources, state.spanishOnly, pickingDownload) {
                    if (pickingDownload) viewModel.recommendedDownload() else viewModel.autoPlaySource()
                },
                forDownload = pickingDownload,
            )
        }
        if (actionsOpen) {
            val target = ratingTarget
            when {
                target != null -> RatingPickerDialog(
                    state = state,
                    target = target,
                    ratings = state.ratings,
                    onSave = { viewModel.setRating(target, it) },
                    onRetry = viewModel::loadRatings,
                    onDismiss = { ratingTarget = null },
                )
                else -> DetailsActions(
                    state = menuState,
                    onToggleSeasonWatched = {
                        viewModel.toggleSeasonWatched()
                        actionsOpen = false
                    },
                    onToggleMovieWatched = {
                        viewModel.toggleMovieWatched()
                        actionsOpen = false
                    },
                    onToggleEpisodeWatched = { episode ->
                        viewModel.toggleEpisodeWatched(episode)
                        actionsOpen = false
                    },
                    onToggleMyList = {
                        viewModel.toggleMyList()
                        actionsOpen = false
                    },
                    onToggleFollowing = {
                        viewModel.toggleFollowing()
                        actionsOpen = false
                    },
                    onRate = {
                        ratingTarget = it
                        viewModel.loadRatings()
                    },
                    onRandomEpisode = {
                        actionsOpen = false
                        viewModel.playRandomEpisode()
                    },
                    downloads = downloadList,
                    onDownload = { episodes, quality ->
                        actionsOpen = false
                        viewModel.download(episodes, quality)
                    },
                    onPickDownload = { episode ->
                        actionsOpen = false
                        pickDownload(episode)
                    },
                    onDownloadAction = { d ->
                        actionsOpen = false
                        when {
                            d.isDone -> viewModel.deleteDownload(d.id)
                            d.isActive -> viewModel.pauseDownload(d.id)
                            else -> viewModel.resumeDownload(d.id)
                        }
                    },
                    onDismiss = { actionsOpen = false },
                )
            }
        }

        episodeMenu?.let { episode ->
            val episodeDownload = downloadList.firstOrNull {
                it.id == WatchProgress.episodeKey(state.details.item.id, episode.season, episode.number)
            }
            EpisodeActions(
                state = state,
                episode = episode,
                download = episodeDownload,
                onDownload = {
                    episodeMenu = null
                    when {
                        episodeDownload?.isDone == true -> viewModel.deleteDownload(episodeDownload.id)
                        episodeDownload?.isActive == true -> viewModel.download(listOf(episode))
                        episodeDownload?.status == com.shieldstream.tv.model.DownloadStatus.PAUSED -> viewModel.resumeDownload(episodeDownload.id)
                        else -> pickDownload(episode)
                    }
                },
                onPlay = {
                    episodeMenu = null
                    viewModel.playEpisode(episode)
                },
                onToggleWatched = {
                    viewModel.toggleEpisodeWatched(episode)
                    episodeMenu = null
                },
                onDismiss = { episodeMenu = null },
            )
        }
    }

    state.message?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(3500)
            viewModel.consumeMessage()
        }
    }
}

/**
 * Imagen del título arriba a la derecha, fundida con el fondo por la izquierda y por abajo: el texto y los botones van
 * sobre fondo liso.
 */
@Composable
private fun BoxScope.DetailsArt(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).aspectRatio(16f / 9f)) {
        AsyncImage(
            model = BackdropUrls.fullScreen(url, lightweight = LocalLightweightUi.current, highRes = LocalHighResBackdrops.current),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val canvas = AppColors.Canvas
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to canvas, 0.16f to canvas.copy(alpha = 0.82f), 0.5f to Color.Transparent),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.42f to Color.Transparent, 0.75f to canvas.copy(alpha = 0.72f), 1f to canvas),
            ),
        )
    }
}

@Composable
private fun InfoBlock(
    details: CatalogDetails,
    state: DetailsUiState.Content,
    interactive: Boolean,
    playRequester: FocusRequester,
    onPlay: () -> Unit,
    onPlayFromStart: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenActions: () -> Unit,
    onTrailer: (() -> Unit)?,
    /** Baja a los capítulos o a los parecidos; null si no hay. */
    onEpisodes: (() -> Unit)?,
    onSimilar: (() -> Unit)?,
    sourcesRequester: FocusRequester,
    moreRequester: FocusRequester,
    /** ▼ en la última opción; devuelve si había algo debajo. */
    onDownFromLast: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val item = details.item
    val progress = state.mainProgress?.takeIf { it.isResumable }
    val fromStart = progress != null && !state.pendingPlay
    val today = remember { NewEpisodes.dateWindow(System.currentTimeMillis()).second }
    val upcoming = details.nextEpisode?.takeIf { it.airDate.isNullOrBlank() || upcomingEpisodeDate(it.airDate, today) != null }
    val fit = infoFit(
        options = if (state.preview) usualOptions(state.isSeries).size + 1 else 2 + listOf(fromStart, onEpisodes != null, onTrailer != null, onSimilar != null, detailsMoreVisible(state.pendingPlay)).count { it },
        progress = progress != null,
        upcoming = upcoming != null,
        logo = details.logoUrl != null,
        screenHeight = LocalConfiguration.current.screenHeightDp,
    )
    Column(modifier) {
        Column(Modifier.width(InfoWidth)) {
            val logo = details.logoUrl
            if (logo != null) {
                TitleLogo(
                    url = logo,
                    contentDescription = item.title,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.heightIn(max = 76.dp).widthIn(max = 360.dp),
                )
            } else {
                Text(
                    text = item.title.uppercase(Lang.locale),
                    fontFamily = DisplayFont,
                    fontSize = 46.sp,
                    lineHeight = 45.sp,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            MetaRow(details, state)
            RatingsAndEndRow(details, state)
            upcoming?.let { next ->
                val nextCode = next.localizedCode()
                val release = remember(next, nextCode) {
                    // La fecha delante: es lo que importa y un título largo la dejaba cortada.
                    listOf(formatEpisodeDate(next.airDate, includeYear = true), nextCode, next.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                }
                Spacer(Modifier.height(6.dp))
                InfoLine(localizedStringResource(StringsR.string.details_coming_soon, release), color = Color.White, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            ScrollingSynopsis(item.overview.ifBlank { details.tagline.orEmpty() }, lines = fit.synopsisLines)
            Spacer(Modifier.height(8.dp))
            if (state.preview) {
                // El hueco de quién sale y quién la hizo: los botones no se mueven cuando llega.
                InfoLine("")
                if (fit.creator) InfoLine("")
            }
            if (state.showCast && details.cast.isNotEmpty()) {
                InfoLine(localizedStringResource(StringsR.string.details_cast_names, details.cast.take(3).joinToString(", ") { it.name }))
            }
            if (fit.creator && details.directors.isNotEmpty()) {
                InfoLine(
                    localizedStringResource(
                        if (item.type == com.shieldstream.tv.model.MediaType.TV) StringsR.string.details_created_by else StringsR.string.details_directed_by,
                        details.directors.take(2).joinToString(", ") { it.name },
                    ),
                )
            }
            progress?.let { p ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WatchBar(fraction = p.fraction, modifier = Modifier.width(200.dp))
                    Spacer(Modifier.width(12.dp))
                    InfoLine(
                        text = buildString {
                            state.selectedEpisode?.takeIf { state.isSeries }?.let { append(it.localizedCode()).append(" · ") }
                            val left = formatRuntime(((p.remainingMs + 59_999) / 60_000).toInt())
                            append(localizedStringResource(StringsR.string.details_remaining, left))
                        },
                        color = Color.White,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        val episodeCode = state.selectedEpisode?.takeIf { state.isSeries }?.let { " ${it.localizedCode()}" }.orEmpty()
        val playLabel = when {
            state.pendingPlay -> localizedStringResource(StringsR.string.details_preparing)
            progress != null -> localizedStringResource(StringsR.string.details_resume_episode, episodeCode)
            else -> localizedStringResource(StringsR.string.details_play_episode, episodeCode)
        }
        InfoAction(
            text = playLabel,
            icon = AppIcons.Play,
            onClick = onPlay,
            enabled = interactive,
            modifier = Modifier.focusRequester(playRequester),
        )
        if (state.preview) {
            // Lo habitual, apagado y en su sitio, hasta saber qué opciones tiene.
            usualOptions(state.isSeries).forEach { (label, icon) ->
                InfoAction(localizedStringResource(label), icon, {}, enabled = false, modifier = Modifier.graphicsLayer { alpha = 0.35f })
            }
            return@Column
        }
        if (onEpisodes != null) {
            InfoAction(localizedStringResource(StringsR.string.details_more_episodes), LineIcons.Episodes, onEpisodes, interactive)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            InfoAction(localizedStringResource(StringsR.string.details_sources), AppIcons.List, onOpenSources, interactive, Modifier.focusRequester(sourcesRequester))
            Spacer(Modifier.width(16.dp))
            // Cuántas hay, si se están buscando o el último aviso.
            Box(Modifier.widthIn(max = 420.dp)) { SourcesStatus(state) }
        }
        // No va pegado a Reanudar: pulsarlo sin querer pierde por dónde ibas.
        if (fromStart) {
            InfoAction(localizedStringResource(StringsR.string.details_from_the_beginning), AppIcons.Replay, onPlayFromStart, interactive)
        }
        if (onTrailer != null) {
            InfoAction(localizedStringResource(StringsR.string.details_trailer), AppIcons.Movie, onTrailer, interactive)
        }
        if (onSimilar != null) {
            InfoAction(localizedStringResource(StringsR.string.details_similar), AppIcons.Grid, onSimilar, interactive)
        }
        if (detailsMoreVisible(state.pendingPlay)) {
            InfoAction(
                localizedStringResource(StringsR.string.details_more_options), AppIcons.More, onOpenActions, interactive,
                // La opción es ancha: sin esto, ▼ iba a la segunda carátula, que es la que cae bajo su centro.
                Modifier.focusRequester(moreRequester).onPreviewKeyEvent { event ->
                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && onDownFromLast()
                },
            )
        }
    }
}

private fun usualOptions(series: Boolean): List<Pair<Int, ImageVector>> = listOfNotNull(
    (StringsR.string.details_more_episodes to LineIcons.Episodes).takeIf { series },
    StringsR.string.details_sources to AppIcons.List,
    StringsR.string.details_trailer to AppIcons.Movie,
    StringsR.string.details_similar to AppIcons.Grid,
    StringsR.string.details_more_options to AppIcons.More,
)

/** Opción de la ficha: en lista, sin fondo hasta que se enfoca. */
@Composable
private fun InfoAction(text: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val color = if (focused) Color.Black else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .width(360.dp)
            .height(ActionHeight)
            // A los lados no hay nada: sin esto, ▶ saltaba a lo que asomara de más abajo.
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(AppShapes.Pill)
            .background(if (focused) Color.White else Color.Transparent)
            .tvClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(13.dp))
        Text(text, color = color, fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun InfoLine(text: String, color: Color = Grey, weight: FontWeight = FontWeight.Normal) {
    Text(
        text = text,
        color = color,
        fontSize = 12.5.sp,
        letterSpacing = 0.sp,
        lineHeight = 17.sp,
        fontWeight = weight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

internal data class InfoFit(val synopsisLines: Int, val creator: Boolean)

/**
 * Cuánto texto cabe encima de los botones sin que el último se salga de la pantalla: con muchos ([options]), barra de
 * progreso y aviso de próximo capítulo, la sinopsis se acorta (se desplaza sola) y se quita quién la creó.
 */
internal fun infoFit(options: Int, progress: Boolean, upcoming: Boolean, logo: Boolean = true, screenHeight: Int = SCREEN_HEIGHT): InfoFit {
    val fixed = (if (logo) LOGO_HEADER else TITLE_HEADER) + (if (progress) 27 else 0) + (if (upcoming) 23 else 0) + options * ACTION_HEIGHT
    val creator = fixed + CREATOR_HEIGHT + 2 * SYNOPSIS_LINE <= screenHeight
    val lines = (screenHeight - fixed - (if (creator) CREATOR_HEIGHT else 0)) / SYNOPSIS_LINE
    return InfoFit(synopsisLines = lines.coerceIn(2, 6), creator = creator)
}

/** A qué altura queda la página con los botones a la vista: arriba del todo o, si no caben, lo justo para ver el último. */
internal fun infoScrollTop(infoBottom: Int, viewport: Int): Int = (infoBottom - viewport).coerceAtLeast(0)

private const val SCREEN_HEIGHT = 540

/** Lo que ocupa todo lo demás con el logo más alto (76) o con el título escrito en dos líneas. */
private const val LOGO_HEADER = 220
private const val TITLE_HEADER = 234
private const val ACTION_HEIGHT = 32
private const val CREATOR_HEIGHT = 17
private const val SYNOPSIS_LINE = 20
private val ActionHeight = ACTION_HEIGHT.dp
private val InfoTop = 30.dp
private val ClassicInfoTop = 44.dp

/** Margen a los lados de la ficha. */
internal val DetailsMargin: Dp get() = if (AppColors.Classic) 56.dp else 40.dp
private val InfoWidth = 410.dp

/** "2025 • Drama • 7 temporadas  [4K] [HDR10]" */
@Composable
private fun MetaRow(details: CatalogDetails, state: DetailsUiState.Content) {
    val duration = when {
        state.isSeries && details.seasons.isNotEmpty() ->
            if (details.seasons.size == 1) localizedStringResource(StringsR.string.details_1_season) else localizedStringResource(StringsR.string.details_season_count, details.seasons.size)
        else -> details.runtimeMinutes?.let { formatRuntime(it) } ?: state.previewDuration
    }
    val text = listOfNotNull(details.item.year?.toString(), details.genres.take(2).joinToString(", ").ifEmpty { null }, duration).joinToString("  •  ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.5.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        (state.sources as? SourcesState.Ready)?.sources?.firstOrNull {
            !state.sourceExclusions.excludes(it) && (!state.spanishOnly || it.advertisesSpanishAudio)
        }?.let { best ->
            Spacer(Modifier.width(9.dp))
            Badge(best.quality.label)
            if (best.hdrType != HdrType.SDR) {
                Spacer(Modifier.width(6.dp))
                Badge(best.hdrType.label)
            }
        }
    }
}

/** Notas de otros sitios y a qué hora acabaría si se le da a Reproducir ahora. */
@Composable
internal fun RatingsAndEndRow(details: CatalogDetails, state: DetailsUiState.Content, classic: Boolean = false) {
    val episode = state.selectedEpisode?.takeIf { state.isSeries }
    val runtime = if (state.isSeries) episode?.runtimeMinutes ?: details.runtimeMinutes else details.runtimeMinutes
    val remainingMs = state.mainProgress?.takeIf { it.isResumable }?.remainingMs ?: runtime?.times(60_000L)
    val endsAt = rememberEndsAt(remainingMs)
    val ratings = state.externalRatings
    // En el tema Clásico la edad y la valoración van en la línea de arriba.
    val ageRating = details.ageRating.takeIf { !classic }
    val rating = details.item.rating?.takeIf { it > 0f && !classic }
    if (ratings == null && endsAt == null && ageRating == null && rating == null && details.creditScene == null) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
        ageRating?.let {
            AgeRatingBadge(it)
            Spacer(Modifier.width(12.dp))
        }
        rating?.let {
            Text(
                text = localizedStringResource(StringsR.string.details_rating, (it * 10).toInt()),
                color = Green,
                fontSize = 13.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.width(12.dp))
        }
        ratings?.imdb?.let { RatingTag("IMDb", String.format(Lang.locale, "%.1f", it), Color(0xFFF5C518), Color.Black) }
        ratings?.rottenTomatoes?.let { RatingTag("RT", "$it%", Color(0xFFD93A20), Color.White) }
        ratings?.metacritic?.let { RatingTag("MC", it.toString(), Color(0xFF2E7D6B), Color.White) }
        ratings?.letterboxd?.let { RatingTag("LB", String.format(Lang.locale, "%.1f", it), Color(0xFF3D6FA8), Color.White) }
        endsAt?.let {
            Text(localizedStringResource(StringsR.string.details_ends_at, it), color = Grey, fontSize = 12.5.sp, letterSpacing = 0.sp, maxLines = 1)
        }
        details.creditScene?.let {
            Text(
                text = (if (endsAt != null) "  •  " else "") + localizedStringResource(StringsR.string.details_credit_scene),
                color = Grey,
                fontSize = 12.5.sp,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RatingTag(source: String, value: String, background: Color, foreground: Color) {
    Text(
        text = source,
        color = foreground,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
        modifier = Modifier.background(background, AppShapes.Badge).padding(horizontal = 5.dp, vertical = 1.dp),
    )
    Spacer(Modifier.width(6.dp))
    Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
    Spacer(Modifier.width(14.dp))
}

@Composable
internal fun Badge(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        modifier = Modifier
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
internal fun WatchBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.3f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(AppColors.Accent),
        )
    }
}

internal fun formatRuntime(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

/**
 * Sube la página hasta [top]. Con prioridad alta: el desplazamiento que hace el foco al llegar al botón ("traer a la
 * vista") tiene prioridad normal y, la segunda vez, cancelaba un animateScrollTo(0) normal a medio camino.
 */
private suspend fun androidx.compose.foundation.ScrollState.scrollUpFirmly(top: Int) {
    scroll(androidx.compose.foundation.MutatePriority.PreventUserInput) {
        var last = value.toFloat()
        androidx.compose.animation.core.animate(
            initialValue = last,
            targetValue = top.toFloat(),
            animationSpec = androidx.compose.animation.core.tween(durationMillis = 260),
        ) { current, _ ->
            scrollBy(current - last)
            last = current
        }
    }
}

/**
 * Sinopsis en un hueco de [lines] líneas, pero entera: si no cabe, a los pocos segundos baja despacio hasta el
 * final, se queda un rato y vuelve arriba (en vez de cortarse con puntos suspensivos). Solo se mueve el texto.
 */
@Composable
internal fun ScrollingSynopsis(
    text: String,
    lines: Int,
    style: TextStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
) {
    val lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        (if (style.lineHeight.isSpecified) style.lineHeight else style.fontSize * 1.4f).toDp()
    }
    val scroll = rememberScrollState()
    LaunchedEffect(text, scroll.maxValue) {
        scroll.scrollTo(0)
        val max = scroll.maxValue
        if (max <= 0) return@LaunchedEffect
        while (true) {
            delay(SYNOPSIS_PAUSE_MS)
            scroll.animateScrollTo(max, androidx.compose.animation.core.tween((max * SYNOPSIS_MS_PER_PX).toInt(), easing = androidx.compose.animation.core.LinearEasing))
            delay(SYNOPSIS_PAUSE_MS)
            scroll.animateScrollTo(0, androidx.compose.animation.core.tween(600))
        }
    }
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.9f),
        style = style,
        modifier = Modifier
            .heightIn(max = lineHeight * lines)
            .fadeCutLines(scroll)
            .verticalScroll(scroll, enabled = false),
    )
}

/** Funde el borde por el que el texto sigue, para que al desplazarse no se vean letras cortadas. */
private fun Modifier.fadeCutLines(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = if (scroll.maxValue > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            val max = scroll.maxValue
            if (max <= 0) return@drawWithContent
            val edge = SynopsisFade.toPx()
            // Se funde poco a poco al empezar y al terminar: parado arriba o abajo se lee entero.
            val top = (scroll.value / edge).coerceIn(0f, 1f)
            val bottom = ((max - scroll.value) / edge).coerceIn(0f, 1f)
            if (scroll.value == 0) return@drawWithContent
            drawRect(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 1f - top), 1f to Color.Black, startY = 0f, endY = edge),
                size = Size(size.width, edge),
                blendMode = BlendMode.DstIn,
            )
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 1f - bottom), startY = size.height - edge, endY = size.height),
                topLeft = Offset(0f, size.height - edge),
                size = Size(size.width, edge),
                blendMode = BlendMode.DstIn,
            )
        }

private val SynopsisFade = 16.dp
/** Capítulos, saga, parecidos y reparto. */
private const val ALL_ROWS = 4
private const val TO_TOP_DELAY_MS = 120L
private const val SYNOPSIS_PAUSE_MS = 4_000L
private const val SYNOPSIS_MS_PER_PX = 45
