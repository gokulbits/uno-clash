package dev.colorclash.app.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MotionTest {
    @Test
    fun `everything starts hidden and ends in place`() {
        repeat(5) { i ->
            assertEquals(0f, staggered(0f, i, 5))
            assertEquals(1f, staggered(1f, i, 5))
        }
    }

    @Test
    fun `items arrive one after another`() {
        assertEquals(1f, staggered(0.5f, 0, 5))
        assertEquals(0f, staggered(0.5f, 4, 5))
        val halfway = (0..4).map { staggered(0.4f, it, 5) }
        assertTrue(halfway.zipWithNext().all { (a, b) -> a >= b }, "$halfway")
    }

    @Test
    fun `a single item just follows the progress`() {
        assertEquals(0.3f, staggered(0.3f, 0, 1))
        assertEquals(1f, staggered(2f, 3, 1))
    }
}
