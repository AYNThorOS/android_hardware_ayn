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
        val threshold: Int? = null,
        val mappable: List<String> = emptyList(),
        val m1: String? = null,
        val m2: String? = null,
        val ignoreMask: Int? = null,
        val firmware: String? = null,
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
            val (long, double) =
                withContext(Dispatchers.IO) {
                    ThorSettings.getInt(
                        cr,
                        ThorSettings.AYN_BUTTON_LONG_PRESS,
                        ThorSettings.AYN_LONG_PRESS_DEFAULT,
                    ) to
                        ThorSettings.getInt(
                            cr,
                            ThorSettings.AYN_BUTTON_DOUBLE_PRESS,
                            ThorSettings.AYN_DOUBLE_PRESS_DEFAULT,
                        )
                }
            _state.update { it.copy(aynLongPress = long, aynDoublePress = double) }

            if (!Handheld.gamepad.isDeclared()) {
                _state.update { it.copy(available = false) }
                return@launch
            }
            // Each node may be missing on some boards (EX_UNSUPPORTED_OPERATION): read them
            // one by one so one missing node doesn't hide the others.
            val gamepad = Handheld.gamepad
            val layout = gamepad.call { it.getLayout() }.getOrNull()
            val trigger = gamepad.call { it.getTriggerMode() }.getOrNull()
            val threshold = gamepad.call { it.getDigitalTriggerThreshold() }.getOrNull()
            val mappable =
                gamepad.call { it.getMappableFunctions()?.toList().orEmpty() }.getOrNull()
            val m1 = gamepad.call { it.getMButtonFunction(M1) }.getOrNull()
            val m2 = gamepad.call { it.getMButtonFunction(M2) }.getOrNull()
            val mask = gamepad.call { it.getIgnoreMask() }.getOrNull()
            val firmware = gamepad.call { it.getFirmwareVersion() }.getOrNull()
            _state.update {
                it.copy(
                    available = true,
                    layout = layout,
                    triggerMode = trigger,
                    threshold = threshold,
                    mappable = mappable.orEmpty(),
                    m1 = m1,
                    m2 = m2,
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

    fun setThreshold(threshold: Int) {
        val old = _state.value.threshold
        write({ it.copy(threshold = threshold) }, { it.copy(threshold = old) }) {
            it.setDigitalTriggerThreshold(threshold)
        }
    }

    fun setMButton(button: Int, function: String) {
        val old = if (button == M1) _state.value.m1 else _state.value.m2
        write(
            { if (button == M1) it.copy(m1 = function) else it.copy(m2 = function) },
            { if (button == M1) it.copy(m1 = old) else it.copy(m2 = old) },
        ) {
            it.setMButtonFunction(button, function)
        }
    }

    fun setIgnoreMask(mask: Int) {
        val old = _state.value.ignoreMask
        write({ it.copy(ignoreMask = mask) }, { it.copy(ignoreMask = old) }) {
            it.setIgnoreMask(mask)
        }
    }

    fun setAynAction(key: String, action: Int) {
        _state.update {
            if (key == ThorSettings.AYN_BUTTON_LONG_PRESS) it.copy(aynLongPress = action)
            else it.copy(aynDoublePress = action)
        }
        viewModelScope.launch(Dispatchers.IO) { ThorSettings.putInt(cr, key, action) }
    }

    companion object {
        const val M1 = 0
        const val M2 = 1

        const val LAYOUT_XBOX = "xbox"
        const val LAYOUT_NINTENDO = "nintendo"

        const val TRIGGER_BOTH = "both"
        const val TRIGGER_ANALOG = "analog"
        const val TRIGGER_DIGITAL = "digital"

        /** Values from AynParts: quarter, half, three quarters and full press. */
        val THRESHOLDS = listOf(63, 127, 189, 230)

        /** Masks from AynParts: none, all, buttons, triggers, sticks, triggers and sticks. */
        val IGNORE_MASKS = listOf(0x0, 0xFFFFF, 0xFFFF, 0x30000, 0xC0000, 0xF0000)
    }
}
