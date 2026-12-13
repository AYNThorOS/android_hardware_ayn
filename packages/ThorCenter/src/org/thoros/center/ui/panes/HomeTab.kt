/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.Screen
import org.thoros.center.ui.Destination
import org.thoros.center.ui.Labels
import org.thoros.center.ui.Section
import org.thoros.center.ui.Tab
import org.thoros.center.ui.TabHints
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneScaffold
import org.thoros.center.ui.components.SectionLabel
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.StatusTile
import org.thoros.center.ui.components.StatusTone
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.paneSection
import org.thoros.center.vm.LightingViewModel
import org.thoros.center.vm.LiveStatus
import org.thoros.center.vm.OverviewViewModel
import org.thoros.center.vm.PerformanceViewModel
import org.thoros.center.vm.QuickInfo
import vendor.ayn.hardware.handheld.FanMode

/** CPU and GPU temperatures from which the status tiles warn, and turn to danger, in °C. */
private const val WARM_CELSIUS = 75
private const val HOT_CELSIUS = 90

/** Battery levels from which the battery tile warns, and turns to danger, when not charging. */
private const val LOW_BATTERY = 15
private const val CRITICAL_BATTERY = 5

/**
 * Home: the live readings, the performance profile and the current settings, each a link to the
 * tab and section that changes it.
 */
@Composable
fun HomeTab(sections: SectionState, onNavigate: (Destination) -> Unit) {
    val overview: OverviewViewModel = viewModel()
    val performance: PerformanceViewModel = viewModel()
    // Live values are polled only while this tab is shown and the activity is resumed.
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

    TabHints(sections)
    PaneScaffold(sections.scroll) {
        StatusTiles(
            res,
            live,
            quick,
            profile.available != false,
            Modifier.paneSection(sections, Section.STATUS),
        )

        if (profile.available == true) {
            ProfileChooser(
                selected = profile.profile,
                onSelect = performance::setProfile,
                modifier = Modifier.paneSection(sections, Section.PROFILE),
            )
        }

        CurrentSettings(res, quick, onNavigate, Modifier.paneSection(sections, Section.CURRENT))
    }
}

/** The performance profile: a label, the three profiles and what the chosen one does. */
@Composable
internal fun ProfileChooser(selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.performance_default_profile))
        SegmentedChoice(
            options = Labels.PROFILES.map { Choice(it, stringResource(Labels.profile(it))) },
            selected = selected,
            onSelect = onSelect,
            fill = true,
            modifier = Modifier.fillMaxWidth(),
        )
        selected?.let {
            FooterText(stringResource(Labels.profileHint(it)), Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun CurrentSettings(
    res: Resources,
    quick: QuickInfo,
    onNavigate: (Destination) -> Unit,
    modifier: Modifier,
) {
    val items = mutableListOf<CurrentItem>()
    // Two screens on, or one switched off: a dual-screen device.
    if (quick.refreshHz.size > 1 || quick.screenMode != ThorSettings.SCREEN_MODE_BOTH) {
        for (screen in listOf(Screen.TOP, Screen.BOTTOM)) {
            val on =
                when (quick.screenMode) {
                    ThorSettings.SCREEN_MODE_TOP_ONLY -> screen == Screen.TOP
                    ThorSettings.SCREEN_MODE_BOTTOM_ONLY -> screen == Screen.BOTTOM
                    else -> true
                }
            val parts =
                mutableListOf(res.getString(if (on) R.string.state_on else R.string.state_off))
            if (on) quick.refreshHz[screen]?.let { parts += res.getString(R.string.refresh_hz, it) }
            items +=
                CurrentItem(
                    res.getString(
                        if (screen == Screen.TOP) R.string.screen_top else R.string.screen_bottom
                    ),
                    joinSummary(res, parts),
                    Destination(Tab.SCREENS, Section.SCREENS),
                )
        }
    }
    quick.fanMode?.let { mode ->
        val parts = mutableListOf(res.getString(Labels.fanMode(mode)))
        if (mode == FanMode.FIXED) {
            quick.fixedDuty?.let { parts += res.getString(R.string.percent, it) }
        }
        items +=
            CurrentItem(
                res.getString(R.string.quick_fan_mode),
                joinSummary(res, parts),
                Destination(Tab.POWER, Section.FAN),
            )
    }
    quick.lightsEnabled?.let { enabled ->
        val effect = quick.lightEffect
        val value =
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
        items +=
            CurrentItem(
                res.getString(R.string.quick_stick_lights),
                value,
                Destination(Tab.CONTROLS, Section.LIGHTING),
            )
    }
    if (items.isEmpty()) return

    LabeledGroup(label = stringResource(R.string.overview_quick_title), modifier = modifier) {
        items.forEachIndexed { index, item ->
            LinkRow(
                title = item.title,
                summary = null,
                value = item.value,
                shape = ThorShapes.vertical(index, items.size),
                onClick = { onNavigate(item.destination) },
            )
        }
    }
}

private class CurrentItem(val title: String, val value: String, val destination: Destination)

private class Reading(
    val label: String,
    val icon: Int,
    val value: String,
    val unit: String,
    val detail: String,
    val tone: StatusTone,
)

/** The four live readings (design `StatusTile`): CPU, GPU, fan and battery. */
@Composable
internal fun StatusTiles(
    res: Resources,
    live: LiveStatus,
    quick: QuickInfo,
    performanceAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val readings = buildReadings(res, live, quick, performanceAvailable)
    Row(
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        readings.forEach { reading ->
            StatusTile(
                label = reading.label,
                value = reading.value,
                unit = reading.unit,
                detail = reading.detail,
                icon = reading.icon,
                tone = reading.tone,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

private fun buildReadings(
    res: Resources,
    live: LiveStatus,
    quick: QuickInfo,
    performanceAvailable: Boolean,
): List<Reading> {
    val dash = res.getString(R.string.value_unknown)
    val readings = mutableListOf<Reading>()
    if (performanceAvailable) {
        readings +=
            Reading(
                label = res.getString(R.string.stat_cpu),
                icon = R.drawable.ic_cpu,
                value = live.cpuKhz?.let { Labels.decimal(it / 1_000_000f, 2) } ?: dash,
                unit = res.getString(R.string.unit_ghz),
                detail = loadAndTemperature(res, live.cpuLoad, live.cpuTempMilliC),
                tone = temperatureTone(live.cpuTempMilliC),
            )
        readings +=
            Reading(
                label = res.getString(R.string.stat_gpu),
                icon = R.drawable.ic_gpu,
                value = live.gpuMhz?.toString() ?: dash,
                unit = res.getString(R.string.unit_mhz),
                detail = loadAndTemperature(res, live.gpuLoad, live.gpuTempMilliC),
                tone = temperatureTone(live.gpuTempMilliC),
            )
    }
    val fanMode = live.fanMode ?: quick.fanMode
    if (fanMode != null || live.fanDuty != null) {
        readings +=
            Reading(
                label = res.getString(R.string.stat_fan),
                icon = R.drawable.ic_nav_cooling,
                value = live.fanDuty?.toString() ?: dash,
                unit = res.getString(R.string.unit_percent),
                detail = fanMode?.let { res.getString(Labels.fanMode(it)) }.orEmpty(),
                tone = StatusTone.Normal,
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
    val level = battery.level
    readings +=
        Reading(
            label = res.getString(R.string.stat_battery),
            icon = R.drawable.ic_nav_battery,
            value = level?.toString() ?: dash,
            unit = res.getString(R.string.unit_percent),
            detail = joinSummary(res, batteryParts),
            tone =
                when {
                    level == null || battery.charging -> StatusTone.Normal
                    level <= CRITICAL_BATTERY -> StatusTone.Danger
                    level <= LOW_BATTERY -> StatusTone.Warn
                    else -> StatusTone.Normal
                },
        )
    return readings
}

private fun temperatureTone(milliC: Int?): StatusTone {
    val celsius = milliC?.let { it / 1000 } ?: return StatusTone.Normal
    return when {
        celsius >= HOT_CELSIUS -> StatusTone.Danger
        celsius >= WARM_CELSIUS -> StatusTone.Warn
        else -> StatusTone.Normal
    }
}

private fun loadAndTemperature(res: Resources, load: Int?, tempMilliC: Int?): String {
    val parts = mutableListOf<String>()
    load?.let { parts += res.getString(R.string.stat_load, it) }
    tempMilliC?.let { parts += res.getString(R.string.temperature_c, (it / 1000f).roundToInt()) }
    return joinSummary(res, parts)
}
