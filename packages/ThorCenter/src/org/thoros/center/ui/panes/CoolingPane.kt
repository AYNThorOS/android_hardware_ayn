/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.ChipChoice
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.StepButton
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.UnavailableCard
import org.thoros.center.ui.components.focusRing
import org.thoros.center.vm.CoolingViewModel
import org.thoros.center.vm.CurvePoint
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.IFan

/** The chart's temperature axis, as in the design. */
private const val CHART_MIN_C = 30
private const val CHART_MAX_C = 90

@Composable
fun CoolingPane() {
    val vm: CoolingViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val res = LocalContext.current.resources

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(
            title = stringResource(R.string.pane_cooling),
            trailing =
                live?.let {
                    stringResource(
                        R.string.cooling_header_live,
                        it.duty,
                        Math.round(it.temperatureMilliC / 1000f),
                    )
                },
        )
        when (state.available) {
            null -> return@PaneScaffold
            false -> {
                UnavailableCard(stringResource(R.string.cooling_unavailable))
                return@PaneScaffold
            }
            true -> {}
        }

        ChipChoice(
            options = Labels.FAN_MODES.map { Choice(it, stringResource(Labels.fanMode(it))) },
            selected = state.mode,
            onSelect = vm::setMode,
            modifier = Modifier.semantics { contentDescription = res.getString(R.string.fan_mode) },
        )

        val mode = state.mode
        val curve = state.curveOf(mode)
        val editable = mode == FanMode.CUSTOM && curve.isNotEmpty()
        ThorCard(
            title = Labels.curveTitle(res, mode, state.fixedDuty),
            titleTrailing =
                stringResource(
                    when (mode) {
                        FanMode.CUSTOM -> R.string.curve_hint_custom
                        FanMode.FIXED -> R.string.curve_hint_fixed
                        else -> R.string.curve_hint_preset
                    }
                ),
        ) {
            FanCurveChart(
                curve = curve,
                extendToEdges = mode != FanMode.FIXED,
                selected = if (editable) state.selected else null,
                nowCelsius = live?.let { it.temperatureMilliC / 1000f },
                description =
                    stringResource(
                        R.string.curve_chart_description,
                        curve.joinToString(", ") {
                            res.getString(R.string.curve_point_short, it.temperature, it.duty)
                        },
                    ),
            )
            if (editable) {
                CurveEditor(
                    curve = curve,
                    selected = state.selected.coerceIn(curve.indices),
                    onSelect = vm::selectPoint,
                    onNudge = vm::nudge,
                )
            }
            if (mode == FanMode.FIXED) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StepButton(
                        text = stringResource(R.string.step_minus_5_percent),
                        contentDescription = stringResource(R.string.fixed_speed_lower),
                        onClick = { vm.setFixedDuty(state.fixedDuty - 5) },
                        enabled = state.fixedDuty > CoolingViewModel.MIN_FIXED_DUTY,
                    )
                    StepButton(
                        text = stringResource(R.string.step_plus_5_percent),
                        contentDescription = stringResource(R.string.fixed_speed_raise),
                        onClick = { vm.setFixedDuty(state.fixedDuty + 5) },
                        enabled = state.fixedDuty < 100,
                    )
                }
            }
            if (
                mode != FanMode.CUSTOM &&
                    mode != FanMode.FIXED &&
                    curve.size >= IFan.MIN_CURVE_POINTS
            ) {
                PillButton(
                    text = stringResource(R.string.curve_copy_to_custom),
                    onClick = vm::copyToCustom,
                    outlined = true,
                )
            }
        }

        SwitchRow(
            title = stringResource(R.string.fan_stop_below_title),
            summary = stringResource(R.string.fan_stop_below_summary),
            checked = state.stopBelow,
            onCheckedChange = vm::setStopBelow,
            shape = ThorShapes.Card,
        )
        FooterText(stringResource(R.string.cooling_footer))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CurveEditor(
    curve: List<CurvePoint>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onNudge: (Int, Int) -> Unit,
) {
    val point = curve[selected]
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterVertically).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            curve.forEachIndexed { index, p ->
                val isSelected = index == selected
                val label =
                    stringResource(
                        R.string.curve_point_description,
                        index + 1,
                        p.temperature,
                        p.duty,
                    )
                Box(
                    modifier =
                        Modifier.size(MinTouch)
                            .focusRing(ThorShapes.Pill)
                            .clip(ThorShapes.Pill)
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelect(index) },
                            )
                            .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.bodyLarge,
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
        Text(
            text =
                stringResource(
                    R.string.curve_point_selected,
                    selected + 1,
                    point.temperature,
                    point.duty,
                ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.CenterVertically).widthIn(min = 150.dp),
        )
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StepButton(
                text = stringResource(R.string.step_minus_celsius),
                contentDescription = stringResource(R.string.curve_temperature_lower),
                onClick = { onNudge(-1, 0) },
            )
            StepButton(
                text = stringResource(R.string.step_plus_celsius),
                contentDescription = stringResource(R.string.curve_temperature_raise),
                onClick = { onNudge(1, 0) },
            )
            StepButton(
                text = stringResource(R.string.step_minus_percent),
                contentDescription = stringResource(R.string.curve_duty_lower),
                onClick = { onNudge(0, -5) },
            )
            StepButton(
                text = stringResource(R.string.step_plus_percent),
                contentDescription = stringResource(R.string.curve_duty_raise),
                onClick = { onNudge(0, 5) },
            )
        }
    }
}

/** The fan curve chart of the design: 30 to 90 °C across, 0 to 100% up. */
@Composable
private fun FanCurveChart(
    curve: List<CurvePoint>,
    extendToEdges: Boolean,
    selected: Int?,
    nowCelsius: Float?,
    description: String,
) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.onSurfaceVariant)
    val nowStyle = labelStyle.copy(color = colors.tertiary)
    val nowLabel = nowCelsius?.let { stringResource(R.string.curve_now, Math.round(it)) }
    val yLabels =
        listOf(
            100 to stringResource(R.string.percent, 100),
            50 to stringResource(R.string.percent, 50),
            0 to stringResource(R.string.percent, 0),
        )
    val xLabels =
        listOf(
            CHART_MIN_C to stringResource(R.string.temperature_c, CHART_MIN_C),
            60 to stringResource(R.string.temperature_c, 60),
            CHART_MAX_C to stringResource(R.string.temperature_c, CHART_MAX_C),
        )

    Canvas(
        modifier =
            Modifier.fillMaxWidth().aspectRatio(760f / 250f).semantics {
                contentDescription = description
            }
    ) {
        // Design units: a 760 x 250 box, plot from (50, 20) to (750, 220).
        val sx = size.width / 760f
        val sy = size.height / 250f
        fun x(celsius: Float) =
            (50f +
                (celsius.coerceIn(CHART_MIN_C.toFloat(), CHART_MAX_C.toFloat()) - CHART_MIN_C) *
                    (700f / (CHART_MAX_C - CHART_MIN_C))) * sx
        fun y(duty: Float) = (220f - duty.coerceIn(0f, 100f) * 2f) * sy

        for (duty in listOf(0, 25, 50, 75, 100)) {
            drawLine(
                color = colors.outlineVariant,
                start = Offset(50f * sx, y(duty.toFloat())),
                end = Offset(750f * sx, y(duty.toFloat())),
                strokeWidth = 1.dp.toPx(),
            )
        }
        yLabels.forEach { (duty, text) ->
            drawLabel(
                measurer,
                text,
                labelStyle,
                Offset(40f * sx, y(duty.toFloat())),
                alignEnd = true,
            )
        }
        xLabels.forEachIndexed { index, (celsius, text) ->
            val layout = measurer.measure(text, labelStyle)
            val left =
                when (index) {
                    0 -> x(celsius.toFloat())
                    xLabels.size - 1 -> x(celsius.toFloat()) - layout.size.width
                    else -> x(celsius.toFloat()) - layout.size.width / 2f
                }
            drawText(layout, topLeft = Offset(left, size.height - layout.size.height))
        }

        if (nowCelsius != null && nowLabel != null) {
            val nx = x(nowCelsius)
            drawLine(
                color = colors.tertiary,
                start = Offset(nx, 14f * sy),
                end = Offset(nx, 220f * sy),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
            )
            val layout = measurer.measure(nowLabel, nowStyle)
            val left = (nx - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
            drawText(
                layout,
                topLeft = Offset(left, (12f * sy - layout.size.height).coerceAtLeast(0f)),
            )
        }

        if (curve.isEmpty()) return@Canvas
        val path = Path()
        val points = curve.map { Offset(x(it.temperature.toFloat()), y(it.duty.toFloat())) }
        if (extendToEdges) {
            path.moveTo(x(CHART_MIN_C.toFloat()), y(0f))
            points.forEach { path.lineTo(it.x, it.y) }
            path.lineTo(x(CHART_MAX_C.toFloat()), y(100f))
        } else {
            path.moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { path.lineTo(it.x, it.y) }
        }
        drawPath(
            path = path,
            color = colors.primary,
            style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round),
        )
        points.forEachIndexed { index, point ->
            val isSelected = index == selected
            val radius = (if (isSelected) 11f else 7f) * sx.coerceAtLeast(sy)
            drawCircle(
                color = if (isSelected) colors.primary else colors.surfaceContainerHighest,
                radius = radius,
                center = point,
            )
            drawCircle(
                color = colors.primary,
                radius = radius,
                center = point,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}

private fun DrawScope.drawLabel(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    anchor: Offset,
    alignEnd: Boolean,
) {
    val layout = measurer.measure(text, style)
    val left = if (alignEnd) anchor.x - layout.size.width else anchor.x
    drawText(layout, topLeft = Offset(left.coerceAtLeast(0f), anchor.y - layout.size.height / 2f))
}
