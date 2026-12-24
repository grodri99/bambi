package bambi.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bambi.desktop.engine.VideoSurface
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.theme.AppColors
import kotlinx.coroutines.delay
import java.awt.Cursor

private val blankCursor: Cursor by lazy {
    java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "blank")
}

private enum class Panel { NONE, TRACKS, PLAYBACK, SUBTITLES }

/**
 * Pantalla del reproductor. Las teclas son del reproductor mientras no haya un panel abierto:
 * espacio, flechas (←/→ ±10 s, ↑/↓ volumen), F, M y Esc. Con un panel abierto las flechas mueven el foco del panel.
 */
@Composable
fun PlayerScreen(
    session: PlayerSession,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onBack: () -> Unit,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    val ui by session.ui.collectAsState()
    val st by session.engine.state.collectAsState()
    val notice by session.notice.collectAsState()
    val skip by session.skipPrompt.collectAsState()
    val nextUp by session.nextUp.collectAsState()
    val fit by session.videoFit.collectAsState()
    var panel by remember { mutableStateOf(Panel.NONE) }
    var shown by remember { mutableStateOf(true) }
    var activity by remember { mutableStateOf(0) }
    val root = remember { FocusRequester() }
    val playing = ui is PlayerUi.Playing && st.ready && !st.paused && !st.buffering

    LaunchedEffect(session) { session.start() }
    DisposableEffect(session) { ActivePlayer.session = session; onDispose { if (ActivePlayer.session === session) ActivePlayer.session = null } }
    LaunchedEffect(playing) { KeepAwake.shared.set(playing) }
    DisposableEffect(Unit) { onDispose { KeepAwake.shared.stop() } }
    LaunchedEffect(activity) { shown = true; delay(3_000); shown = false }
    LaunchedEffect(panel) { if (panel == Panel.NONE) runCatching { root.requestFocus() } }
    LaunchedEffect(notice) { if (notice != null) { delay(4_000); session.clearNotice() } }
    LaunchedEffect(Unit) { session.sleepTimerFinished.collect { onBack() } }
    LaunchedEffect(Unit) { session.goNext.collect { onBack() } }
    LaunchedEffect(Unit) { session.backToSources.collect { onBack() } }

    val controlsVisible = ui is PlayerUi.Playing && (shown || st.paused || panel != Panel.NONE)
    val cursorHidden = ui is PlayerUi.Playing && !controlsVisible

    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("player_root")
            .let { if (cursorHidden) it.pointerHoverIcon(PointerIcon(blankCursor)) else it }
            .focusRequester(root).focusTarget()
            .onPreviewKeyEvent { e ->
                activity++
                val up = e.type == KeyEventType.KeyUp
                if (e.key == Key.Escape && e.type != KeyEventType.Unknown) {
                    if (up) when {
                        panel != Panel.NONE -> panel = Panel.NONE
                        fullscreen -> onExitFullscreen()
                        else -> onBack()
                    }
                    return@onPreviewKeyEvent true
                }
                if (panel != Panel.NONE || ui !is PlayerUi.Playing || e.isMetaPressed || e.isCtrlPressed || e.isAltPressed) return@onPreviewKeyEvent false
                val down = e.type == KeyEventType.KeyDown
                when (e.key) {
                    Key.Spacebar -> { if (down) session.togglePause(); true }
                    // OK del móvil cuando hace de mando.
                    Key.Enter, Key.NumPadEnter -> { if (down && bambi.desktop.input.KeyRepeat.repeatCountOf(e.nativeKeyEvent) == 0) session.togglePause(); true }
                    Key.DirectionRight -> { if (down) session.seekBy(10_000); true }
                    Key.DirectionLeft -> { if (down) session.seekBy(-10_000); true }
                    Key.DirectionUp -> { if (down) session.setVolume(session.volume.value + 5); true }
                    Key.DirectionDown -> { if (down) session.setVolume(session.volume.value - 5); true }
                    Key.F -> { if (down) onToggleFullscreen(); true }
                    Key.M -> { if (down) session.toggleMute(); true }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Move) activity++ } }
            },
    ) {
        VideoSurface(session.engine, fit, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onToggleFullscreen() }, onTap = { activity++; if (panel != Panel.NONE) panel = Panel.NONE else session.togglePause() })
            },
        )
        when (val u = ui) {
            is PlayerUi.Resolving -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = AppColors.Accent)
                Spacer(Modifier.height(16.dp))
                Text(u.message, color = Color.White, fontSize = 16.sp)
                if (u.total > 1) Text("${u.attempt}/${u.total}", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                Spacer(Modifier.height(20.dp))
                CtrlButton(localizedStringResource(StringsR.string.desktop_back), onBack, tag = "resolving_back")
            }
            is PlayerUi.Error -> Column(Modifier.align(Alignment.Center).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(u.message, color = Color.White, fontSize = 18.sp, modifier = Modifier.testTag("error_message").widthIn(max = 700.dp))
                u.detail?.let { Text(it, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.testTag("error_detail").widthIn(max = 700.dp)) }
                Spacer(Modifier.height(20.dp))
                TvButton(localizedStringResource(StringsR.string.desktop_back), onClick = onBack, modifier = Modifier.testTag("error_back"))
            }
            PlayerUi.Playing -> {
                if (st.buffering || !st.ready) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }
        }
        if (controlsVisible) PlayerControls(session, fullscreen, onToggleFullscreen, onBack, { panel = if (panel == it) Panel.NONE else it }, Modifier.align(Alignment.BottomCenter).fillMaxSize(), hasNext = nextUp !is NextUpUi.Hidden || session.hasNext)
        (skip as? SkipPromptUi.Showing)?.let {
            CtrlButton(it.label, session::skipSegment, Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (controlsVisible) 130.dp else 40.dp), tag = "skip_prompt")
        }
        (nextUp as? NextUpUi.Showing)?.let { n ->
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (controlsVisible) 130.dp else 40.dp).testTag("next_up")
                    .clip(RoundedCornerShape(12.dp)).background(AppColors.Surface.copy(alpha = 0.95f)).padding(16.dp).widthIn(min = 260.dp),
            ) {
                Text(localizedStringResource(StringsR.string.player_next_episode), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                Text(n.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(localizedStringResource(StringsR.string.desktop_player_next_in, n.secondsLeft), color = AppColors.Accent, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CtrlButton(localizedStringResource(StringsR.string.desktop_player_play_now), session::playNextNow, tag = "next_now")
                    CtrlButton(localizedStringResource(StringsR.string.desktop_player_cancel), session::dismissNextUp, tag = "next_cancel")
                }
            }
        }
        notice?.let {
            Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 18.dp, vertical = 8.dp).testTag("notice"))
        }
        Box(Modifier.align(Alignment.CenterEnd)) {
            when (panel) {
                Panel.TRACKS -> TracksPanel(session, st.tracks) { panel = Panel.SUBTITLES }
                Panel.SUBTITLES -> SubtitlesPanel(session.subtitles)
                Panel.PLAYBACK -> PlaybackPanel(session)
                Panel.NONE -> Unit
            }
        }
        overlay?.invoke(this)
    }
}

@Composable
private fun PlayerControls(
    session: PlayerSession, fullscreen: Boolean, onToggleFullscreen: () -> Unit, onBack: () -> Unit,
    togglePanel: (Panel) -> Unit, modifier: Modifier, hasNext: Boolean,
) {
    val st by session.engine.state.collectAsState()
    val volume by session.volume.collectAsState()
    val muted by session.muted.collectAsState()
    val speed by session.speed.collectAsState()
    Column(modifier.fillMaxSize().testTag("controls")) {
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            CtrlButton(localizedStringResource(StringsR.string.desktop_back), onBack, tag = "controls_back")
            Spacer(Modifier.width(16.dp))
            Text(session.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).padding(horizontal = 28.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(st.positionMs), color = Color.White, fontSize = 13.sp, modifier = Modifier.width(60.dp))
                BarSlider(if (st.durationMs > 0) st.positionMs.toFloat() / st.durationMs else 0f, { session.seekTo((it * st.durationMs).toLong()) }, Modifier.weight(1f).testTag("seekbar"))
                Text(formatClock(st.durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.width(60.dp).padding(start = 8.dp))
            }
            val chapter = chapterLabel(st.chapters, Chapters.indexAt(st.chapters, st.positionMs))
            val endsAt = com.shieldstream.tv.ui.component.rememberEndsAt(((st.durationMs - st.positionMs) / speed).toLong().takeIf { st.durationMs > 0 })
                ?.let { localizedStringResource(StringsR.string.details_ends_at, it) }
            listOfNotNull(chapter.takeIf { it.isNotBlank() }, endsAt).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString("  ·  "), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 60.dp).testTag("ends_at"))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CtrlButton(localizedStringResource(if (st.paused) StringsR.string.player_play else StringsR.string.player_pause), session::togglePause, tag = "play_pause", icon = if (st.paused) { { playIcon() } } else { { pauseIcon() } })
                CtrlButton("−10 s", { session.seekBy(-10_000) })
                CtrlButton("+10 s", { session.seekBy(10_000) })
                CtrlButton(localizedStringResource(if (muted) StringsR.string.desktop_player_unmute else StringsR.string.desktop_player_mute), session::toggleMute, icon = { speakerIcon(muted) })
                BarSlider(if (muted) 0f else volume / 100f, { session.setVolume((it * 100).toInt()) }, Modifier.width(90.dp).testTag("volume"), live = true)
                Spacer(Modifier.weight(1f))
                CtrlButton("${fmtSpeed(speed)}×", session::cycleSpeed)
                CtrlButton(localizedStringResource(StringsR.string.desktop_player_tracks), { togglePanel(Panel.TRACKS) }, tag = "open_tracks")
                CtrlButton(localizedStringResource(StringsR.string.player_playback), { togglePanel(Panel.PLAYBACK) }, tag = "open_playback")
                if (hasNext) CtrlButton(localizedStringResource(StringsR.string.player_next_episode), session::playNextNow, tag = "next_episode")
                CtrlButton(localizedStringResource(if (fullscreen) StringsR.string.desktop_player_exit_fullscreen else StringsR.string.desktop_player_fullscreen), onToggleFullscreen, icon = { fullscreenIcon(fullscreen) })
            }
        }
    }
}
