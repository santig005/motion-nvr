package com.famviva.camara.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The battery graph used to join every reading with a straight line, so two hours with no data
 * looked like a smooth, measured discharge. A hole must now become a break. Timestamps below are in
 * minutes for readability (×60 into seconds).
 */
class SplitAtGapsTest {

    private fun runs(vararg minutes: Long): List<List<Long>> =
        splitAtGaps(minutes.map { it * 60 }, BATTERY_GAP_SEC) { it }.map { r -> r.map { it / 60 } }

    @Test fun `a steady 20-min heartbeat is one run`() {
        assertEquals(listOf(listOf(0L, 20L, 40L, 60L)), runs(0, 20, 40, 60))
    }

    @Test fun `one missed heartbeat is still continuous`() {
        assertEquals(listOf(listOf(0L, 40L, 60L)), runs(0, 40, 60))
    }

    @Test fun `the two-hour hole the user saw becomes a break`() {
        assertEquals(listOf(listOf(0L, 20L), listOf(140L, 160L)), runs(0, 20, 140, 160))
    }

    @Test fun `a lone reading between holes is its own run`() {
        assertEquals(listOf(listOf(0L), listOf(120L), listOf(240L, 260L)), runs(0, 120, 240, 260))
    }

    @Test fun `exactly the threshold is not a hole`() {
        assertEquals(1, runs(0, 45).size)
    }

    @Test fun `no points, no runs`() {
        assertEquals(emptyList<List<Long>>(), runs())
    }
}
