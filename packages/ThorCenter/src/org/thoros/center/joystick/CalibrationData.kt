/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

data class AxisCalibration(val center: Int, val min: Int, val max: Int, val deadzone: Int)

data class TriggerCalibration(
    val leftMin: Int,
    val leftMax: Int,
    val rightMin: Int,
    val rightMax: Int,
) {
    companion object {
        /** Parses the trigger part of the kernel's 20-field sysfs format. Null on bad input. */
        fun fromSysfsString(s: String): TriggerCalibration? {
            val ints = CalibrationData.parseSysfsString(s) ?: return null
            return TriggerCalibration(
                leftMin = ints[16],
                leftMax = ints[17],
                rightMin = ints[18],
                rightMax = ints[19],
            )
        }
    }
}

data class CalibrationData(
    val leftX: AxisCalibration,
    val leftY: AxisCalibration,
    val rightX: AxisCalibration,
    val rightY: AxisCalibration,
) {
    /**
     * Serializes to the kernel's 20-field sysfs format. Triggers aren't calibrated by the wizard,
     * so their calibration has to be provided by the caller.
     */
    fun toSysfsString(triggers: TriggerCalibration): String =
        listOf(
                leftX.min,
                leftX.max,
                leftX.center,
                leftX.deadzone,
                leftY.min,
                leftY.max,
                leftY.center,
                leftY.deadzone,
                rightX.min,
                rightX.max,
                rightX.center,
                rightX.deadzone,
                rightY.min,
                rightY.max,
                rightY.center,
                rightY.deadzone,
                triggers.leftMin,
                triggers.leftMax,
                triggers.rightMin,
                triggers.rightMax,
            )
            .joinToString(":")

    companion object {
        private const val EXPECTED_VALUES = 20

        /** Splits the kernel's 20-field sysfs format into integers. Returns null on bad input. */
        fun parseSysfsString(s: String): List<Int>? {
            val parts = s.trim().split(":")
            if (parts.size != EXPECTED_VALUES) return null
            val ints = parts.mapNotNull { it.trim().toIntOrNull() }
            return ints.takeIf { it.size == EXPECTED_VALUES }
        }

        /** Parses the stick part of the kernel's 20-field sysfs format. Null on bad input. */
        fun fromSysfsString(s: String): CalibrationData? {
            val ints = parseSysfsString(s) ?: return null

            return CalibrationData(
                leftX =
                    AxisCalibration(
                        min = ints[0],
                        max = ints[1],
                        center = ints[2],
                        deadzone = ints[3],
                    ),
                leftY =
                    AxisCalibration(
                        min = ints[4],
                        max = ints[5],
                        center = ints[6],
                        deadzone = ints[7],
                    ),
                rightX =
                    AxisCalibration(
                        min = ints[8],
                        max = ints[9],
                        center = ints[10],
                        deadzone = ints[11],
                    ),
                rightY =
                    AxisCalibration(
                        min = ints[12],
                        max = ints[13],
                        center = ints[14],
                        deadzone = ints[15],
                    ),
            )
        }
    }
}
