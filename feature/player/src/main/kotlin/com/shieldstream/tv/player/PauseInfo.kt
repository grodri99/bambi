package com.shieldstream.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CreditScene
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.PlaybackInfo
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont

/** Lo que sale encima de la barra al pausar: qué se está viendo y de qué va. */
@Composable
internal fun ColumnScope.PauseInfo(
    title: String,
    chapter: String?,
    info: PlaybackInfo,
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
    Spacer(Modifier.height(20.dp))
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
