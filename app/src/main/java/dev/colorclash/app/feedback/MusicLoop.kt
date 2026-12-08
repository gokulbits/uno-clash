package dev.colorclash.app.feedback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.roundToInt

/** Mono 16-bit samples. */
class Pcm(val sampleRate: Int, val samples: ShortArray)

/** Plain PCM WAVs only, which is all the generator writes. Stereo is folded down to mono. */
fun readWav(bytes: ByteArray): Pcm? {
    val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    if (bytes.size < 12 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
    var at = 12
    var channels = 0
    var rate = 0
    var bits = 0
    while (at + 8 <= bytes.size) {
        val id = String(bytes, at, 4)
        val size = b.getInt(at + 4)
        val body = at + 8
        if (size < 0 || body + size > bytes.size) return null
        when (id) {
            "fmt " -> {
                if (b.getShort(body).toInt() != 1) return null
                channels = b.getShort(body + 2).toInt()
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt()
            }
            "data" -> {
                if (bits != 16 || channels < 1 || rate <= 0) return null
                val frames = size / (2 * channels)
                val out = ShortArray(frames)
                for (f in 0 until frames) {
                    var sum = 0
                    for (c in 0 until channels) sum += b.getShort(body + (f * channels + c) * 2)
                    out[f] = (sum / channels).toShort()
                }
                return Pcm(rate, out)
            }
        }
        at = body + size + (size and 1)
    }
    return null
}

/**
 * Loops a sample forever with no seam, and glides its volume and speed instead of jumping: music
 * dips under a call-out quickly and comes back slowly, and quickens a little when the game gets tense.
 * Speed is plain resampling, so the pitch rises with it, like an arcade hurry-up. Plain arithmetic on
 * one thread; [gainTarget] and [speedTarget] can be set from anywhere.
 */
class LoopMixer(private val pcm: ShortArray, sampleRate: Int) {
    @Volatile var gainTarget = 0f
    @Volatile var speedTarget = 1f

    var gain = 0f
        private set
    var speed = 1f
        private set
    private var position = 0.0

    private val rise = smoothing(GAIN_RISE_SECONDS, sampleRate)
    private val fall = smoothing(GAIN_FALL_SECONDS, sampleRate)
    private val glide = smoothing(SPEED_SECONDS, sampleRate)

    fun fill(out: ShortArray, count: Int = out.size) {
        val size = pcm.size
        if (size == 0) {
            out.fill(0, 0, count)
            return
        }
        val toGain = gainTarget
        val toSpeed = speedTarget
        val step = if (toGain > gain) rise else fall
        for (i in 0 until count) {
            gain += (toGain - gain) * step
            speed += (toSpeed - speed) * glide
            val index = position.toInt()
            val frac = (position - index).toFloat()
            val a = pcm[index].toFloat()
            val b = pcm[if (index + 1 >= size) 0 else index + 1].toFloat()
            out[i] = ((a + (b - a) * frac) * gain).roundToInt().coerceIn(-32768, 32767).toShort()
            position += speed
            if (position >= size) position -= size
        }
    }

    private companion object {
        const val GAIN_RISE_SECONDS = 0.35f
        const val GAIN_FALL_SECONDS = 0.06f
        const val SPEED_SECONDS = 0.8f
    }
}

/** Per-sample step of a one-pole glide that covers ~63% of the way in [seconds]. */
fun smoothing(seconds: Float, sampleRate: Int): Float = (1 - exp(-1.0 / (seconds * sampleRate))).toFloat()
