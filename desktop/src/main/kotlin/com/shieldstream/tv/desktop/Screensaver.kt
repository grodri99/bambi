package com.shieldstream.tv.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Cuándo se tocó por última vez el ratón o el teclado en la ventana de Bambi. */
object Activity {
    @Volatile
    var last = System.currentTimeMillis()

    fun watch() {
        val mask = java.awt.AWTEvent.KEY_EVENT_MASK or java.awt.AWTEvent.MOUSE_EVENT_MASK or java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK or java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK
        runCatching { java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ last = System.currentTimeMillis() }, mask) }
    }
}

/** Salvapantallas de Bambi: fondos de películas y series, su logo y la hora. Nunca durante un vídeo. */
@Composable
fun Screensaver(minutes: Int, enabled: Boolean, titles: () -> List<CatalogItem>) {
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(minutes, enabled) {
        showing = false
        if (minutes <= 0 || !enabled) return@LaunchedEffect
        while (true) {
            showing = System.currentTimeMillis() - Activity.last > minutes * 60_000L
            delay(if (showing) 150 else 2_000)
        }
    }
    if (showing) SaverSlides(remember { titles().filter { it.backdropUrl != null }.distinctBy { it.key }.shuffled().take(40) })
}

@Composable
internal fun SaverSlides(items: List<CatalogItem>) {
    var index by remember { mutableIntStateOf(0) }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(items) { while (true) { delay(12_000); if (items.isNotEmpty()) index = (index + 1) % items.size } }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(5_000) } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(items.getOrNull(index), animationSpec = tween(1_600)) { item ->
            Box(Modifier.fillMaxSize()) {
                val drift = remember(item) { Animatable(0f) }
                LaunchedEffect(item) { drift.animateTo(1f, tween(14_000, easing = LinearEasing)) }
                RemoteImage(item?.backdropUrl, Modifier.fillMaxSize().graphicsLayer { val s = 1.03f + drift.value * 0.05f; scaleX = s; scaleY = s })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                if (item != null) Box(Modifier.align(Alignment.BottomStart).padding(56.dp)) { TitleLogo(item, rememberFacts(item), 110.dp) }
            }
        }
        Text(now.format(DateTimeFormatter.ofPattern("H:mm")), color = Color.White.copy(alpha = 0.92f), fontSize = 64.sp, fontWeight = FontWeight.Light, modifier = Modifier.align(Alignment.BottomEnd).padding(56.dp))
    }
}
