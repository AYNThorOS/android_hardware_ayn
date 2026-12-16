/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.UiMessages
import vendor.ayn.hardware.handheld.FanCurvePoint
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.IFan

data class CurvePoint(val temperature: Int, val duty: Int)

data class FanLive(val temperatureMilliC: Int, val duty: Int, val rpm: Int)

class CoolingViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val available: Boolean? = null,
        val mode: Int = FanMode.AUTO,
        /** Curves of AUTO, QUIET, BALANCED, PERFORMANCE and CUSTOM. */
        val curves: Map<Int, List<CurvePoint>> = emptyMap(),
        val fixedDuty: Int = 60,
        val stopBelow: Boolean = false,
        /** The selected point of the custom curve. */
        val selected: Int = 0,
        /** Keep cool while charging; null when the HAL can't (before V3). */
        val coolWhileCharging: Boolean? = null,
        /** The fan runs faster than its mode right now because of the charger. */
        val coolingForCharger: Boolean = false,
    ) {
        /**
         * Whether the mode runs the fan at least as fast as Auto at each of Auto's points, so
         * keeping cool while charging changes nothing (the HAL's rule, in percent).
         */
        fun coversAuto(): Boolean {
            if (mode == FanMode.AUTO) return true
            val auto = curves[FanMode.AUTO].orEmpty()
            if (auto.isEmpty()) return false
            return auto.all { dutyAt(it.temperature) + 0.5 >= it.duty }
        }

        private fun dutyAt(celsius: Int): Double {
            if (mode == FanMode.FIXED) return fixedDuty.toDouble()
            val curve = curves[mode].orEmpty()
            if (curve.isEmpty()) return 0.0
            if (stopBelow && celsius < curve.first().temperature) return 0.0
            if (celsius <= curve.first().temperature) return curve.first().duty.toDouble()
            if (celsius >= curve.last().temperature) return curve.last().duty.toDouble()
            val hi = curve.indexOfFirst { it.temperature >= celsius }
            val a = curve[hi - 1]
            val b = curve[hi]
            return a.duty + (b.duty - a.duty).toDouble() * (celsius - a.temperature) /
                (b.temperature - a.temperature)
        }

        fun curveOf(mode: Int): List<CurvePoint> =
            if (mode == FanMode.FIXED) {
                listOf(
                    CurvePoint(IFan.MIN_TEMPERATURE_CELSIUS, fixedDuty),
                    CurvePoint(IFan.MAX_TEMPERATURE_CELSIUS, fixedDuty),
                )
            } else {
                curves[mode].orEmpty()
            }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val live: StateFlow<FanLive?> =
        flow {
                while (true) {
                    emit(
                        Handheld.fan
                            .call { it.getStatus() }
                            .getOrNull()
                            ?.let { FanLive(it.temperatureMilliCelsius, it.dutyPercent, it.rpm) }
                    )
                    delay(LIVE_INTERVAL_MS)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), null)

    private var curveJob: Job? = null
    private var fixedJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (!Handheld.fan.isDeclared()) {
                _state.value = State(available = false)
                return@launch
            }
            Handheld.fan
                .call { fan ->
                    val curves =
                        PRESET_MODES.associateWith { mode ->
                            fan.getCurve(mode)
                                ?.map { CurvePoint(it.temperatureCelsius, it.dutyPercent) }
                                .orEmpty()
                        }
                    // V3: a HAL of an older build doesn't have these.
                    val (coolWhileCharging, coolingForCharger) =
                        try {
                            fan.isCoolWhileChargingEnabled() to fan.isCoolingForCharger()
                        } catch (e: Exception) {
                            Log.i(TAG, "No fan setting for charging", e)
                            null to false
                        }
                    State(
                        available = true,
                        mode = fan.getMode(),
                        curves = curves,
                        fixedDuty = fan.getFixedDutyPercent(),
                        stopBelow = fan.isStopBelowCurveEnabled(),
                        selected = _state.value.selected,
                        coolWhileCharging = coolWhileCharging,
                        coolingForCharger = coolingForCharger,
                    )
                }
                .onSuccess { _state.value = it }
                .onFailure { _state.update { it.copy(available = it.available ?: false) } }
        }
    }

    fun setMode(mode: Int) {
        val old = _state.value.mode
        if (old == mode) return
        _state.update { it.copy(mode = mode) }
        viewModelScope.launch {
            Handheld.fan
                .call { it.setMode(mode) }
                .onFailure {
                    _state.update { it.copy(mode = old) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    /** Copies the current preset into the custom curve and switches to it. */
    fun copyToCustom() {
        val s = _state.value
        val curve = s.curveOf(s.mode)
        if (curve.size < IFan.MIN_CURVE_POINTS) return
        _state.update {
            it.copy(
                mode = FanMode.CUSTOM,
                curves = it.curves + (FanMode.CUSTOM to curve),
                selected = 0,
            )
        }
        curveJob?.cancel()
        viewModelScope.launch {
            Handheld.fan
                .call {
                    it.setCustomCurve(curve.toAidl())
                    it.setMode(FanMode.CUSTOM)
                }
                .onFailure {
                    UiMessages.post(R.string.error_apply)
                    refresh()
                }
        }
    }

    fun selectPoint(index: Int) {
        _state.update { it.copy(selected = index) }
    }

    /**
     * Moves the selected custom point by [dTemp] °C and [dDuty] %, keeping the curve valid:
     * temperatures strictly increasing within the HAL's range, duty cycles non-decreasing.
     */
    fun nudge(dTemp: Int, dDuty: Int) {
        val s = _state.value
        val curve = s.curves[FanMode.CUSTOM]?.toMutableList() ?: return
        if (curve.isEmpty()) return
        val i = s.selected.coerceIn(curve.indices)
        val p = curve[i]
        val tLow = if (i > 0) curve[i - 1].temperature + 1 else IFan.MIN_TEMPERATURE_CELSIUS
        val tHigh =
            if (i < curve.size - 1) curve[i + 1].temperature - 1 else IFan.MAX_TEMPERATURE_CELSIUS
        val dLow = if (i > 0) curve[i - 1].duty else 0
        val dHigh = if (i < curve.size - 1) curve[i + 1].duty else 100
        val moved =
            CurvePoint(
                temperature = clampOrKeep(p.temperature + dTemp, tLow, tHigh, p.temperature),
                duty = clampOrKeep(p.duty + dDuty, dLow, dHigh, p.duty),
            )
        if (moved == p) return
        curve[i] = moved
        _state.update { it.copy(curves = it.curves + (FanMode.CUSTOM to curve.toList())) }
        curveJob?.cancel()
        curveJob =
            viewModelScope.launch {
                delay(WRITE_DEBOUNCE_MS)
                Handheld.fan
                    .call { it.setCustomCurve(curve.toAidl()) }
                    .onFailure {
                        UiMessages.post(R.string.error_apply)
                        refresh()
                    }
            }
    }

    fun setFixedDuty(percent: Int) {
        val value = percent.coerceIn(MIN_FIXED_DUTY, 100)
        if (value == _state.value.fixedDuty) return
        _state.update { it.copy(fixedDuty = value) }
        fixedJob?.cancel()
        fixedJob =
            viewModelScope.launch {
                delay(WRITE_DEBOUNCE_MS)
                Handheld.fan
                    .call { it.setFixedDutyPercent(value) }
                    .onFailure {
                        UiMessages.post(R.string.error_apply)
                        refresh()
                    }
            }
    }

    fun setStopBelow(enabled: Boolean) {
        _state.update { it.copy(stopBelow = enabled) }
        viewModelScope.launch {
            Handheld.fan
                .call { it.setStopBelowCurveEnabled(enabled) }
                .onFailure {
                    _state.update { it.copy(stopBelow = !enabled) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    /** Keep cool while charging (true) or follow the fan mode (false). */
    fun setCoolWhileCharging(enabled: Boolean) {
        val old = _state.value.coolWhileCharging ?: return
        _state.update { it.copy(coolWhileCharging = enabled) }
        viewModelScope.launch {
            Handheld.fan
                .call { it.setCoolWhileChargingEnabled(enabled) }
                .onSuccess {
                    // A mirror for search and others; the HAL's setting is what applies.
                    withContext(Dispatchers.IO) {
                        ThorSettings.putInt(
                            getApplication<Application>().contentResolver,
                            ThorSettings.FAN_WHILE_CHARGING,
                            if (enabled) 1 else 0,
                        )
                    }
                    refresh()
                }
                .onFailure {
                    _state.update { it.copy(coolWhileCharging = old) }
                    UiMessages.post(R.string.error_apply)
                }
        }
    }

    private fun List<CurvePoint>.toAidl(): Array<FanCurvePoint> =
        map {
                FanCurvePoint().apply {
                    temperatureCelsius = it.temperature
                    dutyPercent = it.duty
                }
            }
            .toTypedArray()

    private fun clampOrKeep(value: Int, low: Int, high: Int, keep: Int): Int =
        if (low > high) keep else value.coerceIn(low, high)

    companion object {
        val PRESET_MODES =
            listOf(
                FanMode.AUTO,
                FanMode.QUIET,
                FanMode.BALANCED,
                FanMode.PERFORMANCE,
                FanMode.CUSTOM,
            )
        const val MIN_FIXED_DUTY = 20
        const val WRITE_DEBOUNCE_MS = 150L
        private const val TAG = "ThorCooling"
    }
}
