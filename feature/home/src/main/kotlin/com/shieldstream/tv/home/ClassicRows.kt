package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.CatalogPosterCard
import com.shieldstream.tv.ui.component.ContinueCard
import com.shieldstream.tv.ui.component.LabeledPosterCard
import com.shieldstream.tv.ui.component.NewEpisodeCard
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.Top10Card
import com.shieldstream.tv.ui.component.formatEpisodeDate
import com.shieldstream.tv.ui.component.loopingItems
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.rememberLoopingRowState
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull

// Tema Clásico → las filas de carátulas verticales, con los datos del título enfocado arriba y su imagen de fondo.

@Composable
internal fun ClassicRows(
    rows: List<CatalogRow>,
    onItemClick: (CatalogItem) -> Unit,
    onRemoveContinue: (CatalogItem) -> Unit,
    onRemoveMyList: (CatalogItem) -> Unit,
    onExitTop: (() -> Unit)?,
    onNewEpisodeClick: ((CatalogItem, Episode) -> Unit)? = null,
    onContinueClick: ((CatalogItem, ContinueInfo) -> Unit)? = null,
    onUpNextClick: ((CatalogItem, Episode) -> Unit)? = null,
    onMarkUpNextWatched: ((CatalogItem, Episode) -> Unit)? = null,
    onRemoveUpNext: ((CatalogItem, Episode) -> Unit)? = null,
    onMarkContinueWatched: ((CatalogItem, ContinueInfo) -> Unit)? = null,
    onBack: () -> Unit,
    header: String? = null,
    /** Catálogo infinito: se llama al acercarse al final de una fila [CatalogRow.endless]. */
    onNearEnd: ((String) -> Unit)? = null,
    /** Edad, duración y géneros de la carátula enfocada. */
    loadFacts: suspend (CatalogItem) -> TitleFacts? = { null },
) {
    val savedFocus = rememberSaveable { mutableStateOf(firstKey(rows.first())) }
    fun validKey(key: String) = if (findByKey(rows, key) != null) key else firstKey(rows.first())
    var restoreKey by remember { mutableStateOf(Snapshot.withoutReadObservation { validKey(savedFocus.value) }) }
    // Qué título está enfocado y en qué sitio: si la fila cambia (algo que se quita o que se acaba de ver), se le sigue.
    val focusedCard = remember { mutableStateOf<FocusedCard?>(null) }
    var menu by remember { mutableStateOf<RowMenu?>(null) }
    // Al cerrar un menú, el foco vuelve a la tarjeta que lo abrió (#12).
    var menuFocusReturn by remember { mutableStateOf<String?>(null) }

    var hero by remember { mutableStateOf(Snapshot.withoutReadObservation { findByKey(rows, restoreKey) ?: rows.first().items.first() }) }
    var facts by remember { mutableStateOf<Pair<String, TitleFacts>?>(null) }
    val currentLoadFacts by rememberUpdatedState(loadFacts)
    LaunchedEffect(rows) {
        snapshotFlow { savedFocus.value }.collectLatest { key ->
            val focusKey = validKey(key)
            val item = findByKey(rows, focusKey) ?: rows.first().items.first()
            coroutineScope {
                // Mientras se pasa deprisa por la fila no se pide nada.
                delay(120)
                val loading = async { currentLoadFacts(item) }
                delay(180)
                // Se espera un poco para que salga todo a la vez; si tarda más, los datos aparecen al llegar.
                withTimeoutOrNull(FACTS_WAIT_MS) { loading.await() }?.let { facts = item.key to it }
                hero = item
                loading.await()?.let { facts = item.key to it }
            }
            // Las de al lado, para que al moverse ya estén.
            nearbyItems(rows, focusKey).forEach { currentLoadFacts(it) }
        }
    }

    val restoreRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        restoreRequester.requestFocusWithRetry()
    }
    LaunchedEffect(menuFocusReturn) {
        val key = menuFocusReturn ?: return@LaunchedEffect
        restoreKey = validKey(key)
        savedFocus.value = restoreKey
        restoreRequester.requestFocusWithRetry()
        menuFocusReturn = null
    }
    LaunchedEffect(rows) {
        val card = focusedCard.value ?: return@LaunchedEffect
        if (menu != null || findByKey(rows, savedFocus.value)?.key == card.title) return@LaunchedEffect
        restoreKey = movedKey(rows, card)
        savedFocus.value = restoreKey
        restoreRequester.requestFocusWithRetry()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(RowBackground)
            .onBackKey(enabled = true) { onBack() }
            .throttleVerticalRepeat(),
    ) {
        if (!LocalLightweightUi.current) ClassicBackdrop(hero)
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(236.dp)
                    .padding(start = ContentStart, top = 24.dp, end = 320.dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
                header?.let {
                    Text(
                        text = it.uppercase(Lang.locale),
                        fontFamily = DisplayFont,
                        fontSize = 30.sp,
                        color = AppColors.Accent,
                    )
                }
                ClassicHeroInfo(item = hero, facts = facts?.takeIf { it.first == hero.key }?.second)
            }
            ProvidePivotScroll(leading = 51.dp) {
                // Tablets: tirar hacia abajo estando arriba del todo vuelve a la portada, como ▲ con el mando.
                val backToTop = remember(onExitTop) {
                    object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                        var pulled = 0f
                        override fun onPostScroll(
                            consumed: androidx.compose.ui.geometry.Offset,
                            available: androidx.compose.ui.geometry.Offset,
                            source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
                        ): androidx.compose.ui.geometry.Offset {
                            if (available.y > 0f) {
                                pulled += available.y
                                if (pulled > 160f) { pulled = 0f; onExitTop?.invoke() }
                            } else {
                                pulled = 0f
                            }
                            return androidx.compose.ui.geometry.Offset.Zero
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .then(if (onExitTop != null) Modifier.nestedScroll(backToTop) else Modifier),
                    contentPadding = PaddingValues(bottom = 260.dp),
                ) {
                    itemsIndexed(rows, key = { _, row -> row.id }, contentType = { _, row -> row.style }) { rowIndex, row ->
                        ClassicRow(
                            row = row,
                            focusKey = restoreKey,
                            restoreRequester = restoreRequester,
                            onFocused = { virtual ->
                                savedFocus.value = keyOf(row, virtual)
                                focusedCard.value = FocusedCard(rowIndex, row.id, virtual, virtual % row.items.size, row.items[virtual % row.items.size].key)
                                if (row.endless && virtual >= row.items.size - NEAR_END_ITEMS) onNearEnd?.invoke(row.id)
                            },
                            onItemClick = onItemClick,
                            onNewEpisodeClick = onNewEpisodeClick,
                            onContinueClick = onContinueClick,
                            onUpNextClick = onUpNextClick,
                            onMenu = { menu = RowMenu(row, it) },
                            modifier = if (rowIndex == 0 && onExitTop != null) {
                                Modifier.onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                        onExitTop()
                                        true
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }
        }
        menu?.let { open ->
            RowMenuDialog(
                menu = open,
                onItemClick = onItemClick,
                onRemoveContinue = onRemoveContinue,
                onMarkContinueWatched = onMarkContinueWatched,
                onRemoveMyList = onRemoveMyList,
                onMarkUpNextWatched = onMarkUpNextWatched,
                onRemoveUpNext = onRemoveUpNext,
                onClose = {
                    menuFocusReturn = savedFocus.value
                    menu = null
                },
            )
        }
    }
}

@Composable
private fun ClassicRow(
    row: CatalogRow,
    focusKey: String?,
    restoreRequester: FocusRequester,
    onFocused: (Int) -> Unit,
    onItemClick: (CatalogItem) -> Unit,
    onNewEpisodeClick: ((CatalogItem, Episode) -> Unit)?,
    onContinueClick: ((CatalogItem, ContinueInfo) -> Unit)?,
    onUpNextClick: ((CatalogItem, Episode) -> Unit)?,
    onMenu: (CatalogItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.padding(start = ContentStart, top = 4.dp),
        ) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
            if (row.style == RowStyle.CONTINUE || row.style == RowStyle.UP_NEXT || row.style == RowStyle.MY_LIST) {
                Text(
                    text = "   " + localizedStringResource(StringsR.string.home_hold_ok_for_options),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.45f),
                )
            }
        }
        key(row.loops()) {
            // + 6 dp: lo que crece por cada lado el póster enfocado; así su borde sigue alineado con el título.
            ProvidePivotScroll(leading = ContentStart + 6.dp) {
                LazyRow(
                    state = rememberLoopingRowState(row.items.size, row.loops()),
                    contentPadding = PaddingValues(horizontal = ContentStart, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (row.style == RowStyle.TOP10) 6.dp else 12.dp),
                ) {
                    loopingItems(row.items, row.loops()) { virtual, index, item ->
                        val itemModifier = if (keyOf(row, virtual) == focusKey) Modifier.focusRequester(restoreRequester) else Modifier
                        when (row.style) {
                            RowStyle.POSTER -> CatalogPosterCard(
                                item = item,
                                onClick = { onItemClick(item) },
                                onFocused = { onFocused(virtual) },
                                newEpisodeCount = row.newEpisodeCounts[item.key] ?: 0,
                                modifier = itemModifier,
                            )
                            RowStyle.MY_LIST -> CatalogPosterCard(
                                item = item,
                                onClick = { onItemClick(item) },
                                onFocused = { onFocused(virtual) },
                                onLongClick = { onMenu(item) },
                                newEpisodeCount = row.newEpisodeCounts[item.key] ?: 0,
                                modifier = itemModifier,
                            )
                            RowStyle.CONTINUE -> {
                                val info = row.progress[item.key]
                                ContinueCard(
                                    item = item,
                                    fraction = info?.fraction ?: 0f,
                                    label = info?.label.orEmpty(),
                                    onClick = {
                                        if (info == null || onContinueClick == null) onItemClick(item)
                                        else onContinueClick(item, info)
                                    },
                                    onLongClick = { onMenu(item) },
                                    onFocused = { onFocused(virtual) },
                                    newEpisodeCount = row.newEpisodeCounts[item.key] ?: 0,
                                    modifier = itemModifier,
                                )
                            }
                            RowStyle.NEW_EPISODES -> {
                                val episode = row.newEpisodes[item.key]
                                val episodeCode = episode?.localizedCode()
                                val episodeLabel = remember(row.newEpisodes, item.key, episodeCode) {
                                    episode?.let {
                                        listOf(episodeCode.orEmpty(), formatEpisodeDate(it.airDate)).filter { part -> part.isNotEmpty() }.joinToString(" · ")
                                    }.orEmpty()
                                }
                                NewEpisodeCard(
                                    item = item,
                                    label = episodeLabel,
                                    count = row.newEpisodeCounts[item.key] ?: 1,
                                    onClick = {
                                        if (episode == null || onNewEpisodeClick == null) onItemClick(item)
                                        else onNewEpisodeClick(item, episode)
                                    },
                                    onFocused = { onFocused(virtual) },
                                    modifier = itemModifier,
                                )
                            }
                            RowStyle.UP_NEXT -> {
                                val info = row.upNext[item.key]
                                val episode = info?.episode
                                val episodeCode = episode?.localizedCode()
                                val episodeLabel = remember(row.upNext, item.key, episodeCode) {
                                    episode?.let {
                                        listOf(episodeCode.orEmpty(), it.title).filter { part -> part.isNotEmpty() }.joinToString(" · ")
                                    }.orEmpty()
                                }
                                val releaseLabel = remember(row.upNext, item.key) {
                                    formatEpisodeDate(episode?.airDate)
                                }
                                val badgeText = when (upNextBadge(info)) {
                                    UpNextBadge.NEW_SEASON -> localizedStringResource(StringsR.string.home_new_season)
                                    UpNextBadge.NEW_EPISODE -> localizedStringResource(StringsR.string.home_new_episode)
                                    UpNextBadge.UP_NEXT -> localizedStringResource(StringsR.string.home_up_next)
                                }
                                if (episode == null) {
                                    CatalogPosterCard(
                                        item = item,
                                        onClick = { onItemClick(item) },
                                        onFocused = { onFocused(virtual) },
                                        modifier = itemModifier,
                                    )
                                } else {
                                    // Bambi: póster con la etiqueta (A continuación / Nuevo episodio) y el capítulo abajo.
                                    LabeledPosterCard(
                                        item = item,
                                        badge = badgeText,
                                        badgeDot = upNextBadge(info) != UpNextBadge.UP_NEXT,
                                        label = listOf(episodeLabel, releaseLabel).filter { it.isNotEmpty() }.joinToString("\n"),
                                        onClick = {
                                            if (onUpNextClick == null) onItemClick(item)
                                            else onUpNextClick(item, episode)
                                        },
                                        onLongClick = { onMenu(item) },
                                        onFocused = { onFocused(virtual) },
                                        modifier = itemModifier,
                                    )
                                }
                            }
                            RowStyle.TOP10 -> Top10Card(
                                rank = index + 1,
                                item = item,
                                onClick = { onItemClick(item) },
                                onFocused = { onFocused(virtual) },
                                newEpisodeCount = row.newEpisodeCounts[item.key] ?: 0,
                                modifier = itemModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** La tarjeta enfocada: su fila, su sitio en ella (también contando las vueltas del bucle, [virtual]) y su título. */
internal data class FocusedCard(val rowIndex: Int, val rowId: String, val virtual: Int, val index: Int, val title: String)

/**
 * A dónde va el foco cuando cambian las filas: al mismo título o, si ya no está, al que ocupa su sitio, sin moverse a otra
 * vuelta del bucle. Si la fila ha desaparecido, a la que ocupa el suyo.
 */
internal fun movedKey(rows: List<CatalogRow>, card: FocusedCard): String {
    val row = rows.firstOrNull { it.id == card.rowId && it.items.isNotEmpty() }
        ?: return firstKey(rows.getOrNull(card.rowIndex) ?: rows.last())
    val size = row.items.size
    val index = followTitle(row.items.map { it.key }, card.title, card.index)
    if (!row.loops()) return keyOf(row, index)
    val lap = card.virtual - card.virtual % size + index
    return keyOf(row, listOf(lap - size, lap, lap + size).filter { it >= 0 }.minBy { abs(it - card.virtual) })
}

/** Lo que probablemente se enfoque después: las dos de la derecha, la de la izquierda y la primera de la fila de abajo. */
internal fun nearbyItems(rows: List<CatalogRow>, key: String): List<CatalogItem> {
    val rowId = key.substringBeforeLast('/')
    val virtual = key.substringAfterLast('/').toIntOrNull() ?: return emptyList()
    val below = rows.getOrNull(rows.indexOfFirst { it.id == rowId } + 1)
    return listOfNotNull(
        findByKey(rows, "$rowId/${virtual + 1}"),
        findByKey(rows, "$rowId/${virtual + 2}"),
        if (virtual > 0) findByKey(rows, "$rowId/${virtual - 1}") else null,
        below?.items?.firstOrNull(),
    ).distinctBy { it.key }
}

/** Con cuántos títulos de margen se pide la página siguiente. */
private const val NEAR_END_ITEMS = 8
private const val FACTS_WAIT_MS = 250L
