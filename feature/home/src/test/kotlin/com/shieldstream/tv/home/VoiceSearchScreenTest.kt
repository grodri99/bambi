package com.shieldstream.tv.home

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.RequestRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.strings.Texts
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/**
 * Cableado de la búsqueda por voz en la pantalla, sin TV: el micrófono solo se compone si hay
 * reconocedor, al pulsarlo se lanza RecognizerIntent y el resultado se escribe en el campo y
 * se manda a buscar. Cancelar o un transcrito vacío no tocan la búsqueda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
class VoiceSearchScreenTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val registerActivity = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val context = ApplicationProvider.getApplicationContext<Context>()
                // Con el permiso de micrófono ya dado, el botón abre el reconocedor directamente.
                shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
                shadowOf(context.packageManager).addActivityIfNotPresent(
                    ComponentName(context, ComponentActivity::class.java),
                )
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(composeRule)

    private lateinit var previousLanguage: AppLanguage
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        previousLanguage = Lang.current
        Lang.current = AppLanguage.ES

        val catalog = mockk<CatalogRepository>(relaxed = true)
        coEvery { catalog.trending() } returns emptyList()
        val settings = mockk<SettingsRepository> {
            every { searchQwerty } returns MutableStateFlow(false)
        }
        viewModel = SearchViewModel(
            catalogRepository = catalog,
            settings = settings,
            texts = mockk<Texts>(relaxed = true),
            requests = mockk<RequestRepository>(relaxed = true),
        )
    }

    @After
    fun tearDown() {
        Lang.current = previousLanguage
    }

    @Test
    fun `sin reconocedor el microfono no aparece`() {
        renderScreen()

        composeRule.onNodeWithContentDescription("Buscar por voz").assertDoesNotExist()
    }

    @Test
    fun `con reconocedor el microfono aparece y lanza la voz en el idioma de la app`() {
        context.addRecognizer()
        renderScreen()

        composeRule.onNodeWithContentDescription("Buscar por voz")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()
        composeRule.waitForIdle()

        val started = shadowOf(composeRule.activity).peekNextStartedActivityForResult().intent
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, started.action)
        assertEquals(
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            started.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL),
        )
        assertEquals("es-ES", started.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals("Buscar por voz", started.getStringExtra(RecognizerIntent.EXTRA_PROMPT))
        // La app delega la grabación en el reconocedor del sistema: no pide permisos.
        assertNull(shadowOf(composeRule.activity).lastRequestedPermission)
    }

    @Test
    fun `el transcrito rellena el campo y lanza la busqueda`() {
        context.addRecognizer()
        renderScreen()
        clickMicrophone()

        deliverResult(Activity.RESULT_OK, arrayListOf("juego de tronos"))

        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("juego de tronos")
        assertEquals("juego de tronos", viewModel.query.value)
    }

    @Test
    fun `el transcrito se recorta antes de buscar`() {
        context.addRecognizer()
        renderScreen()
        clickMicrophone()

        deliverResult(Activity.RESULT_OK, arrayListOf("  el padrino  "))

        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertTextEquals("el padrino")
        assertEquals("el padrino", viewModel.query.value)
    }

    @Test
    fun `cancelar la voz deja la busqueda como estaba`() {
        context.addRecognizer()
        renderScreen()
        clickMicrophone()

        deliverResult(Activity.RESULT_CANCELED, arrayListOf("algo"))

        composeRule.waitForIdle()
        assertEquals("", viewModel.query.value)
        composeRule.onNodeWithText("Buscar").assertIsDisplayed()
    }

    @Test
    fun `un transcrito en blanco deja la busqueda como estaba`() {
        context.addRecognizer()
        renderScreen()
        clickMicrophone()

        deliverResult(Activity.RESULT_OK, arrayListOf("   "))

        composeRule.waitForIdle()
        assertEquals("", viewModel.query.value)
        composeRule.onNodeWithText("Buscar").assertIsDisplayed()
    }

    private fun renderScreen() {
        composeRule.setContent {
            SearchScreen(onItemClick = {}, viewModel = viewModel)
        }
        composeRule.waitForIdle()
    }

    private fun clickMicrophone() {
        composeRule.onNodeWithContentDescription("Buscar por voz").performClick()
        composeRule.waitForIdle()
    }

    private fun deliverResult(resultCode: Int, results: List<String>) {
        val request = shadowOf(composeRule.activity).peekNextStartedActivityForResult()
        val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, ArrayList(results))
        shadowOf(composeRule.activity).receiveResult(request.intent, resultCode, data)
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun Context.addRecognizer() {
        shadowOf(packageManager).setResolveInfosForIntent(
            speechRecognizerIntent(),
            listOf(
                ResolveInfo().apply {
                    activityInfo = ActivityInfo().apply {
                        packageName = "com.example.recognizer"
                        name = "com.example.recognizer.SpeechActivity"
                    }
                }
            ),
        )
    }
}
