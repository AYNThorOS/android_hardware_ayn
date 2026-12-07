/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.GroupGap
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.StatTile
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.vm.BatteryViewModel

private const val ACTION_CHARGING_CONTROL = "org.lineageos.lineageparts.CHARGING_CONTROL_SETTINGS"

/** Charge limits offered; [LIMIT_OFF] turns charge control off. */
private const val LIMIT_OFF = 0
private const val LIMIT_NONE_SELECTED = -1
private val LIMITS = listOf(70, 80, 90, LIMIT_OFF)

@Composable
fun BatteryPane(compact: Boolean) {
    val vm: BatteryViewModel = viewModel()
    val info by vm.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val charge by vm.charge.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = context.resources

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(title = stringResource(R.string.pane_battery))

        val dash = stringResource(R.string.value_unknown)
        val timeLeft = info.timeLeftMillis?.let { Labels.duration(res, it) }
        val healthParts = mutableListOf<String>()
        info.designCapacityMah?.let {
            healthParts += res.getString(R.string.battery_of_capacity, it)
        }
        info.cycleCount?.let {
            healthParts += res.getQuantityString(R.plurals.battery_cycles, it, it)
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(GroupGap * 2),
        ) {
            StatTile(
                label = stringResource(R.string.battery_charge),
                value = info.level?.toString() ?: dash,
                unit = stringResource(R.string.unit_percent),
                detail =
                    when {
                        timeLeft == null -> ""
                        info.charging -> stringResource(R.string.battery_full_in, timeLeft)
                        else -> stringResource(R.string.battery_time_left, timeLeft)
                    },
                shape = ThorShapes.horizontal(0, 3),
                compact = compact,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatTile(
                label =
                    stringResource(
                        if (info.charging) R.string.battery_power_in
                        else R.string.battery_power_draw
                    ),
                value = info.powerWatts?.let { Labels.decimal(it, 1) } ?: dash,
                unit = stringResource(R.string.unit_watt),
                detail =
                    info.temperatureCelsius
                        ?.let {
                            stringResource(
                                R.string.battery_temperature,
                                stringResource(R.string.temperature_c, it.roundToInt()),
                            )
                        }
                        .orEmpty(),
                shape = ThorShapes.horizontal(1, 3),
                compact = compact,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatTile(
                label = stringResource(R.string.battery_health),
                value = info.healthPercent?.toString() ?: dash,
                unit =
                    if (info.healthPercent != null) stringResource(R.string.unit_percent) else "",
                detail = joinSummary(res, healthParts),
                shape = ThorShapes.horizontal(2, 3),
                compact = compact,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        val schedule = remember { Intent(ACTION_CHARGING_CONTROL) }
        val hasSchedule = remember { isResolvable(context, schedule) }
        val count = (if (charge.supported) 1 else 0) + (if (hasSchedule) 1 else 0)
        if (count > 0) {
            RowGroup {
                SectionTitle(stringResource(R.string.battery_charging_title))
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
                        shape = ThorShapes.vertical(0, count),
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
            FooterText(stringResource(R.string.battery_footer))
        }
    }
}
