package com.shieldstream.tv.home

import com.shieldstream.tv.ui.theme.AppColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.shieldstream.tv.domain.EpisodeTarget
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.YearReview
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.shieldstream.tv.ui.component.TopBar
import com.shieldstream.tv.ui.component.TopTab
import com.shieldstream.tv.ui.component.downloadIndicatorState
import com.shieldstream.tv.ui.component.onBackKey
import kotlinx.coroutines.delay

@Composable
fun MainScreen(
    onExit: () -> Unit,
    onOpenItem: (CatalogItem) -> Unit,
    onContinue: (CatalogItem, ContinueInfo) -> Unit,
    onOpenNewEpisode: (CatalogItem, Episode) -> Unit,
    onUpNext: (CatalogItem, Episode) -> Unit,
    onPlaySomething: (CatalogItem, EpisodeTarget?) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onWhatToWatch: () -> Unit = {},
    onOpenYear: () -> Unit = {},
    /** Perfil infantil: no tiene resumen del año. */
    kids: Boolean = false,
    profileInitial: String? = null,
    profileAvatar: Int = 0,
    profileImage: String? = null,
    onSwitchProfile: () -> Unit = {},
    /** Búsqueda mandada desde el móvil: cada id nuevo abre el buscador. */
    remoteSearchId: Long? = null,
) {
    val year = remember(kids) { YearReview.yearFor(java.util.Calendar.getInstance()).takeIf { !kids } }
    var tab by rememberSaveable { mutableStateOf(TopTab.HOME) }
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    var focusMenuAfterSwitch by remember { mutableStateOf(false) }
    var topBarFocused by remember { mutableStateOf(false) }
    var showExitConfirmation by remember { mutableStateOf(false) }
    val topBarRequester = remember { FocusRequester() }
    val filter = when (tab) {
        TopTab.TV -> HomeFilter.TV
        TopTab.MOVIES -> HomeFilter.MOVIES
        else -> HomeFilter.ALL
    }
    val episodeCenter: EpisodeCenterViewModel = hiltViewModel()
    val downloadsViewModel: DownloadsViewModel = hiltViewModel()
    val downloadList by downloadsViewModel.downloads.collectAsState()
    val episodeState by episodeCenter.uiState.collectAsState()
    var shownRemoteSearch by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(remoteSearchId) {
        if (remoteSearchId != null && remoteSearchId != shownRemoteSearch) {
            shownRemoteSearch = remoteSearchId
            category = null
            tab = TopTab.SEARCH
        }
    }
    LaunchedEffect(tab) { if (tab == TopTab.EPISODES) episodeCenter.activate() }
    // ⌘F (y otros atajos de la ventana) piden una pestaña desde fuera.
    LaunchedEffect(Unit) {
        bambi.desktop.input.TabRequests.flow.collect { requested ->
            category = null
            tab = requested
            focusMenuAfterSwitch = false
        }
    }
    val focusTopBar: () -> Unit = { runCatching { topBarRequester.requestFocus() } }
    val topBar: @Composable (Modifier) -> Unit = { modifier ->
        TopBar(
            selected = tab,
            onSelect = { selected ->
                if (selected != tab) {
                    tab = selected
                    focusMenuAfterSwitch = selected != TopTab.SEARCH
                }
            },
            onSettings = onOpenSettings,
            selectedRequester = topBarRequester,
            newEpisodeCount = (episodeState as? EpisodeCenterUiState.Content)?.newEpisodeCount ?: 0,
            modifier = modifier.onFocusChanged { topBarFocused = it.hasFocus },
            profileInitial = profileInitial,
            profileAvatar = profileAvatar,
            profileImage = profileImage,
            onProfile = onSwitchProfile,
            downloads = downloadIndicatorState(downloadList),
            onDownloads = onOpenDownloads,
            year = year?.let { localizedStringResource(StringsR.string.year_cover, it.toString()) },
            onYear = onOpenYear,
        )
    }

    // Si algo deja la pantalla sin foco (una fila que desaparece, una pestaña sin nada), la pulsación siguiente iría a lo
    // primero de la pantalla, que es el avatar, y sacaría a elegir perfil. Vuelve a la pestaña activa.
    var anyFocus by remember { mutableStateOf(false) }
    // Solo llega aquí lo que no ha atendido lo enfocado: el menú, ⌘[ o una categoría cargando, en la que todavía no hay
    // nada enfocado y Esc pedía salir.
    BackHandler {
        when (backAction(showExitConfirmation, category != null, topBarFocused, anyFocus)) {
            BackAction.CLOSE_EXIT -> showExitConfirmation = false
            BackAction.CLOSE_CATEGORY -> category = null
            BackAction.ASK_EXIT -> showExitConfirmation = true
            BackAction.GO_TO_MENU -> focusTopBar()
        }
    }
    LaunchedEffect(anyFocus, tab, category) {
        if (anyFocus) return@LaunchedEffect
        delay(NO_FOCUS_GRACE_MS)
        focusTopBar()
    }

    val saveable = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(AppColors.Canvas).onFocusChanged { anyFocus = it.hasFocus }) {
        val openCategory = category
        when {
            openCategory != null -> CategoryScreen(
                category = openCategory,
                filter = filter,
                onItemClick = onOpenItem,
                onBack = { category = null },
            )
            tab == TopTab.SEARCH || tab == TopTab.MY_LIST || tab == TopTab.EPISODES -> {
                // Al llegar desde el menú el foco se queda en él; al volver de una ficha, en su carátula.
                val fromMenu = remember(tab) { focusMenuAfterSwitch }
                LaunchedEffect(tab) {
                    if (!fromMenu) return@LaunchedEffect
                    withFrameNanos { }
                    focusTopBar()
                    focusMenuAfterSwitch = false
                }
                Column(Modifier.fillMaxSize().onBackKey(enabled = !topBarFocused) { focusTopBar() }) {
                    // ▼ va siempre al principio de la pantalla, no a lo que caiga debajo de la pestaña.
                    val entry = remember(tab) { FocusRequester() }
                    topBar(
                        Modifier.onPreviewKeyEvent { event ->
                            tab != TopTab.SEARCH && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                                runCatching { entry.requestFocus() }.getOrDefault(false)
                        },
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            TopTab.SEARCH -> SearchScreen(onItemClick = onOpenItem)
                            TopTab.EPISODES -> EpisodeCenterScreen(onOpenEpisode = onOpenNewEpisode, viewModel = episodeCenter, lastCard = entry)
                            else -> saveable.SaveableStateProvider("tab_${tab.name}") { MyListScreen(onItemClick = onOpenItem, restoreFocus = !fromMenu, entry = entry) }
                        }
                    }
                }
            }
            else -> saveable.SaveableStateProvider("tab_${tab.name}") {
                HomeScreen(
                    filter = filter,
                    onItemClick = onOpenItem,
                    onContinueClick = onContinue,
                    onNewEpisodeClick = onOpenNewEpisode,
                    onUpNextClick = onUpNext,
                    onPlaySomething = onPlaySomething,
                    onOpenCategory = { category = it },
                    onWhatToWatch = onWhatToWatch,
                    year = year,
                    onYear = onOpenYear,
                    onContentReady = episodeCenter::activate,
                    topBar = topBar,
                    topBarRequester = topBarRequester,
                    focusTopBar = focusTopBar,
                    preferTopBarFocus = focusMenuAfterSwitch,
                    onTopBarFocusConsumed = { focusMenuAfterSwitch = false },
                )
            }
        }
        if (showExitConfirmation) {
            ExitConfirmationDialog(
                onDismiss = { showExitConfirmation = false },
                onExit = onExit,
            )
        }
    }
}

internal enum class BackAction { CLOSE_EXIT, CLOSE_CATEGORY, ASK_EXIT, GO_TO_MENU }

internal fun backAction(exitOpen: Boolean, categoryOpen: Boolean, topBarFocused: Boolean, anyFocus: Boolean): BackAction = when {
    exitOpen -> BackAction.CLOSE_EXIT
    categoryOpen -> BackAction.CLOSE_CATEGORY
    topBarFocused || !anyFocus -> BackAction.ASK_EXIT
    else -> BackAction.GO_TO_MENU
}

private const val NO_FOCUS_GRACE_MS = 900L
