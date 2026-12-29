package com.shieldstream.tv.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

/** Un episodio de una serie que sigues, con su fecha de emisión. */
data class ReleaseEpisode(val show: CatalogItem, val season: Int, val number: Int, val title: String, val airDate: LocalDate) {
    val key get() = "${show.id}:$season:$number"
}

data class Releases(val recent: List<ReleaseEpisode>, val upcoming: List<ReleaseEpisode>)

/**
 * Centro de estrenos, como «Episodios» en la tele: de las series que sigues (empezadas o en Mi lista), los capítulos
 * de los últimos 30 días que aún no has visto y los que salen en los próximos 30.
 */
object ReleaseCenter {
    const val WINDOW_DAYS = 30L

    /** Series que sigue el perfil: con algo visto o en Mi lista. */
    fun followed(library: LibraryStore): List<CatalogItem> =
        (library.progress.map { it.item } + library.myList).filter { it.type == MediaType.TV.name && it.id.toIntOrNull() != null && it.id !in library.hiddenShows }
            .distinctBy { it.id }.map { it.toItem() }

    suspend fun load(library: LibraryStore, repository: DesktopRepository, today: LocalDate = LocalDate.now()): Releases {
        val episodes = followed(library).flatMap { show -> runCatching { repository.airingEpisodes(show) }.getOrDefault(emptyList()) }
        return split(episodes, library, today)
    }

    /** Los que siguen sin ver ahora mismo (lo visto o descartado desde que se cargaron ya no cuenta). */
    fun pending(episodes: List<ReleaseEpisode>, library: LibraryStore): List<ReleaseEpisode> =
        episodes.filter { it.show.id !in library.hiddenShows && it.key !in library.dismissedEpisodes && library.progressFor(it.show, it.season, it.number)?.finished != true }

    fun split(episodes: List<ReleaseEpisode>, library: LibraryStore, today: LocalDate): Releases {
        val from = today.minusDays(WINDOW_DAYS)
        val to = today.plusDays(WINDOW_DAYS)
        val recent = episodes.filter { !it.airDate.isAfter(today) && !it.airDate.isBefore(from) }
            .filter { library.progressFor(it.show, it.season, it.number)?.finished != true }
            .sortedByDescending { it.airDate }
        val upcoming = episodes.filter { it.airDate.isAfter(today) && !it.airDate.isAfter(to) }.sortedBy { it.airDate }
        return Releases(recent, upcoming)
    }
}

/** Avisos ya dados (para no repetir la notificación de un mismo capítulo). */
class SeenReleases(private val file: File = File(ConfigStore.defaultFile().parentFile, "estrenos-avisados.json")) {
    private val json = Json { prettyPrint = true }

    @Synchronized
    fun unseen(keys: Collection<String>): List<String> {
        val seen = load()
        return keys.filter { it !in seen }
    }

    @Synchronized
    fun markSeen(keys: Collection<String>) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(ListSerializer(String.serializer()), (load() + keys).toList().takeLast(2000)))
    }

    private fun load(): Set<String> = runCatching {
        json.decodeFromString(ListSerializer(String.serializer()), file.readText()).toSet()
    }.getOrDefault(emptySet())
}

/** Aviso de Windows (globo de la bandeja), el equivalente al canal de la tele. */
object Notifier {
    private var tray: java.awt.TrayIcon? = null

    fun notify(title: String, text: String) {
        runCatching {
            if (!java.awt.SystemTray.isSupported()) return
            val icon = tray ?: java.awt.TrayIcon(
                BundledImages.awtImage("bambi_logo.png") ?: java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                "Bambi",
            ).also {
                it.isImageAutoSize = true
                java.awt.SystemTray.getSystemTray().add(it)
                tray = it
            }
            icon.displayMessage(title, text, java.awt.TrayIcon.MessageType.INFO)
        }
    }
}

/** Lo de una serie en Episodios: sus capítulos sin ver, del más antiguo al más nuevo, o el próximo. */
internal class ShowEpisodes(val show: CatalogItem, val episodes: List<ReleaseEpisode>) {
    val first get() = episodes.first()
}

internal fun byShow(episodes: List<ReleaseEpisode>): List<ShowEpisodes> =
    episodes.groupBy { it.show.id }.values.map { list -> ShowEpisodes(list.first().show, list.sortedWith(compareBy({ it.airDate }, { it.season }, { it.number }))) }

/** «Episodios», como en la tele: por serie, los capítulos que ya se pueden ver y los de los próximos 30 días. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EpisodesScreen(library: LibraryStore, repository: DesktopRepository, onOpen: (CatalogItem) -> Unit, trakt: TraktManager? = null, onEpisode: (ReleaseEpisode) -> Unit) {
    val loaded by produceState<Releases?>(null, library) { value = ReleaseCenter.load(library, repository) }
    Column(Modifier.fillMaxSize().padding(top = 104.dp)) {
        Text("Episodios", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp, bottom = 16.dp))
        val all = loaded
        if (all == null) {
            Text("Buscando episodios…", color = Color.White.copy(alpha = 0.6f), fontSize = 17.sp, modifier = Modifier.padding(start = 48.dp))
            return
        }
        // Lo que se ve, se descarta o se quita (aquí o en la ficha) desaparece al momento.
        val available = byShow(ReleaseCenter.pending(all.recent, library)).sortedByDescending { it.episodes.last().airDate }
        val upcoming = byShow(all.upcoming.filter { it.show.id !in library.hiddenShows }).sortedBy { it.first.airDate }
        if (available.isEmpty() && upcoming.isEmpty()) {
            Text(
                "No hay episodios recientes ni próximos estrenos en tus series. Las que empieces o añadas a Mi lista saldrán aquí.",
                color = Color.White.copy(alpha = 0.65f), fontSize = 19.sp, lineHeight = 27.sp, modifier = Modifier.padding(horizontal = 48.dp),
            )
            return
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 56.dp)) {
            @Composable
            fun row(shows: List<ShowEpisodes>, new: Boolean) = BambiLazyRow(
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(TitleCardGap),
            ) {
                items(shows, key = { it.show.id }) { status ->
                    androidx.compose.foundation.ContextMenuArea(items = {
                        listOfNotNull(
                            androidx.compose.foundation.ContextMenuItem("Ver ficha") { onOpen(status.show) },
                            if (new) androidx.compose.foundation.ContextMenuItem("Marcar como vistos") { setWatched(library, trakt, status.show, status.episodes.map { it.season to it.number }, true) } else null,
                            if (new) androidx.compose.foundation.ContextMenuItem("Descartar episodios nuevos") { library.dismissEpisodes(status.episodes.map { it.key }) } else null,
                            androidx.compose.foundation.ContextMenuItem("Quitar de Episodios") { library.hideShow(status.show.id) },
                        )
                    }) {
                        Column(Modifier.width(EpisodeCardWidth)) {
                            LandscapeCard(status.show, onClick = { onEpisode(status.first) }, width = EpisodeCardWidth, badge = if (new) newEpisodesPill(status.episodes.size) else null, badgeDot = new)
                            Text(
                                "T${status.first.season}:E${status.first.number} · ${formatDate(status.first.airDate.toString())}",
                                color = Color.White.copy(alpha = 0.8f), fontSize = 15.5.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 9.dp),
                            )
                        }
                    }
                }
            }
            if (available.isNotEmpty()) {
                item(key = "available") { SectionTitle("Disponibles ahora · ${available.sumOf { it.episodes.size }}") }
                item(key = "available_row") { row(available, new = true) }
            }
            if (upcoming.isNotEmpty()) {
                item(key = "upcoming") { Spacer(Modifier.height(22.dp)); SectionTitle("Próximos 30 días") }
                item(key = "upcoming_row") { row(upcoming, new = false) }
            }
            item(key = "hint") {
                Text(
                    "Clic derecho en una serie para descartar sus episodios o quitarla de Episodios", color = Color.White.copy(alpha = 0.45f), fontSize = 15.sp,
                    modifier = Modifier.padding(start = 48.dp, top = 6.dp),
                )
            }
        }
    }
}

private val EpisodeCardWidth = 268.dp

internal fun newEpisodesPill(count: Int): String = if (count == 1) "Capítulo nuevo" else if (BambiColors.Classic) "$count nuevos" else "$count capítulos nuevos"

@Composable
private fun SectionTitle(text: String) = Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
