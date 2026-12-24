package bambi.desktop.input

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Quién manda ahora: el ratón o el teclado. Con el ratón el foco sigue al puntero pero la pantalla no se desplaza;
 * al pulsar una flecha vuelve el comportamiento de la tele (foco y desplazamiento).
 */
object InputMode {
    @Volatile var usingMouse: Boolean = false

    /** Cuántos campos de texto tienen el foco (0 o 1). */
    @Volatile var textFocus: Int = 0

    val textFieldFocused: Boolean get() = textFocus > 0

    internal fun onArrow() { usingMouse = false }
}

private val ARROWS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Tab)

/**
 * Se pone en la raíz: detecta el ratón (solo si el puntero se mueve de verdad; el contenido que se desplaza bajo un
 * puntero quieto no cuenta), las flechas del teclado y las repeticiones de tecla.
 */
fun Modifier.inputRoot(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            var last = Offset.Unspecified
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                if (change.type != PointerType.Mouse) continue
                if (change.position != last) {
                    last = change.position
                    InputMode.usingMouse = true
                    bambi.desktop.AmbientGate.onPointer()
                } else if (event.type == PointerEventType.Press && bambi.desktop.AmbientGate.onPointer()) {
                    // El clic que quita el salvapantallas no pulsa lo que hay debajo.
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }
    .onPreviewKeyEvent { e ->
        KeyRepeat.onKey(e.nativeKeyEvent, e.type == KeyEventType.KeyDown)
        if (e.type == KeyEventType.KeyDown && e.key in ARROWS) InputMode.onArrow()
        false
    }

/** Con el ratón no se desplaza nada al enfocar; con el teclado, lo que diga el delegado. */
@OptIn(ExperimentalFoundationApi::class)
class MouseAwareSpec(private val delegate: BringIntoViewSpec) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (InputMode.usingMouse) 0f else delegate.calculateScrollDistance(offset, size, containerSize)
}

/** Para pantallas sin su propio ProvidePivotScroll/ProvideMinimalScroll. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideMouseAwareDefault(content: @Composable () -> Unit) {
    val base = LocalBringIntoViewSpec.current
    val spec = remember(base) { MouseAwareSpec(base) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
