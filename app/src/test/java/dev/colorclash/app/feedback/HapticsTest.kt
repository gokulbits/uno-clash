package dev.colorclash.app.feedback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HapticsTest {
    @Test
    fun `quick light ticks are dropped but stronger buzzes always play`() {
        assertTrue(buzzTooSoon(Buzz.TICK, 10))
        assertFalse(buzzTooSoon(Buzz.TICK, MIN_TICK_GAP_MILLIS))
        assertFalse(buzzTooSoon(Buzz.BUMP, 10))
        assertFalse(buzzTooSoon(Buzz.HEAVY, 0))
        assertFalse(buzzTooSoon(Buzz.RUMBLE, 0))
    }

    @Test
    fun `the very first tick plays`() {
        assertFalse(buzzTooSoon(Buzz.TICK, Long.MAX_VALUE / 2))
    }
}
