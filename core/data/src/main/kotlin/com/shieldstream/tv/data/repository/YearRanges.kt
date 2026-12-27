package com.shieldstream.tv.data.repository

/** Tramos de la categoría «Por años»: los tres últimos años, el resto de la década y décadas anteriores. */
internal object YearRanges {
    /** [from] null = «antes de [to] + 1». */
    data class Range(val from: Int?, val to: Int?)

    fun forYear(current: Int): List<Range> = buildList {
        for (y in current downTo current - 2) add(Range(y, y))
        val decade = (current - 3) / 10 * 10
        if (current - 3 >= decade) add(Range(decade, current - 3))
        var start = decade - 10
        while (start >= 1970) {
            add(Range(start, start + 9))
            start -= 10
        }
        add(Range(null, 1969))
    }
}
