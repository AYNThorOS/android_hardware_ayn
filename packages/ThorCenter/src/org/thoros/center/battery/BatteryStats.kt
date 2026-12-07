/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.android.internal.os.PowerProfile
import kotlin.math.abs
import kotlin.math.roundToInt

data class BatteryInfo(
    val level: Int? = null,
    val charging: Boolean = false,
    val plugged: Boolean = false,
    /** Power flowing out of (or into, when charging) the battery, in watts. */
    val powerWatts: Float? = null,
    val temperatureCelsius: Float? = null,
    /** Time to empty when discharging, or to full when charging. */
    val timeLeftMillis: Long? = null,
    val healthPercent: Int? = null,
    val cycleCount: Int? = null,
    val designCapacityMah: Int? = null,
)

/** Reads battery state on demand. Nothing is registered, so nothing runs while hidden. */
class BatteryStats(context: Context) {
    private val appContext = context.applicationContext
    private val batteryManager = appContext.getSystemService(BatteryManager::class.java)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val designCapacityMah: Int? by lazy {
        PowerProfile(appContext).batteryCapacity.roundToInt().takeIf { it > 0 }
    }

    /** Blocking (binder calls); call off the main thread. */
    fun read(): BatteryInfo {
        // Sticky broadcast: passing a null receiver only returns the last value.
        val sticky: Intent? =
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status =
            sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val charging =
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val level =
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf {
                it in 0..100
            }
                ?: sticky?.let {
                    val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (l >= 0 && s > 0) l * 100 / s else null
                }
        val voltageMv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val currentUa =
            batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf {
                it != Long.MIN_VALUE
            }
        val power =
            if (voltageMv != null && currentUa != null) {
                abs(currentUa) * voltageMv / 1e9f
            } else {
                null
            }
        val temperature =
            sticky
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it != Int.MIN_VALUE }
                ?.let { it / 10f }
        val timeLeft =
            if (charging) {
                batteryManager?.computeChargeTimeRemaining()?.takeIf { it > 0 }
            } else {
                powerManager?.batteryDischargePrediction?.toMillis()?.takeIf { it > 0 }
            }
        val health =
            batteryManager
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATE_OF_HEALTH)
                ?.takeIf { it in 1..100 }
        val cycles = sticky?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }

        return BatteryInfo(
            level = level,
            charging = charging,
            plugged = plugged,
            powerWatts = power,
            temperatureCelsius = temperature,
            timeLeftMillis = timeLeft,
            healthPercent = health,
            cycleCount = cycles,
            designCapacityMah = designCapacityMah,
        )
    }
}
