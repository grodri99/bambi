package bambi.desktop.testing

import android.content.Context
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import bambi.desktop.AppDirs
import bambi.desktop.BambiApp
import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.DesktopModule
import bambi.desktop.installImageLoader
import bambi.desktop.secrets.InMemorySecretStore
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** La app completa con repositorios reales sobre carpetas temporales, claves en memoria y catálogo inventado. */
@OptIn(ExperimentalTestApi::class)
object DemoHarness {
    val demoKeys = mapOf("tmdb_key" to "demo-tmdb", "rd_token" to "demo-rd")

    fun run(keys: Map<String, String>, width: Int = 1600, height: Int = 900, steps: ComposeUiTest.(NavHostController, DesktopGraph) -> Unit) {
        val root = Files.createTempDirectory("bambi-demo").toFile()
        try {
            val ctx = Context(File(root, "d"), File(root, "c"))
            val failing = OkHttpClient.Builder().addInterceptor { throw IOException("sin red (demo)") }.build()
            val graph = DaggerDemoComponent.builder().desktopModule(DesktopModule(ctx, InMemorySecretStore(keys)))
                .testNetworkModule(TestNetworkModule(failing)).build()
            installImageLoader(AppDirs(File(root, "d"), File(root, "c")))
            runDesktopComposeUiTest(width = width, height = height) {
                lateinit var nav: NavHostController
                setContent {
                    nav = rememberNavController()
                    BambiApp(graph, ctx, onExit = {}, navController = nav)
                }
                steps(nav, graph)
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
