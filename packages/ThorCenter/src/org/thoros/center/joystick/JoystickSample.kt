/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

/** One uncalibrated sample, in raw units (see [JoystickConstants]). */
data class JoystickSample(
    val leftX: Int,
    val leftY: Int,
    val rightX: Int,
    val rightY: Int,
    val leftTrigger: Int,
    val rightTrigger: Int,
) {
    companion object {
        /**
         * Parses IGamepad.getRawAxes(): buttons, left X, left Y, right X, right Y, left trigger,
         * right trigger.
         */
        fun fromRawAxes(raw: IntArray?): JoystickSample? {
            if (raw == null || raw.size < 7) return null
            return JoystickSample(raw[1], raw[2], raw[3], raw[4], raw[5], raw[6])
        }
    }
}
