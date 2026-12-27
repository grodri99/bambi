package com.shieldstream.tv.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shieldstream.tv.model.TitleFacts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TitleFactsCacheTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val facts = TitleFacts(ageRating = "16+", duration = "2 h", genres = listOf("Drama"), logoUrl = "https://x/logo.png")

    @After
    fun clean() {
        File(context.filesDir, "home_cache").deleteRecursively()
    }

    @Test
    fun `facts survive a restart and expire`() = runTest {
        var now = 1_000L
        TitleFactsCache(context, this) { now }.put("MOVIE_1:es", facts)
        advanceUntilIdle()

        assertEquals(facts, TitleFactsCache(context, this) { now }.get("MOVIE_1:es"))
        now += 15L * 24 * 60 * 60 * 1000
        assertNull(TitleFactsCache(context, this) { now }.get("MOVIE_1:es"))
        assertEquals(facts, TitleFactsCache(context, this) { now }.get("MOVIE_1:es", expired = true)) // Sin red.
    }

    @Test
    fun `a broken file is the same as nothing`() = runTest {
        File(context.filesDir, "home_cache").mkdirs()
        File(context.filesDir, "home_cache/title_facts.json").writeText("{\"items\":{\"a\":")
        assertNull(TitleFactsCache(context, this).get("a"))
    }
}
