/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.displays

import android.util.Log
import android.view.Display
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The bottom screen's refresh rate. Its panel blanks once on every switch, so its display config
 * disables refresh rate switching and the framework keeps it at the rate of its default mode: the
 * user preferred display mode, which DisplayManager persists per display (and per user) and
 * restores whenever the display is added. With no preferred mode the system default applies.
 */
object BottomRefreshRate {
    private const val TAG = "BottomRefreshRate"

    /** The rates offered, in Hz. */
    val CHOICES = listOf(60, 120)

    private const val RATE_TOLERANCE = 1f

    /** The mode with [display]'s current resolution and [hz], if it has one. */
    private fun findMode(display: Display, hz: Int): Display.Mode? {
        val current = display.mode
        return display.supportedModes.firstOrNull {
            it.physicalWidth == current.physicalWidth &&
                it.physicalHeight == current.physicalHeight &&
                abs(it.refreshRate - hz) < RATE_TOLERANCE
        }
    }

    /** The choices [display] supports at its current resolution. */
    fun supportedRates(display: Display): List<Int> =
        CHOICES.filter { findMode(display, it) != null }

    /** The chosen rate, or the current one when nothing was chosen. */
    fun get(display: Display): Int {
        val preferred = display.userPreferredDisplayMode?.refreshRate?.takeIf { it > 0f }
        return (preferred ?: display.mode.refreshRate).roundToInt()
    }

    /** Makes [hz] the preferred rate of [display]; the screen blinks once if it changes. */
    fun set(display: Display, hz: Int): Boolean {
        val mode = findMode(display, hz) ?: return false
        return try {
            display.setUserPreferredDisplayMode(mode)
            true
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to set the preferred mode of display ${display.displayId}", e)
            false
        }
    }
}
