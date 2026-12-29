/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.UiMessages
import vendor.ayn.hardware.handheld.IGamepad

class ControlsViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val available: Boolean? = null,
        val layout: String? = null,
        val triggerMode: String? = null,
        /** The digital trigger press point, in output units. */
        val threshold: Int? = null,
        val reportIntervalUs: Int? = null,
        /** Rumble strength in percent, 0 = off; null when the driver has no rumble. */
        val rumble: Int? = null,
        val calibrated: Boolean? = null,
        val ignoreMask: Int? = null,
        val firmware: String? = null,
        /** Diagnostics text, loaded on demand by [loadDiagnostics]. */
        val diagnostics: String? = null,
        val aynPress: Int = ThorSettings.AYN_PRESS_QUICK_PANEL,
        val aynLongPress: Int = ThorSettings.AYN_LONG_PRESS_DEFAULT,
        val aynDoublePress: Int = ThorSettings.AYN_DOUBLE_PRESS_DEFAULT,
    )

    private val cr = application.contentResolver
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val (press, long, double) =
                withContext(Dispatchers.IO) {
                    Triple(
                        ThorSettings.getInt(
                            cr,
                            ThorSettings.AYN_BUTTON_PRESS,
                            ThorSettings.AYN_PRESS_QUICK_PANEL,
                        ),
                        ThorSettings.getInt(
                            cr,
                            ThorSettings.AYN_BUTTON_LONG_PRESS,
                            ThorSettings.AYN_LONG_PRESS_DEFAULT,
                        ),
                        ThorSettings.getInt(
                            cr,
                            ThorSettings.AYN_BUTTON_DOUBLE_PRESS,
                            ThorSettings.AYN_DOUBLE_PRESS_DEFAULT,
                        ),
                    )
                }
            _state.update { it.copy(aynPress = press, aynLongPress = long, aynDoublePress = double) }

            if (!Handheld.gamepad.isDeclared()) {
                _state.update { it.copy(available = false) }
                return@launch
            }
            // Each call fails on its own (no driver: EX_UNSUPPORTED_OPERATION): read them one by
            // one so one failure doesn't hide the others.
            val gamepad = Handheld.gamepad
            val layout = gamepad.call { it.getLayout() }.getOrNull()
            val trigger = gamepad.call { it.getTriggerMode() }.getOrNull()
            val threshold =
                gamepad.call { it.getTriggerThresholds() }.getOrNull()?.firstOrNull()
            val interval = gamepad.call { it.getParameter(PARAM_REPORT_INTERVAL) }.getOrNull()
            val rumble = gamepad.call { it.getParameter(PARAM_RUMBLE) }.getOrNull()
            val calibrated = gamepad.call { it.isCalibrated() }.getOrNull()
            val mask = gamepad.call { it.getIgnoreMask() }.getOrNull()
            val firmware = gamepad.call { it.getFirmwareVersion() }.getOrNull()
            _state.update {
                it.copy(
                    available = true,
                    layout = layout,
                    triggerMode = trigger,
                    threshold = threshold,
                    reportIntervalUs = interval,
                    rumble = rumble,
                    calibrated = calibrated,
                    ignoreMask = mask,
                    firmware = firmware?.takeIf { f -> f.isNotBlank() },
                )
            }
        }
    }

    private fun write(apply: (State) -> State, revert: (State) -> State, call: (IGamepad) -> Unit) {
        _state.update(apply)
        viewModelScope.launch {
            Handheld.gamepad.call(call).onFailure {
                _state.update(revert)
                UiMessages.post(R.string.error_apply)
            }
        }
    }

    fun setLayout(layout: String) {
        val old = _state.value.layout
        write({ it.copy(layout = layout) }, { it.copy(layout = old) }) { it.setLayout(layout) }
    }

    fun setTriggerMode(mode: String) {
        val old = _state.value.triggerMode
        write({ it.copy(triggerMode = mode) }, { it.copy(triggerMode = old) }) {
            it.setTriggerMode(mode)
        }
    }

    /** [press] in output units; the trigger releases [THRESHOLD_HYSTERESIS] below it. */
    fun setThreshold(press: Int) {
        val old = _state.value.threshold
        write({ it.copy(threshold = press) }, { it.copy(threshold = old) }) {
            it.setTriggerThresholds(press, (press - THRESHOLD_HYSTERESIS).coerceAtLeast(0))
        }
    }

    fun setReportInterval(us: Int) {
        val old = _state.value.reportIntervalUs
        write({ it.copy(reportIntervalUs = us) }, { it.copy(reportIntervalUs = old) }) {
            it.setParameter(PARAM_REPORT_INTERVAL, us)
        }
    }

    fun setRumble(percent: Int) {
        val old = _state.value.rumble
        write({ it.copy(rumble = percent) }, { it.copy(rumble = old) }) {
            it.setParameter(PARAM_RUMBLE, percent)
        }
    }

    fun loadDiagnostics() {
        viewModelScope.launch {
            val gamepad = Handheld.gamepad
            val info = gamepad.call { it.getFirmwareInfo() }.getOrNull()
            val stats = gamepad.call { it.getStats() }.getOrNull()
            val text = listOfNotNull(info, stats).joinToString("\n\n")
            _state.update { it.copy(diagnostics = text) }
        }
    }

    fun clearDiagnostics() {
        _state.update { it.copy(diagnostics = null) }
    }

    fun setIgnoreMask(mask: Int) {
        val old = _state.value.ignoreMask
        write({ it.copy(ignoreMask = mask) }, { it.copy(ignoreMask = old) }) {
            it.setIgnoreMask(mask)
        }
    }

    fun setAynAction(key: String, action: Int) {
        _state.update {
            when (key) {
                ThorSettings.AYN_BUTTON_PRESS -> it.copy(aynPress = action)
                ThorSettings.AYN_BUTTON_LONG_PRESS -> it.copy(aynLongPress = action)
                else -> it.copy(aynDoublePress = action)
            }
        }
        viewModelScope.launch(Dispatchers.IO) { ThorSettings.putInt(cr, key, action) }
    }

    companion object {
        const val LAYOUT_XBOX = "xbox"
        const val LAYOUT_NINTENDO = "nintendo"
        const val LAYOUT_SWITCH = "switch"

        const val TRIGGER_BOTH = "both"
        const val TRIGGER_ANALOG = "analog"
        const val TRIGGER_DIGITAL = "digital"

        private const val FULL_SCALE = 32767

        /** Press points: quarter, half, three quarters and full press (90 %, like AynParts). */
        val THRESHOLDS = listOf(8192, 16384, 24576, 29491)

        /** The release point sits 10 % of the travel below the press point. */
        const val THRESHOLD_HYSTERESIS = FULL_SCALE / 10

        const val PARAM_REPORT_INTERVAL = "report_interval_us"

        /** Report intervals in µs: 250, 500 (the default) and 1000 Hz. */
        val REPORT_INTERVALS = listOf(4000, 2000, 1000)

        /** Rumble on the LRA, percent of its full amplitude (thor-gamepad). */
        const val PARAM_RUMBLE = "rumble_strength"

        /** Off, light, medium and full (the default). */
        val RUMBLE_LEVELS = listOf(0, 40, 70, 100)

        /** Masks from AynParts: none, all, buttons, triggers, sticks, triggers and sticks. */
        val IGNORE_MASKS = listOf(0x0, 0xFFFFF, 0xFFFF, 0x30000, 0xC0000, 0xF0000)
    }
}
