/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import java.text.NumberFormat
import org.thoros.center.R
import org.thoros.center.ThorSettings
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.LightEffect
import vendor.ayn.hardware.handheld.PerformanceProfile

/** Text for HAL values. */
object Labels {
    val PROFILES =
        listOf(
            PerformanceProfile.BATTERY,
            PerformanceProfile.BALANCED,
            PerformanceProfile.PERFORMANCE,
        )

    val FAN_MODES =
        listOf(
            FanMode.AUTO,
            FanMode.QUIET,
            FanMode.BALANCED,
            FanMode.PERFORMANCE,
            FanMode.CUSTOM,
            FanMode.FIXED,
        )

    @StringRes
    fun profile(profile: Int): Int =
        when (profile) {
            PerformanceProfile.BATTERY -> R.string.profile_battery
            PerformanceProfile.PERFORMANCE -> R.string.profile_performance
            else -> R.string.profile_balanced
        }

    @StringRes
    fun profileHint(profile: Int): Int =
        when (profile) {
            PerformanceProfile.BATTERY -> R.string.profile_hint_battery
            PerformanceProfile.PERFORMANCE -> R.string.profile_hint_performance
            else -> R.string.profile_hint_balanced
        }

    @StringRes
    fun fanMode(mode: Int): Int =
        when (mode) {
            FanMode.QUIET -> R.string.fan_mode_quiet
            FanMode.BALANCED -> R.string.fan_mode_balanced
            FanMode.PERFORMANCE -> R.string.fan_mode_performance
            FanMode.CUSTOM -> R.string.fan_mode_custom
            FanMode.FIXED -> R.string.fan_mode_fixed
            else -> R.string.fan_mode_auto
        }

    /** "Balanced curve", "Fixed speed: 60%"... */
    fun curveTitle(res: Resources, mode: Int, fixedDuty: Int): String =
        when (mode) {
            FanMode.QUIET -> res.getString(R.string.curve_title_quiet)
            FanMode.BALANCED -> res.getString(R.string.curve_title_balanced)
            FanMode.PERFORMANCE -> res.getString(R.string.curve_title_performance)
            FanMode.CUSTOM -> res.getString(R.string.curve_title_custom)
            FanMode.FIXED -> res.getString(R.string.curve_title_fixed, fixedDuty)
            else -> res.getString(R.string.curve_title_auto)
        }

    @StringRes
    fun effect(effect: Int): Int =
        when (effect) {
            LightEffect.BREATHING -> R.string.effect_breathing
            LightEffect.SPECTRUM -> R.string.effect_spectrum
            LightEffect.BATTERY_LEVEL -> R.string.effect_battery
            LightEffect.OFF -> R.string.lights_off
            else -> R.string.effect_static
        }

    @StringRes
    fun aynAction(action: Int): Int =
        when (action) {
            ThorSettings.AYN_ACTION_SCREENSHOT -> R.string.ayn_action_screenshot
            ThorSettings.AYN_ACTION_SWITCH_SCREENS -> R.string.ayn_action_switch_screens
            ThorSettings.AYN_ACTION_RECENTS -> R.string.ayn_action_recents
            else -> R.string.ayn_action_none
        }

    /** Readable names for the gamepad driver's M button tokens (strings from AynParts). */
    private val MAPPABLE =
        mapOf(
            "none" to R.string.mappable_none,
            "home" to R.string.mappable_home,
            "select" to R.string.mappable_select,
            "start" to R.string.mappable_start,
            "back" to R.string.mappable_back,
            "a" to R.string.mappable_a,
            "b" to R.string.mappable_b,
            "x" to R.string.mappable_x,
            "y" to R.string.mappable_y,
            "l1" to R.string.mappable_l1,
            "l2" to R.string.mappable_l2,
            "l3" to R.string.mappable_l3,
            "r1" to R.string.mappable_r1,
            "r2" to R.string.mappable_r2,
            "r3" to R.string.mappable_r3,
            "down" to R.string.mappable_down,
            "up" to R.string.mappable_up,
            "left" to R.string.mappable_left,
            "right" to R.string.mappable_right,
            "c" to R.string.mappable_c,
            "z" to R.string.mappable_z,
            "mode" to R.string.mappable_mode,
            "assist" to R.string.mappable_assist,
            "app_switch" to R.string.mappable_app_switch,
            "dnd" to R.string.mappable_dnd,
            "brightness_down" to R.string.mappable_brightness_down,
            "brightness_up" to R.string.mappable_brightness_up,
            "volume_down" to R.string.mappable_volume_down,
            "volume_up" to R.string.mappable_volume_up,
            "screenshot" to R.string.mappable_screenshot,
            "power" to R.string.mappable_power,
        )

    fun mappable(res: Resources, token: String): String =
        MAPPABLE[token]?.let { res.getString(it) } ?: token.uppercase()

    /** "3 h 40 m" or "25 m". */
    fun duration(res: Resources, millis: Long): String {
        val minutes = (millis / 60_000L).toInt()
        val hours = minutes / 60
        return if (hours > 0) {
            res.getString(R.string.duration_hours_minutes, hours, minutes % 60)
        } else {
            res.getString(R.string.duration_minutes, minutes)
        }
    }

    fun decimal(value: Float, digits: Int): String =
        NumberFormat.getNumberInstance().run {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            format(value.toDouble())
        }

    /** Preset stick colours of the design (0xRRGGBB) and their names. */
    val COLORS =
        listOf(
            0x00A5B4 to R.string.color_teal,
            0xFF3B30 to R.string.color_red,
            0xFF9500 to R.string.color_orange,
            0xFFD60A to R.string.color_yellow,
            0x34C759 to R.string.color_green,
            0x0A84FF to R.string.color_blue,
            0xBF5AF2 to R.string.color_purple,
            0xFFFFFF to R.string.color_white,
        )

    fun colorName(res: Resources, color: Int): String =
        COLORS.firstOrNull { it.first == color }?.let { res.getString(it.second) }
            ?: res.getString(R.string.color_custom)
}
