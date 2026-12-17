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
    val lightweight by settings.lightweightUi.collectAsState(initial = settings.lightweightUiEnabled)
    val soft by settings.softBackdrops.collectAsState(initial = settings.softBackdropsEnabled)
    val highRes by settings.highResBackdrops.collectAsState(initial = settings.highResBackdropsEnabled)
    val size = LocalWindowInfo.current.containerSize
    val density = if (size.width > 0 && size.height > 0) tvDensity(size.width, size.height) else LocalDensity.current.density
    val tokens = graph.tokenStore()
    val available by tokens.available.collectAsState()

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
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                DesktopNavHost(graph, onExit, navController)
                if (!available) KeychainNotice(Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** macOS negó el acceso al llavero: se dice qué pasó, que las claves no se han tocado y cómo arreglarlo. */
@Composable
fun KeychainNotice(modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(12.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .background(Color(0xE6401010), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(localizedStringResource(StringsR.string.desktop_keychain_denied_title), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(localizedStringResource(StringsR.string.desktop_keychain_denied_body), color = Color(0xFFE0E0E0), fontSize = 12.sp)
    }
}
