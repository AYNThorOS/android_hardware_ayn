/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import kotlin.math.sqrt

/**
 * Previews what the gamepad firmware reports for a calibration (stick_calibrate and
 * trigger_calibrate in src/stickmath.c of github.com/AYNThorOS/thor-gamepad-mcu). Raw values
 * already have the output's direction: X grows to the right and Y downwards, like the screen.
 */
object JoystickMapping {
    /**
     * A stick position, -1.0..1.0 per axis: each half axis is scaled to its own range, a round
     * dead zone snaps to the centre, and the distance from it is rescaled so full scale is
     * still reached.
     */
    fun mapStick(x: Int, y: Int, cal: StickCalibration): Pair<Float, Float> {
        val nx = normalise(x, cal.centerX, cal.minX, cal.maxX)
        val ny = normalise(y, cal.centerY, cal.minY, cal.maxY)
        val r = sqrt(nx * nx + ny * ny)
        val dz = cal.deadzone.toFloat() / JoystickConstants.Q15_ONE
        if (r <= dz || dz >= 1f) return 0f to 0f
        val r2 = ((r - dz) / (1f - dz)).coerceAtMost(1f)
        return (nx * r2 / r).coerceIn(-1f, 1f) to (ny * r2 / r).coerceIn(-1f, 1f)
    }

    private fun normalise(v: Int, c: Int, lo: Int, hi: Int): Float {
        val d = v - c
        val n =
            if (d >= 0) {
                if (hi > c) d.toFloat() / (hi - c) else 0f
            } else {
                if (c > lo) d.toFloat() / (c - lo) else 0f
            }
        return n.coerceIn(-SQRT2, SQRT2)
    }

    /** A raw axis scaled by the driver's default range, for the live visualizer. */
    fun normalizeAxis(raw: Int): Float =
        (raw.toFloat() / JoystickConstants.DEFAULT_STICK_RANGE).coerceIn(-1f, 1f)

    /** 0.0 at rest to 1.0 fully pressed. */
    fun mapTrigger(raw: Int, cal: TriggerCalibration): Float {
        if (cal.rest == cal.pressed) return 0f
        return ((cal.rest - raw).toFloat() / (cal.rest - cal.pressed)).coerceIn(0f, 1f)
    }

    /** A raw trigger mapped with the driver's default calibration, for the live visualizer. */
    fun normalizeTrigger(raw: Int): Float =
        mapTrigger(raw, TriggerCalibration(rest = JoystickConstants.DEFAULT_TRIGGER_REST, pressed = 0))

    private const val SQRT2 = 1.4142135f
}
