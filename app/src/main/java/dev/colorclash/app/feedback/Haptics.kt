package dev.colorclash.app.feedback

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import dev.colorclash.app.data.FeedbackSettings
import kotlinx.coroutines.flow.StateFlow

/** [SPIN] is a color roulette turning; [RUMBLE] is a big hit, like drawing six or being knocked out. */
enum class Buzz { TICK, BUMP, HEAVY, SUCCESS, SPIN, RUMBLE }

class Haptics(context: Context, private val settings: StateFlow<FeedbackSettings>) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    /** Phones with a good actuator play shaped primitives; the rest get the plain one-shots below. */
    private val primitives: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && vibrator?.let { supportsPrimitives(it) } == true

    fun buzz(kind: Buzz) {
        if (!settings.value.haptics) return
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val effect = when {
            primitives -> composed(kind)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> when (kind) {
                Buzz.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                Buzz.BUMP -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                Buzz.HEAVY -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                Buzz.SUCCESS -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
                Buzz.SPIN, Buzz.RUMBLE -> oneShot(kind)
            }
            else -> oneShot(kind)
        }
        v.vibrate(effect)
    }

    private fun oneShot(kind: Buzz): VibrationEffect = when (kind) {
        Buzz.TICK -> VibrationEffect.createOneShot(10, 80)
        Buzz.BUMP -> VibrationEffect.createOneShot(20, 160)
        Buzz.HEAVY -> VibrationEffect.createOneShot(60, 255)
        Buzz.SUCCESS -> VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 30), -1)
        Buzz.SPIN -> VibrationEffect.createWaveform(longArrayOf(0, 12, 40, 12, 50, 12, 70, 20), -1)
        Buzz.RUMBLE -> VibrationEffect.createWaveform(longArrayOf(0, 40, 30, 80), intArrayOf(0, 140, 0, 255), -1)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun supportsPrimitives(v: Vibrator): Boolean = v.areAllPrimitivesSupported(
        VibrationEffect.Composition.PRIMITIVE_TICK,
        VibrationEffect.Composition.PRIMITIVE_CLICK,
        VibrationEffect.Composition.PRIMITIVE_THUD,
        VibrationEffect.Composition.PRIMITIVE_SPIN,
        VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
    )

    @RequiresApi(Build.VERSION_CODES.S)
    private fun composed(kind: Buzz): VibrationEffect {
        val c = VibrationEffect.startComposition()
        when (kind) {
            Buzz.TICK -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.7f)
            Buzz.BUMP -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.8f)
            Buzz.HEAVY -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f)
            Buzz.SUCCESS -> c
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.6f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 70)
            Buzz.SPIN -> c
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN, 0.8f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN, 0.5f, 40)
            Buzz.RUMBLE -> c
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.8f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, 30)
        }
        return c.compose()
    }
}
