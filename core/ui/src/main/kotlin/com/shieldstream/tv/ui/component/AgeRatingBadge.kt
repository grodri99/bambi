package com.shieldstream.tv.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes

/** Edad recomendada ("Todos", "12+", "18+") con el color de la calificación española. */
@Composable
fun AgeRatingBadge(rating: String, modifier: Modifier = Modifier) {
    Text(
        text = rating,
        color = Color.White,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        modifier = modifier
            .background(ageRatingColor(rating), AppShapes.Badge)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Verde para todos los públicos, amarillo 7/12/13, naranja 16, rojo 18. */
private fun ageRatingColor(rating: String): Color = when (rating.removeSuffix("+").toIntOrNull()) {
    null -> Color(0xFF2E9E4F)
    in 0..6 -> Color(0xFF2E9E4F)
    in 7..13 -> Color(0xFFD9A400)
    in 14..16 -> Color(0xFFE66A00)
    else -> AppColors.Alert
}
