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
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.PerformanceProfile

/**
 * The performance profile and its coupling to the fan: as designed, picking a profile also picks
 * the matching fan curve. The user can still choose another fan mode in Cooling afterwards.
 */
object ProfileCoupling {
    fun fanModeFor(profile: Int): Int =
        when (profile) {
            PerformanceProfile.PERFORMANCE -> FanMode.PERFORMANCE
            PerformanceProfile.BATTERY -> FanMode.QUIET
            else -> FanMode.BALANCED
        }

    /** Applies [profile] and its fan mode. Returns false if the profile couldn't be set. */
    suspend fun apply(profile: Int): Boolean {
        if (Handheld.performance.call { it.setProfile(profile) }.isFailure) {
            return false
        }
        if (Handheld.fan.isDeclared()) {
            Handheld.fan
                .call { it.setMode(fanModeFor(profile)) }
                .onFailure { UiMessages.post(R.string.error_apply) }
        }
        return true
    }
}

/** Shared by Overview and Performance (activity-scoped). */
class PerformanceViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val available: Boolean? = null,
        val profile: Int? = null,
        /** Counts completed profile changes, so dependent summaries can re-read. */
        val applied: Int = 0,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (!Handheld.performance.isDeclared()) {
                _state.value = State(available = false)
                return@launch
            }
            Handheld.performance
                .call { it.getProfile() }
                .onSuccess { profile ->
                    _state.update { it.copy(available = true, profile = profile) }
                }
                .onFailure { _state.update { it.copy(available = it.available ?: false) } }
        }
    }

    fun setProfile(profile: Int) {
        val old = _state.value.profile
        if (old == profile) return
        _state.update { it.copy(profile = profile) }
        viewModelScope.launch {
            if (ProfileCoupling.apply(profile)) {
                _state.update { it.copy(applied = it.applied + 1) }
            } else {
                _state.update { it.copy(profile = old) }
                UiMessages.post(R.string.error_apply)
            }
        }
    }
}
