package dev.colorclash.app.ui.game

import dev.colorclash.app.ui.game.fx.TableFx
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TableClockTest {
    @Test
    fun `the pulse breathes between 0 and 1 and comes back round`() {
        assertEquals(0f, pulseAt(0), 0.001f)
        assertEquals(1f, pulseAt(520), 0.001f)
        assertEquals(pulseAt(100), pulseAt(1140), 0.001f)
        assertTrue((0L..2000L step 7).all { pulseAt(it) in 0f..1f })
    }

    @Test
    fun `the drift wraps without going backwards in between`() {
        assertEquals(0f, driftAt(0))
        assertTrue(driftAt(2000) > driftAt(1000))
        assertEquals(driftAt(100), driftAt(2960), 0.001f)
    }

    @Test
    fun `calm ticks a lot less often`() {
        assertTrue(tickMillis(calm = true) >= 4 * tickMillis(calm = false))
        // Well under the screen's own rate, which is the point.
        assertTrue(1000 / tickMillis(calm = false) <= 30)
    }

    @Test
    fun `a backlog speeds effects up instead of skipping them`() {
        assertEquals(1f, TableFx.paceFor(0))
        assertTrue(TableFx.paceFor(1) > 1f)
        assertTrue(TableFx.paceFor(3) > TableFx.paceFor(2))
        assertEquals(TableFx.paceFor(3), TableFx.paceFor(5))
    }

    @Test
    fun `longer throws take longer, within limits`() {
        assertTrue(TableFx.flightMillis(4f) > TableFx.flightMillis(1f))
        assertEquals(240, TableFx.flightMillis(0f))
        assertEquals(540, TableFx.flightMillis(50f))
    }
}
