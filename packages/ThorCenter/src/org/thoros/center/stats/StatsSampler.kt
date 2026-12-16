/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.stats

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import org.thoros.center.hal.Handheld

/** Where the power goes: into the battery, from the cable with the battery held, or out of it. */
enum class PowerFlow {
    CHARGING,
    FROM_CABLE,
    DISCHARGING,
}

/** One second of performance stats. Null: unknown on this device or right now. */
data class StatsSample(
    val cpuLoad: Int? = null,
    val gpuLoad: Int? = null,
    val cpuTempC: Float? = null,
    val gpuTempC: Float? = null,
    val batteryTempC: Float? = null,
    val batteryLevel: Int? = null,
    val watts: Float? = null,
    val power: PowerFlow = PowerFlow.DISCHARGING,
    val fanRpm: Int? = null,
    val fanDuty: Int? = null,
    val ramUsedBytes: Long? = null,
    val ramTotalBytes: Long? = null,
    /** Frames per second of the top screen's app; null when nothing is open there. */
    val fps: Float? = null,
)

/** The last [StatsSampler.HISTORY] samples, oldest first. */
class StatsHistory(val samples: List<StatsSample> = emptyList()) {
    val latest: StatsSample?
        get() = samples.lastOrNull()

    fun plus(sample: StatsSample): StatsHistory =
        StatsHistory((samples + sample).takeLast(StatsSampler.HISTORY))
}

/**
 * Samples once a second while anything collects [history] (the quick panel's Now strip, the
 * performance overlay), and not at all otherwise. One sampler for the whole process, so the
 * strip and the overlay share it.
 */
object StatsSampler {
    const val HISTORY = 60
    const val INTERVAL_MS = 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var shared: SharedFlow<StatsHistory>? = null

    fun history(context: Context): SharedFlow<StatsHistory> =
        shared
            ?: synchronized(this) {
                shared ?: create(context.applicationContext).also { shared = it }
            }

    private fun create(app: Context): SharedFlow<StatsHistory> =
        flow {
                val reader = StatsReader(app)
                try {
                    var history = StatsHistory()
                    while (true) {
                        history = history.plus(reader.read())
                        emit(history)
                        delay(INTERVAL_MS)
                    }
                } finally {
                    reader.close()
                }
            }
            .flowOn(Dispatchers.IO)
            .shareIn(
                scope,
                // A short grace keeps the history when the panel hands over to the overlay;
                // after that, a new collector starts from an empty history.
                SharingStarted.WhileSubscribed(stopTimeoutMillis = 2000, replayExpirationMillis = 0),
                replay = 1,
            )
}

/** Reads one sample. Blocking calls; use from one IO coroutine. */
private class StatsReader(private val context: Context) {
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val fps = FpsTracker(context)
    private val memory = ActivityManager.MemoryInfo()

    suspend fun read(): StatsSample {
        val system = Handheld.performance.call { it.getStatus() }.getOrNull()
        val fan = Handheld.fan.call { it.getStatus() }.getOrNull()

        // Sticky broadcast: a null receiver only returns the last value.
        val battery: Intent? =
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status =
            battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val power =
            when {
                status == BatteryManager.BATTERY_STATUS_CHARGING -> PowerFlow.CHARGING
                plugged -> PowerFlow.FROM_CABLE
                else -> PowerFlow.DISCHARGING
            }
        val voltageMv =
            battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val currentUa =
            batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf {
                it != Long.MIN_VALUE
            }
        val watts =
            if (voltageMv != null && currentUa != null) abs(currentUa) * voltageMv / 1e9f else null
        val level =
            battery?.let {
                val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (l >= 0 && s > 0) l * 100 / s else null
            }
        val batteryTemp =
            battery
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it != Int.MIN_VALUE }
                ?.let { it / 10f }

        activityManager?.getMemoryInfo(memory)
        val total = memory.totalMem.takeIf { it > 0 }

        return StatsSample(
            cpuLoad = system?.cpuLoadPercent?.coerceIn(0, 100),
            gpuLoad = system?.gpuLoadPercent?.takeIf { it >= 0 }?.coerceAtMost(100),
            cpuTempC = system?.cpuTemperatureMilliCelsius?.takeIf { it > 0 }?.let { it / 1000f },
            gpuTempC = system?.gpuTemperatureMilliCelsius?.takeIf { it > 0 }?.let { it / 1000f },
            batteryTempC = batteryTemp,
            batteryLevel = level,
            watts = watts,
            power = power,
            fanRpm = fan?.rpm?.takeIf { it >= 0 },
            fanDuty = fan?.dutyPercent,
            ramUsedBytes = total?.let { it - memory.availMem },
            ramTotalBytes = total,
            fps = fps.sample(),
        )
    }

    fun close() {
        fps.stop()
    }
}
