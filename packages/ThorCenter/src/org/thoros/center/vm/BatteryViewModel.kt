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
import org.thoros.center.ThorSettings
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
        /** Run from cable while gaming can be used (charging control of any kind). */
        val bypassSupported: Boolean = false,
        val bypass: Boolean = false,
        /**
         * Running from the cable now: the values above are the user's, saved by BypassCharging,
         * and come back when it ends.
         */
        val bypassActive: Boolean = false,
    )

    /** The user's charging control settings: `enabled,mode,limit` (ThorSettings.BYPASS_SAVED). */
    private data class Saved(val enabled: Boolean, val mode: Int, val limit: Int) {
        fun format(): String = "${if (enabled) 1 else 0},$mode,$limit"

        companion object {
            fun parse(text: String?): Saved? {
                val parts = text?.split(",")?.map { it.trim().toIntOrNull() } ?: return null
                if (parts.size != 3 || parts.any { it == null }) return null
                return Saved(parts[0] != 0, parts[1]!!, parts[2]!!)
            }
        }
    }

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
                    val cr = app.contentResolver
                    val bypass = ThorSettings.getInt(cr, ThorSettings.BYPASS_GAMING, 0) != 0
                    // While running from the cable, the user's settings are the saved ones.
                    val saved = Saved.parse(ThorSettings.getString(cr, ThorSettings.BYPASS_SAVED))
                    // Only a limit is offered here; schedules stay in LineageOS settings.
                    if (health == null || !health.allowFineGrainedSettings()) {
                        ChargeControl(
                            supported = false,
                            bypassSupported = health != null,
                            bypass = bypass,
                            bypassActive = saved != null,
                        )
                    } else {
                        val enabled = saved?.enabled ?: health.getEnabled()
                        val mode = saved?.mode ?: health.getMode()
                        ChargeControl(
                            supported = true,
                            limit =
                                if (enabled && mode == HealthInterface.MODE_LIMIT) {
                                    saved?.limit ?: health.getLimit()
                                } else {
                                    null
                                },
                            scheduleActive = enabled && mode != HealthInterface.MODE_LIMIT,
                            bypassSupported = true,
                            bypass = bypass,
                            bypassActive = saved != null,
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
                    // Running from the cable: change the saved settings, which come back later.
                    val cr = app.contentResolver
                    val saved = Saved.parse(ThorSettings.getString(cr, ThorSettings.BYPASS_SAVED))
                    if (saved != null) {
                        val changed =
                            if (limit == null) {
                                saved.copy(enabled = false)
                            } else {
                                Saved(true, HealthInterface.MODE_LIMIT, limit)
                            }
                        return@withContext ThorSettings.putString(
                            cr,
                            ThorSettings.BYPASS_SAVED,
                            changed.format(),
                        )
                    }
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

    /** Run from cable while gaming. Applied by BypassCharging in system_server. */
    fun setBypass(enabled: Boolean) {
        _charge.update { it.copy(bypass = enabled) }
        viewModelScope.launch(Dispatchers.IO) {
            ThorSettings.putInt(app.contentResolver, ThorSettings.BYPASS_GAMING, if (enabled) 1 else 0)
        }
    }

    private companion object {
        const val TAG = "ThorBattery"
    }
}
