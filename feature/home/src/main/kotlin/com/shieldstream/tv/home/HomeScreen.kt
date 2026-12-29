package com.shieldstream.tv.home

import com.shieldstream.tv.ui.component.LandscapeWidth
import com.shieldstream.tv.ui.component.LandscapeHeight
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.EpisodeTarget
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter

/** Margen a los lados de la página del Inicio. */
internal val ContentStart = 40.dp

internal val RowBackground: Color get() = AppColors.Canvas

internal enum class UpNextBadge { UP_NEXT, NEW_EPISODE, NEW_SEASON }

internal fun upNextBadge(info: com.shieldstream.tv.model.UpNextInfo?): UpNextBadge = when {
    info?.isNewEpisode == true && info.isNewSeason -> UpNextBadge.NEW_SEASON
    info?.isNewEpisode == true -> UpNextBadge.NEW_EPISODE
    else -> UpNextBadge.UP_NEXT
}

@Composable
fun HomeScreen(
    filter: HomeFilter,
    onItemClick: (CatalogItem) -> Unit,
    onContinueClick: (CatalogItem, ContinueInfo) -> Unit,
    onNewEpisodeClick: (CatalogItem, Episode) -> Unit,
    onUpNextClick: (CatalogItem, Episode) -> Unit,
    onPlaySomething: (CatalogItem, EpisodeTarget?) -> Unit,
    onOpenCategory: (Category) -> Unit,
    onWhatToWatch: () -> Unit = {},
    year: Int? = null,
    onYear: () -> Unit = {},
    onContentReady: () -> Unit = {},
    topBar: @Composable (Modifier) -> Unit,
    topBarRequester: FocusRequester,
    focusTopBar: () -> Unit,
    preferTopBarFocus: Boolean,
    onTopBarFocusConsumed: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(key = "home_${filter.name}"),
) {
    LaunchedEffect(filter) { viewModel.load(filter) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenCategories.collectAsStateWithLifecycle()
    val trailersEnabled by viewModel.billboardTrailers.collectAsStateWithLifecycle()

    when (val s = state) {
        HomeUiState.Loading -> Column(Modifier.fillMaxSize().background(BillboardBackground)) {
            topBar(Modifier)
            LaunchedEffect(Unit) {
                if (preferTopBarFocus) {
                    withFrameNanos { }
                    focusTopBar()
                }
            }
            if (AppColors.Classic) ClassicSkeleton() else BillboardSkeleton()
        }
        is HomeUiState.Error -> Column(Modifier.fillMaxSize().background(BillboardBackground)) {
            topBar(Modifier)
            HomeError(
                s.message,
                onRetry = { viewModel.load(filter, force = true) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
        is HomeUiState.Content -> {
            LaunchedEffect(Unit) { onContentReady() }
            HomeContent(
            rows = s.rows,
            featured = s.featured,
            categories = remember(filter, hidden) {
                when {
                    viewModel.kidsProfile -> Category.forFilter(filter).filter { it in Category.KIDS_SAFE }
                    else -> Category.forFilter(filter).filter { it.name !in hidden }
                }
            },
            trailersEnabled = trailersEnabled,
            onItemClick = { item ->
                viewModel.cancelBackgroundPrefetch()
                onItemClick(item)
            },
            onContinueClick = { item, info ->
                viewModel.cancelBackgroundPrefetch()
                onContinueClick(item, info)
            },
            onNewEpisodeClick = { item, episode ->
                viewModel.cancelBackgroundPrefetch()
                onNewEpisodeClick(item, episode)
            },
            onUpNextClick = { item, episode ->
                viewModel.cancelBackgroundPrefetch()
                onUpNextClick(item, episode)
            },
            onPlaySomething = { item, target ->
                viewModel.cancelBackgroundPrefetch()
                onPlaySomething(item, target)
            },
            onOpenCategory = onOpenCategory,
            onWhatToWatch = onWhatToWatch.takeIf { !viewModel.kidsProfile },
            year = year,
            onYear = onYear,
            onRemoveContinue = viewModel::removeFromContinue,
            onMarkContinueWatched = viewModel::markContinueWatched,
            onRemoveMyList = viewModel::removeFromMyList,
            onMarkUpNextWatched = viewModel::markUpNextWatched,
            onRemoveUpNext = viewModel::removeUpNext,
            onNearEnd = viewModel::loadMore,
            loadFacts = viewModel::titleFacts,
            topBar = topBar,
            topBarRequester = topBarRequester,
            focusTopBar = focusTopBar,
            preferTopBarFocus = preferTopBarFocus,
            onTopBarFocusConsumed = onTopBarFocusConsumed,
            )
        }
    }
}

@Composable
private fun HomeContent(
    rows: List<CatalogRow>,
    featured: List<FeaturedItem>,
    categories: List<Category>,
    trailersEnabled: Boolean,
    onItemClick: (CatalogItem) -> Unit,
    onContinueClick: (CatalogItem, ContinueInfo) -> Unit,
    onNewEpisodeClick: (CatalogItem, Episode) -> Unit,
    onUpNextClick: (CatalogItem, Episode) -> Unit,
    onPlaySomething: (CatalogItem, EpisodeTarget?) -> Unit,
    onOpenCategory: (Category) -> Unit,
    onWhatToWatch: (() -> Unit)?,
    year: Int?,
    onYear: () -> Unit,
    onRemoveContinue: (CatalogItem) -> Unit,
    onMarkContinueWatched: (CatalogItem, ContinueInfo) -> Unit,
    onRemoveMyList: (CatalogItem) -> Unit,
    onMarkUpNextWatched: (CatalogItem, Episode) -> Unit,
    onRemoveUpNext: (CatalogItem, Episode) -> Unit,
    onNearEnd: (String) -> Unit = {},
    loadFacts: suspend (CatalogItem) -> com.shieldstream.tv.model.TitleFacts? = { null },
    topBar: @Composable (Modifier) -> Unit,
    topBarRequester: FocusRequester,
    focusTopBar: () -> Unit,
    preferTopBarFocus: Boolean,
    onTopBarFocusConsumed: () -> Unit,
) {
    HomePage(
        rows = rows,
        onItemClick = onItemClick,
        onContinueClick = onContinueClick,
        onNewEpisodeClick = onNewEpisodeClick,
        onUpNextClick = onUpNextClick,
        onRemoveContinue = onRemoveContinue,
        onMarkContinueWatched = onMarkContinueWatched,
        onRemoveMyList = onRemoveMyList,
        onMarkUpNextWatched = onMarkUpNextWatched,
        onRemoveUpNext = onRemoveUpNext,
        onNearEnd = onNearEnd,
        loadFacts = loadFacts,
        onBack = focusTopBar,
        top = HomeTop(
            featured = featured,
            categories = categories,
            trailersEnabled = trailersEnabled,
            onPlay = { onPlaySomething(it, null) },
            onOpenCategory = onOpenCategory,
            onSurprise = { surprisePick(rows, featured)?.let(onItemClick) },
            onPlaySomething = { playSomethingPick(rows, featured)?.let { playPick(it, onPlaySomething) } },
            onWhatToWatch = onWhatToWatch,
            year = year,
            onYear = onYear,
            topBar = topBar,
            focusTopBar = focusTopBar,
            preferTopBarFocus = preferTopBarFocus,
            onTopBarFocusConsumed = onTopBarFocusConsumed,
        ),
    )
}

private fun playPick(pick: PlaySomethingPick, play: (CatalogItem, EpisodeTarget?) -> Unit) = when (pick) {
    is PlaySomethingPick.UpNext -> play(pick.item, EpisodeTarget(pick.episode.season, pick.episode.number))
    is PlaySomethingPick.NewEpisode -> play(pick.item, EpisodeTarget(pick.episode.season, pick.episode.number))
    is PlaySomethingPick.Continue -> {
        val season = pick.info.season
        val episode = pick.info.episode
        play(pick.item, if (season != null && episode != null) EpisodeTarget(season, episode) else null)
    }
    is PlaySomethingPick.Title -> play(pick.item, null)
}

internal val BillboardBackground: Brush get() = AppColors.ScreenGradient

/** Lo que se ve mientras carga: la portada y la primera fila asomando, en su sitio. */
@Composable
internal fun ColumnScope.BillboardSkeleton() {
    val alpha = delayedSkeletonAlpha() * skeletonPulse()
    Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer { this.alpha = alpha }) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .background(SkeletonColor, AppShapes.Card),
        )
        Box(Modifier.padding(start = ContentStart, top = 12.dp).size(190.dp, 14.dp).background(SkeletonColor, AppShapes.Badge))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = ContentStart, top = 9.dp).height(LandscapeHeight * 0.4f),
        ) {
            repeat(7) { Box(Modifier.size(LandscapeWidth, LandscapeHeight).background(SkeletonColor, AppShapes.Image)) }
        }
    }
}
