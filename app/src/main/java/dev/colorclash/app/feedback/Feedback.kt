package dev.colorclash.app.feedback

import dev.colorclash.app.ui.theme.GameTheme
import dev.colorclash.protocol.EventView
import dev.colorclash.rules.DrawReason
import dev.colorclash.rules.Side
import kotlin.math.PI

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class Cue(val sfx: Sfx?, val buzz: Buzz? = null)

val YOUR_TURN_CUE = Cue(Sfx.YOUR_TURN, Buzz.TICK)

/** Dealing has no cue here: each dealt card gets its own sound as it lands. */
fun cueFor(event: EventView, you: Int): Cue? = when (event) {
    is EventView.RoundStarted -> Cue(Sfx.SHUFFLE)
    is EventView.Dealt -> null
    is EventView.StarterFlipped -> Cue(Sfx.FLIP)
    is EventView.CardPlayed -> Cue(Sfx.FLIP, Buzz.TICK.takeIf { event.player == you })
    is EventView.Drew -> if (event.reason == DrawReason.POWER_FINISH) {
        Cue(Sfx.PENALTY, Buzz.HEAVY.takeIf { event.player == you })
    } else {
        val hit = if (event.count >= BIG_HIT) Buzz.RUMBLE else Buzz.BUMP
        Cue(Sfx.DRAW, hit.takeIf { event.player == you && event.reason != DrawReason.TURN })
    }
    is EventView.Skipped -> Cue(Sfx.SKIP, Buzz.BUMP.takeIf { event.player == you })
    is EventView.EveryoneSkipped -> Cue(Sfx.SKIP, Buzz.BUMP.takeIf { event.player != you })
    is EventView.Reversed -> Cue(Sfx.REVERSE)
    is EventView.SideFlipped -> if (event.side == Side.DARK) Cue(Sfx.FLIP_DARK, Buzz.HEAVY) else Cue(Sfx.FLIP_LIGHT, Buzz.SUCCESS)
    is EventView.DiscardedAll -> Cue(Sfx.SHUFFLE, Buzz.SUCCESS.takeIf { event.player == you })
    is EventView.ColorRoulette -> Cue(Sfx.WILD, Buzz.SPIN.takeIf { event.player == you })
    is EventView.KnockedOut -> Cue(Sfx.LOSE, Buzz.RUMBLE.takeIf { event.player == you })
    is EventView.WildColorChosen -> Cue(Sfx.WILD)
    is EventView.LastCardCalled -> Cue(Sfx.LAST_CARD, Buzz.SUCCESS.takeIf { event.player == you })
    is EventView.PenaltyApplied -> Cue(Sfx.PENALTY, Buzz.HEAVY.takeIf { event.player == you })
    is EventView.Challenged -> {
        val youLost = (event.succeeded && event.offender == you) || (!event.succeeded && event.challenger == you)
        Cue(Sfx.PENALTY, Buzz.HEAVY.takeIf { youLost })
    }
    is EventView.HandsSwapped -> Cue(Sfx.SHUFFLE, Buzz.BUMP.takeIf { you == event.player || you == event.target })
    is EventView.HandsRotated -> Cue(Sfx.SHUFFLE, Buzz.BUMP)
    is EventView.DeckReshuffled -> Cue(Sfx.SHUFFLE)
    is EventView.RoundWon -> if (event.player == you) Cue(Sfx.WIN, Buzz.SUCCESS) else Cue(Sfx.LOSE)
    // The RoundWon just before it already played the fanfare.
    is EventView.GameWon -> null
}

/** Emoji pop; the meme phrases bring their own noise. */
fun reactionSfx(reaction: Int): Sfx = when (GameTheme.reaction(reaction)) {
    GameTheme.FAAA -> Sfx.FAAA
    GameTheme.SUS -> Sfx.SUS
    GameTheme.BRUH -> Sfx.BRUH
    GameTheme.EH_EH_EH -> Sfx.EH_EH_EH
    GameTheme.QUACK -> Sfx.QUACK
    GameTheme.PUNCH -> Sfx.PUNCH
    GameTheme.RIZZ -> Sfx.RIZZ
    GameTheme.SHOCKED -> Sfx.SHOCKED
    GameTheme.WOWW -> Sfx.WOWW
    else -> Sfx.POP
}

/** An effect that just played stays quiet for its own length, however often it's asked for. */
fun canPlayAgain(lastMillis: Long?, nowMillis: Long, minGapMillis: Long): Boolean =
    minGapMillis <= 0 || lastMillis == null || nowMillis - lastMillis >= minGapMillis

/** Drawing this many at once is a big hit, and feels like one. */
private const val BIG_HIT = 6

/**
 * A buzz that should land with the card rather than when the event starts: your own card hitting the
 * pile, and drawn cards arriving in your hand. Everything else buzzes as it happens.
 */
fun buzzesOnArrival(event: EventView): Boolean =
    event is EventView.CardPlayed || (event is EventView.Drew && event.reason != DrawReason.POWER_FINISH)

/** Whose seat an event's sound comes from, for panning. Table-wide events come from the middle. */
fun seatOf(event: EventView): Int? = when (event) {
    is EventView.CardPlayed -> event.player
    is EventView.Drew -> event.player
    is EventView.Skipped -> event.player
    is EventView.EveryoneSkipped -> event.player
    is EventView.DiscardedAll -> event.player
    is EventView.ColorRoulette -> event.player
    is EventView.KnockedOut -> event.player
    is EventView.WildColorChosen -> event.player
    is EventView.LastCardCalled -> event.player
    is EventView.PenaltyApplied -> event.player
    else -> null
}

/**
 * Left and right volumes for [pan] from -1 to 1. The near side stays at full volume and only the far
 * side drops, so a sound in the middle is exactly as loud as before panning existed.
 */
fun stereo(volume: Float, pan: Float): Pair<Float, Float> {
    val angle = (pan.coerceIn(-1f, 1f) + 1) * PI / 4
    val left = (cos(angle) * SQRT2_F).toFloat().coerceAtMost(1f)
    val right = (sin(angle) * SQRT2_F).toFloat().coerceAtMost(1f)
    return volume * left to volume * right
}

/** About a semitone either way: enough that repeats don't sound copy-pasted. */
fun jitterRate(random: Random): Float = 1f + (random.nextFloat() * 2 - 1) * 0.06f

fun jitterVolume(random: Random): Float = 0.88f + random.nextFloat() * 0.12f

/** A recorded call-out and how long the voice talks for, so the music can dip just that long. */
data class VoiceLine(val res: Int, val millis: Int)

/** The file name a spoken line is recorded under; tools/voice/generate_voice.py uses the same rule. */
fun voiceKey(spoken: String): String = spoken.lowercase().replace(NON_WORD, "_").trim('_')

private const val SQRT2_F = 1.4142135f

private val NON_WORD = Regex("[^a-z0-9]+")

/** Call-outs worth decoding before they're needed: everything except big stack totals. */
fun preloadVoice(key: String): Boolean = when {
    key.any { it.isDigit() } -> false
    key.startsWith("draw_") && key.removePrefix("draw_") in BIG_WORDS -> false
    key.startsWith("reverse_draw_") && key != "reverse_draw_four" -> false
    else -> true
}

private val BIG_WORDS = setOf(
    "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
)

class Feedback(private val sound: SoundEngine, private val haptics: Haptics, private val voice: Announcer) {
    fun cue(cue: Cue?, pan: Float = 0f) {
        sound(cue, pan)
        buzz(cue?.buzz)
    }

    fun sound(cue: Cue?, pan: Float = 0f) {
        cue?.sfx?.let { sound.play(it, pan = pan) }
    }

    fun sfx(sfx: Sfx, volume: Float = 1f, pan: Float = 0f, pitch: Float = 1f) = sound.play(sfx, volume, pan, pitch)

    fun buzz(kind: Buzz?) {
        kind?.let { haptics.buzz(it) }
    }

    fun say(text: String) = voice.say(text)

    fun setTension(tense: Boolean) = sound.setTension(tense)
}
