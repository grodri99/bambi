package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.ExtraPrefs
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.HomeRowOrder
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class HomeRowSetting(val id: String, val title: String, val hidden: Boolean)

@HiltViewModel
class ExtrasViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
    private val catalog: CatalogRepository,
    private val texts: Texts,
    keys: ApiKeysRepository,
) : ViewModel() {
    val prefs: StateFlow<ExtraPrefs> = settings.extras.stateIn(viewModelScope, SharingStarted.Eagerly, settings.currentExtras)

    /** Los que se pueden poner de reserva: con clave y distintos del principal. */
    val backupOptions: StateFlow<List<DebridService>> = combine(keys.keys, settings.debridService) { known, active ->
        DebridService.entries.filter { it != active && !known[it.apiService].isNullOrBlank() }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun update(transform: (ExtraPrefs) -> ExtraPrefs) {
        viewModelScope.launch { settings.updateExtras(transform) }
    }

    private fun <T> next(values: List<T>, current: T, delta: Int): T =
        values[Math.floorMod(values.indexOf(current).coerceAtLeast(0) + delta, values.size)]

    fun shiftRewind(delta: Int) = update { it.copy(resumeRewindSeconds = next(ExtraPrefs.REWIND_OPTIONS, it.resumeRewindSeconds, delta)) }
    fun shiftScreensaver(delta: Int) = update { it.copy(screensaverMinutes = next(ExtraPrefs.SCREENSAVER_OPTIONS, it.screensaverMinutes, delta)) }
    fun setHideSpoilers(enabled: Boolean) = update { it.copy(hideSpoilers = enabled) }
    fun setAskRating(enabled: Boolean) = update { it.copy(askRating = enabled) }
    fun shiftBackup(delta: Int) {
        val options = listOf<String?>(null) + backupOptions.value.map { it.name }
        update { it.copy(backupDebrid = next(options, it.backupDebrid, delta)) }
    }

    /** Filas que puede enseñar Inicio, en el orden de este perfil. */
    internal val homeRows: StateFlow<List<HomeRowSetting>> = profiles.active.map { profile ->
        val titles = linkedMapOf(
            "continue_watching" to texts.get(StringsR.string.home_continue_watching),
            "up_next" to texts.get(StringsR.string.home_up_next),
            "new_episodes" to texts.get(StringsR.string.home_new_episodes),
            "my_list" to texts.get(StringsR.string.home_my_list),
        )
        if (!profile.kids) {
            titles["trakt_lists"] = texts.get(StringsR.string.settings_home_rows_trakt_lists)
            titles["recommended_for_you"] = texts.get(StringsR.string.home_recommended_for_you)
        }
        titles["because"] = texts.get(StringsR.string.settings_home_rows_because)
        titles += catalog.homeRowTitles(HomeFilter.ALL)
        HomeRowOrder.arrange(titles.keys.toList(), profile.homeRowOrder)
            .map { HomeRowSetting(it, titles.getValue(it), it in profile.hiddenHomeRows) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun moveRow(id: String, delta: Int) {
        val ids = homeRows.value.map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        profiles.save(profiles.active.value.copy(homeRowOrder = ids))
    }

    fun toggleRow(id: String) {
        val profile = profiles.active.value
        val hidden = if (id in profile.hiddenHomeRows) profile.hiddenHomeRows - id else profile.hiddenHomeRows + id
        // Nunca todas ocultas: Inicio se quedaría sin nada donde poner el foco.
        if (homeRows.value.all { it.id in hidden }) return
        profiles.save(profile.copy(hiddenHomeRows = hidden))
    }

    fun resetRows() {
        profiles.save(profiles.active.value.copy(homeRowOrder = emptyList(), hiddenHomeRows = emptySet()))
    }
}

@Composable
internal fun ResumeRewindCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    CyclingSettingCard(
        title = localizedStringResource(StringsR.string.settings_resume_rewind),
        hint = localizedStringResource(StringsR.string.settings_resume_rewind_summary),
        value = if (prefs.resumeRewindSeconds == 0) localizedStringResource(StringsR.string.settings_off_9847b4)
        else localizedStringResource(StringsR.string.settings_seconds, prefs.resumeRewindSeconds),
        onShift = viewModel::shiftRewind,
    )
}

@Composable
internal fun ScreensaverCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    CyclingSettingCard(
        title = localizedStringResource(StringsR.string.settings_screensaver),
        hint = localizedStringResource(StringsR.string.settings_screensaver_summary),
        value = if (prefs.screensaverMinutes == 0) localizedStringResource(StringsR.string.settings_off_9847b4)
        else localizedStringResource(StringsR.string.settings_minutes, prefs.screensaverMinutes),
        onShift = viewModel::shiftScreensaver,
    )
}

@Composable
internal fun HideSpoilersCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    OnOffCard(
        title = localizedStringResource(StringsR.string.settings_hide_spoilers),
        summary = localizedStringResource(StringsR.string.settings_hide_spoilers_summary),
        enabled = prefs.hideSpoilers,
        onChange = viewModel::setHideSpoilers,
    )
}

@Composable
internal fun AskRatingCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    OnOffCard(
        title = localizedStringResource(StringsR.string.settings_ask_rating),
        summary = localizedStringResource(StringsR.string.settings_ask_rating_summary),
        enabled = prefs.askRating,
        onChange = viewModel::setAskRating,
    )
}

@Composable
internal fun BackupDebridCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val options by viewModel.backupOptions.collectAsStateWithLifecycle()
    CyclingSettingCard(
        title = localizedStringResource(StringsR.string.settings_backup_debrid),
        hint = localizedStringResource(StringsR.string.settings_backup_debrid_summary),
        value = options.firstOrNull { it.name == prefs.backupDebrid }?.title ?: localizedStringResource(StringsR.string.settings_backup_debrid_none),
        onShift = viewModel::shiftBackup,
    )
}

@Composable
internal fun PhoneRemoteCard(onClick: () -> Unit) = OpenCard(
    title = localizedStringResource(StringsR.string.settings_remote),
    summary = localizedStringResource(StringsR.string.settings_remote_summary),
    onClick = onClick,
)

@Composable
internal fun HomeRowsCard(viewModel: ExtrasViewModel = hiltViewModel()) {
    var open by remember { mutableStateOf(false) }
    OpenCard(
        title = localizedStringResource(StringsR.string.settings_home_rows),
        summary = localizedStringResource(StringsR.string.settings_home_rows_summary),
        onClick = { open = true },
    )
    if (open) HomeRowsDialog(viewModel, onClose = { open = false })
}

@Composable
private fun OpenCard(title: String, summary: String, onClick: () -> Unit) {
    FocusCard(onClick = onClick) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = SettingsMuted)
            }
            Spacer(Modifier.width(16.dp))
            Text(
                localizedStringResource(StringsR.string.settings_ok_to_open),
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) Color.White else Color.Transparent,
            )
        }
    }
}

@Composable
private fun HomeRowsDialog(viewModel: ExtrasViewModel, onClose: () -> Unit) {
    val rows by viewModel.homeRows.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    val firstId = remember { rows.firstOrNull()?.id }
    LaunchedEffect(Unit) { first.requestFocusWithRetry() }
    // La fila que se mueve no se pierde de vista: la lista, por su cuenta, sigue a la que tenía arriba.
    val list = rememberLazyListState()
    var moved by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rows) {
        val index = rows.indexOfFirst { it.id == moved }
        moved = null
        if (index >= 0) list.keepInView(index)
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .width(640.dp)
                .background(AppColors.Surface, AppShapes.Card)
                .border(1.dp, AppColors.Outline, AppShapes.Card)
                .padding(24.dp),
        ) {
            Text(localizedStringResource(StringsR.string.settings_home_rows), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(localizedStringResource(StringsR.string.settings_home_rows_hint), color = SettingsMuted, fontSize = 15.sp)
            Spacer(Modifier.height(14.dp))
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 320.dp)) {
                items(rows, key = { it.id }) { row ->
                    HomeRowItem(
                        row = row,
                        onToggle = { viewModel.toggleRow(row.id) },
                        onMove = {
                            moved = row.id
                            viewModel.moveRow(row.id, it)
                        },
                        modifier = Modifier.animateItem().then(if (row.id == firstId) Modifier.focusRequester(first) else Modifier),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(localizedStringResource(StringsR.string.settings_done), onClick = onClose)
                TvButton(localizedStringResource(StringsR.string.settings_home_rows_reset), onClick = viewModel::resetRows)
            }
        }
    }
}

/** Desplaza lo justo para que se vea entera la fila [index]. */
private suspend fun LazyListState.keepInView(index: Int) {
    withFrameNanos { }
    val shown = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val end = layoutInfo.viewportEndOffset
    when {
        index <= firstVisibleItemIndex -> animateScrollToItem(index)
        shown == null -> animateScrollToItem(index, -(end - (layoutInfo.visibleItemsInfo.lastOrNull()?.size ?: 0)))
        shown.offset + shown.size > end -> animateScrollBy((shown.offset + shown.size - end).toFloat())
    }
}

@Composable
private fun HomeRowItem(row: HomeRowSetting, onToggle: () -> Unit, onMove: (Int) -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val color = when {
        focused -> Color.Black
        row.hidden -> Color.White.copy(alpha = 0.4f)
        else -> Color.White
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.05f), AppShapes.Field)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) onMove(delta)
                true
            }
            .tvClickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(row.title, color = color, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
        if (row.hidden) {
            Text(localizedStringResource(StringsR.string.settings_home_row_hidden), color = color, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(14.dp))
        }
        if (focused) Text("◀ ▶", color = Color.Black.copy(alpha = 0.55f), style = MaterialTheme.typography.bodyMedium)
    }
}
