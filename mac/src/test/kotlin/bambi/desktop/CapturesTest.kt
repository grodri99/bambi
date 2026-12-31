package bambi.desktop

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.testing.DemoHarness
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

    private fun run(keys: Map<String, String>, steps: androidx.compose.ui.test.ComposeUiTest.(NavHostController, bambi.desktop.di.DesktopGraph) -> Unit) {
        if (outDir == null) return
        DemoHarness.run(keys, steps = steps)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.snap(name: String, waitMs: Long = 1500) {
        waitForIdle(); Thread.sleep(waitMs); mainClock.advanceTimeBy(1000); waitForIdle()
        save(name, onRoot().captureToImage())
    }

    private val demoKeys = DemoHarness.demoKeys

    @Test fun setup() = run(emptyMap()) { _, _ -> snap("01-setup") }

    @Test fun what_to_watch() = run(demoKeys) { nav, _ ->
        runOnUiThread { nav.navigate("main") }; waitForIdle(); Thread.sleep(800)
        runOnUiThread { nav.navigate("what_to_watch") }
        snap("11-que-vemos", 2000)
        repeat(3) { onRoot().performKeyInput { pressKey(Key.DirectionDown) }; waitForIdle(); mainClock.advanceTimeBy(300) }
        snap("11b-que-vemos-ideas", 800)
    }

    /** Las páginas pasan solas con el tiempo: aquí el reloj solo avanza cuando se dice. */
    @Test fun year() = run(demoKeys) { nav, _ ->
        runOnUiThread { nav.navigate("main") }; waitForIdle(); Thread.sleep(800); waitForIdle()
        mainClock.autoAdvance = false
        runOnUiThread { nav.navigate("year") }
        for (page in 0..9) {
            repeat(12) { mainClock.advanceTimeBy(100); Thread.sleep(40) }
            save("12-tu-anio-$page", onRoot().captureToImage())
            onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        }
    }

    @Test fun screens() = run(demoKeys) { nav, graph ->
        snap("02-perfiles")
        runOnUiThread { nav.navigate("main") }
        snap("03-inicio", 3000)
        runCatching { onNodeWithText("Series").performClick() }; snap("04-series", 2500)
        runCatching { onNodeWithText("Mi lista").performClick() }; snap("05-mi-lista", 1500)
        runOnUiThread { bambi.desktop.input.TabRequests.request(com.shieldstream.tv.ui.component.TopTab.SEARCH) }
        snap("05b-buscar-vacio", 1200)
        onRoot().performKeyInput { pressKey(Key.F); pressKey(Key.A); pressKey(Key.R); pressKey(Key.O) }
        snap("05c-buscar-faro", 2000)
        val item: CatalogItem = kotlinx.coroutines.runBlocking { graph.catalog().getItem(MediaType.MOVIE, "1")!! }
        graph.selectedContent().selectItem(item)
        runOnUiThread { nav.navigate("details") }
        snap("06-ficha", 3000)
        runCatching { onNodeWithText("Fuentes").performClick() }
        snap("07-fuentes", 2500)
        runOnUiThread { nav.navigate("settings") }
        snap("08-ajustes", 2000)
        runOnUiThread { nav.navigate("phone_config") }
        snap("09-movil", 2500)
        runOnUiThread { nav.navigate("phone_remote") }
        snap("09b-mando", 2000)
        runOnUiThread { nav.navigate("player") }
        snap("10-reproductor-marcador")
    }
}
