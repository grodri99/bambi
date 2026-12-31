package com.shieldstream.tv.ui.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.LocalLightweightUi

// Pantallas con menú a la izquierda y contenido a la derecha (Ajustes, Fuentes), como Temporadas y capítulos en Netflix.
// Con el foco, todo se invierte a blanco; sin él, solo texto sobre el fondo.

/** Entrada del menú de la izquierda. Al pasar por encima ya se ve lo suyo a la derecha ([onFocus]). */
@Composable
fun SideMenuItem(
    text: String,
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A la derecha: cuántas hay o qué está pasando. */
    note: String? = null,
    dimmed: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val ink = when {
        focused -> Color.Black
        dimmed -> Color.White.copy(alpha = 0.38f)
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.68f)
    }
    val background = when {
        focused -> Color.White
        !selected -> Color.Transparent
        AppColors.FloatingTopBar -> AppColors.Accent.copy(alpha = 0.26f)
        else -> Color.White.copy(alpha = 0.15f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(background, AppShapes.Button)
            .onFocusChanged {
                val gained = it.isFocused && !focused
                focused = it.isFocused
                if (gained) onFocus()
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text,
            color = ink,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (note != null) {
            Spacer(Modifier.width(8.dp))
            Text(note, color = ink.copy(alpha = ink.alpha * 0.72f), fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** Fila de la derecha: texto sobre el fondo que con el foco pasa a blanco con todo en negro ([ink]). */
@Composable
fun FocusRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
    content: @Composable RowScope.(ink: Color, focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.05f), AppShapes.Small)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    onFocusChange(it.isFocused)
                }
            }
            .tvClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(contentPadding),
    ) {
        content(if (focused) Color.Black else Color.White, focused)
    }
}

/** Interruptor. [onLight]: la fila está enfocada (fondo blanco). */
@Composable
fun TvSwitch(checked: Boolean, onLight: Boolean, modifier: Modifier = Modifier) {
    val lightweight = LocalLightweightUi.current
    val knob by animateDpAsState(if (checked) 18.dp else 0.dp, if (lightweight) snap() else tween(140), label = "switchKnob")
    val track = when {
        checked -> AppColors.Accent
        onLight -> Color.Black.copy(alpha = 0.26f)
        else -> Color.White.copy(alpha = 0.24f)
    }
    Box(
        modifier
            .size(width = 40.dp, height = 22.dp)
            .background(track, AppShapes.Pill)
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = knob).size(16.dp).background(Color.White, CircleShape))
    }
}

/** Panel que entra por la derecha para elegir algo sin salir de la pantalla. */
@Composable
fun SidePanel(
    title: String,
    onClose: () -> Unit,
    summary: String? = null,
    width: Dp = 420.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // El oscurecido lo pone el degradado de aquí, no el sistema.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val enter by animateFloatAsState(
            if (shown) 1f else 0f,
            if (LocalLightweightUi.current) snap() else tween(170),
            label = "sidePanel",
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = enter }
                .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.86f)))),
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer { translationX = (1f - enter) * 48.dp.toPx() }
                    .fillMaxHeight()
                    .width(width)
                    .background(AppColors.Dialog)
                    .border(1.dp, AppColors.Outline)
                    .padding(start = 28.dp, end = 28.dp, top = 40.dp),
            ) {
                Text(title, color = Color.White, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                if (!summary.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(summary, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(18.dp))
                content()
            }
        }
    }
}

/** Una opción de [ChoicePanel] o [MultiChoicePanel]. */
class Choice(
    val label: String,
    val note: String? = null,
    /** Dibujo a la izquierda (la muestra de un tema). */
    val sample: (@Composable () -> Unit)? = null,
)

/** Lista de opciones con la actual marcada: OK elige y cierra (salvo [keepOpen]). */
@Composable
fun ChoicePanel(
    title: String,
    choices: List<Choice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    summary: String? = null,
    keepOpen: Boolean = false,
) {
    val initial = selected.coerceIn(0, (choices.size - 1).coerceAtLeast(0))
    PanelList(title, summary, choices, initial, onClose, onClick = {
        onSelect(it)
        if (!keepOpen) onClose()
    }) { index, ink, _ ->
        if (index == selected) Icon(AppIcons.Check, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
    }
}

/** Como [ChoicePanel], pero cada opción se enciende o se apaga por su cuenta. */
@Composable
fun MultiChoicePanel(
    title: String,
    choices: List<Choice>,
    checked: (Int) -> Boolean,
    onToggle: (Int) -> Unit,
    onClose: () -> Unit,
    summary: String? = null,
) {
    PanelList(title, summary, choices, 0, onClose, onClick = onToggle) { index, _, focused ->
        TvSwitch(checked = checked(index), onLight = focused)
    }
}

@Composable
private fun PanelList(
    title: String,
    summary: String?,
    choices: List<Choice>,
    initial: Int,
    onClose: () -> Unit,
    onClick: (Int) -> Unit,
    trailing: @Composable (index: Int, ink: Color, focused: Boolean) -> Unit,
) {
    SidePanel(title = title, summary = summary, onClose = onClose) {
        val first = remember { FocusRequester() }
        val start = remember { initial }
        LaunchedEffect(Unit) { first.requestFocusWithRetry() }
        ProvideMinimalScroll(margin = 24.dp) {
            LazyColumn(
                state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0)),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
                modifier = Modifier.throttleVerticalRepeat(),
            ) {
                itemsIndexed(choices) { index, choice ->
                    FocusRow(
                        onClick = { onClick(index) },
                        modifier = if (index == start) Modifier.focusRequester(first) else Modifier,
                    ) { ink, focused ->
                        choice.sample?.let {
                            it()
                            Spacer(Modifier.width(16.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(choice.label, color = ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                            if (choice.note != null) {
                                Text(choice.note, color = ink.copy(alpha = 0.62f), fontSize = 13.sp, lineHeight = 17.sp)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        trailing(index, ink, focused)
                    }
                }
            }
        }
    }
}

/** Funde los bordes por los que la lista sigue, para que las filas no se corten de golpe; en los extremos se ven enteras. */
fun Modifier.fadeEdges(state: LazyListState): Modifier =
    graphicsLayer {
        compositingStrategy = if (state.canScrollForward || state.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val top = 18.dp.toPx()
        val bottom = 32.dp.toPx()
        if (state.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = top),
                size = Size(size.width, top),
                blendMode = BlendMode.DstIn,
            )
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - bottom, endY = size.height),
                topLeft = Offset(0f, size.height - bottom),
                size = Size(size.width, bottom),
                blendMode = BlendMode.DstIn,
            )
        }
    }
