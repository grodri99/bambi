package bambi.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AmbientTest {
    @AfterTest fun reset() { AmbientGate.dismiss = null }

    private fun ComposeUiTest.shown() = onAllNodesWithTag("ambient").fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.overlay(limitMs: Long, allowed: Boolean = true) = setContent {
        AmbientOverlay(limitMs, allowed, checkEveryMs = 50) { Box(Modifier.size(10.dp).testTag("ambient")) }
    }

    /** El tiempo sin tocar nada es real; el de Compose, de mentira: se avanzan los dos. */
    private fun ComposeUiTest.idle() { waitForIdle(); Thread.sleep(150); mainClock.advanceTimeBy(200); waitForIdle() }

    @Test fun appears_when_idle_and_the_first_key_only_hides_it() = runDesktopComposeUiTest(200, 200) {
        overlay(100); idle()
        assertTrue(shown())
        assertTrue(AmbientGate.onKey(released = false), "la pulsación no debe llegar a la pantalla")
        waitForIdle(); assertTrue(shown())
        assertTrue(AmbientGate.onKey(released = true))
        waitForIdle(); assertFalse(shown())
        assertFalse(AmbientGate.onKey(released = false), "la siguiente tecla ya funciona")
    }

    @Test fun never_appears_when_off_or_not_allowed() = runDesktopComposeUiTest(200, 200) {
        overlay(0); idle(); assertFalse(shown())
    }

    @Test fun not_allowed_screens_stay_visible() = runDesktopComposeUiTest(200, 200) {
        overlay(100, allowed = false); idle(); assertFalse(shown())
    }

    @Test fun foreign_trailers_open_with_subtitles() {
        assertEquals("https://www.youtube.com/watch?v=abc", trailerUrl("abc", foreign = false))
        assertTrue("cc_load_policy=1" in trailerUrl("abc", foreign = true))
    }
}
