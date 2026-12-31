package bambi.desktop

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.activity.compose.BackHandler
import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.LocalDesktopGraph
import bambi.desktop.input.GlobalKeys
import bambi.desktop.input.WindowMode
import bambi.desktop.player.ActivePlayer
import bambi.desktop.player.PlayerScreen
import bambi.desktop.player.PlayerSession
import androidx.compose.runtime.LaunchedEffect
import com.shieldstream.tv.details.DetailsScreen
import com.shieldstream.tv.details.PersonScreen
import com.shieldstream.tv.domain.EpisodeTarget
import com.shieldstream.tv.home.DownloadsRoute
import com.shieldstream.tv.home.MainScreen
import com.shieldstream.tv.home.WhatToWatchScreen
import com.shieldstream.tv.home.YearReviewScreen
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.nearby.ArrivedFromAnotherTv
import com.shieldstream.tv.settings.AddonsScreen
import com.shieldstream.tv.settings.SettingsScreen
import com.shieldstream.tv.settings.SetupGateViewModel
import com.shieldstream.tv.settings.SetupScreen
import com.shieldstream.tv.settings.phoneconfig.PhoneConfigMode
import com.shieldstream.tv.settings.phoneconfig.PhoneConfigScreen
import com.shieldstream.tv.settings.profiles.ProfileEditScreen
import com.shieldstream.tv.settings.profiles.ProfileEditViewModel
import com.shieldstream.tv.settings.profiles.ProfilePickerScreen
import com.shieldstream.tv.settings.profiles.ProfilesViewModel
import com.shieldstream.tv.settings.profiles.TraktConnectScreen
import com.shieldstream.tv.settings.requests.RequestsScreen
import com.shieldstream.tv.settings.update.UpdatePrompt
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.restartApp
import android.content.openInBrowser
import androidx.compose.ui.platform.LocalContext

/** Rutas de AppNavHost salvo las de la intro; «player» es un marcador hasta que exista el reproductor. */
@Composable
fun DesktopNavHost(graph: DesktopGraph, onExit: () -> Unit, navController: NavHostController = rememberNavController()) {
    val holder = graph.selectedContent()
    val gate: SetupGateViewModel = hiltViewModel()
    val start = if (gate.needsSetup) "setup" else "profiles"
    val context = LocalContext.current
    val toMainFresh = { navController.navigate("main") { popUpTo(navController.graph.id) { inclusive = true } } }

    // Esc o ⌘[ vuelven una pantalla; el último BackHandler activo (diálogos, selectores) tiene prioridad.
    val current by navController.currentBackStackEntryAsState()
    BackHandler(enabled = current != null && navController.previousBackStackEntry != null) { navController.popBackStack() }

    // Búsqueda escrita en el móvil (hace de mando): se vuelve a Inicio, que abre el buscador con ella.
    val remoteSearch by graph.remoteBridge().search.collectAsState()
    LaunchedEffect(remoteSearch?.id) { if (remoteSearch != null) navController.popBackStack("main", inclusive = false) }

    // El fundido de serie dura 700 ms y dibuja las dos pantallas a la vez: todo parecía ir con retraso.
    NavHost(
        navController = navController,
        startDestination = start,
        enterTransition = { fadeIn(tween(SCREEN_FADE_MS)) },
        exitTransition = { fadeOut(tween(SCREEN_FADE_MS)) },
        popEnterTransition = { fadeIn(tween(SCREEN_FADE_MS)) },
        popExitTransition = { fadeOut(tween(SCREEN_FADE_MS)) },
    ) {
        composable("setup") {
            val toProfiles = { navController.navigate("profiles") { popUpTo("setup") { inclusive = true } } }
            SetupScreen(onFinish = toProfiles, onExit = toProfiles, onOpenPhone = { navController.navigate("phone_setup") })
        }
        composable("profiles") { entry ->
            ProfilePickerScreen(
                onSelected = { if (entry.isVisible()) toMainFresh() },
                onEdit = { id -> if (entry.isVisible()) navController.navigate("profile_edit/$id") },
                onAdd = { if (entry.isVisible()) navController.navigate("profile_edit/${ProfileEditViewModel.NEW}") },
            )
            UpdatePrompt()
        }
        composable("profile_edit/{id}") { entry ->
            ProfileEditScreen(
                onDone = { if (entry.isVisible()) navController.popBackStack() },
                onConnectTrakt = { id -> if (entry.isVisible()) navController.navigate("trakt_connect/$id") },
            )
        }
        composable("trakt_connect/{id}") { entry ->
            TraktConnectScreen(onDone = { if (entry.isVisible()) navController.popBackStack() })
        }
        composable("setup_again") {
            SetupScreen(
                onFinish = { navController.popBackStack() },
                onExit = { navController.popBackStack() },
                onOpenPhone = { navController.navigate("phone_setup_again") },
            )
        }
        composable("main") { entry ->
            val profiles: ProfilesViewModel = hiltViewModel()
            val active by profiles.active.collectAsState()
            fun openDetails(block: () -> Unit) { if (entry.isVisible()) { block(); navController.navigate("details") } }
            MainScreen(
                onExit = onExit,
                onOpenDownloads = { if (entry.isVisible()) navController.navigate("downloads") },
                onWhatToWatch = { if (entry.isVisible()) navController.navigate("what_to_watch") },
                onOpenYear = { if (entry.isVisible()) navController.navigate("year") },
                kids = active.kids,
                profileInitial = active.initial,
                profileAvatar = active.avatar,
                profileImage = active.avatarImage,
                onSwitchProfile = { if (entry.isVisible()) navController.navigate("profiles") },
                onOpenItem = { item -> openDetails { holder.selectItem(item) } },
                onContinue = { item, info ->
                    openDetails {
                        val target = info.season?.let { s -> info.episode?.let { e -> EpisodeTarget(s, e) } }
                        holder.selectItem(item, target)
                    }
                },
                onOpenNewEpisode = { item, episode -> openDetails { holder.selectItem(item, EpisodeTarget(episode.season, episode.number)) } },
                onUpNext = { item, episode -> openDetails { holder.selectItem(item, EpisodeTarget(episode.season, episode.number)) } },
                onPlaySomething = { item, target -> openDetails { holder.selectItem(item, target, playImmediately = true) } },
                onOpenSettings = { navController.navigate("settings") },
                remoteSearchId = remoteSearch?.id,
            )
            UpdatePrompt()
        }
        composable("details") { entry ->
            DetailsScreen(
                onBack = { if (entry.isVisible()) navController.popBackStack() },
                onPlay = { if (entry.isVisible()) navController.navigate("player") },
                onOpenPerson = { id -> if (entry.isVisible()) navController.navigate("person/$id") },
                onOpenTrailer = { keys, foreign ->
                    val key = keys.firstOrNull { it.isNotBlank() }
                    if (entry.isVisible() && key != null) openInBrowser(trailerUrl(key, key in foreign))
                },
                onOpenItem = { item -> openDetails(entry) { holder.selectItem(item); navController.navigate("details") } },
            )
        }
        composable("what_to_watch") { entry ->
            WhatToWatchScreen(
                onOpenItem = { item -> openDetails(entry) { holder.selectItem(item); navController.navigate("details") } },
                onPlay = { item -> openDetails(entry) { holder.selectItem(item, playImmediately = true); navController.navigate("details") } },
            )
        }
        composable("year") { YearReviewScreen() }
        composable("downloads") { entry ->
            DownloadsRoute(onPlay = { if (entry.isVisible()) navController.navigate("player") })
        }
        composable("person/{id}") { entry ->
            PersonScreen(onOpenItem = { item -> if (entry.isVisible()) { holder.selectItem(item); navController.navigate("details") } })
        }
        composable("player") {
            val session: PlayerSession = hiltViewModel()
            val client = LocalDesktopGraph.current.okHttp()
            LaunchedEffect(client) { ActivePlayer.client = client }
            PlayerScreen(
                session, fullscreen = WindowMode.fullscreen,
                onToggleFullscreen = GlobalKeys.toggleFullscreen, onExitFullscreen = GlobalKeys.toggleFullscreen,
                onBack = { navController.popBackStack() },
                pause = hiltViewModel(), handoff = hiltViewModel(),
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSetup = { navController.navigate("setup_again") },
                onOpenPhoneConfig = { navController.navigate("phone_config") },
                onOpenAddons = { navController.navigate("addons") },
                onOpenPhoneRemote = { navController.navigate("phone_remote") },
                onOpenRequests = { navController.navigate("requests") },
            )
        }
        composable("addons") { entry -> AddonsScreen(onBack = { if (entry.isVisible()) navController.popBackStack() }) }
        composable("requests") { entry -> RequestsScreen(onBack = { if (entry.isVisible()) navController.popBackStack() }) }
        composable("phone_config") { entry -> PhoneConfigScreen(onDone = { if (entry.isVisible()) navController.popBackStack() }) }
        composable("phone_remote") { entry ->
            com.shieldstream.tv.settings.remote.PhoneRemoteScreen(onDone = { if (entry.isVisible()) navController.popBackStack() })
        }
        composable("phone_setup") { entry ->
            PhoneConfigScreen(
                mode = PhoneConfigMode.SETUP,
                onDone = { if (entry.isVisible()) navController.popBackStack() },
                onFinishSetup = { language ->
                    if (language != Lang.current) restartApp(context)
                    else navController.navigate("profiles") { popUpTo("setup") { inclusive = true } }
                },
            )
        }
        composable("phone_setup_again") { entry ->
            PhoneConfigScreen(
                mode = PhoneConfigMode.SETUP,
                onDone = { if (entry.isVisible()) navController.popBackStack() },
                onFinishSetup = { language ->
                    if (language != Lang.current) restartApp(context)
                    else navController.popBackStack("settings", inclusive = false)
                },
            )
        }
    }

    // Lo que se manda aquí desde otra tele de casa (o se dejó esperando a que se abriera Bambi en alguna).
    val route = current?.destination?.route
    ArrivedFromAnotherTv(
        allowed = route != null && route !in NO_ARRIVAL_ROUTES,
        onOpen = { direct ->
            if (route != "main") navController.popBackStack("main", inclusive = false)
            navController.navigate("details")
            if (direct) navController.navigate("player")
        },
    )
}

/** Donde no se abre lo que llega de otra tele: un vídeo, la configuración y hasta que se elige perfil. */
internal val NO_ARRIVAL_ROUTES = setOf(
    "player", "setup", "setup_again", "phone_setup", "phone_setup_again", "phone_config", "profiles", "profile_edit/{id}", "trakt_connect/{id}",
)

private const val SCREEN_FADE_MS = 160

/** Los tráilers que no están en el idioma de la app se abren con subtítulos. */
internal fun trailerUrl(key: String, foreign: Boolean): String {
    val subtitles = if (foreign) "&cc_load_policy=1&cc_lang_pref=${if (Lang.isEnglish) "en" else "es"}" else ""
    return "https://www.youtube.com/watch?v=$key$subtitles"
}

private fun openDetails(entry: NavBackStackEntry, block: () -> Unit) { if (entry.isVisible()) block() }

private fun NavBackStackEntry.isVisible() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
