package com.shieldstream.tv.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.glassRim

val LandscapeWidth: Dp = 144.dp
val LandscapeHeight: Dp = 96.dp

/** Hueco a la izquierda de la carátula para el número del Top 10. */
val Top10NumberWidth: Dp = 58.dp

/** Lo que ocupa la barra de "Seguir viendo", debajo de la carátula. */
val ProgressBarSpace: Dp = 10.dp

/** Lo que va escrito sobre la imagen: el logo del título o, si no tiene, su nombre. */
sealed interface CardArt {
    /** Todavía no se sabe si hay logo: la imagen sale sola, sin un texto que luego cambie. */
    data object Pending : CardArt
    data class Logo(val url: String) : CardArt
    data object Title : CardArt
}

/**
 * Carátula horizontal de las filas de Inicio: la imagen del título con su logo encima. No crece ni lleva borde al
 * enfocarla: el marco blanco es de la fila, está quieto y las carátulas pasan por debajo.
 */
@Composable
fun LandscapeCard(
    item: CatalogItem,
    art: CardArt,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    /** Etiqueta pequeña abajo ("Nueva temporada"). */
    pill: String? = null,
    pillDot: Boolean = false,
) {
    Box(
        modifier
            .size(LandscapeWidth, LandscapeHeight)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .tvClickable(onLongClick = onLongClick, onClick = onClick)
            .clip(AppShapes.Image)
            .background(AppColors.Placeholder)
            .glassRim(AppShapes.Image),
    ) {
        val lightweight = LocalLightweightUi.current
        val image = remember(item.backdropUrl, item.posterUrl, lightweight) {
            BackdropUrls.card(item.backdropUrl, lightweight) ?: item.posterUrl
        }
        if (image != null) {
            AsyncImage(
                model = image,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (art != CardArt.Pending || pill != null) Box(Modifier.fillMaxSize().background(CardScrim))
        val bottom = if (pill != null) 25.dp else 9.dp
        when (art) {
            CardArt.Pending -> Unit
            is CardArt.Logo -> TitleLogo(
                url = art.url,
                contentDescription = null,
                alignment = Alignment.BottomCenter,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottom)
                    .size(LogoWidth, LogoHeight),
            )
            CardArt.Title -> Text(
                text = item.title.uppercase(Lang.locale),
                color = Color.White,
                fontFamily = DisplayFont,
                fontSize = 18.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 8.dp, end = 8.dp, bottom = bottom),
            )
        }
        if (pill != null) {
            StatusPill(text = pill, dot = pillDot, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp))
        }
    }
}

/** Barra de "Seguir viendo", debajo de la carátula y más corta que ella. */
@Composable
fun CardProgress(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(LandscapeWidth * 0.8f)
            .height(3.dp)
            .background(Color.White.copy(alpha = 0.35f), AppShapes.Pill),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(AppColors.Accent, AppShapes.Pill),
        )
    }
}

/** Carátula del Top 10: el número con contorno a la izquierda y la carátula montada un poco sobre él. */
@Composable
fun Top10LandscapeCard(
    rank: Int,
    item: CatalogItem,
    art: CardArt,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    pill: String? = null,
) {
    val measurer = rememberTextMeasurer()
    // Dos cifras no caben al mismo tamaño en el hueco.
    val number = remember(rank, measurer) {
        measurer.measure(
            text = rank.toString(),
            style = TextStyle(
                fontSize = if (rank >= 10) 84.sp else 112.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = if (rank >= 10) (-12).sp else 0.sp,
            ),
            softWrap = false,
        )
    }
    val fill = AppColors.Canvas
    Box(
        Modifier
            .size(Top10NumberWidth + LandscapeWidth, LandscapeHeight)
            .drawBehind {
                val overlap = 8.dp.toPx()
                val topLeft = Offset(
                    x = Top10NumberWidth.toPx() + overlap - number.size.width,
                    y = size.height - 8.dp.toPx() - number.firstBaseline,
                )
                drawText(number, color = fill, topLeft = topLeft)
                drawText(number, color = NumberOutline, topLeft = topLeft, drawStyle = Stroke(width = 1.8.dp.toPx()))
            },
    ) {
        LandscapeCard(
            item = item,
            art = art,
            onClick = onClick,
            onFocused = onFocused,
            pill = pill,
            modifier = modifier.align(Alignment.BottomEnd),
        )
    }
}

/** Carátula de "Seguir viendo" con su barra. Mantener OK → [onLongClick] (opciones). */
@Composable
fun ContinueLandscapeCard(
    item: CatalogItem,
    art: CardArt,
    fraction: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    pill: String? = null,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        LandscapeCard(
            item = item,
            art = art,
            onClick = onClick,
            onLongClick = onLongClick,
            onFocused = onFocused,
            pill = pill,
            pillDot = pill != null,
            modifier = modifier,
        )
        Spacer(Modifier.height(ProgressBarSpace - 3.dp))
        CardProgress(fraction)
    }
}

private val LogoWidth = LandscapeWidth * 0.76f
private val LogoHeight = LandscapeHeight * 0.4f
private val NumberOutline = Color(0xFF8C8C90)
private val CardScrim = Brush.verticalGradient(
    0.35f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.72f),
)
