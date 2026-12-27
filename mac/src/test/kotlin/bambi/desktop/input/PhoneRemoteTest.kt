package bambi.desktop.input

import android.content.Context
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.domain.RemoteBridge
import com.shieldstream.tv.settings.remote.PhoneRemoteServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assume
import java.awt.GraphicsEnvironment
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** El móvil como mando, de punta a punta: petición HTTP → tecla en una ventana de Compose de verdad. */
class PhoneRemoteTest {
    @Test fun phone_keys_and_searches_reach_bambi() {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless())
        val root = Files.createTempDirectory("bambi-remote").toFile()
        val bridge = RemoteBridge()
        val server = PhoneRemoteServer(Context(root.resolve("d"), root.resolve("c")), bridge)
        val keys = LinkedBlockingQueue<Key>()
        val url = runCatching { server.start() }.getOrNull()
        Assume.assumeNotNull(url) // sin red local no hay mando
        lateinit var window: ComposeWindow
        try {
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    isAutoRequestFocus = false // no le quita el foco a lo que se esté usando
                    setSize(120, 120)
                    setContent {
                        val focus = remember { FocusRequester() }
                        Box(Modifier.size(100.dp).onKeyEvent { if (it.type == KeyEventType.KeyDown) keys += it.key; true }.focusRequester(focus).focusable())
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    }
                    isVisible = true
                }
            }
            Thread.sleep(800)
            val (base, token) = url!!.split("/#")
            val client = OkHttpClient()
            fun post(path: String, text: String, auth: String = token) = client.newCall(
                Request.Builder().url("$base$path").header("Authorization", "Bearer $auth").post(text.toRequestBody()).build(),
            ).execute().use { it.code }

            assertEquals(401, post("/key", "UP", auth = "otro"))
            assertEquals(400, post("/key", "BORRAR"))
            for ((name, key) in listOf("UP" to Key.DirectionUp, "RIGHT" to Key.DirectionRight, "OK" to Key.Enter, "BACK" to Key.Escape)) {
                assertEquals(200, post("/key", name))
                assertEquals(key, keys.poll(5, TimeUnit.SECONDS), name)
            }
            assertEquals(200, post("/search", "el faro"))
            assertEquals("el faro", bridge.search.value?.text)
        } finally {
            server.stop()
            SwingUtilities.invokeAndWait { runCatching { window.dispose() } }
            root.deleteRecursively()
        }
    }
}
