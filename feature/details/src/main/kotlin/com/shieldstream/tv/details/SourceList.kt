package com.shieldstream.tv.details

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import kotlin.math.abs
import com.shieldstream.tv.strings.R as StringsR

/**
 * Las fuentes, como el marco de Inicio: la enfocada está siempre arriba, abierta con todos sus datos, y las demás pasan
 * por debajo en una línea cada una. Solo hay un sitio con foco (la tarjeta de arriba), así que lo que vaya llegando de los
 * buscadores no lo mueve.
 *
 * @param keys la identidad de cada fuente de [sources]; la elegida se sigue por ella.
 * @param pinned con el mando ya tocado, se queda en su fuente; hasta entonces, en la primera.
 * @param recommended aviso de la que pondría «Reproducir» ([pickId]).
 */
@Composable
internal fun SourceList(
    sources: List<StreamSource>,
    keys: List<String>,
    pinned: Boolean,
    pickId: String?,
    recommended: String,
    spanishFirst: Boolean,
    isBlocked: (StreamSource) -> Boolean,
    cardFocus: FocusRequester,
    onPick: (StreamSource) -> Unit,
    onMenu: (StreamSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by remember { mutableStateOf<String?>(null) }
    var place by remember { mutableIntStateOf(0) }
    // Si la elegida se descarta, la que ocupa su sitio.
    val index = if (selected == null) 0 else keys.indexOf(selected).takeIf { it >= 0 } ?: place.coerceIn(sources.indices)
    val currentIndex = rememberUpdatedState(index)
    SideEffect {
        place = index
        if (pinned) selected = keys[index]
    }

    // Sin guardar: al volver de una fuente que ha fallado se empieza por la primera, y la lista con ella.
    val listState = remember { LazyListState() }
    val row = with(LocalDensity.current) { RowHeight.roundToPx() }
    val shift = with(LocalDensity.current) { (CardHeight + CardGap).roundToPx() } - row
    // Al cambiar la lista se recoloca sin animar; al moverse, se desliza sin perder la inercia si se mantiene la tecla.
    val placed = remember { arrayOfNulls<Any>(2) }
    SideEffect {
        if (placed[0] !== sources) {
            if (placed[0] != null) listState.requestScrollToItem(index)
            placed[0] = sources
        }
    }
    val position = remember { Animatable(0f) }
    LaunchedEffect(index, sources) {
        val target = (index * row).toFloat()
        if (placed[1] !== sources) {
            placed[1] = sources
            position.snapTo(target)
            return@LaunchedEffect
        }
        val actual = (listState.firstVisibleItemIndex * row + listState.firstVisibleItemScrollOffset).toFloat()
        if (abs(actual - position.value) > 2f) position.snapTo(actual)
        var last = position.value
        position.animateTo(target, spring(Spring.DampingRatioNoBouncy, stiffness = 520f, visibilityThreshold = 0.5f)) {
            listState.dispatchRawDelta(value - last)
            last = value
        }
    }

    Box(modifier) {
        LazyColumn(
            state = listState,
            // Con sitio para que también la última llegue arriba.
            contentPadding = PaddingValues(bottom = 540.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(sources, key = { i, _ -> keys[i] }) { i, source ->
                SourceRow(
                    source = source,
                    blocked = isBlocked(source),
                    spanishFirst = spanishFirst,
                    modifier = Modifier
                        // La elegida se ve en la tarjeta: las siguientes le hacen sitio.
                        .graphicsLayer {
                            alpha = if (i > currentIndex.value) 1f else 0f
                            translationY = if (i > currentIndex.value) shift.toFloat() else 0f
                        }
                        // En el móvil se tocan; con el mando solo se enfoca la tarjeta.
                        .pointerInput(source) { detectTapGestures(onLongPress = { onMenu(source) }, onTap = { onPick(source) }) },
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(Brush.verticalGradient(listOf(AppColors.Canvas.copy(alpha = 0f), AppColors.Canvas))),
        )
        val source = sources[index]
        SourceCard(
            source = source,
            blocked = isBlocked(source),
            recommended = recommended.takeIf { source.id == pickId },
            spanishFirst = spanishFirst,
            onClick = { onPick(source) },
            onLongClick = { onMenu(source) },
            modifier = Modifier
                .throttleVerticalRepeat()
                .onKeyEvent { event ->
                    val step = when (event.key) {
                        Key.DirectionDown -> 1
                        Key.DirectionUp -> -1
                        else -> return@onKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) selected = keys[(currentIndex.value + step).coerceIn(sources.indices)]
                    true
                }
                .focusRequester(cardFocus),
        )
    }
}

/** La fuente elegida, abierta: calidad en grande, idiomas, imagen y sonido, nombre del archivo y de dónde viene. */
@Composable
private fun SourceCard(
    source: StreamSource,
    blocked: Boolean,
    recommended: String?,
    spanishFirst: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val ink = Color.White.copy(alpha = if (blocked) 0.5f else 1f)
    val muted = Color.White.copy(alpha = if (blocked) 0.42f else 0.78f)
    val accent = AppColors.Accent
    val background = Color.White.copy(alpha = if (focused) 0.13f else 0.06f).compositeOver(AppColors.Canvas)
    // Los datos van a la derecha de la calidad, que queda siempre a la altura de los idiomas.
    val indent = Modifier.padding(start = QualityWidth)
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        modifier = modifier
            .fillMaxWidth()
            .height(CardHeight)
            .clip(CardShape)
            .background(background)
            .drawBehind { if (focused) drawRect(accent, size = Size(5.dp.toPx(), size.height)) }
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = RowPadding),
    ) {
        val notice = if (blocked) localizedStringResource(StringsR.string.details_blocked_by_real_debrid) else recommended
        if (notice != null) {
            Text(notice, color = AccentText, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = indent)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(24.dp)) {
            Text(
                source.shortQuality,
                color = ink,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                modifier = Modifier.width(QualityWidth).wrapContentHeight(unbounded = true),
            )
            Text(
                source.languages.takeIf { it.isNotEmpty() }?.let { compactLanguages(it, max = 6, spanishFirst = spanishFirst) }
                    ?: localizedStringResource(StringsR.string.details_source_no_language),
                color = ink,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SourceSize(source, color = ink, fontSize = 19)
        }
        val traits = source.mediaTraits()
        if (traits.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = indent) {
                traits.forEach {
                    Text(
                        it,
                        color = ink.copy(alpha = ink.alpha * 0.92f),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Text(source.cleanTitle, color = muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = indent)
        Text(
            listOfNotNull(source.provider.takeIf { it.isNotBlank() }, source.seeders?.takeIf { it > 0 }?.let { "$it seeds" }).joinToString(" · "),
            color = muted,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = indent,
        )
    }
}

/** Las demás, en una línea: lo justo para compararlas de un vistazo. */
@Composable
private fun SourceRow(source: StreamSource, blocked: Boolean, spanishFirst: Boolean, modifier: Modifier = Modifier) {
    val ink = Color.White.copy(alpha = if (blocked) 0.42f else 1f)
    val line = Color.White.copy(alpha = 0.11f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(RowHeight)
            .drawBehind {
                val inset = RowPadding.toPx()
                drawRect(line, topLeft = Offset(inset, size.height - 1f), size = Size(size.width - inset * 2, 1f))
            }
            .padding(horizontal = RowPadding),
    ) {
        Text(source.shortQuality, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(QualityWidth))
        Text(
            sourceTraits(source, blocked, spanishFirst),
            color = ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(16.dp))
        SourceSize(source, color = ink.copy(alpha = ink.alpha * 0.66f), fontSize = 14)
    }
}

/** Lo que ocupa (≈ en los packs) y, si está lista para ponerse al momento, el rayo. */
@Composable
private fun SourceSize(source: StreamSource, color: Color, fontSize: Int) {
    if (source.sizeBytes > 0) {
        Text(
            (if (source.seasonPack) "≈ " else "") + formatSize(source.sizeBytes),
            color = color,
            fontSize = fontSize.sp,
            fontWeight = if (fontSize > 16) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
    Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterEnd) {
        if (source.isCached) {
            Icon(
                AppIcons.Bolt,
                contentDescription = localizedStringResource(StringsR.string.details_in_your_real_debrid),
                tint = Green,
                modifier = Modifier.height(18.dp),
            )
        }
    }
}

private val StreamSource.shortQuality: String
    get() = quality.label.removeSuffix("p").takeIf { it.any(Char::isDigit) } ?: "–"

/** Imagen, sonido y códec, en el orden en que importan al elegir. */
private fun StreamSource.mediaTraits(): List<String> = listOfNotNull(
    hdrType.takeIf { it != HdrType.SDR }?.label,
    // El mejor sonido que anuncia: el orden de la lista va de más a menos.
    audioCodecs.minByOrNull { it.ordinal }?.label,
    videoCodec?.label,
    "CPU".takeIf { softwareDecode },
)

/** "ES/EN · Dolby Vision · Dolby Atmos". */
@Composable
private fun sourceTraits(source: StreamSource, blocked: Boolean, spanishFirst: Boolean): String {
    val blockedText = localizedStringResource(StringsR.string.details_blocked_by_real_debrid)
    val unknown = localizedStringResource(StringsR.string.details_source_no_details)
    val languages = source.languages.takeIf { it.isNotEmpty() }?.let { compactLanguages(it, spanishFirst = spanishFirst) }
    return (listOfNotNull(blockedText.takeIf { blocked }, languages) + source.mediaTraits()).joinToString(" · ").ifEmpty { unknown }
}

private val RowHeight = 54.dp
private val CardHeight = 172.dp
private val CardGap = 4.dp
private val RowPadding = 20.dp
private val QualityWidth = 88.dp
private val CardShape = RoundedCornerShape(8.dp)

/** El rojo de la app no se lee en letra pequeña sobre gris. */
private val AccentText = Color(0xFFFF6A72)
