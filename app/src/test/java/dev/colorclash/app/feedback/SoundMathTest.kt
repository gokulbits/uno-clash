package dev.colorclash.app.feedback

import dev.colorclash.protocol.EventView
import dev.colorclash.rules.Card
import dev.colorclash.rules.CardColor
import dev.colorclash.rules.DrawReason
import dev.colorclash.rules.Face
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoundMathTest {
    @Test
    fun `the middle is as loud as before, the edges drop only the far side`() {
        assertEquals(0.8f to 0.8f, stereo(0.8f, 0f).let { (l, r) -> round(l) to round(r) })
        val (left, right) = stereo(1f, -1f)
        assertEquals(1f, left)
        assertEquals(0f, round(right))
        val (l, r) = stereo(1f, 0.6f)
        assertEquals(1f, r)
        assertTrue(l in 0.3f..0.6f, "far side at $l")
    }

    @Test
    fun `repeats vary a little and never much`() {
        val random = Random(1)
        repeat(500) {
            assertTrue(jitterRate(random) in 0.94f..1.06f)
            assertTrue(jitterVolume(random) in 0.88f..1f)
        }
    }

    @Test
    fun `spoken lines map to file names`() {
        assertEquals("wild_draw_four", voiceKey("Wild draw four!"))
        assertEquals("reverse_draw_twelve", voiceKey("Reverse! Draw twelve!"))
        assertEquals("draw_45", voiceKey("Draw 45!"))
        assertEquals("clash", voiceKey("Clash!"))
    }

    @Test
    fun `everyday lines are decoded up front, big stacks wait`() {
        assertTrue(preloadVoice("skip"))
        assertTrue(preloadVoice("draw_ten"))
        assertTrue(preloadVoice("reverse_draw_four"))
        assertFalse(preloadVoice("draw_twelve"))
        assertFalse(preloadVoice("draw_45"))
        assertFalse(preloadVoice("reverse_draw_six"))
    }

    @Test
    fun `your card and your drawn cards buzz when they land`() {
        val card = Card(1, Face.FIVE, CardColor.RED)
        assertTrue(buzzesOnArrival(EventView.CardPlayed(0, card)))
        assertTrue(buzzesOnArrival(EventView.Drew(0, 2, DrawReason.DRAW_CARD)))
        assertFalse(buzzesOnArrival(EventView.Drew(0, 2, DrawReason.POWER_FINISH)))
        assertFalse(buzzesOnArrival(EventView.Skipped(0)))
    }

    @Test
    fun `music dips under speech and leans in when it's tense`() {
        assertTrue(musicGain(ducked = true, tense = true) < musicGain(ducked = false, tense = false))
        assertTrue(musicGain(ducked = false, tense = true) > musicGain(ducked = false, tense = false))
    }

    @Test
    fun `the table calms down on weak, saving or warm phones`() {
        assertFalse(shouldCalm(lowRam = false, powerSave = false, thermalStatus = 0))
        assertTrue(shouldCalm(lowRam = true, powerSave = false, thermalStatus = 0))
        assertTrue(shouldCalm(lowRam = false, powerSave = true, thermalStatus = 0))
        assertTrue(shouldCalm(lowRam = false, powerSave = false, thermalStatus = 1))
    }

    private fun round(x: Float) = Math.round(x * 1000) / 1000f
}
