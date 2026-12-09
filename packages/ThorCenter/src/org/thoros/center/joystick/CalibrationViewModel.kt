/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CalibrationViewModel(application: Application) : AndroidViewModel(application) {
    private val sampler = JoystickSampler()
    private var engine = CalibrationEngine()

    private val _uiState = MutableStateFlow(CalibrationUiState())
    val uiState: StateFlow<CalibrationUiState> = _uiState.asStateFlow()

    private var samplingJob: Job? = null
    private var readyCheckJob: Job? = null

    fun startCalibration() {
        engine = CalibrationEngine()
        startPhase(CalibrationPhase.Center)
    }

    fun advancePhase() {
        when (_uiState.value.phase) {
            CalibrationPhase.Center -> {
                engine.finalizeCenters()
                startPhase(CalibrationPhase.RangeLeft)
            }
            CalibrationPhase.RangeLeft ->
                afterRawRange({ engine.addRawRange(it, leftStick = true) }) {
                    startPhase(CalibrationPhase.RangeRight)
                }
            CalibrationPhase.RangeRight ->
                afterRawRange({ engine.addRawRange(it, leftStick = false) }) {
                    startPhase(CalibrationPhase.DeadzoneLeft)
                }
            CalibrationPhase.DeadzoneLeft -> startPhase(CalibrationPhase.DeadzoneRight)
            CalibrationPhase.DeadzoneRight -> startPhase(CalibrationPhase.TriggerRest)
            CalibrationPhase.TriggerRest -> {
                engine.finalizeTriggerRest()
                startPhase(CalibrationPhase.TriggerPress)
            }
            CalibrationPhase.TriggerPress ->
                afterRawRange({ engine.addRawTriggerRange(it) }) {
                    val calibration = engine.buildResult()
                    _uiState.update {
                        it.copy(phase = CalibrationPhase.Test, calibration = calibration)
                    }
                    startTestSampling()
                }
            else -> {}
        }
    }

    /**
     * Stops sampling, adds the extremes the MCU saw during the phase that ends (it tracks them at
     * its full sensor rate), then runs [next]. Without them, our own samples still count.
     */
    private fun afterRawRange(add: (IntArray) -> Unit, next: () -> Unit) {
        stopJobs()
        _uiState.update { it.copy(readyToAdvance = false) }
        viewModelScope.launch {
            sampler.range()?.let(add)
            next()
        }
    }

    /** Saves the calibration, then calls [onDone] with whether it was applied. */
    fun acceptCalibration(onDone: (Boolean) -> Unit) {
        val calibration = _uiState.value.calibration ?: return
        if (_uiState.value.saving) return
        stopJobs()
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val ok = CalibrationPersistence.save(calibration)
            if (ok) SetupCalibration.cancelReminder(getApplication())
            _uiState.update { it.copy(saving = false) }
            onDone(ok)
        }
    }

    fun retryCalibration() {
        stopJobs()
        engine = CalibrationEngine()
        _uiState.value = CalibrationUiState(phase = CalibrationPhase.Intro)
    }

    private fun startPhase(phase: CalibrationPhase) {
        stopJobs()

        val minDuration =
            when (phase) {
                CalibrationPhase.Center -> JoystickConstants.PHASE_CENTER_MIN_DURATION_MS
                CalibrationPhase.RangeLeft,
                CalibrationPhase.RangeRight -> JoystickConstants.PHASE_RANGE_MIN_DURATION_MS
                CalibrationPhase.DeadzoneLeft,
                CalibrationPhase.DeadzoneRight -> JoystickConstants.PHASE_DEADZONE_MIN_DURATION_MS
                CalibrationPhase.TriggerRest -> JoystickConstants.PHASE_TRIGGER_REST_MIN_DURATION_MS
                CalibrationPhase.TriggerPress ->
                    JoystickConstants.PHASE_TRIGGER_PRESS_MIN_DURATION_MS
                else -> 0L
            }

        _uiState.update { it.copy(phase = phase, readyToAdvance = false, releases = 0) }

        if (minDuration > 0) {
            when (phase) {
                CalibrationPhase.RangeLeft,
                CalibrationPhase.RangeRight,
                CalibrationPhase.TriggerPress -> viewModelScope.launch { sampler.resetRange() }
                else -> {}
            }
            startSampling(phase)
            startReadyCheck(phase, minDuration)
        }
    }

    private fun startReadyCheck(phase: CalibrationPhase, minDurationMs: Long) {
        readyCheckJob =
            viewModelScope.launch {
                delay(minDurationMs) // let the user read the instructions first

                while (true) {
                    val ready =
                        when (phase) {
                            CalibrationPhase.Center -> engine.isCenterReady()
                            CalibrationPhase.RangeLeft -> engine.isRangeLeftReady()
                            CalibrationPhase.RangeRight -> engine.isRangeRightReady()
                            CalibrationPhase.DeadzoneLeft -> engine.isDeadzoneLeftReady()
                            CalibrationPhase.DeadzoneRight -> engine.isDeadzoneRightReady()
                            CalibrationPhase.TriggerRest -> engine.isTriggerRestReady()
                            CalibrationPhase.TriggerPress -> engine.isTriggerPressReady()
                            else -> false
                        }
                    if (ready) {
                        _uiState.update { it.copy(readyToAdvance = true) }
                        break
                    }
                    delay(200L)
                }
            }
    }

    private fun startSampling(phase: CalibrationPhase) {
        samplingJob =
            viewModelScope.launch {
                sampler.samples().collect { sample ->
                    val releases =
                        when (phase) {
                            CalibrationPhase.DeadzoneLeft -> engine.deadzoneLeftReleases()
                            CalibrationPhase.DeadzoneRight -> engine.deadzoneRightReleases()
                            else -> 0
                        }
                    _uiState.update { it.copy(currentSample = sample, releases = releases) }
                    when (phase) {
                        CalibrationPhase.Center -> engine.addCenterSample(sample)
                        CalibrationPhase.RangeLeft -> engine.addRangeLeftSample(sample)
                        CalibrationPhase.RangeRight -> engine.addRangeRightSample(sample)
                        CalibrationPhase.DeadzoneLeft -> engine.addDeadzoneLeftSample(sample)
                        CalibrationPhase.DeadzoneRight -> engine.addDeadzoneRightSample(sample)
                        CalibrationPhase.TriggerRest -> engine.addTriggerRestSample(sample)
                        CalibrationPhase.TriggerPress -> engine.addTriggerPressSample(sample)
                        else -> {}
                    }
                }
            }
    }

    private fun startTestSampling() {
        val cal = _uiState.value.calibration ?: return
        samplingJob =
            viewModelScope.launch {
                sampler.samples().collect { sample ->
                    val (lx, ly) = JoystickMapping.mapStick(sample.leftX, sample.leftY, cal.left)
                    val (rx, ry) = JoystickMapping.mapStick(sample.rightX, sample.rightY, cal.right)
                    _uiState.update {
                        it.copy(
                            currentSample = sample,
                            mappedLeftX = lx,
                            mappedLeftY = ly,
                            mappedRightX = rx,
                            mappedRightY = ry,
                            rawLeftX = JoystickMapping.normalizeAxis(sample.leftX),
                            rawLeftY = JoystickMapping.normalizeAxis(sample.leftY),
                            rawRightX = JoystickMapping.normalizeAxis(sample.rightX),
                            rawRightY = JoystickMapping.normalizeAxis(sample.rightY),
                            mappedLeftTrigger =
                                JoystickMapping.mapTrigger(sample.leftTrigger, cal.leftTrigger),
                            mappedRightTrigger =
                                JoystickMapping.mapTrigger(sample.rightTrigger, cal.rightTrigger),
                            rawLeftTrigger = JoystickMapping.normalizeTrigger(sample.leftTrigger),
                            rawRightTrigger = JoystickMapping.normalizeTrigger(sample.rightTrigger),
                        )
                    }
                }
            }
    }

    private fun stopJobs() {
        samplingJob?.cancel()
        readyCheckJob?.cancel()
        samplingJob = null
        readyCheckJob = null
    }

    override fun onCleared() {
        super.onCleared()
        stopJobs()
    }
}
