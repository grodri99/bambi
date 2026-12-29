package com.shieldstream.tv.home

import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.RequestRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.strings.Texts
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Una consulta dictada entra en la misma búsqueda que la escrita: se recorta, la última
 * transcripción cancela la anterior (debounce) y una consulta demasiado corta no pide red.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelVoiceTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val catalog = mockk<CatalogRepository>(relaxed = true)
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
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

    @Test
    fun `una consulta dictada busca igual que la escrita`() = runTest {
        val movie = movie("el-padrino")
        coEvery { catalog.search("el padrino") } returns listOf(movie)
        coEvery { catalog.searchOutsideKids("el padrino") } returns emptyList()

        viewModel.setQuery("el padrino")
        advanceUntilIdle()

        assertEquals("el padrino", viewModel.query.value)
        val state = viewModel.uiState.value as SearchUiState.Results
        assertEquals("el padrino", state.query)
        assertEquals(listOf(movie.key), state.items.map { it.key })
        coVerify(exactly = 1) { catalog.search("el padrino") }
    }

    @Test
    fun `dictar otra vez antes de tiempo cancela la busqueda anterior`() = runTest {
        coEvery { catalog.search(any()) } returns emptyList()
        coEvery { catalog.searchOutsideKids(any()) } returns emptyList()

        viewModel.setQuery("juego")
        viewModel.setQuery("juego de tronos")
        advanceUntilIdle()

        coVerify(exactly = 0) { catalog.search("juego") }
        coVerify(exactly = 1) { catalog.search("juego de tronos") }
    }

    @Test
    fun `un transcrito de una sola letra no pide red y deja las sugerencias`() = runTest {
        viewModel.setQuery("a")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is SearchUiState.Suggestions)
        coVerify(exactly = 0) { catalog.search(any()) }
    }

    @Test
    fun `borrar mientras busca no deja un error`() = runTest {
        coEvery { catalog.search(any()) } coAnswers {
            kotlinx.coroutines.delay(5_000)
            emptyList()
        }
        coEvery { catalog.searchOutsideKids(any()) } returns emptyList()

        viewModel.setQuery("juego")
        advanceTimeBy(1_000)
        viewModel.setQuery("")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is SearchUiState.Suggestions)
    }

    private fun movie(id: String) = CatalogItem(
        id = id,
        imdbId = null,
        type = MediaType.MOVIE,
        title = "El padrino",
        overview = "",
        posterUrl = null,
        backdropUrl = null,
        year = 1972,
        rating = 9.2f,
    )
}
