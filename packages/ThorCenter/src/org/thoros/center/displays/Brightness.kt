/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.displays

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.Log

/**
 * Per-display brightness in the same 0-100 slider scale Quick Settings uses (perceptual, within the
 * display's current range), so the app and the QS sliders always agree.
 *
 * Linking follows the rule shared with SystemUI: the other screen is set to the brightness that
 * gives the same nits, using each display's nits mapping (DisplayDeviceConfig screenBrightnessMap).
 * If either display has no nits mapping, the other screen gets the same slider position instead.
 *
 * Every call is a binder call; use off the main thread.
 */
class Brightness(context: Context) {
    private val displayManager = context.getSystemService(DisplayManager::class.java)

    /** The slider position of [displayId], 0-100, or null if unknown. */
    fun get(displayId: Int): Float? =
        try {
            displayManager
                ?.getBrightness(displayId, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE)
                ?.takeIf { it.isFinite() && it >= 0f }
                ?.coerceAtMost(100f)
        } catch (e: IllegalArgumentException) {
            null
        }

    fun set(displayId: Int, percent: Float) {
        try {
            displayManager?.setBrightness(
                displayId,
                percent.coerceIn(0f, 100f),
                DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE,
            )
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Can't set brightness of display $displayId", e)
        }
    }

    /**
     * Sets [sourceId] to [percent] and [otherId] to the brightness that matches it.
     *
     * @return the slider position [otherId] ended up at, or null if unknown.
     */
    fun setLinked(sourceId: Int, otherId: Int, percent: Float): Float? {
        set(sourceId, percent)
        if (!setSameNits(sourceId, otherId)) {
            set(otherId, percent)
        }
        return get(otherId)
    }

    private fun setSameNits(sourceId: Int, otherId: Int): Boolean {
        val dm = displayManager ?: return false
        return try {
            val nits = dm.getBrightness(sourceId, DisplayManager.BRIGHTNESS_UNIT_NITS)
            if (!nits.isFinite() || nits < 0f) {
                false
            } else {
                // Throws IllegalArgumentException if the other display has no nits mapping.
                dm.setBrightness(otherId, nits, DisplayManager.BRIGHTNESS_UNIT_NITS)
                true
            }
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    private companion object {
        const val TAG = "ThorBrightness"
    }
}
