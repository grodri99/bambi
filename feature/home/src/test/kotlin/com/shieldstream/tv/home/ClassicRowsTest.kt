package com.shieldstream.tv.home

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicRowsTest {
    private fun row(id: String, size: Int, skip: Int? = null) =
        CatalogRow(id, id, (0 until size).filter { it != skip }.map { CatalogItem("$id$it", null, MediaType.MOVIE, "$id $it", "", "p", "b", 2024, 7f) })

    private fun card(row: CatalogRow, rowIndex: Int, virtual: Int): FocusedCard {
        val index = virtual % row.items.size
        return FocusedCard(rowIndex, row.id, virtual, index, row.items[index].key)
    }

    @Test
    fun `the focus follows its title when something else leaves the row`() {
        val before = row("a", 5)
        val after = row("a", 5, skip = 1)
        assertEquals(after.items[2].key, findByKey(listOf(after), movedKey(listOf(after), card(before, 0, 3)))?.key)
    }

    @Test
    fun `when its title leaves, it stays where it was`() {
        val before = row("a", 5)
        val after = row("a", 5, skip = 3)
        assertEquals("a4", findByKey(listOf(after), movedKey(listOf(after), card(before, 0, 3)))?.id)
    }

    @Test
    fun `a looping row does not jump to another lap`() {
        val before = row("a", 20)
        val after = row("a", 20, skip = 2)
        val virtual = firstKey(before).substringAfterLast('/').toInt() + 7
        val moved = movedKey(listOf(after), card(before, 0, virtual))
        assertEquals("a7", findByKey(listOf(after), moved)?.id)
        assertEquals(true, kotlin.math.abs(moved.substringAfterLast('/').toInt() - virtual) <= 10)
    }

    @Test
    fun `a row that disappears gives the focus to the one in its place`() {
        val rows = listOf(row("a", 3), row("c", 3))
        assertEquals("c0", findByKey(rows, movedKey(rows, card(row("b", 3), 1, 1)))?.id)
    }
}
