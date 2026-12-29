package com.shieldstream.tv.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CreditScene
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.SourceMemory
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Una opción de la ficha: en el diseño nuevo van en lista y en el Clásico, en fila. */
class DetailAction(val label: String, val icon: ImageVector?, val primary: Boolean = false, val onClick: () -> Unit)

/** Todavía no se ha emitido. */
fun Episode.isUpcoming(): Boolean = airDate?.takeIf { it.isNotBlank() }?.let { it > LocalDate.now().toString() } == true

/** La release recordada, delante si está lista; el resto, en su orden. */
fun List<DesktopSource>.preferring(signature: String?, spanishOnly: Boolean): List<DesktopSource> {
    if (signature == null) return this
    val streams = mapNotNull { it.stream }
    val first = SourceMemory.prefer(streams, signature) { it.isCached && (!spanishOnly || it.advertisesSpanishAudio) }.firstOrNull() ?: return this
    val best = firstOrNull { it.stream === first } ?: return this
    return if (best === first()) this else listOf(best) + filter { it !== best }
}

class EpisodesBlock(
    val item: CatalogItem,
    val seasons: List<SeasonInfo>,
    val season: Int?,
    val onSeason: (Int) -> Unit,
    val list: Load<List<Episode>>,
    val selected: Episode?,
    val library: LibraryStore,
    val hideSpoilers: Boolean,
    val downloads: DownloadManager?,
    val onPlay: (Episode) -> Unit,
    val onSources: (Episode) -> Unit,
    val onDownload: (Episode) -> Unit,
    val onWatched: (List<Episode>, Boolean) -> Unit,
    val onDownloadSeason: ((List<Episode>) -> Unit)?,
)

/** La ficha nueva: la imagen arriba a la derecha, los datos y las opciones en lista a la izquierda y lo demás en filas. */
@Composable
internal fun ModernDetails(
    full: CatalogItem,
    info: TitleDetails?,
    actions: List<DetailAction>,
    lists: @Composable () -> Unit,
    rating: @Composable () -> Unit,
    episodes: EpisodesBlock?,
    similar: List<CatalogItem>,
    cast: List<CastMember>,
    onPerson: (CastMember) -> Unit,
    onOpen: (CatalogItem) -> Unit,
) {
    val state = rememberLazyListState()
    Box(Modifier.fillMaxSize().background(BambiColors.Background)) {
        // La imagen se queda quieta y se apaga al bajar.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (state.firstVisibleItemIndex > 0) 0.18f else (1f - state.firstVisibleItemScrollOffset / 700f).coerceIn(0.18f, 1f) }) {
            RemoteImage(full.backdropUrl, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.84f), alignment = Alignment.TopCenter)
            Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.84f).background(Brush.horizontalGradient(0f to BambiColors.Background, 0.4f to BambiColors.Background.copy(alpha = 0.3f), 0.7f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 0.13f to Color.Transparent, 0.45f to Color.Transparent, 0.84f to BambiColors.Background)))
        }
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = 118.dp, bottom = 56.dp)) {
            item(key = "info") {
                Column(Modifier.padding(start = 48.dp).widthIn(max = 640.dp)) {
                    if (info?.logoUrl != null) {
                        LogoImage(info.logoUrl, Modifier.height(140.dp).widthIn(max = 520.dp).fillMaxWidth(), alignment = Alignment.BottomStart, placeholder = {})
                    } else {
                        Text(full.title, color = Color.White, fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val parts = listOfNotNull(
                            info?.releaseDate?.let { formatDate(it) } ?: full.year?.toString(),
                            if (episodes != null) info?.seasons?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" }
                            else info?.runtimeMinutes?.takeIf { it > 0 }?.let(::runtimeLabel),
                        )
                        Text(parts.joinToString("  •  "), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        info?.ageRating?.let { AgeBadge(it) }
                        if (episodes == null) info?.runtimeMinutes?.takeIf { it > 0 }?.let { EndsAt(it) }
                    }
                    RatingsLine(full, info)
                    info?.genres?.take(4)?.takeIf { it.isNotEmpty() }?.let { Fact(it.joinToString("  ·  ")) }
                    info?.madeBy?.let { Fact(it) }
                    info?.creditScene?.let { Fact(if (it == CreditScene.AFTER) "★  Escena al acabar los créditos" else "★  Escena en mitad de los créditos", BambiColors.Gold) }
                    info?.nextEpisode?.takeIf { it.isUpcoming() }?.let {
                        Fact("${formatDate(it.airDate!!)}: T${it.season} E${it.number}" + it.title.takeIf { t -> t.isNotBlank() }?.let { t -> " · $t" }.orEmpty(), Color.White)
                    }
                    Text(
                        full.overview, color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp, lineHeight = 25.sp, maxLines = 7, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
            item(key = "actions") {
                Column(Modifier.padding(start = 40.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val first = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                    actions.forEachIndexed { i, a -> OptionLine(a, if (i == 0) Modifier.focusRequester(first) else Modifier) }
                    lists()
                    Box(Modifier.padding(start = 8.dp)) { rating() }
                }
            }
            if (episodes != null) item(key = "episodes") { Episodes(episodes) }
            if (similar.isNotEmpty()) item(key = "similar") { RowSection(HomeRow("Más como esto", similar), onOpen) }
            info?.saga?.let { saga -> item(key = "saga") { RowSection(saga, { if (it.key != full.key) onOpen(it) }) } }
            if (cast.isNotEmpty()) item(key = "cast") { Box(Modifier.padding(start = 48.dp, end = 48.dp)) { CastRow(cast, onPerson) } }
        }
    }
}

@Composable
private fun Fact(text: String, color: Color = Color.White.copy(alpha = 0.72f)) = Text(text, color = color, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 7.dp))

/** «Termina a las 23:40», si se empieza ahora. */
@Composable
internal fun EndsAt(minutes: Int) {
    val end = LocalTime.now().plusMinutes(minutes.toLong()).format(DateTimeFormatter.ofPattern("H:mm"))
    Text("Termina a las $end", color = BambiColors.Muted, fontSize = 14.sp)
}

/** TMDB, IMDb y, con MDBList, Rotten Tomatoes, Metacritic y Letterboxd. */
@Composable
internal fun RatingsLine(item: CatalogItem, info: TitleDetails?) {
    val others = info?.ratings
    val imdb = info?.imdbRating ?: others?.imdb?.let { "%.1f".format(it) }
    fun score(value: Float) = "%.1f".format(value).replace('.', ',')
    val list = listOfNotNull(
        item.rating?.takeIf { it > 0f }?.let { Triple("TMDB", score(it), Color(0xFF01B4E4)) },
        imdb?.let { Triple("IMDb", it.replace('.', ','), Color(0xFFF5C518)) },
        others?.rottenTomatoes?.let { Triple("Rotten Tomatoes", "$it %", Color(0xFFFA5B3C)) },
        others?.metacritic?.let { Triple("Metacritic", "$it", Color(0xFF66CC33)) },
        others?.letterboxd?.let { Triple("Letterboxd", score(it), Color(0xFF00C030)) },
    )
    if (list.isEmpty()) return
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        list.forEach { (site, value, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(site, color = Color.Black, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(color, BambiShapes.Badge).padding(horizontal = 5.dp, vertical = 2.dp))
                Spacer(Modifier.width(6.dp))
                Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun OptionLine(action: DetailAction, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val white = hot || action.primary
    Row(
        modifier.width(360.dp).height(48.dp).clip(BambiShapes.Control)
            .background(if (hot) Color.White else if (action.primary) Color.White.copy(alpha = 0.92f) else Color.Transparent)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = action.onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (white) Color.Black else Color.White
        action.icon?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(16.dp))
        Text(action.label, color = ink, fontSize = 16.sp, fontWeight = if (white) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Episodes(block: EpisodesBlock) {
    Column(Modifier.padding(top = 30.dp)) {
        BambiLazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 48.dp), arrows = false) {
            items(block.seasons, key = { it.number }) { s ->
                val on = s.number == block.season
                val interaction = remember { MutableInteractionSource() }
                val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
                Text(
                    s.name.ifBlank { "Temporada ${s.number}" }, color = if (on || hot) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(BambiShapes.Pill).background(if (on || hot) Color.White else BambiColors.SurfaceHigh).hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null) { block.onSeason(s.number) }.padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }
        when (val l = block.list) {
            Load.Loading -> Text("Cargando episodios…", color = BambiColors.Muted, modifier = Modifier.padding(start = 48.dp, top = 16.dp))
            is Load.Failed -> Text("No se han podido cargar los episodios. Revisa la conexión y vuelve a elegir la temporada.", color = BambiColors.Text, modifier = Modifier.padding(start = 48.dp, top = 16.dp))
            is Load.Ok -> {
                Row(Modifier.padding(start = 48.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val aired = l.value.filter { !it.isUpcoming() }
                    val watched = aired.count { block.watched(it) }
                    val facts = listOfNotNull(
                        "$watched/${l.value.size} vistos",
                        block.seasons.firstOrNull { it.number == block.season }?.airDate?.let { "Estreno: " + formatDate(it, long = true) },
                    )
                    Text(facts.joinToString("  ·  "), color = BambiColors.Muted, fontSize = 14.sp)
                    if (aired.isNotEmpty()) GhostButton(if (watched == aired.size) "Marcar como no vista" else "Marcar temporada vista") { block.onWatched(aired, watched != aired.size) }
                    block.onDownloadSeason?.let { GhostButton("Descargar temporada") { it(l.value) } }
                }
                val row = rememberLazyListState()
                val target = l.value.indexOfFirst { !it.isUpcoming() && !block.watched(it) }
                LaunchedEffect(block.season, l.value.size) { if (target > 0) row.scrollToItem(target) }
                BambiLazyRow(Modifier.padding(top = 8.dp), state = row, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(l.value, key = { "${it.season}x${it.number}" }) { ep -> EpisodeCard(ep, block) }
                }
            }
        }
    }
}

private fun EpisodesBlock.watched(e: Episode): Boolean = library.progressFor(item, e.season, e.number)?.finished == true

@Composable
private fun EpisodeCard(ep: Episode, block: EpisodesBlock) {
    val interaction = remember { MutableInteractionSource() }
    val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val progress = block.library.progressFor(block.item, ep.season, ep.number)
    val watched = progress?.finished == true
    val upcoming = ep.isUpcoming()
    val download = block.downloads?.of(block.item, ep.season, ep.number)
    ContextMenuArea(items = {
        listOfNotNull(
            ContextMenuItem("Ver fuentes") { block.onSources(ep) },
            if (block.downloads != null && download == null) ContextMenuItem("Descargar") { block.onDownload(ep) } else null,
            ContextMenuItem(if (watched) "Marcar como no visto" else "Marcar como visto") { block.onWatched(listOf(ep), !watched) },
        )
    }) {
        Column(Modifier.width(292.dp).hoverable(interaction).clickable(interactionSource = interaction, indication = null) { block.onPlay(ep) }) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(BambiShapes.Poster).background(BambiColors.Placeholder)
                    .border(if (hot) 2.dp else 1.dp, if (hot) Color.White else BambiColors.Stroke, BambiShapes.Poster),
            ) {
                RemoteImage(ep.stillUrl, Modifier.fillMaxSize().then(if (block.hideSpoilers && !watched) Modifier.blur(18.dp) else Modifier))
                if (hot) Box(Modifier.align(Alignment.Center).size(50.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(AppIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                if (watched) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(BambiColors.Accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(AppIcons.Check, contentDescription = "Visto", tint = BambiColors.OnAccent, modifier = Modifier.size(15.dp))
                }
                if (upcoming) CardBadge("Próximamente", false, Modifier.align(Alignment.TopStart).padding(8.dp))
                else if (download != null) CardBadge(if (download.state == DownloadState.DONE) "En este PC" else "Descargando", false, Modifier.align(Alignment.TopStart).padding(8.dp))
                progress?.takeIf { !it.finished && it.fraction > 0f }?.let { ProgressBar(it.fraction, Modifier.align(Alignment.BottomCenter).padding(8.dp)) }
            }
            Text("${ep.number}. ${ep.title}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
            Text(
                listOfNotNull(ep.airDate?.let { formatDate(it) }, ep.runtimeMinutes?.let { "$it min" }, ep.rating?.let { "★ %.1f".format(it).replace('.', ',') }).joinToString("  ·  "),
                color = BambiColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
            )
            Text(ep.overview, color = BambiColors.Muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
