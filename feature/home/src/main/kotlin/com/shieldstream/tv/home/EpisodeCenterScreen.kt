package com.shieldstream.tv.home

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.shieldstream.tv.model.ShowEpisodeStatus
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.ActionMenuDialog
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.shieldstream.tv.ui.component.CardFacts
import com.shieldstream.tv.ui.component.GridCard
import com.shieldstream.tv.ui.component.keepHorizontalFocus
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.ui.component.LandscapeWidth
import com.shieldstream.tv.ui.component.formatEpisodeDate

@Composable
fun EpisodeCenterScreen(
    onOpenEpisode: (CatalogItem, Episode) -> Unit,
    viewModel: EpisodeCenterViewModel = hiltViewModel(),
    /** Va en la carátula a la que se baja desde el menú: la última en la que se estuvo o la primera. */
    lastCard: FocusRequester = remember { FocusRequester() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Mantener OK en una serie: descartar sus episodios nuevos o quitarla de Episodios.
    var menuFor by remember { mutableStateOf<ShowEpisodeStatus?>(null) }
    // Al volver de una ficha o al cerrar el menú, el foco sigue en la serie de antes (#12).
    var lastKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(menuFor == null, state is EpisodeCenterUiState.Content) {
        if (menuFor != null) return@LaunchedEffect
        val content = state as? EpisodeCenterUiState.Content ?: return@LaunchedEffect
        if (lastKey == null) return@LaunchedEffect
        // Descartada o quitada: a la primera que quede.
        val keys = content.focusKeys()
        if (lastKey !in keys) lastKey = keys.firstOrNull() ?: return@LaunchedEffect
        lastCard.requestFocusWithRetry()
    }
    LaunchedEffect(Unit) { viewModel.activate() }
    // Sin margen lateral en la columna: lo lleva cada texto y las filas como contentPadding, para que el
    // póster enfocado (crece al enfocarse) no quede cortado por el borde izquierdo de la fila.
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Text(
            text = localizedStringResource(StringsR.string.home_episodes),
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = EdgeStart),
        )
        Spacer(Modifier.height(16.dp))
        when (val s = state) {
            EpisodeCenterUiState.Loading -> Text(localizedStringResource(StringsR.string.home_finding_episodes), color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = EdgeStart))
            is EpisodeCenterUiState.Content -> {
                if (s.available.isEmpty() && s.upcoming.isEmpty()) {
                    Text(
                        text = localizedStringResource(StringsR.string.home_no_recent_or_upcoming_episodes_in_your),
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = EdgeStart, end = EdgeEnd),
                    )
                } else {
                    val entryKey = lastKey ?: s.available.firstOrNull()?.let { "new:" + it.item.key } ?: ("soon:" + s.upcoming.first().item.key)
                    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
                        if (s.available.isNotEmpty()) {
                            item(key = "available_header") {
                                SectionTitle(localizedStringResource(StringsR.string.home_available_now) + " · ${s.newEpisodeCount}")
                            }
                            item(key = "available_row") {
                                LazyRow(
                                    modifier = Modifier.keepHorizontalFocus(),
                                    contentPadding = PaddingValues(start = EdgeStart, end = EdgeEnd, top = 14.dp, bottom = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(s.available, key = { it.item.key }) { status ->
                                        val episode = status.availableEpisodes.first()
                                        val episodeCode = episode.localizedCode()
                                        val label = remember(episode, episodeCode) { episodeLabel(episode, episodeCode) }
                                        EpisodeCard(
                                            item = status.item,
                                            facts = viewModel.cardFacts,
                                            label = label,
                                            pill = newEpisodesPill(status.availableEpisodes.size),
                                            onClick = { onOpenEpisode(status.item, episode) },
                                            onLongClick = { menuFor = status },
                                            onFocused = { lastKey = "new:" + status.item.key },
                                            modifier = if (entryKey == "new:" + status.item.key) Modifier.focusRequester(lastCard) else Modifier,
                                        )
                                    }
                                }
                            }
                        }
                        if (s.upcoming.isNotEmpty()) {
                            item(key = "upcoming_header") {
                                Spacer(Modifier.height(20.dp))
                                SectionTitle(localizedStringResource(StringsR.string.home_next_30_days))
                            }
                            item(key = "upcoming_row") {
                                LazyRow(
                                    modifier = Modifier.keepHorizontalFocus(),
                                    contentPadding = PaddingValues(start = EdgeStart, end = EdgeEnd, top = 14.dp, bottom = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(s.upcoming, key = { it.item.key }) { status ->
                                        val episode = status.upcomingEpisode!!
                                        val episodeCode = episode.localizedCode()
                                        val label = remember(episode, episodeCode) { episodeLabel(episode, episodeCode) }
                                        EpisodeCard(
                                            item = status.item,
                                            facts = viewModel.cardFacts,
                                            label = label,
                                            pill = null,
                                            onClick = { onOpenEpisode(status.item, episode) },
                                            onLongClick = { menuFor = status },
                                            onFocused = { lastKey = "soon:" + status.item.key },
                                            modifier = if (entryKey == "soon:" + status.item.key) Modifier.focusRequester(lastCard) else Modifier,
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "dismiss_hint") {
                            Text(
                                text = localizedStringResource(StringsR.string.home_hold_ok_to_dismiss),
                                color = Color.White.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = EdgeStart),
                            )
                        }
                    }
                }
            }
        }
    }
    menuFor?.let { status ->
        // El foco pasa a la de al lado: la suya desaparece en cuanto se guarda el cambio.
        val leave: () -> Unit = {
            (state as? EpisodeCenterUiState.Content)?.let { content ->
                lastKey = neighbourOf(content.focusKeys(), lastKey, status.item.key) ?: lastKey
            }
            menuFor = null
        }
        val dismissText = localizedStringResource(StringsR.string.home_dismiss_new_episodes)
        val hideText = localizedStringResource(StringsR.string.home_remove_from_episodes)
        ActionMenuDialog(
            title = status.item.title,
            actions = buildList {
                if (status.availableEpisodes.isNotEmpty()) {
                    add(ActionMenuItem(dismissText, AppIcons.Check) { leave(); viewModel.dismiss(status) })
                }
                add(ActionMenuItem(hideText, null) { leave(); viewModel.hide(status) })
            },
            onDismiss = { menuFor = null },
            consumeOpeningKeyRelease = true,
        )
    }
}

private fun EpisodeCenterUiState.Content.focusKeys(): List<String> =
    available.map { "new:" + it.item.key } + upcoming.map { "soon:" + it.item.key }

/** La carátula siguiente a [current] que no es de [showKey] (o la anterior, si era la última); null si no queda otra. */
internal fun neighbourOf(keys: List<String>, current: String?, showKey: String): String? {
    val index = keys.indexOf(current).coerceAtLeast(0)
    return (keys.drop(index + 1) + keys.take(index).reversed()).firstOrNull { it.substringAfter(':') != showKey }
}

/** Carátula con el capítulo y su fecha debajo. */
@Composable
private fun EpisodeCard(
    item: CatalogItem,
    facts: CardFacts,
    label: String,
    pill: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(Modifier.width(LandscapeWidth)) {
        GridCard(
            item = item,
            facts = facts,
            pill = pill,
            pillDot = pill != null,
            // Dos filas por pantalla con el capítulo debajo: en vertical no caben.
            poster = false,
            onClick = onClick,
            onLongClick = onLongClick,
            onFocused = onFocused,
            modifier = modifier,
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 12.5.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = Color.White,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(start = EdgeStart),
    )
}

private val EdgeStart = ContentStart
private val EdgeEnd = 36.dp

private fun episodeLabel(episode: Episode, episodeCode: String): String =
    listOf(episodeCode, formatEpisodeDate(episode.airDate)).filter { it.isNotBlank() }.joinToString(" · ")
