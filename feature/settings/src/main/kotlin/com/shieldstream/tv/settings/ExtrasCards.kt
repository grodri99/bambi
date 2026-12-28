package com.shieldstream.tv.settings

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.component.FocusRow
import com.shieldstream.tv.ui.component.SidePanel
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvSwitch
import com.shieldstream.tv.ui.component.requestFocusWithRetry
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
    fun setPauseInfo(enabled: Boolean) = update { it.copy(pauseInfo = enabled) }
    fun setTvName(name: String?) = update { it.copy(tvName = name) }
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
internal fun ResumeRewindSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val options = ExtraPrefs.REWIND_OPTIONS
    val selected = options.indexOf(prefs.resumeRewindSeconds).coerceAtLeast(0)
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_resume_rewind),
        help = localizedStringResource(StringsR.string.settings_resume_rewind_summary),
        choices = options.map {
            Choice(if (it == 0) localizedStringResource(StringsR.string.settings_off_9847b4) else localizedStringResource(StringsR.string.settings_seconds, it))
        },
        selected = selected,
        onSelect = { viewModel.shiftRewind(it - selected) },
    )
}

@Composable
internal fun ScreensaverSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val options = ExtraPrefs.SCREENSAVER_OPTIONS
    val selected = options.indexOf(prefs.screensaverMinutes).coerceAtLeast(0)
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_screensaver),
        help = localizedStringResource(StringsR.string.settings_screensaver_summary),
        choices = options.map {
            Choice(if (it == 0) localizedStringResource(StringsR.string.settings_off_9847b4) else localizedStringResource(StringsR.string.settings_minutes, it))
        },
        selected = selected,
        onSelect = { viewModel.shiftScreensaver(it - selected) },
    )
}

@Composable
internal fun HideSpoilersSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_hide_spoilers),
        help = localizedStringResource(StringsR.string.settings_hide_spoilers_summary),
        checked = prefs.hideSpoilers,
        onChange = viewModel::setHideSpoilers,
    )
}

@Composable
internal fun AskRatingSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_ask_rating),
        help = localizedStringResource(StringsR.string.settings_ask_rating_summary),
        checked = prefs.askRating,
        onChange = viewModel::setAskRating,
    )
}

@Composable
internal fun PauseInfoSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_pause_info),
        help = localizedStringResource(StringsR.string.settings_pause_info_summary),
        checked = prefs.pauseInfo,
        onChange = viewModel::setPauseInfo,
    )
}

/** Cómo la ven las otras teles de casa. La primera opción es el nombre del aparato. */
@Composable
internal fun TvNameSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val names = localizedStringResource(StringsR.string.handoff_tv_names).split('|')
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_tv_name),
        help = localizedStringResource(StringsR.string.settings_tv_name_summary),
        choices = listOf(Choice(localizedStringResource(StringsR.string.settings_tv_name_device))) + names.map { Choice(it) },
        selected = prefs.tvName?.let { names.indexOf(it) + 1 } ?: 0,
        onSelect = { viewModel.setTvName(if (it == 0) null else names[it - 1]) },
    )
}

@Composable
internal fun BackupDebridSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val options by viewModel.backupOptions.collectAsStateWithLifecycle()
    // La primera es «Ninguno»; el mismo orden que usa [ExtrasViewModel.shiftBackup].
    val selected = options.indexOfFirst { it.name == prefs.backupDebrid } + 1
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_backup_debrid),
        help = localizedStringResource(StringsR.string.settings_backup_debrid_summary),
        choices = listOf(Choice(localizedStringResource(StringsR.string.settings_backup_debrid_none))) + options.map { Choice(it.title) },
        selected = selected,
        onSelect = { viewModel.shiftBackup(it - selected) },
    )
}

@Composable
internal fun PhoneRemoteSetting(onClick: () -> Unit) = OpenSetting(
    title = localizedStringResource(StringsR.string.settings_remote),
    help = localizedStringResource(StringsR.string.settings_remote_summary),
    onClick = onClick,
)

@Composable
internal fun HomeRowsSetting(viewModel: ExtrasViewModel = hiltViewModel()) {
    var open by remember { mutableStateOf(false) }
    OpenSetting(
        title = localizedStringResource(StringsR.string.settings_home_rows),
        help = localizedStringResource(StringsR.string.settings_home_rows_summary),
        onClick = { open = true },
    )
    if (open) HomeRowsPanel(viewModel, onClose = { open = false })
}

@Composable
private fun HomeRowsPanel(viewModel: ExtrasViewModel, onClose: () -> Unit) {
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
    SidePanel(
        title = localizedStringResource(StringsR.string.settings_home_rows),
        summary = localizedStringResource(StringsR.string.settings_home_rows_hint),
        width = 480.dp,
        onClose = onClose,
    ) {
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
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
        Spacer(Modifier.height(14.dp))
        TvButton(localizedStringResource(StringsR.string.settings_home_rows_reset), onClick = viewModel::resetRows)
        Spacer(Modifier.height(28.dp))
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
    FocusRow(
        onClick = onToggle,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
        modifier = modifier.onPreviewKeyEvent { event ->
            val delta = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) onMove(delta)
            true
        },
    ) { rowInk, focused ->
        val ink = if (row.hidden) rowInk.copy(alpha = 0.45f) else rowInk
        Text(row.title, color = ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (focused) {
            Text("◀ ▶", color = ink.copy(alpha = 0.55f), fontSize = 13.sp)
            Spacer(Modifier.width(14.dp))
        }
        TvSwitch(checked = !row.hidden, onLight = focused)
    }
}
