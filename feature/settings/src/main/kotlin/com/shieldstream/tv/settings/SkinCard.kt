package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.skinPreview
import com.shieldstream.tv.strings.R as StringsR

/** Tema de la app: se elige viendo una muestra de cada uno y cambia al momento, con el panel aún abierto. */
@Composable
internal fun SkinSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val current by viewModel.skin.collectAsStateWithLifecycle()
    val all = AppSkin.entries
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_skin),
        help = localizedStringResource(StringsR.string.settings_skin_summary),
        choices = all.map { skin ->
            Choice(
                label = localizedStringResource(
                    when (skin) {
                        AppSkin.BAMBI -> StringsR.string.settings_skin_bambi
                        AppSkin.OLED -> StringsR.string.settings_skin_oled
                        AppSkin.GLASS -> StringsR.string.settings_skin_glass
                        AppSkin.CLASSIC -> StringsR.string.settings_skin_classic
                    },
                ),
                sample = { SkinSample(skin) },
            )
        },
        selected = all.indexOf(current),
        onSelect = { viewModel.setSkin(all[it]) },
        keepOpen = true,
    )
}

@Composable
private fun SkinSample(skin: AppSkin) {
    val preview = skinPreview(skin)
    val frame = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .size(width = 104.dp, height = 62.dp)
            .background(preview.canvas, frame)
            .border(1.dp, Color.White.copy(alpha = 0.18f), frame)
            .padding(8.dp),
    ) {
        Box(Modifier.size(width = 34.dp, height = 9.dp).background(AppColors.Accent, preview.button))
        if (skin == AppSkin.CLASSIC) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 6.dp)) {
                repeat(4) { Box(Modifier.size(width = 18.dp, height = 27.dp).background(preview.surface, preview.image).border(1.dp, preview.outline, preview.image)) }
            }
            return@Column
        }
        // Dos filas de carátulas horizontales, como en Inicio.
        repeat(2) {
            Spacer(Modifier.height(if (it == 0) 6.dp else 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .size(width = 26.dp, height = 13.dp)
                            .background(preview.surface, preview.image)
                            .border(1.dp, preview.outline, preview.image),
                    )
                }
            }
        }
    }
}
