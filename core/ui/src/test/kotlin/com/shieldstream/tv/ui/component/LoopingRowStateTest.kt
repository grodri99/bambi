package com.shieldstream.tv.ui.component

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

/** Catálogo infinito (#41): al llegar la página siguiente, la fila tiene que seguir donde estaba. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoopingRowStateTest {
    private val composeRule = createComposeRule()
    private val registerActivity = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val context = ApplicationProvider.getApplicationContext<android.content.Context>()
                shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(composeRule)

    @Test
    fun `loading the next page keeps the row where it was`() {
        var count by mutableIntStateOf(40)
        lateinit var state: LazyListState
        composeRule.setContent {
            state = rememberLoopingRowState(count, loop = false)
            LazyRow(state = state, modifier = Modifier.width(400.dp)) {
                loopingItems(List(count) { it }, loop = false) { _, _, _ -> Box(Modifier.size(100.dp)) }
            }
        }
        composeRule.runOnIdle { runBlocking { state.scrollToItem(30) } }
        composeRule.runOnIdle { assertEquals(30, state.firstVisibleItemIndex) }
        val before = state

        composeRule.runOnIdle { count = 60 }

        composeRule.runOnIdle {
            assertTrue("la fila perdió su estado", before === state)
            assertEquals(30, state.firstVisibleItemIndex)
        }
    }
}
