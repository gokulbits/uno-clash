package dev.colorclash.app.feedback

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicLoopTest {
    @Test
    fun `reads a mono wav`() {
        val pcm = assertNotNull(readWav(wav(shortArrayOf(1, -2, 300), channels = 1, rate = 22050)))
        assertEquals(22050, pcm.sampleRate)
        assertContentEquals(shortArrayOf(1, -2, 300), pcm.samples)
    }

    @Test
    fun `folds stereo down and skips chunks it doesn't know`() {
        val pcm = assertNotNull(readWav(wav(shortArrayOf(100, 300, -10, -30), channels = 2, rate = 44100, extraChunk = true)))
        assertContentEquals(shortArrayOf(200, -20), pcm.samples)
    }

    @Test
    fun `turns down anything that isn't 16-bit pcm`() {
        assertNull(readWav(ByteArray(10)))
        assertNull(readWav(wav(shortArrayOf(1, 2), channels = 1, rate = 8000, bits = 8)))
    }

    @Test
    fun `loops with no seam`() {
        // One cycle of a sine: played twice over, the wrap point must be as smooth as the rest.
        val cycle = ShortArray(100) { (sin(it * 2 * Math.PI / 100) * 10_000).toInt().toShort() }
        val mixer = LoopMixer(cycle, 1000)
        mixer.gainTarget = 1f
        val warm = ShortArray(20_000)
        mixer.fill(warm)
        val out = ShortArray(300)
        mixer.fill(out)
        val biggestStep = (1 until out.size).maxOf { abs(out[it] - out[it - 1]) }
        assertTrue(biggestStep < 700, "jumped by $biggestStep")
    }

    @Test
    fun `volume glides rather than jumps, and dips faster than it recovers`() {
        val flat = ShortArray(1000) { 10_000 }
        val mixer = LoopMixer(flat, 1000)
        mixer.gainTarget = 1f
        val out = ShortArray(200)
        mixer.fill(out)
        assertTrue(out.first() < 200, "started at ${out.first()}")
        assertTrue((1 until out.size).all { out[it] >= out[it - 1] }, "never steps back down while rising")

        mixer.fill(ShortArray(5000))
        mixer.gainTarget = 0f
        mixer.fill(ShortArray(100))
        val afterDip = mixer.gain
        mixer.gainTarget = 1f
        mixer.fill(ShortArray(100))
        val afterRise = mixer.gain
        assertTrue(1 - afterDip > afterRise - afterDip, "dip ${1 - afterDip}, rise ${afterRise - afterDip}")
    }

    @Test
    fun `speed glides toward its target`() {
        val mixer = LoopMixer(ShortArray(1000), 1000)
        mixer.speedTarget = 1.06f
        mixer.fill(ShortArray(100))
        assertTrue(mixer.speed > 1f && mixer.speed < 1.06f)
        mixer.fill(ShortArray(10_000))
        assertEquals(1.06f, mixer.speed, 0.001f)
    }

    private fun wav(samples: ShortArray, channels: Int, rate: Int, bits: Int = 16, extraChunk: Boolean = false): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach { putShort(it) } }.array()
        val fmt = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * 2)
            .putShort((channels * 2).toShort()).putShort(bits.toShort()).array()
        val body = ByteArrayOutputStream()
        body.write("WAVE".toByteArray())
        body.write(chunk("fmt ", fmt))
        if (extraChunk) body.write(chunk("LIST", byteArrayOf(1, 2, 3)))
        body.write(chunk("data", data))
        return chunk("RIFF", body.toByteArray())
    }

    private fun chunk(id: String, body: ByteArray): ByteArray {
        val pad = body.size and 1
        return ByteBuffer.allocate(8 + body.size + pad).order(ByteOrder.LITTLE_ENDIAN)
            .put(id.toByteArray()).putInt(body.size).put(body).array()
    }
}
