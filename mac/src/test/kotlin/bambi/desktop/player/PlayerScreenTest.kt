package bambi.desktop.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
import com.shieldstream.tv.strings.DesktopTexts
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import com.shieldstream.tv.player.HandoffViewModel
import com.shieldstream.tv.player.PauseInfoViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PlayerScreenTest {
    private val min = 60_000L

    private class Rig(val sources: List<StreamSource> = listOf(source("a")), key: String = "k", results: Map<String, ResolveState> = emptyMap(), thumbnails: Boolean = false) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeEngine()
        val holder = SelectedContentHolder().also { it.playQueue(sources, "Serie 1x01", key, media = PlaybackMedia(MediaType.TV, "tt1", "Serie", null, 2020, 1, 1)) }
        val session = PlayerSession({ engine }, { s -> flowOf(results[s.id] ?: ResolveState.Ready("u")) }, holder, FakeProgress(), FakeTrakt(),
            FakeSegments(), FakeMemory(), DesktopTexts(), PlayerOptions(thumbnailer = if (thumbnails) { url -> FakeThumbnailer(url) } else null), scope)
        var back = 0; var toggles = 0; var exits = 0
        var fullscreen by androidx.compose.runtime.mutableStateOf(false)
        fun playing(pos: Long = 100_000, dur: Long = 100 * 60_000L) = engine.playing(pos, dur)
    }

    private fun ComposeUiTest.show(r: Rig, fullscreen: Boolean = false) {
        r.fullscreen = fullscreen
        setContent {
            PlayerScreen(r.session, r.fullscreen, onToggleFullscreen = { r.toggles++ }, onExitFullscreen = { r.exits++ }, onBack = { r.back++ })
        }
        r.session.start()
        r.playing()
        waitForIdle()
    }

    @Test fun space_toggles_pause() = runDesktopComposeUiTest {
        val r = Rig(); show(r)
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.Spacebar) }
        assertEquals(listOf(true), r.engine.pauses)
    }

    @Test fun arrows_seek_ten_seconds() = runDesktopComposeUiTest {
        val r = Rig(); show(r)
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals(listOf(110_000L, 100_000L), r.engine.seeks)
    }

    @Test fun with_thumbnails_arrows_choose_and_enter_jumps() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(thumbnails = true); show(r)
        val root = onNodeWithTag("player_root")
        root.performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }
        waitForIdle()
        assertTrue(r.engine.state.value.paused); assertTrue(r.engine.seeks.isEmpty())
        onNodeWithTag("seek_strip").assertExists()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("seek_image").fetchSemanticsNodes().size == 5 }
        root.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(listOf(120_000L), r.engine.seeks); assertFalse(r.engine.state.value.paused)
        onAllNodesWithTag("seek_strip").assertCountEquals(0)
    }

    @Test fun escape_while_choosing_goes_back_to_where_it_was() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(thumbnails = true); show(r)
        val root = onNodeWithTag("player_root")
        root.performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.Escape) }
        waitForIdle()
        assertTrue(r.engine.seeks.isEmpty()); assertFalse(r.engine.state.value.paused); assertEquals(0, r.back)
        // Si ya estaba en pausa, en pausa se queda.
        r.engine.setPaused(true); waitForIdle()
        root.performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.Escape) }
        waitForIdle()
        assertTrue(r.engine.state.value.paused); assertEquals(0, r.back)
        root.performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, r.back)
    }

    @Test fun a_click_on_a_thumbnail_jumps_there() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(thumbnails = true); show(r)
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag("seek_card_1").performClick(); waitForIdle()
        assertEquals(listOf(120_000L), r.engine.seeks); assertFalse(r.engine.state.value.paused)
    }

    @Test fun mouse_over_the_bar_shows_that_moment_without_touching_the_video() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(thumbnails = true); show(r)
        val bar = onNodeWithTag("seekbar")
        bar.performMouseInput { moveTo(Offset(width / 2f, height / 2f)) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("seek_image").fetchSemanticsNodes().size == 1 }
        onNodeWithTag("seek_time").assertTextEquals("50:00")
        assertTrue(r.engine.seeks.isEmpty()); assertTrue(r.engine.pauses.isEmpty())
        // En los extremos no se sale de la pantalla.
        bar.performMouseInput { moveTo(Offset(1f, height / 2f)) }; waitForIdle()
        assertTrue(onNodeWithTag("seek_hover").getBoundsInRoot().left >= onNodeWithTag("seekbar").getBoundsInRoot().left)
        onRoot().performMouseInput { moveTo(Offset(600f, 200f)) }; waitForIdle()
        onAllNodesWithTag("seek_hover").assertCountEquals(0)
    }

    @Test fun without_thumbnails_the_mouse_shows_nothing() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(); show(r)
        onNodeWithTag("seekbar").performMouseInput { moveTo(Offset(width / 2f, height / 2f)) }; waitForIdle()
        onAllNodesWithTag("seek_hover").assertCountEquals(0)
    }

    @Test fun click_on_bar_seeks() = runDesktopComposeUiTest {
        val r = Rig(); show(r)
        onNodeWithTag("seekbar").performMouseInput { click(Offset(width / 2f, height / 2f)) }
        val target = r.engine.seeks.single()
        assertTrue(kotlin.math.abs(target - 50 * min) <= 60_000, "seek a $target")
    }

    @Test fun controls_hide_after_three_seconds() = runDesktopComposeUiTest {
        val r = Rig(); show(r)
        onNodeWithTag("controls").assertExists()
        mainClock.advanceTimeBy(2_000); waitForIdle()
        onNodeWithTag("controls").assertExists()
        mainClock.advanceTimeBy(1_200); waitForIdle()
        onNodeWithTag("controls").assertDoesNotExist()
    }

    @Test fun escape_leaves_fullscreen_then_player() = runDesktopComposeUiTest {
        val r = Rig(); show(r, fullscreen = true)
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, r.exits); assertEquals(0, r.back)
        r.fullscreen = false; waitForIdle()
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, r.exits); assertEquals(1, r.back)
    }

    private class FakeNearby : NearbyTvs {
        override val ownName = MutableStateFlow("Mac")
        override val tvs = MutableStateFlow(listOf(NearbyTv("1", "Salón", NearbyTv.State.FREE)))
        val sent = mutableListOf<Handoff>()
        var busy = false
        override fun look() = Unit
        override fun stopLooking() = Unit
        override suspend fun send(tv: NearbyTv, handoff: Handoff) = HandoffResult.SENT.also { sent += handoff }
        override fun leaveWaiting(handoff: Handoff) = Unit
        override val incoming = MutableStateFlow<Handoff?>(null)
        override val waiting = MutableStateFlow<Handoff?>(null)
        override fun opened() = Unit
        override fun answerWaiting(accept: Boolean) = Unit
        override fun setWatching(watching: Boolean) { busy = watching }
        override fun setVisible(visible: Boolean) = Unit
    }

    /** Solo lo que leen la pausa y el panel de pasar a otra tele. */
    private val settings = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SettingsRepository::class.java)) { _, m, _ ->
        when (m.name) {
            "getExtras" -> flowOf(ExtraPrefs())
            "getCurrentExtras" -> ExtraPrefs()
            else -> error("no se esperaba ${m.name}")
        }
    } as SettingsRepository

    private fun ComposeUiTest.showWithExtras(r: Rig, nearby: FakeNearby) {
        val catalog = bambi.desktop.testing.FakeCatalog()
        val owner = object : androidx.lifecycle.LifecycleOwner {
            override val lifecycle = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).also { it.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        }
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides owner) { PlayerScreen(
                r.session, false, {}, {}, { r.back++ },
                pause = androidx.compose.runtime.remember { PauseInfoViewModel(r.holder, catalog, settings) },
                handoff = androidx.compose.runtime.remember { HandoffViewModel(r.holder, nearby, catalog, settings) },
            ) }
        }
        r.session.start(); r.playing(); waitForIdle()
    }

    @Test fun handoff_panel_pauses_takes_its_own_keys_and_sends() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(key = "tv:20:1:1"); val nearby = FakeNearby(); showWithExtras(r, nearby)
        assertTrue(nearby.busy)
        fun open() {
            onRoot().performMouseInput { moveTo(Offset(300f, 300f)); moveTo(Offset(310f, 300f)) }
            waitForIdle()
            onNodeWithTag("open_playback").performClick(); waitForIdle()
            onNodeWithTag("open_handoff").performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Salón").fetchSemanticsNodes().isNotEmpty() }
        }
        open()
        assertEquals(true, r.engine.pauses.last())
        // Esc cierra el panel al pulsarla; al soltarla ya está el vídeo delante y no debe sacar de él.
        val seeks = r.engine.seeks.size
        onNode(isFocused() and hasAnyAncestor(isDialog())).performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionUp); pressKey(Key.Escape) }
        waitForIdle()
        onAllNodesWithText("Salón").assertCountEquals(0)
        assertEquals(0, r.back)
        assertEquals(seeks, r.engine.seeks.size)
        open()
        onNodeWithText("Salón").performClick()
        waitUntil(timeoutMillis = 6_000) { r.back == 1 }
        assertEquals("tv:20:1:1", nearby.sent.single().progressKey)
        assertEquals(100_000L, nearby.sent.single().positionMs)
    }

    @Test fun pause_shows_what_is_playing_after_a_moment() = runDesktopComposeUiTest(1280, 720) {
        val r = Rig(key = "tv:20:1:1"); showWithExtras(r, FakeNearby())
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.Spacebar) }
        mainClock.advanceTimeBy(300); waitForIdle()
        onAllNodesWithTag("pause_info").assertCountEquals(0)
        mainClock.advanceTimeBy(1_000); waitForIdle()
        onNodeWithTag("pause_info").assertExists()
        onNodeWithText("Resumen inventado", substring = true).assertExists()
        onNodeWithTag("player_root").performKeyInput { pressKey(Key.Spacebar) }
        mainClock.advanceTimeBy(500); waitForIdle()
        onAllNodesWithTag("pause_info").assertCountEquals(0)
    }

    @Test fun error_shows_message_and_back() = runDesktopComposeUiTest {
        val r = Rig(results = mapOf("a" to ResolveState.Failed("sin enlace")))
        setContent { PlayerScreen(r.session, false, { }, { }, { r.back++ }) }
        r.session.start(); waitForIdle()
        onNodeWithTag("error_message").assertExists()
        onNodeWithTag("error_back").performClick()
        assertEquals(1, r.back)
    }

    @Test fun keep_awake_runs_only_while_playing_and_stops_its_own_process() {
        val started = mutableListOf<List<String>>(); var closed = 0
        val k = KeepAwake(pid = 42, launch = { started += it; AutoCloseable { closed++ } })
        k.set(true); k.set(true)
        assertEquals(listOf(listOf("/usr/bin/caffeinate", "-d", "-w", "42")), started)
        k.set(false); assertEquals(1, closed)
        k.set(false); k.stop(); assertEquals(1, closed)
    }
}
