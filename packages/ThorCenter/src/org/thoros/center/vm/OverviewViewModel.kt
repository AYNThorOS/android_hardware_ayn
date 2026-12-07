/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.view.Display
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.thoros.center.ThorSettings
import org.thoros.center.battery.BatteryInfo
import org.thoros.center.battery.BatteryStats
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.hal.Handheld
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.LightZone

data class LiveStatus(
    val cpuKhz: Int? = null,
    val cpuLoad: Int? = null,
    val cpuTempMilliC: Int? = null,
    val gpuMhz: Int? = null,
    val gpuLoad: Int? = null,
    val gpuTempMilliC: Int? = null,
    val fanDuty: Int? = null,
    val fanTempMilliC: Int? = null,
    val fanMode: Int? = null,
    val fixedDuty: Int? = null,
    val battery: BatteryInfo = BatteryInfo(),
)

data class QuickInfo(
    val screenMode: Int = ThorSettings.SCREEN_MODE_BOTH,
    val brightnessLinked: Boolean = true,
    val fanMode: Int? = null,
    val fanStartCelsius: Int? = null,
    val fixedDuty: Int? = null,
    val lightsEnabled: Boolean? = null,
    val lightEffect: Int? = null,
    val lightColor: Int? = null,
    /** Current refresh rate of each screen that is on. */
    val refreshHz: Map<Screen, Int> = emptyMap(),
)

/** Polls only while the Overview is collected with the activity resumed. */
const val LIVE_INTERVAL_MS = 1000L

class OverviewViewModel(application: Application) : AndroidViewModel(application) {
    private val batteryStats = BatteryStats(application)

    val live: StateFlow<LiveStatus> =
        flow {
                while (true) {
                    emit(readLive())
                    delay(LIVE_INTERVAL_MS)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), LiveStatus())

    private val _quick = MutableStateFlow(QuickInfo())
    val quick: StateFlow<QuickInfo> = _quick.asStateFlow()

    private suspend fun readLive(): LiveStatus {
        val system = Handheld.performance.call { it.getStatus() }.getOrNull()
        val fan =
            Handheld.fan
                .call { Triple(it.getStatus(), it.getMode(), it.getFixedDutyPercent()) }
                .getOrNull()
        val battery = withContext(Dispatchers.IO) { batteryStats.read() }
        return LiveStatus(
            cpuKhz = system?.cpuFrequencyKhz?.maxOrNull(),
            cpuLoad = system?.cpuLoadPercent,
            cpuTempMilliC = system?.cpuTemperatureMilliCelsius,
            gpuMhz = system?.gpuFrequencyMhz,
            gpuLoad = system?.gpuLoadPercent,
            gpuTempMilliC = system?.gpuTemperatureMilliCelsius,
            fanDuty = fan?.first?.dutyPercent,
            fanTempMilliC = fan?.first?.temperatureMilliCelsius,
            fanMode = fan?.second,
            fixedDuty = fan?.third,
            battery = battery,
        )
    }

    /** Re-reads the quick control summaries; called when the Overview resumes. */
    fun refreshQuick() {
        viewModelScope.launch {
            val cr = getApplication<Application>().contentResolver
            val app = getApplication<Application>()
            val (screenMode, linked) =
                withContext(Dispatchers.IO) {
                    ThorSettings.getInt(
                        cr,
                        ThorSettings.SCREEN_MODE,
                        ThorSettings.SCREEN_MODE_BOTH,
                    ) to (ThorSettings.getInt(cr, ThorSettings.BRIGHTNESS_LINK, 1) != 0)
                }
            val refreshHz =
                withContext(Dispatchers.IO) {
                    Screen.entries
                        .mapNotNull { screen ->
                            Screens.displayFor(app, screen)
                                ?.takeIf { it.state != Display.STATE_OFF }
                                ?.let { screen to it.refreshRate.roundToInt() }
                        }
                        .toMap()
                }
            val fan =
                Handheld.fan
                    .call {
                        val mode = it.getMode()
                        val start =
                            if (mode == FanMode.FIXED) {
                                null
                            } else {
                                it.getCurve(mode)?.firstOrNull()?.temperatureCelsius
                            }
                        Triple(mode, start, it.getFixedDutyPercent())
                    }
                    .getOrNull()
            val lights =
                Handheld.lighting
                    .call { Pair(it.isEnabled(), it.getConfig(LightZone.LEFT_STICK)) }
                    .getOrNull()
            _quick.value =
                QuickInfo(
                    screenMode = screenMode,
                    brightnessLinked = linked,
                    fanMode = fan?.first,
                    fanStartCelsius = fan?.second,
                    fixedDuty = fan?.third,
                    lightsEnabled = lights?.first,
                    lightEffect = lights?.second?.effect,
                    lightColor = lights?.second?.color,
                    refreshHz = refreshHz,
                )
        }
    }
}
