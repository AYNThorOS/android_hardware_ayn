/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import androidx.annotation.StringRes
import org.thoros.center.R

sealed class CalibrationPhase {
    /** The phase's heading. */
    @get:StringRes
    val titleRes: Int
        get() =
            when (this) {
                Center -> R.string.calibration_phase_center_title
                RangeLeft -> R.string.calibration_phase_range_left_title
                RangeRight -> R.string.calibration_phase_range_right_title
                DeadzoneLeft -> R.string.calibration_phase_deadzone_left_title
                DeadzoneRight -> R.string.calibration_phase_deadzone_right_title
                TriggerRest -> R.string.calibration_phase_trigger_rest_title
                TriggerPress -> R.string.calibration_phase_trigger_press_title
                Intro -> R.string.calibration_title
                Test -> R.string.calibration_test_title
            }

    /** What to do in the phase. */
    @get:StringRes
    val descriptionRes: Int
        get() =
            when (this) {
                Center -> R.string.calibration_phase_center_desc
                RangeLeft -> R.string.calibration_phase_range_left_desc
                RangeRight -> R.string.calibration_phase_range_right_desc
                DeadzoneLeft -> R.string.calibration_phase_deadzone_left_desc
                DeadzoneRight -> R.string.calibration_phase_deadzone_right_desc
                TriggerRest -> R.string.calibration_phase_trigger_rest_desc
                TriggerPress -> R.string.calibration_phase_trigger_press_desc
                Intro -> R.string.calibration_intro_description
                Test -> R.string.calibration_test_desc
            }

    data object Intro : CalibrationPhase()

    data object Center : CalibrationPhase()

    data object RangeLeft : CalibrationPhase()

    data object RangeRight : CalibrationPhase()

    data object DeadzoneLeft : CalibrationPhase()

    data object DeadzoneRight : CalibrationPhase()

    data object TriggerRest : CalibrationPhase()

    data object TriggerPress : CalibrationPhase()

    data object Test : CalibrationPhase()
}

data class CalibrationUiState(
    val phase: CalibrationPhase = CalibrationPhase.Intro,
    val readyToAdvance: Boolean = false,
    val currentSample: JoystickSample? = null,
    val calibration: Calibration? = null,
    val mappedLeftX: Float = 0f,
    val mappedLeftY: Float = 0f,
    val mappedRightX: Float = 0f,
    val mappedRightY: Float = 0f,
    val rawLeftX: Float = 0f,
    val rawLeftY: Float = 0f,
    val rawRightX: Float = 0f,
    val rawRightY: Float = 0f,
    val mappedLeftTrigger: Float = 0f,
    val mappedRightTrigger: Float = 0f,
    val rawLeftTrigger: Float = 0f,
    val rawRightTrigger: Float = 0f,
    /** The calibration is being written to the gamepad HAL. */
    val saving: Boolean = false,
    /** Deadzone steps: how many times the stick was released so far. */
    val releases: Int = 0,
)
