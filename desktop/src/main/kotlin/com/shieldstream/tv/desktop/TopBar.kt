package com.shieldstream.tv.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Las pantallas del menú de arriba. En las demás (fichas, Ajustes…) no hay menú, como en la tele, y se vuelve con [BackLink]. */
internal val Screen.isRoot: Boolean
    get() = this == Screen.Home || this == Screen.Shows || this == Screen.Movies || this == Screen.MyList || this == Screen.Search || this == Screen.Releases

/** Una pantalla que ya lleva su propio «Volver» (Fuentes) quita el de todas. */
internal object BackChrome {
    var hidden by mutableStateOf(false)
}

private val Alert = Color(0xFFE50914)

/** El borde de luz del tema Cristal. */
private fun Modifier.glass(): Modifier =
    background(BambiColors.Surface.copy(alpha = 0.78f), BambiShapes.Pill)
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.08f))), BambiShapes.Pill)

/**
 * El menú de arriba, calcado del de la tele: Inicio, Episodios (con un punto rojo si hay capítulos nuevos), Series,
 * Películas y Mi lista, centrados, con la lupa colgando a su izquierda.
 */
@Composable
internal fun TopBar(navigator: Navigator, profile: DesktopProfile, newEpisodes: Int, onProfile: () -> Unit, menu: @Composable () -> Unit) {
    val current = navigator.current
    val classic = BambiColors.Classic
    val floating = BambiColors.FloatingBar
    // El tema Clásico tiene la portada a sangre: la barra se hace sólida al bajar para que no se vean las filas detrás.
    val list = if (!classic) null else when (navigator.current) {
        Screen.Home -> navigator.listStates["home-ALL-${profile.id}"]
        Screen.Shows -> navigator.listStates["home-SHOWS-${profile.id}"]
        Screen.Movies -> navigator.listStates["home-MOVIES-${profile.id}"]
        else -> null
    }
    val solid by animateFloatAsState(if (list != null && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120)) 1f else 0f, tween(260))
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(80.dp)
            .then(if (classic) Modifier.background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent))) else Modifier)
            .background(BambiColors.Background.copy(alpha = 0.97f * solid)),
    ) {
        // En una ventana estrecha se quitan el resumen del año y las letras, que chocarían con las pestañas.
        val wide = maxWidth >= 1240.dp
        val person = @Composable { Box { ProfileButton(profile, onProfile); menu() } }
        val home = Modifier.clickable(remember { MutableInteractionSource() }, indication = null) { navigator.section(Screen.Home) }
        if (classic) Row(Modifier.align(Alignment.CenterStart).padding(start = 40.dp).then(home), verticalAlignment = Alignment.CenterVertically) {
            BundledImages.get("bambi_logo.png")?.let { Image(it, contentDescription = "Bambi", modifier = Modifier.size(48.dp)) }
            Spacer(Modifier.width(14.dp))
            if (wide) BundledImages.get("bambi_wordmark.png")?.let { Image(it, contentDescription = null, modifier = Modifier.height(26.dp)) }
        } else Box(Modifier.align(Alignment.CenterStart).padding(start = 43.dp)) { person() }

        // Las pestañas van centradas ellas solas; la lupa cuelga a su izquierda sin moverlas.
        Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = (-48).dp).then(if (floating) Modifier.glass() else Modifier)) {
                TopBarItem(AppIcons.Search, null, selected = current == Screen.Search) { navigator.section(Screen.Search) }
            }
            Row(
                if (floating) Modifier.glass().padding(horizontal = 6.dp, vertical = 5.dp) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TopBarItem(null, "Inicio", selected = current == Screen.Home) { navigator.section(Screen.Home) }
                TopBarItem(null, "Episodios", selected = current == Screen.Releases, dot = newEpisodes > 0) { navigator.section(Screen.Releases) }
                TopBarItem(null, "Series", selected = current == Screen.Shows) { navigator.section(Screen.Shows) }
                TopBarItem(null, "Películas", selected = current == Screen.Movies) { navigator.section(Screen.Movies) }
                TopBarItem(null, "Mi lista", selected = current == Screen.MyList) { navigator.section(Screen.MyList) }
            }
        }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            YearInBambi.current()?.takeIf { wide && !profile.kids }?.let { year -> YearButton("Tu $year") { navigator.open(Screen.Year(year)) } }
            TopBarItem(LineIcons.Download, null, selected = false) { navigator.open(Screen.Downloads) }
            TopBarItem(AppIcons.Settings, null, selected = false) { navigator.open(Screen.Settings) }
            if (classic) person()
            else if (wide) BundledImages.get("bambi_wordmark.png")?.let { Image(it, contentDescription = "Bambi", modifier = Modifier.padding(start = 8.dp).height(21.dp).then(home)) }
        }
    }
}

/** Con el puntero o el foco. */
@Composable
private fun isHot(interaction: MutableInteractionSource): Boolean =
    interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)

@Composable
private fun TopBarItem(icon: ImageVector?, label: String?, selected: Boolean, dot: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = isHot(interaction)
    val scale by animateFloatAsState(if (hot) 1.06f else 1f)
    // Pastilla blanca al pasar por encima y translúcida (en Cristal, del color del perfil) en la que se está.
    val background = when {
        hot -> Color.White
        selected -> if (BambiColors.FloatingBar) BambiColors.Accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    val ink = if (hot) Color.Black else if (selected) Color.White else Color.White.copy(alpha = 0.88f)
    Box(
        Modifier.scale(scale).background(background, BambiShapes.Pill)
            .then(if (selected && !hot && BambiColors.FloatingBar) Modifier.border(1.dp, BambiColors.Accent, BambiShapes.Pill) else Modifier)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (icon != null) 9.dp else 16.dp, vertical = if (icon != null) 9.dp else 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(22.dp))
        else Row(verticalAlignment = Alignment.CenterVertically) {
            // El mismo grosor siempre: si cambiara, el menú se movería al pasar por él.
            Text(label.orEmpty(), color = ink, fontSize = 17.sp, letterSpacing = 0.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            // Hay novedades: un punto rojo, sin número y sin ocupar sitio, para no descentrar.
            if (dot) Box(
                Modifier.align(Alignment.Top).width(0.dp).wrapContentWidth(Alignment.Start, unbounded = true)
                    .padding(start = 4.dp, top = 3.dp).size(8.dp).background(Alert, CircleShape),
            )
        }
    }
}

/** Resumen del año: es de temporada, así que va con el color del perfil para que se vea. */
@Composable
private fun YearButton(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = isHot(interaction)
    val ink = if (hot) Color.Black else BambiColors.OnAccent
    Row(
        Modifier.background(if (hot) Color.White else BambiColors.Accent, BambiShapes.Pill)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Star, contentDescription = null, tint = ink, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = ink, fontSize = 16.sp, letterSpacing = 0.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ProfileButton(profile: DesktopProfile, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = isHot(interaction)
    val scale by animateFloatAsState(if (hot) 1.08f else 1f)
    Row(
        Modifier.scale(scale).hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.border(2.dp, if (hot) Color.White else Color.Transparent, RoundedCornerShape(9.dp)).padding(3.dp)) { ProfileAvatar(profile, 33.dp) }
        Spacer(Modifier.width(8.dp))
        // La flechita de cambiar de perfil.
        Canvas(Modifier.size(width = 11.dp, height = 6.dp)) {
            drawPath(Path().apply { lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }, Color.White.copy(alpha = if (hot) 1f else 0.8f))
        }
    }
}

/** En la tele se vuelve con Atrás; con el ratón hace falta un sitio donde pulsar. */
@Composable
internal fun BackLink(onBack: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val hot = isHot(interaction)
    Text(
        "←  Volver", color = if (hot) Color.Black else Color.White.copy(alpha = 0.78f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(if (hot) Color.White else Color.Black.copy(alpha = 0.28f), BambiShapes.Pill).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onBack).padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

/** Pastilla para filtrar u ordenar (Mi lista): blanca al pasar por encima, translúcida la elegida. */
@Composable
internal fun ChipButton(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = isHot(interaction)
    Text(
        label, color = if (hot) Color.Black else Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.background(if (hot) Color.White else Color.White.copy(alpha = if (selected) 0.22f else 0.08f), BambiShapes.Pill)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick).padding(horizontal = 19.dp, vertical = 8.dp),
    )
}
