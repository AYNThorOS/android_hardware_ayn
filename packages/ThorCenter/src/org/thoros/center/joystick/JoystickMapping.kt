/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

object JoystickMapping {
    /**
     * Applies calibration to a raw axis value, returning -1.0..1.0. Anything inside the deadzone
     * snaps to 0; outside it ramps linearly. Hardware axes run opposite to screen, so the value is
     * negated.
     */
    fun mapAxis(raw: Int, cal: AxisCalibration): Float {
        val centered = -(raw - cal.center)
        if (kotlin.math.abs(centered) <= cal.deadzone) return 0f

        return if (centered < 0) {
            val range = (cal.max - cal.center).coerceAtLeast(1)
            val adjusted = centered + cal.deadzone
            (adjusted.toFloat() / (range - cal.deadzone)).coerceIn(-1f, 0f)
        } else {
            val range = (cal.center - cal.min).coerceAtLeast(1)
            val adjusted = centered - cal.deadzone
            (adjusted.toFloat() / (range - cal.deadzone)).coerceIn(0f, 1f)
        }
    }

    /** Quick normalization using kernel defaults, for the live visualizer. */
    fun normalizeAxis(raw: Int): Float {
        return (-raw.toFloat() / JoystickConstants.DEFAULT_STICK_MAX).coerceIn(-1f, 1f)
    }

    /**
     * Applies a trigger calibration like the driver's moorechip_map_trigger_val(), returning 0.0
     * at [max] (at rest) to 1.0 at [min] (fully pressed). [min] may be above [max].
     */
    fun mapTrigger(raw: Int, min: Int, max: Int): Float {
        if (max == min) return 0f
        val clamped = raw.coerceIn(minOf(min, max), maxOf(min, max))
        return (max - clamped).toFloat() / (max - min)
    }

    /** Quick trigger normalization using the kernel's default range, for the live visualizer. */
    fun normalizeTrigger(raw: Int): Float =
        mapTrigger(raw, 0, JoystickConstants.DEFAULT_TRIGGER_MAX)
}
