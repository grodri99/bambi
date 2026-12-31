package com.shieldstream.tv.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import bambi.desktop.input.InputMode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
private class PivotBringIntoViewSpec(private val leadingPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (InputMode.usingMouse) return 0f
        val childSize = abs(size)
        val target = if (childSize <= containerSize && containerSize - leadingPx < childSize) {
            containerSize - childSize
        } else {
            leadingPx
        }
        return offset - target
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvidePivotScroll(leading: Dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { leading.toPx() }
    val spec = remember(px) { PivotBringIntoViewSpec(px) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
private class LivePivotBringIntoViewSpec(private val leadingPx: () -> Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (InputMode.usingMouse) 0f else offset - leadingPx()
}

/**
 * Como [ProvidePivotScroll], pero el sitio se pregunta en cada fotograma: en Inicio la portada, las categorías y las
 * filas se paran cada una a su altura.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideLivePivotScroll(leadingPx: () -> Float, content: @Composable () -> Unit) {
    val spec = remember(leadingPx) { LivePivotBringIntoViewSpec(leadingPx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
private class MinimalBringIntoViewSpec(private val margin: () -> Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, rawSize: Float, containerSize: Float): Float {
        if (InputMode.usingMouse) return 0f
        val marginPx = margin()
        val offset = offset - marginPx
        val size = rawSize + 2 * marginPx
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f
            offset < 0f && trailing > containerSize -> 0f
            abs(offset) < abs(trailing - containerSize) -> offset
            else -> trailing - containerSize
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideMinimalScroll(margin: Dp = 0.dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { margin.toPx() }
    val spec = remember(px) { MinimalBringIntoViewSpec { px } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Como [ProvideMinimalScroll], con un margen que puede cambiar según dónde esté el foco. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideLiveMinimalScroll(marginPx: () -> Float, content: @Composable () -> Unit) {
    val spec = remember(marginPx) { MinimalBringIntoViewSpec(marginPx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * ◀ ▶ no salen de la fila. Al llegar a la última carátula (o a la primera), la búsqueda de foco seguía en esa dirección
 * y saltaba a otra fila o a la barra de arriba.
 */
fun Modifier.keepHorizontalFocus(): Modifier = focusProperties {
    onExit = {
        if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
    }
}.focusGroup()

/** Requests focus after layout and tolerates a target that is still being attached during a view swap. */
suspend fun FocusRequester.requestFocusWithRetry() {
    withFrameNanos { }
    repeat(4) { attempt ->
        if (runCatching { requestFocus() }.getOrDefault(false)) return
        if (attempt < 3) delay(60)
    }
}

/**
 * Consumes the OK release that opened a long-press overlay, before it can click its focused action.
 * The next OK press is delivered normally.
 */
@Composable
fun Modifier.consumeInitialConfirmationKeyUp(): Modifier {
    var waitingForInitialKeyUp by remember { mutableStateOf(true) }
    return onPreviewKeyEvent { event ->
        val confirmationKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (waitingForInitialKeyUp && confirmationKey && event.type == KeyEventType.KeyUp) {
            waitingForInitialKeyUp = false
            true
        } else {
            false
        }
    }
}

fun Modifier.onBackKey(enabled: Boolean, onBack: () -> Unit): Modifier = onKeyEvent { event ->
    if (!enabled || (event.key != Key.Back && event.key != Key.Escape)) return@onKeyEvent false
    if (event.type == KeyEventType.KeyUp) onBack()
    true
}

/**
 * Clic como en la tele, más lo del ratón: al pasar por encima toma el foco (sin desplazar la pantalla, ver
 * [InputMode]) y el botón derecho hace lo que el mantener pulsado.
 */
fun Modifier.tvClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = tvPointer(enabled, null, onClick)

fun Modifier.tvClickable(onLongClick: (() -> Unit)?, onClick: () -> Unit): Modifier = tvPointer(true, onLongClick, onClick)

private fun Modifier.tvPointer(enabled: Boolean, onLongClick: (() -> Unit)?, onClick: () -> Unit): Modifier = composed {
    val requester = remember { FocusRequester() }
    val currentLong by rememberUpdatedState(onLongClick)
    var focused by remember { mutableStateOf(false) }
    val base = if (onLongClick == null) {
        Modifier.clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
    } else {
        Modifier.combinedClickable(interactionSource = null, indication = null, enabled = enabled, onLongClick = onLongClick, onClick = onClick)
    }
    Modifier
        .focusRequester(requester)
        .onFocusChanged { focused = it.isFocused }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type != PointerType.Mouse) continue
                    when (event.type) {
                        PointerEventType.Enter, PointerEventType.Move ->
                            if (InputMode.usingMouse && !focused) runCatching { requester.requestFocus() }
                        PointerEventType.Press -> {
                            runCatching { requester.requestFocus() }
                            val long = currentLong
                            if (long != null && event.buttons.isSecondaryPressed) {
                                change.consume()
                                long()
                            }
                        }
                    }
                }
            }
        }
        .then(base)
}

/**
 * Con arriba/abajo mantenido, deja pasar como mucho una repetición cada [intervalMs] (la primera pulsación nunca se
 * frena). Así el foco baja a un ritmo constante y el scroll lo sigue, en vez de acumular saltos y frenar al final.
 * Es lo que hace el Inicio entre filas.
 */
@Composable
fun Modifier.throttleVerticalRepeat(intervalMs: Long = VERTICAL_REPEAT_MS): Modifier {
    var last by remember { mutableStateOf(0L) }
    return onPreviewKeyEvent { e ->
        val vertical = e.key == Key.DirectionDown || e.key == Key.DirectionUp
        if (e.type != KeyEventType.KeyDown || !vertical || e.nativeKeyEvent.repeatCount == 0) return@onPreviewKeyEvent false
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < intervalMs) true else { last = now; false }
    }
}

/** Ritmo de las filas al mantener arriba/abajo (Inicio, selector de iconos). */
const val VERTICAL_REPEAT_MS = 130L

