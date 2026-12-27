package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryRowIdTest {
    @Test
    fun `category row ids round trip`() {
        Category.entries.forEach { category ->
            assertEquals(category to 3, parseCategoryRowId(categoryRowId(category, 3)))
        }
    }

    @Test
    fun `home and unknown rows are not category rows`() {
        assertNull(parseCategoryRowId("m_popular"))
        assertNull(parseCategoryRowId("cat_NOPE_1"))
        assertNull(parseCategoryRowId("cat_YEARS_x"))
    }
}
