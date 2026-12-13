/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.Section
import org.thoros.center.ui.TabHints
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.InfoRow
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.PaneScaffold
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RestoreFocus
import org.thoros.center.ui.components.SectionLabel
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.StepButton
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.UnavailableCard
import org.thoros.center.ui.components.focusRing
import org.thoros.center.ui.components.opener
import org.thoros.center.ui.components.paneSection
import org.thoros.center.ui.components.rememberOpener
import org.thoros.center.vm.AdvancedViewModel
import org.thoros.center.vm.BatteryViewModel
import org.thoros.center.vm.CoolingViewModel
import org.thoros.center.vm.CurvePoint
import org.thoros.center.vm.FanLive
import org.thoros.center.vm.OverviewViewModel
import org.thoros.center.vm.PerformanceViewModel
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.IFan

/** The chart's temperature axis, as in the design. */
private const val CHART_MIN_C = 30
private const val CHART_MAX_C = 90

private const val ACTION_CHARGING_CONTROL = "org.lineageos.lineageparts.CHARGING_CONTROL_SETTINGS"

/** Charge limits offered; [LIMIT_OFF] turns charge control off. */
private const val LIMIT_OFF = 0
private const val LIMIT_NONE_SELECTED = -1
private val LIMITS = listOf(70, 80, 90, LIMIT_OFF)

/** The sub-pages of the Power tab. */
private const val PAGE_FAN_MODE = "fan_mode"
private const val PAGE_FAN_CURVE = "fan_curve"

/**
 * Power: the performance profile with the live readings, then Fan, Battery and Advanced as
 * sections (L2 / R2 jump between them). Fan mode and the fan curve are sub-pages.
 */
@Composable
fun PowerTab(sections: SectionState) {
    val performance: PerformanceViewModel = viewModel()
    val overview: OverviewViewModel = viewModel()
    val cooling: CoolingViewModel = viewModel()
    val battery: BatteryViewModel = viewModel()
    val advanced: AdvancedViewModel = viewModel()
    val profile by performance.state.collectAsStateWithLifecycle()
    val live by overview.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val quick by overview.quick.collectAsStateWithLifecycle()
    val fan by cooling.state.collectAsStateWithLifecycle()
    val fanLive by cooling.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val res = LocalContext.current.resources
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val opener = rememberOpener()

    LifecycleResumeEffect(Unit) {
        performance.refresh()
        overview.refreshQuick()
        cooling.refresh()
        battery.refresh()
        advanced.refresh()
        onPauseOrDispose {}
    }

    when (page) {
        PAGE_FAN_MODE ->
            ChoicePage(
                title = stringResource(R.string.fan_mode),
                options = Labels.FAN_MODES.map { Choice(it, stringResource(Labels.fanMode(it))) },
                selected = fan.mode,
                onSelect = cooling::setMode,
                onBack = { page = null },
            )
        PAGE_FAN_CURVE -> FanCurvePage(cooling, fan, fanLive, onBack = { page = null })
        else -> {
            TabHints(sections)
            RestoreFocus(opener)
            PaneScaffold(sections.scroll) {
                Column(modifier = Modifier.paneSection(sections, Section.PROFILE)) {
                    when (profile.available) {
                        true -> ProfileChooser(profile.profile, performance::setProfile)
                        false -> UnavailableCard(stringResource(R.string.performance_unavailable))
                        null -> {}
                    }
                    StatusTiles(
                        res,
                        live,
                        quick,
                        profile.available != false,
                        Modifier.padding(top = 12.dp),
                    )
                    if (profile.available == true) {
                        FooterText(
                            stringResource(R.string.performance_games_hint),
                            Modifier.padding(top = 10.dp),
                        )
                    }
                }

                FanSection(
                    res = res,
                    state = fan,
                    onOpen = { key ->
                        opener.opened(key)
                        page = key
                    },
                    onStopBelow = cooling::setStopBelow,
                    rowModifier = { key -> Modifier.opener(opener, key) },
                    modifier = Modifier.paneSection(sections, Section.FAN),
                )

                BatterySection(battery, Modifier.paneSection(sections, Section.BATTERY))

                AdvancedSection(advanced, Modifier.paneSection(sections, Section.ADVANCED))
            }
        }
    }
}

@Composable
private fun FanSection(
    res: Resources,
    state: CoolingViewModel.State,
    onOpen: (String) -> Unit,
    onStopBelow: (Boolean) -> Unit,
    rowModifier: (String) -> Modifier,
    modifier: Modifier,
) {
    val available = state.available ?: return
    Column(modifier = modifier.fillMaxWidth()) {
        LabeledGroup(label = stringResource(R.string.section_fan)) {
            if (!available) {
                UnavailableCard(stringResource(R.string.cooling_unavailable))
                return@LabeledGroup
            }
            LinkRow(
                title = stringResource(R.string.fan_mode),
                summary = null,
                value = stringResource(Labels.fanMode(state.mode)),
                shape = ThorShapes.vertical(0, 3),
                onClick = { onOpen(PAGE_FAN_MODE) },
                modifier = rowModifier(PAGE_FAN_MODE),
            )
            SwitchRow(
                title = stringResource(R.string.fan_stop_below_title),
                summary = stringResource(R.string.fan_stop_below_summary),
                checked = state.stopBelow,
                onCheckedChange = onStopBelow,
                shape = ThorShapes.vertical(1, 3),
            )
            LinkRow(
                title = stringResource(R.string.fan_curve_title),
                summary = null,
                value = Labels.curveTitle(res, state.mode, state.fixedDuty),
                shape = ThorShapes.vertical(2, 3),
                onClick = { onOpen(PAGE_FAN_CURVE) },
                modifier = rowModifier(PAGE_FAN_CURVE),
            )
        }
        if (available) {
            FooterText(stringResource(R.string.cooling_footer), Modifier.padding(top = 10.dp))
        }
    }
}

/** The curve of the current fan mode, with the editor for Custom and the speed for Fixed. */
@Composable
private fun FanCurvePage(
    vm: CoolingViewModel,
    state: CoolingViewModel.State,
    live: FanLive?,
    onBack: () -> Unit,
) {
    val res = LocalContext.current.resources
    val mode = state.mode
    val curve = state.curveOf(mode)
    val editable = mode == FanMode.CUSTOM && curve.isNotEmpty()
    SubPage(
        title = stringResource(R.string.fan_curve_title),
        onBack = onBack,
        hints = pageHints(),
        subtitle =
            live?.let {
                stringResource(
                    R.string.cooling_header_live,
                    it.duty,
                    (it.temperatureMilliC / 1000f).roundToInt(),
                )
            },
    ) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
                PillButton(text = stringResource(R.string.curve_copy_to_custom), onClick = vm::copyToCustom)
            }
        }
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
        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                        Modifier.focusRing(ThorShapes.Pill)
                            .size(MinTouch)
                            .clip(ThorShapes.Pill)
                            .background(if (isSelected) ThorColors.Teal else ThorColors.SurfaceRaised)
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
                        style = ThorType.Button,
                        color = if (isSelected) ThorColors.OnTeal else ThorColors.Ink,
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
            style = ThorType.Row,
            color = ThorColors.Ink,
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
    val measurer = rememberTextMeasurer()
    val labelStyle = ThorType.Label.copy(color = ThorColors.InkMuted)
    val nowStyle = labelStyle.copy(color = ThorColors.Warn)
    val nowLabel = nowCelsius?.let { stringResource(R.string.curve_now, it.roundToInt()) }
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
                color = ThorColors.Line,
                start = Offset(50f * sx, y(duty.toFloat())),
                end = Offset(750f * sx, y(duty.toFloat())),
                strokeWidth = 1.dp.toPx(),
            )
        }
        yLabels.forEach { (duty, text) ->
            drawLabel(measurer, text, labelStyle, Offset(40f * sx, y(duty.toFloat())))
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
                color = ThorColors.Warn,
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
            color = ThorColors.Teal,
            style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round),
        )
        points.forEachIndexed { index, point ->
            val isSelected = index == selected
            val radius = (if (isSelected) 11f else 7f) * sx.coerceAtLeast(sy)
            drawCircle(
                color = if (isSelected) ThorColors.Teal else ThorColors.Surface,
                radius = radius,
                center = point,
            )
            drawCircle(
                color = ThorColors.Teal,
                radius = radius,
                center = point,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}

/** A label whose end sits at [anchor], centred on it vertically. */
private fun DrawScope.drawLabel(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    anchor: Offset,
) {
    val layout = measurer.measure(text, style)
    val left = anchor.x - layout.size.width
    drawText(layout, topLeft = Offset(left.coerceAtLeast(0f), anchor.y - layout.size.height / 2f))
}

/** Battery: the readings, then the charge limit and the charging schedule. */
@Composable
private fun BatterySection(vm: BatteryViewModel, modifier: Modifier) {
    val info by vm.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val charge by vm.charge.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = context.resources
    val dash = stringResource(R.string.value_unknown)
    val timeLeft = info.timeLeftMillis?.let { Labels.duration(res, it) }
    val healthParts = mutableListOf<String>()
    info.designCapacityMah?.let { healthParts += res.getString(R.string.battery_of_capacity, it) }
    info.cycleCount?.let { healthParts += res.getQuantityString(R.plurals.battery_cycles, it, it) }
    val schedule = remember { Intent(ACTION_CHARGING_CONTROL) }
    val hasSchedule = remember { isResolvable(context, schedule) }
    val count = 3 + (if (charge.supported) 1 else 0) + (if (hasSchedule) 1 else 0)

    Column(modifier = modifier.fillMaxWidth()) {
        LabeledGroup(label = stringResource(R.string.section_battery)) {
            InfoRow(
                title = stringResource(R.string.battery_charge),
                summary =
                    when {
                        timeLeft == null -> null
                        info.charging -> stringResource(R.string.battery_full_in, timeLeft)
                        else -> stringResource(R.string.battery_time_left, timeLeft)
                    },
                value = info.level?.let { stringResource(R.string.percent, it) } ?: dash,
                shape = ThorShapes.vertical(0, count),
            )
            InfoRow(
                title =
                    stringResource(
                        if (info.charging) R.string.battery_power_in
                        else R.string.battery_power_draw
                    ),
                summary =
                    info.temperatureCelsius?.let {
                        stringResource(
                            R.string.battery_temperature,
                            stringResource(R.string.temperature_c, it.roundToInt()),
                        )
                    },
                value =
                    info.powerWatts?.let {
                        stringResource(R.string.watts, Labels.decimal(it, 1))
                    } ?: dash,
                shape = ThorShapes.vertical(1, count),
            )
            InfoRow(
                title = stringResource(R.string.battery_health),
                summary = joinSummary(res, healthParts).ifEmpty { null },
                value = info.healthPercent?.let { stringResource(R.string.percent, it) } ?: dash,
                shape = ThorShapes.vertical(2, count),
            )
            if (charge.supported) {
                ControlRow(
                    title = stringResource(R.string.charge_limit_title),
                    summary =
                        stringResource(
                            if (charge.scheduleActive) {
                                R.string.charge_limit_summary_schedule
                            } else {
                                R.string.charge_limit_summary
                            }
                        ),
                    shape = ThorShapes.vertical(3, count),
                ) {
                    SegmentedChoice(
                        options =
                            LIMITS.map {
                                Choice(
                                    it,
                                    if (it == LIMIT_OFF) {
                                        stringResource(R.string.state_off)
                                    } else {
                                        stringResource(R.string.percent, it)
                                    },
                                )
                            },
                        selected =
                            when {
                                // A schedule isn't one of these options: select none.
                                charge.scheduleActive -> LIMIT_NONE_SELECTED
                                else -> charge.limit ?: LIMIT_OFF
                            },
                        onSelect = { vm.setLimit(it.takeIf { limit -> limit != LIMIT_OFF }) },
                    )
                }
            }
            if (hasSchedule) {
                LinkRow(
                    title = stringResource(R.string.charge_schedule_title),
                    summary = stringResource(R.string.charge_schedule_summary),
                    shape = ThorShapes.vertical(count - 1, count),
                    onClick = { startIfAvailable(context, schedule) },
                    external = true,
                )
            }
        }
        if (charge.supported || hasSchedule) {
            FooterText(stringResource(R.string.battery_footer), Modifier.padding(top = 10.dp))
        }
    }
}

/** Advanced: CPU and GPU clock limits, behind a warning. */
@Composable
private fun AdvancedSection(vm: AdvancedViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(stringResource(R.string.section_advanced), Modifier.padding(bottom = 0.dp))
        when {
            !state.accepted -> WarningGate(onAccept = vm::accept)
            state.available == false ->
                UnavailableCard(stringResource(R.string.advanced_unavailable))
            state.available == true -> AdvancedLimits(vm, state, res)
        }
    }
}

@Composable
private fun AdvancedLimits(vm: AdvancedViewModel, state: AdvancedViewModel.State, res: Resources) {
    if (state.resetByCrashGuard) {
        ThorCard { FooterText(stringResource(R.string.advanced_reset_by_guard)) }
    }

    if (state.clusters.isNotEmpty()) {
        LabeledGroup(label = stringResource(R.string.advanced_cpu_title)) {
            state.clusters.forEachIndexed { index, cluster ->
                val title = clusterTitle(res, index, state.clusters.size)
                StepperRow(
                    title = title,
                    summary =
                        joinSummary(
                            res,
                            listOfNotNull(
                                cluster.cpuCount
                                    .takeIf { it > 0 }
                                    ?.let {
                                        res.getQuantityString(R.plurals.cpu_cores, it, it)
                                    },
                                res.getString(
                                    if (cluster.isUncapped) {
                                        R.string.advanced_no_limit
                                    } else {
                                        R.string.advanced_limited
                                    }
                                ),
                            ),
                        ),
                    value =
                        res.getString(
                            R.string.frequency_ghz,
                            Labels.decimal(
                                cluster.frequenciesKhz[cluster.index] / 1_000_000f,
                                2,
                            ),
                        ),
                    downLabel = res.getString(R.string.advanced_lower_limit, title),
                    upLabel = res.getString(R.string.advanced_raise_limit, title),
                    canDown = cluster.index > 0,
                    canUp = !cluster.isUncapped,
                    onStep = { vm.stepCluster(cluster.policy, it) },
                    shape = ThorShapes.vertical(index, state.clusters.size),
                )
            }
        }
    }

    state.gpu?.let { gpu ->
        LabeledGroup(label = stringResource(R.string.advanced_gpu_title)) {
            val title = res.getString(R.string.advanced_gpu)
            StepperRow(
                title = title,
                summary =
                    res.getString(
                        if (gpu.isUncapped) R.string.advanced_no_limit
                        else R.string.advanced_limited
                    ),
                value = res.getString(R.string.frequency_mhz, gpu.frequenciesMhz[gpu.index]),
                downLabel = res.getString(R.string.advanced_lower_limit, title),
                upLabel = res.getString(R.string.advanced_raise_limit, title),
                canDown = gpu.index > 0,
                canUp = !gpu.isUncapped,
                onStep = vm::stepGpu,
                shape = ThorShapes.Card,
            )
        }
    }

    SafetyCard(onReset = vm::resetToDefaults)
}

/** Names clusters by position: the usual little, big and prime layout of Snapdragon chips. */
private fun clusterTitle(res: Resources, index: Int, count: Int): String =
    when {
        count == 3 && index == 0 -> res.getString(R.string.cluster_efficiency)
        count == 3 && index == 1 -> res.getString(R.string.cluster_performance)
        count == 3 && index == 2 -> res.getString(R.string.cluster_prime)
        count == 2 && index == 0 -> res.getString(R.string.cluster_efficiency)
        count == 2 && index == 1 -> res.getString(R.string.cluster_performance)
        else -> res.getString(R.string.cluster_numbered, index + 1)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepperRow(
    title: String,
    summary: String,
    value: String,
    downLabel: String,
    upLabel: String,
    canDown: Boolean,
    canUp: Boolean,
    onStep: (Int) -> Unit,
    shape: Shape,
) {
    FlowRow(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(ThorColors.Surface)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.CenterVertically)
                    .widthIn(min = 180.dp)
                    .weight(1f)
                    .semantics(mergeDescendants = true) {}
        ) {
            Text(text = title, style = ThorType.Row, color = ThorColors.Ink)
            Text(text = summary, style = ThorType.Body, color = ThorColors.InkMuted)
        }
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StepButton(
                text = stringResource(R.string.step_minus),
                contentDescription = downLabel,
                onClick = { onStep(-1) },
                enabled = canDown,
            )
            Text(
                text = value,
                style = ThorType.BodyNumber,
                color = ThorColors.Ink,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier.widthIn(min = 96.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            StepButton(
                text = stringResource(R.string.step_plus),
                contentDescription = upLabel,
                onClick = { onStep(1) },
                enabled = canUp,
            )
        }
    }
}

@Composable
private fun WarningGate(onAccept: () -> Unit) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(ThorShapes.Card)
                .background(ThorColors.Surface)
                .border(2.dp, ThorColors.Warn, ThorShapes.Card)
                .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = ThorColors.Warn,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = stringResource(R.string.advanced_warning_title),
            style = ThorType.Heading,
            color = ThorColors.Ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.advanced_warning_body),
            style = ThorType.Body,
            color = ThorColors.InkMuted,
        )
        PillButton(text = stringResource(R.string.advanced_warning_accept), onClick = onAccept)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafetyCard(onReset: () -> Unit) {
    FlowRow(
        modifier =
            Modifier.fillMaxWidth()
                .clip(ThorShapes.Card)
                .background(ThorColors.Surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.CenterVertically)
                    .widthIn(min = 240.dp)
                    .weight(1f)
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) {}
        ) {
            Text(
                text = stringResource(R.string.advanced_guard_title),
                style = ThorType.Row,
                color = ThorColors.Ink,
            )
            Text(
                text = stringResource(R.string.advanced_guard_summary),
                style = ThorType.Body,
                color = ThorColors.InkMuted,
            )
        }
        PillButton(
            text = stringResource(R.string.advanced_reset),
            onClick = onReset,
            kind = ButtonKind.Danger,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    }
}
