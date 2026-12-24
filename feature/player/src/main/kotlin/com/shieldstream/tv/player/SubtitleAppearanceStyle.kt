package com.shieldstream.tv.player

import android.graphics.Color
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.SubtitleColor
import com.shieldstream.tv.model.SubtitleEdge
import com.shieldstream.tv.model.SubtitleFont
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView

/** Con [hdr] el texto baja al brillo elegido para HDR. */
@OptIn(UnstableApi::class)
internal fun SubtitleView.applySubtitleAppearance(appearance: SubtitleAppearance, hdr: Boolean = false) {
    val normalized = appearance.normalized()
    setStyle(
        CaptionStyleCompat(
            dimmed(normalized.textColor.argb.toInt(), if (hdr) normalized.hdrBrightnessPercent else 100),
            normalized.backgroundColor.argb.toInt(),
            Color.TRANSPARENT,
            when {
                normalized.outlineColor == SubtitleColor.TRANSPARENT -> CaptionStyleCompat.EDGE_TYPE_NONE
                normalized.edge == SubtitleEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            },
            normalized.outlineColor.argb.toInt(),
            normalized.font.typeface(),
        ),
    )
    setFractionalTextSize(normalized.sizePercent * BASE_SUBTITLE_SIZE_FRACTION / 100f)
    setBottomPaddingFraction(normalized.verticalPositionPercent / 100f)
    setApplyEmbeddedStyles(normalized.applyEmbeddedStyles)
    setApplyEmbeddedFontSizes(false)
}

internal fun dimmed(argb: Int, percent: Int): Int {
    if (percent >= 100) return argb
    fun channel(shift: Int) = (argb ushr shift and 0xFF) * percent / 100
    return (argb and 0xFF000000.toInt()) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

internal fun SubtitleFont.typeface(): Typeface? = when (this) {
    SubtitleFont.DEFAULT -> null
    SubtitleFont.SERIF -> Typeface.SERIF
    SubtitleFont.MONOSPACE -> Typeface.MONOSPACE
    SubtitleFont.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    SubtitleFont.BOLD -> Typeface.DEFAULT_BOLD
}

/**
 * Media3 dibuja los subtítulos dentro del marco del vídeo, así que con películas panorámicas
 * nunca bajan a la franja negra. Con [fullScreen] se mueven al marco de toda la pantalla (#21).
 */
@OptIn(UnstableApi::class)
internal fun PlayerView.placeSubtitles(fullScreen: Boolean) {
    val subtitles = subtitleView ?: return
    val contentFrame = findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_content_frame) ?: return
    val target: ViewGroup = if (fullScreen) this else contentFrame
    if (subtitles.parent === target) return
    (subtitles.parent as? ViewGroup)?.removeView(subtitles)
    val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    if (fullScreen) {
        // Justo encima del vídeo y por debajo de las capas de anuncios/superposición de PlayerView.
        addView(subtitles, indexOfChild(contentFrame) + 1, params)
    } else {
        contentFrame.addView(subtitles, params)
    }
}

private const val BASE_SUBTITLE_SIZE_FRACTION = 0.0533f
