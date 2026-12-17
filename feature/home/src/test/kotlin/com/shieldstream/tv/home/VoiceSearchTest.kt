package com.shieldstream.tv.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import androidx.test.core.app.ApplicationProvider
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Búsqueda por voz sin un TV: el micrófono solo aparece si el dispositivo resuelve
 * RecognizerIntent.ACTION_RECOGNIZE_SPEECH, el intent pide el idioma de la app y el texto
 * transcrito se convierte en consulta sin tocar nada si se cancela o no hay resultado.
 *
 * Se ejecuta en API 23 y 35: la detección usa queryIntentActivities con flags en Android 13+
 * y la variante antigua (API <= 32) en el resto, que es la que correrá en muchas cajas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23, 35])
class VoiceSearchTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var previousLanguage: AppLanguage

    @Before
    fun useSpanish() {
        previousLanguage = Lang.current
        Lang.current = AppLanguage.ES
    }

    @After
    fun restoreLanguage() {
        Lang.current = previousLanguage
    }

    // ---- ¿hay reconocedor de voz? ----

    @Test
    fun `microfono oculto si el dispositivo no resuelve RecognizerIntent`() {
        assertFalse(isVoiceSearchAvailable(context.packageManager))
    }

    @Test
    fun `microfono visible si el dispositivo resuelve RecognizerIntent`() {
        context.packageManager.addRecognizer()

        assertTrue(isVoiceSearchAvailable(context.packageManager))
    }

    @Test
    fun `un resolutor de otra accion no cuenta como reconocedor`() {
        shadowOf(context.packageManager).setResolveInfosForIntent(
            Intent(Intent.ACTION_WEB_SEARCH),
            listOf(recognizer("com.example.websearch", "com.example.websearch.WebSearchActivity")),
        )

        assertFalse(isVoiceSearchAvailable(context.packageManager))
    }

    @Test
    fun `el intent lanza RecognizerIntent con modelo de lenguaje libre`() {
        val intent = speechRecognizerIntent()

        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals(
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL),
        )
    }

    // ---- idioma ----

    @Test
    fun `el intent escucha en espanol cuando la app esta en espanol`() {
        Lang.current = AppLanguage.ES

        assertEquals(
            "es-ES",
            speechRecognizerIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE),
        )
    }

    @Test
    fun `el intent escucha en ingles cuando la app esta en ingles`() {
        Lang.current = AppLanguage.EN

        assertEquals(
            "en-US",
            speechRecognizerIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE),
        )
    }

    @Test
    fun `el idioma se puede forzar sin depender de la app`() {
        assertEquals(
            "pt-BR",
            speechRecognizerIntent(languageTag = "pt-BR").getStringExtra(RecognizerIntent.EXTRA_LANGUAGE),
        )
    }

    // ---- prompt ----

    @Test
    fun `el intent lleva el texto que se ensena sobre el dialogo`() {
        val intent = speechRecognizerIntent(prompt = "Buscar por voz")

        assertEquals("Buscar por voz", intent.getStringExtra(RecognizerIntent.EXTRA_PROMPT))
    }

    @Test
    fun `sin prompt no se anade extra`() {
        assertFalse(speechRecognizerIntent(prompt = null).hasExtra(RecognizerIntent.EXTRA_PROMPT))
        assertFalse(speechRecognizerIntent(prompt = "   ").hasExtra(RecognizerIntent.EXTRA_PROMPT))
    }

    // ---- texto transcrito -> consulta ----

    @Test
    fun `transcrito se usa como consulta`() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("juego de tronos", "juego de tronos temporada 1"),
        )

        assertEquals("juego de tronos", spokenQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun `transcrito se recorta`() {
        val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("  hola mundo  "))

        assertEquals("hola mundo", spokenQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun `se salta resultados en blanco y usa el primero con texto`() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("", "   ", "  el padrino  "),
        )

        assertEquals("el padrino", spokenQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun `el transcrito conserva acentos y mayusculas`() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("Pokémon: La Serie Española"),
        )

        assertEquals("Pokémon: La Serie Española", spokenQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun `cancelar el dialogo de voz no cambia la busqueda`() {
        val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("algo"))

        assertNull(spokenQuery(Activity.RESULT_CANCELED, data))
    }

    @Test
    fun `un codigo que no es OK no cambia la busqueda`() {
        val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("algo"))

        assertNull(spokenQuery(Activity.RESULT_FIRST_USER, data))
    }

    @Test
    fun `volver sin resultado no cambia la busqueda`() {
        assertNull(spokenQuery(Activity.RESULT_OK, null))
        assertNull(spokenQuery(Activity.RESULT_OK, Intent()))
    }

    @Test
    fun `lista de resultados vacia o solo con blancos no cambia la busqueda`() {
        val empty = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf<String>())
        val blank = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("   ", "\n\t"))

        assertNull(spokenQuery(Activity.RESULT_OK, empty))
        assertNull(spokenQuery(Activity.RESULT_OK, blank))
    }

    private fun android.content.pm.PackageManager.addRecognizer() {
        shadowOf(this).setResolveInfosForIntent(
            speechRecognizerIntent(),
            listOf(recognizer("com.example.recognizer", "com.example.recognizer.SpeechActivity")),
        )
    }

    private fun recognizer(packageName: String, name: String) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            this.packageName = packageName
            this.name = name
        }
    }
}
