package com.shieldstream.tv.home

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StorageOption
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.cardOutline
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: DownloadsRepository,
    private val holder: SelectedContentHolder,
    private val texts: Texts,
) : ViewModel() {
    val downloads: StateFlow<List<Download>> = repository.downloads

    /** Bytes por segundo de lo que se está bajando. */
    val speeds: StateFlow<Map<String, Long>> = flow {
        val meter = DownloadSpeedMeter()
        while (true) {
            emit(meter.update(repository.downloads.value, SystemClock.elapsedRealtime()))
            delay(1_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyMap())

    /** Sitio libre en la carpeta de descargas. */
    val storage: StateFlow<StorageOption?> = flow {
        while (true) {
            emit(repository.storageOptions().firstOrNull { it.path == repository.storagePath.value })
            delay(5_000)
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /**
     * Reproduce el fichero descargado directamente (no hay nada que resolver: es un fichero local), con la misma
     * clave de progreso que desde la ficha para que "Seguir viendo" y Trakt sigan funcionando.
     */
    fun play(download: Download): Boolean {
        val path = repository.localFileFor(download.id) ?: return false
        val source = StreamSource(
            id = "LOCAL:${download.id}",
            title = texts.get(StringsR.string.downloads_local_source),
            infoHash = "",
            fileIdx = null,
            magnet = "",
            quality = Quality.UNKNOWN,
            hdrType = HdrType.SDR,
            sizeBytes = File(path).length(),
            seeders = null,
            isCached = true,
            directUrl = Uri.fromFile(File(path)).toString(),
            provider = texts.get(StringsR.string.downloads_title),
        )
        holder.playQueue(
            sources = listOf(source),
            label = listOfNotNull(download.title, download.episodeLabel).joinToString(" · "),
            progressKey = download.id,
            media = PlaybackMedia(
                type = download.type,
                imdbId = download.imdbId,
                title = download.title,
                originalTitle = download.originalTitle,
                year = download.year,
                season = download.season,
                episode = download.episode,
            ),
        )
        return true
    }

    fun pause(id: String) = repository.pause(id)
    fun resume(id: String) = repository.resume(id)
    fun delete(id: String) = repository.delete(id)
    fun pauseAll() = pendingDownloads(downloads.value).filter { it.isActive }.asReversed().forEach { repository.pause(it.id) }
    fun resumeAll() = pendingDownloads(downloads.value).filter { !it.isActive }.forEach { repository.resume(it.id) }
}

/** Pantalla completa de Descargas (se abre desde el indicador de arriba a la derecha). */
@Composable
fun DownloadsRoute(onPlay: () -> Unit, viewModel: DownloadsViewModel = hiltViewModel()) {
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<DownloadMenuTarget?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(AppColors.ScreenGradient)
                .padding(top = 36.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 56.dp).padding(bottom = 8.dp),
            ) {
                Text(
                    localizedStringResource(StringsR.string.downloads_title),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                )
                storage?.let {
                    Text(
                        "${it.label}  ·  " + localizedStringResource(StringsR.string.downloads_free, size(it.freeBytes)),
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Box(Modifier.weight(1f)) { DownloadsScreen(onPlay = onPlay, menuOpen = menu != null, onMenu = { menu = it }, viewModel = viewModel) }
        }
        menu?.let { DownloadMenu(it, viewModel, onPlay = onPlay, onDismiss = { menu = null }) }
    }
}

/** De qué descarga es el menú, y si se abrió manteniendo OK (entonces hay que ignorar esa misma pulsación al soltar). */
private data class DownloadMenuTarget(val download: Download, val fromLongPress: Boolean)

@Composable
private fun DownloadsScreen(
    onPlay: () -> Unit,
    menuOpen: Boolean,
    onMenu: (DownloadMenuTarget) -> Unit,
    viewModel: DownloadsViewModel,
) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val speeds by viewModel.speeds.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    // Al cerrar el menú, el foco vuelve a la tarjeta de la que se abrió (o a la primera si se ha borrado).
    val menuCard = remember { FocusRequester() }
    var menuId by remember { mutableStateOf<String?>(null) }
    fun openMenu(d: Download, longPress: Boolean) {
        menuId = d.id
        onMenu(DownloadMenuTarget(d, longPress))
    }
    LaunchedEffect(menuOpen) {
        if (!menuOpen && menuId != null && downloads.isNotEmpty()) {
            (if (downloads.any { it.id == menuId }) menuCard else first).requestFocusWithRetry()
        }
    }
    LaunchedEffect(downloads.isNotEmpty()) { if (downloads.isNotEmpty()) first.requestFocusWithRetry() }

    if (downloads.isEmpty()) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(LineIcons.Download, contentDescription = null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                localizedStringResource(StringsR.string.downloads_empty),
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 520.dp),
            )
        }
    } else {
        val pending = remember(downloads) { pendingDownloads(downloads) }
        val finished = remember(downloads) { finishedDownloads(downloads) }
        val firstId = (pending.firstOrNull() ?: finished.first()).id
        LazyColumn(
            contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (pending.isNotEmpty()) {
                item(key = "h:pending") {
                    val anyActive = pending.any { it.isActive }
                    SectionHeader(localizedStringResource(StringsR.string.downloads_in_progress), pending.size) {
                        HeaderButton(
                            text = localizedStringResource(if (anyActive) StringsR.string.downloads_pause_all else StringsR.string.downloads_resume_all),
                            icon = if (anyActive) AppIcons.Pause else LineIcons.Download,
                            onClick = { if (anyActive) viewModel.pauseAll() else viewModel.resumeAll() },
                        )
                    }
                }
                items(pending, key = { it.id }) { d ->
                    DownloadCard(
                        download = d,
                        speed = speeds[d.id],
                        actionIcon = if (d.isActive) AppIcons.Pause else LineIcons.Download,
                        actionLabel = localizedStringResource(if (d.isActive) StringsR.string.downloads_pause else StringsR.string.downloads_resume),
                        onAction = { if (d.isActive) viewModel.pause(d.id) else viewModel.resume(d.id) },
                        onClick = { openMenu(d, longPress = false) },
                        onMenu = { openMenu(d, it) },
                        modifier = Modifier.requesters(first.takeIf { d.id == firstId }, menuCard.takeIf { d.id == menuId }),
                    )
                }
            }
            if (finished.isNotEmpty()) {
                item(key = "h:finished") { SectionHeader(localizedStringResource(StringsR.string.downloads_ready_title), finished.size) }
                items(finished, key = { it.id }) { d ->
                    val play: () -> Unit = { if (viewModel.play(d)) onPlay() }
                    DownloadCard(
                        download = d,
                        speed = null,
                        actionIcon = AppIcons.Play,
                        actionLabel = localizedStringResource(StringsR.string.downloads_play),
                        onAction = play,
                        onClick = play,
                        onMenu = { openMenu(d, it) },
                        modifier = Modifier.requesters(first.takeIf { d.id == firstId }, menuCard.takeIf { d.id == menuId }),
                    )
                }
            }
        }
    }
}

private fun Modifier.requesters(vararg requesters: FocusRequester?): Modifier =
    requesters.filterNotNull().fold(this) { modifier, requester -> modifier.focusRequester(requester) }

@Composable
private fun DownloadMenu(target: DownloadMenuTarget, viewModel: DownloadsViewModel, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    // Con el menú abierto puede terminar: las opciones son las de ahora, no las de cuando se abrió.
    val d = downloads.firstOrNull { it.id == target.download.id } ?: target.download
    val actions = buildList {
        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_cancel), LineIcons.Close, onDismiss))
        if (d.isDone) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_play), AppIcons.Play) {
                onDismiss()
                if (viewModel.play(d)) onPlay()
            })
        }
        if (d.isActive) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_pause), AppIcons.Pause) {
                viewModel.pause(d.id)
                onDismiss()
            })
        }
        if (d.status == DownloadStatus.PAUSED || d.status == DownloadStatus.FAILED) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_resume), LineIcons.Download) {
                viewModel.resume(d.id)
                onDismiss()
            })
        }
        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_delete), LineIcons.Delete) {
            viewModel.delete(d.id)
            onDismiss()
        })
    }
    ActionMenuDialog(
        title = listOfNotNull(d.title, d.episodeLabel).joinToString(" · "),
        actions = actions,
        onDismiss = onDismiss,
        consumeOpeningKeyRelease = target.fromLongPress,
    )
}

@Composable
private fun SectionHeader(title: String, count: Int, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.width(10.dp))
        Text(
            count.toString(),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .clip(AppShapes.Pill)
                .background(AppColors.Accent.copy(alpha = 0.22f))
                .border(1.dp, AppColors.Accent.copy(alpha = 0.55f), AppShapes.Pill)
                .padding(horizontal = 9.dp, vertical = 3.dp),
        )
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun HeaderButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) Color.Black else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(AppShapes.Pill)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** Tarjeta de una descarga: OK sobre ella, o a la derecha los botones de pausar/reanudar/ver y más opciones. */
@Composable
private fun DownloadCard(
    download: Download,
    speed: Long?,
    actionIcon: ImageVector,
    actionLabel: String,
    onAction: () -> Unit,
    onClick: () -> Unit,
    onMenu: (longPress: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = AppShapes.Card
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) AppColors.SurfaceFocused else AppColors.Surface)
            .cardOutline(focused, shape)
            .padding(end = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .tvClickable(onClick = onClick, onLongClick = { onMenu(true) })
                .padding(12.dp),
        ) {
            Box(Modifier.width(142.dp).height(80.dp).clip(AppShapes.Image).background(AppColors.Placeholder)) {
                AsyncImage(
                    model = download.backdropUrl ?: download.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Icon(
                    if (download.type == MediaType.MOVIE) LineIcons.Movie else LineIcons.Tv,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .padding(6.dp)
                        .clip(AppShapes.Badge)
                        .background(AppColors.PillScrim)
                        .padding(3.dp)
                        .size(14.dp),
                )
            }
            Spacer(Modifier.width(18.dp))
            DownloadInfo(download, speed, Modifier.weight(1f))
        }
        RoundButton(actionIcon, actionLabel, onAction)
        Spacer(Modifier.width(10.dp))
        RoundButton(AppIcons.More, localizedStringResource(StringsR.string.downloads_options)) { onMenu(false) }
    }
}

@Composable
private fun DownloadInfo(download: Download, speed: Long?, modifier: Modifier = Modifier) {
    val grey = Color.White.copy(alpha = 0.6f)
    val small = MaterialTheme.typography.bodySmall
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                download.title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            val quality = download.source?.quality?.takeIf { it != Quality.UNKNOWN }?.label
            val hdr = download.source?.hdrType?.takeIf { it != HdrType.SDR }?.label
            listOfNotNull(quality, hdr).forEach { tag ->
                Spacer(Modifier.width(8.dp))
                Text(
                    tag,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(AppShapes.Badge)
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        download.episodeLabel?.let {
            Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (download.isDone) {
            Spacer(Modifier.height(4.dp))
            Text(size(download.totalBytes.coerceAtLeast(download.downloadedBytes)), color = grey, style = small)
            return@Column
        }
        Spacer(Modifier.height(9.dp))
        val running = download.status == DownloadStatus.RUNNING
        Box(Modifier.fillMaxWidth().height(4.dp).clip(AppShapes.Pill).background(Color.White.copy(alpha = 0.14f))) {
            Box(
                Modifier
                    .fillMaxWidth(download.progress)
                    .fillMaxHeight()
                    .clip(AppShapes.Pill)
                    .background(if (running) AppColors.Accent else Color.White.copy(alpha = 0.45f)),
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val amount = when {
                download.totalBytes <= 0 -> ""
                download.downloadedBytes <= 0 -> size(download.totalBytes)
                else -> localizedStringResource(StringsR.string.downloads_size, size(download.downloadedBytes), size(download.totalBytes)) +
                    "  ·  ${(download.progress * 100).toInt()}%"
            }
            Text(amount, color = grey, style = small, maxLines = 1)
            Spacer(Modifier.width(16.dp))
            Text(
                statusText(download, speed),
                color = when {
                    download.status == DownloadStatus.FAILED -> AppColors.Error
                    running -> Color.White
                    else -> grey
                },
                style = small.copy(fontWeight = if (running) FontWeight.SemiBold else FontWeight.Normal),
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private const val MAX_LEFT_MINUTES = 24 * 60

/** "5,5 MB/s · quedan 3 min" mientras baja; si no, en qué estado está. */
@Composable
private fun statusText(download: Download, speed: Long?): String = when (download.status) {
    DownloadStatus.RUNNING -> {
        val left = minutesLeft(download, speed)
        val leftText = when {
            left == null || left >= MAX_LEFT_MINUTES -> null // Recién empezada aún no hay velocidad de verdad («quedan 65 h»).
            left < 60 -> localizedStringResource(StringsR.string.downloads_left_minutes, left)
            else -> localizedStringResource(StringsR.string.downloads_left_hours, left / 60, left % 60)
        }
        if (speed == null) localizedStringResource(StringsR.string.downloads_in_progress) else listOfNotNull(size(speed) + "/s", leftText).joinToString("  ·  ")
    }
    DownloadStatus.QUEUED -> localizedStringResource(StringsR.string.downloads_queued)
    DownloadStatus.PAUSED -> localizedStringResource(StringsR.string.downloads_paused)
    DownloadStatus.FAILED -> listOfNotNull(localizedStringResource(StringsR.string.downloads_failed), download.error).joinToString(" · ")
    DownloadStatus.DONE -> localizedStringResource(StringsR.string.downloads_downloaded)
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(42.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
            .tvClickable(onClick = onClick),
    ) {
        Icon(icon, contentDescription = label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(20.dp))
    }
}

/** "642 MB" o "4,1 GB". */
private fun size(bytes: Long): String {
    val mb = bytes / 1_048_576.0
    return when {
        mb >= 1000 -> String.format(Locale.getDefault(), "%.1f GB", mb / 1024)
        mb >= 100 -> String.format(Locale.getDefault(), "%.0f MB", mb)
        else -> String.format(Locale.getDefault(), "%.1f MB", mb)
    }
}
