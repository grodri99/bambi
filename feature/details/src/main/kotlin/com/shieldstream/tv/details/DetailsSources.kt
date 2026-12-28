package com.shieldstream.tv.details

import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.ui.component.FocusRow
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.SideMenuItem
import com.shieldstream.tv.ui.component.TvSwitch
import com.shieldstream.tv.ui.component.fadeEdges
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.domain.SourceProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    val rows = remember(section.key) { HashMap<String, FocusRequester>() }
    var lastRow by remember(section.key) { mutableStateOf<String?>(null) }
    var brokenCandidate by remember { mutableStateOf<StreamSource?>(null) }

    // En «Todas» manda el torrent, no quién lo encontró: si llega de otro buscador, la fila (y su foco) es la misma.
    fun keyOf(source: StreamSource): String = if (section.key == ALL_SOURCES) source.torrentKey else source.id

    fun focusRows(): Boolean = listOf(lastRow, shown.firstOrNull()?.let(::keyOf)).any { id ->
        id != null && rows[id]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
    }
    // Las fuentes van llegando y se reordenan: hasta que se toca el mando, el foco sigue en la primera. Mientras no hay
    // ninguna espera en el menú: sin foco, Atrás salía de la ficha.
    val listState = key(section.key) { rememberLazyListState() }
    var touched by remember { mutableStateOf(false) }
    val first = shown.firstOrNull()?.let(::keyOf)
    LaunchedEffect(first, touched) {
        if (touched) return@LaunchedEffect
        if (first == null) {
            // El menú se compone después de este efecto: su sitio se apunta ya.
            menu.getOrPut(section.key) { FocusRequester() }.requestFocusWithRetry()
            return@LaunchedEffect
        }
        listState.scrollToItem(0)
        rows.getOrPut(first) { FocusRequester() }.requestFocusWithRetry()
    }
    // Al cerrar el menú de «fuente rota» se quedaba sin foco: vuelve a su fila o, si se ha descartado, a la primera.
    var menuOpened by remember { mutableStateOf(false) }
    LaunchedEffect(brokenCandidate) {
        if (brokenCandidate != null) {
            menuOpened = true
        } else if (menuOpened) {
            menuOpened = false
            withFrameNanos { }
            if (!focusRows()) menu[section.key]?.requestFocusWithRetry()
        }
    }

    // De la ficha solo se intuye la imagen, a la derecha: sus textos se leerían por debajo del menú.
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(0f to AppColors.Canvas, 0.5f to AppColors.Canvas, 1f to AppColors.Canvas.copy(alpha = 0.84f)))
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) touched = true
                false
            },
    ) {
        Row(Modifier.fillMaxSize().padding(start = DetailsMargin, end = DetailsMargin, top = 36.dp)) {
            Column(Modifier.width(SourcesMenuWidth).fillMaxHeight()) {
                Column(Modifier.padding(start = 16.dp, bottom = 16.dp)) {
                    Text(
                        state.details.item.title,
                        color = Color.White,
                        fontSize = 22.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.selectedEpisode?.takeIf { state.isSeries }?.let {
                        Spacer(Modifier.height(3.dp))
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
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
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
                            SideMenuItem(
                                text = entry.name,
                                selected = entry.key == section.key,
                                dimmed = entry.sources.isEmpty() && entry.key != ALL_SOURCES,
                                note = when {
                                    entry.sources.isNotEmpty() -> entry.sources.size.toString()
                                    entry.note == null -> null
                                    // «Buscando…» o el motivo, entero, se lee a la derecha.
                                    entry.name in pending -> "…"
                                    else -> "0"
                                },
                                onFocus = { current = entry.key },
                                onClick = { focusRows() },
                                modifier = Modifier.focusRequester(menu.getOrPut(entry.key) { FocusRequester() }),
                            )
                        }
                        item(key = "spanish") {
                            SourcesSwitch(
                                text = localizedStringResource(StringsR.string.details_spanish_only),
                                checked = state.spanishOnly,
                                onClick = onToggleSpanishOnly,
                                modifier = Modifier.padding(top = 14.dp),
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
                    }
                }
            }
            Spacer(Modifier.width(36.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 14.dp, bottom = 16.dp)) {
                    Text(
                        text = if (section.key != ALL_SOURCES) {
                            section.name
                        } else {
                            localizedStringResource(if (forDownload) StringsR.string.downloads_choose_source else StringsR.string.details_choose_a_source)
                        },
                        color = Color.White,
                        fontSize = 22.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // Cuántas hay ya lo dice el menú; aquí, solo si los filtros esconden alguna.
                    val total = remember(allSources) { allSources.unique().size }
                    if (section.key == ALL_SOURCES && shown.size < total) {
                        Spacer(Modifier.width(14.dp))
                        Text(
                            localizedStringResource(StringsR.string.details_sources_filtered_count, shown.size, total),
                            color = Grey,
                            fontSize = 14.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
                if (shown.isEmpty()) {
                    Text(
                        emptyMessage(state, section, allSources, showAll, forDownload),
                        color = Grey,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.weight(1f).padding(start = 14.dp, top = 4.dp),
                    )
                } else {
                    key(section.key) {
                        ProvideMinimalScroll(margin = 30.dp) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 20.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fadeEdges(listState)
                                    .throttleVerticalRepeat()
                                    .focusProperties {
                                        onEnter = { if (requestedFocusDirection == FocusDirection.Right) focusRows() }
                                    }
                                    .focusGroup(),
                            ) {
                                items(shown, key = ::keyOf) { source ->
                                    SourceRow(
                                        source = source,
                                        spanishFirst = state.spanishFirst || Lang.current == AppLanguage.ES,
                                        blocked = isBlocked(source),
                                        recommended = when {
                                            source.id != pick?.id || section.key != ALL_SOURCES -> null
                                            forDownload -> localizedStringResource(StringsR.string.downloads_recommended)
                                            else -> localizedStringResource(StringsR.string.details_plays_on_play)
                                        },
                                        // En «Todas» se dice de qué buscador viene cada una.
                                        from = source.provider.takeIf { section.key == ALL_SOURCES },
                                        onClick = { onPick(source) },
                                        onLongClick = { brokenCandidate = source },
                                        onFocus = { lastRow = keyOf(source) },
                                        modifier = Modifier.focusRequester(rows.getOrPut(keyOf(source)) { FocusRequester() }),
                                    )
                                }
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
                    modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 22.dp),
                )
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

/** Interruptor del menú de la izquierda. */
@Composable
private fun SourcesSwitch(text: String, checked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White else Color.Transparent, AppShapes.Button)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text,
            color = if (focused) Color.Black else Color.White.copy(alpha = 0.68f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        TvSwitch(checked = checked, onLight = focused)
    }
}

/** Una fuente: calidad en grande, imagen, sonido e idiomas; debajo el nombre del archivo y a la derecha lo que ocupa. */
@Composable
private fun SourceRow(
    source: StreamSource,
    spanishFirst: Boolean,
    blocked: Boolean,
    recommended: String?,
    from: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusRow(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocusChange = { if (it) onFocus() },
        contentPadding = PaddingValues(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        modifier = modifier,
    ) { rowInk, focused ->
        val ink = if (blocked) rowInk.copy(alpha = 0.45f) else rowInk
        val muted = ink.copy(alpha = ink.alpha * 0.62f)
        Text(
            source.quality.label.removeSuffix("p").takeIf { it.any(Char::isDigit) } ?: "–",
            color = ink,
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(58.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (recommended != null) {
                Text(
                    recommended,
                    color = if (focused) AppColors.AccentDark else AppColors.Accent,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Text(
                text = sourceTraits(source, blocked, spanishFirst),
                color = ink,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Enfocada, el nombre completo se desplaza en vez de cortarse con «…».
            Text(
                text = listOfNotNull(from?.takeIf { it.isNotBlank() }, source.seeders?.takeIf { it > 0 }?.let { "$it seeds" }, source.cleanTitle).joinToString(" · "),
                color = muted,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = if (focused) {
                    Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 700, repeatDelayMillis = 1500)
                } else {
                    Modifier
                },
            )
        }
        Spacer(Modifier.width(16.dp))
        if (source.sizeBytes > 0) {
            Text(
                (if (source.seasonPack) "≈ " else "") + formatSize(source.sizeBytes),
                color = muted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterEnd) {
            if (source.isCached) {
                Icon(
                    AppIcons.Bolt,
                    contentDescription = localizedStringResource(StringsR.string.details_in_your_real_debrid),
                    tint = if (focused) CachedFocused else Green,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** "Dolby Vision · Atmos · ES/EN", en el orden en que importa al elegir. */
@Composable
private fun sourceTraits(source: StreamSource, blocked: Boolean, spanishFirst: Boolean): String {
    val blockedText = localizedStringResource(StringsR.string.details_blocked_by_real_debrid)
    val unknown = localizedStringResource(StringsR.string.details_source_no_details)
    return listOfNotNull(
        blockedText.takeIf { blocked },
        source.languages.takeIf { it.isNotEmpty() }?.let { compactLanguages(it, spanishFirst = spanishFirst) },
        source.hdrType.takeIf { it != HdrType.SDR }?.label,
        // El mejor sonido que anuncia: el orden de la lista va de más a menos.
        source.audioCodecs.minByOrNull { it.ordinal }?.label,
        source.videoCodec?.label,
        "CPU".takeIf { source.softwareDecode },
    ).joinToString(" · ").ifEmpty { unknown }
}

private fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1) String.format(Locale.US, "%.1f GB", gb) else String.format(Locale.US, "%.0f MB", gb * 1024)
}

private const val ALL_SOURCES = "all"
private val SourcesMenuWidth = 252.dp
