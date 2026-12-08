package dev.colorclash.app.ui.game

import kotlin.test.Test
import kotlin.test.assertEquals

class TableFeltTest {
    private val w = 300f
    private val h = 500f
    private val c = 100f
    private val length = rimLength(w, h, c)

    @Test
    fun `starts at the top middle heading right`() {
        val p = rimAt(0f, w, h, c)
        assertEquals(150f, p.x, 0.01f)
        assertEquals(0f, p.y, 0.01f)
        assertEquals(0f, p.heading, 0.01f)
    }

    @Test
    fun `goes clockwise on screen`() {
        // Right side heads down, bottom heads left, left side heads up.
        val quarter = length / 4
        val right = rimAt(length * 0.2f, w, h, c)
        assertEquals(w, right.x, 0.01f)
        assertEquals(90f, right.heading, 0.01f)
        val bottom = rimAt(length / 2, w, h, c)
        assertEquals(150f, bottom.x, 0.01f)
        assertEquals(h, bottom.y, 0.01f)
        assertEquals(180f, bottom.heading, 0.01f)
        val left = rimAt(length / 2 + quarter * 0.8f, w, h, c)
        assertEquals(0f, left.x, 0.01f)
        assertEquals(270f, left.heading, 0.01f)
    }

    @Test
    fun `corners stay on the curve and wrap round`() {
        // Halfway round the top-right corner: 45 degrees out from its center, heading down-right.
        val d = (w - 2 * c) / 2 + Math.PI.toFloat() / 4 * c
        val p = rimAt(d, w, h, c)
        val r = Math.hypot((p.x - (w - c)).toDouble(), (p.y - c).toDouble()).toFloat()
        assertEquals(c, r, 0.01f)
        assertEquals(45f, p.heading, 0.01f)
        assertEquals(rimAt(10f, w, h, c).x, rimAt(10f + length, w, h, c).x, 0.05f)
    }
}
