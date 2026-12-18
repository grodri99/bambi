package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.painter.Painter

/** Ids sintéticos de R → archivo, según res-index.txt (lo genera la compilación). */
object ResIndex {
    private val map: Map<Int, String> by lazy {
        val text = ResIndex::class.java.classLoader.getResourceAsStream("res-index.txt")?.bufferedReader()?.readText().orEmpty()
        text.lines().filter { ':' in it }.associate { it.substringBefore(':').toInt() to it.substringAfter(':') }
    }

    fun path(id: Int): String = map[id] ?: error("Recurso desconocido: $id")

    fun bytes(id: Int): ByteArray =
        ResIndex::class.java.classLoader.getResourceAsStream(path(id))!!.use { it.readBytes() }
}

@Composable
fun painterResource(id: Int): Painter = remember(id) {
    BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(ResIndex.bytes(id)).toComposeImageBitmap())
}
