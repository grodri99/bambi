package com.shieldstream.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CreditScene
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.PlaybackInfo
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.FocusRow
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.SidePanel
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi

/**
 * Lo que sale encima de la barra al pausar: qué se está viendo y quién sale. El foco lo sigue llevando el reproductor,
 * que mueve [castIndex] con ◀ ▶; null = no se ha subido al reparto.
 */
@Composable
internal fun ColumnScope.PauseInfo(
    title: String,
    chapter: String?,
    info: PlaybackInfo,
    castIndex: Int?,
    /** Acaba de llegar de otra tele y espera a que se pulse OK. */
    from: String? = null,
) {
    Text(
        text = if (from != null) localizedStringResource(StringsR.string.handoff_arrived, from) else localizedStringResource(StringsR.string.pause_watching),
        color = if (from != null) Color.White else Color.White.copy(alpha = 0.66f),
        fontWeight = if (from != null) FontWeight.Bold else FontWeight.Normal,
        fontSize = 14.sp,
        letterSpacing = 0.sp,
    )
    Spacer(Modifier.height(8.dp))
    val logo = info.logoUrl
    if (logo != null) {
        TitleLogo(
            url = logo,
            contentDescription = title,
            alignment = Alignment.BottomStart,
            modifier = Modifier.widthIn(max = 300.dp).heightIn(max = 76.dp),
        )
    } else {
        Text(
            text = title.uppercase(Lang.locale),
            fontFamily = DisplayFont,
            fontSize = 42.sp,
            lineHeight = 42.sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 520.dp),
        )
    }
    if (chapter != null) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = chapter,
            color = Color.White,
            fontSize = 15.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 620.dp),
        )
    }
    if (info.overview.isNotBlank()) {
        Spacer(Modifier.height(if (chapter != null) 4.dp else 10.dp))
        Text(
            text = info.overview,
            color = Color.White.copy(alpha = 0.86f),
            fontSize = 13.5.sp,
            letterSpacing = 0.sp,
            lineHeight = 18.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 560.dp),
        )
    }
    if (info.cast.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        CastStrip(info.cast, castIndex)
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun CastStrip(cast: List<Person>, selected: Int?) {
    val list = rememberLazyListState()
    LaunchedEffect(selected) {
        // Hasta que no se pasa de los que caben no se mueve nada.
        list.animateScrollToItem(((selected ?: 0) - CAST_BEFORE_SCROLL).coerceAtLeast(0))
    }
    LazyRow(
        state = list,
        userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(end = 48.dp),
        // Las caras quedan alineadas con el texto aunque su casilla sea más ancha.
        modifier = Modifier.offset(x = -(CastWidth - CastPhoto) / 2),
    ) {
        itemsIndexed(cast, key = { _, person -> person.id }) { index, person -> CastFace(person, focused = index == selected, dimmed = selected != null) }
    }
}

@Composable
private fun CastFace(person: Person, focused: Boolean, dimmed: Boolean) {
    val lightweight = LocalLightweightUi.current
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, if (lightweight) snap() else tween(140), label = "castFace")
    val alpha = if (focused || !dimmed) 1f else 0.6f
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(CastWidth).padding(top = 5.dp)) {
        PersonPhoto(
            person,
            CastPhoto,
            Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .then(if (focused) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = person.name,
            color = Color.White.copy(alpha = alpha),
            fontSize = 11.5.sp,
            letterSpacing = 0.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = person.role.orEmpty(),
            color = Color.White.copy(alpha = alpha * 0.66f),
            fontSize = 11.sp,
            letterSpacing = 0.sp,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PersonPhoto(person: Person, size: Dp, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).clip(CircleShape).background(AppColors.Placeholder),
    ) {
        if (person.photoUrl != null) {
            AsyncImage(
                model = person.photoUrl,
                contentDescription = person.name,
                contentScale = ContentScale.Crop,
                // Las fotos son verticales con la cara arriba: centradas salía el cuello.
                alignment = FaceAlignment,
                modifier = Modifier.size(size),
            )
        } else {
            Text(
                text = person.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = (size.value * 0.32f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Quién es y en qué más sale, sin dejar el vídeo. OK en un título lo guarda en Mi lista. */
@Composable
internal fun PersonPanel(state: PersonPanelState, listed: Set<String>, onToggleList: (CatalogItem) -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    SidePanel(title = state.person.name, summary = state.person.role, width = 460.dp, onClose = onClose) {
        val details = state.details
        LaunchedEffect(details) { first.requestFocusWithRetry() }
        if (details == null) {
            // Con algo a lo que dar el foco: sin él, Atrás no cerraría el panel.
            Box(Modifier.fillMaxWidth().padding(top = 60.dp).focusRequester(first), contentAlignment = Alignment.Center) {
                if (state.failed) {
                    Text(localizedStringResource(StringsR.string.person_error), color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                } else {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                }
            }
            return@SidePanel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonPhoto(details.person, 86.dp)
            Spacer(Modifier.width(18.dp))
            Column {
                listOfNotNull(details.birthday?.take(4), details.placeOfBirth).joinToString("  ·  ").takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                }
                if (details.biography.isNotBlank()) {
                    Text(
                        text = details.biography,
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = localizedStringResource(StringsR.string.pause_also_in),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(localizedStringResource(StringsR.string.pause_ok_my_list), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        ProvideMinimalScroll(margin = 24.dp) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
                modifier = Modifier.weight(1f).throttleVerticalRepeat(),
            ) {
                items(details.knownFor, key = { it.key }) { item ->
                    FocusRow(
                        onClick = { onToggleList(item) },
                        contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
                        modifier = if (item.key == details.knownFor.first().key) Modifier.focusRequester(first) else Modifier,
                    ) { ink, _ ->
                        AsyncImage(
                            model = item.posterUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(36.dp, 54.dp).clip(AppShapes.Badge).background(AppColors.Placeholder),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title,
                                color = ink,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val kind = localizedStringResource(if (item.type == MediaType.TV) StringsR.string.home_series else StringsR.string.home_movie)
                            Text(
                                listOfNotNull(kind, item.year?.toString()).joinToString("  ·  "),
                                color = ink.copy(alpha = 0.62f),
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                            )
                        }
                        Icon(
                            if (item.key in listed) AppIcons.Check else AppIcons.Add,
                            contentDescription = null,
                            tint = ink,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/** «No te vayas»: sale al empezar los créditos de una película con escena extra. */
@Composable
internal fun CreditSceneCard(scene: CreditScene?, visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = visible && scene != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.72f), AppShapes.Row)
                .border(1.dp, Color.White.copy(alpha = 0.3f), AppShapes.Row)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            Icon(AppIcons.Movie, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    localizedStringResource(StringsR.string.credit_scene_title),
                    color = Color.White,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    localizedStringResource(if (scene == CreditScene.DURING) StringsR.string.credit_scene_during else StringsR.string.credit_scene_after),
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

private val CastPhoto = 62.dp
private val CastWidth = 92.dp
private const val CAST_BEFORE_SCROLL = 6
private val FaceAlignment = androidx.compose.ui.BiasAlignment(0f, -0.75f)
