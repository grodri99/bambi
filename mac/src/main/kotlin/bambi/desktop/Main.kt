package bambi.desktop

import android.content.Context
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import bambi.desktop.di.DaggerDesktopComponent
import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.DesktopModule
import bambi.desktop.input.GlobalKeys
import bambi.desktop.input.KeyRepeat
import bambi.desktop.player.ActivePlayer
import bambi.desktop.player.KeepAwake
import bambi.desktop.input.WindowMode
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.WindowPlacement
import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.secrets.KeychainSecretStore
import bambi.desktop.secrets.SecretStore
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.shieldstream.tv.model.DeviceProfile
import okio.Path.Companion.toOkioPath
import java.awt.Dimension
import java.io.File

fun createGraph(context: Context, secrets: SecretStore): DesktopGraph {
    // Con el .app no hay carpeta de proyecto: se busca primero en los datos de la app y luego junto al proyecto.
    val inData = File(context.dataDir, "local.properties")
    val local = System.getProperty("bambi.localProperties")?.let(::File) ?: inData.takeIf { it.exists() } ?: File("../local.properties")
    return DaggerDesktopComponent.builder()
        .desktopModule(
            DesktopModule(
                context, secrets, DesktopModule.traktCredentials(local, bambi.desktop.build.BuildInfo.properties),
                context.versionName, bambi.desktop.build.BuildInfo.updateRepo,
            ),
        )
        .build()
}

/** Caché de imágenes de Coil: tamaños como en el original y en ~/Library/Caches/Bambi/image_cache. */
fun installImageLoader(dirs: AppDirs) {
    SingletonImageLoader.setSafe { ctx ->
        ImageLoader.Builder(ctx)
            .crossfade(false)
            .memoryCache { MemoryCache.Builder().maxSizeBytes(DeviceProfile.imageMemoryCacheBytes("Mac").toLong()).build() }
            .diskCache {
                DiskCache.Builder().directory(File(dirs.cache, "image_cache").also { it.mkdirs() }.toOkioPath())
                    .maxSizeBytes(DeviceProfile.imageDiskCacheBytes("Mac")).build()
            }
            .build()
    }
}

private fun loadWindow(file: File): List<Int>? =
    runCatching { file.readText().trim().split(' ').map { it.toInt() } }.getOrNull()?.takeIf { it.size == 4 }

fun main() {
    val dirs = AppDirs.fromSystem()
    installImageLoader(dirs)
    val winFile = File(dirs.data, "window.txt")
    application {
        var generation by remember { mutableStateOf(0) }
        val context = remember { Context(dirs.data, dirs.cache).also { it.versionName = bambi.desktop.build.BuildInfo.version } }
        val secrets = remember {
            if (System.getProperty("bambi.memorySecrets") == "true") InMemorySecretStore() else KeychainSecretStore()
        }
        val saved = remember { loadWindow(winFile) }
        val state = rememberWindowState(
            size = DpSize((saved?.get(0) ?: 1280).dp, (saved?.get(1) ?: 720).dp),
            position = saved?.let { WindowPosition(it[2].dp, it[3].dp) } ?: WindowPosition.PlatformDefault,
        )
        fun saveWindow() = runCatching {
            winFile.parentFile.mkdirs()
            val p = state.position
            winFile.writeText("${state.size.width.value.toInt()} ${state.size.height.value.toInt()} ${if (p.isSpecified) p.x.value.toInt() else 100} ${if (p.isSpecified) p.y.value.toInt() else 100}")
        }
        // Salida (⌘Q, cerrar ventana, reinicio): guarda el minuto, avisa a Trakt (hasta 2 s) y escribe todo a disco.
        fun shutdown() {
            KeepAwake.shared.stop(); ActivePlayer.closeNow(); context.flush(); ActivePlayer.awaitTrakt(); saveWindow()
        }
        remember {
            runCatching {
                if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
                    java.awt.Desktop.getDesktop().setQuitHandler { _, response -> response.cancelQuit(); shutdown(); exitApplication() }
                }
            }
            Runtime.getRuntime().addShutdownHook(Thread { ActivePlayer.closeNow(); context.flush() })
        }
        // Reiniciar: del .app se relanza; con `gradle run` se recrea el grafo y la navegación.
        AppLifecycle.onRestart = {
            shutdown()
            if (AppLifecycle.relaunchBundle()) exitApplication() else generation++
        }
        SideEffect { WindowMode.fullscreen = state.placement == WindowPlacement.Fullscreen }
        GlobalKeys.toggleFullscreen = {
            state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
        }
        Window(
            onCloseRequest = { shutdown(); exitApplication() },
            state = state,
            title = "Bambi",
            onPreviewKeyEvent = { e ->
                KeyRepeat.onKey(e.nativeKeyEvent, e.type == KeyEventType.KeyDown)
                AmbientGate.onKey(released = e.type == KeyEventType.KeyUp)
            },
            // Atajos aunque ningún elemento tenga el foco (Esc, ⌘[, ⌘F, ⌘, y ⌃⌘F).
            onKeyEvent = { GlobalKeys.handle(it) },
        ) {
            window.minimumSize = Dimension(960, 540)
            key(generation) {
                val graph = remember { createGraph(context, secrets) }
                // Las otras teles de casa ven este Mac mientras la ventana está abierta y sin minimizar.
                LaunchedEffect(graph, state.isMinimized) { graph.nearby().setVisible(!state.isMinimized) }
                DisposableEffect(graph) { onDispose { graph.nearby().setVisible(false) } }
                BambiApp(graph, context, onExit = { shutdown(); exitApplication() })
            }
        }
    }
}
