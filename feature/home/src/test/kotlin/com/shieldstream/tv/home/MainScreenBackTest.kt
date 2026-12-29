package com.shieldstream.tv.home

import org.junit.Assert.assertEquals
import org.junit.Test

class MainScreenBackTest {

    @Test
    fun `back never leaves the app without asking`() {
        assertEquals(BackAction.ASK_EXIT, backAction(exitOpen = false, categoryOpen = false, topBarFocused = true, anyFocus = true))
        assertEquals(BackAction.GO_TO_MENU, backAction(exitOpen = false, categoryOpen = false, topBarFocused = false, anyFocus = true))
        // En una pantalla táctil no hay nada enfocado.
        assertEquals(BackAction.ASK_EXIT, backAction(exitOpen = false, categoryOpen = false, topBarFocused = false, anyFocus = false))
        assertEquals(BackAction.CLOSE_EXIT, backAction(exitOpen = true, categoryOpen = false, topBarFocused = false, anyFocus = true))
    }

    @Test
    fun `back closes a category that is still loading`() {
        assertEquals(BackAction.CLOSE_CATEGORY, backAction(exitOpen = false, categoryOpen = true, topBarFocused = false, anyFocus = false))
    }
}
