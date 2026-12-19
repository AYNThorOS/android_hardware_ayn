/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.UiMessages
import vendor.ayn.hardware.handheld.NpuState

/** The NPU switch (IPerformance version 4): the Hexagon compute DSP, off by default. */
class NpuViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        /** Null until known; false if the HAL or the DSP is missing. */
        val available: Boolean? = null,
        val enabled: Boolean = false,
        val npuState: Int = NpuState.OFF,
        /** A start or stop is in progress. */
        val busy: Boolean = false,
        val disabledByCrashGuard: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (!Handheld.performance.isDeclared()) {
                _state.update { it.copy(available = false) }
                return@launch
            }
            Handheld.performance
                .call { hal ->
                    // Older HALs (version 3 and earlier) don't have the NPU calls.
                    if (hal.interfaceVersion < 4) return@call null
                    Triple(hal.isNpuEnabled(), hal.getNpuState(), hal.wasNpuDisabledByCrashGuard())
                }
                .onSuccess { result ->
                    _state.update {
                        if (result == null) {
                            it.copy(available = false)
                        } else {
                            val (enabled, npuState, guard) = result
                            it.copy(
                                available = npuState != NpuState.UNAVAILABLE,
                                enabled = enabled,
                                npuState = npuState,
                                disabledByCrashGuard = guard,
                            )
                        }
                    }
                }
                .onFailure { _state.update { it.copy(available = it.available ?: false) } }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (_state.value.busy) return
        _state.update { it.copy(enabled = enabled, busy = true) }
        viewModelScope.launch {
            Handheld.performance
                .call { it.setNpuEnabled(enabled) }
                .onFailure {
                    UiMessages.post(
                        if (it is IllegalStateException) R.string.npu_start_failed
                        else R.string.error_apply
                    )
                }
            _state.update { it.copy(busy = false) }
            refresh()
        }
    }
}
