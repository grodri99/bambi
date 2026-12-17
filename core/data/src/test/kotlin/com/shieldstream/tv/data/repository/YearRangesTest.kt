package com.shieldstream.tv.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class YearRangesTest {
    @Test
    fun `recent years first then the rest of the decade and older decades`() {
        val ranges = YearRanges.forYear(2026)
        assertEquals(
            listOf(
                YearRanges.Range(2026, 2026),
                YearRanges.Range(2025, 2025),
                YearRanges.Range(2024, 2024),
                YearRanges.Range(2020, 2023),
                YearRanges.Range(2010, 2019),
                YearRanges.Range(2000, 2009),
                YearRanges.Range(1990, 1999),
                YearRanges.Range(1980, 1989),
                YearRanges.Range(1970, 1979),
                YearRanges.Range(null, 1969),
            ),
            ranges,
        )
    }

    @Test
    fun `early in a decade the previous one is shown whole`() {
        val ranges = YearRanges.forYear(2032)
        assertEquals(YearRanges.Range(2030, 2030), ranges[2])
        assertEquals(YearRanges.Range(2020, 2029), ranges[3])
        assertEquals(YearRanges.Range(2010, 2019), ranges[4])
    }
}
