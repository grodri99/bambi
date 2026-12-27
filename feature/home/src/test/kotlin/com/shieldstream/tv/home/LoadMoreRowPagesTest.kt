package com.shieldstream.tv.home

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoadMoreRowPagesTest {
    private val next = HashMap<String, Int>()
    private val extra = MutableStateFlow<Map<String, List<CatalogItem>>>(emptyMap())
    private fun items(from: Int, count: Int) = List(count) {
        CatalogItem("${from + it}", null, MediaType.MOVIE, "", "", null, null, null, null)
    }

    @Test
    fun `a page with everything filtered out is not the end`() = runTest {
        loadMoreRowPages("row", 2, emptySet(), next, extra) { page -> if (page < 4) emptyList() else items(100, 20) }
        assertEquals(20, extra.value["row"]?.size)
        assertEquals(5, next["row"])
    }

    @Test
    fun `it stops when there are no more pages`() = runTest {
        var calls = 0
        loadMoreRowPages("row", 2, emptySet(), next, extra) { calls++; null }
        assertEquals(1, calls)
    }

    @Test
    fun `a network failure is retried`() = runTest {
        var calls = 0
        loadMoreRowPages("row", 2, emptySet(), next, extra) { if (++calls < 3) error("sin red") else items(1, 20) }
        assertEquals(20, extra.value["row"]?.size)
    }
}
