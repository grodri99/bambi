package com.shieldstream.tv.ui.component

import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.glassRim
import com.shieldstream.tv.ui.theme.AppColors
import androidx.annotation.StringRes
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.R as StringsR
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.painterResource
import com.shieldstream.tv.ui.R
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class TopTab {
    SEARCH,
    HOME,
    EPISODES,
    TV,
    MOVIES,
    MY_LIST,
}

@get:StringRes
private val TopTab.labelResource: Int
    get() = when (this) {
        TopTab.SEARCH -> StringsR.string.common_search
        TopTab.HOME -> StringsR.string.common_home
        TopTab.EPISODES -> StringsR.string.common_episodes
        TopTab.TV -> StringsR.string.common_tv_shows
        TopTab.MOVIES -> StringsR.string.common_movies
        TopTab.MY_LIST -> StringsR.string.common_my_list
    }

@Composable
fun TopBar(
    selected: TopTab,
    onSelect: (TopTab) -> Unit,
    onSettings: () -> Unit,
    selectedRequester: FocusRequester,
    modifier: Modifier = Modifier,
    profileInitial: String? = null,
    profileAvatar: Int = 0,
    profileImage: String? = null,
    onProfile: () -> Unit = {},
    newEpisodeCount: Int = 0,
    /** Indicador de descargas arriba a la derecha (solo si hay alguna en marcha); al pulsarlo abre Descargas. */
    downloads: DownloadIndicatorState? = null,
    onDownloads: () -> Unit = {},
    /** «Tu 2026», los días que toca. */
    year: String? = null,
    onYear: () -> Unit = {},
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(64.dp),
    ) {
        val classic = AppColors.Classic
        if (classic) {
            // El tema Clásico lleva la marca a la izquierda y el perfil a la derecha. No es enfocable.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterStart).padding(start = 32.dp)) {
                Image(painterResource(R.drawable.bambi_logo), contentDescription = "Bambi", modifier = Modifier.size(38.dp))
                Spacer(Modifier.width(12.dp))
                Image(painterResource(R.drawable.bambi_wordmark), contentDescription = null, modifier = Modifier.height(21.dp))
            }
        } else if (profileInitial != null) {
            ProfileButton(
                initial = profileInitial,
                avatar = profileAvatar,
                image = profileImage,
                onClick = onProfile,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 34.dp),
            )
        }
        // Las pestañas van centradas en la pantalla ellas solas; la lupa cuelga a su izquierda sin moverlas.
        Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
            TopBarItem(
                icon = AppIcons.Search,
                label = localizedStringResource(TopTab.SEARCH.labelResource),
                iconOnly = true,
                selected = selected == TopTab.SEARCH,
                onClick = { onSelect(TopTab.SEARCH) },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = -SearchSpace)
                    .then(
                        if (AppColors.FloatingTopBar) {
                            Modifier.background(AppColors.Surface.copy(alpha = 0.78f), AppShapes.Pill).glassRim(AppShapes.Pill)
                        } else {
                            Modifier
                        },
                    )
                    .then(if (selected == TopTab.SEARCH) Modifier.focusRequester(selectedRequester) else Modifier),
            )
            Row(
                modifier = if (AppColors.FloatingTopBar) {
                    Modifier
                        .background(AppColors.Surface.copy(alpha = 0.78f), AppShapes.Pill)
                        .glassRim(AppShapes.Pill)
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                } else {
                    Modifier
                },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TopTab.entries.filter { it != TopTab.SEARCH }.forEach { tab ->
                    TopBarItem(
                        icon = null,
                        label = localizedStringResource(tab.labelResource),
                        selected = tab == selected,
                        badgeCount = if (tab == TopTab.EPISODES) newEpisodeCount else 0,
                        onClick = { onSelect(tab) },
                        modifier = if (tab == selected) Modifier.focusRequester(selectedRequester) else Modifier,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (year != null) YearButton(year, onYear)
            if (downloads != null) {
                // Con algo en marcha, su progreso; si no, solo el acceso, igual que Ajustes.
                if (downloads.busy) {
                    DownloadIndicator(state = downloads, onClick = onDownloads)
                } else {
                    TopBarItem(icon = LineIcons.Download, label = null, selected = false, onClick = onDownloads)
                }
            }
            TopBarItem(
                icon = AppIcons.Settings,
                label = null,
                selected = false,
                onClick = onSettings,
            )
            if (classic) {
                if (profileInitial != null) ProfileButton(profileInitial, profileAvatar, profileImage, onProfile)
                return@Row
            }
            // Marca de Bambi (no enfocable). Solo las letras: el icono al lado del avatar parecía otro perfil.
            Image(
                painter = painterResource(R.drawable.bambi_wordmark),
                contentDescription = "Bambi",
                modifier = Modifier.padding(start = 6.dp).height(17.dp),
            )
        }
    }
}

@Composable
private fun ProfileButton(initial: String, avatar: Int, image: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val scale = if (LocalLightweightUi.current) {
        if (focused) 1.08f else 1f
    } else {
        animateFloatAsState(if (focused) 1.08f else 1f, label = "profileScale").value
    }
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .border(
                    width = 2.dp,
                    color = if (focused) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(8.dp),
                )
                .padding(3.dp),
        ) {
            ProfileAvatar(initial = initial, avatar = avatar, size = 26.dp, shape = RoundedCornerShape(5.dp), image = image)
        }
        Spacer(Modifier.width(6.dp))
        // Flechita de "cambiar de perfil".
        Canvas(Modifier.size(width = 9.dp, height = 5.dp)) {
            drawPath(
                Path().apply {
                    lineTo(size.width, 0f)
                    lineTo(size.width / 2f, size.height)
                    close()
                },
                Color.White.copy(alpha = if (focused) 1f else 0.8f),
            )
        }
    }
}

/** Resumen del año: es de temporada, así que va con el color del perfil para que se vea. */
@Composable
private fun YearButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(if (focused) Color.White else AppColors.Accent, AppShapes.Pill)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        val ink = if (focused) Color.Black else AppColors.OnAccent
        Icon(AppIcons.Star, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = ink, fontSize = 13.sp, letterSpacing = 0.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TopBarItem(
    icon: ImageVector?,
    label: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0,
    /** Solo el icono; [label] queda como descripción. */
    iconOnly: Boolean = label == null,
) {
    var focused by remember { mutableStateOf(false) }
    val scale = if (LocalLightweightUi.current) {
        if (focused) 1.06f else 1f
    } else {
        animateFloatAsState(if (focused) 1.06f else 1f, label = "topBarScale").value
    }
    // Como en Bambi: pastilla blanca al enfocar y gris translúcida en la pestaña activa.
    val background = when {
        focused -> Color.White
        selected -> if (AppColors.FloatingTopBar) AppColors.Accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    val selectedRing = selected && !focused && AppColors.FloatingTopBar
    val foreground = when {
        focused -> Color.Black
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.88f)
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            // Fondo dibujado ya redondeado (sin clip): en la Shield el clip de una capa escalada se perdía.
            .background(background, RoundedCornerShape(50))
            .then(if (selectedRing) Modifier.border(1.dp, AppColors.Accent, AppShapes.Pill) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = if (iconOnly) 7.dp else TabPadding, vertical = if (iconOnly) 7.dp else 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = label, tint = foreground, modifier = Modifier.size(18.dp))
        } else if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    color = foreground,
                    // El mismo grosor siempre: si cambiara, el menú se movería al pasar por él.
                    fontSize = 14.sp,
                    letterSpacing = 0.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                // Hay novedades: un punto rojo, sin número (como en Netflix) y sin ocupar sitio, para no descentrar.
                if (badgeCount > 0) {
                    Box(
                        Modifier
                            .align(Alignment.Top)
                            .width(0.dp)
                            .wrapContentWidth(Alignment.Start, unbounded = true)
                            .padding(start = 3.dp, top = 2.dp)
                            .size(7.dp)
                            .background(AppColors.Alert, CircleShape),
                    )
                }
            }
        }
    }
}

private val TabPadding = 13.dp

/** Lo que hay de la lupa a la primera pestaña. */
private val SearchSpace = 36.dp
