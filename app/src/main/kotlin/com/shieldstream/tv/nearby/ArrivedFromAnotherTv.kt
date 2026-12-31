package com.shieldstream.tv.nearby

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shieldstream.tv.domain.EpisodeTarget
import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.NearbyTvs
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.TrackMemoryRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Abre aquí lo que se estaba viendo en otra tele de casa. */
@HiltViewModel
class NearbyArrivalViewModel @Inject constructor(
    val nearby: NearbyTvs,
    private val holder: SelectedContentHolder,
    private val progress: WatchProgressRepository,
    private val trackMemory: TrackMemoryRepository,
) : ViewModel() {

    /** Lo deja todo preparado. True si ya se sabe con qué fuente: se entra directo al reproductor. */
    fun prepare(handoff: Handoff): Boolean {
        nearby.opened()
        progress.save(handoff.progressKey, handoff.positionMs, handoff.durationMs, handoff.sources.firstOrNull()?.id)
        // Si allí se eligió a mano el audio o los subtítulos, aquí igual.
        handoff.trackKey?.let { key ->
            handoff.audio?.let { trackMemory.saveAudio(key, it) }
            when (val subtitle = handoff.subtitle) {
                null -> Unit
                TrackMemoryRepository.SUBTITLES_OFF -> trackMemory.saveSubtitlesOff(key)
                else -> trackMemory.saveSubtitle(key, subtitle)
            }
        }
        val target = handoff.media?.season?.let { season -> handoff.media?.episode?.let { EpisodeTarget(season, it) } }
        val direct = handoff.sources.isNotEmpty()
        holder.selectItem(handoff.item, target, playImmediately = !direct)
        if (direct) {
            holder.playQueue(
                sources = handoff.sources,
                label = handoff.label,
                progressKey = handoff.progressKey,
                media = handoff.media,
                next = handoff.next,
                from = handoff.from,
            )
        }
        return direct
    }
}

/**
 * Lo que llega de otra tele de casa: si la han mandado aquí se abre sola, en pausa y en el mismo punto; si la dejaron
 * esperando, se pregunta. [allowed]: hay una pantalla normal delante (ni la intro, ni la configuración, ni un vídeo).
 */
@Composable
fun ArrivedFromAnotherTv(allowed: Boolean, onOpen: (direct: Boolean) -> Unit, viewModel: NearbyArrivalViewModel = hiltViewModel()) {
    val incoming by viewModel.nearby.incoming.collectAsStateWithLifecycle()
    val waiting by viewModel.nearby.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(incoming, allowed) {
        val handoff = incoming ?: return@LaunchedEffect
        if (allowed) onOpen(viewModel.prepare(handoff))
    }
    waiting?.takeIf { allowed && incoming == null }?.let { handoff ->
        WaitingDialog(handoff, onAnswer = viewModel.nearby::answerWaiting)
    }
}

@Composable
private fun WaitingDialog(handoff: Handoff, onAnswer: (Boolean) -> Unit) {
    val yes = remember { FocusRequester() }
    LaunchedEffect(Unit) { yes.requestFocusWithRetry() }
    Dialog(onDismissRequest = { onAnswer(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.size(620.dp, 330.dp).clip(AppShapes.Panel).background(AppColors.Dialog).border(1.dp, AppColors.Outline, AppShapes.Panel)) {
            AsyncImage(
                model = handoff.item.backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.15f), 0.45f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.94f)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(28.dp)) {
                Text(
                    text = localizedStringResource(StringsR.string.handoff_waiting_from, handoff.from),
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = handoff.item.title.uppercase(),
                    color = Color.White,
                    fontFamily = DisplayFont,
                    fontSize = 40.sp,
                    lineHeight = 40.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val chapter = handoff.label.removePrefix(handoff.item.title).removePrefix(" · ").takeIf { it.isNotBlank() && handoff.media?.season != null }
                val left = ((handoff.durationMs - handoff.positionMs) / 60_000L).coerceAtLeast(1L)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = listOfNotNull(chapter, localizedStringResource(StringsR.string.handoff_minutes_left, duration(left))).joinToString("  ·  "),
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(
                        localizedStringResource(StringsR.string.handoff_continue_here),
                        onClick = { onAnswer(true) },
                        icon = AppIcons.Play,
                        modifier = Modifier.focusRequester(yes),
                    )
                    TvButton(localizedStringResource(StringsR.string.handoff_not_now), onClick = { onAnswer(false) })
                }
            }
        }
    }
}

private fun duration(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0L -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
