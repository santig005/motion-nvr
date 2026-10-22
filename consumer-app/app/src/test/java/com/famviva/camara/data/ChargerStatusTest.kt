package com.famviva.camara.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When the phone's self-charging fails, the push must name the fix -- but only when it is costing
 * power the phone needs. A plug that doesn't answer while the battery is at 70 % and the plug is off
 * changes nothing yet; the same fault at 37 % means the phone is about to drain.
 */
class ChargerStatusTest {

    private val now = 1_000_000L

    private fun c(problem: String?, battery: Int?, updated: Long = now - 60) =
        ChargerStatus(updated = updated, plugOn = null, battery = battery, low = 35, high = 85, problem = problem)

    @Test fun `no problem, no alert`() {
        assertNull(c(null, 30).alertProblem(now))
    }

    @Test fun `plug unreachable near the switch-on point alerts`() {
        assertEquals("unreachable", c("unreachable", 40).alertProblem(now))
    }

    @Test fun `plug unreachable with plenty of battery stays quiet`() {
        assertNull(c("unreachable", 70).alertProblem(now))
    }

    @Test fun `a plug that ignored the command at low battery alerts`() {
        assertEquals("failed", c("failed", 33).alertProblem(now))
    }

    @Test fun `relay on but no current alerts at any battery`() {
        assertEquals("nocurrent", c("nocurrent", 80).alertProblem(now))
    }

    @Test fun `unreadable battery is status json's job, not this one`() {
        assertNull(c("nobattery", null).alertProblem(now))
    }

    @Test fun `a stale report never alerts on an old fault`() {
        assertNull(c("nocurrent", 30, updated = now - 3_600).alertProblem(now))
    }

    @Test fun `unknown battery with an unreachable plug errs on the side of telling`() {
        assertEquals("unreachable", c("unreachable", null).alertProblem(now))
    }
}
