package dev.colorclash.app.ui.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos

/**
 * One slow clock for everything on the table that moves by itself: the turn pulse, the mat's stripes
 * and the turn timer. They used to run on their own frame-rate animations, which kept the phone
 * drawing 60-120 frames a second for the whole game and warmed up cheap phones. This ticks about 25
 * times a second, all of them in the same frame, and not at all once [calm].
 */
@Stable
class TableClock {
    internal val now = mutableLongStateOf(0L)
    internal var calm by mutableStateOf(false)

    val millis: Long get() = now.longValue
    val pulse: State<Float> = derivedStateOf { if (calm) 0f else pulseAt(now.longValue) }
    val drift: State<Float> = derivedStateOf { if (calm) 0f else driftAt(now.longValue) }
}

/** 0 to 1 and back, smoothly, once a [PULSE_PERIOD]. */
fun pulseAt(millis: Long): Float = ((1 - cos(2 * PI * (millis % PULSE_PERIOD) / PULSE_PERIOD)) / 2).toFloat()

/** 0 to 1 then wraps, once a [DRIFT_PERIOD]. */
fun driftAt(millis: Long): Float = (millis % DRIFT_PERIOD) / DRIFT_PERIOD.toFloat()

/** Calm only keeps the turn timer going, and that reads fine at a few frames a second. */
fun tickMillis(calm: Boolean): Long = if (calm) 200 else 40

/**
 * Ticks only while [running] and while frames are being drawn at all: withFrameMillis never returns
 * with the app out of sight, so a pocketed phone spends nothing here.
 */
@Composable
fun rememberTableClock(running: Boolean, calm: Boolean): TableClock {
    val clock = remember { TableClock() }
    SideEffect { clock.calm = calm }
    LaunchedEffect(clock, running, calm) {
        if (!running) return@LaunchedEffect
        // Carries on from where it stopped, so a ring that's counting down doesn't jump.
        val origin = withFrameMillis { it } - clock.now.longValue
        while (true) {
            delay(tickMillis(calm))
            withFrameMillis { clock.now.longValue = it - origin }
        }
    }
    return clock
}

/** Outside a game nothing ticks; this one stays at zero. */
val LocalTableClock = staticCompositionLocalOf { TableClock() }

private const val PULSE_PERIOD = 1040L
private const val DRIFT_PERIOD = 2860L
