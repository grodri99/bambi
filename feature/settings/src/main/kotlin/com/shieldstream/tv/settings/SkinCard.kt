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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.skinPreview
import com.shieldstream.tv.strings.R as StringsR

/** Tema de la app: ◀ ▶ (u OK) cambia y se ve al momento, con una muestra de cada uno. */
@Composable
internal fun SkinCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val current by viewModel.skin.collectAsStateWithLifecycle()
    fun shift(delta: Int) {
        val all = AppSkin.entries
        viewModel.setSkin(all[Math.floorMod(all.indexOf(current) + delta, all.size)])
    }
    FocusCard(
        onClick = { shift(1) },
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> { shift(-1); true }
                Key.DirectionRight -> { shift(1); true }
                else -> false
            }
        },
    ) { _ ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    localizedStringResource(StringsR.string.settings_skin),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    localizedStringResource(StringsR.string.settings_skin_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SettingsMuted,
                )
            }
            Spacer(Modifier.width(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AppSkin.entries.forEach { SkinSample(it, selected = it == current) }
            }
        }
    }
}

@Composable
private fun SkinSample(skin: AppSkin, selected: Boolean) {
    val preview = skinPreview(skin)
    val frame = RoundedCornerShape(10.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier
                .size(width = 104.dp, height = 62.dp)
                .background(preview.canvas, frame)
                .border(if (selected) 2.dp else 1.dp, if (selected) AppColors.Accent else Color.White.copy(alpha = 0.18f), frame)
                .padding(8.dp),
        ) {
            Box(Modifier.size(width = 34.dp, height = 9.dp).background(AppColors.Accent, preview.button))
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
        Spacer(Modifier.height(6.dp))
        Text(
            localizedStringResource(
                when (skin) {
                    AppSkin.BAMBI -> StringsR.string.settings_skin_bambi
                    AppSkin.OLED -> StringsR.string.settings_skin_oled
                    AppSkin.GLASS -> StringsR.string.settings_skin_glass
                },
            ),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) Color.White else SettingsMuted,
        )
    }
}
