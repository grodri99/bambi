package com.shieldstream.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Alto, en dp, para el que está dibujada la interfaz (una tele a 1080p: 1920x1080 px a 2x). */
private const val TV_DESIGN_HEIGHT_DP = 540f

/** Por debajo de esto los textos y botones serían demasiado pequeños para tocarlos. */
private const val MIN_SCALE = 0.62f

/**
 * La interfaz está medida en dp pensando en una tele (unos 960x540 dp). Un móvil en horizontal solo tiene
 * unos 360-410 dp de alto, así que todo saldría enorme y no cabría. Aquí se reduce la densidad lo justo para
 * que la pantalla ofrezca ~540 dp de alto: en un móvil sale todo proporcionado, y en una tablet (que ya tiene
 * 540 dp o más) no cambia nada.
 */
@Composable
internal fun MobileDensityScale(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val heightDp = LocalConfiguration.current.screenHeightDp
    val factor = (heightDp / TV_DESIGN_HEIGHT_DP).coerceIn(MIN_SCALE, 1f)
    val scaled = remember(base.density, base.fontScale, factor) {
        Density(density = base.density * factor, fontScale = base.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides scaled, content = content)
}
