package com.shieldstream.tv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.model.ProfileTheme

/**
 * Colores compartidos con el estilo de Bambi: fondo casi negro, el foco invierte a blanco y el rojo de
 * Bambi marca progreso, selección, novedades y los indicadores activos.
 */
object AppColors {
    private var skin by mutableStateOf(Skins.of(AppSkin.BAMBI))

    /** Tema visual activo. Todo lo de abajo que dependa de él se lee como estado de Compose. */
    internal val Skin: SkinTokens get() = skin

    /** Fondo de las pantallas de catálogo y final de los degradados sobre las imágenes. */
    val Canvas: Color get() = skin.canvas

    /** Full-screen canvas. */
    val Background: Color get() = skin.background

    /** Top stop of subtle full-screen gradients and image placeholders behind backdrops. */
    val BackgroundRaised: Color get() = skin.backgroundRaised

    /** Degradado de pantalla completa (Inicio, Ajustes, perfiles). */
    val ScreenGradient: Brush
        get() = Brush.verticalGradient(
            listOf(if (skin.accentGlow > 0f) lerp(skin.canvas, AccentDark, skin.accentGlow) else skin.backgroundRaised, skin.canvas),
        )

    /** Panels, cards, dialogs, and unfocused controls. */
    val Surface: Color get() = skin.surface

    /** Focused panel rows when the control does not invert to white. */
    val SurfaceFocused: Color get() = skin.surfaceFocused

    /** Text fields and inset areas inside a [Surface]. */
    val Field: Color get() = skin.field

    /** Campos de texto de Ajustes, algo más oscuros que su tarjeta. */
    val Inset: Color get() = skin.inset

    /** Ventanas pequeñas sobre el vídeo o sobre otra pantalla. */
    val Dialog: Color get() = skin.dialog

    /** Teclas y campo del buscador, con su borde. */
    val Key: Color get() = skin.key
    val KeyOutline: Color get() = skin.keyOutline

    /** Botones de categoría de Inicio (degradado). */
    val Chip: Brush get() = Brush.verticalGradient(listOf(skin.chipTop, skin.chipBottom))

    /** Image and skeleton placeholders. */
    val Placeholder: Color get() = skin.placeholder
    val Skeleton: Color get() = skin.skeleton

    /** Borde fino de tarjetas y paneles sin foco. */
    val Outline: Color get() = skin.outline

    /** Borde de cristal (más claro arriba) de carátulas, botones y tarjetas; null si el tema no lo lleva. */
    val Rim: Brush? get() = skin.rim

    /** El menú de arriba va dentro de una píldora flotante. */
    val FloatingTopBar: Boolean get() = skin.floatingTopBar

    /** Tema Clásico: el diseño de antes de la 1.0.11. */
    val Classic: Boolean get() = skin.classic

    fun applySkin(value: AppSkin) {
        skin = Skins.of(value)
    }

    /** Acento del perfil activo: progreso, selección e indicadores activos. */
    var Accent by mutableStateOf(Color(0xFFE50914))
        private set

    /** Variante oscura del acento (degradados y estados secundarios). */
    var AccentDark by mutableStateOf(Color(0xFF8C0610))
        private set

    /** Content drawn on [Accent]. */
    var OnAccent by mutableStateOf(Color.White)
        private set

    /**
     * The single accent: "new" dots and counts, progress bars, the active rail marker and small
     * section labels. Keep it to small details; large accent areas compete with the artwork.
     */
    var Highlight by mutableStateOf(Color(0xFFE50914))
        private set

    /** Restricted age ratings only. */
    val Alert = Color(0xFFE50914)

    /** Translucent backing for pills drawn over artwork. */
    val PillScrim = Color.Black.copy(alpha = 0.62f)

    val Success = Color(0xFF46D369)
    val Warning = Color(0xFFF5B83D)
    val Error = Color(0xFFFF5A5F)

    /** Aplica el acento del perfil. Las pantallas leen estos valores como estado de Compose. */
    fun applyTheme(theme: ProfileTheme) {
        Accent = Color(theme.accent)
        AccentDark = Color(theme.accentDark)
        OnAccent = Color(theme.onAccent)
        Highlight = Color(theme.accent)
    }
}

/** Esquinas compartidas; dependen del tema. Úsalas en vez de `RoundedCornerShape` sueltos. */
object AppShapes {
    /** Small labels: age ratings, media badges, "new" tags, checkboxes, skeleton text. */
    val Badge: Shape get() = AppColors.Skin.badge

    /** Teclas y campo del buscador. */
    val Key: Shape get() = AppColors.Skin.keyShape

    /** Carátulas, miniaturas de capítulo y filas finas. */
    val Image: Shape get() = AppColors.Skin.image

    /** Botones principales ([com.shieldstream.tv.ui.component.TvButton]). */
    val Button: Shape get() = AppColors.Skin.button

    /** Piezas pequeñas dentro de un panel. */
    val Small: Shape get() = AppColors.Skin.small

    /** Campos de texto y botones medianos. */
    val Field: Shape get() = AppColors.Skin.fieldShape

    /** Filas de los asistentes. */
    val Row: Shape get() = AppColors.Skin.row

    /** Buttons, cards, list rows. */
    val Control: Shape get() = AppColors.Skin.control

    /** Panels, sheets, and dialogs. */
    val Panel: Shape get() = AppColors.Skin.panel

    /** Tarjetas grandes: portada, ventanas de conexión. */
    val Card: Shape get() = AppColors.Skin.card

    /** Ventanas emergentes. */
    val Dialog: Shape get() = AppColors.Skin.dialogShape

    /** Chips, pills, and progress bars. */
    val Pill = RoundedCornerShape(50)
}

/** Shared spacing tokens. */
object AppSpacing {
    /** Horizontal inset from the screen edge for browse screens. */
    val ScreenEdge = 48.dp
}
