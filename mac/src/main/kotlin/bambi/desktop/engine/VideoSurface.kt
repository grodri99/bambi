package bambi.desktop.engine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shieldstream.tv.model.VideoFit

/** Pinta los fotogramas del motor. El encaje (FIT/ZOOM/STRETCH) lo resuelve mpv al dibujar; aquí solo se estira al tamaño de la superficie. */
@Composable
fun VideoSurface(engine: VideoEngine, fit: VideoFit, modifier: Modifier = Modifier) {
    val frame by engine.frame.collectAsState()
    LaunchedEffect(engine, fit) { (engine as? FitAware)?.setFit(fit) }
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { engine.resize(it.width, it.height) },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black)
            frame?.let {
                drawImage(
                    it,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(it.width, it.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.None,
                )
            }
        }
    }
}
