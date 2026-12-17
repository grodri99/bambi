package bambi.desktop.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
import com.shieldstream.tv.strings.DesktopTexts
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PlayerScreenTest {
    private val min = 60_000L

    private class Rig(val sources: List<StreamSource> = listOf(source("a")), results: Map<String, ResolveState> = emptyMap()) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val engine = FakeEngine()
        val holder = SelectedContentHolder().also { it.playQueue(sources, "Serie 1x01", "k", media = PlaybackMedia(MediaType.TV, "tt1", "Serie", null, 2020, 1, 1)) }
        val session = PlayerSession({ engine }, { s -> flowOf(results[s.id] ?: ResolveState.Ready("u")) }, holder, FakeProgress(), FakeTrakt(),
            FakeSegments(), FakeMemory(), DesktopTexts(), PlayerOptions(), scope)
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
