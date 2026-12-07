/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.DpadSlider
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.UnavailableCard
import org.thoros.center.ui.components.focusRing
import org.thoros.center.vm.Light
import org.thoros.center.vm.LightingViewModel
import vendor.ayn.hardware.handheld.LightEffect
import vendor.ayn.hardware.handheld.LightZone

private const val MIN_LIGHT_BRIGHTNESS = 5

@Composable
fun LightingPane() {
    val vm: LightingViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources
    var customColorOpen by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(title = stringResource(R.string.pane_lighting))
        when (state.available) {
            null -> return@PaneScaffold
            false -> {
                UnavailableCard(stringResource(R.string.lighting_unavailable))
                return@PaneScaffold
            }
            true -> {}
        }

        SwitchRow(
            title = stringResource(R.string.lights_master),
            summary = null,
            checked = state.enabled,
            onCheckedChange = vm::setEnabled,
            shape = ThorShapes.Card,
            containerColor =
                if (state.enabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
        )
        if (!state.enabled) return@PaneScaffold

        val first = state.first ?: return@PaneScaffold
        ThorCard(title = stringResource(R.string.lights_look)) {
            LightsPreview(state.zones, state.lights, first)

            ControlRow(title = stringResource(R.string.lights_effect), summary = null) {
                SegmentedChoice(
                    options =
                        LightingViewModel.EFFECTS.map {
                            Choice(it, stringResource(Labels.effect(it)))
                        },
                    selected = first.effect,
                    onSelect = vm::setEffect,
                )
            }

            val usesColor = LightingViewModel.usesColor(first.effect)
            val zonesSupported =
                state.zones.containsAll(listOf(LightZone.LEFT_STICK, LightZone.RIGHT_STICK))
            if (usesColor && zonesSupported) {
                ControlRow(title = stringResource(R.string.lights_colour_applies), summary = null) {
                    SegmentedChoice(
                        options =
                            listOf(
                                Choice(false, stringResource(R.string.lights_both_sticks)),
                                Choice(true, stringResource(R.string.lights_each_stick)),
                            ),
                        selected = state.perStick,
                        onSelect = vm::setPerStick,
                    )
                }
                if (state.perStick) {
                    ControlRow(title = stringResource(R.string.lights_editing), summary = null) {
                        SegmentedChoice(
                            options =
                                listOf(
                                    Choice(
                                        LightZone.LEFT_STICK,
                                        stringResource(R.string.lights_left_stick),
                                    ),
                                    Choice(
                                        LightZone.RIGHT_STICK,
                                        stringResource(R.string.lights_right_stick),
                                    ),
                                ),
                            selected = state.editing,
                            onSelect = vm::setEditing,
                        )
                    }
                }
            }

            if (usesColor) {
                val colourTitle =
                    when {
                        !state.perStick -> stringResource(R.string.lights_colour)
                        state.editing == LightZone.RIGHT_STICK ->
                            stringResource(R.string.lights_colour_right)
                        else -> stringResource(R.string.lights_colour_left)
                    }
                ControlRow(title = colourTitle, summary = null) {
                    Swatches(
                        label = colourTitle,
                        selected = state.editedColor,
                        onSelect = vm::setColor,
                        onCustom = { customColorOpen = true },
                    )
                }
            }

            val brightnessLabel = stringResource(R.string.lights_brightness, first.brightness)
            Column {
                Text(
                    text = brightnessLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                DpadSlider(
                    value = first.brightness.toFloat(),
                    onValueChange = { vm.setBrightness(it.roundToInt()) },
                    label = brightnessLabel,
                    valueRange = MIN_LIGHT_BRIGHTNESS.toFloat()..100f,
                    keyStep = 5f,
                )
            }
        }

        RowGroup {
            SwitchRow(
                title = stringResource(R.string.lights_battery_title),
                summary = stringResource(R.string.lights_battery_summary),
                checked = state.batteryIndicator,
                onCheckedChange = vm::setBatteryIndicator,
                shape = ThorShapes.vertical(0, 2),
            )
            SwitchRow(
                title = stringResource(R.string.lights_notifications_title),
                summary = stringResource(R.string.lights_notifications_summary),
                checked = state.notificationIndicator,
                onCheckedChange = vm::setNotificationIndicator,
                shape = ThorShapes.vertical(1, 2),
            )
        }
    }

    if (customColorOpen) {
        CustomColorDialog(
            initial = state.editedColor ?: Labels.COLORS.first().first,
            onConfirm = {
                vm.setColor(it)
                customColorOpen = false
            },
            onDismiss = { customColorOpen = false },
        )
    }
}

private fun rgb(color: Int) = Color(0xFF000000.toInt() or (color and 0xFFFFFF))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(label: String, selected: Int?, onSelect: (Int) -> Unit, onCustom: () -> Unit) {
    val res = LocalContext.current.resources
    val isCustom = selected != null && Labels.COLORS.none { it.first == selected }
    FlowRow(
        modifier = Modifier.selectableGroup().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Labels.COLORS.forEach { (color, name) ->
            Swatch(
                fill = Brush.linearGradient(listOf(rgb(color), rgb(color))),
                selected = color == selected,
                description = stringResource(name),
                onClick = { onSelect(color) },
            )
        }
        Swatch(
            fill =
                if (isCustom) {
                    Brush.linearGradient(listOf(rgb(selected!!), rgb(selected)))
                } else {
                    Brush.sweepGradient(
                        listOf(
                            Color.Red,
                            Color.Yellow,
                            Color.Green,
                            Color.Cyan,
                            Color.Blue,
                            Color.Magenta,
                            Color.Red,
                        )
                    )
                },
            selected = isCustom,
            description = res.getString(R.string.color_custom),
            onClick = onCustom,
            showEdit = true,
        )
    }
}

@Composable
private fun Swatch(
    fill: Brush,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
    showEdit: Boolean = false,
) {
    val shape = ThorShapes.Pill
    val colors = MaterialTheme.colorScheme
    Box(
        modifier =
            Modifier.size(MinTouch)
                .focusRing(shape)
                .clip(shape)
                .background(fill)
                .border(
                    width = if (selected) 4.dp else 2.dp,
                    color = if (selected) colors.onSurface else colors.outlineVariant,
                    shape = shape,
                )
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (showEdit) {
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Both stick rings, four LEDs each, as the design's preview (decorative but described). */
@Composable
private fun LightsPreview(zones: List<Int>, lights: Map<Int, Light>, first: Light) {
    val measurer = rememberTextMeasurer()
    val labelStyle =
        MaterialTheme.typography.labelMedium.copy(
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    val leftLabel = stringResource(R.string.lights_left_stick)
    val rightLabel = stringResource(R.string.lights_right_stick)
    val ring = MaterialTheme.colorScheme.surfaceContainerHigh
    val ringOutline = MaterialTheme.colorScheme.outlineVariant
    val hole = MaterialTheme.colorScheme.surfaceContainerLowest
    val left = lights[LightZone.LEFT_STICK] ?: first
    val right = lights[LightZone.RIGHT_STICK] ?: if (zones.size > 1) first else left
    val description = stringResource(R.string.lights_preview_description)
    val spectrum = listOf(0xFF3B30, 0xFFD60A, 0x34C759, 0x0A84FF)
    val batteryOn = 0x34C759
    val dim = ringOutline

    Canvas(
        modifier =
            Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = description }
    ) {
        // Design units: 400 x 110, scaled to fit the height and centred.
        val scale = minOf(size.width / 400f, size.height / 110f)
        val dx = (size.width - 400f * scale) / 2f
        fun p(x: Float, y: Float) = Offset(dx + x * scale, y * scale)
        listOf(110f to left, 290f to right).forEachIndexed { side, (cx, light) ->
            drawCircle(ring, 40f * scale, p(cx, 55f))
            drawCircle(ringOutline, 40f * scale, p(cx, 55f), style = Stroke(2f * scale))
            drawCircle(hole, 22f * scale, p(cx, 55f))
            val alpha = 0.35f + 0.65f * light.brightness / 100f
            listOf(0f to -31f, 31f to 0f, 0f to 31f, -31f to 0f).forEachIndexed { k, (ox, oy) ->
                val color =
                    when (light.effect) {
                        LightEffect.SPECTRUM -> rgb(spectrum[k])
                        LightEffect.BATTERY_LEVEL -> if (k < 3) rgb(batteryOn) else dim
                        else -> rgb(light.color)
                    }
                drawCircle(color.copy(alpha = alpha), 8f * scale, p(cx + ox, 55f + oy))
            }
            val layout = measurer.measure(if (side == 0) leftLabel else rightLabel, labelStyle)
            val anchor = p(cx, 108f)
            drawText(
                layout,
                topLeft =
                    Offset(
                        anchor.x - layout.size.width / 2f,
                        (anchor.y - layout.size.height).coerceAtMost(
                            size.height - layout.size.height
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun CustomColorDialog(initial: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var red by remember { mutableFloatStateOf(((initial shr 16) and 0xFF).toFloat()) }
    var green by remember { mutableFloatStateOf(((initial shr 8) and 0xFF).toFloat()) }
    var blue by remember { mutableFloatStateOf((initial and 0xFF).toFloat()) }
    val color = (red.roundToInt() shl 16) or (green.roundToInt() shl 8) or blue.roundToInt()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.color_custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(48.dp)
                            .clip(ThorShapes.Pill)
                            .background(rgb(color))
                )
                listOf(
                        Triple(R.string.color_red_channel, red) { v: Float -> red = v },
                        Triple(R.string.color_green_channel, green) { v: Float -> green = v },
                        Triple(R.string.color_blue_channel, blue) { v: Float -> blue = v },
                    )
                    .forEach { (label, value, set) ->
                        val text = stringResource(label, value.roundToInt())
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                        DpadSlider(
                            value = value,
                            onValueChange = set,
                            label = text,
                            valueRange = 0f..255f,
                            keyStep = 5f,
                        )
                    }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(color) },
                modifier = Modifier.focusRing(ThorShapes.Pill),
            ) {
                Text(stringResource(R.string.dialog_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(ThorShapes.Pill)) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}
