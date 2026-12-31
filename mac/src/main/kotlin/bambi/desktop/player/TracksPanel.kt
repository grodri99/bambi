package bambi.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bambi.desktop.engine.MediaTrack
import bambi.desktop.engine.TrackKind
import com.shieldstream.tv.model.VideoFit
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.theme.AppColors

/** Hoja lateral con el foco propio: las flechas de la ventana mueven el foco entre las filas. */
@Composable
fun SidePanel(title: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxHeight().width(380.dp).background(AppColors.Surface.copy(alpha = 0.99f)).testTag(tag)) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun PanelHeader(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
fun PanelRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White else if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected) "●" else "○", color = if (focused) Color.Black else AppColors.Accent, fontSize = 12.sp)
        Spacer(Modifier.width(10.dp))
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 2)
        if (detail != null) Text(detail, color = if (focused) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
    }
}

@Composable
fun trackLabel(t: MediaTrack): String {
    val lang = t.language?.takeIf { it.isNotBlank() && it != "und" }?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.getDefault()).ifBlank { it } }
    return listOfNotNull(lang?.replaceFirstChar { it.uppercase() }, t.title?.takeIf { it.isNotBlank() }).joinToString(" · ")
        .ifBlank { localizedStringResource(if (t.kind == TrackKind.AUDIO) StringsR.string.player_track_number else StringsR.string.player_subtitle_number, t.id) }
}

/** Pistas de audio y subtítulos incrustados (y, en la tarea 9, los externos). */
@Composable
fun TracksPanel(session: PlayerSession, tracks: List<MediaTrack>, onOpenExternal: () -> Unit) {
    val first = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val audio = tracks.filter { it.kind == TrackKind.AUDIO }
    // El foco empieza en el audio que suena; con muchas pistas puede quedar fuera de la vista.
    val current = remember { audio.indexOfFirst { it.selected }.coerceAtLeast(0) }
    var currentY by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (currentY > scroll.viewportSize * 2 / 3) scroll.scrollTo((currentY - scroll.viewportSize / 3).toInt())
        runCatching { first.requestFocus() }
    }
    SidePanel(localizedStringResource(StringsR.string.desktop_player_tracks), "tracks_panel") {
        Column(Modifier.verticalScroll(scroll)) {
            run {
                PanelHeader(localizedStringResource(StringsR.string.desktop_player_audio))
                if (audio.isEmpty()) Text(localizedStringResource(StringsR.string.player_no_audio_tracks), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                audio.forEachIndexed { i, t -> PanelRow(trackLabel(t), t.selected, { session.selectTrack(TrackKind.AUDIO, t.id) }, if (i == current) Modifier.focusRequester(first).onPlaced { currentY = it.positionInParent().y } else Modifier, t.codec) }
                PanelHeader(localizedStringResource(StringsR.string.player_subtitles))
                val subs = tracks.filter { it.kind == TrackKind.SUBTITLE }
                PanelRow(localizedStringResource(StringsR.string.player_off), subs.none { it.selected }, { session.selectTrack(TrackKind.SUBTITLE, null) })
                subs.forEach { t -> PanelRow(trackLabel(t), t.selected, { session.selectTrack(TrackKind.SUBTITLE, t.id) }, detail = t.codec) }
                PanelHeader(localizedStringResource(StringsR.string.player_external_subtitles))
                PanelRow(localizedStringResource(StringsR.string.player_search_opensubtitles_podnapisi_and_subdl), false, onOpenExternal)
            }
        }
    }
}

/** Pasar a otra tele, velocidad, formato de imagen, temporizador, desfase del audio y capítulos. */
@Composable
fun PlaybackPanel(session: PlayerSession, onHandoff: (() -> Unit)? = null) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val speed by session.speed.collectAsState()
    val fit by session.videoFit.collectAsState()
    val sleep by session.sleepTimer.collectAsState()
    val left by session.sleepRemainingMinutes.collectAsState()
    val delayMs by session.audioDelayMs.collectAsState()
    val state by session.engine.state.collectAsState()
    SidePanel(localizedStringResource(StringsR.string.player_playback), "playback_panel") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
        if (onHandoff != null) {
            PanelHeader(localizedStringResource(StringsR.string.handoff_title))
            PanelRow(localizedStringResource(StringsR.string.handoff_option_summary) + " ›", false, onHandoff, Modifier.testTag("open_handoff"))
        }
        PanelHeader(localizedStringResource(StringsR.string.player_speed))
        PanelRow("${fmtSpeed(speed)}×", true, { session.cycleSpeed() }, Modifier.focusRequester(first))
        PanelHeader(localizedStringResource(StringsR.string.player_video_fit))
        VideoFit.entries.forEach { f ->
            PanelRow(localizedStringResource(when (f) { VideoFit.FIT -> StringsR.string.player_video_fit_original; VideoFit.ZOOM -> StringsR.string.player_video_fit_zoom; VideoFit.STRETCH -> StringsR.string.player_video_fit_stretch }), f == fit, { while (session.videoFit.value != f) session.cycleVideoFit() })
        }
        PanelHeader(localizedStringResource(StringsR.string.player_sleep_timer))
        PanelRow(
            when (val s = sleep) {
                SleepTimer.Off -> localizedStringResource(StringsR.string.player_sleep_timer_off)
                SleepTimer.EndOfEpisode -> localizedStringResource(StringsR.string.player_sleep_timer_end_of_episode)
                is SleepTimer.Minutes -> localizedStringResource(StringsR.string.player_sleep_timer_minutes, left ?: s.minutes)
            },
            sleep != SleepTimer.Off, { session.cycleSleepTimer() },
        )
        PanelHeader(localizedStringResource(StringsR.string.player_audio_delay) + ": " + (if (delayMs > 0) "+" else "") + "$delayMs ms")
        PanelRow("−25 ms", false, { session.shiftAudioDelay(-1) }, Modifier.testTag("audio_delay_minus"))
        PanelRow("+25 ms", false, { session.shiftAudioDelay(1) }, Modifier.testTag("audio_delay_plus"))
        PanelRow("0 ms", delayMs == 0, { session.shiftAudioDelay(null) })
        if (state.chapters.isNotEmpty()) {
            PanelHeader(localizedStringResource(StringsR.string.player_chapters))
            val current = Chapters.indexAt(state.chapters, state.positionMs)
            state.chapters.forEachIndexed { i, chapter ->
                PanelRow(chapterLabel(state.chapters, i), i == current, { session.seekTo(chapter.startMs) }, Modifier.testTag("chapter_$i"), formatClock(chapter.startMs))
            }
        }
        }
    }
}

/** Su nombre, o «Capítulo 3» si no tiene. */
@Composable
fun chapterLabel(chapters: List<bambi.desktop.engine.Chapter>, index: Int): String =
    chapters.getOrNull(index)?.let { Chapters.nameOf(it) ?: localizedStringResource(StringsR.string.player_chapter_name, index + 1) }.orEmpty()

fun fmtSpeed(v: Float) = if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().replace('.', ',')
