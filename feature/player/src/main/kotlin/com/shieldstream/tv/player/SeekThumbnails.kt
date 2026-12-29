package com.shieldstream.tv.player

import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import kotlinx.coroutines.delay

/** La barra se mueve de 10 en 10 segundos. */
internal const val THUMB_SLOT_MS = 10_000L

/** Las de los lados que no se ven, por si se sigue avanzando. */
private const val AHEAD_SLOTS = 6

/** Mientras llega la suya se enseña, apagada, la más cercana: en el centro, hasta de dos minutos y medio; a los lados, casi la misma. */
private const val CENTER_TOLERANCE_MS = 160_000L
private const val SIDE_TOLERANCE_MS = 6_000L

/** El arranque del vídeo, sin competencia. */
private const val START_DELAY_MS = 4_000L
private const val PROGRESS_MS = 1_000L
private const val HEALTHY_BUFFER_MS = 8_000L

/**
 * Las miniaturas del vídeo que se está viendo; null si están apagadas en Ajustes. Se cierran al salir de la app y se
 * retoman al volver.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberStoryboard(
    player: ExoPlayer?,
    source: StoryboardSource?,
    dataSourceFactory: DataSource.Factory,
    scrubbing: Boolean,
): Storyboard? {
    val context = LocalContext.current.applicationContext
    var storyboard by remember { mutableStateOf<Storyboard?>(null) }
    LifecycleStartEffect(source) {
        val opened = source?.let { Storyboard(context, it, dataSourceFactory) }
        storyboard = opened
        onStopOrDispose {
            opened?.close()
            storyboard = null
        }
    }
    LaunchedEffect(storyboard, player) {
        val board = storyboard ?: return@LaunchedEffect
        val playing = player ?: return@LaunchedEffect
        while (playing.playbackState != Player.STATE_READY) delay(PROGRESS_MS)
        delay(START_DELAY_MS)
        while (true) {
            board.progress(playing.currentPosition, playing.hasBufferToSpare())
            delay(PROGRESS_MS)
        }
    }
    LaunchedEffect(storyboard, scrubbing) { if (!scrubbing) storyboard?.scrubEnded() }
    return storyboard
}

/** Va sobrada: no se le quita conexión si está llenando la reserva. */
private fun Player.hasBufferToSpare(): Boolean =
    playbackState == Player.STATE_READY && (totalBufferedDuration >= HEALTHY_BUFFER_MS || !isLoading)

@Composable
internal fun SeekThumbnailStrip(
    storyboard: Storyboard?,
    targetMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val lastSlot = (durationMs / THUMB_SLOT_MS).coerceAtLeast(0L)
    val center = (targetMs / THUMB_SLOT_MS).coerceIn(0L, lastSlot)
    var previous by remember { mutableLongStateOf(center) }
    LaunchedEffect(storyboard, center) {
        // Hacia donde se va, algunas más de las que se ven.
        val direction = if (center >= previous) 1 else -1
        previous = center
        val slots = listOf(0, direction, -direction, 2 * direction, -2 * direction) + (3..AHEAD_SLOTS).map { it * direction }
        storyboard?.want(slots.map { center + it }.filter { it in 0..lastSlot }.map { it * THUMB_SLOT_MS })
    }
    storyboard?.version // Se repinta con cada una que llega.
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formatTime(targetMs),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().wrapContentWidth(unbounded = true),
        ) {
            (-2..2).map { center + it }.forEach { slot ->
                val isCenter = slot == center
                val inside = slot in 0..lastSlot
                ThumbCard(
                    image = if (inside) storyboard?.image(slot * THUMB_SLOT_MS, if (isCenter) CENTER_TOLERANCE_MS else SIDE_TOLERANCE_MS) else null,
                    label = if (inside && !isCenter) formatTime(slot * THUMB_SLOT_MS) else null,
                    visible = inside,
                    highlighted = isCenter,
                )
            }
        }
    }
}

@Composable
private fun ThumbCard(image: Storyboard.Shown?, label: String?, visible: Boolean, highlighted: Boolean) {
    val width = if (highlighted) 256.dp else 216.dp
    val height = width * 9 / 16
    if (!visible) {
        Spacer(Modifier.size(width, height))
        return
    }
    val shape = AppShapes.Image
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width, height)
            .clip(shape)
            .background(AppColors.Dialog)
            .border(if (highlighted) 2.dp else 1.dp, if (highlighted) Color.White else Color.White.copy(alpha = 0.15f), shape),
    ) {
        if (image != null) {
            Image(
                bitmap = image.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alpha = if (image.exact) 1f else 0.5f,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (label != null) {
            Text(label, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
