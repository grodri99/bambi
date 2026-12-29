package com.shieldstream.tv.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.TitleFacts
import kotlinx.coroutines.delay

/** El catálogo, para las piezas que necesitan algo más de un título (su logo, su duración…). */
val LocalRepository = staticCompositionLocalOf<DesktopRepository?> { null }

/** El título que se está mirando (con el puntero o con el foco): el Inicio enseña sus datos y su fondo. */
class ActiveTitle {
    var item by mutableStateOf<CatalogItem?>(null)
}

val LocalActiveTitle = staticCompositionLocalOf<ActiveTitle?> { null }

/** Ancho de una carátula y hueco de las cuadrículas, según el tema. */
val TitleCardWidth: Dp get() = if (BambiColors.Classic) 158.dp else 268.dp
val TitleCardGap: Dp get() = if (BambiColors.Classic) 16.dp else 10.dp

/** Logo, edad, duración… de un título; null mientras se pide. Sin nada que decir, unos datos vacíos. */
@Composable
fun rememberFacts(item: CatalogItem?): TitleFacts? {
    val repository = LocalRepository.current
    val facts by produceState<TitleFacts?>(item?.let(TitleFactsStore::peek), item?.key, repository) {
        value = item?.let(TitleFactsStore::peek)
        if (item == null || repository == null || value != null) return@produceState
        value = runCatching { repository.facts(item) }.getOrNull() ?: TitleFacts()
    }
    return facts
}

/** Una carátula en las filas y cuadrículas: horizontal con su logo o, en el tema Clásico, el póster de siempre. */
@Composable
fun TitleCard(
    item: CatalogItem,
    onClick: () -> Unit,
    width: Dp? = null,
    progress: Float? = null,
    /** «3 nuevos», «N.º 2 en series»… arriba a la izquierda. */
    badge: String? = null,
    badgeDot: Boolean = false,
) {
    if (BambiColors.Classic) {
        Box {
            PosterCard(item, onClick, width ?: TitleCardWidth, progress)
            badge?.let { CardBadge(it, badgeDot, Modifier.align(Alignment.TopStart).padding(8.dp)) }
        }
        return
    }
    LandscapeCard(item, onClick, width ?: TitleCardWidth, progress, badge, badgeDot)
}

@Composable
fun LandscapeCard(
    item: CatalogItem,
    onClick: () -> Unit,
    width: Dp = TitleCardWidth,
    progress: Float? = null,
    badge: String? = null,
    badgeDot: Boolean = false,
    overlay: @Composable BoxScope.(active: Boolean) -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val restore = LocalFocusRestore.current
    val requester = remember { FocusRequester() }
    if (restore != null && restore.key == item.key) {
        LaunchedEffect(Unit) {
            runCatching { requester.requestFocus() }
            restore.key = null
        }
    }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val active = hovered || (focused && InputMode.keyboard)
    val watched = LocalActiveTitle.current
    LaunchedEffect(active) {
        if (!active || watched == null) return@LaunchedEffect
        // Al cruzar una fila con el ratón no se pide el fondo de cada una.
        delay(140)
        watched.item = item
    }
    val scale by animateFloatAsState(if (active) 1.04f else 1f, tween(180))
    val facts = rememberFacts(item)
    val image = BackdropUrls.card(item.backdropUrl, lightweight = false)
    Box(
        Modifier.width(width).aspectRatio(16f / 9f)
            .scale(scale)
            .shadow(if (active) 18.dp else 0.dp, BambiShapes.Poster, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(BambiShapes.Poster)
            .background(BambiColors.Placeholder)
            .border(if (active) 2.dp else 1.dp, if (active) Color.White else BambiColors.Stroke, BambiShapes.Poster)
            .hoverable(interaction)
            .focusRequester(requester)
            .clickable(interactionSource = interaction, indication = null) {
                restore?.key = item.key
                onClick()
            },
    ) {
        RemoteImage(image ?: item.posterUrl, Modifier.fillMaxSize(), alignment = if (image == null) Alignment.TopCenter else Alignment.Center)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))))
        CardLogo(item, facts, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = if (progress != null) 18.dp else 11.dp), width)
        badge?.let { CardBadge(it, badgeDot, Modifier.align(Alignment.TopStart).padding(8.dp)) }
        if (progress != null) ProgressBar(progress, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp))
        overlay(active)
    }
}

/** El logo del título o, si no tiene (o aún no se sabe y tarda), su nombre. */
@Composable
fun CardLogo(item: CatalogItem, facts: TitleFacts?, modifier: Modifier = Modifier, width: Dp = TitleCardWidth) {
    val logo = facts?.logoUrl
    when {
        logo != null -> LogoImage(logo, modifier.height(width * 0.18f).width(width * 0.62f), alignment = Alignment.BottomStart, placeholder = {})
        facts != null -> Text(
            item.title,
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun CardBadge(text: String, dot: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.72f), BambiShapes.Pill).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) Box(Modifier.padding(end = 6.dp).size(6.dp).background(BambiColors.Accent, CircleShape))
        Text(text, color = Color.White, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
