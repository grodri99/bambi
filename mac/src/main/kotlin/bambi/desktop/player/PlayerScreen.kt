package bambi.desktop.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bambi.desktop.engine.VideoSurface
import com.shieldstream.tv.media.mkv.MediaChapter
import com.shieldstream.tv.player.CreditSceneCard
import com.shieldstream.tv.player.HandoffPanel
import com.shieldstream.tv.player.HandoffViewModel
import com.shieldstream.tv.player.PauseInfo
import com.shieldstream.tv.player.PauseInfoViewModel
import com.shieldstream.tv.player.creditsStart
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.awt.Cursor

private val blankCursor: Cursor by lazy {
    java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "blank")
}

private const val PAUSE_INFO_DELAY_MS = 600L
private const val PAUSE_INFO_PRELOAD_MS = 9_000L
private const val CREDIT_SCENE_VISIBLE_MS = 15_000L

private val PauseShade = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.78f),
    0.6f to Color.Black.copy(alpha = 0.5f),
    1f to Color.Black.copy(alpha = 0.3f),
)

/** Con la flecha pulsada se avanza cada vez más deprisa. */
private fun scrubStepMs(repeats: Int) = when {
    repeats > 20 -> 60_000L
    repeats > 5 -> 30_000L
    else -> 10_000L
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
    pause: PauseInfoViewModel? = null,
    handoff: HandoffViewModel? = null,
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

    // Con miniaturas, ◀ ▶ pausan y eligen el punto: OK salta ahí y Esc vuelve. Como en la tele.
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var resumeAfterScrub by remember { mutableStateOf(false) }
    fun scrub(step: Long) {
        val from = scrubMs ?: run {
            resumeAfterScrub = !st.paused
            session.pause()
            st.positionMs
        }
        val snapped = Math.round((from + step).toDouble() / PREVIEW_SLOT_MS) * PREVIEW_SLOT_MS
        scrubMs = session.seekTarget(from, snapped - from)
    }
    fun jumpTo(ms: Long) { scrubMs = null; session.seekTo(ms); session.play() }
    fun cancelScrub() {
        if (scrubMs == null) return
        scrubMs = null
        if (resumeAfterScrub) session.play()
    }
    fun playOrPause() { scrubMs?.let(::jumpTo) ?: session.togglePause() }

    var handoffOpen by remember { mutableStateOf(false) }
    // Esc cierra un diálogo al pulsarla; soltarla llega aquí y no debe sacar del vídeo.
    var escapeDown by remember { mutableStateOf(false) }

    // En pausa, qué se está viendo. Se espera un momento: pausar y seguir no tiene que enseñar nada.
    val paused = ui is PlayerUi.Playing && st.ready && st.paused
    val pauseInfo by (pause?.info ?: remember { MutableStateFlow(null) }).collectAsState()
    val pauseInfoEnabled by (pause?.enabled ?: remember { MutableStateFlow(false) }).collectAsState()
    var pausedLong by remember { mutableStateOf(false) }
    // Recién llegado de otra tele, hasta que se le da a seguir.
    var played by remember { mutableStateOf(false) }
    if (playing && !played) played = true
    val arrivedFrom = pause?.from.takeIf { !played }
    val shownPauseInfo = pauseInfo.takeIf { paused && pausedLong && pauseInfoEnabled && panel == Panel.NONE && scrubMs == null }
    LaunchedEffect(paused, scrubMs != null) {
        pausedLong = false
        if (!paused || scrubMs != null) return@LaunchedEffect
        pause?.load()
        delay(PAUSE_INFO_DELAY_MS)
        pausedLong = true
    }
    // De antemano, para que al pausar esté ya y para saber si hay escena poscréditos.
    LaunchedEffect(pause) {
        delay(PAUSE_INFO_PRELOAD_MS)
        pause?.load()
    }
    val creditScene = pauseInfo?.creditScene
    val creditsAt = remember(creditScene, st.chapters, st.durationMs) {
        creditScene?.let { creditsStart(st.durationMs, st.chapters.map { c -> MediaChapter(c.startMs, c.title) }) }
    }
    var creditSceneShown by remember { mutableStateOf(false) }
    var creditSceneVisible by remember { mutableStateOf(false) }
    LaunchedEffect(creditsAt) {
        if (creditsAt == null || creditSceneShown) return@LaunchedEffect
        session.engine.state.first { it.positionMs >= creditsAt }
        creditSceneShown = true
        creditSceneVisible = true
        try { delay(CREDIT_SCENE_VISIBLE_MS) } finally { creditSceneVisible = false }
    }

    LaunchedEffect(session) { session.start() }
    DisposableEffect(session) { ActivePlayer.session = session; onDispose { if (ActivePlayer.session === session) ActivePlayer.session = null } }
    LaunchedEffect(playing) { KeepAwake.shared.set(playing) }
    DisposableEffect(Unit) { onDispose { KeepAwake.shared.stop() } }
    LaunchedEffect(activity) { shown = true; delay(3_000); shown = false }
    LaunchedEffect(panel) { if (panel == Panel.NONE) runCatching { root.requestFocus() } else cancelScrub() }
    // Otra fuente u otro capítulo: el punto elegido ya no vale.
    LaunchedEffect(ui) { if (ui !is PlayerUi.Playing) scrubMs = null }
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
                    if (!up) escapeDown = true
                    else if (escapeDown) when {
                        panel != Panel.NONE -> panel = Panel.NONE
                        scrubMs != null -> cancelScrub()
                        fullscreen -> onExitFullscreen()
                        else -> onBack()
                    }
                    if (up) escapeDown = false
                    return@onPreviewKeyEvent true
                }
                if (panel != Panel.NONE || ui !is PlayerUi.Playing || e.isMetaPressed || e.isCtrlPressed || e.isAltPressed) return@onPreviewKeyEvent false
                val down = e.type == KeyEventType.KeyDown
                when (e.key) {
                    Key.Spacebar -> { if (down) playOrPause(); true }
                    // OK del móvil cuando hace de mando.
                    Key.Enter, Key.NumPadEnter -> { if (down && bambi.desktop.input.KeyRepeat.repeatCountOf(e.nativeKeyEvent) == 0) playOrPause(); true }
                    Key.DirectionRight, Key.DirectionLeft -> {
                        val forward = e.key == Key.DirectionRight
                        if (down && session.seekThumbnails && st.durationMs > 0) {
                            scrub(scrubStepMs(bambi.desktop.input.KeyRepeat.repeatCountOf(e.nativeKeyEvent)) * if (forward) 1 else -1)
                        } else if (down) session.seekBy(if (forward) 10_000 else -10_000)
                        true
                    }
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
                detectTapGestures(onDoubleTap = { onToggleFullscreen() }, onTap = { activity++; if (panel != Panel.NONE) panel = Panel.NONE else playOrPause() })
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
        if (controlsVisible) PlayerControls(
            session, fullscreen, onToggleFullscreen, onBack, { panel = if (panel == it) Panel.NONE else it },
            Modifier.align(Alignment.BottomCenter).fillMaxSize(), hasNext = nextUp !is NextUpUi.Hidden || session.hasNext,
            scrubMs = scrubMs, onPlayPause = ::playOrPause, onJump = ::jumpTo, onSeekDirectly = { cancelScrub(); it() },
            pauseInfo = shownPauseInfo?.let { info -> { PauseInfo(pause?.title.orEmpty(), pause?.chapter, info, arrivedFrom) } },
        )
        CreditSceneCard(
            scene = creditScene,
            visible = creditSceneVisible && shownPauseInfo == null && scrubMs == null && panel == Panel.NONE,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = if (controlsVisible) 130.dp else 40.dp),
        )
        if (arrivedFrom != null && paused && shownPauseInfo == null && scrubMs == null && panel == Panel.NONE) {
            Text(
                localizedStringResource(StringsR.string.handoff_arrived, arrivedFrom),
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 24.dp, vertical = 12.dp).testTag("arrived_from"),
            )
        }
        (skip as? SkipPromptUi.Showing)?.takeIf { scrubMs == null }?.let {
            CtrlButton(it.label, session::skipSegment, Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (controlsVisible) 130.dp else 40.dp), tag = "skip_prompt")
        }
        (nextUp as? NextUpUi.Showing)?.takeIf { scrubMs == null }?.let { n ->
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
                Panel.PLAYBACK -> PlaybackPanel(
                    session,
                    onHandoff = handoff?.let {
                        {
                            panel = Panel.NONE
                            session.pause()
                            handoffOpen = true
                        }
                    },
                )
                Panel.NONE -> Unit
            }
        }
        if (handoffOpen && handoff != null) {
            HandoffPanel(viewModel = handoff, snapshot = session::snapshotForHandoff, onClose = { handoffOpen = false }, onDone = onBack)
        }
        overlay?.invoke(this)
    }
}

@Composable
private fun PlayerControls(
    session: PlayerSession, fullscreen: Boolean, onToggleFullscreen: () -> Unit, onBack: () -> Unit,
    togglePanel: (Panel) -> Unit, modifier: Modifier, hasNext: Boolean,
    /** El punto que se está eligiendo con ◀ ▶. */
    scrubMs: Long?, onPlayPause: () -> Unit, onJump: (Long) -> Unit,
    /** Un salto con el ratón deja de elegir punto y salta desde donde va el vídeo. */
    onSeekDirectly: (() -> Unit) -> Unit,
    /** En pausa: qué se está viendo, encima de la barra y en lugar del título de arriba. */
    pauseInfo: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val st by session.engine.state.collectAsState()
    val volume by session.volume.collectAsState()
    val muted by session.muted.collectAsState()
    val speed by session.speed.collectAsState()
    val previews by session.previews.collectAsState()
    var hover by remember { mutableStateOf<Float?>(null) }
    // Lo último se queda mientras se apaga: si no, los datos desaparecían de golpe.
    var lastPauseInfo by remember { mutableStateOf(pauseInfo) }
    if (pauseInfo != null) lastPauseInfo = pauseInfo
    val pauseAlpha by animateFloatAsState(if (pauseInfo != null) 1f else 0f, tween(if (pauseInfo != null) 260 else 120), label = "pauseInfo")
    if (pauseAlpha > 0f) Box(modifier.graphicsLayer { alpha = pauseAlpha }.background(PauseShade))
    Column(modifier.fillMaxSize().testTag("controls")) {
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            CtrlButton(localizedStringResource(StringsR.string.desktop_back), onBack, tag = "controls_back")
            Spacer(Modifier.width(16.dp))
            if (pauseInfo == null) Text(session.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).padding(horizontal = 28.dp, vertical = 16.dp)) {
            if (pauseAlpha > 0f) Column(Modifier.graphicsLayer { alpha = pauseAlpha }.testTag("pause_info")) { lastPauseInfo?.invoke(this) }
            if (scrubMs != null) {
                SeekStrip(previews, scrubMs, st.durationMs, onJump)
                Text(
                    localizedStringResource(StringsR.string.desktop_player_scrub_hint), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(scrubMs ?: st.positionMs), color = Color.White, fontSize = 13.sp, modifier = Modifier.width(60.dp))
                Box(Modifier.weight(1f)) {
                    BarSlider(
                        if (st.durationMs > 0) (scrubMs ?: st.positionMs).toFloat() / st.durationMs else 0f,
                        { f -> onSeekDirectly { session.seekTo((f * st.durationMs).toLong()) } },
                        Modifier.fillMaxWidth().testTag("seekbar"), onHover = { hover = it },
                    )
                    hover?.takeIf { session.seekThumbnails && scrubMs == null && st.durationMs > 0 }?.let { SeekHoverPreview(previews, (it * st.durationMs).toLong(), it) }
                }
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
                CtrlButton(localizedStringResource(if (st.paused) StringsR.string.player_play else StringsR.string.player_pause), onPlayPause, tag = "play_pause", icon = if (st.paused) { { playIcon() } } else { { pauseIcon() } })
                CtrlButton("−10 s", { onSeekDirectly { session.seekBy(-10_000) } })
                CtrlButton("+10 s", { onSeekDirectly { session.seekBy(10_000) } })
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
