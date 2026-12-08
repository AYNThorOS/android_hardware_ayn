/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

/**
 * Raw units are those of IGamepad.getRawAxes: sticks -32767..32767 before calibration, triggers
 * 0..65535 (the 12-bit ADC reading x 16).
 */
object JoystickConstants {
    const val POLL_INTERVAL_MS = 16L // ~60 Hz

    // The driver's defaults until a calibration is saved, for display normalization.
    const val DEFAULT_STICK_RANGE = 30000
    const val DEFAULT_TRIGGER_REST = 23680

    // How long each step waits before even checking readiness
    const val PHASE_CENTER_MIN_DURATION_MS = 2000L
    const val PHASE_RANGE_MIN_DURATION_MS = 3000L
    const val PHASE_DEADZONE_MIN_DURATION_MS = 2000L
    const val PHASE_TRIGGER_REST_MIN_DURATION_MS = 2000L
    const val PHASE_TRIGGER_PRESS_MIN_DURATION_MS = 2000L

    // A reading is steady when its standard deviation over the window stays below this.
    const val STICK_MAX_STDDEV = 400.0
    const val TRIGGER_MAX_STDDEV = 160.0

    // Each direction must reach this far from the centre (the driver needs 1024).
    const val RANGE_MIN_DIRECTIONAL = 8192
    // Far enough from the centre to count as "not resting"
    const val MOVEMENT_THRESHOLD = 6000

    // Each end of a stick range is pulled in by this share, so full scale is always reachable.
    const val RANGE_MARGIN = 0.03f

    // Dead zone: the worst resting offset times this, as a share of the full radius (Q15),
    // between 2 % and 15 %.
    const val DEADZONE_NOISE_MULTIPLIER = 1.5f
    const val MIN_DEADZONE = 655
    const val MAX_DEADZONE = 4915
    const val Q15_ONE = 32768

    // Triggers. Travel needed from rest to the deepest press (the driver needs 256).
    const val TRIGGER_MIN_TRAVEL = 4096
    // Each end is pulled in by this share of the travel, so a released trigger reads 0 and a
    // full press reaches the top even when the trigger doesn't travel quite as far every time.
    // The rest position drifts by several percent over time, so the rest end gets more room.
    const val TRIGGER_REST_MARGIN = 0.10f
    const val TRIGGER_FULL_MARGIN = 0.03f
}
