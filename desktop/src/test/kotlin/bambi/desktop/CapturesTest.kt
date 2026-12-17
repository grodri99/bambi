package bambi.desktop

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.testing.DaggerDemoComponent
import bambi.desktop.testing.TestNetworkModule
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkImage

/**
 * Capturas de las pantallas originales con datos INVENTADOS (sin red, sin claves reales).
 * Solo corre con -Pcaptures=<carpeta>; guarda un PNG por pantalla.
 */
@OptIn(ExperimentalTestApi::class)
class CapturesTest {
    private val outDir = System.getProperty("bambi.captures")?.let(::File)

    private fun save(name: String, img: androidx.compose.ui.graphics.ImageBitmap) {
        val dir = outDir ?: return
        dir.mkdirs()
        File(dir, "$name.png").writeBytes(SkImage.makeFromBitmap(img.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private fun run(keys: Map<String, String>, steps: androidx.compose.ui.test.ComposeUiTest.(NavHostController, bambi.desktop.di.DesktopGraph, String) -> Unit) {
        if (outDir == null) return
        val root = Files.createTempDirectory("bambi-cap").toFile()
        try {
            val ctx = Context(File(root, "d"), File(root, "c"))
            val failing = OkHttpClient.Builder().addInterceptor { throw IOException("sin red (demo)") }.build()
            val graph = DaggerDemoComponent.builder().desktopModule(DesktopModule(ctx, InMemorySecretStore(keys)))
                .testNetworkModule(TestNetworkModule(failing)).build()
            installImageLoader(AppDirs(File(root, "d"), File(root, "c")))
            runDesktopComposeUiTest(width = 1600, height = 900) {
                lateinit var nav: NavHostController
                setContent {
                    nav = rememberNavController()
                    BambiApp(graph, ctx, onExit = {}, navController = nav)
                }
                steps(nav, graph, "")
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.snap(name: String, waitMs: Long = 1500) {
        waitForIdle(); Thread.sleep(waitMs); mainClock.advanceTimeBy(1000); waitForIdle()
        save(name, onRoot().captureToImage())
    }

    private val demoKeys = mapOf("tmdb_key" to "demo-tmdb", "rd_token" to "demo-rd")

    @Test fun setup() = run(emptyMap()) { _, _, _ -> snap("01-setup") }

    @Test fun screens() = run(demoKeys) { nav, graph, _ ->
        snap("02-perfiles")
        runOnUiThread { nav.navigate("main") }
        snap("03-inicio", 3000)
        runCatching { onNodeWithText("Series").performClick() }; snap("04-series", 2500)
        runCatching { onNodeWithText("Mi lista").performClick() }; snap("05-mi-lista", 1500)
        val item: CatalogItem = kotlinx.coroutines.runBlocking { graph.catalog().getItem(MediaType.MOVIE, "1")!! }
        graph.selectedContent().selectItem(item)
        runOnUiThread { nav.navigate("details") }
        snap("06-ficha", 3000)
        runOnUiThread { nav.navigate("settings") }
        snap("08-ajustes", 2000)
        runOnUiThread { nav.navigate("phone_config") }
        snap("09-movil", 2500)
        runOnUiThread { nav.navigate("player") }
        snap("10-reproductor-marcador")
    }
}
