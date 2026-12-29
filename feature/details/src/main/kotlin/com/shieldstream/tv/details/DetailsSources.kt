package com.shieldstream.tv.details

import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.TvSwitch
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.domain.SourceProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.strings.sectionResource
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import java.util.Locale

// Ficha → lista de fuentes: estado de los buscadores, filtros y cada fuente.

/** Shows at most [max] language codes and summarises the rest, e.g. "EN/RU/IT +4". */
internal fun compactLanguages(languages: List<String>, max: Int = 3, spanishFirst: Boolean = false): String {
    // Quien ve en castellano busca «ES»: no puede quedar escondido en el «+22».
    val ordered = if (spanishFirst) languages.sortedBy { listOf("ES", "LAT").indexOf(it).takeIf { i -> i >= 0 } ?: 2 } else languages
    if (ordered.size <= max) return ordered.joinToString("/")
    return ordered.take(max).joinToString("/") + " +" + (ordered.size - max)
}

@Composable
internal fun SourcesStatus(state: DetailsUiState.Content) {
    state.message?.let {
        Text(it, color = Grey, style = MaterialTheme.typography.bodyMedium)
        return
    }
    when (val s = state.sources) {
        SourcesState.Idle -> Unit
        SourcesState.Loading -> Text(localizedStringResource(StringsR.string.details_finding_sources), color = Grey, style = MaterialTheme.typography.bodyMedium)
        is SourcesState.Error -> Text(s.message, color = Grey, style = MaterialTheme.typography.bodyMedium)
        is SourcesState.Ready -> {
            val sources = state.sourceExclusions.filter(s.sources)
                .filter { !state.spanishOnly || it.advertisesSpanishAudio }
                .distinctBy { it.infoHash.lowercase() }
            val scope = state.selectedEpisode?.takeIf { state.isSeries }?.let { localizedStringResource(StringsR.string.details_for_episode, it.localizedCode()) }.orEmpty()
            when {
                sources.isEmpty() && s.pending.isNotEmpty() -> Text(localizedStringResource(StringsR.string.details_finding_sources), color = Grey, style = MaterialTheme.typography.bodyMedium)
                sources.isEmpty() && state.spanishOnly -> Text(localizedStringResource(StringsR.string.details_no_spanish_sources_available_for_this_profile), color = Grey, style = MaterialTheme.typography.bodyMedium)
                sources.isEmpty() && s.sources.isNotEmpty() && !state.sourceExclusions.isEmpty ->
                    Text(localizedStringResource(StringsR.string.details_no_sources_match_exclusions), color = Grey, style = MaterialTheme.typography.bodyMedium)
                sources.isEmpty() -> Text(localizedStringResource(StringsR.string.details_no_sources_for, scope), color = Grey, style = MaterialTheme.typography.bodyMedium)
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        AppIcons.List,
                        contentDescription = localizedStringResource(StringsR.string.details_sources),
                        tint = Grey,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(sources.size.toString(), color = Grey, style = MaterialTheme.typography.bodyMedium)
                    val cached = sources.count { it.isCached }
                    if (cached > 0) {
                        Spacer(Modifier.width(14.dp))
                        Icon(
                            AppIcons.Bolt,
                            contentDescription = localizedStringResource(StringsR.string.details_cached),
                            tint = Grey,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(cached.toString(), color = Grey, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/** Una entrada del menú de la izquierda: todas las fuentes o las de un buscador. */
internal class SourceSection(
    val key: String,
    val name: String,
    val sources: List<StreamSource>,
    /** Qué pasa cuando no hay ninguna: buscando, no disponible, ninguna en español. */
    val note: String? = null,
)

/**
 * El menú de Fuentes: primero todas, en el orden en que las prueba «Reproducir», y luego cada buscador con las suyas (y
 * cada addon de Stremio con su nombre). [names] son los buscadores en el orden de Ajustes.
 */
internal fun sourceSections(
    sources: List<StreamSource>,
    names: List<String>,
    addonName: String,
    unavailable: Map<String, String>,
    allLabel: String,
    noneNote: String?,
): List<SourceSection> {
    val byProvider = sources.groupBy { it.provider }
    // Los addons de Stremio salen con su nombre, en el sitio de «Addon de Stremio».
    fun position(name: String): Int = names.indexOf(name).takeIf { it >= 0 }
        ?: if (byProvider[name].orEmpty().let { l -> l.isNotEmpty() && l.all { it.debrid == name } }) names.indexOf(addonName) else -1
    val finders = (byProvider.keys + unavailable.keys).distinct().sortedBy(::position).map { name ->
        val list = byProvider[name].orEmpty().distinctBy { it.id }
        SourceSection(name, name, list, if (list.isEmpty()) unavailable[name] ?: noneNote else null)
    }
    // La misma fuente puede llegar por dos buscadores: en «Todas» solo una vez.
    val all = SourceSection(ALL_SOURCES, allLabel, sources.unique())
    return listOf(all) + finders
}

@Composable
internal fun SourcesPanel(
    state: DetailsUiState.Content,
    onPick: (StreamSource) -> Unit,
    isBlocked: (StreamSource) -> Boolean,
    onToggleSpanishOnly: () -> Unit,
    onMarkBroken: (StreamSource) -> Unit,
    autoPick: StreamSource? = null,
    forDownload: Boolean = false,
) {
    if (AppColors.Classic) {
        ClassicSourcesPanel(state, onPick, isBlocked, onToggleSpanishOnly, onMarkBroken, autoPick, forDownload)
        return
    }
    val ready = state.sources as? SourcesState.Ready
    val allSources = remember(ready, state.brokenSources, forDownload) {
        ready?.sources.orEmpty().filter { !it.isMarkedBroken(state.brokenSources) && (!forDownload || it.isDownloadable) }
    }
    var showAll by remember { mutableStateOf(false) }
    val sources = remember(allSources, showAll, state.sourceExclusions, state.spanishOnly) {
        (if (showAll) allSources else state.sourceExclusions.filter(allSources))
            .filter { !state.spanishOnly || it.advertisesSpanishAudio }
    }
    val pending = ready?.pending.orEmpty()
    val names = SourceProvider.entries.map { localizedStringResource(it.sectionResource) }.distinct()
    // El buscador de castellano reparte sus fuentes en las secciones de cada sitio: no tiene la suya.
    val unavailable = (ready?.unavailable.orEmpty() + pending.associateWith { localizedStringResource(StringsR.string.details_searching) }) -
        localizedStringResource(SourceProvider.CASTELLANO.sectionResource)
    val addonName = localizedStringResource(SourceProvider.AIOSTREAMS.sectionResource)
    val allLabel = localizedStringResource(StringsR.string.details_sources_all)
    val noneNote = localizedStringResource(StringsR.string.details_none_in_spanish).takeIf { state.spanishOnly }
    val sections = remember(sources, names, addonName, unavailable, allLabel, noneNote) {
        sourceSections(sources, names, addonName, unavailable, allLabel, noneNote)
    }

    var current by remember { mutableStateOf(ALL_SOURCES) }
    // El buscador abierto puede desaparecer (se descarta su última fuente): se vuelve a todas.
    val section = sections.firstOrNull { it.key == current } ?: sections.first()
    val pick = autoPick?.takeIf { p -> sources.any { it.id == p.id } }
    // La que pondría «Reproducir» va la primera.
    val shown = remember(section, pick) {
        if (section.key == ALL_SOURCES && pick != null) listOf(pick) + section.sources.filter { !it.sameAs(pick) } else section.sources
    }

    val menu = remember { HashMap<String, FocusRequester>() }
    val cardFocus = remember { FocusRequester() }
    var brokenCandidate by remember { mutableStateOf<StreamSource?>(null) }
    // En «Todas» manda el torrent, no quién lo encontró: si llega de otro buscador, es la misma.
    val keys = remember(shown) { if (section.key == ALL_SOURCES) shown.map { it.torrentKey } else shown.map { it.id } }

    fun focusCard(): Boolean = runCatching { cardFocus.requestFocus() }.getOrDefault(false)

    // Las fuentes van llegando y se reordenan: hasta que se toca el mando, el foco sigue en la primera. Mientras no hay
    // ninguna espera en el menú: sin foco, Atrás salía de la ficha.
    var touched by remember { mutableStateOf(false) }
    val hasSources = shown.isNotEmpty()
    LaunchedEffect(hasSources) {
        if (touched) return@LaunchedEffect
        // El menú se compone después de este efecto: su sitio se apunta ya.
        (if (hasSources) cardFocus else menu.getOrPut(section.key) { FocusRequester() }).requestFocusWithRetry()
    }
    // Al cerrar el menú de «fuente rota» se quedaba sin foco: vuelve a la lista o, si era la última, al menú.
    var menuOpened by remember { mutableStateOf(false) }
    LaunchedEffect(brokenCandidate) {
        if (brokenCandidate != null) {
            menuOpened = true
        } else if (menuOpened) {
            menuOpened = false
            withFrameNanos { }
            if (!focusCard()) menu[section.key]?.requestFocusWithRetry()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.Canvas)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) touched = true
                false
            },
    ) {
        Row(Modifier.fillMaxSize().padding(start = DetailsMargin, end = DetailsMargin, top = 36.dp)) {
            Column(Modifier.width(SourcesMenuWidth).fillMaxHeight()) {
                Column(Modifier.padding(start = 16.dp, bottom = 18.dp)) {
                    if (forDownload) {
                        Text(
                            localizedStringResource(StringsR.string.downloads_choose_source),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        state.details.item.title,
                        color = Color.White,
                        fontSize = 26.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.selectedEpisode?.takeIf { state.isSeries }?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${it.localizedCode()} · ${it.title}",
                            color = Grey,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ProvideMinimalScroll(margin = 20.dp) {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusProperties {
                                onEnter = {
                                    if (requestedFocusDirection == FocusDirection.Left) runCatching { menu[section.key]?.requestFocus() }
                                }
                            }
                            .focusGroup(),
                    ) {
                        items(sections, key = { it.key }) { entry ->
                            FinderItem(
                                name = entry.name,
                                count = when {
                                    entry.sources.isNotEmpty() -> entry.sources.size.toString()
                                    entry.note == null -> null
                                    // «Buscando…» o el motivo, entero, se lee a la derecha.
                                    entry.name in pending -> "…"
                                    else -> "0"
                                },
                                selected = entry.key == section.key,
                                dimmed = entry.sources.isEmpty() && entry.key != ALL_SOURCES,
                                onFocus = { current = entry.key },
                                onClick = { focusCard() },
                                modifier = Modifier.focusRequester(menu.getOrPut(entry.key) { FocusRequester() }),
                            )
                        }
                        item(key = "line") {
                            Box(Modifier.padding(top = 12.dp, bottom = 8.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.14f)))
                        }
                        item(key = "spanish") {
                            SourcesSwitch(
                                text = localizedStringResource(StringsR.string.details_spanish_only),
                                checked = state.spanishOnly,
                                onClick = onToggleSpanishOnly,
                            )
                        }
                        if (!state.sourceExclusions.isEmpty) {
                            item(key = "excluded") {
                                SourcesSwitch(
                                    text = localizedStringResource(StringsR.string.details_apply_filters),
                                    checked = !showAll,
                                    onClick = { showAll = !showAll },
                                )
                            }
                        }
                        // Cuántas hay ya lo dice el menú; esto, solo si los filtros esconden alguna.
                        if (sources.size < allSources.size) {
                            item(key = "count") {
                                Text(
                                    localizedStringResource(
                                        StringsR.string.details_sources_filtered_count,
                                        sections.first().sources.size,
                                        remember(allSources) { allSources.unique().size },
                                    ),
                                    color = Grey,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                                )
                            }
                        }
                    }
                }
                Text(
                    text = if (ready == null) {
                        ""
                    } else {
                        localizedStringResource(if (forDownload) StringsR.string.downloads_only_ready else StringsR.string.details_hold_ok_to_mark_source_broken)
                    },
                    color = Grey.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 24.dp),
                )
            }
            Spacer(Modifier.width(40.dp))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Right) focusCard() } }
                    .focusGroup(),
            ) {
                if (hasSources) {
                    key(section.key) {
                        SourceList(
                            sources = shown,
                            keys = keys,
                            pinned = touched,
                            pickId = pick?.id,
                            recommended = localizedStringResource(if (forDownload) StringsR.string.downloads_recommended else StringsR.string.details_plays_on_play),
                            spanishFirst = state.spanishFirst || Lang.current == AppLanguage.ES,
                            isBlocked = isBlocked,
                            cardFocus = cardFocus,
                            onPick = onPick,
                            onMenu = { brokenCandidate = it },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(
                        emptyMessage(state, section, allSources, showAll, forDownload),
                        color = Grey,
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                        modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                    )
                }
            }
        }
    }
    brokenCandidate?.let { source ->
        ActionMenuDialog(
            title = source.cleanTitle,
            onDismiss = { brokenCandidate = null },
            consumeOpeningKeyRelease = true,
            actions = listOf(
                ActionMenuItem(
                    localizedStringResource(StringsR.string.details_cancel),
                    LineIcons.Close,
                ) { brokenCandidate = null },
                ActionMenuItem(
                    localizedStringResource(StringsR.string.details_mark_source_broken),
                    LineIcons.Delete,
                ) {
                    onMarkBroken(source)
                    brokenCandidate = null
                },
            ),
        )
    }
}

/** Por qué no hay nada a la derecha. */
@Composable
private fun emptyMessage(
    state: DetailsUiState.Content,
    section: SourceSection,
    allSources: List<StreamSource>,
    showAll: Boolean,
    forDownload: Boolean,
): String = when (val s = state.sources) {
    SourcesState.Idle -> localizedStringResource(StringsR.string.details_pick_an_episode_first)
    SourcesState.Loading -> localizedStringResource(StringsR.string.details_finding_sources)
    is SourcesState.Error -> s.message
    is SourcesState.Ready -> when {
        section.key != ALL_SOURCES && section.note != null -> section.note
        s.pending.isNotEmpty() -> localizedStringResource(StringsR.string.details_finding_sources)
        state.spanishOnly -> localizedStringResource(StringsR.string.details_no_spanish_sources_available_for_this_profile)
        !showAll && allSources.isNotEmpty() -> localizedStringResource(StringsR.string.details_no_sources_match_exclusions)
        forDownload && s.sources.isNotEmpty() -> localizedStringResource(StringsR.string.downloads_no_source)
        else -> localizedStringResource(StringsR.string.details_no_sources)
    }
}

private fun List<StreamSource>.unique(): List<StreamSource> =
    distinctBy { it.torrentKey }.distinctBy { it.id }

private val StreamSource.torrentKey: String get() = infoHash.lowercase().ifBlank { id }

/** Algunos buscadores decoran el nombre con dibujos («📄 Título»): fuera. */
internal val StreamSource.cleanTitle: String
    get() = title.trimStart { !it.isLetterOrDigit() && it !in "[(¡¿" }.ifEmpty { title }

private fun StreamSource.sameAs(other: StreamSource): Boolean =
    id == other.id || torrentKey == other.torrentKey

/** Un buscador en el menú: el abierto lleva la barra de color; con el foco, además, el fondo gris de la lista. */
@Composable
private fun FinderItem(
    name: String,
    count: String?,
    selected: Boolean,
    dimmed: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MenuRow(selected = selected, onFocus = onFocus, onClick = onClick, modifier = modifier) { focused ->
        val ink = when {
            focused || selected -> Color.White
            dimmed -> Color.White.copy(alpha = 0.38f)
            else -> Color.White.copy(alpha = 0.7f)
        }
        Text(
            name,
            color = ink,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            Spacer(Modifier.width(10.dp))
            Text(count, color = ink.copy(alpha = ink.alpha * 0.7f), fontSize = 14.sp, maxLines = 1)
        }
    }
}

/** Interruptor del menú de la izquierda. */
@Composable
private fun SourcesSwitch(text: String, checked: Boolean, onClick: () -> Unit) {
    MenuRow(selected = false, onFocus = {}, onClick = onClick) { focused ->
        Text(
            text,
            color = Color.White.copy(alpha = if (focused) 1f else 0.7f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        TvSwitch(checked = checked, onLight = false)
    }
}

@Composable
private fun MenuRow(
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bar = AppColors.Accent
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = if (focused) 0.13f else 0f))
            .drawBehind {
                val width = 4.dp.toPx()
                when {
                    focused -> drawRect(bar, size = Size(width, size.height))
                    selected -> {
                        val height = 24.dp.toPx()
                        drawRoundRect(bar, Offset(0f, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
                    }
                }
            }
            .onFocusChanged {
                val gained = it.isFocused && !focused
                focused = it.isFocused
                if (gained) onFocus()
            }
            .tvClickable(onClick = onClick)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
    ) { content(focused) }
}

internal fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1) String.format(Locale.US, "%.1f GB", gb) else String.format(Locale.US, "%.0f MB", gb * 1024)
}

private const val ALL_SOURCES = "all"
private val SourcesMenuWidth = 252.dp
