/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.UiMessages
import vendor.ayn.hardware.handheld.LightConfig
import vendor.ayn.hardware.handheld.LightEffect
import vendor.ayn.hardware.handheld.LightZone

data class Light(val effect: Int, val color: Int, val brightness: Int) {
    fun toAidl(): LightConfig =
        LightConfig().also {
            it.effect = effect
            it.color = color
            it.brightnessPercent = brightness
        }

    companion object {
        fun from(config: LightConfig) =
            Light(config.effect, config.color and 0xFFFFFF, config.brightnessPercent)
    }
}

class LightingViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val available: Boolean? = null,
        val enabled: Boolean = false,
        val zones: List<Int> = emptyList(),
        val lights: Map<Int, Light> = emptyMap(),
        /** Each stick has its own colour. */
        val perStick: Boolean = false,
        /** The zone whose colour is being edited when [perStick]. */
        val editing: Int = LightZone.LEFT_STICK,
        val batteryIndicator: Boolean = false,
        val notificationIndicator: Boolean = false,
    ) {
        val first: Light?
            get() = zones.firstOrNull()?.let { lights[it] }

        /** The zones the colour controls write to. */
        val colorZones: List<Int>
            get() = if (perStick) listOf(editing) else zones

        val editedColor: Int?
            get() = lights[if (perStick) editing else zones.firstOrNull() ?: editing]?.color
    }

    private val prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var writeJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (!Handheld.lighting.isDeclared()) {
                _state.value = State(available = false)
                return@launch
            }
            Handheld.lighting
                .call { hal ->
                    val zones = hal.getZones()?.toList().orEmpty()
                    val lights = zones.associateWith { Light.from(hal.getConfig(it)) }
                    val differ = lights.values.distinctBy { it.color }.size > 1
                    State(
                        available = true,
                        enabled = hal.isEnabled(),
                        zones = zones,
                        lights = lights,
                        perStick =
                            zones.size > 1 && (differ || prefs.getBoolean(KEY_PER_STICK, false)),
                        editing = _state.value.editing,
                        batteryIndicator = hal.isBatteryIndicatorEnabled(),
                        notificationIndicator = hal.isNotificationIndicatorEnabled(),
                    )
                }
                .onSuccess { _state.value = it }
                .onFailure { _state.update { it.copy(available = it.available ?: false) } }
        }
    }

    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(enabled = enabled) }
        viewModelScope.launch {
            Handheld.lighting
                .call { it.setEnabled(enabled) }
                .onFailure {
                    _state.update { it.copy(enabled = !enabled) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    fun setEffect(effect: Int) = updateLights(_state.value.zones) { it.copy(effect = effect) }

    fun setBrightness(percent: Int) =
        updateLights(_state.value.zones, debounce = true) { it.copy(brightness = percent) }

    fun setColor(color: Int) =
        updateLights(_state.value.colorZones) { it.copy(color = color and 0xFFFFFF) }

    fun setPerStick(perStick: Boolean) {
        prefs.edit().putBoolean(KEY_PER_STICK, perStick).apply()
        _state.update { it.copy(perStick = perStick) }
        if (!perStick) {
            // Back to one colour: give every stick the colour of the first one.
            val color = _state.value.first?.color ?: return
            updateLights(_state.value.zones) { it.copy(color = color) }
        }
    }

    fun setEditing(zone: Int) {
        _state.update { it.copy(editing = zone) }
    }

    fun setBatteryIndicator(enabled: Boolean) {
        _state.update { it.copy(batteryIndicator = enabled) }
        viewModelScope.launch {
            Handheld.lighting
                .call { it.setBatteryIndicatorEnabled(enabled) }
                .onFailure {
                    _state.update { it.copy(batteryIndicator = !enabled) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    fun setNotificationIndicator(enabled: Boolean) {
        _state.update { it.copy(notificationIndicator = enabled) }
        viewModelScope.launch {
            Handheld.lighting
                .call { it.setNotificationIndicatorEnabled(enabled) }
                .onFailure {
                    _state.update { it.copy(notificationIndicator = !enabled) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    private fun updateLights(
        zones: List<Int>,
        debounce: Boolean = false,
        change: (Light) -> Light,
    ) {
        val s = _state.value
        val updated =
            zones.mapNotNull { zone -> s.lights[zone]?.let { zone to change(it) } }.toMap()
        if (updated.isEmpty()) return
        _state.update { it.copy(lights = it.lights + updated) }
        writeJob?.cancel()
        writeJob =
            viewModelScope.launch {
                if (debounce) delay(WRITE_DEBOUNCE_MS)
                // Write the full current state so a cancelled earlier write isn't lost.
                val current = _state.value.lights
                Handheld.lighting
                    .call { hal ->
                        current.forEach { (zone, light) -> hal.setConfig(zone, light.toAidl()) }
                    }
                    .onFailure {
                        UiMessages.post(R.string.error_apply)
                        refresh()
                    }
            }
    }

    companion object {
        private const val PREFS = "thor_center"
        private const val KEY_PER_STICK = "lighting_per_stick"
        private const val WRITE_DEBOUNCE_MS = 100L

        /** The effects offered in the UI (OFF is the master switch). */
        val EFFECTS =
            listOf(
                LightEffect.STATIC,
                LightEffect.BREATHING,
                LightEffect.SPECTRUM,
                LightEffect.BATTERY_LEVEL,
            )

        fun usesColor(effect: Int) = effect == LightEffect.STATIC || effect == LightEffect.BREATHING
    }
}
