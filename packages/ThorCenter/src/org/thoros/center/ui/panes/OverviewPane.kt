/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.Screen
import org.thoros.center.ui.Labels
import org.thoros.center.ui.Pane
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.GroupGap
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.StatTile
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.vm.LightingViewModel
import org.thoros.center.vm.LiveStatus
import org.thoros.center.vm.OverviewViewModel
import org.thoros.center.vm.PerformanceViewModel
import org.thoros.center.vm.QuickInfo
import vendor.ayn.hardware.handheld.FanMode

private class Tile(val label: String, val value: String, val unit: String, val detail: String)

@Composable
fun OverviewPane(compact: Boolean, onNavigate: (Pane) -> Unit) {
    val overview: OverviewViewModel = viewModel()
    val performance: PerformanceViewModel = viewModel()
    // Live values are polled only while this pane is shown and the activity is resumed.
    val live by overview.live.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val quick by overview.quick.collectAsStateWithLifecycle()
    val profile by performance.state.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources

    LifecycleResumeEffect(Unit) {
        overview.refreshQuick()
        performance.refresh()
        onPauseOrDispose {}
    }
    // A profile change also changes the fan mode: re-read the summaries once it's applied.
    LaunchedEffect(profile.applied) { if (profile.applied > 0) overview.refreshQuick() }

    PaneScaffold {
        PaneHeader(
            title = stringResource(R.string.pane_overview),
            trailing = stringResource(R.string.overview_live_hint),
        )

        val tiles = buildTiles(res, live, quick, profile.available != false)
        if (tiles.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(GroupGap * 2),
            ) {
                tiles.forEachIndexed { index, tile ->
                    StatTile(
                        label = tile.label,
                        value = tile.value,
                        unit = tile.unit,
                        detail = tile.detail,
                        shape = ThorShapes.horizontal(index, tiles.size),
                        compact = compact,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }

        if (profile.available == true) {
            ThorCard(title = stringResource(R.string.overview_profile_title)) {
                SegmentedChoice(
                    options =
                        Labels.PROFILES.map { Choice(it, stringResource(Labels.profile(it))) },
                    selected = profile.profile,
                    onSelect = performance::setProfile,
                    fill = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                profile.profile?.let { FooterText(stringResource(Labels.profileHint(it))) }
            }
        }

        QuickControls(res, quick, onNavigate)
    }
}

@Composable
private fun QuickControls(res: Resources, quick: QuickInfo, onNavigate: (Pane) -> Unit) {
    val here = currentScreen()
    val rows = mutableListOf<Triple<Pane, String, String>>()
    // Two screens on, or one switched off: a dual-screen device.
    if (quick.refreshHz.size > 1 || quick.screenMode != ThorSettings.SCREEN_MODE_BOTH) {
        val other = if (here == Screen.TOP) Screen.BOTTOM else Screen.TOP
        val on =
            when (quick.screenMode) {
                ThorSettings.SCREEN_MODE_TOP_ONLY -> other == Screen.TOP
                ThorSettings.SCREEN_MODE_BOTTOM_ONLY -> other == Screen.BOTTOM
                else -> true
            }
        val parts = mutableListOf(res.getString(if (on) R.string.state_on else R.string.state_off))
        if (on) quick.refreshHz[other]?.let { parts += res.getString(R.string.refresh_hz, it) }
        parts +=
            res.getString(
                if (quick.brightnessLinked) {
                    R.string.quick_brightness_linked
                } else {
                    R.string.quick_brightness_separate
                }
            )
        rows +=
            Triple(
                Pane.DISPLAYS,
                res.getString(
                    if (other == Screen.TOP) R.string.screen_top else R.string.screen_bottom
                ),
                joinSummary(res, parts),
            )
    }
    quick.fanMode?.let { mode ->
        val parts = mutableListOf(res.getString(Labels.fanMode(mode)))
        if (mode == FanMode.FIXED) {
            quick.fixedDuty?.let { parts += res.getString(R.string.percent, it) }
        } else {
            quick.fanStartCelsius?.let { parts += res.getString(R.string.quick_fan_starts, it) }
        }
        rows +=
            Triple(Pane.COOLING, res.getString(R.string.quick_fan_mode), joinSummary(res, parts))
    }
    quick.lightsEnabled?.let { enabled ->
        val effect = quick.lightEffect
        val summary =
            if (!enabled || effect == null) {
                res.getString(R.string.state_off)
            } else {
                val parts = mutableListOf(res.getString(Labels.effect(effect)))
                val color = quick.lightColor
                if (color != null && LightingViewModel.usesColor(effect)) {
                    parts += Labels.colorName(res, color and 0xFFFFFF)
                }
                joinSummary(res, parts)
            }
        rows += Triple(Pane.LIGHTING, res.getString(R.string.quick_stick_lights), summary)
    }
    if (rows.isEmpty()) return

    RowGroup {
        SectionTitle(stringResource(R.string.overview_quick_title))
        rows.forEachIndexed { index, (pane, title, summary) ->
            LinkRow(
                title = title,
                summary = summary,
                shape = ThorShapes.vertical(index, rows.size),
                onClick = { onNavigate(pane) },
            )
        }
    }
}

private fun buildTiles(
    res: Resources,
    live: LiveStatus,
    quick: QuickInfo,
    performanceAvailable: Boolean,
): List<Tile> {
    val dash = res.getString(R.string.value_unknown)
    val tiles = mutableListOf<Tile>()
    if (performanceAvailable) {
        tiles +=
            Tile(
                label = res.getString(R.string.stat_cpu),
                value = live.cpuKhz?.let { Labels.decimal(it / 1_000_000f, 2) } ?: dash,
                unit = res.getString(R.string.unit_ghz),
                detail = loadAndTemperature(res, live.cpuLoad, live.cpuTempMilliC),
            )
        tiles +=
            Tile(
                label = res.getString(R.string.stat_gpu),
                value = live.gpuMhz?.toString() ?: dash,
                unit = res.getString(R.string.unit_mhz),
                detail = loadAndTemperature(res, live.gpuLoad, live.gpuTempMilliC),
            )
    }
    val fanMode = live.fanMode ?: quick.fanMode
    if (fanMode != null || live.fanDuty != null) {
        tiles +=
            Tile(
                label = res.getString(R.string.stat_fan),
                value = live.fanDuty?.toString() ?: dash,
                unit = res.getString(R.string.unit_percent),
                detail =
                    fanMode
                        ?.let { Labels.curveTitle(res, it, live.fixedDuty ?: quick.fixedDuty ?: 0) }
                        .orEmpty(),
            )
    }
    val battery = live.battery
    val batteryParts = mutableListOf<String>()
    battery.powerWatts?.let {
        batteryParts +=
            res.getString(
                if (battery.charging) R.string.power_in else R.string.power_out,
                Labels.decimal(it, 1),
            )
    }
    battery.timeLeftMillis?.let { batteryParts += Labels.duration(res, it) }
    tiles +=
        Tile(
            label = res.getString(R.string.stat_battery),
            value = battery.level?.toString() ?: dash,
            unit = res.getString(R.string.unit_percent),
            detail = joinSummary(res, batteryParts),
        )
    return tiles
}

private fun loadAndTemperature(res: Resources, load: Int?, tempMilliC: Int?): String {
    val parts = mutableListOf<String>()
    load?.let { parts += res.getString(R.string.stat_load, it) }
    tempMilliC?.let { parts += res.getString(R.string.temperature_c, (it / 1000f).roundToInt()) }
    return joinSummary(res, parts)
}
