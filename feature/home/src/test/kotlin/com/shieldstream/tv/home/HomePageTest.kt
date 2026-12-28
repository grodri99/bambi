package com.shieldstream.tv.home

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.TitleFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** El Inicio en una sola página: por dónde pasa el foco con el mando. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class HomePageTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val registerActivity = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val context = ApplicationProvider.getApplicationContext<Context>()
                shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(composeRule)

    private val played = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private var topBarFocusRequests = 0

    @Test
    fun `down goes through hero, rows and categories and back up`() {
        show(rows = List(5) { row("r$it", 10) })

        press(Key.DirectionDown)
        assertFocused("R0 0")
        press(Key.DirectionRight)
        assertFocused("R0 1")
        press(Key.DirectionDown)
        assertFocused("R1 0")
        press(Key.DirectionUp)
        assertFocused("R0 1") // Vuelve a la carátula en la que se quedó.
        repeat(3) { press(Key.DirectionDown) }
        composeRule.onNode(isFocused()).assertExists() // Categorías, tras la tercera fila.
        press(Key.DirectionDown)
        assertFocused("R3 0")
        press(Key.DirectionDown)
        assertFocused("R4 0")
        press(Key.DirectionDown) // No hay más: se queda.
        assertFocused("R4 0")
    }

    @Test
    fun `hero buttons play or open and up from the hero reaches the menu`() {
        show(rows = listOf(row("r0", 10)))

        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("Portada A"), played)
        assertEquals(listOf("Portada A"), opened)
        press(Key.DirectionUp)
        assertEquals(1, topBarFocusRequests)
    }

    @Test
    fun `short rows also stop every card under the frame`() {
        show(rows = listOf(row("r0", 3, RowStyle.CONTINUE), row("r1", 10, RowStyle.TOP10)))

        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertFocused("R0 2")
        val left = composeRule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot.left
        assertEquals(80f, left, 2f) // 40 dp: donde está quieto el marco.
        press(Key.DirectionRight)
        assertFocused("R0 2")
        press(Key.DirectionDown)
        assertFocused("R1 0")
    }

    @Test
    fun `left on the first card and back never leave the page`() {
        show(rows = listOf(row("r0", 3), row("r1", 3), row("r2", 3)))

        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        assertFocused("R0 0")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.Back) // De cualquier fila, a la portada; de la portada, al menú.
        assertEquals(0, topBarFocusRequests)
        press(Key.DirectionCenter)
        assertEquals(listOf("Portada A"), played)
        press(Key.Back)
        assertEquals(1, topBarFocusRequests)
    }

    @Test
    fun `closing a card menu gives the focus back to its card`() {
        show(rows = listOf(row("r0", 5, RowStyle.MY_LIST)))

        press(Key.DirectionDown)
        press(Key.DirectionRight)
        composeRule.onRoot().performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(900)
        }
        settle() // El menú sale con OK todavía pulsado, como con el mando.
        composeRule.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        settle()
        press(Key.DirectionCenter) // Cancelar es la primera opción.
        assertFocused("R0 1")
    }

    @Test
    fun `a row that disappears does not leave the page without focus`() {
        val rows = mutableStateOf(listOf(row("r0", 3), row("r1", 3)))
        show(rows)

        press(Key.DirectionDown)
        assertFocused("R0 0")
        rows.value = rows.value.drop(1)
        settle()
        assertFocused("R1 0") // La que ha quedado en su sitio.
    }

    @Test
    fun `focus follows its title when the row changes`() {
        val row = row("r0", 12)
        val rows = mutableStateOf(listOf(row, row("r1", 12)))
        show(rows)

        press(Key.DirectionDown)
        repeat(3) { press(Key.DirectionRight) }
        assertFocused("R0 3")
        // Se ha visto: pasa la primera.
        val reordered = row.copy(items = listOf(row.items[3]) + row.items.filterIndexed { i, _ -> i != 3 })
        rows.value = listOf(reordered, rows.value[1])
        settle()
        assertFocused("R0 3")
        press(Key.DirectionRight)
        assertFocused("R0 0")
        // Se quita: el foco pasa a la que ocupa su sitio, aunque la fila dé la vuelta con otro número de títulos.
        rows.value = listOf(reordered.copy(items = reordered.items.filter { it.title != "R0 0" }), rows.value[1])
        settle()
        assertFocused("R0 1")
        press(Key.DirectionLeft)
        assertFocused("R0 3")
    }

    @Test
    fun `a row changed from elsewhere is still on its title when going back to it`() {
        val row = row("r0", 12)
        val rows = mutableStateOf(listOf(row, row("r1", 12)))
        show(rows)

        press(Key.DirectionDown)
        repeat(2) { press(Key.DirectionRight) }
        press(Key.DirectionDown)
        rows.value = listOf(row.copy(items = row.items.drop(1)), rows.value[1])
        settle()
        assertFocused("R1 0")
        press(Key.DirectionUp)
        assertFocused("R0 2")
    }

    @Test
    fun `coming back from another screen lands on the same title even if it moved`() {
        val row = row("r0", 12)
        val rows = mutableStateOf(listOf(row, row("r1", 12)))
        val visible = mutableStateOf(true)
        show(rows, visible)

        press(Key.DirectionDown)
        repeat(4) { press(Key.DirectionRight) }
        assertFocused("R0 4")
        visible.value = false
        settle()
        rows.value = listOf(row.copy(items = listOf(row.items[4]) + row.items.filterIndexed { i, _ -> i != 4 }), rows.value[1])
        visible.value = true
        settle()
        assertFocused("R0 4")
        press(Key.DirectionRight)
        assertFocused("R0 0")
    }

    @Test
    fun `page order and hero moves`() {
        assertEquals(listOf(HERO_SECTION, "a", "b", "c", CHIPS_SECTION, "d"), pageSections(listOf("a", "b", "c", "d"), hero = true, chips = true))
        assertEquals(listOf("a"), pageSections(listOf("a"), hero = false, chips = false))

        assertEquals(0 to HeroButton.INFO, heroMove(0, HeroButton.PLAY, 1, 3))
        assertEquals(1 to HeroButton.PLAY, heroMove(0, HeroButton.INFO, 1, 3))
        assertEquals(2 to HeroButton.PLAY, heroMove(0, HeroButton.PLAY, -1, 3))
        assertEquals(0 to HeroButton.PLAY, heroMove(0, HeroButton.INFO, -1, 3))
        assertEquals(0 to HeroButton.INFO, heroMove(0, HeroButton.INFO, 1, 1))
    }

    @Test
    fun `ranks and highlights`() {
        val top = row("top", 3, RowStyle.TOP10)
        assertEquals(mapOf("MOVIE_top0" to 1, "MOVIE_top1" to 2, "MOVIE_top2" to 3), topRanks(listOf(row("a", 2), top)))

        val today = "2026-12-27"
        val item = item("x", "X")
        assertEquals(FeaturedBadge.POPULAR, highlightBadge(item, rank = 4, today))
        assertEquals(FeaturedBadge.NEW, highlightBadge(item.copy(releaseDate = "2026-12-01"), null, today))
        assertEquals(FeaturedBadge.ACCLAIMED, highlightBadge(item.copy(releaseDate = "2020-12-01", rating = 8.6f), null, today))
        assertNull(highlightBadge(item.copy(releaseDate = "2027-02-01", rating = 7f), null, today))
    }

    @Test
    fun `hero tint is dark and follows the vivid pixels`() {
        val gray = 0xFFB0B0B0.toInt()
        val red = 0xFFD01818.toInt()
        val tint = tintFromPixels(IntArray(100) { if (it < 70) gray else red })
        val r = tint shr 16 and 0xFF
        val g = tint shr 8 and 0xFF
        assertTrue("rojo dominante: $r/$g", r > g * 1.8)
        assertTrue(r <= 80)
    }

    private fun assertFocused(title: String) {
        composeRule.onNode(isFocused()).assertTextContains(title)
    }

    private fun press(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun settle() {
        // Con el reloj a mano, los cambios de estado no llegan a repintarse si no se avisa antes de avanzar.
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
    }

    private fun show(rows: List<CatalogRow>) = show(mutableStateOf(rows))

    private fun show(rows: State<List<CatalogRow>>, visible: State<Boolean> = mutableStateOf(true)) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val holder = rememberSaveableStateHolder()
            if (!visible.value) return@setContent
            holder.SaveableStateProvider("home") { HomePage(
                rows = rows.value,
                onItemClick = { opened += it.title },
                onBack = {},
                loadFacts = { TitleFacts(duration = "1 h") },
                top = HomeTop(
                    featured = listOf(FeaturedItem(item("p", "Portada A"), FeaturedBadge.NEW, null, null, null, null)),
                    categories = Category.entries.take(4),
                    trailersEnabled = false,
                    onPlay = { played += it.title },
                    onOpenCategory = {},
                    onSurprise = {},
                    onWhatToWatch = {},
                    year = null,
                    onYear = {},
                    onPlaySomething = {},
                    topBar = {},
                    focusTopBar = { topBarFocusRequests++ },
                    preferTopBarFocus = false,
                    onTopBarFocusConsumed = {},
                ),
            ) }
        }
        settle()
    }

    private fun row(id: String, size: Int, style: RowStyle = RowStyle.POSTER) =
        CatalogRow(id, id, List(size) { item("$id$it", "$id $it".uppercase()) }, style)

    private fun item(id: String, title: String) = CatalogItem(id, null, MediaType.MOVIE, title, "", null, null, 2020, null)
}
