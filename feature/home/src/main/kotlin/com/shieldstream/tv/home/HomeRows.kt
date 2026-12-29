package com.shieldstream.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.strings.localizedPluralResource
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.CardFacts
import com.shieldstream.tv.ui.component.ContinueLandscapeCard
import com.shieldstream.tv.ui.component.LandscapeCard
import com.shieldstream.tv.ui.component.LandscapeHeight
import com.shieldstream.tv.ui.component.LandscapeWidth
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.Top10LandscapeCard
import com.shieldstream.tv.ui.component.Top10NumberWidth
import com.shieldstream.tv.ui.component.firstVirtualIndex
import com.shieldstream.tv.ui.component.focusFrame
import com.shieldstream.tv.ui.component.formatEpisodeDate
import com.shieldstream.tv.ui.component.keepHorizontalFocus
import com.shieldstream.tv.ui.component.loopingItems
import com.shieldstream.tv.ui.component.rememberLoopingRowState
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.shouldLoop

// Inicio → cada fila de carátulas horizontales, los menús de sus tarjetas y las claves del foco.

/** Menú abierto (mantener OK) sobre [item], una carátula de [row]. */
internal data class RowMenu(val row: CatalogRow, val item: CatalogItem)

@Composable
internal fun RowMenuDialog(
    menu: RowMenu,
    onItemClick: (CatalogItem) -> Unit,
    onRemoveContinue: (CatalogItem) -> Unit,
    onMarkContinueWatched: ((CatalogItem, ContinueInfo) -> Unit)?,
    onRemoveMyList: (CatalogItem) -> Unit,
    onMarkUpNextWatched: ((CatalogItem, Episode) -> Unit)?,
    onRemoveUpNext: ((CatalogItem, Episode) -> Unit)?,
    onClose: () -> Unit,
) {
    val row = menu.row
    val item = menu.item
    val details = {
        onClose()
        onItemClick(item)
    }
    fun change(action: () -> Unit): () -> Unit = {
        action()
        onClose()
    }
    when (row.style) {
        RowStyle.CONTINUE -> ContinueActions(
            item = item,
            onDetails = details,
            onRemove = change { onRemoveContinue(item) },
            onMarkWatched = row.progress[item.key]?.takeIf { onMarkContinueWatched != null }?.let { info ->
                change { onMarkContinueWatched?.invoke(item, info) }
            },
            onCancel = onClose,
        )
        RowStyle.UP_NEXT -> row.upNext[item.key]?.episode?.let { episode ->
            UpNextActions(
                item = item,
                onDetails = details,
                onMarkWatched = change { onMarkUpNextWatched?.invoke(item, episode) },
                onRemove = change { onRemoveUpNext?.invoke(item, episode) },
                onCancel = onClose,
            )
        }
        else -> MyListActions(item = item, onDetails = details, onRemove = change { onRemoveMyList(item) }, onCancel = onClose)
    }
}

@Composable
private fun ContinueActions(
    item: CatalogItem,
    onDetails: () -> Unit,
    onRemove: () -> Unit,
    onMarkWatched: (() -> Unit)?,
    onCancel: () -> Unit,
) = ActionMenuDialog(
    title = item.title,
    onDismiss = onCancel,
    consumeOpeningKeyRelease = true,
    actions = listOfNotNull(
        ActionMenuItem(localizedStringResource(StringsR.string.home_cancel), LineIcons.Close, onCancel),
        ActionMenuItem(localizedStringResource(StringsR.string.home_view_details), AppIcons.List, onDetails),
        onMarkWatched?.let { ActionMenuItem(localizedStringResource(StringsR.string.home_mark_as_watched), LineIcons.Eye, it) },
        ActionMenuItem(localizedStringResource(StringsR.string.home_remove), LineIcons.Delete, onRemove),
    ),
)

@Composable
private fun UpNextActions(
    item: CatalogItem,
    onDetails: () -> Unit,
    onMarkWatched: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) = ActionMenuDialog(
    title = item.title,
    onDismiss = onCancel,
    consumeOpeningKeyRelease = true,
    actions = listOf(
        ActionMenuItem(localizedStringResource(StringsR.string.home_cancel), LineIcons.Close, onCancel),
        ActionMenuItem(localizedStringResource(StringsR.string.home_view_details), AppIcons.List, onDetails),
        ActionMenuItem(localizedStringResource(StringsR.string.home_mark_watched), LineIcons.Eye, onMarkWatched),
        ActionMenuItem(localizedStringResource(StringsR.string.home_remove), LineIcons.Delete, onRemove),
    ),
)

/** Título de la fila y su hueco: lo que hay entre lo alto de la fila y sus carátulas. */
internal val RowHeaderHeight = 26.dp

/** Capítulo del que habla la fila (nuevo, por llegar o el que toca), con su fecha; null si la fila no va de eso. */
@Composable
internal fun episodeLine(row: CatalogRow, item: CatalogItem): String? {
    val episode = when (row.style) {
        RowStyle.NEW_EPISODES -> row.newEpisodes[item.key]
        RowStyle.UP_NEXT -> row.upNext[item.key]?.episode
        else -> null
    } ?: return null
    return listOf(episode.localizedCode(), episode.title, formatEpisodeDate(episode.airDate))
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
}

/** Etiqueta de la carátula: capítulos nuevos, temporada nueva, "Próximamente" o su puesto en el Top 10. */
@Composable
private fun cardPill(row: CatalogRow, item: CatalogItem, rank: Int?): String? {
    val count = row.newEpisodeCounts[item.key]
    return when {
        row.style == RowStyle.UP_NEXT -> when (upNextBadge(row.upNext[item.key])) {
            UpNextBadge.NEW_SEASON -> localizedStringResource(StringsR.string.home_new_season)
            UpNextBadge.NEW_EPISODE -> localizedStringResource(StringsR.string.home_new_episode)
            UpNextBadge.UP_NEXT -> null
        }
        row.style == RowStyle.NEW_EPISODES && count == 0 -> localizedStringResource(StringsR.string.coming_soon)
        row.style == RowStyle.NEW_EPISODES || (count ?: 0) > 0 -> (count ?: 1).let {
            localizedPluralResource(StringsR.plurals.poster_new_episodes, it, it)
        }
        // En su propia fila ya lleva el número al lado.
        rank != null && row.style != RowStyle.TOP10 -> rankLabel(item, rank)
        else -> null
    }
}

/** "N.º 2 en películas". */
@Composable
internal fun rankLabel(item: CatalogItem, rank: Int): String = localizedStringResource(
    if (item.type == MediaType.TV) StringsR.string.home_rank_series else StringsR.string.home_rank_movies,
    rank,
)

/** Puesto de cada título en las filas de Top 10. */
internal fun topRanks(rows: List<CatalogRow>): Map<String, Int> = buildMap {
    rows.filter { it.style == RowStyle.TOP10 }.forEach { row ->
        row.items.forEachIndexed { index, item -> if (item.key !in this) put(item.key, index + 1) }
    }
}

/**
 * Fila de carátulas horizontales. El marco blanco está quieto a la izquierda y las carátulas se paran debajo de él, así
 * que la enfocada siempre está en el mismo sitio.
 */
@Composable
internal fun CatalogRowView(
    row: CatalogRow,
    facts: CardFacts,
    /** Puestos del Top 10 ([topRanks]). */
    ranks: Map<String, Int>,
    /** Va en la carátula en la que se quedó la fila. */
    rowRequester: FocusRequester,
    screenWidth: Dp,
    onFocused: (Int) -> Unit,
    onItemClick: (CatalogItem) -> Unit,
    onNewEpisodeClick: ((CatalogItem, Episode) -> Unit)?,
    onContinueClick: ((CatalogItem, ContinueInfo) -> Unit)?,
    onUpNextClick: ((CatalogItem, Episode) -> Unit)?,
    onMenu: (RowMenu) -> Unit,
) {
    val leading = if (row.style == RowStyle.TOP10) ContentStart + Top10NumberWidth else ContentStart
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = ContentStart, bottom = 5.dp).height(RowHeaderHeight - 5.dp),
        ) {
            Text(
                text = row.title,
                fontSize = 15.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            // Solo en la fila enfocada: repetido en todas ensucia la página.
            if (focused && (row.style == RowStyle.CONTINUE || row.style == RowStyle.UP_NEXT || row.style == RowStyle.MY_LIST)) {
                Text(
                    text = "   " + localizedStringResource(StringsR.string.home_hold_ok_for_options),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.45f),
                    maxLines = 1,
                )
            }
        }
        key(row.loops()) {
            val state = rememberLoopingRowState(row.items.size, row.loops())
            // La carátula en la que se quedó: a la que se vuelve al subir o bajar hasta esta fila.
            var stopped by rememberSaveable { mutableIntStateOf(state.firstVisibleItemIndex) }
            var stoppedAt by rememberSaveable { mutableIntStateOf(0) }
            var stoppedKey by rememberSaveable { mutableStateOf(row.items.firstOrNull()?.key) }
            if (!row.loops() && stopped >= row.items.size) stopped = row.items.lastIndex.coerceAtLeast(0)
            // La fila cambia (se ha visto o quitado algo, o ha sincronizado): se sigue al título, no a su posición. En
            // las que dan la vuelta, además, con otro número de títulos cada posición pasa a ser de otro.
            val keys = remember(row.items) { row.items.map { it.key } }
            LaunchedEffect(keys) {
                if (keys.isEmpty() || keys[stopped % keys.size] == stoppedKey) return@LaunchedEffect
                val index = followTitle(keys, stoppedKey, stoppedAt)
                val target = if (row.loops()) stopped - stopped % keys.size + index else index
                stopped = target
                stoppedAt = index
                stoppedKey = keys[index]
                state.scrollToItem(target)
                withFrameNanos { }
                if (focused) rowRequester.requestFocusWithRetry()
            }
            Box {
                ProvidePivotScroll(leading = leading) {
                    LazyRow(
                        state = state,
                        contentPadding = PaddingValues(
                            start = ContentStart,
                            // Las filas que no dan la vuelta también llegan con la última hasta el marco.
                            end = if (row.loops()) ContentStart else (screenWidth - leading - LandscapeWidth).coerceAtLeast(ContentStart),
                        ),
                        horizontalArrangement = Arrangement.spacedBy(CardGap),
                        modifier = Modifier.onFocusChanged { focused = it.hasFocus }.keepHorizontalFocus(),
                    ) {
                        loopingItems(row.items, row.loops()) { virtual, index, item ->
                            val isStopped by remember(virtual) { derivedStateOf { stopped == virtual } }
                            LaunchedEffect(item.key) { facts.ensure(item) }
                            RowCard(
                                row = row,
                                index = index,
                                item = item,
                                facts = facts,
                                rank = ranks[item.key],
                                modifier = if (isStopped) Modifier.focusRequester(rowRequester) else Modifier,
                                onFocused = {
                                    stopped = virtual
                                    stoppedAt = index
                                    stoppedKey = item.key
                                    onFocused(virtual)
                                },
                                onItemClick = onItemClick,
                                onNewEpisodeClick = onNewEpisodeClick,
                                onContinueClick = onContinueClick,
                                onUpNextClick = onUpNextClick,
                                onMenu = { onMenu(RowMenu(row, item)) },
                            )
                        }
                    }
                }
                // Marco quieto: las carátulas pasan por debajo.
                if (focused) Box(Modifier.offset(x = leading).size(LandscapeWidth, LandscapeHeight).focusFrame())
            }
        }
    }
}

private val CardGap = 6.dp

@Composable
private fun RowCard(
    row: CatalogRow,
    index: Int,
    item: CatalogItem,
    facts: CardFacts,
    rank: Int?,
    modifier: Modifier,
    onFocused: () -> Unit,
    onItemClick: (CatalogItem) -> Unit,
    onNewEpisodeClick: ((CatalogItem, Episode) -> Unit)?,
    onContinueClick: ((CatalogItem, ContinueInfo) -> Unit)?,
    onUpNextClick: ((CatalogItem, Episode) -> Unit)?,
    onMenu: () -> Unit,
) {
    val art = facts.art(item)
    val pill = cardPill(row, item, rank)
    // El punto rojo es para lo nuevo; el puesto en el Top 10 va sin él.
    val pillDot = pill != null && (row.newEpisodeCounts[item.key] ?: if (row.style == RowStyle.UP_NEXT) 1 else 0) > 0
    when (row.style) {
        RowStyle.CONTINUE -> {
            val info = row.progress[item.key]
            ContinueLandscapeCard(
                item = item,
                art = art,
                fraction = info?.fraction ?: 0f,
                pill = pill,
                pillDot = pillDot,
                onClick = { if (info == null || onContinueClick == null) onItemClick(item) else onContinueClick(item, info) },
                onLongClick = onMenu,
                onFocused = onFocused,
                modifier = modifier,
            )
        }
        RowStyle.TOP10 -> Top10LandscapeCard(
            rank = index + 1,
            item = item,
            art = art,
            pill = pill,
            pillDot = pillDot,
            onClick = { onItemClick(item) },
            onFocused = onFocused,
            modifier = modifier,
        )
        else -> {
            val newEpisode = row.newEpisodes[item.key].takeIf { row.style == RowStyle.NEW_EPISODES }
            val upNext = row.upNext[item.key]?.episode.takeIf { row.style == RowStyle.UP_NEXT }
            LandscapeCard(
                item = item,
                art = art,
                pill = pill,
                pillDot = pillDot,
                onClick = {
                    when {
                        newEpisode != null && onNewEpisodeClick != null -> onNewEpisodeClick(item, newEpisode)
                        upNext != null && onUpNextClick != null -> onUpNextClick(item, upNext)
                        else -> onItemClick(item)
                    }
                },
                onLongClick = onMenu.takeIf { row.style == RowStyle.MY_LIST || upNext != null },
                onFocused = onFocused,
                modifier = modifier,
            )
        }
    }
}

internal fun keyOf(row: CatalogRow, virtual: Int) = "${row.id}/$virtual"

/** Las filas del catálogo infinito no dan la vuelta: crecen al llegar al final. */
internal fun CatalogRow.loops(): Boolean = !endless && shouldLoop(items.size)

private fun CatalogRow.firstVirtual(size: Int = items.size): Int = if (!endless && shouldLoop(size)) firstVirtualIndex(size) else 0

internal fun firstKey(row: CatalogRow) = keyOf(row, row.firstVirtual())

internal fun findByKey(rows: List<CatalogRow>, key: String?): CatalogItem? {
    if (key == null) return null
    val row = rows.firstOrNull { it.id == key.substringBeforeLast('/') } ?: return null
    if (row.items.isEmpty()) return null
    val virtual = key.substringAfterLast('/').toIntOrNull() ?: return null
    if (!row.loops() && virtual >= row.items.size) return null
    return row.items[virtual % row.items.size]
}

/**
 * En qué posición queda el foco de una fila que ha cambiado: donde esté ahora su título ([title]) o, si ya no está, en el
 * que ocupa su sitio. En la primera se queda en la primera: ahí entra lo último que se ha visto.
 */
internal fun followTitle(keys: List<String>, title: String?, index: Int): Int = when {
    index == 0 -> 0
    else -> keys.indexOf(title).takeIf { it >= 0 } ?: index.coerceAtMost(keys.lastIndex)
}
