/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.profiles

import android.content.Context
import android.util.Log
import android.view.Display
import android.view.Surface
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONObject
import org.thoros.center.ThorSettings
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.hal.Handheld
import org.thoros.center.mirror.MirrorActivity
import org.thoros.center.vm.ProfileCoupling
import vendor.ayn.hardware.handheld.TouchControl
import vendor.ayn.hardware.handheld.TouchMapping

/**
 * Applies a game's profile when it comes to the front and puts back what it changed when it
 * leaves. Only what the profile sets is saved and restored, so other changes made while playing
 * stay. The saved values survive a restart of Thor Center (and a reboot) in its preferences.
 */
object GameProfileApplier {
    private const val TAG = "GameProfileApplier"
    private const val PREFS = "game_profiles"
    private const val KEY_ACTIVE = "active"
    private const val KEY_SAVED = "saved"
    /** The user's own gamepad layout, while a game has another one. */
    private const val KEY_USUAL_LAYOUT = "usual_layout"

    private const val PERFORMANCE = "performance"
    private const val FAN = "fan"
    private const val CONTROLLER = "controller"
    private const val SCREENS = "screens"
    private const val BLANK_BOTTOM = "blankBottom"
    private const val FORCE_LANDSCAPE = "forceLandscape"
    private const val STICK_LIGHTS = "stickLights"
    private const val STATS_OVERLAY = "statsOverlay"
    private const val BYPASS = "bypass"
    private const val GYRO = "gyro"

    /** The game whose profile is applied, if any. */
    fun activeGame(context: Context): String? = prefs(context).getString(KEY_ACTIVE, null)

    /** Whether a game's gamepad layout is still set, e.g. after a reboot while playing. */
    fun hasGameLayout(context: Context): Boolean = prefs(context).contains(KEY_USUAL_LAYOUT)

    /** Applies [pkg]'s profile (again), or none for null. */
    suspend fun apply(context: Context, pkg: String?) {
        val prefs = prefs(context)
        restore(context)
        val profile = pkg?.let { GameProfiles.get(context.contentResolver, it) }
        // Early: a starting game should find the controller it will be played with.
        applyLayout(context, profile?.layout)
        if (pkg == null || profile == null) {
            prefs.edit().remove(KEY_ACTIVE).remove(KEY_SAVED).commit()
            MirrorActivity.close(context)
            return
        }
        val saved = save(context, profile)
        prefs.edit().putString(KEY_ACTIVE, pkg).putString(KEY_SAVED, saved.toString()).commit()
        Log.i(TAG, "Applying the profile of $pkg")

        val cr = context.contentResolver
        profile.performance?.let { performance ->
            Handheld.performance.call { it.setProfile(performance) }
            if (profile.fan == null) {
                Handheld.fan.call { it.setMode(ProfileFan.fanModeFor(performance)) }
            }
        }
        profile.fan?.let { fan -> Handheld.fan.call { it.setMode(fan) } }
        profile.controller?.let { ControllerFocus.applyTemporarily(context, it) }
        profile.screens?.let { ThorSettings.putInt(cr, ThorSettings.SCREEN_MODE, it) }
        profile.forceLandscape?.let {
            ThorSettings.putInt(cr, ThorSettings.FORCE_LANDSCAPE, if (it) 1 else 0)
        }
        profile.stickLights?.let { on -> Handheld.lighting.call { it.setEnabled(on) } }
        if (profile.blankBottom == true) ThorSettings.putInt(cr, ThorSettings.BOTTOM_BLANK, 1)
        // Applied by KeyHandler in system_server (overlay, run from cable) and the gyro aiming.
        profile.statsOverlay?.let { ThorSettings.putInt(cr, ThorSettings.STATS_OVERLAY, it) }
        profile.bypass?.let { ThorSettings.putInt(cr, ThorSettings.BYPASS_GAMING, if (it) 1 else 0) }
        profile.gyro?.let { ThorSettings.putInt(cr, ThorSettings.GYRO_MODE, it) }

        if (profile.mapping.isNotEmpty()) applyMapping(context, profile.mapping)
        if (profile.mirror != null && profile.blankBottom != true) {
            MirrorActivity.show(context, pkg, profile.mirror)
        } else {
            MirrorActivity.close(context)
        }
    }

    /**
     * Sets the gamepad to [layout], or back to the user's own for null. Not part of [save] and
     * [restore]: to and from the switch layout the controller disconnects and connects again as
     * another one, so it must change once, and only if it has to.
     */
    private suspend fun applyLayout(context: Context, layout: String?) {
        val prefs = prefs(context)
        val usual = prefs.getString(KEY_USUAL_LAYOUT, null)
        val target = layout ?: usual ?: return
        val current = Handheld.gamepad.call { it.getLayout() }.getOrNull() ?: return
        // Before the change: the HAL keeps the game's layout across a reboot.
        if (usual == null) prefs.edit().putString(KEY_USUAL_LAYOUT, current).commit()
        if (target != current) {
            // On failure the user's own stays saved, for the next try.
            Handheld.gamepad.call { it.setLayout(target) }.onFailure { return }
        }
        if (layout == null) prefs.edit().remove(KEY_USUAL_LAYOUT).commit()
    }

    /** Saves the current values of what [profile] changes. */
    private suspend fun save(context: Context, profile: GameProfile): JSONObject {
        val cr = context.contentResolver
        val saved = JSONObject()
        if (profile.performance != null || profile.fan != null) {
            Handheld.performance.call { it.getProfile() }.onSuccess { saved.put(PERFORMANCE, it) }
            Handheld.fan.call { it.getMode() }.onSuccess { saved.put(FAN, it) }
        }
        if (profile.controller != null) saved.put(CONTROLLER, ControllerFocus.get(context))
        if (profile.screens != null) {
            saved.put(
                SCREENS,
                ThorSettings.getInt(cr, ThorSettings.SCREEN_MODE, ThorSettings.SCREEN_MODE_BOTH),
            )
        }
        if (profile.forceLandscape != null) {
            saved.put(FORCE_LANDSCAPE, ThorSettings.getInt(cr, ThorSettings.FORCE_LANDSCAPE, 0))
        }
        if (profile.stickLights != null) {
            Handheld.lighting.call { it.isEnabled() }.onSuccess { saved.put(STICK_LIGHTS, it) }
        }
        if (profile.blankBottom == true) saved.put(BLANK_BOTTOM, 0)
        if (profile.statsOverlay != null) {
            saved.put(
                STATS_OVERLAY,
                ThorSettings.getInt(cr, ThorSettings.STATS_OVERLAY, ThorSettings.STATS_OFF),
            )
        }
        if (profile.bypass != null) {
            saved.put(BYPASS, ThorSettings.getInt(cr, ThorSettings.BYPASS_GAMING, 0))
        }
        if (profile.gyro != null) {
            saved.put(GYRO, ThorSettings.getInt(cr, ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF))
        }
        return saved
    }

    /** Puts back what the active profile changed, and stops its mapping. */
    private suspend fun restore(context: Context) {
        val prefs = prefs(context)
        val json = prefs.getString(KEY_SAVED, null)
        val active = prefs.getString(KEY_ACTIVE, null)
        if (active != null) stopMapping()
        if (json == null) return
        val saved =
            try {
                JSONObject(json)
            } catch (e: Exception) {
                Log.w(TAG, "Bad saved values", e)
                return
            }
        val cr = context.contentResolver
        if (saved.has(PERFORMANCE)) {
            val performance = saved.getInt(PERFORMANCE)
            Handheld.performance.call { it.setProfile(performance) }
        }
        if (saved.has(FAN)) {
            val fan = saved.getInt(FAN)
            Handheld.fan.call { it.setMode(fan) }
        }
        if (saved.has(CONTROLLER)) ControllerFocus.restore(context)
        if (saved.has(SCREENS)) {
            ThorSettings.putInt(cr, ThorSettings.SCREEN_MODE, saved.getInt(SCREENS))
        }
        if (saved.has(FORCE_LANDSCAPE)) {
            ThorSettings.putInt(cr, ThorSettings.FORCE_LANDSCAPE, saved.getInt(FORCE_LANDSCAPE))
        }
        if (saved.has(STICK_LIGHTS)) {
            val on = saved.getBoolean(STICK_LIGHTS)
            Handheld.lighting.call { it.setEnabled(on) }
        }
        if (saved.has(BLANK_BOTTOM)) ThorSettings.putInt(cr, ThorSettings.BOTTOM_BLANK, 0)
        if (saved.has(STATS_OVERLAY)) {
            ThorSettings.putInt(cr, ThorSettings.STATS_OVERLAY, saved.getInt(STATS_OVERLAY))
        }
        if (saved.has(BYPASS)) ThorSettings.putInt(cr, ThorSettings.BYPASS_GAMING, saved.getInt(BYPASS))
        if (saved.has(GYRO)) ThorSettings.putInt(cr, ThorSettings.GYRO_MODE, saved.getInt(GYRO))
        prefs.edit().remove(KEY_SAVED).commit()
    }

    /** Turns [controls] on, on the top screen as it is oriented now. */
    suspend fun applyMapping(context: Context, controls: List<MappedControl>) {
        val display = Screens.displayFor(context, Screen.TOP) ?: return
        val mapping = toTouchMapping(display, controls)
        Handheld.gamepad.call { it.setTouchMapping(mapping) }
    }

    /** After the top screen turned: the active game's mapping, turned with it. */
    suspend fun reapplyMapping(context: Context, pkg: String?) {
        if (pkg == null || pkg != activeGame(context)) return
        val controls = GameProfiles.get(context.contentResolver, pkg)?.mapping.orEmpty()
        if (controls.isNotEmpty()) applyMapping(context, controls)
    }

    suspend fun stopMapping() {
        val off =
            TouchMapping().apply {
                width = 0
                height = 0
                controls = emptyArray()
            }
        Handheld.gamepad.call { it.setTouchMapping(off) }
    }

    /**
     * The HAL's virtual touchscreen works in the display's rotation-0 pixels; the controls are
     * in the screen as shown, so they are turned with the display's current rotation.
     */
    private fun toTouchMapping(display: Display, controls: List<MappedControl>): TouchMapping {
        val mode = display.mode
        // The panel's size at rotation 0.
        val naturalWidth = mode.physicalWidth
        val naturalHeight = mode.physicalHeight
        val rotation = display.rotation
        val shortSide = min(naturalWidth, naturalHeight)
        return TouchMapping().apply {
            width = naturalWidth
            height = naturalHeight
            this.controls =
                controls
                    .take(MappedControl.MAX_CONTROLS)
                    .map { c ->
                        // (x, y) as shown -> (u, v) at rotation 0, both 0..1.
                        val (u, v) =
                            when (rotation) {
                                Surface.ROTATION_90 -> (1f - c.y) to c.x
                                Surface.ROTATION_180 -> (1f - c.x) to (1f - c.y)
                                Surface.ROTATION_270 -> c.y to (1f - c.x)
                                else -> c.x to c.y
                            }
                        TouchControl().apply {
                            type = c.type
                            input = c.input
                            x = (u * (naturalWidth - 1)).roundToInt()
                            y = (v * (naturalHeight - 1)).roundToInt()
                            radius = (c.radius * shortSide).roundToInt().coerceAtLeast(1)
                        }
                    }
                    .toTypedArray()
        }
    }

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Same coupling as the Performance pane's ProfileCoupling, without its UI messages. */
private object ProfileFan {
    fun fanModeFor(profile: Int): Int =
        ProfileCoupling.fanModeFor(profile)
}
