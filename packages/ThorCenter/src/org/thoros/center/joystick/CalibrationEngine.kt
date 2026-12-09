/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Turns the wizard's samples into a [Calibration]. All values are in raw units. */
class CalibrationEngine {
    private val left = StickEngine()
    private val right = StickEngine()
    private val leftTrigger = TriggerEngine()
    private val rightTrigger = TriggerEngine()

    fun addCenterSample(sample: JoystickSample) {
        left.addCenter(sample.leftX, sample.leftY)
        right.addCenter(sample.rightX, sample.rightY)
    }

    // Only the tail end matters; early outliers (accidental bumps) are ignored.
    fun isCenterReady(): Boolean = left.isCenterReady() && right.isCenterReady()

    fun finalizeCenters() {
        left.finalizeCenter()
        right.finalizeCenter()
    }

    fun addRangeLeftSample(sample: JoystickSample) = left.addRange(sample.leftX, sample.leftY)

    fun isRangeLeftReady(): Boolean = left.isRangeReady()

    fun addRangeRightSample(sample: JoystickSample) = right.addRange(sample.rightX, sample.rightY)

    fun isRangeRightReady(): Boolean = right.isRangeReady()

    /**
     * Adds the extremes the MCU tracked at its full sensor rate (IGamepad.getRawRange), which
     * catches peaks between two of our samples.
     */
    fun addRawRange(range: IntArray, leftStick: Boolean) {
        val i = if (leftStick) 0 else 4
        val stick = if (leftStick) left else right
        stick.addRange(range[i], range[i + 2])
        stick.addRange(range[i + 1], range[i + 3])
    }

    fun addDeadzoneLeftSample(sample: JoystickSample) =
        left.addDeadzone(sample.leftX, sample.leftY)

    fun isDeadzoneLeftReady(): Boolean = left.isDeadzoneReady()

    /** How many times the stick of the current deadzone step was released so far. */
    fun deadzoneLeftReleases(): Int = left.releases

    fun deadzoneRightReleases(): Int = right.releases

    fun addDeadzoneRightSample(sample: JoystickSample) =
        right.addDeadzone(sample.rightX, sample.rightY)

    fun isDeadzoneRightReady(): Boolean = right.isDeadzoneReady()

    fun addTriggerRestSample(sample: JoystickSample) {
        leftTrigger.addRest(sample.leftTrigger)
        rightTrigger.addRest(sample.rightTrigger)
    }

    fun isTriggerRestReady(): Boolean = leftTrigger.isRestReady() && rightTrigger.isRestReady()

    fun finalizeTriggerRest() {
        leftTrigger.finalizeRest()
        rightTrigger.finalizeRest()
    }

    fun addTriggerPressSample(sample: JoystickSample) {
        leftTrigger.addPress(sample.leftTrigger)
        rightTrigger.addPress(sample.rightTrigger)
    }

    /** Adds the trigger extremes the MCU tracked (IGamepad.getRawRange). */
    fun addRawTriggerRange(range: IntArray) {
        leftTrigger.addPress(range[8])
        leftTrigger.addPress(range[9])
        rightTrigger.addPress(range[10])
        rightTrigger.addPress(range[11])
    }

    // Both triggers must have gone well past their resting position, either way.
    fun isTriggerPressReady(): Boolean = leftTrigger.isPressReady() && rightTrigger.isPressReady()

    fun buildResult(): Calibration =
        Calibration(
            left = left.result(),
            right = right.result(),
            leftTrigger = leftTrigger.result(),
            rightTrigger = rightTrigger.result(),
        )

    private class StickEngine {
        private val centerX = mutableListOf<Int>()
        private val centerY = mutableListOf<Int>()
        // Rough centre from the resting step, used to judge range coverage.
        private var roughX = 0
        private var roughY = 0

        private var minX = Int.MAX_VALUE
        private var maxX = Int.MIN_VALUE
        private var minY = Int.MAX_VALUE
        private var maxY = Int.MIN_VALUE

        // Only resting samples are kept here, movement is filtered out.
        private val restX = mutableListOf<Int>()
        private val restY = mutableListOf<Int>()
        private var wasMoving = false
        private var settleCount = 0

        val releases: Int
            get() = settleCount

        fun addCenter(x: Int, y: Int) {
            centerX.add(x)
            centerY.add(y)
        }

        fun isCenterReady(): Boolean =
            centerX.size >= STABLE_WINDOW &&
                isSteady(centerX.takeLast(STABLE_WINDOW), JoystickConstants.STICK_MAX_STDDEV) &&
                isSteady(centerY.takeLast(STABLE_WINDOW), JoystickConstants.STICK_MAX_STDDEV)

        fun finalizeCenter() {
            roughX = centerX.takeLast(STABLE_WINDOW).average().roundToInt()
            roughY = centerY.takeLast(STABLE_WINDOW).average().roundToInt()
        }

        fun addRange(x: Int, y: Int) {
            minX = minOf(minX, x)
            maxX = maxOf(maxX, x)
            minY = minOf(minY, y)
            maxY = maxOf(maxY, y)
        }

        // All four directions from the centre must be reached, not just a big total span.
        fun isRangeReady(): Boolean {
            val threshold = JoystickConstants.RANGE_MIN_DIRECTIONAL
            return roughX.toLong() - minX >= threshold &&
                maxX.toLong() - roughX >= threshold &&
                roughY.toLong() - minY >= threshold &&
                maxY.toLong() - roughY >= threshold
        }

        fun addDeadzone(x: Int, y: Int) {
            val moving =
                maxOf(abs(x - roughX), abs(y - roughY)) > JoystickConstants.MOVEMENT_THRESHOLD
            if (moving) {
                wasMoving = true
            } else {
                if (wasMoving) {
                    settleCount++
                    wasMoving = false
                }
                restX.add(x)
                restY.add(y)
            }
        }

        // Several pull-and-release cycles show how far the resting position varies between
        // settles (mechanical hysteresis).
        fun isDeadzoneReady(): Boolean =
            settleCount >= MIN_SETTLE_EVENTS &&
                restX.size >= STABLE_WINDOW &&
                isSteady(restX.takeLast(STABLE_WINDOW), JoystickConstants.STICK_MAX_STDDEV) &&
                isSteady(restY.takeLast(STABLE_WINDOW), JoystickConstants.STICK_MAX_STDDEV)

        fun result(): StickCalibration {
            // The real centre is where the stick rests after being deflected, not the
            // cold-start position: average every resting sample across all settles.
            val cx = restX.average().roundToInt()
            val cy = restY.average().roundToInt()
            val (lowX, highX) = pullIn(cx, minX, maxX)
            val (lowY, highY) = pullIn(cy, minY, maxY)
            val provisional = StickCalibration(cx, cy, lowX, highX, lowY, highY, 0)
            return provisional.copy(deadzone = deadzone(provisional))
        }

        private fun pullIn(center: Int, min: Int, max: Int): Pair<Int, Int> {
            val m = 1f - JoystickConstants.RANGE_MARGIN
            return (center - ((center - min) * m).roundToInt()) to
                (center + ((max - center) * m).roundToInt())
        }

        // The worst resting offset as a share of the full radius, with a safety margin.
        private fun deadzone(cal: StickCalibration): Int {
            val worst =
                restX.indices.maxOfOrNull { i ->
                    val nx = half(restX[i] - cal.centerX, cal.centerX - cal.minX, cal.maxX - cal.centerX)
                    val ny = half(restY[i] - cal.centerY, cal.centerY - cal.minY, cal.maxY - cal.centerY)
                    sqrt(nx * nx + ny * ny)
                } ?: 0f
            val dz = worst * JoystickConstants.DEADZONE_NOISE_MULTIPLIER * JoystickConstants.Q15_ONE
            return dz.roundToInt().coerceIn(JoystickConstants.MIN_DEADZONE, JoystickConstants.MAX_DEADZONE)
        }

        private fun half(d: Int, below: Int, above: Int): Float {
            val span = if (d < 0) below else above
            return if (span > 0) d.toFloat() / span else 0f
        }
    }

    private class TriggerEngine {
        private val rest = mutableListOf<Int>()
        private var restAvg = 0
        private var low = Int.MAX_VALUE
        private var high = Int.MIN_VALUE

        fun addRest(value: Int) {
            rest.add(value)
        }

        fun isRestReady(): Boolean =
            rest.size >= STABLE_WINDOW &&
                isSteady(rest.takeLast(STABLE_WINDOW), JoystickConstants.TRIGGER_MAX_STDDEV)

        fun finalizeRest() {
            restAvg = rest.takeLast(STABLE_WINDOW).average().roundToInt()
        }

        fun addPress(value: Int) {
            low = minOf(low, value)
            high = maxOf(high, value)
        }

        fun isPressReady(): Boolean =
            abs(deepest() - restAvg) >= JoystickConstants.TRIGGER_MIN_TRAVEL

        // The press reading farthest from rest: below it if pressing lowers the raw value
        // (as on the Thor).
        private fun deepest(): Int =
            if (low == Int.MAX_VALUE) restAvg else if (restAvg - low >= high - restAvg) low else high

        /**
         * Rest and pressed, each pulled in by a margin. The rest end starts from the resting
         * reading nearest the press, so every resting sample reads 0.
         */
        fun result(): TriggerCalibration {
            val pressed = deepest()
            val window = rest.takeLast(STABLE_WINDOW)
            val released =
                (if (pressed < restAvg) window.minOrNull() else window.maxOrNull()) ?: restAvg
            val travel = pressed - released
            val full = pressed - (travel * JoystickConstants.TRIGGER_FULL_MARGIN).roundToInt()
            val zero = released + (travel * JoystickConstants.TRIGGER_REST_MARGIN).roundToInt()
            return TriggerCalibration(
                rest = zero.coerceIn(0, UShort.MAX_VALUE.toInt()),
                pressed = full.coerceIn(0, UShort.MAX_VALUE.toInt()),
            )
        }
    }

    companion object {
        const val STABLE_WINDOW = 60 // ~1 s at 60 Hz
        const val MIN_SETTLE_EVENTS = 3

        fun isSteady(samples: List<Int>, maxStddev: Double): Boolean {
            if (samples.size < 2) return false
            val mean = samples.average()
            val variance = samples.sumOf { (it - mean) * (it - mean) } / samples.size
            return variance < maxStddev * maxStddev
        }
    }
}
