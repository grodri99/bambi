package com.shieldstream.tv.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorBoxDatesTest {

    private val expected = 1_799_582_400_000L // 2027-01-10T12:00:00Z

    @Test
    fun `parses UTC with and without fractions`() {
        assertEquals(expected, TorBoxDates.parseMillis("2027-01-10T12:00:00Z"))
        assertEquals(expected, TorBoxDates.parseMillis("2027-01-10T12:00:00.123456Z"))
        assertEquals(expected, TorBoxDates.parseMillis("2027-01-10T12:00:00"))
    }

    @Test
    fun `applies the time zone offset`() {
        assertEquals(expected, TorBoxDates.parseMillis("2027-01-10T14:00:00+02:00"))
        assertEquals(expected, TorBoxDates.parseMillis("2027-01-10T07:00:00-0500"))
    }

    @Test
    fun `missing or odd values give null`() {
        assertNull(TorBoxDates.parseMillis(null))
        assertNull(TorBoxDates.parseMillis(""))
        assertNull(TorBoxDates.parseMillis("mañana"))
    }
}
