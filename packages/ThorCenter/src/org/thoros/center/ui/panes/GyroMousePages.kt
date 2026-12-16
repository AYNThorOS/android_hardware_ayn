/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.ContentResolver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.joystick.components.StickVisualizer
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.InfoRow
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.ThorSlider

/** The labels of ThorSettings.GYRO_BUTTON_L1..R3, in order. */
internal val GYRO_BUTTON_LABELS =
    listOf(
        R.string.gyro_button_l1,
        R.string.gyro_button_r1,
        R.string.gyro_button_l2,
        R.string.gyro_button_r2,
        R.string.gyro_button_l3,
        R.string.gyro_button_r3,
    )

/** A Settings.Secure int, kept current while shown. */
@Composable
internal fun rememberSetting(key: String, def: Int): Int {
    val cr = LocalContext.current.contentResolver
    val value by
        remember(key) { ThorSettings.intFlow(cr, key, def) }
            .collectAsStateWithLifecycle(remember(key) { ThorSettings.getInt(cr, key, def) })
    return value
}

/** The Controls row summary of gyro aiming. */
@Composable
internal fun gyroSummary(): String {
    val mode = rememberSetting(ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF)
    val button = rememberSetting(ThorSettings.GYRO_BUTTON, ThorSettings.GYRO_BUTTON_L2)
    return when (mode) {
        ThorSettings.GYRO_HOLD ->
            stringResource(
                R.string.gyro_summary_hold,
                stringResource(GYRO_BUTTON_LABELS.getOrElse(button) { R.string.gyro_button_l2 }),
            )
        ThorSettings.GYRO_ALWAYS -> stringResource(R.string.gyro_summary_always)
        else -> stringResource(R.string.gyro_summary_off)
    }
}

/** The Controls row summary of mouse mode. */
@Composable
internal fun mouseSummary(): String {
    val on = rememberSetting(ThorSettings.MOUSE_MODE, 0) != 0
    val holdSelect = rememberSetting(ThorSettings.MOUSE_HOLD_SELECT, 1) != 0
    return stringResource(
        when {
            on -> R.string.mouse_summary_on
            holdSelect -> R.string.mouse_summary_off_hold
            else -> R.string.mouse_summary_off
        }
    )
}

/** A 1..10 setting on a slider. The value shown follows the finger, the setting follows it. */
@Composable
private fun LevelSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    var dragged by remember { mutableStateOf<Int?>(null) }
    val shown = dragged ?: value
    ThorSlider(
        label = label,
        value = shown.toFloat(),
        onValueChange = {
            val level = it.roundToInt().coerceIn(1, 10)
            if (level != shown) {
                dragged = level
                onChange(level)
            }
        },
        valueText = shown.toString(),
        valueRange = 1f..10f,
        steps = 8,
        keyStep = 1f,
        onValueChangeFinished = { dragged = null },
        compact = true,
    )
}

/** Gyro aiming: turning the device moves a stick of the built-in controller (GyroAim.cpp). */
@Composable
internal fun GyroAimPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val sensors = remember { context.getSystemService(SensorManager::class.java) }
    val hasGyro = remember { sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null }

    val mode = rememberSetting(ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF)
    val button = rememberSetting(ThorSettings.GYRO_BUTTON, ThorSettings.GYRO_BUTTON_L2)
    val target = rememberSetting(ThorSettings.GYRO_TARGET, ThorSettings.GYRO_TARGET_RIGHT)
    val sensitivity =
        rememberSetting(ThorSettings.GYRO_SENSITIVITY, ThorSettings.GYRO_SENSITIVITY_DEFAULT)
            .coerceIn(1, 10)
    val sensitivityY =
        rememberSetting(ThorSettings.GYRO_SENSITIVITY_Y, ThorSettings.GYRO_SENSITIVITY_LINKED)
    val invertY = rememberSetting(ThorSettings.GYRO_INVERT_Y, 0) != 0
    val deadzone = rememberSetting(ThorSettings.GYRO_DEADZONE, ThorSettings.GYRO_DEADZONE_SMALL)
    val mouseOn = rememberSetting(ThorSettings.MOUSE_MODE, 0) != 0
    val separate = sensitivityY != ThorSettings.GYRO_SENSITIVITY_LINKED
    val effectiveY = if (separate) sensitivityY.coerceIn(1, 10) else sensitivity

    fun put(key: String, value: Int) {
        ThorSettings.putInt(cr, key, value)
    }

    SubPage(title = stringResource(R.string.gyro_title), onBack = onBack, hints = pageHints()) {
        FooterText(stringResource(R.string.gyro_intro))
        if (!hasGyro) {
            FooterText(stringResource(R.string.gyro_no_sensor))
            return@SubPage
        }
        if (mouseOn && mode != ThorSettings.GYRO_OFF) {
            FooterText(stringResource(R.string.gyro_paused_by_mouse))
        }

        val on = mode != ThorSettings.GYRO_OFF
        LabeledGroup(label = null) {
            ControlRow(
                title = stringResource(R.string.gyro_mode_title),
                summary = stringResource(R.string.gyro_mode_summary),
                shape = ThorShapes.vertical(0, 3),
            ) {
                SegmentedChoice(
                    options =
                        listOf(
                            Choice(ThorSettings.GYRO_OFF, stringResource(R.string.gyro_mode_off)),
                            Choice(ThorSettings.GYRO_HOLD, stringResource(R.string.gyro_mode_hold)),
                            Choice(
                                ThorSettings.GYRO_ALWAYS,
                                stringResource(R.string.gyro_mode_always),
                            ),
                        ),
                    selected = mode,
                    onSelect = {
                        // The gyro action turns the last mode back on.
                        if (it != ThorSettings.GYRO_OFF) put(ThorSettings.GYRO_LAST_MODE, it)
                        put(ThorSettings.GYRO_MODE, it)
                    },
                )
            }
            ControlRow(
                title = stringResource(R.string.gyro_button_title),
                summary = stringResource(R.string.gyro_button_summary),
                shape = ThorShapes.vertical(1, 3),
                enabled = mode == ThorSettings.GYRO_HOLD,
            ) {
                SegmentedChoice(
                    options =
                        GYRO_BUTTON_LABELS.mapIndexed { i, label ->
                            Choice(i, stringResource(label))
                        },
                    selected = button,
                    onSelect = { put(ThorSettings.GYRO_BUTTON, it) },
                    enabled = mode == ThorSettings.GYRO_HOLD,
                    minItemWidth = 48.dp,
                )
            }
            ControlRow(
                title = stringResource(R.string.gyro_target_title),
                summary = stringResource(R.string.gyro_target_summary),
                shape = ThorShapes.vertical(2, 3),
                enabled = on,
            ) {
                SegmentedChoice(
                    options =
                        listOf(
                            Choice(
                                ThorSettings.GYRO_TARGET_LEFT,
                                stringResource(R.string.gyro_target_left),
                            ),
                            Choice(
                                ThorSettings.GYRO_TARGET_RIGHT,
                                stringResource(R.string.gyro_target_right),
                            ),
                        ),
                    selected = target,
                    onSelect = { put(ThorSettings.GYRO_TARGET, it) },
                    enabled = on,
                )
            }
        }

        LabeledGroup(label = stringResource(R.string.gyro_sensitivity_title)) {
            LevelSlider(
                label =
                    stringResource(
                        if (separate) R.string.gyro_sensitivity_x_title
                        else R.string.gyro_sensitivity_title
                    ),
                value = sensitivity,
                onChange = { put(ThorSettings.GYRO_SENSITIVITY, it) },
            )
            if (separate) {
                LevelSlider(
                    label = stringResource(R.string.gyro_sensitivity_y_title),
                    value = effectiveY,
                    onChange = { put(ThorSettings.GYRO_SENSITIVITY_Y, it) },
                )
            }
            SwitchRow(
                title = stringResource(R.string.gyro_separate_title),
                summary = stringResource(R.string.gyro_separate_summary),
                checked = separate,
                onCheckedChange = {
                    put(
                        ThorSettings.GYRO_SENSITIVITY_Y,
                        if (it) sensitivity else ThorSettings.GYRO_SENSITIVITY_LINKED,
                    )
                },
                shape = ThorShapes.vertical(0, 3),
            )
            SwitchRow(
                title = stringResource(R.string.gyro_invert_title),
                summary = stringResource(R.string.gyro_invert_summary),
                checked = invertY,
                onCheckedChange = { put(ThorSettings.GYRO_INVERT_Y, if (it) 1 else 0) },
                shape = ThorShapes.vertical(1, 3),
            )
            ControlRow(
                title = stringResource(R.string.gyro_deadzone_title),
                summary = stringResource(R.string.gyro_deadzone_summary),
                shape = ThorShapes.vertical(2, 3),
            ) {
                SegmentedChoice(
                    options =
                        listOf(
                            Choice(
                                ThorSettings.GYRO_DEADZONE_SMALL,
                                stringResource(R.string.gyro_deadzone_small),
                            ),
                            Choice(
                                ThorSettings.GYRO_DEADZONE_MEDIUM,
                                stringResource(R.string.gyro_deadzone_medium),
                            ),
                            Choice(
                                ThorSettings.GYRO_DEADZONE_LARGE,
                                stringResource(R.string.gyro_deadzone_large),
                            ),
                        ),
                    selected = deadzone,
                    onSelect = { put(ThorSettings.GYRO_DEADZONE, it) },
                )
            }
        }

        ThorCard(title = stringResource(R.string.gyro_preview_title)) {
            FooterText(stringResource(R.string.gyro_preview_summary))
            val preview =
                rememberGyroPreview(
                    sensors = sensors,
                    sensitivityX = sensitivity,
                    sensitivityY = effectiveY,
                    invertY = invertY,
                    deadzone = deadzone,
                )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                StickVisualizer(
                    x = preview.x,
                    y = preview.y,
                    label = stringResource(R.string.gyro_preview_description),
                )
            }
        }
    }
}

/** The preview's stick, -1..1 per axis. */
private class GyroPreviewState {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
}

/**
 * Runs the gyroscope while shown and turns it into a stick the way the HAL does
 * (hardware/ayn/handheld/GyroAim.cpp; keep the two in sync).
 */
@Composable
private fun rememberGyroPreview(
    sensors: SensorManager?,
    sensitivityX: Int,
    sensitivityY: Int,
    invertY: Boolean,
    deadzone: Int,
): GyroPreviewState {
    val state = remember { GyroPreviewState() }
    DisposableEffect(sensors, sensitivityX, sensitivityY, invertY, deadzone) {
        val gyro = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val accel = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val math = GyroMath(sensitivityX, sensitivityY, invertY, deadzone, accel != null)
        val listener =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_ACCELEROMETER -> math.onAccel(event.values)
                        Sensor.TYPE_GYROSCOPE ->
                            math.onGyro(event.values)?.let { (x, y) ->
                                state.x = x
                                state.y = y
                            }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
            }
        if (sensors != null && gyro != null) {
            sensors.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
            accel?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        onDispose {
            sensors?.unregisterListener(listener)
            state.x = 0f
            state.y = 0f
        }
    }
    return state
}

/** GyroAim.cpp's output, as a stick deflection of -1..1 per axis. */
private class GyroMath(
    sensitivityX: Int,
    sensitivityY: Int,
    private val invertY: Boolean,
    deadzone: Int,
    private val useGravity: Boolean,
) {
    private val scaleX = sensitivityX / FULL_SCALE_RATE
    private val scaleY = sensitivityY / FULL_SCALE_RATE
    private val deadzone = DEADZONES.getOrElse(deadzone) { DEADZONES[0] }
    private val gravity = FloatArray(3)
    private var haveGravity = false

    fun onAccel(v: FloatArray) {
        for (i in 0..2) {
            gravity[i] =
                if (haveGravity) gravity[i] + (v[i] - gravity[i]) * GRAVITY_ALPHA else v[i]
        }
        haveGravity = true
    }

    fun onGyro(v: FloatArray): Pair<Float, Float>? {
        val yaw =
            if (useGravity) {
                if (!haveGravity) return null
                val norm =
                    sqrt(
                        gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]
                    )
                if (norm < MIN_GRAVITY) return null
                val world = (v[1] * gravity[1] + v[2] * gravity[2]) / norm
                sign(world) * min(abs(world) * YAW_RELAX, hypot(v[1], v[2]))
            } else {
                v[2]
            }
        val x = -past(yaw) * scaleX
        var y = -past(v[0]) * scaleY
        if (invertY) y = -y
        return x.coerceIn(-1f, 1f) to y.coerceIn(-1f, 1f)
    }

    private fun past(rate: Float): Float {
        val past = abs(rate) - deadzone
        return if (past > 0) sign(rate) * past else 0f
    }

    private companion object {
        const val FULL_SCALE_RATE = 10f
        val DEADZONES = floatArrayOf(0.03f, 0.06f, 0.12f)
        const val YAW_RELAX = 1.41f
        const val GRAVITY_ALPHA = 0.1f
        const val MIN_GRAVITY = 1f
    }
}

/** Mouse mode: the controller drives a pointer (MouseMapper.cpp). */
@Composable
internal fun MouseModePage(onBack: () -> Unit) {
    val cr: ContentResolver = LocalContext.current.contentResolver
    val on = rememberSetting(ThorSettings.MOUSE_MODE, 0) != 0
    val holdSelect = rememberSetting(ThorSettings.MOUSE_HOLD_SELECT, 1) != 0
    val speed =
        rememberSetting(ThorSettings.MOUSE_SPEED, ThorSettings.MOUSE_SPEED_DEFAULT).coerceIn(1, 10)
    val scrollSpeed =
        rememberSetting(ThorSettings.MOUSE_SCROLL_SPEED, ThorSettings.MOUSE_SPEED_DEFAULT)
            .coerceIn(1, 10)

    SubPage(title = stringResource(R.string.mouse_title), onBack = onBack, hints = pageHints()) {
        FooterText(stringResource(R.string.mouse_intro))
        LabeledGroup(label = null) {
            SwitchRow(
                title = stringResource(R.string.mouse_enable_title),
                summary = stringResource(R.string.mouse_enable_summary),
                checked = on,
                onCheckedChange = {
                    ThorSettings.putInt(cr, ThorSettings.MOUSE_MODE, if (it) 1 else 0)
                },
                shape = ThorShapes.vertical(0, 2),
            )
            SwitchRow(
                title = stringResource(R.string.mouse_hold_select_title),
                summary = stringResource(R.string.mouse_hold_select_summary),
                checked = holdSelect,
                onCheckedChange = {
                    ThorSettings.putInt(cr, ThorSettings.MOUSE_HOLD_SELECT, if (it) 1 else 0)
                },
                shape = ThorShapes.vertical(1, 2),
            )
        }
        LabeledGroup(label = null) {
            LevelSlider(
                label = stringResource(R.string.mouse_speed_title),
                value = speed,
                onChange = { ThorSettings.putInt(cr, ThorSettings.MOUSE_SPEED, it) },
            )
            LevelSlider(
                label = stringResource(R.string.mouse_scroll_speed_title),
                value = scrollSpeed,
                onChange = { ThorSettings.putInt(cr, ThorSettings.MOUSE_SCROLL_SPEED, it) },
            )
        }
        val controls =
            listOf(
                R.string.mouse_control_pointer_title to R.string.mouse_control_pointer,
                R.string.mouse_control_scroll_title to R.string.mouse_control_scroll,
                R.string.mouse_control_left_title to R.string.mouse_control_left,
                R.string.mouse_control_right_title to R.string.mouse_control_right,
            )
        LabeledGroup(label = stringResource(R.string.mouse_controls_title)) {
            controls.forEachIndexed { i, (title, summary) ->
                InfoRow(
                    title = stringResource(title),
                    summary = stringResource(summary),
                    shape = ThorShapes.vertical(i, controls.size),
                )
            }
        }
    }
}
