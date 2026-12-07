/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import lineageos.health.HealthInterface
import org.thoros.center.R
import org.thoros.center.battery.BatteryInfo
import org.thoros.center.battery.BatteryStats
import org.thoros.center.ui.UiMessages

class BatteryViewModel(application: Application) : AndroidViewModel(application) {
    data class ChargeControl(
        val supported: Boolean = false,
        /** The charge limit in percent, or null when charge control is off. */
        val limit: Int? = null,
        /** Charge control is on, but with a schedule rather than a limit. */
        val scheduleActive: Boolean = false,
    )

    private val app = application
    private val batteryStats = BatteryStats(application)

    val live: StateFlow<BatteryInfo> =
        flow {
                while (true) {
                    emit(batteryStats.read())
                    delay(LIVE_INTERVAL_MS)
                }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), BatteryInfo())

    private val _charge = MutableStateFlow(ChargeControl())
    val charge: StateFlow<ChargeControl> = _charge.asStateFlow()

    private fun health(): HealthInterface? =
        try {
            if (HealthInterface.isChargingControlSupported(app)) {
                HealthInterface.getInstance(app)
            } else {
                null
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Health interface unavailable", e)
            null
        }

    fun refresh() {
        viewModelScope.launch {
            _charge.value =
                withContext(Dispatchers.IO) {
                    val health = health()
                    // Only a limit is offered here; schedules stay in LineageOS settings.
                    if (health == null || !health.allowFineGrainedSettings()) {
                        ChargeControl(supported = false)
                    } else {
                        val enabled = health.getEnabled()
                        val mode = health.getMode()
                        ChargeControl(
                            supported = true,
                            limit =
                                if (enabled && mode == HealthInterface.MODE_LIMIT) {
                                    health.getLimit()
                                } else {
                                    null
                                },
                            scheduleActive = enabled && mode != HealthInterface.MODE_LIMIT,
                        )
                    }
                }
        }
    }

    /** Sets the charge limit, or turns charge control off when [limit] is null. */
    fun setLimit(limit: Int?) {
        val old = _charge.value
        _charge.update { it.copy(limit = limit, scheduleActive = false) }
        viewModelScope.launch {
            val ok =
                withContext(Dispatchers.IO) {
                    val health = health() ?: return@withContext false
                    if (limit == null) {
                        health.setEnabled(false)
                    } else {
                        health.setMode(HealthInterface.MODE_LIMIT) &&
                            health.setLimit(limit) &&
                            health.setEnabled(true)
                    }
                }
            if (!ok) {
                _charge.value = old
                UiMessages.post(R.string.error_apply)
            }
        }
    }

    private companion object {
        const val TAG = "ThorBattery"
    }
}
