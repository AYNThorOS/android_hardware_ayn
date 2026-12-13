/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn

/**
 * Settings.Secure keys shared with SystemUI and the AYN button key handler. They are device-wide,
 * so they always live in user 0. Keep in sync with KeyHandler.java.
 */
object ThorSettings {
    /** 0 = both screens, 1 = top screen only, 2 = bottom screen only. Applied by SystemUI. */
    const val SCREEN_MODE = "thoros_screen_mode"
    const val SCREEN_MODE_BOTH = 0
    const val SCREEN_MODE_TOP_ONLY = 1
    const val SCREEN_MODE_BOTTOM_ONLY = 2

    /** 1 = the brightness of both screens is linked (default), 0 = independent. */
    const val BRIGHTNESS_LINK = "thoros_brightness_link"

    /**
     * 1 = the IME of apps on the top screen opens on the bottom screen. Applied by the framework
     * (ImeDisplayRedirect).
     */
    const val KEYBOARD_ON_BOTTOM = "thoros_ime_on_secondary_display"

    /**
     * 1 = apps' fixed orientations are ignored (games excepted), so portrait-only apps fill the
     * landscape screens. Applied by the framework (WindowManagerConstants).
     */
    const val FORCE_LANDSCAPE = "thoros_force_landscape"

    /** What a short press of the AYN button opens, one of the AYN_PRESS_* values. */
    const val AYN_BUTTON_PRESS = "thoros_ayn_button_press"
    const val AYN_PRESS_QUICK_PANEL = 0
    const val AYN_PRESS_THOR_CENTER = 1

    /** Action for a long press of the AYN button, one of the AYN_ACTION_* values. */
    const val AYN_BUTTON_LONG_PRESS = "thoros_ayn_button_long_press"

    /** Action for a double press of the AYN button, one of the AYN_ACTION_* values. */
    const val AYN_BUTTON_DOUBLE_PRESS = "thoros_ayn_button_double_press"

    const val AYN_ACTION_NONE = 0
    const val AYN_ACTION_SCREENSHOT = 1
    const val AYN_ACTION_SWITCH_SCREENS = 2
    const val AYN_ACTION_RECENTS = 3

    const val AYN_LONG_PRESS_DEFAULT = AYN_ACTION_SCREENSHOT
    const val AYN_DOUBLE_PRESS_DEFAULT = AYN_ACTION_NONE

    val AYN_ACTIONS =
        intArrayOf(
            AYN_ACTION_NONE,
            AYN_ACTION_SCREENSHOT,
            AYN_ACTION_SWITCH_SCREENS,
            AYN_ACTION_RECENTS,
        )

    fun getInt(cr: ContentResolver, key: String, def: Int): Int =
        Settings.Secure.getIntForUser(cr, key, def, UserHandle.USER_SYSTEM)

    fun putInt(cr: ContentResolver, key: String, value: Int): Boolean =
        Settings.Secure.putIntForUser(cr, key, value, UserHandle.USER_SYSTEM)

    /** Emits the setting's value now and whenever it changes, while collected. */
    fun intFlow(cr: ContentResolver, key: String, def: Int): Flow<Int> =
        callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(getInt(cr, key, def))
                        }
                    }
                cr.registerContentObserver(
                    Settings.Secure.getUriFor(key),
                    false,
                    observer,
                    UserHandle.USER_SYSTEM,
                )
                trySend(getInt(cr, key, def))
                awaitClose { cr.unregisterContentObserver(observer) }
            }
            .conflate()
            .flowOn(Dispatchers.IO)
}
