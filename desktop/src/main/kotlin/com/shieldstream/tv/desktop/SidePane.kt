package com.shieldstream.tv.desktop

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Pantallas con menú a la izquierda y contenido a la derecha, como en la tele (core/ui, SidePane.kt): texto sobre el fondo
// y, en lo que tiene el puntero o el foco, todo invertido a blanco.

/** Degradado de Ajustes: en Cristal, teñido arriba con el color del perfil. */
internal val ScreenGradient: Brush
    get() = Brush.verticalGradient(
        listOf(if (BambiColors.FloatingBar) lerp(BambiColors.Background, BambiColors.AccentDark, 0.42f) else BambiColors.BackgroundRaised, BambiColors.Background),
    )

private val RowShape get() = RoundedCornerShape(if (BambiColors.FloatingBar) 16.dp else 10.dp)

/** Con un panel abierto, lo de debajo no se toca ni coge el foco. */
internal val LocalCovered = staticCompositionLocalOf { false }

/** Dentro de un panel: los títulos de las secciones antiguas salen como el del panel. */
internal val LocalInPanel = staticCompositionLocalOf { false }

/** Entrada del menú de la izquierda: con el teclado se ve lo suyo al pasar por ella; con el ratón, al pulsarla. */
@Composable
internal fun SideMenuItem(text: String, selected: Boolean, requester: FocusRequester, note: String? = null, onSelect: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focus by interaction.collectIsFocusedAsState()
    val focused = focus && InputMode.keyboard
    LaunchedEffect(focused) { if (focused) onSelect() }
    val ink = if (focused) Color.Black else if (selected || hovered) Color.White else Color.White.copy(alpha = 0.68f)
    Row(
        Modifier.fillMaxWidth().clip(BambiShapes.Control)
            .background(
                when {
                    focused -> Color.White
                    selected && BambiColors.FloatingBar -> BambiColors.Accent.copy(alpha = 0.26f)
                    selected -> Color.White.copy(alpha = 0.15f)
                    hovered -> Color.White.copy(alpha = 0.07f)
                    else -> Color.Transparent
                },
            )
            .focusRequester(requester).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = !LocalCovered.current, onClick = onSelect)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = ink, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        note?.let { Text(it, color = ink.copy(alpha = ink.alpha * 0.72f), fontSize = 14.sp, maxLines = 1) }
    }
}

/** Fila de la derecha: con el puntero o el foco pasa a blanco con todo en negro ([ink]). */
@Composable
internal fun FocusRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    requester: FocusRequester = remember { FocusRequester() },
    onHot: () -> Unit = {},
    enabled: Boolean = !LocalCovered.current,
    content: @Composable RowScope.(ink: Color, hot: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // Aparte: con «enabled && …isHot()», las filas tapadas por un panel se lo saltaban y Bambi se cerraba al destaparlas.
    val touched = interaction.isHot()
    val hot = enabled && touched
    LaunchedEffect(hot) { if (hot) onHot() }
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RowShape)
            .background(if (hot) Color.White else Color.White.copy(alpha = 0.05f))
            .focusRequester(requester).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(if (hot) Color.Black else Color.White, hot) }
}

/** Interruptor. [onLight]: la fila está en blanco. */
@Composable
internal fun TvSwitch(checked: Boolean, onLight: Boolean) {
    val knob by animateDpAsState(if (checked) 22.dp else 0.dp, tween(140))
    val track = when {
        checked -> BambiColors.Accent
        onLight -> Color.Black.copy(alpha = 0.26f)
        else -> Color.White.copy(alpha = 0.24f)
    }
    Box(Modifier.size(width = 48.dp, height = 26.dp).background(track, BambiShapes.Pill).padding(3.dp)) {
        Box(Modifier.offset(x = knob).size(20.dp).background(Color.White, CircleShape))
    }
}

/** Una opción de un panel. */
internal class Choice(val label: String, val note: String? = null, val sample: (@Composable () -> Unit)? = null)

/** El panel que entra por la derecha para elegir algo sin salir de la pantalla. Hay uno como mucho. */
@Stable
internal class SidePanels {
    class Spec(val title: String?, val summary: String?, val width: Dp, val origin: FocusRequester?, val content: @Composable ColumnScope.() -> Unit)

    var current by mutableStateOf<Spec?>(null)
        private set

    fun open(title: String?, summary: String? = null, origin: FocusRequester? = null, width: Dp = 480.dp, content: @Composable ColumnScope.() -> Unit) {
        current = Spec(title, summary, width, origin, content)
    }

    fun close() { current = null }
}

internal val LocalSidePanels = staticCompositionLocalOf { SidePanels() }

@Composable
internal fun SidePanelHost(panels: SidePanels) {
    val target = panels.current
    var last by remember { mutableStateOf<SidePanels.Spec?>(null) }
    val enter by animateFloatAsState(if (target != null) 1f else 0f, tween(170), finishedListener = { if (it == 0f) last = null })
    SideEffect { if (target != null) last = target }
    if (target != null) DisposableEffect(Unit) {
        val close: () -> Boolean = { panels.close(); true }
        BackPress.handler = close
        onDispose { if (BackPress.handler === close) BackPress.handler = null }
    }
    // Al cerrar, el foco vuelve a la fila de la que salió.
    LaunchedEffect(target) {
        if (target == null) last?.origin?.let { delay(30); if (InputMode.keyboard) runCatching { it.requestFocus() } }
    }
    val spec = target ?: last ?: return
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = enter }
            .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.86f))))
            .clickable(remember { MutableInteractionSource() }, indication = null) { panels.close() },
    ) {
        Column(
            Modifier.align(Alignment.CenterEnd).graphicsLayer { translationX = (1f - enter) * 48.dp.toPx() }
                .fillMaxHeight().width(spec.width)
                .background(BambiColors.Surface).border(1.dp, BambiColors.Stroke)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(start = 32.dp, end = 32.dp, top = 48.dp),
        ) {
            CompositionLocalProvider(LocalCovered provides false, LocalInPanel provides true) {
                if (spec.title != null) {
                    PanelTitle(spec.title, spec.summary)
                    Spacer(Modifier.height(20.dp))
                }
                spec.content(this)
            }
        }
    }
}

@Composable
internal fun PanelTitle(title: String, summary: String?) {
    Column {
        Text(title, color = Color.White, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        if (!summary.isNullOrBlank()) Text(summary, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Lista de opciones con la actual marcada ([selected]) o, con [checked], cada una con su interruptor. */
@Composable
internal fun PanelChoices(choices: List<Choice>, selected: Int = -1, checked: ((Int) -> Boolean)? = null, onClick: (Int) -> Unit) {
    val start = remember { selected.coerceIn(0, (choices.size - 1).coerceAtLeast(0)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(40); if (InputMode.keyboard) runCatching { first.requestFocus() } }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 4).coerceAtLeast(0))
    LazyColumn(Modifier.fadeEdges(state), state = state, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 44.dp)) {
        itemsIndexed(choices) { index, choice ->
            FocusRow(onClick = { onClick(index) }, requester = if (index == start) first else remember { FocusRequester() }) { ink, hot ->
                choice.sample?.let { it(); Spacer(Modifier.width(18.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(choice.label, color = ink, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                    choice.note?.let { Text(it, color = ink.copy(alpha = 0.62f), fontSize = 14.sp, lineHeight = 18.sp) }
                }
                Spacer(Modifier.width(12.dp))
                if (checked != null) TvSwitch(checked(index), onLight = hot)
                else if (index == selected) Icon(AppIcons.Check, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** Funde los bordes por los que la lista sigue, para que las filas no se corten de golpe. */
internal fun Modifier.fadeEdges(state: LazyListState): Modifier =
    graphicsLayer {
        compositingStrategy = if (state.canScrollForward || state.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val top = 20.dp.toPx()
        val bottom = 38.dp.toPx()
        if (state.canScrollBackward) {
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = top), size = Size(size.width, top), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - bottom, endY = size.height),
                topLeft = Offset(0f, size.height - bottom), size = Size(size.width, bottom), blendMode = BlendMode.DstIn,
            )
        }
    }
