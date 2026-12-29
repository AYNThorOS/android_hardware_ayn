/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.profiles

import android.content.ContentResolver
import android.graphics.RectF
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.thoros.center.ThorSettings

/**
 * One control of a touch mapping, in the game's screen as shown (logical orientation): [x] and
 * [y] are 0..1 of the screen's width and height, [radius] 0..1 of its shorter side.
 */
data class MappedControl(
    /** One of TouchControl.TYPE_*. */
    val type: Int,
    /** The input, as a bit index of the gamepad's ignore mask (see [GamepadInputs]). */
    val input: Int,
    val x: Float,
    val y: Float,
    val radius: Float = DEFAULT_RADIUS,
) {
    companion object {
        const val DEFAULT_RADIUS = 0.12f
        const val MAX_CONTROLS = 10
    }
}

/**
 * What changes while a game is in front. Null means "don't change"; the game's own values apply
 * when it comes to the front and the previous ones come back when it leaves.
 */
data class GameProfile(
    /** PerformanceProfile; its fan mode comes with it unless [fan] is set. */
    val performance: Int? = null,
    /** FanMode. */
    val fan: Int? = null,
    /** ControllerFocus.FREE, TOP or BOTTOM. */
    val controller: String? = null,
    /**
     * The controller the built-in gamepad reports itself as, and its face buttons: an IGamepad
     * layout (ControlsViewModel.LAYOUT_*).
     */
    val layout: String? = null,
    /** ThorSettings.SCREEN_MODE_*. */
    val screens: Int? = null,
    /** True: the bottom screen is blanked while the game is in front. */
    val blankBottom: Boolean? = null,
    val forceLandscape: Boolean? = null,
    val stickLights: Boolean? = null,
    /** ThorSettings.STATS_*: the performance overlay (STATS_OFF hides it). */
    val statsOverlay: Int? = null,
    /** Run from cable (ThorSettings.BYPASS_GAMING). */
    val bypass: Boolean? = null,
    /** ThorSettings.GYRO_*: gyro aiming. */
    val gyro: Int? = null,
    /** The region of the top screen mirrored on the bottom one, 0..1 of its size. */
    val mirror: RectF? = null,
    val mapping: List<MappedControl> = emptyList(),
) {
    val isEmpty: Boolean
        get() = this == GameProfile()
}

/**
 * The per-game profiles, stored as a JSON object keyed by package in Settings.Secure
 * [ThorSettings.GAME_PROFILES] so that KeyHandler (GameProfileSwitcher) in system_server sees
 * which packages have one.
 */
object GameProfiles {
    private const val TAG = "GameProfiles"

    private const val PERFORMANCE = "performance"
    private const val FAN = "fan"
    private const val CONTROLLER = "controller"
    private const val LAYOUT = "layout"
    private const val SCREENS = "screens"
    private const val BLANK_BOTTOM = "blankBottom"
    private const val FORCE_LANDSCAPE = "forceLandscape"
    private const val STICK_LIGHTS = "stickLights"
    private const val STATS_OVERLAY = "statsOverlay"
    private const val BYPASS = "bypass"
    private const val GYRO = "gyro"
    private const val MIRROR = "mirror"
    private const val MAPPING = "mapping"

    fun load(cr: ContentResolver): Map<String, GameProfile> =
        parse(ThorSettings.getString(cr, ThorSettings.GAME_PROFILES))

    fun flow(cr: ContentResolver): Flow<Map<String, GameProfile>> =
        ThorSettings.stringFlow(cr, ThorSettings.GAME_PROFILES).map(::parse)

    fun get(cr: ContentResolver, pkg: String): GameProfile? = load(cr)[pkg]

    /** Sets [pkg]'s profile; null removes it. */
    @Synchronized
    fun put(cr: ContentResolver, pkg: String, profile: GameProfile?) {
        val profiles = load(cr).toMutableMap()
        if (profile == null) profiles.remove(pkg) else profiles[pkg] = profile
        ThorSettings.putString(cr, ThorSettings.GAME_PROFILES, format(profiles))
    }

    /** Applies [change] to [pkg]'s profile, creating it if needed. */
    @Synchronized
    fun update(cr: ContentResolver, pkg: String, change: (GameProfile) -> GameProfile) {
        val profiles = load(cr).toMutableMap()
        profiles[pkg] = change(profiles[pkg] ?: GameProfile())
        ThorSettings.putString(cr, ThorSettings.GAME_PROFILES, format(profiles))
    }

    fun parse(json: String?): Map<String, GameProfile> {
        if (json.isNullOrEmpty()) return emptyMap()
        return try {
            val root = JSONObject(json)
            buildMap {
                root.keys().forEach { pkg ->
                    root.optJSONObject(pkg)?.let { put(pkg, parseProfile(it)) }
                }
            }
        } catch (e: JSONException) {
            Log.w(TAG, "Bad game profiles", e)
            emptyMap()
        }
    }

    private fun parseProfile(o: JSONObject): GameProfile =
        GameProfile(
            performance = o.optIntOrNull(PERFORMANCE),
            fan = o.optIntOrNull(FAN),
            controller = if (o.has(CONTROLLER)) o.optString(CONTROLLER) else null,
            layout = if (o.has(LAYOUT)) o.optString(LAYOUT) else null,
            screens = o.optIntOrNull(SCREENS),
            blankBottom = o.optBooleanOrNull(BLANK_BOTTOM),
            forceLandscape = o.optBooleanOrNull(FORCE_LANDSCAPE),
            stickLights = o.optBooleanOrNull(STICK_LIGHTS),
            statsOverlay = o.optIntOrNull(STATS_OVERLAY),
            bypass = o.optBooleanOrNull(BYPASS),
            gyro = o.optIntOrNull(GYRO),
            mirror =
                o.optJSONArray(MIRROR)?.takeIf { it.length() == 4 }?.let {
                    RectF(
                        it.getDouble(0).toFloat(),
                        it.getDouble(1).toFloat(),
                        it.getDouble(2).toFloat(),
                        it.getDouble(3).toFloat(),
                    )
                },
            mapping =
                o.optJSONArray(MAPPING)?.let { array ->
                    (0 until array.length()).mapNotNull { i ->
                        array.optJSONObject(i)?.let {
                            MappedControl(
                                type = it.optInt("type"),
                                input = it.optInt("input"),
                                x = it.optDouble("x", 0.5).toFloat(),
                                y = it.optDouble("y", 0.5).toFloat(),
                                radius =
                                    it.optDouble("radius", MappedControl.DEFAULT_RADIUS.toDouble())
                                        .toFloat(),
                            )
                        }
                    }
                } ?: emptyList(),
        )

    fun format(profiles: Map<String, GameProfile>): String {
        val root = JSONObject()
        profiles.forEach { (pkg, p) ->
            val o = JSONObject()
            p.performance?.let { o.put(PERFORMANCE, it) }
            p.fan?.let { o.put(FAN, it) }
            p.controller?.let { o.put(CONTROLLER, it) }
            p.layout?.let { o.put(LAYOUT, it) }
            p.screens?.let { o.put(SCREENS, it) }
            p.blankBottom?.let { o.put(BLANK_BOTTOM, it) }
            p.forceLandscape?.let { o.put(FORCE_LANDSCAPE, it) }
            p.stickLights?.let { o.put(STICK_LIGHTS, it) }
            p.statsOverlay?.let { o.put(STATS_OVERLAY, it) }
            p.bypass?.let { o.put(BYPASS, it) }
            p.gyro?.let { o.put(GYRO, it) }
            p.mirror?.let {
                o.put(
                    MIRROR,
                    JSONArray().put(round(it.left)).put(round(it.top))
                        .put(round(it.right)).put(round(it.bottom)),
                )
            }
            if (p.mapping.isNotEmpty()) {
                o.put(
                    MAPPING,
                    JSONArray().apply {
                        p.mapping.forEach { c ->
                            put(
                                JSONObject()
                                    .put("type", c.type)
                                    .put("input", c.input)
                                    .put("x", round(c.x))
                                    .put("y", round(c.y))
                                    .put("radius", round(c.radius))
                            )
                        }
                    },
                )
            }
            root.put(pkg, o)
        }
        return root.toString()
    }

    /** 4 decimals: enough for screen positions, and the setting stays readable. */
    private fun round(v: Float): Double = Math.round(v * 10000.0) / 10000.0

    private fun JSONObject.optIntOrNull(key: String): Int? = if (has(key)) optInt(key) else null

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
        if (has(key)) optBoolean(key) else null
}

/** The gamepad inputs, as bit indexes of IGamepad's ignore mask, with their short labels. */
object GamepadInputs {
    const val UP = 0
    const val DOWN = 1
    const val LEFT = 2
    const val RIGHT = 3
    const val X = 4
    const val Y = 5
    const val A = 6
    const val B = 7
    const val L1 = 8
    const val R1 = 9
    const val SELECT = 10
    const val START = 11
    const val L3 = 12
    const val R3 = 13
    const val L2 = 16
    const val R2 = 17
    const val LEFT_STICK = 18
    const val RIGHT_STICK = 19

    fun isStick(input: Int) = input == LEFT_STICK || input == RIGHT_STICK

    fun label(input: Int): String =
        when (input) {
            UP -> "↑"
            DOWN -> "↓"
            LEFT -> "←"
            RIGHT -> "→"
            X -> "X"
            Y -> "Y"
            A -> "A"
            B -> "B"
            L1 -> "L1"
            R1 -> "R1"
            SELECT -> "Select"
            START -> "Start"
            L3 -> "L3"
            R3 -> "R3"
            L2 -> "L2"
            R2 -> "R2"
            // Not "L" and "R": those read as shoulder buttons.
            LEFT_STICK -> "LS"
            RIGHT_STICK -> "RS"
            else -> "?"
        }
}
