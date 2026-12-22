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
    /** As ImeDisplayRedirect.DEFAULT in frameworks/base. */
    const val KEYBOARD_ON_BOTTOM_DEFAULT = 1
    /** 0: 3-button bar on the bottom screen, 1: gestures (ThorBottomGestures, Launcher3). */
    const val BOTTOM_NAV = "thoros_bottom_nav"
    /** 1: no button wakes Thor while it sleeps with the lid closed (PhoneWindowManager). */
    const val LID_IGNORE_KEYS = "thoros_lid_ignore_keys"
    /** 1: both screens orbit by up to 2 px (ThorPixelShift in frameworks/base). */
    const val PIXEL_SHIFT = "thoros_pixel_shift"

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
    const val AYN_ACTION_SWAP_SCREENS = 4
    const val AYN_ACTION_BLANK_BOTTOM = 5
    const val AYN_ACTION_BRIGHTNESS_UP = 6
    const val AYN_ACTION_BRIGHTNESS_DOWN = 7
    const val AYN_ACTION_VOLUME_UP = 8
    const val AYN_ACTION_VOLUME_DOWN = 9
    const val AYN_ACTION_NEXT_PROFILE = 10
    const val AYN_ACTION_PREVIOUS_PROFILE = 11
    const val AYN_ACTION_QUICK_PANEL = 12
    /** Turns mouse mode on or off ([MOUSE_MODE]). */
    const val AYN_ACTION_MOUSE_MODE = 13
    /** Turns gyro aiming off, or back to its last mode ([GYRO_MODE]). */
    const val AYN_ACTION_GYRO = 14

    const val AYN_LONG_PRESS_DEFAULT = AYN_ACTION_SCREENSHOT
    const val AYN_DOUBLE_PRESS_DEFAULT = AYN_ACTION_NONE

    /** The actions offered for a long and a double press. */
    val AYN_ACTIONS =
        intArrayOf(
            AYN_ACTION_NONE,
            AYN_ACTION_SCREENSHOT,
            AYN_ACTION_SWITCH_SCREENS,
            AYN_ACTION_SWAP_SCREENS,
            AYN_ACTION_BLANK_BOTTOM,
            AYN_ACTION_RECENTS,
            AYN_ACTION_MOUSE_MODE,
            AYN_ACTION_GYRO,
        )

    /** The actions offered for a shortcut (AYN held + a button). */
    val AYN_CHORD_ACTIONS =
        intArrayOf(
            AYN_ACTION_NONE,
            AYN_ACTION_BRIGHTNESS_UP,
            AYN_ACTION_BRIGHTNESS_DOWN,
            AYN_ACTION_VOLUME_UP,
            AYN_ACTION_VOLUME_DOWN,
            AYN_ACTION_NEXT_PROFILE,
            AYN_ACTION_PREVIOUS_PROFILE,
            AYN_ACTION_QUICK_PANEL,
            AYN_ACTION_SWAP_SCREENS,
            AYN_ACTION_SCREENSHOT,
            AYN_ACTION_BLANK_BOTTOM,
            AYN_ACTION_RECENTS,
            AYN_ACTION_SWITCH_SCREENS,
            AYN_ACTION_MOUSE_MODE,
            AYN_ACTION_GYRO,
        )

    /** 1 (default) = holding AYN and pressing a button runs that button's shortcut. */
    const val AYN_CHORDS_ENABLED = "thoros_ayn_chords_enabled"

    /**
     * The shortcuts that differ from [AynChords.DEFAULTS]: `button=action` pairs separated by `,`,
     * where button is a key of [AynChords.BUTTONS]. Read by KeyHandler.
     */
    const val AYN_CHORDS = "thoros_ayn_chords"

    /**
     * 1 = the bottom screen's panel is blanked; its apps stay on it. Applied by SystemUI, which
     * resets it when the device sleeps.
     */
    const val BOTTOM_BLANK = "thoros_bottom_blank"

    /** 1 (default) = a tap on the game's own second screen keeps the controller on the game. */
    const val SMART_FOCUS = "thoros_smart_focus"

    /** `package=top|bottom` pairs separated by `;`: apps that always open on one screen. */
    const val APP_SCREENS = "thoros_app_screens"

    /** The per-game profiles, a JSON object keyed by package; see GameProfiles. */
    const val GAME_PROFILES = "thoros_game_profiles"

    /**
     * The performance overlay, one of the STATS_* values (0 = off). Shown by StatsOverlayService;
     * KeyHandler starts the service when this turns on.
     */
    const val STATS_OVERLAY = "thoros_stats_overlay"
    const val STATS_OFF = 0
    const val STATS_COMPACT = 1
    const val STATS_STANDARD = 2
    const val STATS_BOTTOM = 3

    /** The style the Stats tile turns on, the last one picked (default Standard). */
    const val STATS_OVERLAY_STYLE = "thoros_stats_overlay_style"

    /** Corner of the overlay on the top screen, one of the CORNER_* values (default top left). */
    const val STATS_CORNER = "thoros_stats_corner"
    const val CORNER_TOP_LEFT = 0
    const val CORNER_TOP_RIGHT = 1
    const val CORNER_BOTTOM_LEFT = 2
    const val CORNER_BOTTOM_RIGHT = 3

    /**
     * 1 = while a game is in front with the charger plugged in, the battery holds its level and
     * the device runs from the cable. Applied by BypassCharging in system_server through
     * LineageOS charging control.
     */
    const val BYPASS_GAMING = "thoros_bypass_gaming"

    /**
     * The charging control settings (`enabled,mode,limit`) BypassCharging replaced while it runs
     * from the cable; empty when it isn't. Charge limit changes go here meanwhile.
     */
    const val BYPASS_SAVED = "thoros_bypass_saved"

    /** 1 = BypassCharging is holding the battery level right now. Written by system_server. */
    const val BYPASS_ACTIVE = "thoros_bypass_active"

    /**
     * 1 (default) = when the keyboard opens for the top screen while the bottom screen is off or
     * blanked, the bottom screen turns on until it closes. Applied by the framework
     * (ImeDisplayRedirect).
     */
    const val KEYBOARD_WAKES_BOTTOM = "thoros_keyboard_wakes_bottom"

    /** How Home of the built-in controller leaves a game, one of the HOME_* values. KeyHandler. */
    const val HOME_IN_GAMES = "thoros_home_in_games"
    const val HOME_SINGLE = 0
    const val HOME_DOUBLE = 1
    const val HOME_HOLD = 2
    const val HOME_IN_GAMES_DEFAULT = HOME_DOUBLE

    /**
     * Mirror of the HAL's "keep cool while charging" fan setting (1 = default), so SystemUI and
     * search can read it; the HAL's own setting is what applies.
     */
    const val FAN_WHILE_CHARGING = "thoros_fan_while_charging"

    // Gyro aiming and mouse mode. KeyHandler (InputModeSwitcher) watches these keys and has
    // InputModes push them to the HAL; the quick panel and game profiles only write them.

    /** Gyro aiming, one of the GYRO_* values (default off). */
    const val GYRO_MODE = "thoros_gyro_mode"
    const val GYRO_OFF = 0
    const val GYRO_HOLD = 1
    const val GYRO_ALWAYS = 2

    /** The mode the gyro action turns back on, GYRO_HOLD (default) or GYRO_ALWAYS. */
    const val GYRO_LAST_MODE = "thoros_gyro_last_mode"

    /** The button that holds the gyro on, one of the GYRO_BUTTON_* values (default L2). */
    const val GYRO_BUTTON = "thoros_gyro_button"
    const val GYRO_BUTTON_L1 = 0
    const val GYRO_BUTTON_R1 = 1
    const val GYRO_BUTTON_L2 = 2
    const val GYRO_BUTTON_R2 = 3
    const val GYRO_BUTTON_L3 = 4
    const val GYRO_BUTTON_R3 = 5

    /** The stick the gyro moves: GYRO_TARGET_RIGHT (default) or GYRO_TARGET_LEFT. */
    const val GYRO_TARGET = "thoros_gyro_target"
    const val GYRO_TARGET_RIGHT = 0
    const val GYRO_TARGET_LEFT = 1

    /** Sensitivity, 1..10 (default 5); horizontal, or both while [GYRO_SENSITIVITY_Y] is -1. */
    const val GYRO_SENSITIVITY = "thoros_gyro_sensitivity"

    /** Vertical sensitivity, 1..10, or -1 (default) for the same as [GYRO_SENSITIVITY]. */
    const val GYRO_SENSITIVITY_Y = "thoros_gyro_sensitivity_y"
    const val GYRO_SENSITIVITY_LINKED = -1

    /** 1 = tilting the top towards the player aims down. Default 0. */
    const val GYRO_INVERT_Y = "thoros_gyro_invert_y"

    /** Rotation ignored, one of the GYRO_DEADZONE_* values (default small). */
    const val GYRO_DEADZONE = "thoros_gyro_deadzone"
    const val GYRO_DEADZONE_SMALL = 0
    const val GYRO_DEADZONE_MEDIUM = 1
    const val GYRO_DEADZONE_LARGE = 2

    const val GYRO_SENSITIVITY_DEFAULT = 5

    /** 1 = the controller drives a mouse pointer. Default 0. */
    const val MOUSE_MODE = "thoros_mouse_mode"

    /** 1 (default) = holding Select for a second turns mouse mode on or off. */
    const val MOUSE_HOLD_SELECT = "thoros_mouse_hold_select"

    /** Pointer speed, 1..10 (default 5). */
    const val MOUSE_SPEED = "thoros_mouse_speed"

    /** Scroll speed, 1..10 (default 5). */
    const val MOUSE_SCROLL_SPEED = "thoros_mouse_scroll_speed"

    const val MOUSE_SPEED_DEFAULT = 5

    fun getString(cr: ContentResolver, key: String): String? =
        Settings.Secure.getStringForUser(cr, key, UserHandle.USER_SYSTEM)

    fun putString(cr: ContentResolver, key: String, value: String?): Boolean =
        Settings.Secure.putStringForUser(cr, key, value, UserHandle.USER_SYSTEM)

    /** Emits the setting's value now and whenever it changes, while collected. */
    fun stringFlow(cr: ContentResolver, key: String): Flow<String?> =
        callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(getString(cr, key))
                        }
                    }
                cr.registerContentObserver(
                    Settings.Secure.getUriFor(key),
                    false,
                    observer,
                    UserHandle.USER_SYSTEM,
                )
                trySend(getString(cr, key))
                awaitClose { cr.unregisterContentObserver(observer) }
            }
            .conflate()
            .flowOn(Dispatchers.IO)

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
