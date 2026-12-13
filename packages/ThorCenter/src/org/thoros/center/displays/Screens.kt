/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.displays

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.util.Log
import android.view.Display
import android.view.InputDevice
import org.thoros.center.R

enum class Screen {
    TOP,
    BOTTOM,
}

/** Finds the Thor's two built-in screens, whichever logical display ids they have right now. */
object Screens {
    private fun configuredUniqueId(context: Context, screen: Screen): String =
        context.getString(
            when (screen) {
                Screen.TOP -> R.string.config_top_display_unique_id
                Screen.BOTTOM -> R.string.config_bottom_display_unique_id
            }
        )

    /** Whether the device has two built-in screens (even if one is currently switched off). */
    fun isDualScreenDevice(context: Context): Boolean =
        configuredUniqueId(context, Screen.TOP).isNotEmpty() &&
            configuredUniqueId(context, Screen.BOTTOM).isNotEmpty()

    fun internalDisplays(context: Context): List<Display> =
        context
            .getSystemService(DisplayManager::class.java)
            ?.displays
            .orEmpty()
            .filter { it.type == Display.TYPE_INTERNAL }
            .sortedBy { it.displayId }

    /** The display currently showing [screen], or null if that screen is switched off. */
    fun displayFor(context: Context, screen: Screen): Display? {
        val displays = internalDisplays(context)
        val uniqueId = configuredUniqueId(context, screen)
        if (uniqueId.isNotEmpty()) {
            return displays.firstOrNull { it.uniqueId == uniqueId }
        }
        // Not configured: assume the default display is the top screen.
        return when (screen) {
            Screen.TOP -> displays.getOrNull(0)
            Screen.BOTTOM -> displays.getOrNull(1)
        }
    }

    /** Which screen [display] is, defaulting to the top screen. */
    fun screenOf(context: Context, display: Display?): Screen {
        if (display == null) return Screen.TOP
        val bottomId = configuredUniqueId(context, Screen.BOTTOM)
        if (bottomId.isNotEmpty()) {
            return if (display.uniqueId == bottomId) Screen.BOTTOM else Screen.TOP
        }
        return if (display.displayId == Display.DEFAULT_DISPLAY) Screen.TOP else Screen.BOTTOM
    }

    /** The stable unique id of [screen], used for input associations. */
    fun uniqueIdOf(context: Context, screen: Screen): String? =
        configuredUniqueId(context, screen).ifEmpty { displayFor(context, screen)?.uniqueId }
}

/**
 * Which screen the built-in controller sends its input to. "Free" lets it follow the focused
 * display (the screen touched last). Adapted from AynParts' DisplayUtils; the framework doesn't
 * persist input associations, so [restore] runs at boot.
 */
object ControllerFocus {
    private const val TAG = "ControllerFocus"
    private const val PREFS = "thor_center"
    private const val KEY = "controller_display"

    private const val CONTROLLER_VENDOR_ID = 0x045e
    private const val CONTROLLER_PRODUCT_ID = 0x028e

    const val FREE = "free"
    const val TOP = "top"
    const val BOTTOM = "bottom"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The built-in controller's input descriptor: looked up among the connected devices, so a
     * driver change can't silently break the association, else the configured one (the device
     * may not be there yet at boot, while its MCU firmware updates).
     */
    private fun descriptor(context: Context): String {
        val inputManager = context.getSystemService(InputManager::class.java)
        inputManager?.inputDeviceIds?.forEach { id ->
            val device = inputManager.getInputDevice(id) ?: return@forEach
            if (
                !device.isExternal &&
                    device.vendorId == CONTROLLER_VENDOR_ID &&
                    device.productId == CONTROLLER_PRODUCT_ID &&
                    device.supportsSource(InputDevice.SOURCE_GAMEPAD)
            ) {
                return device.descriptor
            }
        }
        return context.getString(R.string.config_controller_descriptor)
    }

    fun get(context: Context): String = prefs(context).getString(KEY, FREE) ?: FREE

    fun set(context: Context, value: String) {
        prefs(context).edit().putString(KEY, value).apply()
        apply(context, value)
    }

    /** Routes the controller to [value] until the next [set] or [restore], without saving it. */
    fun applyTemporarily(context: Context, value: String) = apply(context, value)

    fun restore(context: Context) {
        if (Screens.isDualScreenDevice(context)) {
            apply(context, get(context))
        }
    }

    private fun apply(context: Context, value: String) {
        val inputManager = context.getSystemService(InputManager::class.java) ?: return
        val screen =
            when (value) {
                TOP -> Screen.TOP
                BOTTOM -> Screen.BOTTOM
                else -> null
            }
        val uniqueId = screen?.let { Screens.uniqueIdOf(context, it) }
        try {
            if (uniqueId != null) {
                inputManager.addUniqueIdAssociationByDescriptor(descriptor(context), uniqueId)
            } else {
                inputManager.removeUniqueIdAssociationByDescriptor(descriptor(context))
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to update the controller's display association", e)
        }
    }
}
