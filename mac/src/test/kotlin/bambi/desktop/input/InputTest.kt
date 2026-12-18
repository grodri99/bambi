package bambi.desktop.input

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import bambi.desktop.testing.DemoHarness
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.TopTab
import com.shieldstream.tv.ui.component.tvClickable
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class InputTest {
    @Before fun reset() { InputMode.usingMouse = false; InputMode.textFocus = 0; GlobalKeys.actions = null; SearchTyping.target = null }

    /** Fila de 20 casillas de 120 dp en una ventana de 300 dp: la tercera asoma a medias. */
    private fun androidx.compose.ui.test.ComposeUiTest.row(focus: (Int) -> Unit): androidx.compose.foundation.lazy.LazyListState {
        lateinit var state: androidx.compose.foundation.lazy.LazyListState
        setContent {
            state = rememberLazyListState()
            val fm = androidx.compose.ui.platform.LocalFocusManager.current
            GlobalKeys.actions = GlobalKeys.Actions(back = { false }, search = {}, settings = {}, clearFocus = {}, moveFocus = { fm.moveFocus(it) })
            Box(Modifier.size(300.dp, 100.dp).inputRoot().onKeyEvent { GlobalKeys.handle(it) }) {
                ProvideMinimalScroll {
                    LazyRow(state = state, modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(List(20) { it }) { i, _ ->
                            Box(
                                Modifier.size(120.dp, 100.dp).testTag("c$i")
                                    .onFocusChanged { if (it.isFocused) focus(i) }
                                    .tvClickable {},
                            )
                        }
                    }
                }
            }
        }
        return state
    }

    @Test fun hover_focuses_without_scrolling() = runDesktopComposeUiTest(400, 300) {
        var focused = -1
        val state = row { focused = it }
        waitForIdle()
        // Se pasa el ratón por la parte visible de la tercera casilla (asoma 60 dp).
        onNodeWithTag("c2").performMouseInput { moveTo(Offset(20f, 50f)); moveTo(Offset(25f, 50f)) }
        waitForIdle()
        assertEquals(2, focused)
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
    }

    @Test fun arrow_key_focuses_and_scrolls() = runDesktopComposeUiTest(400, 300) {
        var focused = -1
        val state = row { focused = it }
        waitForIdle()
        onNodeWithTag("c0").performMouseInput { moveTo(Offset(10f, 50f)); moveTo(Offset(12f, 50f)) }
        waitForIdle()
        assertEquals(0, focused)
        repeat(3) { onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle() }
        assertEquals(3, focused)
        assertTrue(state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0, "la fila no se desplazó")
        assertEquals(false, InputMode.usingMouse)
    }

    @Test fun right_click_runs_long_click() = runDesktopComposeUiTest(400, 300) {
        var long = 0; var clicks = 0
        setContent {
            Box(Modifier.fillMaxSize().inputRoot()) {
                Box(Modifier.size(100.dp).testTag("t").tvClickable(onLongClick = { long++ }, onClick = { clicks++ }))
            }
        }
        onNodeWithTag("t").performMouseInput { rightClick() }
        waitForIdle()
        assertEquals(1, long)
        assertEquals(0, clicks)
    }

    @Test fun escape_goes_back_once() = DemoHarness.run(DemoHarness.demoKeys) { nav, _ ->
        waitForIdle()
        runOnUiThread { nav.navigate("settings") }
        waitForIdle()
        val depth = nav.currentBackStack.value.count { it.destination.route != null }
        assertEquals("settings", nav.currentDestination?.route)
        runOnUiThread { onRoot().performKeyInput { pressKey(Key.Escape) } }
        waitForIdle(); Thread.sleep(500); waitForIdle()
        assertEquals("profiles", nav.currentDestination?.route)
        assertEquals(depth - 1, nav.currentBackStack.value.count { it.destination.route != null })
    }

    @Test fun typing_in_search_updates_query() = DemoHarness.run(DemoHarness.demoKeys) { nav, _ ->
        waitForIdle()
        runOnUiThread { nav.navigate("main") }
        waitForIdle(); Thread.sleep(800)
        runOnUiThread { TabRequests.request(TopTab.SEARCH) }
        waitForIdle(); Thread.sleep(800); waitForIdle()
        // Sin pulsar antes el campo: se teclea directamente.
        onRoot().performKeyInput { pressKey(Key.D); pressKey(Key.U); pressKey(Key.N); pressKey(Key.E) }
        waitForIdle()
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).assertTextEquals("dune")
    }

    @Test fun typing_in_text_field_does_not_navigate() = runDesktopComposeUiTest(400, 300) {
        var back = 0; var cleared = 0
        GlobalKeys.actions = GlobalKeys.Actions(back = { back++; true }, search = {}, settings = {}, clearFocus = { cleared++ })
        val focus = androidx.compose.ui.focus.FocusRequester()
        setContent {
            var text by remember { mutableStateOf("") }
            Box(Modifier.fillMaxSize().inputRoot().onKeyEvent { GlobalKeys.handle(it) }) {
                bambi.desktop.input.BasicTextField(text, { text = it }, Modifier.size(200.dp, 40.dp).testTag("f").focusRequester(focus))
            }
        }
        waitForIdle()
        runOnUiThread { focus.requestFocus() }
        waitForIdle()
        onNodeWithTag("f").assertIsFocused()
        assertTrue(InputMode.textFieldFocused)
        onRoot().performKeyInput {
            pressKey(Key.DirectionLeft); pressKey(Key.DirectionRight); pressKey(Key.DirectionUp); pressKey(Key.DirectionDown)
            pressKey(Key.Escape)
        }
        waitForIdle()
        assertEquals(0, back, "Esc o las flechas dentro de un campo no deben volver")
        assertEquals(1, cleared)
    }

    @Test fun vertical_wheel_over_row_scrolls_page() = runDesktopComposeUiTest(400, 300) {
        lateinit var page: androidx.compose.foundation.lazy.LazyListState
        lateinit var row: androidx.compose.foundation.lazy.LazyListState
        setContent {
            page = rememberLazyListState(); row = rememberLazyListState()
            androidx.compose.foundation.lazy.LazyColumn(state = page, modifier = Modifier.fillMaxSize()) {
                items(20) { i ->
                    if (i == 0) LazyRow(state = row, modifier = Modifier.size(400.dp, 100.dp).testTag("row")) {
                        items(20) { Box(Modifier.size(120.dp, 100.dp)) }
                    } else Box(Modifier.size(400.dp, 100.dp))
                }
            }
        }
        waitForIdle()
        onNodeWithTag("row").performMouseInput { scroll(300f, androidx.compose.ui.test.ScrollWheel.Vertical) }
        waitForIdle()
        assertTrue(page.firstVisibleItemIndex > 0 || page.firstVisibleItemScrollOffset > 0, "la página no se desplazó")
        assertEquals(0, row.firstVisibleItemScrollOffset + row.firstVisibleItemIndex, "la fila no debe moverse")
    }
}
