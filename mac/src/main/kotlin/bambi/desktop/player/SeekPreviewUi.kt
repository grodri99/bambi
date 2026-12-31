package bambi.desktop.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.theme.AppColors

/** Mientras llega la suya, la más cercana: en el centro, hasta de dos minutos y medio; a los lados, casi la misma. */
private const val CENTER_TOLERANCE_MS = 160_000L
private const val SIDE_TOLERANCE_MS = 6_000L
private const val AHEAD_SLOTS = 4

/**
 * Encima de la barra, lo que hay donde está el ratón. No ocupa sitio: se pone sobre [fraction] sin salirse por los lados.
 * Va dentro de una caja del ancho de la barra.
 */
@Composable
fun SeekHoverPreview(previews: SeekPreviews?, timeMs: Long, fraction: Float) {
    val slot = Math.round(timeMs.toDouble() / PREVIEW_SLOT_MS)
    DisposableEffect(previews, slot) {
        previews?.want(listOf(slot * PREVIEW_SLOT_MS))
        onDispose { previews?.want(emptyList()) }
    }
    previews?.version // Se repinta con cada una que llega.
    Column(
        Modifier.layout { measurable, constraints ->
            val bar = constraints.maxWidth
            val p = measurable.measure(Constraints())
            layout(0, 0) { p.place((bar * fraction - p.width / 2f).toInt().coerceIn(0, (bar - p.width).coerceAtLeast(0)), -p.height - 6.dp.roundToPx()) }
        }.testTag("seek_hover"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (previews != null && !previews.broken) {
            PreviewCard(previews.image(timeMs, CENTER_TOLERANCE_MS), null, 224.dp, highlighted = true)
            Spacer(Modifier.height(6.dp))
        }
        TimePill(timeMs)
    }
}

/** Con ◀ ▶: el punto elegido en el centro y dos a cada lado. Un clic en una va a ese punto. */
@Composable
fun SeekStrip(previews: SeekPreviews?, targetMs: Long, durationMs: Long, onPick: (Long) -> Unit, modifier: Modifier = Modifier) {
    val last = (durationMs / PREVIEW_SLOT_MS).coerceAtLeast(0)
    val center = Math.round(targetMs.toDouble() / PREVIEW_SLOT_MS).coerceIn(0, last)
    var previous by remember { mutableLongStateOf(center) }
    LaunchedEffect(previews, center) {
        // Hacia donde se va, algunas más de las que se ven.
        val dir = if (center >= previous) 1 else -1
        previous = center
        val slots = listOf(0, dir, -dir, 2 * dir, -2 * dir) + (3..AHEAD_SLOTS).map { it * dir }
        previews?.want(slots.map { center + it }.filter { it in 0..last }.map { it * PREVIEW_SLOT_MS })
    }
    DisposableEffect(previews) { onDispose { previews?.want(emptyList()) } }
    previews?.version
    Column(modifier.fillMaxWidth().testTag("seek_strip"), horizontalAlignment = Alignment.CenterHorizontally) {
        TimePill(targetMs)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().wrapContentWidth(unbounded = true),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            for (slot in center - 2..center + 2) {
                val chosen = slot == center
                val width = if (chosen) 240.dp else 192.dp
                if (slot !in 0..last) { Spacer(Modifier.width(width)); continue }
                val time = if (chosen) targetMs else slot * PREVIEW_SLOT_MS
                PreviewCard(
                    previews?.image(time, if (chosen) CENTER_TOLERANCE_MS else SIDE_TOLERANCE_MS), formatClock(time), width, chosen,
                    Modifier.pointerInput(time) { detectTapGestures { onPick(time) } }.testTag("seek_card_${slot - center}"),
                )
            }
        }
    }
}

@Composable
private fun TimePill(timeMs: Long) = Text(
    formatClock(timeMs), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp).testTag("seek_time"),
)

@Composable
private fun PreviewCard(shown: SeekPreviews.Shown?, label: String?, width: Dp, highlighted: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.size(width, width * 9 / 16).clip(shape).background(AppColors.Dialog)
            .border(if (highlighted) 2.dp else 1.dp, Color.White.copy(alpha = if (highlighted) 0.9f else 0.2f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (shown != null) {
            Image(
                shown.image, null, contentScale = ContentScale.Fit, alpha = if (shown.exact) 1f else 0.5f,
                modifier = Modifier.fillMaxSize().testTag(if (shown.exact) "seek_image" else "seek_image_near"),
            )
        } else if (label != null) {
            Text(label, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        }
    }
}
