package bambi.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.theme.AppColors

fun formatClock(ms: Long): String {
    val t = (ms.coerceAtLeast(0)) / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Barra horizontal con clic y arrastre (tiempo y volumen). [live]: avisa mientras se arrastra, no solo al soltar. */
@Composable
fun BarSlider(
    fraction: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, live: Boolean = false, height: Int = 28,
    /** Por dónde pasa el ratón, también arrastrando; null cuando se va. */
    onHover: ((Float?) -> Unit)? = null,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = (drag ?: fraction).coerceIn(0f, 1f)
    fun frac(x: Float) = if (size.width > 0) (x / size.width).coerceIn(0f, 1f) else 0f
    Box(
        modifier
            .height(height.dp)
            .onSizeChanged { size = it }
            .let { m ->
                if (onHover == null) m else m.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val at = e.changes.first().position
                            val inside = at.x >= 0 && at.x < size.width && at.y >= 0 && at.y < size.height
                            // Arrastrando sigue aunque el ratón se salga de la barra.
                            onHover(if (e.buttons.isPrimaryPressed || inside && e.type != PointerEventType.Exit) frac(at.x) else null)
                        }
                    }
                }
            }
            .pointerInput(Unit) { detectTapGestures { onChange(frac(it.x)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = frac(it.x); if (live) onChange(drag!!) },
                    onDragEnd = { drag?.let { if (!live) onChange(it) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, _ -> drag = frac(change.position.x); if (live) onChange(drag!!) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(shown).height(4.dp).clip(RoundedCornerShape(2.dp)).background(AppColors.Accent))
        BoxWithThumb(shown, size)
    }
}

@Composable
private fun BoxWithThumb(fraction: Float, size: IntSize) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val x = with(density) { (size.width * fraction).toDp() }
    Box(Modifier.offset(x = (x - 6.dp).coerceAtLeast(0.dp)).size(12.dp).clip(CircleShape).background(Color.White))
}

/** Botón de la barra: no coge el foco (las teclas son del reproductor); se maneja con el ratón. */
@Composable
fun CtrlButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tag: String? = null, icon: (DrawScope.() -> Unit)? = null) {
    var hover by remember { mutableStateOf(false) }
    Box(
        modifier
            .let { if (tag != null) it.testTag(tag) else it }
            .height(36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (hover) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        hover = e.type != PointerEventType.Exit
                    }
                }
            }
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Box(Modifier.size(16.dp).drawBehind(icon))
        else Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

fun DrawScope.playIcon() {
    drawPath(Path().apply { moveTo(size.width * 0.15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * 0.15f, size.height); close() }, Color.White)
}

fun DrawScope.pauseIcon() {
    val w = size.width * 0.28f
    drawRect(Color.White, Offset(size.width * 0.1f, 0f), androidx.compose.ui.geometry.Size(w, size.height))
    drawRect(Color.White, Offset(size.width * 0.62f, 0f), androidx.compose.ui.geometry.Size(w, size.height))
}

fun DrawScope.speakerIcon(muted: Boolean) {
    drawPath(Path().apply {
        moveTo(0f, size.height * 0.35f); lineTo(size.width * 0.3f, size.height * 0.35f); lineTo(size.width * 0.6f, 0f)
        lineTo(size.width * 0.6f, size.height); lineTo(size.width * 0.3f, size.height * 0.65f); lineTo(0f, size.height * 0.65f); close()
    }, Color.White)
    if (muted) drawLine(Color.White, Offset(size.width * 0.7f, size.height * 0.2f), Offset(size.width, size.height * 0.8f), 2f)
    else drawArc(Color.White, -45f, 90f, false, Offset(size.width * 0.45f, size.height * 0.2f), androidx.compose.ui.geometry.Size(size.width * 0.5f, size.height * 0.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
}

fun DrawScope.fullscreenIcon(exit: Boolean) {
    val c = size.width * 0.35f; val s = size.width; val w = 2f
    fun l(a: Offset, b: Offset) = drawLine(Color.White, a, b, w)
    if (!exit) {
        l(Offset(0f, c), Offset(0f, 0f)); l(Offset(0f, 0f), Offset(c, 0f)); l(Offset(s - c, 0f), Offset(s, 0f)); l(Offset(s, 0f), Offset(s, c))
        l(Offset(0f, s - c), Offset(0f, s)); l(Offset(0f, s), Offset(c, s)); l(Offset(s - c, s), Offset(s, s)); l(Offset(s, s), Offset(s, s - c))
    } else {
        l(Offset(c, 0f), Offset(c, c)); l(Offset(c, c), Offset(0f, c)); l(Offset(s - c, 0f), Offset(s - c, c)); l(Offset(s - c, c), Offset(s, c))
        l(Offset(c, s), Offset(c, s - c)); l(Offset(c, s - c), Offset(0f, s - c)); l(Offset(s - c, s), Offset(s - c, s - c)); l(Offset(s - c, s - c), Offset(s, s - c))
    }
}
