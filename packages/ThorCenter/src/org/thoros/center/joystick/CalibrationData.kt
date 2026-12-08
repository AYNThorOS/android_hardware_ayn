/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

/**
 * One stick, in raw units (IGamepad.getRawAxes). [deadzone] is a share of the full radius,
 * 0..16384 of 32768.
 */
data class StickCalibration(
    val centerX: Int,
    val centerY: Int,
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int,
    val deadzone: Int,
)

/** One trigger, in raw units: the reading at rest and fully pressed (either may be larger). */
data class TriggerCalibration(val rest: Int, val pressed: Int)

/** The whole calibration, in the order of IGamepad.getCalibration / setCalibration. */
data class Calibration(
    val left: StickCalibration,
    val right: StickCalibration,
    val leftTrigger: TriggerCalibration,
    val rightTrigger: TriggerCalibration,
) {
    fun toValues(): IntArray =
        intArrayOf(
            left.centerX,
            left.centerY,
            left.minX,
            left.maxX,
            left.minY,
            left.maxY,
            left.deadzone,
            right.centerX,
            right.centerY,
            right.minX,
            right.maxX,
            right.minY,
            right.maxY,
            right.deadzone,
            leftTrigger.rest,
            leftTrigger.pressed,
            rightTrigger.rest,
            rightTrigger.pressed,
        )

    companion object {
        const val VALUES = 18
    }
}
