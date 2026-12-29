package com.shieldstream.tv.details

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.AppSkin
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.ui.theme.AppColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Fuentes: por dónde pasa el foco mientras los buscadores van contestando. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-mdpi")
class SourcesPanelTest {
    private val composeRule = createComposeRule()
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

    private lateinit var previousLanguage: AppLanguage

    @Before
    fun setUp() {
        previousLanguage = Lang.current
        Lang.current = AppLanguage.EN
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @After
    fun tearDown() {
        Lang.current = previousLanguage
        AppColors.applySkin(AppSkin.BAMBI)
    }

    private var sources by mutableStateOf<SourcesState>(SourcesState.Loading)
    private var pick by mutableStateOf<StreamSource?>(null)
    private var broken by mutableStateOf(emptySet<String>())
    private val picked = mutableListOf<String>()

    private fun source(id: String, provider: String = "Torrentio", hash: String = id) = StreamSource(
        id = id,
        title = "File $id",
        infoHash = hash,
        fileIdx = null,
        magnet = "",
        quality = Quality.UHD_2160,
        hdrType = HdrType.SDR,
        sizeBytes = 0L,
        seeders = null,
        isCached = true,
        provider = provider,
    )

    private fun show() {
        val item = CatalogItem("7", "tt7", MediaType.MOVIE, "Movie", "", null, null, 2021, null)
        composeRule.setContent {
            Box(Modifier.size(960.dp, 540.dp)) {
                SourcesPanel(
                    state = DetailsUiState.Content(details = CatalogDetails(item = item), sources = sources, brokenSources = broken),
                    onPick = { picked += it.id },
                    isBlocked = { false },
                    onToggleSpanishOnly = {},
                    onMarkBroken = { broken = broken + it.id },
                    autoPick = pick,
                )
            }
        }
        settle()
    }

    private fun settle() {
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private fun press(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun assertFocused(text: String) = composeRule.onNode(isFocused()).assertTextContains(text, substring = true)

    @Test
    fun `focus waits in the menu and then stays on the first source while more arrive`() {
        show()
        assertFocused("All")
        sources = SourcesState.Ready(listOf(source("a"), source("b")), pending = setOf("Peerflix"))
        settle()
        assertFocused("File a")
        pick = source("c", "Peerflix")
        sources = SourcesState.Ready(listOf(source("c", "Peerflix"), source("a"), source("b")))
        settle()
        assertFocused("File c")
        press(Key.DirectionCenter)
        assertEquals(listOf("c"), picked)
    }

    @Test
    fun `once the remote is used the list never moves the focus`() {
        sources = SourcesState.Ready(listOf(source("a"), source("b", hash = "same")), pending = setOf("Peerflix"))
        show()
        press(Key.DirectionDown)
        assertFocused("File b")
        // Otro buscador trae el mismo torrent y una mejor: la fila enfocada es la misma.
        sources = SourcesState.Ready(listOf(source("z", "Peerflix"), source("b2", "Peerflix", hash = "same"), source("a"), source("b", hash = "same")))
        settle()
        assertFocused("File b2")
    }

    @Test
    fun `up and down stop at the ends of the list`() {
        sources = SourcesState.Ready(listOf(source("a"), source("b")))
        show()
        press(Key.DirectionUp)
        assertFocused("File a")
        repeat(3) { press(Key.DirectionDown) }
        assertFocused("File b")
        press(Key.DirectionCenter)
        assertEquals(listOf("b"), picked)
    }

    @Test
    fun `each finder shows its own and left returns to its entry`() {
        sources = SourcesState.Ready(listOf(source("a"), source("n", "Peerflix")))
        show()
        press(Key.DirectionLeft)
        assertFocused("All")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        assertFocused("Peerflix")
        press(Key.DirectionRight)
        assertFocused("File n")
        press(Key.DirectionLeft)
        assertFocused("Peerflix")
    }

    @Test
    fun `discarding a source leaves the focus on the one that takes its place`() {
        sources = SourcesState.Ready(listOf(source("a"), source("b"), source("c")))
        show()
        press(Key.DirectionDown)
        composeRule.onNode(isFocused()).performSemanticsAction(SemanticsActions.OnLongClick)
        settle()
        composeRule.onNodeWithText("Mark source as broken").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertFocused("File c")
    }

    @Test
    fun `the classic theme keeps each finder folded and opens it with OK`() {
        AppColors.applySkin(AppSkin.CLASSIC)
        pick = source("a")
        // El mismo buscador repite una: no puede tumbar la lista.
        sources = SourcesState.Ready(listOf(source("a"), source("n", "Peerflix"), source("n", "Peerflix")))
        show()
        assertFocused("File a")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        assertFocused("Peerflix")
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        assertFocused("File n")
        press(Key.DirectionCenter)
        assertEquals(listOf("n"), picked)
    }

    @Test
    fun `the classic theme waits with the focus on its button until there are sources`() {
        AppColors.applySkin(AppSkin.CLASSIC)
        show()
        assertFocused("Spanish only")
        sources = SourcesState.Ready(listOf(source("a")))
        settle()
        assertFocused("Torrentio")
    }
}
