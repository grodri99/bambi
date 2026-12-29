package com.shieldstream.tv.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.model.AppSkin

/** Lo que cambia cada tema, como en la tele (Skins.kt de :core:ui). El acento sigue siendo el del perfil. */
class SkinTokens(
    val background: Color = Color(0xFF09090B),
    val raised: Color = Color(0xFF111115),
    val surface: Color = Color(0xFF141418),
    val surfaceHigh: Color = Color(0xFF212128),
    val placeholder: Color = Color(0xFF1B1B21),
    val stroke: Color = Color.White.copy(alpha = 0.07f),
    /** La barra de arriba va dentro de una píldora de cristal. */
    val floatingBar: Boolean = false,
    /** El diseño de antes: carátulas verticales, botones en fila y fuentes en el panel de la derecha. */
    val classic: Boolean = false,
    val badge: RoundedCornerShape = RoundedCornerShape(5.dp),
    val control: RoundedCornerShape = RoundedCornerShape(8.dp),
    val panel: RoundedCornerShape = RoundedCornerShape(14.dp),
    val poster: RoundedCornerShape = RoundedCornerShape(8.dp),
)

object Skins {
    private val bambi = SkinTokens()
    private val oled = SkinTokens(
        background = Color.Black,
        raised = Color.Black,
        surface = Color(0xFF0C0C0C),
        surfaceHigh = Color(0xFF1E1E1E),
        placeholder = Color(0xFF161616),
        stroke = Color.White.copy(alpha = 0.16f),
    )
    private val glass = SkinTokens(
        background = Color(0xFF0A0A0E),
        raised = Color(0xFF14141B),
        surface = Color(0xFF16161D),
        surfaceHigh = Color(0xFF2B2B36),
        placeholder = Color(0xFF1E1E26),
        stroke = Color.White.copy(alpha = 0.2f),
        floatingBar = true,
        badge = RoundedCornerShape(7.dp),
        control = RoundedCornerShape(50),
        panel = RoundedCornerShape(26.dp),
        poster = RoundedCornerShape(16.dp),
    )
    private val classic = SkinTokens(
        classic = true,
        control = RoundedCornerShape(10.dp),
        panel = RoundedCornerShape(18.dp),
        poster = RoundedCornerShape(12.dp),
    )

    fun of(skin: AppSkin): SkinTokens = when (skin) {
        AppSkin.BAMBI -> bambi
        AppSkin.OLED -> oled
        AppSkin.GLASS -> glass
        AppSkin.CLASSIC -> classic
    }

    fun label(skin: AppSkin): String = when (skin) {
        AppSkin.BAMBI -> "Bambi"
        AppSkin.OLED -> "OLED"
        AppSkin.GLASS -> "Cristal"
        AppSkin.CLASSIC -> "Clásico"
    }
}
