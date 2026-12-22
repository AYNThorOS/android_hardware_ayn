/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.search

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.ServiceManager
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_ICON_RESID
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_INTENT_ACTION
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_INTENT_TARGET_CLASS
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_INTENT_TARGET_PACKAGE
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_KEY
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_KEYWORDS
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_RANK
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_SCREEN_TITLE
import android.provider.SearchIndexablesContract.COLUMN_INDEX_RAW_TITLE
import android.provider.SearchIndexablesContract.INDEXABLES_RAW_COLUMNS
import android.provider.SearchIndexablesContract.INDEXABLES_XML_RES_COLUMNS
import android.provider.SearchIndexablesContract.NON_INDEXABLES_KEYS_COLUMNS
import android.provider.SearchIndexablesProvider
import android.util.Log
import androidx.annotation.StringRes
import lineageos.health.HealthInterface
import org.thoros.center.MainActivity
import org.thoros.center.R
import org.thoros.center.displays.Screens

/**
 * Makes Thor Center's settings findable in Settings search. Adapted from AynParts'
 * ConfigPanelSearchIndexablesProvider. Entries are raw rows (there is no preference XML); each key
 * starts with the key of its pane, which MainActivity opens.
 */
class ThorCenterSearchIndexablesProvider : SearchIndexablesProvider() {
    private class Entry(
        val key: String,
        @StringRes val title: Int,
        @StringRes val screen: Int,
        @StringRes val keywords: Int? = null,
    )

    override fun onCreate(): Boolean = true

    override fun queryXmlResources(projection: Array<String?>?): Cursor =
        MatrixCursor(INDEXABLES_XML_RES_COLUMNS)

    override fun queryRawData(projection: Array<String?>?): Cursor {
        val context = context!!
        val cursor = MatrixCursor(INDEXABLES_RAW_COLUMNS)
        ENTRIES.forEach { cursor.addRow(row(context, it)) }
        return cursor
    }

    override fun queryNonIndexableKeys(projection: Array<String?>?): Cursor {
        val context = context!!
        val hidden = mutableSetOf<String>()
        if (!isDeclared(FAN)) hidden += KEYS_FAN
        if (!isDeclared(PERFORMANCE)) hidden += KEYS_PERFORMANCE
        if (!isDeclared(GAMEPAD)) hidden += KEYS_GAMEPAD
        if (!isDeclared(LIGHTING)) hidden += KEYS_LIGHTING
        if (!Screens.isDualScreenDevice(context)) hidden += KEYS_DUAL_SCREEN
        if (!chargeControlSupported(context)) hidden += KEY_CHARGE_LIMIT
        if (!HealthInterface.isChargingControlSupported(context)) hidden += KEY_BYPASS
        return MatrixCursor(NON_INDEXABLES_KEYS_COLUMNS).apply {
            hidden.forEach { addRow(arrayOf<Any?>(it)) }
        }
    }

    private fun row(context: Context, entry: Entry): Array<Any?> {
        val ref = arrayOfNulls<Any>(INDEXABLES_RAW_COLUMNS.size)
        ref[COLUMN_INDEX_RAW_RANK] = 0
        ref[COLUMN_INDEX_RAW_TITLE] = context.getString(entry.title)
        ref[COLUMN_INDEX_RAW_KEYWORDS] = entry.keywords?.let { context.getString(it) }
        ref[COLUMN_INDEX_RAW_SCREEN_TITLE] = context.getString(entry.screen)
        ref[COLUMN_INDEX_RAW_ICON_RESID] = R.drawable.ic_thor_center
        ref[COLUMN_INDEX_RAW_INTENT_ACTION] = ACTION_OPEN
        ref[COLUMN_INDEX_RAW_INTENT_TARGET_PACKAGE] = context.packageName
        ref[COLUMN_INDEX_RAW_INTENT_TARGET_CLASS] = MainActivity::class.java.name
        ref[COLUMN_INDEX_RAW_KEY] = entry.key
        return ref
    }

    private fun isDeclared(name: String): Boolean =
        try {
            ServiceManager.isDeclared("$HAL_PREFIX$name/default")
        } catch (e: SecurityException) {
            Log.w(TAG, "Can't query $name", e)
            false
        }

    private fun chargeControlSupported(context: Context): Boolean =
        try {
            HealthInterface.isChargingControlSupported(context) &&
                HealthInterface.getInstance(context).allowFineGrainedSettings()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Health interface unavailable", e)
            false
        }

    private companion object {
        const val TAG = "ThorCenterSearch"
        const val ACTION_OPEN = "org.thoros.center.action.OPEN"
        const val HAL_PREFIX = "vendor.ayn.hardware.handheld."
        const val FAN = "IFan"
        const val PERFORMANCE = "IPerformance"
        const val GAMEPAD = "IGamepad"
        const val LIGHTING = "ILighting"

        const val KEY_CHARGE_LIMIT = "battery_charge_limit"
        const val KEY_BYPASS = "battery_bypass"

        val ENTRIES =
            listOf(
                Entry(
                    "performance_profile",
                    R.string.performance_default_profile,
                    R.string.tab_power,
                ),
                Entry(
                    "cooling_fan_mode",
                    R.string.fan_mode,
                    R.string.tab_power,
                    R.string.search_keywords_fan,
                ),
                Entry(
                    "cooling_fan_curve",
                    R.string.curve_title_custom,
                    R.string.tab_power,
                    R.string.search_keywords_fan,
                ),
                Entry("cooling_stop_below", R.string.fan_stop_below_title, R.string.tab_power),
                Entry("cooling_while_charging", R.string.fan_charging_title, R.string.tab_power),
                Entry(
                    "performance_stats_overlay",
                    R.string.stats_overlay_title,
                    R.string.tab_power,
                    R.string.search_keywords_stats,
                ),
                Entry(
                    "displays_screens",
                    R.string.screens_title,
                    R.string.tab_screens,
                    R.string.search_keywords_screens,
                ),
                Entry(
                    "displays_brightness",
                    R.string.brightness_link_description,
                    R.string.tab_screens,
                ),
                Entry("displays_refresh", R.string.refresh_title, R.string.tab_screens),
                Entry(
                    "displays_controller_focus",
                    R.string.controller_input_title,
                    R.string.tab_screens,
                ),
                Entry("displays_keyboard", R.string.keyboard_bottom_title, R.string.tab_screens),
                Entry(
                    "displays_bottom_nav",
                    R.string.bottom_nav_title,
                    R.string.tab_screens,
                    R.string.search_keywords_bottom_nav,
                ),
                Entry(
                    "displays_pixel_shift",
                    R.string.pixel_shift_title,
                    R.string.tab_screens,
                    R.string.search_keywords_burn_in,
                ),
                Entry(
                    "displays_pixel_refresh",
                    R.string.pixel_refresh_title,
                    R.string.tab_screens,
                    R.string.search_keywords_burn_in,
                ),
                Entry(
                    "displays_lid",
                    R.string.lid_ignore_title,
                    R.string.tab_screens,
                    R.string.search_keywords_lid,
                ),
                Entry(
                    "displays_keyboard_wakes",
                    R.string.keyboard_wakes_title,
                    R.string.tab_screens,
                ),
                Entry(
                    "displays_force_landscape",
                    R.string.force_landscape_title,
                    R.string.tab_screens,
                    R.string.search_keywords_landscape,
                ),
                Entry("controls_layout", R.string.layout_title, R.string.tab_controls),
                Entry("controls_trigger_mode", R.string.trigger_mode_title, R.string.tab_controls),
                Entry("controls_threshold", R.string.threshold_title, R.string.tab_controls),
                Entry("controls_ayn_button", R.string.ayn_button_title, R.string.tab_controls),
                Entry("controls_home_in_games", R.string.home_in_games_title, R.string.tab_controls),
                Entry("controls_polling_rate", R.string.polling_rate_title, R.string.tab_controls),
                Entry("controls_rumble", R.string.rumble_title, R.string.tab_controls),
                Entry("controls_remap", R.string.remap_title, R.string.tab_controls),
                Entry(
                    "controls_calibrate",
                    R.string.calibrate_title,
                    R.string.tab_controls,
                    R.string.search_keywords_calibrate,
                ),
                Entry("controls_ignore", R.string.ignore_title, R.string.tab_controls),
                Entry(
                    "controls_gyro",
                    R.string.gyro_title,
                    R.string.tab_controls,
                    R.string.search_keywords_gyro,
                ),
                Entry(
                    "controls_mouse",
                    R.string.mouse_title,
                    R.string.tab_controls,
                    R.string.search_keywords_mouse,
                ),
                Entry(
                    "lighting_master",
                    R.string.lights_master,
                    R.string.tab_controls,
                    R.string.search_keywords_lights,
                ),
                Entry("lighting_battery", R.string.lights_battery_title, R.string.tab_controls),
                Entry(
                    "lighting_notifications",
                    R.string.lights_notifications_title,
                    R.string.tab_controls,
                ),
                Entry(KEY_CHARGE_LIMIT, R.string.charge_limit_title, R.string.tab_power),
                Entry(KEY_BYPASS, R.string.bypass_title, R.string.tab_power),
                Entry("advanced_cpu", R.string.advanced_cpu_title, R.string.tab_power),
                Entry("advanced_gpu", R.string.advanced_gpu_title, R.string.tab_power),
                Entry(
                    "advanced_npu",
                    R.string.npu_title,
                    R.string.tab_power,
                    R.string.search_keywords_npu,
                ),
            )

        val KEYS_FAN =
            listOf(
                "cooling_fan_mode",
                "cooling_fan_curve",
                "cooling_stop_below",
                "cooling_while_charging",
            )
        val KEYS_PERFORMANCE =
            listOf("performance_profile", "advanced_cpu", "advanced_gpu", "advanced_npu")
        val KEYS_GAMEPAD =
            listOf(
                "controls_layout",
                "controls_trigger_mode",
                "controls_threshold",
                "controls_polling_rate",
                "controls_rumble",
                "controls_m1",
                "controls_m2",
                "controls_remap",
                "controls_calibrate",
                "controls_ignore",
                "controls_gyro",
                "controls_mouse",
            )
        val KEYS_LIGHTING = listOf("lighting_master", "lighting_battery", "lighting_notifications")
        val KEYS_DUAL_SCREEN =
            listOf(
                "displays_screens",
                "displays_controller_focus",
                "displays_keyboard",
                "displays_keyboard_wakes",
                "displays_bottom_nav",
            )
    }
}
