package dev.colorclash.app.feedback

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Says when the table should go easy: on a low-RAM phone, in battery saver, or once the phone reports
 * it's warming up. Calm drops the ambient motion and trims the busiest effects; the game plays the same.
 * Lives as long as the process, like the sound engine.
 */
class PowerWatch(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    private var thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power?.currentThermalStatus ?: 0 else 0

    private val _calm = MutableStateFlow(current())
    val calm: StateFlow<Boolean> = _calm.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = update()
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            power?.addThermalStatusListener(context.mainExecutor) {
                thermal = it
                update()
            }
        }
    }

    private fun current() = shouldCalm(lowRam, power?.isPowerSaveMode == true, thermal)

    private fun update() {
        _calm.value = current()
    }
}

/** Light throttling is already the phone pulling back on speed; that's the moment to stop adding heat. */
fun shouldCalm(lowRam: Boolean, powerSave: Boolean, thermalStatus: Int): Boolean =
    lowRam || powerSave || thermalStatus >= THERMAL_LIGHT

/** PowerManager.THERMAL_STATUS_LIGHT, which needs API 29 to name. */
private const val THERMAL_LIGHT = 1
