package bambi.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import bambi.desktop.testing.DemoHarness
import bambi.desktop.input.TabRequests
import com.shieldstream.tv.home.BackAction
import com.shieldstream.tv.home.backAction
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.ui.component.TopTab
import kotlin.test.Test
import kotlin.test.assertEquals

/** Foco y «volver» en Inicio con las reglas de la 1.0.12. */
@OptIn(ExperimentalTestApi::class)
class NewScreensTest {
    private fun ComposeUiTest.settle(ms: Long = 1_500) { waitForIdle(); Thread.sleep(300); mainClock.advanceTimeBy(ms); waitForIdle() }

    private fun ComposeUiTest.until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "no llegó: $what" }
            waitForIdle(); Thread.sleep(50); mainClock.advanceTimeBy(100)
        }
    }

    @Test fun back_goes_to_the_menu_before_asking_to_exit() {
        assertEquals(BackAction.GO_TO_MENU, backAction(exitOpen = false, categoryOpen = false, topBarFocused = false, anyFocus = true))
        assertEquals(BackAction.ASK_EXIT, backAction(exitOpen = false, categoryOpen = false, topBarFocused = true, anyFocus = true))
        assertEquals(BackAction.ASK_EXIT, backAction(exitOpen = false, categoryOpen = false, topBarFocused = false, anyFocus = false))
        assertEquals(BackAction.CLOSE_CATEGORY, backAction(exitOpen = false, categoryOpen = true, topBarFocused = false, anyFocus = true))
        assertEquals(BackAction.CLOSE_EXIT, backAction(exitOpen = true, categoryOpen = true, topBarFocused = true, anyFocus = true))
    }

    /** El rescate de foco de Inicio (0,9 s sin nada enfocado) no puede quitárselo a un menú abierto encima. */
    @Test fun an_open_row_menu_keeps_the_focus() = DemoHarness.run(DemoHarness.demoKeys) { nav, graph ->
        waitForIdle()
        graph.myList().add(MediaType.MOVIE, "1")
        runOnUiThread { nav.navigate("main") }
        settle()
        runOnUiThread { TabRequests.request(TopTab.MY_LIST) }
        until("Mi lista") { onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)).fetchSemanticsNodes().isNotEmpty() }
        settle()
        onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)).onFirst().performMouseInput { rightClick() }
        until("menú de la fila") { onAllNodesWithText("Cancelar").fetchSemanticsNodes().isNotEmpty() }
        settle(3_000)
        val focused = onNode(isFocused()).fetchSemanticsNode().boundsInRoot.top
        assertEquals(onNodeWithText("Cancelar").fetchSemanticsNode().boundsInRoot.top, focused, 12f, "el foco sigue en el menú")
        runOnUiThread { onRoot().performKeyInput { pressKey(Key.Escape) } }
        settle(400)
        onAllNodesWithText("Cancelar").assertCountEquals(0)
        assertEquals("main", nav.currentDestination?.route)
        onNode(isFocused()).assertExists()
    }

    @Test fun what_to_watch_works_with_the_arrows() = DemoHarness.run(DemoHarness.demoKeys) { nav, _ ->
        waitForIdle()
        runOnUiThread { nav.navigate("main") }; settle()
        runOnUiThread { nav.navigate("what_to_watch") }; settle()
        until("algo enfocado") { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        val seen = mutableListOf<String>()
        repeat(4) {
            seen += onNode(isFocused()).fetchSemanticsNode().boundsInRoot.top.toInt().toString()
            onRoot().performKeyInput { pressKey(Key.DirectionDown) }; settle(400)
        }
        assertEquals(4, seen.distinct().size, "↓ debe recorrer las tres filas y las carátulas: $seen")
    }

    @Test fun year_pages_move_with_the_arrows() = DemoHarness.run(DemoHarness.demoKeys) { nav, _ ->
        waitForIdle()
        runOnUiThread { nav.navigate("main") }; settle()
        mainClock.autoAdvance = false // las páginas también pasan solas
        runOnUiThread { nav.navigate("year") }
        fun tick() = repeat(8) { mainClock.advanceTimeBy(100); Thread.sleep(30) }
        fun hours() = onAllNodesWithText("horas", substring = true, ignoreCase = true).fetchSemanticsNodes().size
        tick()
        assertEquals(0, hours())
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; tick()
        assertEquals(1, hours())
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; tick()
        assertEquals(0, hours())
    }

    @Test fun year_and_what_to_watch_open_and_go_back() = DemoHarness.run(DemoHarness.demoKeys) { nav, _ ->
        waitForIdle()
        runOnUiThread { nav.navigate("main") }; settle()
        for (route in listOf("what_to_watch", "year")) {
            runOnUiThread { nav.navigate(route) }; settle()
            assertEquals(route, nav.currentDestination?.route)
            runOnUiThread { onRoot().performKeyInput { pressKey(Key.Escape) } }; settle()
            assertEquals("main", nav.currentDestination?.route, "Esc en $route")
        }
    }
}
