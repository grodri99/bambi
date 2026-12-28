package com.shieldstream.tv.settings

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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-mdpi")
class SettingsPanesTest {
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
        // Una tele se maneja con mando: en modo táctil lo pulsable no coge el foco.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @After
    fun tearDown() {
        Lang.current = previousLanguage
    }

    private var exits = 0
    private var covered by mutableStateOf(false)
    private val toggled = mutableListOf<String>()

    private fun section(name: String) = SettingsSection(
        title = name,
        entries = listOf(SettingsEntry("g", "$name group", null)) + (1..3).map { i ->
            SettingsEntry("$i", null) {
                SwitchSetting("$name $i", help = "Help for $name $i", checked = false, onChange = { toggled += "$name $i" })
            }
        },
    )

    private fun show() {
        composeRule.setContent {
            Box(Modifier.size(960.dp, 540.dp).testTag("root")) {
                SettingsPanes(listOf(section("Alpha"), section("Beta")), covered = covered, onBack = { exits++ })
            }
        }
        settle()
    }

    private fun press(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun settle() {
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    /** Lo enfocado, por su texto: con filas pulsables, el texto cuelga del nodo con el foco. */
    private fun assertFocused(text: String) = composeRule.onNodeWithText(text).assertIsFocused()

    @Test
    fun `moving through the menu shows each section and right enters its first setting`() {
        show()
        composeRule.onNodeWithText("Alpha 1").assertIsDisplayed()
        press(Key.DirectionDown)
        composeRule.onNodeWithText("Beta 1").assertIsDisplayed()
        press(Key.DirectionRight)
        assertFocused("Beta 1")
        composeRule.onNodeWithText("Help for Beta 1").assertIsDisplayed()
        press(Key.DirectionDown)
        composeRule.onNodeWithText("Help for Beta 2").assertIsDisplayed()
        press(Key.DirectionCenter)
        assertEquals(listOf("Beta 2"), toggled)
    }

    @Test
    fun `left and back return to the open section and only then back leaves settings`() {
        show()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        // En la sección abierta, no en la que quede a la misma altura; y a la vuelta, en el mismo ajuste.
        press(Key.DirectionRight)
        assertFocused("Beta 3")
        press(Key.Back)
        assertEquals(0, exits)
        composeRule.onNodeWithText("Beta 1").assertIsDisplayed()
        press(Key.Back)
        assertEquals(1, exits)
    }

    @Test
    fun `closing the key editor returns to the same setting`() {
        show()
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        composeRule.runOnIdle { covered = true }
        settle()
        composeRule.runOnIdle { covered = false }
        settle()
        assertFocused("Alpha 2")
    }

    @Test
    fun `a long service error is shown whole below without squeezing its row`() {
        val error = "AllDebrid isn't available right now (according to Torrentio). Try again later."
        val broken = SettingsSection(
            "Services",
            listOf(
                SettingsEntry("key", null) {
                    ServiceSetting(ServiceUi(ApiService.ALLDEBRID, maskedKey = "••••", status = ServiceStatus.Bad(error)), onClick = {})
                },
            ),
        )
        composeRule.setContent {
            Box(Modifier.size(960.dp, 540.dp)) { SettingsPanes(listOf(broken), covered = false, onBack = {}) }
        }
        settle()
        press(Key.DirectionRight)
        composeRule.onNodeWithText("Not working", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(error, substring = true).assertIsDisplayed()
        val title = composeRule.onNodeWithText("AllDebrid", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(title.size.height < 40)
    }
}
