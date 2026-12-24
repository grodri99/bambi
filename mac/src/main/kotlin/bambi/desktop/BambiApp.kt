package bambi.desktop

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.onKeyEvent
import androidx.navigation.compose.currentBackStackEntryAsState
import bambi.desktop.input.BackDispatcher
import bambi.desktop.input.GlobalKeys
import bambi.desktop.input.TabRequests
import bambi.desktop.input.inputRoot
import bambi.desktop.input.ProvideMouseAwareDefault
import com.shieldstream.tv.ui.component.TopTab
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.LocalDesktopGraph
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.LocalSoftBackdrops
import com.shieldstream.tv.ui.theme.ShieldStreamTheme

/** Todo lo que MainActivity ponía alrededor de AppNavHost: tema, ajustes globales, densidad y aviso del llavero. */
@Composable
fun BambiApp(
    graph: DesktopGraph,
    context: Context,
    onExit: () -> Unit,
    navController: androidx.navigation.NavHostController = androidx.navigation.compose.rememberNavController(),
) {
    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    // Ciclo de vida de la «actividad»: siempre en primer plano mientras la ventana existe.
    val lifecycleOwner = remember {
        object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).also { it.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val profiles = graph.profiles()
    val settings = graph.settings()
    val active by profiles.active.collectAsState()
    LaunchedEffect(active.theme) { AppColors.applyTheme(active.theme) }
    remember { AppColors.applySkin(settings.currentSkin) }
    val skin by settings.skin.collectAsState(initial = settings.currentSkin)
    LaunchedEffect(skin) { AppColors.applySkin(skin) }
    val extras by settings.extras.collectAsState(initial = settings.currentExtras)
    // Como la tele al arrancar: busca una versión nueva (como mucho cada 6 h) y la avisa con el diálogo de siempre.
    LaunchedEffect(Unit) { graph.updates().check(manual = false) }
    val lightweight by settings.lightweightUi.collectAsState(initial = settings.lightweightUiEnabled)
    val soft by settings.softBackdrops.collectAsState(initial = settings.softBackdropsEnabled)
    val highRes by settings.highResBackdrops.collectAsState(initial = settings.highResBackdropsEnabled)
    val size = LocalWindowInfo.current.containerSize
    val density = if (size.width > 0 && size.height > 0) tvDensity(size.width, size.height) else LocalDensity.current.density
    val tokens = graph.tokenStore()
    val available by tokens.available.collectAsState()
    val saveFailed by tokens.saveFailed.collectAsState()

    CompositionLocalProvider(
        LocalDesktopGraph provides graph,
        LocalContext provides context,
        LocalViewModelStoreOwner provides owner,
        androidx.lifecycle.compose.LocalLifecycleOwner provides lifecycleOwner,
        LocalDensity provides Density(density, 1f),
        LocalLightweightUi provides lightweight,
        LocalSoftBackdrops provides soft,
        LocalHighResBackdrops provides highRes,
    ) {
        ShieldStreamTheme {
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val entry by navController.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            DisposableEffect(navController, focusManager) {
                GlobalKeys.actions = GlobalKeys.Actions(
                    back = { BackDispatcher.dispatch() },
                    search = {
                        if (navController.currentDestination?.route == "main") TabRequests.request(TopTab.SEARCH)
                        else if (navController.currentDestination?.route !in setOf("setup", "profiles", "player")) {
                            navController.navigate("main") { popUpTo(navController.graph.id) { inclusive = true } }
                            TabRequests.request(TopTab.SEARCH)
                        }
                    },
                    settings = {
                        if (navController.currentDestination?.route !in setOf("setup", "settings", "player")) navController.navigate("settings")
                    },
                    clearFocus = { focusManager.clearFocus() },
                    moveFocus = { focusManager.moveFocus(it) },
                )
                onDispose { GlobalKeys.actions = null }
            }
            ProvideMouseAwareDefault {
                // La raíz es enfocable: si ningún elemento tiene el foco, las teclas llegan igualmente a los atajos.
                val rootFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                var rootHasFocus by remember { androidx.compose.runtime.mutableStateOf(false) }
                // Si el foco se pierde del todo (pantalla que desaparece), vuelve a la raíz para que las teclas sigan llegando.
                LaunchedEffect(rootHasFocus) {
                    if (!rootHasFocus) {
                        androidx.compose.runtime.withFrameNanos { }
                        runCatching { rootFocus.requestFocus() }
                    }
                }
                Box(
                    Modifier.fillMaxSize().background(AppColors.Canvas).inputRoot()
                        .onKeyEvent { GlobalKeys.handle(it) }
                        .onFocusChanged { rootHasFocus = it.hasFocus }
                        .focusRequester(rootFocus)
                        .focusable(),
                ) {
                    DesktopNavHost(graph, onExit, navController)
                    // «‹» para ir atrás con el ratón, fuera de las pantallas raíz.
                    if (showGlobalBack(route)) {
                        BackArrow(Modifier.align(Alignment.TopStart)) { BackDispatcher.dispatch() }
                    }
                    AmbientOverlay(extras.screensaverMinutes * 60_000L, allowed = route != null && route !in NO_SCREENSAVER_ROUTES)
                    if (!available || saveFailed) KeychainNotice(Modifier.align(Alignment.BottomCenter), saveFailed = available)
                }
            }
        }
    }
}

/** macOS negó el acceso al llavero: se dice qué pasó, que las claves no se han tocado y cómo arreglarlo. */
@Composable
fun KeychainNotice(modifier: Modifier = Modifier, saveFailed: Boolean = false) {
    Column(
        modifier
            .padding(12.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .background(Color(0xE6401010), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(localizedStringResource(if (saveFailed) StringsR.string.desktop_keychain_save_title else StringsR.string.desktop_keychain_denied_title), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(localizedStringResource(if (saveFailed) StringsR.string.desktop_keychain_save_body else StringsR.string.desktop_keychain_denied_body), color = Color(0xFFE0E0E0), fontSize = 12.sp)
    }
}

private val ROOT_ROUTES = setOf("main", "profiles", "setup")

/** El reproductor trae su propio «Volver»: el «‹» global no se pinta encima. */
internal fun showGlobalBack(route: String?) = route != null && route !in ROOT_ROUTES && route != "player"

/** Botón «‹» arriba a la izquierda: lo mismo que Esc. */
@Composable
private fun BackArrow(modifier: Modifier, onBack: () -> Unit) {
    Box(
        modifier
            .padding(10.dp)
            .size(32.dp)
            .background(Color(0x99000000), CircleShape)
            .clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Text("‹", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(bottom = 3.dp))
    }
}
