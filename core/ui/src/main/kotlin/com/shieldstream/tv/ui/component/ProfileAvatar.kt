package com.shieldstream.tv.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import com.shieldstream.tv.model.ProfileAvatars
import kotlinx.coroutines.delay

@Composable
fun ProfileAvatar(
    initial: String,
    avatar: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(size * 0.14f),
    /** Icono elegido para el perfil; mientras carga (o si falla) se ve la inicial sobre el color. */
    image: String? = null,
) {
    val (start, end) = ProfileAvatars.colors[ProfileAvatars.safe(avatar)]
    val gradient = remember(start, end) {
        Brush.linearGradient(listOf(Color(start), Color(end)))
    }
    var loaded by remember(image) { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            // Con el icono puesto no hace falta: su color asomaba por el borde de las esquinas.
            .then(if (loaded) Modifier else Modifier.background(gradient, shape)),
        contentAlignment = Alignment.Center,
    ) {
        // Con icono, la inicial solo si tarda en salir: si no, asoma un instante en cada pantalla.
        var showInitial by remember(image) { mutableStateOf(image == null) }
        if (image != null) {
            LaunchedEffect(image) {
                delay(INITIAL_DELAY_MS)
                showInitial = true
            }
        }
        if (showInitial && !loaded) {
            Text(
                text = initial,
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = (size.value * 0.48f).sp,
            )
        }
        if (image != null) {
            val context = LocalContext.current
            val side = with(LocalDensity.current) { size.roundToPx() }
            val model = remember(image, side) {
                ImageRequest.Builder(context)
                    .data(ProfileIconFiles.model(context, image))
                    .size(maxOf(side, ICON_SOURCE_PX))
                    .transformations(SmoothDownscale(side))
                    .build()
            }
            coil.compose.AsyncImage(
                model = model,
                contentDescription = null,
                onSuccess = { loaded = true },
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(size).clip(shape),
            )
        }
    }
}

private const val INITIAL_DELAY_MS = 400L

/** Los iconos y las fotos de perfil vienen a 320 px o algo más: se leen enteros y se reducen con [SmoothDownscale]. */
private const val ICON_SOURCE_PX = 512
